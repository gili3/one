extends Control
## القائمة الرئيسية: ابدأ اللعب، الإعدادات. التحميل يمر بشاشة "جارٍ التحميل" قبل مشهد اللعب،
## لأن توليد المدينة يوقف الإطارات لحظات (سيُستبدل بتحميل تدريجي في مرحلة العالم المفتوح).

const GAME_SCENE := "res://scenes/game.tscn"

var _box: VBoxContainer
var _loading: Label
var _panel: Control = null


func _ready() -> void:
    set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)

    var bg := ColorRect.new()
    bg.color = Color(0.08, 0.1, 0.16)
    bg.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
    add_child(bg)

    _box = VBoxContainer.new()
    _box.set_anchors_and_offsets_preset(Control.PRESET_CENTER)
    _box.offset_left = -280.0
    _box.offset_right = 280.0
    _box.offset_top = -260.0
    _box.offset_bottom = 260.0
    _box.add_theme_constant_override("separation", 26)
    add_child(_box)

    var title := Label.new()
    title.text = Loc.t("game_title")
    title.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
    title.add_theme_font_size_override("font_size", 90)
    _box.add_child(title)

    var has_progress: bool = float(GameState.data.get("play_time", 0.0)) > 1.0
    _box.add_child(_make_button(Loc.t("continue") if has_progress else Loc.t("play"), _on_play))
    _box.add_child(_make_button(Loc.t("settings"), _on_settings))

    _loading = Label.new()
    _loading.text = Loc.t("loading")
    _loading.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
    _loading.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
    _loading.add_theme_font_size_override("font_size", 56)
    _loading.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
    _loading.visible = false
    add_child(_loading)


func _make_button(text: String, handler: Callable) -> Button:
    var b := Button.new()
    b.text = text
    b.custom_minimum_size = Vector2(0.0, 110.0)
    b.focus_mode = Control.FOCUS_NONE
    b.add_theme_font_size_override("font_size", 44)
    b.pressed.connect(handler)
    return b


func _on_play() -> void:
    _box.visible = false
    _loading.visible = true
    # ننتظر إطارين ليظهر نص التحميل قبل أن يتجمد العرض أثناء بناء المدينة
    await get_tree().process_frame
    await get_tree().process_frame
    get_tree().change_scene_to_file(GAME_SCENE)


func _on_settings() -> void:
    if _panel == null:
        var s = load("res://scripts/ui/settings_panel.gd")
        _panel = s.new()
        _panel.closed.connect(_on_settings_closed)
        add_child(_panel)
    _panel.visible = true


func _on_settings_closed() -> void:
    _panel.visible = false
    GameSettings.save()
