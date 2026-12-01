extends CharacterBody3D
## سيارة أركيد: تسارع، فرامل، رجوع، توجيه، وتصادم مع المباني. العجلات تدور وتنعطف.

const MAX_SPEED := 30.0
const REVERSE_MAX := 8.0
const ACCEL := 12.0
const BRAKE := 24.0
const DRAG := 3.0
const STEER_RATE := 1.7
const GRAVITY := 25.0

var throttle: float = 0.0
var steer: float = 0.0
var occupied: bool = false
var speed: float = 0.0
var body_color: Color = Color(0.75, 0.1, 0.1)

var _wheels: Array = []
var _front_pivots: Array = []
var _head_mat: StandardMaterial3D
var _tail_mat: StandardMaterial3D


func _ready() -> void:
    var shape := CollisionShape3D.new()
    var box := BoxShape3D.new()
    box.size = Vector3(1.9, 1.4, 4.3)
    shape.shape = box
    shape.position = Vector3(0.0, 0.7, 0.0)
    add_child(shape)

    var paint := StandardMaterial3D.new()
    paint.albedo_color = body_color
    paint.metallic = 0.5
    paint.roughness = 0.35
    var glass := StandardMaterial3D.new()
    glass.albedo_color = Color(0.1, 0.14, 0.18)
    glass.metallic = 0.6
    glass.roughness = 0.1

    _add_box(Vector3(1.9, 0.65, 4.3), Vector3(0.0, 0.65, 0.0), paint)
    _add_box(Vector3(1.65, 0.55, 2.1), Vector3(0.0, 1.2, 0.25), glass)
    _add_box(Vector3(1.6, 0.06, 1.9), Vector3(0.0, 1.5, 0.25), paint)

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
            spin.add_child(mi)
            _wheels.append(spin)
            if sz == 0:
                _front_pivots.append(pivot)


func _add_box(size: Vector3, pos: Vector3, mat: Material) -> void:
    var mi := MeshInstance3D.new()
    var mesh := BoxMesh.new()
    mesh.size = size
    mi.mesh = mesh
    mi.material_override = mat
    mi.position = pos
    add_child(mi)


func set_lights(on: bool) -> void:
    if _head_mat == null:
        return
    _head_mat.emission_energy_multiplier = 3.0 if on else 0.0
    _tail_mat.emission_energy_multiplier = 2.0 if on else 0.4


func exit_position() -> Vector3:
    return global_position + global_transform.basis.x * 2.6 + Vector3(0.0, 0.3, 0.0)


func _physics_process(delta: float) -> void:
    var t: float = throttle if occupied else 0.0
    var drag: float = DRAG if occupied else BRAKE
    if t > 0.05:
        speed = move_toward(speed, MAX_SPEED * t, (ACCEL if speed >= 0.0 else BRAKE) * delta)
    elif t < -0.05:
        speed = move_toward(speed, REVERSE_MAX * t, (BRAKE if speed > 0.0 else ACCEL * 0.6) * delta)
    else:
        speed = move_toward(speed, 0.0, drag * delta)

    var steer_in: float = steer if occupied else 0.0
    var grip: float = clampf(absf(speed) / 5.0, 0.0, 1.0)
    var high_speed_damp: float = 1.0 - 0.45 * clampf(absf(speed) / MAX_SPEED, 0.0, 1.0)
    rotation.y -= steer_in * STEER_RATE * grip * high_speed_damp * signf(speed) * delta

    for p in _front_pivots:
        p.rotation.y = lerpf(p.rotation.y, -steer_in * 0.45, minf(1.0, 12.0 * delta))

    var fwd: Vector3 = -global_transform.basis.z
    velocity.x = fwd.x * speed
    velocity.z = fwd.z * speed
    if not is_on_floor():
        velocity.y -= GRAVITY * delta
    else:
        velocity.y = 0.0
    move_and_slide()
    speed = Vector3(velocity.x, 0.0, velocity.z).dot(fwd)

    for w in _wheels:
        w.rotation.x -= speed * delta / 0.38
