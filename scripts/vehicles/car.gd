extends CharacterBody3D
## سيارة أركيد: تسارع، فرامل، رجوع، توجيه، فرامل يد مع انزلاق، ضرر وتحطّم.
## الأرقام من spec (data/vehicles.json → types) والحساب في vehicle_physics.gd.

const Phys = preload("res://scripts/vehicles/vehicle_physics.gd")

const GRAVITY := 25.0
const CULL_DIST := 300.0  # بعد هذه المسافة لا تُرسم السيارة (توفير نداءات رسم)
const HALF_W := 0.95
const HALF_L := 2.15
const CRASH_MIN := 10.0  # فقدان سرعة مفاجئ (م/ث) يُعدّ اصطداماً مؤذياً للسائق

## يُطلَق عند اصطدام عنيف والسيارة مشغولة. intensity = السرعة المفقودة.
signal crashed(intensity: float)
## يُطلَق مرة واحدة عند نفاد صحة السيارة.
signal wrecked

var spec: Dictionary = {}
var throttle: float = 0.0
var steer: float = 0.0
var handbrake: bool = false
var occupied: bool = false
var speed: float = 0.0
var body_color: Color = Color(0.75, 0.1, 0.1)
var health: float = 100.0
var max_health: float = 100.0
var is_wrecked: bool = false
var home_transform: Transform3D = Transform3D.IDENTITY

var _wheels: Array = []
var _front_pivots: Array = []
var _body: Node3D
var _paint: StandardMaterial3D
var _head_mat: StandardMaterial3D
var _tail_mat: StandardMaterial3D
var _smoke: CPUParticles3D
var _prev_speed: float = 0.0
var _yaw_now: float = 0.0


func _ready() -> void:
    if spec.is_empty():
        spec = Phys.make_spec({})
    max_health = float(spec["health"])
    health = max_health

    var shape := CollisionShape3D.new()
    var box := BoxShape3D.new()
    box.size = Vector3(1.9, 1.4, 4.3)
    shape.shape = box
    shape.position = Vector3(0.0, 0.7, 0.0)
    add_child(shape)

    _paint = StandardMaterial3D.new()
    _paint.albedo_color = body_color
    _paint.metallic = 0.5
    _paint.roughness = 0.35
    var glass := StandardMaterial3D.new()
    glass.albedo_color = Color(0.1, 0.14, 0.18)
    glass.metallic = 0.6
    glass.roughness = 0.1

    # الهيكل كله تحت عقدة واحدة لتميل (ميلان عند التسارع والانعطاف) بدون تحريك العجلات والتصادم
    _body = Node3D.new()
    add_child(_body)
    _add_box(Vector3(1.9, 0.65, 4.3), Vector3(0.0, 0.65, 0.0), _paint)
    _add_box(Vector3(1.65, 0.55, 2.1), Vector3(0.0, 1.2, 0.25), glass)
    _add_box(Vector3(1.6, 0.06, 1.9), Vector3(0.0, 1.5, 0.25), _paint)

    _head_mat = StandardMaterial3D.new()
    _head_mat.albedo_color = Color(1.0, 0.97, 0.85)
    _head_mat.emission_enabled = true
    _head_mat.emission = Color(1.0, 0.95, 0.8)
    _head_mat.emission_energy_multiplier = 0.0
    _tail_mat = StandardMaterial3D.new()
    _tail_mat.albedo_color = Color(0.6, 0.05, 0.05)
    _tail_mat.emission_enabled = true
    _tail_mat.emission = Color(1.0, 0.1, 0.1)
    _tail_mat.emission_energy_multiplier = 0.4
    _add_box(Vector3(0.4, 0.18, 0.06), Vector3(-0.65, 0.7, -2.16), _head_mat)
    _add_box(Vector3(0.4, 0.18, 0.06), Vector3(0.65, 0.7, -2.16), _head_mat)
    _add_box(Vector3(0.4, 0.15, 0.06), Vector3(-0.65, 0.75, 2.16), _tail_mat)
    _add_box(Vector3(0.4, 0.15, 0.06), Vector3(0.65, 0.75, 2.16), _tail_mat)

    var tire := StandardMaterial3D.new()
    tire.albedo_color = Color(0.05, 0.05, 0.06)
    tire.roughness = 0.9
    for sx in range(2):
        for sz in range(2):
            var x: float = -0.95 if sx == 0 else 0.95
            var z: float = -1.4 if sz == 0 else 1.4
            var pivot := Node3D.new()
            pivot.position = Vector3(x, 0.38, z)
            add_child(pivot)
            var spin := Node3D.new()
            pivot.add_child(spin)
            var wheel := CylinderMesh.new()
            wheel.top_radius = 0.38
            wheel.bottom_radius = 0.38
            wheel.height = 0.3
            wheel.radial_segments = 14
            var mi := MeshInstance3D.new()
            mi.mesh = wheel
            mi.material_override = tire
            mi.rotation.z = PI * 0.5
            mi.visibility_range_end = CULL_DIST
            spin.add_child(mi)
            _wheels.append(spin)
            if sz == 0:
                _front_pivots.append(pivot)

    _build_smoke()


func _add_box(size: Vector3, pos: Vector3, mat: Material) -> void:
    var mi := MeshInstance3D.new()
    var mesh := BoxMesh.new()
    mesh.size = size
    mi.mesh = mesh
    mi.material_override = mat
    mi.position = pos
    mi.visibility_range_end = CULL_DIST
    _body.add_child(mi)


func _build_smoke() -> void:
    _smoke = CPUParticles3D.new()
    _smoke.emitting = false
    _smoke.amount = 16
    _smoke.lifetime = 1.6
    _smoke.position = Vector3(0.0, 1.0, -1.7)
    _smoke.direction = Vector3(0.0, 1.0, 0.0)
    _smoke.spread = 20.0
    _smoke.gravity = Vector3(0.0, 0.6, 0.0)
    _smoke.initial_velocity_min = 0.8
    _smoke.initial_velocity_max = 1.6
    _smoke.scale_amount_min = 0.6
    _smoke.scale_amount_max = 1.2
    var sphere := SphereMesh.new()
    sphere.radius = 0.25
    sphere.height = 0.5
    sphere.radial_segments = 6
    sphere.rings = 3
    var smat := StandardMaterial3D.new()
    smat.albedo_color = Color(0.12, 0.12, 0.12, 0.55)
    smat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
    smat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
    sphere.material = smat
    _smoke.mesh = sphere
    add_child(_smoke)


func set_lights(on: bool) -> void:
    if _head_mat == null:
        return
    _head_mat.emission_energy_multiplier = 3.0 if on else 0.0
    _tail_mat.emission_energy_multiplier = 2.0 if on else 0.4


func exit_position() -> Vector3:
    return global_position + global_transform.basis.x * 2.6 + Vector3(0.0, 0.3, 0.0)


## المسافة الأفقية من نقطة إلى أقرب حافة لصندوق السيارة (0 = داخله).
func distance_from(p: Vector3) -> float:
    var local: Vector3 = global_transform.affine_inverse() * p
    var dx: float = maxf(absf(local.x) - HALF_W, 0.0)
    var dz: float = maxf(absf(local.z) - HALF_L, 0.0)
    return sqrt(dx * dx + dz * dz)


func health_fraction() -> float:
    return clampf(health / max_health, 0.0, 1.0)


## ضرر للسيارة. يرجع true إذا تحطّمت بهذا الضرر.
func take_damage(amount: float) -> bool:
    if is_wrecked or amount <= 0.0:
        return false
    health = maxf(0.0, health - amount)
    _update_damage_look()
    if health <= 0.0:
        is_wrecked = true
        throttle = 0.0
        steer = 0.0
        handbrake = false
        wrecked.emit()
        return true
    return false


## يعيد السيارة سليمة (المدير يستدعيها عند إعادة ظهور السيارة المحطّمة).
func repair() -> void:
    health = max_health
    is_wrecked = false
    speed = 0.0
    velocity = Vector3.ZERO
    _prev_speed = 0.0
    _update_damage_look()


func _update_damage_look() -> void:
    if _paint == null:
        return
    var f: float = health_fraction()
    # الطلاء يغمق تدريجياً مع الضرر، ويدخّن تحت 35%
    _paint.albedo_color = body_color.lerp(Color(0.08, 0.08, 0.08), (1.0 - f) * 0.7)
    if _smoke != null:
        _smoke.emitting = f < 0.35


func _physics_process(delta: float) -> void:
    var drive: bool = occupied and not is_wrecked
    var t: float = throttle if drive else 0.0
    var st: float = steer if drive else 0.0
    var hb: bool = handbrake and drive

    # 1) الدوران من السرعة الأمامية الحالية
    var fwd: Vector3 = -global_transform.basis.z
    var v_fwd: float = velocity.x * fwd.x + velocity.z * fwd.z
    _yaw_now = Phys.yaw_rate(v_fwd, st, hb, spec)
    rotation.y -= _yaw_now * delta

    # 2) السرعة الأفقية بالمحاور الجديدة: أمامية + جانبية (انزلاق)
    var basis_now: Basis = global_transform.basis
    fwd = -basis_now.z
    var right: Vector3 = basis_now.x
    var horiz := Vector3(velocity.x, 0.0, velocity.z)
    var new_h: Vector3 = Phys.step_velocity(horiz, fwd, right, t, hb, drive, spec, delta)
    velocity.x = new_h.x
    velocity.z = new_h.z
    if not is_on_floor():
        velocity.y -= GRAVITY * delta
    else:
        velocity.y = 0.0

    var pre_h: float = new_h.length()
    move_and_slide()
    var post_h: float = Vector3(velocity.x, 0.0, velocity.z).length()
    speed = velocity.x * fwd.x + velocity.z * fwd.z

    # 3) الاصطدام: فقدان السرعة المفاجئ يؤذي السيارة، وإن كان فيها سائق يؤذيه
    var lost: float = pre_h - post_h
    var dmg: float = Phys.crash_damage(lost)
    if dmg > 0.0:
        if occupied and lost > CRASH_MIN:
            crashed.emit(lost)
        take_damage(dmg)

    # 4) مظهر: توجيه العجلات الأمامية، دوران العجلات، وميلان الهيكل
    for p in _front_pivots:
        p.rotation.y = lerpf(p.rotation.y, -st * 0.45, minf(1.0, 12.0 * delta))
    for w in _wheels:
        w.rotation.x -= speed * delta / 0.38
    var long_acc: float = (speed - _prev_speed) / maxf(delta, 0.0001)
    _prev_speed = speed
    var lat_acc: float = speed * _yaw_now
    var k: float = minf(1.0, 6.0 * delta)
    _body.rotation.x = lerpf(_body.rotation.x, clampf(long_acc * 0.0025, -0.05, 0.05), k)
    _body.rotation.z = lerpf(_body.rotation.z, clampf(lat_acc * 0.003, -0.07, 0.07), k)
