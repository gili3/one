extends CharacterBody3D
## اللاعب: مشي، جري، قفز. الاتجاه نسبة لاتجاه الكاميرا. الشكل من character_model.gd
## وإذا فشل تحميله يظهر شكل كبسولة بسيط بدلاً منه.

const WALK_SPEED := 4.0
const RUN_SPEED := 8.0
const JUMP_VELOCITY := 7.0
const ACCEL := 12.0
const GRAVITY := 20.0
const TURN_SPEED := 10.0
const AIR_ACCEL := 4.0            # تحكم أضعف في الهواء
const COYOTE_TIME := 0.10         # يُسمح بالقفز لحظة بعد مغادرة الحافة
const JUMP_BUFFER := 0.12         # يُحفظ ضغط القفز لحظة قبل الهبوط
const FALL_SAFE_SPEED := 13.0     # أقصى سرعة سقوط بلا ضرر (~4 أمتار)
const FALL_DAMAGE_PER_MS := 8.0   # ضرر لكل م/ث فوق الحد الآمن

const Vitals = preload("res://scripts/player/vitals.gd")

var controls = null  # عناصر اللمس (touch_controls.gd)
var cam_rig = null   # الكاميرا (third_person_camera.gd)

var vitals = Vitals.new()

var _model: Node3D
var _character = null
var _coyote: float = 0.0
var _jump_buffer: float = 0.0
var _was_on_floor: bool = true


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


func take_damage(amount: float) -> void:
    if vitals.dead:
        return
    vitals.take_damage(amount)
    EventBus.health_changed.emit(vitals.health, vitals.armor)
    if vitals.dead:
        EventBus.player_died.emit()


func respawn(pos: Vector3) -> void:
    vitals.reset()
    global_position = pos
    velocity = Vector3.ZERO
    EventBus.health_changed.emit(vitals.health, vitals.armor)
    EventBus.player_respawned.emit()


func emit_health() -> void:
    EventBus.health_changed.emit(vitals.health, vitals.armor)


func _physics_process(delta: float) -> void:
    var move_input := Vector2.ZERO
    var running := false
    if controls != null:
        if controls.consume_jump():
            _jump_buffer = JUMP_BUFFER
        if not vitals.dead:
            move_input = controls.move_vector
            running = controls.running
    if vitals.dead:
        _jump_buffer = 0.0

    var yaw := 0.0
    if cam_rig != null:
        yaw = cam_rig.yaw

    var on_floor := is_on_floor()
    var dir: Vector3 = Basis(Vector3.UP, yaw) * Vector3(move_input.x, 0.0, move_input.y)
    var speed := RUN_SPEED if running else WALK_SPEED
    var target_vel := dir * speed
    var blend := minf(1.0, (ACCEL if on_floor else AIR_ACCEL) * delta)
    velocity.x = lerpf(velocity.x, target_vel.x, blend)
    velocity.z = lerpf(velocity.z, target_vel.z, blend)

    _jump_buffer = maxf(0.0, _jump_buffer - delta)
    _coyote = COYOTE_TIME if on_floor else maxf(0.0, _coyote - delta)

    if not on_floor:
        velocity.y -= GRAVITY * delta
    if _jump_buffer > 0.0 and _coyote > 0.0:
        velocity.y = JUMP_VELOCITY
        _jump_buffer = 0.0
        _coyote = 0.0

    var pre_vy: float = velocity.y
    move_and_slide()

    # ضرر السقوط عند الهبوط بسرعة عالية
    if is_on_floor() and not _was_on_floor and pre_vy < -FALL_SAFE_SPEED:
        take_damage((-pre_vy - FALL_SAFE_SPEED) * FALL_DAMAGE_PER_MS)
    _was_on_floor = is_on_floor()

    if dir.length() > 0.1:
        var target_yaw := atan2(-dir.x, -dir.z)
        _model.rotation.y = lerp_angle(_model.rotation.y, target_yaw, minf(1.0, TURN_SPEED * delta))

    if _character != null:
        _character.animate(Vector2(velocity.x, velocity.z).length(), is_on_floor(), delta)
