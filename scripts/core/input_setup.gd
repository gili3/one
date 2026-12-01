extends RefCounted
## يعرّف أفعال الإدخال (لوحة مفاتيح + يد تحكم) برمجياً، فلا نحتاج تعديل project.godot يدوياً.
## يُستدعى مرة واحدة عند الإقلاع من GameSettings. آمن لو استُدعي أكثر من مرة.

const DEADZONE := 0.2


static func ensure_actions() -> void:
    _action("move_left", [_key(KEY_A), _key(KEY_LEFT), _axis(JOY_AXIS_LEFT_X, -1.0)])
    _action("move_right", [_key(KEY_D), _key(KEY_RIGHT), _axis(JOY_AXIS_LEFT_X, 1.0)])
    _action("move_up", [_key(KEY_W), _key(KEY_UP), _axis(JOY_AXIS_LEFT_Y, -1.0)])
    _action("move_down", [_key(KEY_S), _key(KEY_DOWN), _axis(JOY_AXIS_LEFT_Y, 1.0)])
    _action("look_left", [_axis(JOY_AXIS_RIGHT_X, -1.0)])
    _action("look_right", [_axis(JOY_AXIS_RIGHT_X, 1.0)])
    _action("look_up", [_axis(JOY_AXIS_RIGHT_Y, -1.0)])
    _action("look_down", [_axis(JOY_AXIS_RIGHT_Y, 1.0)])
    _action("jump", [_key(KEY_SPACE), _button(JOY_BUTTON_A)])
    _action("sprint", [_key(KEY_SHIFT), _button(JOY_BUTTON_LEFT_STICK)])
    _action("interact", [_key(KEY_E), _button(JOY_BUTTON_Y)])
    _action("handbrake", [_key(KEY_SPACE), _button(JOY_BUTTON_X)])


static func _action(action_name: StringName, events: Array) -> void:
    if InputMap.has_action(action_name):
        return
    InputMap.add_action(action_name, DEADZONE)
    for e in events:
        InputMap.action_add_event(action_name, e)


static func _key(code: Key) -> InputEventKey:
    var e := InputEventKey.new()
    e.physical_keycode = code
    return e


static func _button(index: JoyButton) -> InputEventJoypadButton:
    var e := InputEventJoypadButton.new()
    e.button_index = index
    return e


static func _axis(axis: JoyAxis, value: float) -> InputEventJoypadMotion:
    var e := InputEventJoypadMotion.new()
    e.axis = axis
    e.axis_value = value
    return e
