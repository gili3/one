extends Control
## لوحة الإعدادات: الجودة وسقف الإطارات. تُستخدم في القائمة الرئيسية وداخل اللعب (إيقاف مؤقت).

signal closed
signal go_menu

var in_game: bool = false

var _quality_btn: Button
var _fps_btn: Button
var _touch_btn: Button


func _ready() -> void:
    process_mode = Node.PROCESS_MODE_ALWAYS
    set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
    mouse_filter = Control.MOUSE_FILTER_STOP

    var dim := ColorRect.new()
    dim.color = Color(0.0, 0.0, 0.0, 0.7)
    dim.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
    dim.mouse_filter = Control.MOUSE_FILTER_IGNORE
    add_child(dim)

    var box := VBoxContainer.new()
    box.set_anchors_and_offsets_preset(Control.PRESET_CENTER)
    box.custom_minimum_size = Vector2(560.0, 0.0)
    box.offset_left = -280.0
    box.offset_right = 280.0
    box.offset_top = -300.0
    box.offset_bottom = 300.0
    box.add_theme_constant_override("separation", 22)
    add_child(box)

    var title := Label.new()
    title.text = Loc.t("settings")
    title.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
    title.add_theme_font_size_override("font_size", 52)
    box.add_child(title)

    _quality_btn = _make_button(box, _on_quality)
    _fps_btn = _make_button(box, _on_fps)
    _touch_btn = _make_button(box, _on_touch_scale)
    if in_game:
        var menu_btn := _make_button(box, _on_menu)
        menu_btn.text = Loc.t("main_menu")
    var close_btn := _make_button(box, _on_close)
    close_btn.text = Loc.t("close")

    EventBus.quality_changed.connect(_refresh)
    EventBus.fps_cap_changed.connect(_refresh)
    EventBus.touch_scale_changed.connect(_refresh)
    _refresh(0)


func _make_button(parent: Control, handler: Callable) -> Button:
    var b := Button.new()
    b.custom_minimum_size = Vector2(0.0, 96.0)
    b.focus_mode = Control.FOCUS_NONE
    b.add_theme_font_size_override("font_size", 36)
    b.pressed.connect(handler)
    parent.add_child(b)
    return b


func _refresh(_value) -> void:
    _quality_btn.text = Loc.tf("quality", [Loc.t("quality_%d" % GameSettings.quality)])
    _fps_btn.text = Loc.tf("fps_cap", [GameSettings.fps_cap])
    _touch_btn.text = Loc.tf("touch_scale", [int(round(GameSettings.touch_scale * 100.0))])


func _on_quality() -> void:
    GameSettings.cycle_quality()


func _on_fps() -> void:
    GameSettings.toggle_fps_cap()


func _on_touch_scale() -> void:
    GameSettings.cycle_touch_scale()


func _on_menu() -> void:
    go_menu.emit()


func _on_close() -> void:
    closed.emit()
