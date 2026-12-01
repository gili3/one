extends Control
## عصا حركة عائمة (يسار) + سحب للكاميرا (يمين) + زر قفز + زر جري.

const JOY_RADIUS := 130.0
const KNOB_RADIUS := 55.0
const BTN_RADIUS := 95.0
const SPLIT := 0.4  # الجزء الأيسر من الشاشة لعصا الحركة
const DEAD_ZONE := 0.15
const STICK_LOOK_SPEED := 900.0  # بكسل/ثانية عند دفع العصا الأيمن كاملاً

var move_vector := Vector2.ZERO
var exclusion_rects: Array = []
## أزرار حقيقية (Control) نتجاهل اللمس فوقها. تُقرأ مساحتها لحظياً فتتبع تغيّر
## حجم الشاشة وتُهمل عند إخفائها (بدل مستطيل ثابت يبقى "ميتاً" حتى وهو مخفي).
var exclusion_controls: Array = []
var jump_held := false  # الزر مضغوط الآن (يُستخدم كفرامل يد أثناء القيادة)
var driving := false:   # أثناء القيادة يتحول زر القفز إلى فرامل يد
    set(v):
        driving = v
        queue_redraw()
var running := false  # جري: تبديل باللمس أو ضغط مستمر بالمفتاح/اليد

var _move_index := -1
var _look_index := -1
var _jump_index := -1
var _run_index := -1
var _joy_center := Vector2.ZERO
var _joy_pos := Vector2.ZERO
var _look_delta := Vector2.ZERO
var _jump_queued := false
var _run_toggle := false
var _font: Font


func _ready() -> void:
    set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
    mouse_filter = Control.MOUSE_FILTER_IGNORE
    _font = Loc.font if Loc.font != null else ThemeDB.fallback_font
    get_viewport().size_changed.connect(queue_redraw)
    EventBus.touch_scale_changed.connect(_on_scale_changed)


func _jr() -> float:
    return JOY_RADIUS * GameSettings.touch_scale


func _kr() -> float:
    return KNOB_RADIUS * GameSettings.touch_scale


func _br() -> float:
    return BTN_RADIUS * GameSettings.touch_scale


func _on_scale_changed(_scale: float) -> void:
    queue_redraw()


## لوحة المفاتيح ويد التحكم: تعمل بجانب اللمس (اللمس له الأولوية أثناء وجود إصبع على العصا).
func _process(delta: float) -> void:
    if _move_index == -1:
        move_vector = Input.get_vector("move_left", "move_right", "move_up", "move_down")
    var look: Vector2 = Input.get_vector("look_left", "look_right", "look_up", "look_down")
    if look != Vector2.ZERO:
        _look_delta += look * STICK_LOOK_SPEED * delta
    if Input.is_action_just_pressed("jump"):
        _jump_queued = true
    running = _run_toggle or Input.is_action_pressed("sprint")


func consume_look() -> Vector2:
    var d := _look_delta
    _look_delta = Vector2.ZERO
    return d


func consume_jump() -> bool:
    var j := _jump_queued
    _jump_queued = false
    return j


func _jump_center() -> Vector2:
    var vp := get_viewport_rect().size
    return Vector2(vp.x - 200.0, vp.y - 200.0)


func _run_center() -> Vector2:
    var vp := get_viewport_rect().size
    return Vector2(vp.x - 430.0, vp.y - 120.0)


func _input(event: InputEvent) -> void:
    if event is InputEventScreenTouch:
        var touch := event as InputEventScreenTouch
        if touch.pressed and not touch.canceled:
            _on_press(touch.index, touch.position)
        else:
            _on_release(touch.index)
    elif event is InputEventScreenDrag:
        var drag := event as InputEventScreenDrag
        if drag.index == _move_index:
            _update_joystick(drag.position)
        elif drag.index == _look_index:
            _look_delta += drag.relative


func _notification(what: int) -> void:
    # عند فقدان التركيز (مكالمة، سحب شريط الإشعارات، تبديل تطبيق) قد لا يصل رفع الإصبع،
    # فتبقى العصا أو الكاميرا "عالقة". نصفّر كل شيء هنا.
    if what == NOTIFICATION_APPLICATION_FOCUS_OUT or what == NOTIFICATION_APPLICATION_PAUSED \
            or what == NOTIFICATION_WM_WINDOW_FOCUS_OUT:
        _reset_inputs()


func _reset_inputs() -> void:
    _move_index = -1
    _look_index = -1
    _jump_index = -1
    jump_held = false
    _run_index = -1
    _run_toggle = false
    move_vector = Vector2.ZERO
    _look_delta = Vector2.ZERO
    _jump_queued = false
    queue_redraw()


func _is_excluded(pos: Vector2) -> bool:
    for r in exclusion_rects:
        var rect: Rect2 = r
        if rect.has_point(pos):
            return true
    for c in exclusion_controls:
        if is_instance_valid(c) and c.is_visible_in_tree() and c.get_global_rect().has_point(pos):
            return true
    return false


func _on_press(index: int, pos: Vector2) -> void:
    if _is_excluded(pos):
        return
    var vp := get_viewport_rect().size
    if pos.distance_to(_jump_center()) <= _br() * 1.3:
        _jump_index = index
        _jump_queued = true
        jump_held = true
    elif pos.distance_to(_run_center()) <= _br() * 1.3:
        _run_index = index
        _run_toggle = not _run_toggle
    elif pos.x < vp.x * SPLIT:
        if _move_index == -1:
            _move_index = index
            _joy_center = pos
            _joy_pos = pos
            move_vector = Vector2.ZERO
    elif _look_index == -1:
        _look_index = index
    queue_redraw()


func _on_release(index: int) -> void:
    if index == _move_index:
        _move_index = -1
        move_vector = Vector2.ZERO
    elif index == _look_index:
        _look_index = -1
    elif index == _jump_index:
        _jump_index = -1
        jump_held = false
    elif index == _run_index:
        _run_index = -1
    queue_redraw()


func _update_joystick(pos: Vector2) -> void:
    var offset := pos - _joy_center
    if offset.length() > _jr():
        offset = offset.normalized() * _jr()
    _joy_pos = _joy_center + offset
    var v := offset / _jr()
    move_vector = Vector2.ZERO if v.length() < DEAD_ZONE else v
    queue_redraw()


func _draw() -> void:
    if _move_index != -1:
        draw_circle(_joy_center, _jr(), Color(1, 1, 1, 0.15))
        draw_circle(_joy_pos, _kr(), Color(1, 1, 1, 0.45))
    else:
        var vp := get_viewport_rect().size
        var hint := Vector2(230.0, vp.y - 230.0)
        draw_circle(hint, _jr(), Color(1, 1, 1, 0.10))
        draw_circle(hint, _kr(), Color(1, 1, 1, 0.25))
    _draw_button(_jump_center(), Loc.t("handbrake" if driving else "jump"), _jump_index != -1)
    _draw_button(_run_center(), Loc.t("run"), running)


func _draw_button(center: Vector2, text: String, active: bool) -> void:
    var alpha := 0.55 if active else 0.25
    draw_circle(center, _br(), Color(1, 1, 1, alpha))
    draw_string(_font, center + Vector2(-70.0, 14.0), text, HORIZONTAL_ALIGNMENT_CENTER, 140.0, 40, Color(0, 0, 0, 0.85))
