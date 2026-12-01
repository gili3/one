extends Node3D
## نقطة بداية اللعبة: إعدادات الأداء + تحميل/حفظ التقدم + مشهد اختبار بسيط.

const SaveService = preload("res://scripts/save/save_service.gd")

var _save: Dictionary = {}
var _cube: MeshInstance3D
var _label: Label
var _fps: float = 60.0


func _ready() -> void:
    Engine.max_fps = 60
    DisplayServer.screen_set_keep_on(true)
    _save = SaveService.load_game()
    _build_world()
    _build_ui()
    var timer := Timer.new()
    timer.wait_time = 30.0
    timer.autostart = true
    timer.timeout.connect(_autosave)
    add_child(timer)


func _build_world() -> void:
    var cam := Camera3D.new()
    cam.position = Vector3(0, 1.5, 5)
    add_child(cam)

    var light := DirectionalLight3D.new()
    light.rotation_degrees = Vector3(-50, 30, 0)
    add_child(light)

    _cube = MeshInstance3D.new()
    _cube.mesh = BoxMesh.new()
    _cube.position = Vector3(0, 1, 0)
    add_child(_cube)

    var env := Environment.new()
    env.background_mode = Environment.BG_COLOR
    env.background_color = Color(0.07, 0.12, 0.2)
    env.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
    env.ambient_light_color = Color(0.5, 0.5, 0.6)
    var world_env := WorldEnvironment.new()
    world_env.environment = env
    add_child(world_env)


func _build_ui() -> void:
    var layer := CanvasLayer.new()
    add_child(layer)
    _label = Label.new()
    _label.set_anchors_and_offsets_preset(Control.PRESET_TOP_WIDE)
    _label.offset_left = 30
    _label.offset_right = -30
    _label.offset_top = 30
    _label.add_theme_font_size_override("font_size", 44)
    layer.add_child(_label)


func _process(delta: float) -> void:
    _fps = lerpf(_fps, float(Engine.get_frames_per_second()), 0.1)
    _save["play_time"] = float(_save.get("play_time", 0.0)) + delta
    _cube.rotate_y(deg_to_rad(45.0) * delta)
    _label.text = "مدينة النور\nالإطارات: %d\nالمال: %d" % [int(_fps), int(_save.get("money", 0))]


func _autosave() -> void:
    SaveService.save_game(_save)


func _notification(what: int) -> void:
    if what == NOTIFICATION_APPLICATION_PAUSED or what == NOTIFICATION_WM_CLOSE_REQUEST:
        SaveService.save_game(_save)
