extends Node3D
## كاميرا Third Person: تتبع الهدف وتدور بسحب الإصبع، مع SpringArm لتفادي الاختراق.

const DISTANCE := 5.0
const SENS := 0.004
const PITCH_MIN := -1.309  # -75 درجة
const PITCH_MAX := -0.087  # -5 درجات

var target: Node3D = null
var controls = null
var yaw: float = 0.0
var pitch: float = -0.45

var _arm: SpringArm3D
var _cam: Camera3D


func _ready() -> void:
    _arm = SpringArm3D.new()
    _arm.spring_length = DISTANCE
    _arm.margin = 0.3
    add_child(_arm)

    _cam = Camera3D.new()
    _cam.far = 500.0
    _arm.add_child(_cam)
    _cam.current = true


func exclude_body(body: CollisionObject3D) -> void:
    _arm.add_excluded_object(body.get_rid())


func _process(delta: float) -> void:
    if controls != null:
        var look: Vector2 = controls.consume_look()
        yaw -= look.x * SENS
        pitch = clampf(pitch - look.y * SENS, PITCH_MIN, PITCH_MAX)

    if target != null:
        var goal := target.global_position + Vector3(0.0, 1.5, 0.0)
        global_position = global_position.lerp(goal, minf(1.0, 12.0 * delta))

    rotation = Vector3(pitch, yaw, 0.0)
