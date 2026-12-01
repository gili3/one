extends CharacterBody3D
## اللاعب: مشي، جري، قفز. الاتجاه نسبة لاتجاه الكاميرا. الشكل من character_model.gd
## وإذا فشل تحميله يظهر شكل كبسولة بسيط بدلاً منه.

const WALK_SPEED := 4.0
const RUN_SPEED := 8.0
const JUMP_VELOCITY := 7.0
const ACCEL := 12.0
const GRAVITY := 20.0
const TURN_SPEED := 10.0

var controls = null  # عناصر اللمس (touch_controls.gd)
var cam_rig = null   # الكاميرا (third_person_camera.gd)

var _model: Node3D
var _character = null


func _ready() -> void:
    var shape := CollisionShape3D.new()
    var capsule := CapsuleShape3D.new()
    capsule.radius = 0.4
    capsule.height = 1.8
    shape.shape = capsule
    shape.position = Vector3(0.0, 0.9, 0.0)
    add_child(shape)

    _model = Node3D.new()
    add_child(_model)

    var char_s = load("res://scripts/player/character_model.gd")
    if char_s != null and char_s is Script and char_s.can_instantiate():
        _character = char_s.new()
        _model.add_child(_character)
    else:
        _build_capsule_body()


func _build_capsule_body() -> void:
    var body := MeshInstance3D.new()
    var body_mesh := CapsuleMesh.new()
    body_mesh.radius = 0.4
    body_mesh.height = 1.8
    body.mesh = body_mesh
    body.position = Vector3(0.0, 0.9, 0.0)
    body.material_override = _make_material(Color(0.15, 0.45, 0.8))
    _model.add_child(body)

    var nose := MeshInstance3D.new()
    var nose_mesh := BoxMesh.new()
    nose_mesh.size = Vector3(0.3, 0.2, 0.3)
    nose.mesh = nose_mesh
    nose.position = Vector3(0.0, 1.45, -0.4)
    nose.material_override = _make_material(Color(0.95, 0.8, 0.2))
    _model.add_child(nose)


func _make_material(color: Color) -> StandardMaterial3D:
    var mat := StandardMaterial3D.new()
    mat.albedo_color = color
    return mat


func _physics_process(delta: float) -> void:
    var move_input := Vector2.ZERO
    var running := false
    var wants_jump := false
    if controls != null:
        move_input = controls.move_vector
        running = controls.running
        wants_jump = controls.consume_jump()

    var yaw := 0.0
    if cam_rig != null:
        yaw = cam_rig.yaw

    var dir: Vector3 = Basis(Vector3.UP, yaw) * Vector3(move_input.x, 0.0, move_input.y)
    var speed := RUN_SPEED if running else WALK_SPEED
    var target_vel := dir * speed
    var blend := minf(1.0, ACCEL * delta)
    velocity.x = lerpf(velocity.x, target_vel.x, blend)
    velocity.z = lerpf(velocity.z, target_vel.z, blend)

    if not is_on_floor():
        velocity.y -= GRAVITY * delta
    elif wants_jump:
        velocity.y = JUMP_VELOCITY

    move_and_slide()

    if dir.length() > 0.1:
        var target_yaw := atan2(-dir.x, -dir.z)
        _model.rotation.y = lerp_angle(_model.rotation.y, target_yaw, minf(1.0, TURN_SPEED * delta))

    if _character != null:
        _character.animate(Vector2(velocity.x, velocity.z).length(), is_on_floor(), delta)
