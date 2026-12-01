extends Control
## عصا حركة عائمة (يسار) + سحب للكاميرا (يمين) + زر قفز + زر جري.

const JOY_RADIUS := 130.0
const KNOB_RADIUS := 55.0
const BTN_RADIUS := 95.0
const SPLIT := 0.4  # الجزء الأيسر من الشاشة لعصا الحركة
const DEAD_ZONE := 0.15

var move_vector := Vector2.ZERO
var exclusion_rects: Array = []
var running := false

var _move_index := -1
var _look_index := -1
var _jump_index := -1
var _run_index := -1
var _joy_center := Vector2.ZERO
var _joy_pos := Vector2.ZERO
var _look_delta := Vector2.ZERO
var _jump_queued := false
var _font: Font


func _ready() -> void:
    set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
    mouse_filter = Control.MOUSE_FILTER_IGNORE
    _font = ThemeDB.fallback_font
    get_viewport().size_changed.connect(queue_redraw)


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
        if touch.pressed:
            _on_press(touch.index, touch.position)
        else:
            _on_release(touch.index)
    elif event is InputEventScreenDrag:
        var drag := event as InputEventScreenDrag
        if drag.index == _move_index:
            _update_joystick(drag.position)
        elif drag.index == _look_index:
            _look_delta += drag.relative


func _on_press(index: int, pos: Vector2) -> void:
    for r in exclusion_rects:
        var rect: Rect2 = r
        if rect.has_point(pos):
            return
    var vp := get_viewport_rect().size
    if pos.distance_to(_jump_center()) <= BTN_RADIUS * 1.3:
        _jump_index = index
        _jump_queued = true
    elif pos.distance_to(_run_center()) <= BTN_RADIUS * 1.3:
        _run_index = index
        running = not running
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
    elif index == _run_index:
        _run_index = -1
    queue_redraw()


func _update_joystick(pos: Vector2) -> void:
    var offset := pos - _joy_center
    if offset.length() > JOY_RADIUS:
        offset = offset.normalized() * JOY_RADIUS
    _joy_pos = _joy_center + offset
    var v := offset / JOY_RADIUS
    move_vector = Vector2.ZERO if v.length() < DEAD_ZONE else v
    queue_redraw()


func _draw() -> void:
    if _move_index != -1:
        draw_circle(_joy_center, JOY_RADIUS, Color(1, 1, 1, 0.15))
        draw_circle(_joy_pos, KNOB_RADIUS, Color(1, 1, 1, 0.45))
    else:
        var vp := get_viewport_rect().size
        var hint := Vector2(230.0, vp.y - 230.0)
        draw_circle(hint, JOY_RADIUS, Color(1, 1, 1, 0.10))
        draw_circle(hint, KNOB_RADIUS, Color(1, 1, 1, 0.25))
    _draw_button(_jump_center(), "قفز", _jump_index != -1)
    _draw_button(_run_center(), "جري", running)


func _draw_button(center: Vector2, text: String, active: bool) -> void:
    var alpha := 0.55 if active else 0.25
    draw_circle(center, BTN_RADIUS, Color(1, 1, 1, alpha))
    draw_string(_font, center + Vector2(-70.0, 14.0), text, HORIZONTAL_ALIGNMENT_CENTER, 140.0, 40, Color(0, 0, 0, 0.85))
