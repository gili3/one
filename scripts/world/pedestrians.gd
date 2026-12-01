extends Node3D
## مشاة المدينة: عدد صغير (MAX) يمشون على أرصفة البلوكات حول اللاعب فقط ويُعاد توزيعهم عند الابتعاد.
## الرسم: MultiMesh واحد للأجسام وآخر للرؤوس (نداءا رسم لكل المشاة). بلا فيزياء.
## الدهس: سيارة مأهولة بسرعة > HIT_MIN_SPEED تُسقط من تلمسه، ويُطلَق EventBus.pedestrian_hit.

const Graph = preload("res://scripts/world/pedestrian_graph.gd")

const MAX := 24
const SPAWN_MIN := 40.0
const SPAWN_MAX := 140.0
const DESPAWN_DIST := 170.0
const HIT_MIN_SPEED := 3.0
const DOWN_TIME := 4.0
const SHIRTS := [Color(0.95, 0.95, 0.93), Color(0.85, 0.82, 0.74), Color(0.2, 0.3, 0.5),
        Color(0.55, 0.2, 0.2), Color(0.25, 0.45, 0.3), Color(0.15, 0.15, 0.17)]
const SKINS := [Color(0.72, 0.52, 0.38), Color(0.6, 0.42, 0.3), Color(0.82, 0.66, 0.5)]

var city = null
var focus: Node3D = null

var _rng := RandomNumberGenerator.new()
var _walkers: Array = []
var _body_mm: MultiMesh
var _head_mm: MultiMesh
var _car = null
var _spawn_t: float = 0.0
var _bus = null


func _ready() -> void:
    _rng.seed = 424242
    _body_mm = _make_mm(CapsuleMesh.new(), true)
    var cap := _body_mm.mesh as CapsuleMesh
    cap.radius = 0.28
    cap.height = 1.5
    cap.radial_segments = 8
    cap.rings = 2
    _head_mm = _make_mm(SphereMesh.new(), true)
    var sph := _head_mm.mesh as SphereMesh
    sph.radius = 0.17
    sph.height = 0.34
    sph.radial_segments = 8
    sph.rings = 4
    for i in range(MAX):
        _walkers.append({"active": false, "pos": Vector3.ZERO, "from": Vector4i.ZERO, "to": Vector4i.ZERO,
                "prev": Vector4i(-1, -1, -1, -1), "t": 0.0, "speed": 1.4, "phase": 0.0, "down": -1.0,
                "yaw": 0.0, "shirt": 0, "skin": 0})
        _write_hidden(i)
    _bus = get_node_or_null("/root/EventBus")
    if _bus != null:
        _bus.vehicle_entered.connect(_on_vehicle_entered)
        _bus.vehicle_exited.connect(_on_vehicle_exited)


func _make_mm(mesh: Mesh, colors: bool) -> MultiMesh:
    var mm := MultiMesh.new()
    mm.transform_format = MultiMesh.TRANSFORM_3D
    mm.use_colors = colors
    mm.mesh = mesh
    mm.instance_count = MAX
    var mat := StandardMaterial3D.new()
    mat.vertex_color_use_as_albedo = true
    mat.roughness = 0.9
    var inst := MultiMeshInstance3D.new()
    inst.multimesh = mm
    inst.material_override = mat
    # المشاة ينتقلون باستمرار: لا نترك الـAABB المحسوب أول مرة يخفيهم
    inst.custom_aabb = AABB(Vector3(-3000.0, -5.0, -3000.0), Vector3(6000.0, 60.0, 6000.0))
    add_child(inst)
    return mm


func _on_vehicle_entered(car: Node) -> void:
    _car = car


func _on_vehicle_exited(_car_node: Node) -> void:
    _car = null


func active_count() -> int:
    var c: int = 0
    for w in _walkers:
        if w["active"]:
            c += 1
    return c


func walker(i: int) -> Dictionary:
    return _walkers[i]


## يعيد توزيع كل من ابتعد أو لم يبدأ. force=true: كل المشاة فوراً.
func update_population(force: bool = false) -> void:
    if city == null or focus == null:
        return
    var f: Vector3 = focus.global_position
    for i in range(MAX):
        var w: Dictionary = _walkers[i]
        var far: bool = w["active"] and Vector2(w["pos"].x - f.x, w["pos"].z - f.z).length() > DESPAWN_DIST
        var done_down: bool = w["active"] and w["down"] >= 0.0 and w["down"] > DOWN_TIME
        if force or not w["active"] or far or done_down:
            _spawn(i, f)


func _spawn(i: int, f: Vector3) -> void:
    var w: Dictionary = _walkers[i]
    var gn: int = city.grid_n
    # المرشحون: أركان البلوكات حول اللاعب (±2 بلوك) التي تقع في الحلقة المسموحة
    var fi: int = clampi(int(floorf((f.x + city.half_extent) / city.pitch)), 0, gn - 1)
    var fj: int = clampi(int(floorf((f.z + city.half_extent) / city.pitch)), 0, gn - 1)
    var cands: Array = []
    for bi in range(maxi(fi - 2, 0), mini(fi + 3, gn)):
        for bj in range(maxi(fj - 2, 0), mini(fj + 3, gn)):
            for cx in range(2):
                for cz in range(2):
                    var n := Vector4i(bi, bj, cx, cz)
                    var p: Vector3 = Graph.node_pos(n, gn, city.pitch, city.block_size)
                    var d: float = Vector2(p.x - f.x, p.z - f.z).length()
                    if d >= SPAWN_MIN and d <= SPAWN_MAX:
                        cands.append(n)
    if cands.is_empty():
        w["active"] = false
        _write_hidden(i)
        return
    var pick: Vector4i = cands[_rng.randi() % cands.size()]
    w["active"] = true
    w["from"] = pick
    w["prev"] = Vector4i(-1, -1, -1, -1)
    w["to"] = Graph.pick_next(pick, w["prev"], gn, _rng.randf())
    w["t"] = 0.0
    w["pos"] = Graph.node_pos(pick, gn, city.pitch, city.block_size)
    w["speed"] = _rng.randf_range(1.1, 1.7)
    w["phase"] = _rng.randf() * TAU
    w["down"] = -1.0
    w["shirt"] = _rng.randi() % SHIRTS.size()
    w["skin"] = _rng.randi() % SKINS.size()
    _body_mm.set_instance_color(i, SHIRTS[w["shirt"]])
    _head_mm.set_instance_color(i, SKINS[w["skin"]])


## يقدّم كل المشاة delta ثانية (بلا اعتماد على المشهد، فيُختبر مباشرة).
func advance(delta: float) -> void:
    if city == null:
        return
    var gn: int = city.grid_n
    for i in range(MAX):
        var w: Dictionary = _walkers[i]
        if not w["active"]:
            continue
        if w["down"] >= 0.0:
            w["down"] += delta
            _write(i)
            continue
        var a: Vector3 = Graph.node_pos(w["from"], gn, city.pitch, city.block_size)
        var b: Vector3 = Graph.node_pos(w["to"], gn, city.pitch, city.block_size)
        var seg: float = maxf(a.distance_to(b), 0.01)
        w["t"] += w["speed"] * delta / seg
        while w["t"] >= 1.0:
            w["t"] -= 1.0
            w["prev"] = w["from"]
            w["from"] = w["to"]
            w["to"] = Graph.pick_next(w["from"], w["prev"], gn, _rng.randf())
            a = Graph.node_pos(w["from"], gn, city.pitch, city.block_size)
            b = Graph.node_pos(w["to"], gn, city.pitch, city.block_size)
            seg = maxf(a.distance_to(b), 0.01)
        w["pos"] = a.lerp(b, w["t"])
        var dir: Vector3 = b - a
        w["yaw"] = atan2(dir.x, dir.z)
        w["phase"] += delta * w["speed"] * 4.0
        _write(i)


## يُسقط كل من يقع داخل صندوق السيارة (محلياً: عرض ±1.3، طول ±2.7). يرجع عدد من أُسقطوا.
func try_hit(car_xf: Transform3D, speed: float) -> int:
    if absf(speed) < HIT_MIN_SPEED:
        return 0
    var inv: Transform3D = car_xf.affine_inverse()
    var hits: int = 0
    for i in range(MAX):
        var w: Dictionary = _walkers[i]
        if not w["active"] or w["down"] >= 0.0:
            continue
        var local: Vector3 = inv * (w["pos"] as Vector3)
        if absf(local.x) < 1.3 and absf(local.z) < 2.7 and absf(local.y) < 2.0:
            w["down"] = 0.0
            hits += 1
            _write(i)
            if _bus != null:
                _bus.pedestrian_hit.emit(absf(speed))
    return hits


func _write(i: int) -> void:
    var w: Dictionary = _walkers[i]
    var p: Vector3 = w["pos"]
    var basis := Basis(Vector3.UP, float(w["yaw"]))
    if w["down"] >= 0.0:
        # سقط: يُمدَّد على الأرض (دوران 90° حول محوره الأفقي) ويغوص قليلاً
        basis = basis * Basis(Vector3.RIGHT, -PI * 0.5)
        _body_mm.set_instance_transform(i, Transform3D(basis, p + Vector3(0.0, 0.3, 0.0)))
        _head_mm.set_instance_transform(i, Transform3D(basis, p + Vector3(0.0, 0.3, 0.0) + basis * Vector3(0.0, 0.87, 0.0)))
        return
    var bob: float = absf(sin(float(w["phase"]))) * 0.05
    _body_mm.set_instance_transform(i, Transform3D(basis, p + Vector3(0.0, 0.85 + bob, 0.0)))
    _head_mm.set_instance_transform(i, Transform3D(basis, p + Vector3(0.0, 1.72 + bob, 0.0)))


func _write_hidden(i: int) -> void:
    var t := Transform3D(Basis.from_scale(Vector3.ZERO), Vector3(0.0, -100.0, 0.0))
    _body_mm.set_instance_transform(i, t)
    _head_mm.set_instance_transform(i, t)


func _physics_process(delta: float) -> void:
    advance(delta)
    if _car != null and is_instance_valid(_car) and absf(_car.speed) > HIT_MIN_SPEED:
        try_hit(_car.global_transform, _car.speed)
    _spawn_t += delta
    if _spawn_t >= 0.5:
        _spawn_t = 0.0
        update_population()
