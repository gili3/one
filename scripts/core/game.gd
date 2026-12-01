extends Node3D
## مشهد اللعب: يبني العالم ويربط الوحدات. تحمّل كل وحدة بشكل آمن: إذا فشلت وحدة (خطأ في الكود)
## تستمر اللعبة بدونها ويظهر اسمها على الشاشة وفي السجل بدل أن تتعطل كلها.
## المال والحفظ في GameState، الإعدادات في GameSettings، النصوص في Loc، والبيانات في DB.

const HUD_LEFT := 320.0  # يبدأ نص الواجهة بعد الخريطة المصغرة (30 + 260 + هامش)

var _label: Label
var _pause_btn: Button
var _panel: Control = null
var _wasted: Label = null
var _touch = null
var _fps: float = 60.0
var _elapsed: float = 0.0
var _low_fps_time: float = 0.0
var _hud_t: float = 0.0
var _stream_t: float = 0.0
var _failed: PackedStringArray = PackedStringArray()

var _env: Environment
var _sun: DirectionalLight3D
var _gfx = null
var _city = null
var _props = null
var _daynight = null
var _minimap = null
var _vehicles = null
var _peds = null
var _player: Node3D = null


func _load_script(path: String):
    var res = load(path)
    if res == null or not (res is Script) or not res.can_instantiate():
        _failed.append(path.get_file())
        return null
    return res


func _ready() -> void:
    DisplayServer.screen_set_keep_on(true)
    GameState.playing = true
    GameState.about_to_save.connect(_on_about_to_save)
    EventBus.quality_changed.connect(_on_quality_changed)
    EventBus.player_died.connect(_on_player_died)

    var gfx_s = _load_script("res://scripts/environment/graphics_pack.gd")
    var city_s = _load_script("res://scripts/world/city_generator.gd")
    var props_s = _load_script("res://scripts/world/street_props.gd")
    var daynight_s = _load_script("res://scripts/environment/day_night.gd")
    var minimap_s = _load_script("res://scripts/ui/minimap.gd")
    var player_s = _load_script("res://scripts/player/player.gd")
    var cam_s = _load_script("res://scripts/camera/third_person_camera.gd")
    var touch_s = _load_script("res://scripts/ui/touch_controls.gd")
    var veh_s = _load_script("res://scripts/vehicles/vehicle_manager.gd")
    var panel_s = _load_script("res://scripts/ui/settings_panel.gd")
    var health_s = _load_script("res://scripts/ui/health_bar.gd")
    var peds_s = _load_script("res://scripts/world/pedestrians.gd")

    _setup_environment()

    if gfx_s != null:
        _gfx = gfx_s.new()
        _gfx.env = _env
        _gfx.sun = _sun
        _gfx.viewport = get_viewport()
        add_child(_gfx)
        _gfx.apply_tier(GameSettings.quality)

    if city_s != null:
        _city = city_s.new()
        add_child(_city)
        # مصادمات ما حول نقطة البداية جاهزة قبل أول إطار (بلا حد للإنشاء)
        _city.update_streaming(_start_position(), -1)

    if props_s != null and _city != null:
        _props = props_s.new()
        add_child(_props)
        _props.build(_city)

    if daynight_s != null:
        _daynight = daynight_s.new()
        _daynight.env = _env
        _daynight.sun = _sun
        _daynight.hour = float(GameState.data.get("hour", 17.0))
        if _gfx != null:
            _daynight.sky_material = _gfx.sky_material
        if _city != null:
            _daynight.building_material = _city.building_material
        if _props != null:
            _daynight.lamp_material = _props.lamp_material
        add_child(_daynight)

    var layer := CanvasLayer.new()
    add_child(layer)

    if touch_s != null:
        _touch = touch_s.new()
        layer.add_child(_touch)

    _label = Label.new()
    _label.set_anchors_and_offsets_preset(Control.PRESET_TOP_WIDE)
    _label.offset_left = HUD_LEFT
    _label.offset_right = -140
    _label.offset_top = 30
    _label.add_theme_font_size_override("font_size", 34)
    layer.add_child(_label)

    if panel_s != null:
        _pause_btn = Button.new()
        _pause_btn.text = "II"
        _pause_btn.focus_mode = Control.FOCUS_NONE
        _pause_btn.add_theme_font_size_override("font_size", 40)
        _pause_btn.anchor_left = 1.0
        _pause_btn.anchor_right = 1.0
        _pause_btn.offset_left = -120.0
        _pause_btn.offset_right = -30.0
        _pause_btn.offset_top = 30.0
        _pause_btn.offset_bottom = 120.0
        _pause_btn.pressed.connect(_on_pause_pressed)
        layer.add_child(_pause_btn)

        _panel = panel_s.new()
        _panel.in_game = true
        _panel.visible = false
        _panel.closed.connect(_on_panel_closed)
        _panel.go_menu.connect(_on_go_menu)
        layer.add_child(_panel)

        if _touch != null:
            _touch.exclusion_controls.append(_pause_btn)
            _touch.exclusion_controls.append(_panel)

    if player_s != null:
        _player = player_s.new()
        _player.position = _start_position()
        add_child(_player)

    var rig = null
    if cam_s != null and _player != null:
        rig = cam_s.new()
        add_child(rig)
        rig.target = _player
        rig.controls = _touch
        rig.global_position = _player.global_position + Vector3(0.0, 1.5, 0.0)
        rig.exclude_body(_player)

    if _player != null:
        _player.controls = _touch
        _player.cam_rig = rig

    if minimap_s != null and _city != null and _player != null:
        _minimap = minimap_s.new()
        _minimap.city = _city
        _minimap.player = _player
        _minimap.cam_rig = rig
        layer.add_child(_minimap)

    if health_s != null:
        layer.add_child(health_s.new())
        if _player != null:
            _player.emit_health()

    _wasted = Label.new()
    _wasted.text = Loc.t("wasted")
    _wasted.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
    _wasted.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
    _wasted.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
    _wasted.add_theme_font_size_override("font_size", 96)
    _wasted.add_theme_color_override("font_color", Color(0.9, 0.15, 0.15))
    _wasted.visible = false
    layer.add_child(_wasted)

    if veh_s != null and _player != null and rig != null:
        _vehicles = veh_s.new()
        _vehicles.player = _player
        _vehicles.rig = rig
        _vehicles.touch = _touch
        _vehicles.daynight = _daynight
        _vehicles.ui_layer = layer
        add_child(_vehicles)
        if _minimap != null:
            _minimap.vehicle_mgr = _vehicles
        for f in _vehicles.failed:
            _failed.append(f)

    if peds_s != null and _city != null and _player != null:
        _peds = peds_s.new()
        _peds.city = _city
        _peds.focus = _player
        add_child(_peds)
        _peds.update_population(true)

    # الوحدة الفاشلة لا توقف اللعبة، لكن يجب ألا تمر بصمت: يظهر الخطأ في السجل
    # (وفي فحص CI الآلي) وليس فقط على الشاشة.
    if _failed.size() > 0:
        push_error("[Game] وحدات فشل تحميلها: " + ", ".join(_failed))


func _exit_tree() -> void:
    GameState.playing = false
    if GameState.about_to_save.is_connected(_on_about_to_save):
        GameState.about_to_save.disconnect(_on_about_to_save)
    if EventBus.quality_changed.is_connected(_on_quality_changed):
        EventBus.quality_changed.disconnect(_on_quality_changed)
    if EventBus.player_died.is_connected(_on_player_died):
        EventBus.player_died.disconnect(_on_player_died)


## موضع البداية: آخر موضع محفوظ إن كان ضمن حدود المدينة وما حولها، وإلا مركز المدينة.
func _start_position() -> Vector3:
    var saved = GameState.data.get("player_pos", [])
    if typeof(saved) == TYPE_ARRAY and saved.size() == 3 and _city != null:
        var x: float = float(saved[0])
        var z: float = float(saved[2])
        var limit: float = _city.half_extent + 200.0
        var p := Vector3(x, maxf(float(saved[1]), 0.1), z)
        # المدينة تغيّرت بين الإصدارات: لا نبدأ داخل مبنى من حفظ قديم
        if absf(x) < limit and absf(z) < limit and not _city.is_solid_at(p):
            return p
    return Vector3(0.0, 0.1, 0.0)


func _on_about_to_save() -> void:
    if _player != null:
        var p: Vector3 = _player.global_position
        GameState.data["player_pos"] = [p.x, p.y, p.z]
    if _daynight != null:
        GameState.data["hour"] = _daynight.hour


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


## الموت: شاشة "تم القضاء عليك" 3 ثوانٍ، ثم عودة لمركز المدينة مع غرامة 10% من المال.
func _on_player_died() -> void:
    _wasted.visible = true
    await get_tree().create_timer(3.0).timeout
    if not is_inside_tree():
        return
    GameState.spend_money(int(GameState.get_money() * 0.1))
    _wasted.visible = false
    if _player != null:
        if _city != null:
            _city.update_streaming(Vector3(0.0, 0.1, 0.0), -1)
        _player.respawn(Vector3(0.0, 0.1, 0.0))


func _recover_from_fall() -> void:
    var spot := Vector3(0.0, 0.5, 0.0)
    if _city != null:
        _city.update_streaming(spot, -1)
    if _vehicles != null:
        _vehicles.recover_from_fall()
    _player.global_position = spot
    if "velocity" in _player:
        _player.velocity = Vector3.ZERO


func _on_quality_changed(tier: int) -> void:
    if _gfx != null:
        _gfx.apply_tier(tier)
    _low_fps_time = 0.0


func _on_pause_pressed() -> void:
    _panel.visible = true
    get_tree().paused = true


func _on_panel_closed() -> void:
    _panel.visible = false
    get_tree().paused = false
    GameSettings.save()


func _on_go_menu() -> void:
    get_tree().paused = false
    GameState.save()
    get_tree().change_scene_to_file("res://scenes/menu.tscn")


func _process(delta: float) -> void:
    _elapsed += delta
    _fps = lerpf(_fps, float(Engine.get_frames_per_second()), 0.1)

    # خفض الجودة تلقائياً إذا بقي الأداء ضعيفاً (أقل من 30 إطاراً لمدة 8 ثوانٍ).
    # مع سقف 30 إطاراً تكون العتبة 28 لأن المتوسط لن يتجاوز 30 أصلاً.
    var floor_fps: float = 28.0 if GameSettings.fps_cap <= 30 else 30.0
    if _gfx != null and GameSettings.quality > 0 and _elapsed > 6.0:
        if _fps < floor_fps:
            _low_fps_time += delta
            if _low_fps_time > 8.0:
                GameSettings.set_quality(GameSettings.quality - 1)
                _low_fps_time = 0.0
        else:
            _low_fps_time = 0.0

    # حماية من السقوط خارج حافة الأرض (4000×4000): عودة لمركز المدينة
    if _player != null and _player.global_position.y < -40.0:
        _recover_from_fall()

    # بث مصادمات المدينة حول اللاعب (أو السيارة التي يقودها) 4 مرات في الثانية
    _stream_t += delta
    if _stream_t >= 0.25 and _city != null and _player != null:
        _stream_t = 0.0
        _city.update_streaming(_player.global_position)

    # تحديث النص 4 مرات في الثانية فقط (بدل بناء نص جديد كل إطار)
    _hud_t += delta
    if _hud_t < 0.25:
        return
    _hud_t = 0.0

    var lines: PackedStringArray = PackedStringArray()
    if _daynight != null:
        lines.append(Loc.tf("hud_time", [_daynight.time_text()]))
    if _city != null and _player != null:
        lines.append(_city.district_name_at(_player.global_position))
    if _vehicles != null and _player != null and not _vehicles.is_driving():
        var nd: float = _vehicles.nearest_car_distance(_player.global_position)
        if nd >= 0.0:
            lines.append(Loc.tf("hud_nearest_car", [int(nd)]))
    lines.append(Loc.tf("hud_fps", [int(_fps)]))
    lines.append(Loc.tf("hud_money", [GameState.get_money()]))
    if _failed.size() > 0:
        lines.append(Loc.tf("hud_failed", [", ".join(_failed)]))
    # شاشة تشخيص (نسخ التطوير فقط): نداءات الرسم، الكائنات، الذاكرة
    if OS.is_debug_build():
        lines.append(Loc.tf("hud_debug", [
            int(Performance.get_monitor(Performance.RENDER_TOTAL_DRAW_CALLS_IN_FRAME)),
            int(Performance.get_monitor(Performance.RENDER_TOTAL_OBJECTS_IN_FRAME)),
            int(Performance.get_monitor(Performance.OBJECT_NODE_COUNT)),
            int(Performance.get_monitor(Performance.MEMORY_STATIC) / 1048576.0),
            _city.live_chunk_count() if _city != null else 0,
        ]))
    _label.text = "\n".join(lines)
