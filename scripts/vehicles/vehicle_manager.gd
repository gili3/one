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
var _excluded: Dictionary = {}
var _exit_shape: CapsuleShape3D = null
var _btn: Button
var _speed_label: Label
var _light_t: float = 0.0
var _wrecks: Dictionary = {}  # سيارة محطّمة → ثواني حتى تعود سليمة في مكانها

const WRECK_RESPAWN := 90.0
const Phys = preload("res://scripts/vehicles/vehicle_physics.gd")


func _ready() -> void:
    var car_s = load("res://scripts/vehicles/car.gd")
    if car_s == null or not (car_s is Script) or not car_s.can_instantiate():
        failed.append("car.gd")
        return

    # مواضع السيارات وألوانها من data/vehicles.json
    for s in DB.vehicles:
        var car = car_s.new()
        car.body_color = Color.html(str(s.get("color", "#bf1a1a")))
        var tname: String = str(s.get("type", "sedan"))
        var tdata = DB.vehicle_types.get(tname, {})
        car.spec = Phys.make_spec(tdata if typeof(tdata) == TYPE_DICTIONARY else {})
        car.position = Vector3(float(s.get("x", 0.0)), 0.1, float(s.get("z", 0.0)))
        car.rotation.y = deg_to_rad(float(s.get("heading", 0.0)))
        car.home_transform = Transform3D(Basis(Vector3.UP, car.rotation.y), car.position)
        add_child(car)
        car.crashed.connect(_on_car_crashed.bind(car))
        car.wrecked.connect(_on_car_wrecked.bind(car))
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
            touch.exclusion_controls.append(_btn)

        _speed_label = Label.new()
        _speed_label.position = Vector2(vp.x * 0.5 - 200.0, vp.y - 190.0)
        _speed_label.size = Vector2(400.0, 120.0)
        _speed_label.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
        _speed_label.add_theme_font_size_override("font_size", 38)
        _speed_label.visible = false
        ui_layer.add_child(_speed_label)
        get_viewport().size_changed.connect(_layout_ui)
    EventBus.player_died.connect(_on_player_died)


func _layout_ui() -> void:
    # إعادة وضع الأزرار عند تغيّر حجم الشاشة (تدوير، شاشة قابلة للطي، تغيير الدقة)
    var vp: Vector2 = get_viewport().get_visible_rect().size
    if _btn != null:
        _btn.position = Vector2(vp.x - 330.0, vp.y - 480.0)
    if _speed_label != null:
        _speed_label.position = Vector2(vp.x * 0.5 - 200.0, vp.y - 190.0)


func _on_car_crashed(intensity: float, car) -> void:
    # الضرر يقع على اللاعب فقط عندما يكون هو السائق
    if car == _car and player != null:
        player.take_damage((intensity - car.CRASH_MIN) * 3.0 + 5.0)


func _on_car_wrecked(car) -> void:
    _wrecks[car] = WRECK_RESPAWN
    # السائق يُطرد من السيارة المحطّمة ويتأذى قليلاً
    if car == _car:
        _exit()
        if player != null:
            player.take_damage(10.0)


func _on_player_died() -> void:
    if _car != null:
        _exit()


func _nearest_car():
    var best = null
    var best_d: float = 3.5
    for c in _cars:
        if c.is_wrecked:
            continue
        var d: float = c.distance_from(player.global_position)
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
        if not _excluded.has(car):
            _excluded[car] = true
            rig.exclude_body(car)
        create_tween().tween_property(rig._arm, "spring_length", 9.0, 0.4)
    if touch != null:
        touch.driving = true
    _btn.text = Loc.t("car_exit")
    _btn.visible = true
    _speed_label.visible = true
    EventBus.vehicle_entered.emit(car)


## يبحث عن مكان خالٍ للنزول: يمين السيارة ثم يسارها ثم خلفها ثم أمامها.
## إن لم يجد مكاناً خالياً يرجع للموضع الافتراضي (يمين السيارة).
func _find_exit_position(car) -> Vector3:
    if _exit_shape == null:
        _exit_shape = CapsuleShape3D.new()
        _exit_shape.radius = 0.4
        _exit_shape.height = 1.8
    var b: Basis = car.global_transform.basis
    var base: Vector3 = car.global_position + Vector3(0.0, 0.3, 0.0)
    var candidates: Array = [
        base + b.x * 2.6,
        base - b.x * 2.6,
        base + b.z * 3.8,
        base - b.z * 3.8,
    ]
    var space: PhysicsDirectSpaceState3D = car.get_world_3d().direct_space_state
    for c in candidates:
        var q := PhysicsShapeQueryParameters3D.new()
        q.shape = _exit_shape
        q.transform = Transform3D(Basis.IDENTITY, (c as Vector3) + Vector3(0.0, 0.9, 0.0))
        q.collision_mask = 1
        var ex: Array[RID] = [car.get_rid()]
        q.exclude = ex
        if space.intersect_shape(q, 1).is_empty():
            return c
    return candidates[0]


func _exit() -> void:
    var pos: Vector3 = _find_exit_position(_car)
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
        create_tween().tween_property(rig._arm, "spring_length", 5.0, 0.4)
    if touch != null:
        touch.driving = false
        touch.jump_held = false
        touch.consume_jump()
    _car.handbrake = false
    var left_car = _car
    _car = null
    _speed_label.visible = false
    EventBus.vehicle_exited.emit(left_car)


func _process(delta: float) -> void:
    if player == null or _cars.size() == 0:
        return

    # لوحة المفاتيح / يد التحكم: زر التفاعل (E أو Y) للركوب والنزول
    if _btn != null and not player.vitals.dead and Input.is_action_just_pressed("interact"):
        if _car != null or _nearest_car() != null:
            _on_btn()

    if _car != null:
        var mv := Vector2.ZERO
        if touch != null:
            mv = touch.move_vector
        _car.throttle = -mv.y
        _car.steer = mv.x
        _car.handbrake = Input.is_action_pressed("handbrake") or (touch != null and touch.jump_held)
        player.global_position = _car.global_position
        var spd: float = _car.speed
        if absf(spd) > 3.0 and rig != null:
            rig.yaw = lerp_angle(rig.yaw, _car.rotation.y, minf(1.0, 1.4 * delta))
        _speed_label.text = Loc.tf("hud_speed", [int(absf(spd) * 3.6)]) + "\n" + Loc.tf("hud_car_health", [int(ceilf(_car.health_fraction() * 100.0))])
    elif _btn != null:
        var near = _nearest_car()
        _btn.visible = near != null
        _btn.text = Loc.t("car_enter")

    _tick_wrecks(delta)

    _light_t += delta
    if _light_t > 1.0:
        _light_t = 0.0
        var on: bool = false
        if daynight != null:
            var h: float = daynight.hour
            on = h < 6.5 or h > 17.5
        for c in _cars:
            c.set_lights(on)


## السيارة المحطّمة تعود سليمة في مكانها الأصلي بعد WRECK_RESPAWN ثانية (إن لم يكن اللاعب قريباً منها).
func _tick_wrecks(delta: float) -> void:
    for c in _wrecks.keys():
        if not is_instance_valid(c):
            _wrecks.erase(c)
            continue
        _wrecks[c] -= delta
        if _wrecks[c] > 0.0:
            continue
        if player != null and player.global_position.distance_to(c.home_transform.origin) < 15.0:
            _wrecks[c] = 5.0  # لا تظهر أمام اللاعب مباشرة
            continue
        c.global_transform = c.home_transform
        c.repair()
        _wrecks.erase(c)


## سقوط خارج الأرض: السيارة التي يقودها اللاعب تعود لمكانها الأصلي (يتبعها اللاعب تلقائياً).
func recover_from_fall() -> void:
    if _car == null:
        return
    _car.global_transform = _car.home_transform
    _car.velocity = Vector3.ZERO
    _car.speed = 0.0


func cars() -> Array:
    return _cars


func is_driving() -> bool:
    return _car != null


## أقرب مسافة (م) إلى سيارة سليمة، أو -1 إن لم توجد.
func nearest_car_distance(from: Vector3) -> float:
    var best: float = -1.0
    for c in _cars:
        if c.is_wrecked:
            continue
        var d: float = c.distance_from(from)
        if best < 0.0 or d < best:
            best = d
    return best
