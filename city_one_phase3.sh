#!/usr/bin/env bash
# CITY ONE - المرحلة 3: مدينة النور (شوارع + أحياء + مبانٍ) + ليل ونهار + خريطة مصغرة
# شغّله من داخل مجلد المستودع: cd ~/storage/shared/YXR/one && bash city_one_phase3.sh
set -e

if ! git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "خطأ: لست داخل مستودع Git."
  exit 1
fi

if [ ! -f "scripts/player/player.gd" ]; then
  echo "خطأ: المرحلة 2 غير مطبّقة (scripts/player/player.gd غير موجود). طبّق city_one_phase2.sh أولاً."
  exit 1
fi

if [ -f "scripts/world/city_generator.gd" ]; then
  echo "المرحلة 3 مطبّقة بالفعل. لن أعدّل شيئاً."
  exit 1
fi

mkdir -p scripts/world scripts/environment scripts/ui scripts/core

echo "== مولّد المدينة =="
cat > scripts/world/city_generator.gd <<'EOF'
extends Node3D
## مولّد مدينة النور: شبكة شوارع + 5 أحياء + مبانٍ متنوعة + طريق صحراوي.
## المباني كلها في MultiMesh واحد لتبقى الرسوم سريعة على الهاتف.

enum District { DOWNTOWN, LUXURY, COMMERCIAL, RESIDENTIAL, INDUSTRIAL }

const DISTRICT_NAMES := ["وسط المدينة", "الحي الفاخر", "المنطقة التجارية", "الحي السكني", "المنطقة الصناعية"]

const GRID_N := 10
const BLOCK := 70.0
const ROAD := 16.0
const MARGIN := 5.0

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
var _b_xf: Array = []
var _b_col: Array = []
var _side_xf: Array = []
var _dash_xf: Array = []


func _ready() -> void:
    _rng.seed = 20261201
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
    _add_visual_box(Vector3(0.0, -0.5, 0.0), size, Color(0.85, 0.74, 0.55))
    _add_collider(Vector3(0.0, -0.5, 0.0), size)


func _build_roads() -> void:
    var length: float = float(grid_n) * pitch + road_width
    var asphalt := Color(0.17, 0.17, 0.19)
    for k in range(grid_n + 1):
        var line: float = float(k) * pitch - half_extent
        _add_visual_box(Vector3(0.0, 0.02, line), Vector3(length, 0.04, road_width), asphalt)
        _add_visual_box(Vector3(line, 0.02, 0.0), Vector3(road_width, 0.04, length), asphalt)
        _add_dashes(line)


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
    _add_visual_box(Vector3(start + length * 0.5, 0.02, 0.0), Vector3(length, 0.04, 20.0), Color(0.15, 0.15, 0.17))
    var x: float = start + 5.0
    while x < start + length:
        _dash_xf.append(Transform3D(Basis.from_scale(Vector3(5.0, 0.02, 0.4)), Vector3(x, 0.05, 0.0)))
        x += 14.0
    # محطة وقود على الطريق الصحراوي
    var gx: float = start + 300.0
    _piece(gx, -28.0, 0.0, Vector3(14.0, 4.5, 9.0), Color(0.92, 0.92, 0.88), true)
    _piece(gx - 20.0, -16.0, 4.6, Vector3(18.0, 0.5, 10.0), Color(0.8, 0.2, 0.2), false)
    for a in range(2):
        for b in range(2):
            var px: float = gx - 20.0 + (-8.0 if a == 0 else 8.0)
            var pz: float = -16.0 + (-4.0 if b == 0 else 4.0)
            _piece(px, pz, 0.0, Vector3(0.6, 4.6, 0.6), Color(0.85, 0.85, 0.85), false)


# ---------- البلوكات والمباني ----------

func _build_blocks() -> void:
    for i in range(grid_n):
        for j in range(grid_n):
            var cx: float = (float(i) + 0.5) * pitch - half_extent
            var cz: float = (float(j) + 0.5) * pitch - half_extent
            var d: int = _district_for(i, j)
            blocks.append({"center": Vector2(cx, cz), "district": d})
            _side_xf.append(Transform3D(Basis.from_scale(Vector3(block_size, 0.06, block_size)), Vector3(cx, 0.03, cz)))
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
    var pos := Vector3(x, y0 + size.y * 0.5, z)
    _b_xf.append(Transform3D(Basis.from_scale(size), pos))
    _b_col.append(color)
    if solid:
        _add_collider(pos, size)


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

    var side_mat := StandardMaterial3D.new()
    side_mat.albedo_color = Color(0.62, 0.6, 0.57)
    _make_multimesh(unit, _side_xf, [], side_mat, false)

    var dash_mat := StandardMaterial3D.new()
    dash_mat.albedo_color = Color(0.95, 0.9, 0.6)
    _make_multimesh(unit, _dash_xf, [], dash_mat, false)


func _make_building_material() -> ShaderMaterial:
    var shader := Shader.new()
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


func _add_visual_box(pos: Vector3, size: Vector3, color: Color) -> void:
    var mi := MeshInstance3D.new()
    var mesh := BoxMesh.new()
    mesh.size = size
    mi.mesh = mesh
    var mat := StandardMaterial3D.new()
    mat.albedo_color = color
    mi.material_override = mat
    mi.position = pos
    add_child(mi)


func _add_collider(pos: Vector3, size: Vector3) -> void:
    var body := StaticBody3D.new()
    body.position = pos
    var shape := CollisionShape3D.new()
    var box := BoxShape3D.new()
    box.size = size
    shape.shape = box
    body.add_child(shape)
    add_child(body)
EOF

echo "== أعمدة الإنارة والنخيل =="
cat > scripts/world/street_props.gd <<'EOF'
extends Node3D
## أعمدة إنارة (تتوهج ليلاً) + نخيل في الأحياء الراقية. كلها MultiMesh.

var lamp_material: StandardMaterial3D = null


func build(city) -> void:
    var pitch: float = city.pitch
    var road: float = city.road_width
    var half: float = city.half_extent
    var n: int = city.grid_n

    var pole_xf: Array = []
    var head_xf: Array = []
    var trunk_xf: Array = []
    var crown_xf: Array = []
    var lamp_offsets: Array = [10.0, 35.0, 60.0]
    var palm_offsets: Array = [22.0, 48.0]
    var rng := RandomNumberGenerator.new()
    rng.seed = 777

    for k in range(n + 1):
        var line: float = float(k) * pitch - half
        for seg in range(n):
            var seg_start: float = float(seg) * pitch - half + road * 0.5
            for side in range(2):
                var s: float = -1.0 if side == 0 else 1.0
                var lamp_edge: float = road * 0.5 + 1.0
                var palm_edge: float = road * 0.5 + 3.5
                for off in lamp_offsets:
                    var along: float = seg_start + float(off)
                    _add_lamp(pole_xf, head_xf, Vector3(along, 0.0, line + s * lamp_edge))
                    _add_lamp(pole_xf, head_xf, Vector3(line + s * lamp_edge, 0.0, along))
                for off in palm_offsets:
                    var along2: float = seg_start + float(off)
                    var p1 := Vector3(along2, 0.0, line + s * palm_edge)
                    var p2 := Vector3(line + s * palm_edge, 0.0, along2)
                    if _palm_ok(city, p1):
                        _add_palm(trunk_xf, crown_xf, p1, rng)
                    if _palm_ok(city, p2):
                        _add_palm(trunk_xf, crown_xf, p2, rng)

    var unit := BoxMesh.new()
    unit.size = Vector3.ONE

    var pole_mat := StandardMaterial3D.new()
    pole_mat.albedo_color = Color(0.2, 0.2, 0.22)
    _make_multimesh(unit, pole_xf, pole_mat)

    lamp_material = StandardMaterial3D.new()
    lamp_material.albedo_color = Color(0.9, 0.85, 0.7)
    lamp_material.emission_enabled = true
    lamp_material.emission = Color(1.0, 0.85, 0.5)
    lamp_material.emission_energy_multiplier = 0.0
    _make_multimesh(unit, head_xf, lamp_material)

    var trunk_mat := StandardMaterial3D.new()
    trunk_mat.albedo_color = Color(0.45, 0.32, 0.2)
    _make_multimesh(unit, trunk_xf, trunk_mat)

    var crown_mesh := SphereMesh.new()
    crown_mesh.radius = 0.5
    crown_mesh.height = 1.0
    crown_mesh.radial_segments = 8
    crown_mesh.rings = 4
    var crown_mat := StandardMaterial3D.new()
    crown_mat.albedo_color = Color(0.15, 0.5, 0.2)
    _make_multimesh(crown_mesh, crown_xf, crown_mat)


func _palm_ok(city, p: Vector3) -> bool:
    var d: int = city.district_index_at(p.x, p.z)
    return d == 0 or d == 1 or d == 2


func _add_lamp(pole_xf: Array, head_xf: Array, base: Vector3) -> void:
    pole_xf.append(Transform3D(Basis.from_scale(Vector3(0.22, 7.0, 0.22)), base + Vector3(0.0, 3.5, 0.0)))
    head_xf.append(Transform3D(Basis.from_scale(Vector3(0.9, 0.25, 0.9)), base + Vector3(0.0, 7.1, 0.0)))


func _add_palm(trunk_xf: Array, crown_xf: Array, base: Vector3, rng: RandomNumberGenerator) -> void:
    var h: float = rng.randf_range(5.0, 7.5)
    trunk_xf.append(Transform3D(Basis.from_scale(Vector3(0.5, h, 0.5)), base + Vector3(0.0, h * 0.5, 0.0)))
    crown_xf.append(Transform3D(Basis.from_scale(Vector3(4.4, 1.6, 4.4)), base + Vector3(0.0, h + 0.3, 0.0)))


func _make_multimesh(mesh: Mesh, xforms: Array, material: Material) -> void:
    if xforms.size() == 0:
        return
    var mm := MultiMesh.new()
    mm.transform_format = MultiMesh.TRANSFORM_3D
    mm.mesh = mesh
    mm.instance_count = xforms.size()
    for i in xforms.size():
        mm.set_instance_transform(i, xforms[i])
    var inst := MultiMeshInstance3D.new()
    inst.multimesh = mm
    inst.material_override = material
    add_child(inst)
EOF

echo "== دورة الليل والنهار =="
cat > scripts/environment/day_night.gd <<'EOF'
extends Node
## دورة ليل ونهار: الشمس والقمر، ألوان السماء والضباب، إضاءة النوافذ والأعمدة.
## اليوم كاملاً = day_length_seconds ثانية حقيقية. البداية الساعة 17:00 (قبل الغروب).

const DAY_SKY := Color(0.53, 0.72, 0.9)
const DUSK_SKY := Color(0.95, 0.55, 0.3)
const NIGHT_SKY := Color(0.02, 0.03, 0.09)
const DAY_AMBIENT := Color(0.62, 0.62, 0.66)
const NIGHT_AMBIENT := Color(0.09, 0.11, 0.22)
const SUN_DAY := Color(1.0, 0.96, 0.88)
const SUN_DUSK := Color(1.0, 0.6, 0.35)
const MOON := Color(0.55, 0.65, 1.0)

var env = null
var sun = null
var building_material = null
var lamp_material = null
var hour: float = 17.0
var day_length_seconds: float = 480.0


func _ready() -> void:
    _apply()


func time_text() -> String:
    var h: int = int(floorf(hour))
    var m: int = int((hour - floorf(hour)) * 60.0)
    return "%02d:%02d" % [h, m]


func _process(delta: float) -> void:
    hour = fposmod(hour + delta * 24.0 / day_length_seconds, 24.0)
    _apply()


func _apply() -> void:
    var elev: float = sin((hour - 6.0) / 24.0 * TAU) * 80.0
    var day_f: float = clampf(elev / 25.0, 0.0, 1.0)
    var dusk_f: float = clampf(1.0 - absf(elev) / 18.0, 0.0, 1.0)
    var night_f: float = 1.0 - clampf((elev + 8.0) / 20.0, 0.0, 1.0)

    var sky: Color = NIGHT_SKY.lerp(DAY_SKY, day_f).lerp(DUSK_SKY, dusk_f * 0.7)
    if env != null:
        env.background_color = sky
        env.fog_light_color = sky
        env.ambient_light_color = NIGHT_AMBIENT.lerp(DAY_AMBIENT, day_f)
    if sun != null:
        sun.rotation_degrees = Vector3(-maxf(elev, 10.0), (hour - 12.0) * 15.0, 0.0)
        sun.light_energy = lerpf(0.2, 1.1, day_f)
        var sun_col: Color = MOON.lerp(SUN_DAY, day_f)
        sun.light_color = sun_col.lerp(SUN_DUSK, dusk_f * 0.6)
    if building_material != null:
        building_material.set_shader_parameter("night", night_f)
    if lamp_material != null:
        lamp_material.emission_energy_multiplier = night_f * 3.0
EOF

echo "== الخريطة المصغرة =="
cat > scripts/ui/minimap.gd <<'EOF'
extends Control
## خريطة مصغرة (الشمال للأعلى): الأحياء بألوان، والسهم الأصفر يشير لاتجاه الكاميرا.

const MAP_SIZE := 260.0
const VIEW_M := 220.0
const DISTRICT_COLORS := [
    Color(0.4, 0.55, 0.7),
    Color(0.85, 0.72, 0.4),
    Color(0.72, 0.45, 0.35),
    Color(0.45, 0.62, 0.45),
    Color(0.52, 0.52, 0.58),
]

var city = null
var player: Node3D = null
var cam_rig = null


func _ready() -> void:
    position = Vector2(30.0, 30.0)
    custom_minimum_size = Vector2(MAP_SIZE, MAP_SIZE)
    size = Vector2(MAP_SIZE, MAP_SIZE)
    clip_contents = true
    mouse_filter = Control.MOUSE_FILTER_IGNORE


func _process(_delta: float) -> void:
    queue_redraw()


func _draw() -> void:
    draw_rect(Rect2(Vector2.ZERO, Vector2(MAP_SIZE, MAP_SIZE)), Color(0.14, 0.14, 0.16, 0.92))
    if city == null or player == null:
        return
    var px: float = MAP_SIZE / VIEW_M
    var center := Vector2(player.global_position.x, player.global_position.z)
    var mid := Vector2(MAP_SIZE * 0.5, MAP_SIZE * 0.5)
    var bs: float = city.block_size
    var half_view: float = VIEW_M * 0.5 + bs
    for b in city.blocks:
        var bc: Vector2 = b["center"]
        var delta_pos: Vector2 = bc - center
        if absf(delta_pos.x) > half_view or absf(delta_pos.y) > half_view:
            continue
        var top_left: Vector2 = mid + (delta_pos - Vector2(bs, bs) * 0.5) * px
        var di: int = b["district"]
        draw_rect(Rect2(top_left, Vector2(bs, bs) * px), DISTRICT_COLORS[di])

    var yaw: float = 0.0
    if cam_rig != null:
        yaw = cam_rig.yaw
    var dir := Vector2(-sin(yaw), -cos(yaw))
    var perp := Vector2(-dir.y, dir.x)
    var tri := PackedVector2Array([mid + dir * 14.0, mid - dir * 8.0 + perp * 8.0, mid - dir * 8.0 - perp * 8.0])
    draw_colored_polygon(tri, Color(1.0, 0.9, 0.2))
    draw_rect(Rect2(Vector2.ZERO, Vector2(MAP_SIZE, MAP_SIZE)), Color(1, 1, 1, 0.6), false, 3.0)
EOF

echo "== نقطة البداية (تحميل آمن للوحدات) =="
cat > scripts/core/boot.gd <<'EOF'
extends Node3D
## نقطة بداية اللعبة. تحمّل كل وحدة بشكل آمن: إذا فشلت وحدة (خطأ في الكود)
## تستمر اللعبة بدونها ويظهر اسمها على الشاشة بدل أن تتعطل كلها.

const SaveService = preload("res://scripts/save/save_service.gd")

var _save: Dictionary = {}
var _label: Label
var _fps: float = 60.0
var _failed: PackedStringArray = PackedStringArray()

var _env: Environment
var _sun: DirectionalLight3D
var _city = null
var _props = null
var _daynight = null
var _minimap = null
var _player: Node3D = null


func _load_script(path: String):
    var res = load(path)
    if res == null or not (res is Script) or not res.can_instantiate():
        _failed.append(path.get_file())
        return null
    return res


func _ready() -> void:
    Engine.max_fps = 60
    DisplayServer.screen_set_keep_on(true)
    _save = SaveService.load_game()

    var city_s = _load_script("res://scripts/world/city_generator.gd")
    var props_s = _load_script("res://scripts/world/street_props.gd")
    var daynight_s = _load_script("res://scripts/environment/day_night.gd")
    var minimap_s = _load_script("res://scripts/ui/minimap.gd")
    var player_s = _load_script("res://scripts/player/player.gd")
    var cam_s = _load_script("res://scripts/camera/third_person_camera.gd")
    var touch_s = _load_script("res://scripts/ui/touch_controls.gd")

    _setup_environment()

    if city_s != null:
        _city = city_s.new()
        add_child(_city)
    else:
        var test_s = _load_script("res://scripts/world/test_world.gd")
        if test_s != null:
            add_child(test_s.new())

    if props_s != null and _city != null:
        _props = props_s.new()
        add_child(_props)
        _props.build(_city)

    if daynight_s != null:
        _daynight = daynight_s.new()
        _daynight.env = _env
        _daynight.sun = _sun
        if _city != null:
            _daynight.building_material = _city.building_material
        if _props != null:
            _daynight.lamp_material = _props.lamp_material
        add_child(_daynight)

    var layer := CanvasLayer.new()
    add_child(layer)

    var touch = null
    if touch_s != null:
        touch = touch_s.new()
        layer.add_child(touch)

    _label = Label.new()
    _label.set_anchors_and_offsets_preset(Control.PRESET_TOP_WIDE)
    _label.offset_left = 30
    _label.offset_right = -30
    _label.offset_top = 30
    _label.add_theme_font_size_override("font_size", 34)
    layer.add_child(_label)

    if player_s != null:
        _player = player_s.new()
        _player.position = Vector3(0.0, 0.1, 0.0)
        add_child(_player)

    var rig = null
    if cam_s != null and _player != null:
        rig = cam_s.new()
        add_child(rig)
        rig.target = _player
        rig.controls = touch
        rig.global_position = _player.global_position + Vector3(0.0, 1.5, 0.0)
        rig.exclude_body(_player)

    if _player != null:
        _player.controls = touch
        _player.cam_rig = rig

    if minimap_s != null and _city != null and _player != null:
        _minimap = minimap_s.new()
        _minimap.city = _city
        _minimap.player = _player
        _minimap.cam_rig = rig
        layer.add_child(_minimap)

    var timer := Timer.new()
    timer.wait_time = 30.0
    timer.autostart = true
    timer.timeout.connect(_autosave)
    add_child(timer)


func _setup_environment() -> void:
    _env = Environment.new()
    _env.background_mode = Environment.BG_COLOR
    _env.background_color = Color(0.53, 0.72, 0.9)
    _env.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
    _env.ambient_light_color = Color(0.6, 0.6, 0.65)
    _env.fog_enabled = true
    _env.fog_light_color = Color(0.53, 0.72, 0.9)
    _env.fog_density = 0.0012
    var world_env := WorldEnvironment.new()
    world_env.environment = _env
    add_child(world_env)

    _sun = DirectionalLight3D.new()
    _sun.rotation_degrees = Vector3(-55.0, 30.0, 0.0)
    _sun.shadow_enabled = false
    add_child(_sun)


func _process(delta: float) -> void:
    _fps = lerpf(_fps, float(Engine.get_frames_per_second()), 0.1)
    _save["play_time"] = float(_save.get("play_time", 0.0)) + delta
    var lines: PackedStringArray = PackedStringArray()
    if _daynight != null:
        lines.append("الوقت: " + _daynight.time_text())
    if _city != null and _player != null:
        lines.append(_city.district_name_at(_player.global_position))
    lines.append("الإطارات: %d" % int(_fps))
    lines.append("المال: %d" % int(_save.get("money", 0)))
    if _failed.size() > 0:
        lines.append("وحدات فاشلة: " + ", ".join(_failed))
    _label.text = "\n".join(lines)


func _autosave() -> void:
    SaveService.save_game(_save)


func _notification(what: int) -> void:
    if what == NOTIFICATION_APPLICATION_PAUSED or what == NOTIFICATION_WM_CLOSE_REQUEST:
        SaveService.save_game(_save)
EOF

echo "== رفع رقم الإصدار =="
sed -i 's|^version/code=2|version/code=3|; s|^version/name="0.2.0"|version/name="0.3.0"|' export_presets.cfg

echo "== التوثيق =="
cat >> docs/PROGRESS.md <<'EOF'

## المرحلة 3: مدينة النور
- [x] مولّد مدينة: شبكة 10x10 بلوك، شوارع وأرصفة وخطوط طرق - scripts/world/city_generator.gd
- [x] 5 أحياء: وسط المدينة (أبراج)، تجاري، فاخر (فلل)، سكني، صناعي
- [x] طريق صحراوي شرقاً (1.5 كم) مع محطة وقود
- [x] أعمدة إنارة ونخيل (MultiMesh) - scripts/world/street_props.gd
- [x] دورة ليل ونهار (480 ثانية لليوم) مع نوافذ وأعمدة تتوهج ليلاً - scripts/environment/day_night.gd
- [x] خريطة مصغرة + اسم الحي الحالي بالعربية - scripts/ui/minimap.gd
- [x] تحميل آمن للوحدات: أي وحدة فاشلة يظهر اسمها على الشاشة
- [ ] اختبار على الهاتف (لم يُختبر بعد)
EOF

git add -A
git commit -m "Phase 3: procedural city, districts, props, day-night cycle, minimap"

echo ""
echo "تم. الآن ارفع الملفات بالأمر: git push origin main"
