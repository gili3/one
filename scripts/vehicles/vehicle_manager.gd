extends Node
## يوزّع السيارات في المدينة ويتحكم بالركوب والنزول والقيادة (يمين الشاشة: زر ركوب/نزول).
## القيادة: العصا لليسار (فوق = تسارع، تحت = فرامل/رجوع، يمين/يسار = توجيه).

var player = null
var rig = null
var touch = null
var daynight = null
var ui_layer: CanvasLayer = null
var failed: PackedStringArray = PackedStringArray()

var _cars: Array = []
var _car = null
var _btn: Button
var _speed_label: Label
var _light_t: float = 0.0


func _ready() -> void:
    var car_s = load("res://scripts/vehicles/car.gd")
    if car_s == null or not (car_s is Script) or not car_s.can_instantiate():
        failed.append("car.gd")
        return

    # [x, z, زاوية الدوران بالدرجات, اللون]
    var spawns: Array = [
        [4.5, 22.0, 0.0, Color(0.75, 0.1, 0.1)],
        [-4.5, 48.0, 180.0, Color(0.92, 0.92, 0.92)],
        [4.5, -30.0, 0.0, Color(0.08, 0.08, 0.09)],
        [-4.5, -62.0, 180.0, Color(0.6, 0.62, 0.66)],
        [35.0, 4.5, -90.0, Color(0.1, 0.25, 0.6)],
        [-35.0, -4.5, 90.0, Color(0.8, 0.65, 0.3)],
        [70.0, -4.5, 90.0, Color(0.15, 0.4, 0.25)],
        [-70.0, 4.5, -90.0, Color(0.5, 0.15, 0.4)],
    ]
    for s in spawns:
        var car = car_s.new()
        car.body_color = s[3]
        car.position = Vector3(float(s[0]), 0.1, float(s[1]))
        car.rotation.y = deg_to_rad(float(s[2]))
        add_child(car)
        _cars.append(car)

    if ui_layer != null:
        var vp: Vector2 = get_viewport().get_visible_rect().size
        _btn = Button.new()
        _btn.size = Vector2(240.0, 90.0)
        _btn.position = Vector2(vp.x - 330.0, vp.y - 480.0)
        _btn.focus_mode = Control.FOCUS_NONE
        _btn.add_theme_font_size_override("font_size", 34)
        _btn.visible = false
        _btn.pressed.connect(_on_btn)
        ui_layer.add_child(_btn)
        if touch != null:
            touch.exclusion_rects.append(Rect2(_btn.position, _btn.size))

        _speed_label = Label.new()
        _speed_label.position = Vector2(vp.x * 0.5 - 200.0, vp.y - 130.0)
        _speed_label.size = Vector2(400.0, 70.0)
        _speed_label.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
        _speed_label.add_theme_font_size_override("font_size", 44)
        _speed_label.visible = false
        ui_layer.add_child(_speed_label)


func _nearest_car():
    var best = null
    var best_d: float = 4.0
    for c in _cars:
        var d: float = player.global_position.distance_to(c.global_position)
        if d < best_d:
            best_d = d
            best = c
    return best


func _on_btn() -> void:
    if _car != null:
        _exit()
    else:
        var c = _nearest_car()
        if c != null:
            _enter(c)


func _enter(car) -> void:
    _car = car
    car.occupied = true
    player.visible = false
    player.set_physics_process(false)
    player.collision_layer = 0
    player.collision_mask = 0
    if rig != null:
        rig.target = car
        rig.exclude_body(car)
        rig._arm.spring_length = 9.0
    _btn.text = "نزول"
    _btn.visible = true
    _speed_label.visible = true


func _exit() -> void:
    var pos: Vector3 = _car.exit_position()
    _car.occupied = false
    _car.throttle = 0.0
    _car.steer = 0.0
    player.global_position = pos
    player.velocity = Vector3.ZERO
    player.visible = true
    player.set_physics_process(true)
    player.collision_layer = 1
    player.collision_mask = 1
    if rig != null:
        rig.target = player
        rig._arm.spring_length = 5.0
    if touch != null:
        touch.consume_jump()
    _car = null
    _speed_label.visible = false


func _process(delta: float) -> void:
    if player == null or _cars.size() == 0:
        return

    if _car != null:
        var mv := Vector2.ZERO
        if touch != null:
            mv = touch.move_vector
        _car.throttle = -mv.y
        _car.steer = mv.x
        player.global_position = _car.global_position
        var spd: float = _car.speed
        if absf(spd) > 3.0 and rig != null:
            rig.yaw = lerp_angle(rig.yaw, _car.rotation.y, minf(1.0, 1.4 * delta))
        _speed_label.text = "السرعة: %d كم/س" % int(absf(spd) * 3.6)
    elif _btn != null:
        var near = _nearest_car()
        _btn.visible = near != null
        _btn.text = "ركوب"

    _light_t += delta
    if _light_t > 1.0:
        _light_t = 0.0
        var on: bool = false
        if daynight != null:
            var h: float = daynight.hour
            on = h < 6.5 or h > 17.5
        for c in _cars:
            c.set_lights(on)
