extends Node3D
## مولّد مدينة النور: شبكة شوارع + 5 أحياء + مبانٍ متنوعة + طريق صحراوي.
## المباني كلها في MultiMesh واحد لتبقى الرسوم سريعة على الهاتف.

enum District { DOWNTOWN, LUXURY, COMMERCIAL, RESIDENTIAL, INDUSTRIAL }

const DISTRICT_NAMES := ["وسط المدينة", "الحي الفاخر", "المنطقة التجارية", "الحي السكني", "المنطقة الصناعية"]

const GRID_N := 10
const BLOCK := 70.0
const ROAD := 16.0
const MARGIN := 5.0
const SEED := 20261201

## بث الفيزياء: مصادمات المباني تُنشأ فقط للبلوكات القريبة من اللاعب وتُحرَّر عند الابتعاد
## (بدل ~500 جسم دائم). المسافة تُقاس لأقرب حافة بلوك. الفرق بين الرقمين يمنع الإنشاء/الحذف المتكرر.
const COLLIDE_RADIUS := 200.0
const COLLIDE_RELEASE := 260.0

const BUILDING_SHADER := """
shader_type spatial;
uniform float night : hint_range(0.0, 1.0) = 0.0;
varying vec3 wpos;
varying vec3 wnormal;
varying vec4 vcol;
void vertex() {
    wpos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
    wnormal = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz);
    vcol = COLOR;
}
void fragment() {
    vec3 base = vcol.rgb;
    float side = 1.0 - abs(wnormal.y);
    float along = wpos.x * abs(wnormal.z) + wpos.z * abs(wnormal.x);
    float fx = fract(along / 3.0);
    float fy = fract(wpos.y / 3.5);
    float win = step(0.2, fx) * step(fx, 0.8) * step(0.25, fy) * step(fy, 0.75) * step(0.5, side);
    float lit = step(0.5, fract(sin(floor(along / 3.0) * 12.9898 + floor(wpos.y / 3.5) * 78.233) * 43758.5453));
    ALBEDO = mix(base, vec3(0.12, 0.17, 0.25), win * 0.75);
    EMISSION = vec3(1.0, 0.85, 0.5) * win * lit * night * 1.6;
    ROUGHNESS = 0.75;
}
"""

var grid_n: int = GRID_N
var block_size: float = BLOCK
var road_width: float = ROAD
var pitch: float = BLOCK + ROAD
var half_extent: float = 0.0
var blocks: Array = []
var building_material: ShaderMaterial = null

var _rng := RandomNumberGenerator.new()
var _cur: Array = []            # قطع البلوك/المجموعة قيد التوليد
var _chunks: Dictionary = {}    # Vector2i(i, j) → قطع البلوك [{pos, size, color, solid}]
var _live: Dictionary = {}      # Vector2i → StaticBody3D لمصادمات البلوكات النشطة
var _b_xf: Array = []
var _b_col: Array = []
var _side_xf: Array = []
var _dash_xf: Array = []
var _xwalk_xf: Array = []


func _ready() -> void:
    half_extent = float(grid_n) * pitch * 0.5
    _build_ground()
    _build_roads()
    _build_blocks()
    _build_highway()
    _flush_multimeshes()


# ---------- معلومات المكان ----------

func district_index_at(x: float, z: float) -> int:
    if absf(x) > half_extent or absf(z) > half_extent:
        return -1
    var i: int = clampi(int(floorf((x + half_extent) / pitch)), 0, grid_n - 1)
    var j: int = clampi(int(floorf((z + half_extent) / pitch)), 0, grid_n - 1)
    return _district_for(i, j)


func district_name_at(pos: Vector3) -> String:
    var idx: int = district_index_at(pos.x, pos.z)
    if idx >= 0:
        return DISTRICT_NAMES[idx]
    if pos.x > half_extent and absf(pos.z) < 40.0 and pos.x < half_extent + 1600.0:
        return "الطريق الصحراوي"
    return "الصحراء"


func _district_for(i: int, j: int) -> int:
    var a: float = float(i) - float(grid_n - 1) * 0.5
    var b: float = float(j) - float(grid_n - 1) * 0.5
    var d: float = maxf(absf(a), absf(b))
    if d <= 1.5:
        return District.DOWNTOWN
    if d <= 2.5:
        return District.COMMERCIAL
    if a > 0.0 and b < 0.0:
        return District.LUXURY
    if a < 0.0 and b > 0.0:
        return District.INDUSTRIAL
    return District.RESIDENTIAL


# ---------- الأرض والطرق ----------

func _build_ground() -> void:
    var size := Vector3(4000.0, 1.0, 4000.0)
    var ground_mat := ShaderMaterial.new()
    ground_mat.shader = _load_shader("res://shaders/ground.gdshader")
    _add_visual_box(Vector3(0.0, -0.5, 0.0), size, Color(0.85, 0.74, 0.55), ground_mat)
    _add_collider(Vector3(0.0, -0.5, 0.0), size)


func _build_roads() -> void:
    var length: float = float(grid_n) * pitch + road_width
    var asphalt := Color(0.17, 0.17, 0.19)
    var road_mat: Material = _make_asphalt_material(asphalt)
    for k in range(grid_n + 1):
        var line: float = float(k) * pitch - half_extent
        _add_visual_box(Vector3(0.0, 0.02, line), Vector3(length, 0.04, road_width), asphalt, road_mat)
        _add_visual_box(Vector3(line, 0.02, 0.0), Vector3(road_width, 0.04, length), asphalt, road_mat)
        _add_dashes(line)
    _build_crosswalks()


func _add_dashes(line: float) -> void:
    var total: float = float(grid_n) * pitch
    var u: float = 0.0
    while u < total:
        var m: float = fposmod(u, pitch)
        if m > road_width * 0.5 + 2.0 and m < pitch - road_width * 0.5 - 2.0:
            var c: float = u - half_extent
            _dash_xf.append(Transform3D(Basis.from_scale(Vector3(4.0, 0.02, 0.35)), Vector3(c, 0.05, line)))
            _dash_xf.append(Transform3D(Basis.from_scale(Vector3(0.35, 0.02, 4.0)), Vector3(line, 0.05, c)))
        u += 10.0


func _build_highway() -> void:
    var start: float = half_extent + road_width * 0.5
    var length: float = 1500.0
    _add_visual_box(Vector3(start + length * 0.5, 0.02, 0.0), Vector3(length, 0.04, 20.0), Color(0.15, 0.15, 0.17), _make_asphalt_material(Color(0.15, 0.15, 0.17)))
    var x: float = start + 5.0
    while x < start + length:
        _dash_xf.append(Transform3D(Basis.from_scale(Vector3(5.0, 0.02, 0.4)), Vector3(x, 0.05, 0.0)))
        x += 14.0
    # محطة وقود على الطريق الصحراوي (قطعة ثابتة: مصادمها دائم)
    _cur = []
    var gx: float = start + 300.0
    _piece(gx, -28.0, 0.0, Vector3(14.0, 4.5, 9.0), Color(0.92, 0.92, 0.88), true)
    _piece(gx - 20.0, -16.0, 4.6, Vector3(18.0, 0.5, 10.0), Color(0.8, 0.2, 0.2), false)
    for a in range(2):
        for b in range(2):
            var px: float = gx - 20.0 + (-8.0 if a == 0 else 8.0)
            var pz: float = -16.0 + (-4.0 if b == 0 else 4.0)
            _piece(px, pz, 0.0, Vector3(0.6, 4.6, 0.6), Color(0.85, 0.85, 0.85), false)
    _flatten(_cur, true)


# ---------- البلوكات والمباني ----------

## بذرة مستقلة لكل بلوك: نتيجة أي بلوك لا تعتمد على ترتيب توليد البلوكات الأخرى.
func _block_seed(i: int, j: int) -> int:
    return ((SEED * 73856093) ^ ((i + 1) * 19349663) ^ ((j + 1) * 83492791)) & 0x7FFFFFFF


func _build_blocks() -> void:
    for i in range(grid_n):
        for j in range(grid_n):
            var cx: float = (float(i) + 0.5) * pitch - half_extent
            var cz: float = (float(j) + 0.5) * pitch - half_extent
            var d: int = _district_for(i, j)
            blocks.append({"center": Vector2(cx, cz), "district": d})
            _side_xf.append(Transform3D(Basis.from_scale(Vector3(block_size, 0.06, block_size)), Vector3(cx, 0.03, cz)))
            _rng.seed = _block_seed(i, j)
            _cur = []
            match d:
                District.DOWNTOWN:
                    _fill_downtown(cx, cz)
                District.COMMERCIAL:
                    _fill_commercial(cx, cz)
                District.LUXURY:
                    _fill_luxury(cx, cz)
                District.RESIDENTIAL:
                    _fill_residential(cx, cz)
                District.INDUSTRIAL:
                    _fill_industrial(cx, cz)
            _chunks[Vector2i(i, j)] = _cur
            _flatten(_cur, false)


func _fill_downtown(cx: float, cz: float) -> void:
    var podium_h: float = _rng.randf_range(6.0, 10.0)
    var inner: float = block_size - 2.0 * MARGIN
    _piece(cx, cz, 0.0, Vector3(inner, podium_h, inner), Color(0.82, 0.78, 0.7), true)
    if _rng.randf() < 0.35:
        _tower(cx - 15.0, cz - 15.0, podium_h, 22.0, _rng.randf_range(50.0, 110.0), _pick_glass())
        _tower(cx + 15.0, cz + 15.0, podium_h, 22.0, _rng.randf_range(50.0, 110.0), _pick_glass())
    else:
        _tower(cx, cz, podium_h, _rng.randf_range(34.0, 44.0), _rng.randf_range(70.0, 150.0), _pick_glass())


func _tower(x: float, z: float, y0: float, foot: float, height: float, color: Color) -> void:
    _piece(x, z, y0, Vector3(foot, height, foot), color, false)
    var crown_h: float = _rng.randf_range(6.0, 14.0)
    _piece(x, z, y0 + height, Vector3(foot * 0.6, crown_h, foot * 0.6), color.darkened(0.15), false)
    if _rng.randf() < 0.6:
        _piece(x, z, y0 + height + crown_h, Vector3(0.8, _rng.randf_range(10.0, 25.0), 0.8), Color(0.3, 0.3, 0.32), false)


func _fill_commercial(cx: float, cz: float) -> void:
    var lot: float = (block_size - 2.0 * MARGIN - 6.0) * 0.5
    for a in range(2):
        for b in range(2):
            var sx: float = -1.0 if a == 0 else 1.0
            var sz: float = -1.0 if b == 0 else 1.0
            var x: float = cx + sx * (lot * 0.5 + 3.0)
            var z: float = cz + sz * (lot * 0.5 + 3.0)
            var w: float = _rng.randf_range(lot * 0.7, lot)
            var d: float = _rng.randf_range(lot * 0.7, lot)
            var h: float = _rng.randf_range(14.0, 42.0)
            var col: Color = _pick_commercial()
            _piece(x, z, 0.0, Vector3(w, h, d), col, true)
            if _rng.randf() < 0.5:
                _piece(x, z, h, Vector3(w * 0.5, _rng.randf_range(3.0, 6.0), d * 0.5), col.darkened(0.1), false)


func _fill_luxury(cx: float, cz: float) -> void:
    var lot: float = (block_size - 2.0 * MARGIN - 6.0) * 0.5
    for a in range(2):
        for b in range(2):
            if _rng.randf() < 0.15:
                continue
            var sx: float = -1.0 if a == 0 else 1.0
            var sz: float = -1.0 if b == 0 else 1.0
            var x: float = cx + sx * (lot * 0.5 + 3.0)
            var z: float = cz + sz * (lot * 0.5 + 3.0)
            var w: float = _rng.randf_range(15.0, 21.0)
            var d: float = _rng.randf_range(14.0, 20.0)
            var h: float = _rng.randf_range(6.0, 8.0)
            var col: Color = _pick_villa()
            _piece(x, z, 0.0, Vector3(w, h, d), col, true)
            if _rng.randf() < 0.7:
                _piece(x, z, h, Vector3(w * 0.6, _rng.randf_range(3.0, 4.0), d * 0.6), col.lightened(0.05), false)


func _fill_residential(cx: float, cz: float) -> void:
    for a in range(3):
        for b in range(2):
            var x: float = cx - 20.0 + float(a) * 20.0
            var z: float = cz - 14.0 + float(b) * 28.0
            var w: float = _rng.randf_range(12.0, 16.0)
            var d: float = _rng.randf_range(14.0, 19.0)
            var h: float = _rng.randf_range(7.0, 14.0)
            _piece(x, z, 0.0, Vector3(w, h, d), _pick_residential(), true)


func _fill_industrial(cx: float, cz: float) -> void:
    _piece(cx, cz - 15.0, 0.0, Vector3(50.0, 10.0, 24.0), Color(0.55, 0.57, 0.6), true)
    _piece(cx, cz + 17.0, 0.0, Vector3(46.0, 12.0, 20.0), Color(0.45, 0.5, 0.58), true)
    for a in range(3):
        var x: float = cx - 20.0 + float(a) * 20.0
        _piece(x, cz + 2.0, 0.0, Vector3(6.0, 3.0, 2.5), Color(0.7, 0.35, 0.25), true)


func _piece(x: float, z: float, y0: float, size: Vector3, color: Color, solid: bool) -> void:
    _cur.append({"pos": Vector3(x, y0 + size.y * 0.5, z), "size": size, "color": color, "solid": solid})


## ينقل القطع إلى مصفوفات الرسم (MultiMesh واحد للكل). collide_now = مصادم دائم فوراً (للقطع الثابتة).
func _flatten(pieces: Array, collide_now: bool) -> void:
    for pc in pieces:
        _b_xf.append(Transform3D(Basis.from_scale(pc["size"]), pc["pos"]))
        _b_col.append(pc["color"])
        if collide_now and pc["solid"]:
            _add_collider(pc["pos"], pc["size"])


# ---------- البلوكات كأجزاء (chunks) وبث الفيزياء ----------

func block_pieces(i: int, j: int) -> Array:
    return _chunks.get(Vector2i(i, j), [])


func live_chunk_count() -> int:
    return _live.size()


## هل النقطة داخل مبنى صلب؟ (هامش أفقي 0.5 م لنصف قطر اللاعب). لا يشمل محطة الوقود.
func is_solid_at(p: Vector3) -> bool:
    var i: int = int(floorf((p.x + half_extent) / pitch))
    var j: int = int(floorf((p.z + half_extent) / pitch))
    if i < 0 or j < 0 or i >= grid_n or j >= grid_n:
        return false
    for pc in block_pieces(i, j):
        if not pc["solid"]:
            continue
        var c: Vector3 = pc["pos"]
        var h: Vector3 = (pc["size"] as Vector3) * 0.5
        if absf(p.x - c.x) <= h.x + 0.5 and absf(p.z - c.z) <= h.z + 0.5 and p.y >= c.y - h.y - 0.5 and p.y <= c.y + h.y:
            return true
    return false


func _chunk_distance(i: int, j: int, focus: Vector3) -> float:
    var cx: float = (float(i) + 0.5) * pitch - half_extent
    var cz: float = (float(j) + 0.5) * pitch - half_extent
    var dx: float = maxf(absf(focus.x - cx) - block_size * 0.5, 0.0)
    var dz: float = maxf(absf(focus.z - cz) - block_size * 0.5, 0.0)
    return sqrt(dx * dx + dz * dz)


## ينشئ مصادمات البلوكات القريبة (حتى max_new في الاستدعاء الواحد، و-1 = بلا حد) ويحرر البعيدة.
## يُستدعى من اللعبة 4 مرات/ثانية، وبلا حد عند البداية أو بعد انتقال مفاجئ.
func update_streaming(focus: Vector3, max_new: int = 4) -> void:
    var made: int = 0
    for i in range(grid_n):
        for j in range(grid_n):
            var key := Vector2i(i, j)
            var dist: float = _chunk_distance(i, j, focus)
            if _live.has(key):
                if dist > COLLIDE_RELEASE:
                    var old = _live[key]
                    if is_instance_valid(old):
                        old.queue_free()
                    _live.erase(key)
            elif dist <= COLLIDE_RADIUS and (max_new < 0 or made < max_new):
                _live[key] = _make_chunk_body(i, j)
                made += 1


func _make_chunk_body(i: int, j: int) -> StaticBody3D:
    var body := StaticBody3D.new()
    body.name = "chunk_%d_%d" % [i, j]
    for pc in block_pieces(i, j):
        if not pc["solid"]:
            continue
        var shape := CollisionShape3D.new()
        var box := BoxShape3D.new()
        box.size = pc["size"]
        shape.shape = box
        shape.position = pc["pos"]
        body.add_child(shape)
    add_child(body)
    return body


# ---------- الألوان ----------

func _pick_glass() -> Color:
    var palette: Array = [Color(0.35, 0.6, 0.75), Color(0.25, 0.5, 0.6), Color(0.45, 0.55, 0.72), Color(0.55, 0.5, 0.42)]
    return palette[_rng.randi() % palette.size()]


func _pick_commercial() -> Color:
    var palette: Array = [Color(0.75, 0.68, 0.58), Color(0.62, 0.55, 0.5), Color(0.7, 0.72, 0.75), Color(0.6, 0.45, 0.38)]
    return palette[_rng.randi() % palette.size()]


func _pick_villa() -> Color:
    var palette: Array = [Color(0.93, 0.9, 0.82), Color(0.88, 0.8, 0.65), Color(0.95, 0.95, 0.93), Color(0.82, 0.72, 0.58)]
    return palette[_rng.randi() % palette.size()]


func _pick_residential() -> Color:
    var palette: Array = [Color(0.85, 0.78, 0.66), Color(0.8, 0.72, 0.62), Color(0.9, 0.86, 0.78), Color(0.76, 0.66, 0.55), Color(0.7, 0.68, 0.64)]
    return palette[_rng.randi() % palette.size()]


# ---------- أدوات الإنشاء ----------

func _flush_multimeshes() -> void:
    var unit := BoxMesh.new()
    unit.size = Vector3.ONE

    building_material = _make_building_material()
    _make_multimesh(unit, _b_xf, _b_col, building_material, true)

    _make_multimesh(unit, _side_xf, [], _make_asphalt_material(Color(0.62, 0.6, 0.57)), false)

    var xwalk_mat := StandardMaterial3D.new()
    xwalk_mat.albedo_color = Color(0.9, 0.9, 0.88)
    _make_multimesh(unit, _xwalk_xf, [], xwalk_mat, false)

    var dash_mat := StandardMaterial3D.new()
    dash_mat.albedo_color = Color(0.95, 0.9, 0.6)
    _make_multimesh(unit, _dash_xf, [], dash_mat, false)


func _make_building_material() -> ShaderMaterial:
    var shader: Shader = null
    if ResourceLoader.exists("res://shaders/building.gdshader"):
        shader = load("res://shaders/building.gdshader")
    if shader == null:
        shader = Shader.new()
        shader.code = BUILDING_SHADER
    var mat := ShaderMaterial.new()
    mat.shader = shader
    mat.set_shader_parameter("night", 0.0)
    return mat


func _make_multimesh(mesh: Mesh, xforms: Array, colors: Array, material: Material, use_colors: bool) -> void:
    if xforms.size() == 0:
        return
    var mm := MultiMesh.new()
    mm.transform_format = MultiMesh.TRANSFORM_3D
    mm.use_colors = use_colors
    mm.mesh = mesh
    mm.instance_count = xforms.size()
    for i in xforms.size():
        mm.set_instance_transform(i, xforms[i])
        if use_colors:
            mm.set_instance_color(i, colors[i])
    var inst := MultiMeshInstance3D.new()
    inst.multimesh = mm
    inst.material_override = material
    add_child(inst)


func _add_visual_box(pos: Vector3, size: Vector3, color: Color, material: Material = null) -> void:
    var mi := MeshInstance3D.new()
    var mesh := BoxMesh.new()
    mesh.size = size
    mi.mesh = mesh
    if material != null:
        mi.material_override = material
    else:
        var mat := StandardMaterial3D.new()
        mat.albedo_color = color
        mi.material_override = mat
    mi.position = pos
    add_child(mi)


func _load_shader(path: String) -> Shader:
    var shader: Shader = null
    if ResourceLoader.exists(path):
        shader = load(path)
    if shader == null:
        shader = Shader.new()
        shader.code = "shader_type spatial;\nvoid fragment() { ALBEDO = vec3(0.6, 0.5, 0.35); }"
    return shader


func _make_asphalt_material(tint: Color) -> ShaderMaterial:
    var mat := ShaderMaterial.new()
    mat.shader = _load_shader("res://shaders/asphalt.gdshader")
    mat.set_shader_parameter("tint", tint)
    return mat


func _build_crosswalks() -> void:
    var half_r: float = road_width * 0.5
    for i in range(grid_n + 1):
        for j in range(grid_n + 1):
            var ix: float = float(i) * pitch - half_extent
            var iz: float = float(j) * pitch - half_extent
            for s in range(10):
                var off: float = (float(s) - 4.5) * 1.5
                if i < grid_n:
                    _xwalk_xf.append(Transform3D(Basis.from_scale(Vector3(3.0, 0.02, 0.7)), Vector3(ix + half_r + 2.5, 0.05, iz + off)))
                if i > 0:
                    _xwalk_xf.append(Transform3D(Basis.from_scale(Vector3(3.0, 0.02, 0.7)), Vector3(ix - half_r - 2.5, 0.05, iz + off)))
                if j < grid_n:
                    _xwalk_xf.append(Transform3D(Basis.from_scale(Vector3(0.7, 0.02, 3.0)), Vector3(ix + off, 0.05, iz + half_r + 2.5)))
                if j > 0:
                    _xwalk_xf.append(Transform3D(Basis.from_scale(Vector3(0.7, 0.02, 3.0)), Vector3(ix + off, 0.05, iz - half_r - 2.5)))


func _add_collider(pos: Vector3, size: Vector3) -> void:
    var body := StaticBody3D.new()
    body.position = pos
    var shape := CollisionShape3D.new()
    var box := BoxShape3D.new()
    box.size = size
    shape.shape = box
    body.add_child(shape)
    add_child(body)
