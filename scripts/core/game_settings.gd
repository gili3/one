extends Node
## إعدادات اللاعب (Autoload باسم GameSettings): الجودة وسقف الإطارات.
## تُحفظ في ملف منفصل عن بيانات اللعب كي لا تضيع عند اللعب من جديد.

const InputSetup = preload("res://scripts/core/input_setup.gd")

const PATH := "user://settings.cfg"
const FPS_CAPS := [30, 60]
const TOUCH_SCALES := [0.8, 1.0, 1.2]

var quality: int = 2
var fps_cap: int = 60
var touch_scale: float = 1.0
## true إذا لم يوجد ملف إعدادات سابق (أول تشغيل بعد التحديث)
var fresh: bool = true


func _ready() -> void:
    InputSetup.ensure_actions()
    var cfg := ConfigFile.new()
    if cfg.load(PATH) == OK:
        fresh = false
        quality = clampi(int(cfg.get_value("graphics", "quality", 2)), 0, 3)
        fps_cap = int(cfg.get_value("graphics", "fps_cap", 60))
        if not FPS_CAPS.has(fps_cap):
            fps_cap = 60
        touch_scale = float(cfg.get_value("controls", "touch_scale", 1.0))
        if not TOUCH_SCALES.has(touch_scale):
            touch_scale = 1.0
    Engine.max_fps = fps_cap


func set_quality(tier: int) -> void:
    var t: int = clampi(tier, 0, 3)
    if t == quality:
        return
    quality = t
    EventBus.quality_changed.emit(quality)


func cycle_quality() -> void:
    set_quality((quality + 1) % 4)


func set_fps_cap(value: int) -> void:
    if not FPS_CAPS.has(value):
        return
    fps_cap = value
    Engine.max_fps = value
    EventBus.fps_cap_changed.emit(value)


func toggle_fps_cap() -> void:
    set_fps_cap(30 if fps_cap == 60 else 60)


func cycle_touch_scale() -> void:
    var i: int = TOUCH_SCALES.find(touch_scale)
    touch_scale = TOUCH_SCALES[(i + 1) % TOUCH_SCALES.size()]
    EventBus.touch_scale_changed.emit(touch_scale)


func save() -> void:
    var cfg := ConfigFile.new()
    cfg.set_value("graphics", "quality", quality)
    cfg.set_value("graphics", "fps_cap", fps_cap)
    cfg.set_value("controls", "touch_scale", touch_scale)
    cfg.save(PATH)
    fresh = false
