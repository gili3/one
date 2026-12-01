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
