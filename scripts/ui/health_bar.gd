extends Control
## شريط الصحة (أحمر) والدرع (أزرق) تحت الخريطة المصغرة. يتحدث من EventBus.health_changed.

const BAR_SIZE := Vector2(260.0, 26.0)
const ARMOR_H := 12.0

var _health: float = 100.0
var _armor: float = 0.0


func _ready() -> void:
    position = Vector2(30.0, 305.0)
    size = Vector2(BAR_SIZE.x, BAR_SIZE.y + ARMOR_H + 6.0)
    mouse_filter = Control.MOUSE_FILTER_IGNORE
    EventBus.health_changed.connect(_on_health_changed)


func _exit_tree() -> void:
    if EventBus.health_changed.is_connected(_on_health_changed):
        EventBus.health_changed.disconnect(_on_health_changed)


func _on_health_changed(health: float, armor: float) -> void:
    _health = health
    _armor = armor
    queue_redraw()


func _draw() -> void:
    draw_rect(Rect2(Vector2.ZERO, BAR_SIZE), Color(0.1, 0.1, 0.12, 0.85))
    draw_rect(Rect2(Vector2.ZERO, Vector2(BAR_SIZE.x * clampf(_health / 100.0, 0.0, 1.0), BAR_SIZE.y)), Color(0.85, 0.15, 0.15))
    var ay: float = BAR_SIZE.y + 6.0
    draw_rect(Rect2(Vector2(0.0, ay), Vector2(BAR_SIZE.x, ARMOR_H)), Color(0.1, 0.1, 0.12, 0.85))
    draw_rect(Rect2(Vector2(0.0, ay), Vector2(BAR_SIZE.x * clampf(_armor / 100.0, 0.0, 1.0), ARMOR_H)), Color(0.25, 0.55, 0.95))
    draw_rect(Rect2(Vector2.ZERO, BAR_SIZE), Color(1, 1, 1, 0.6), false, 2.0)
