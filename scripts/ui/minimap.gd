extends Control
## خريطة مصغرة (الشمال للأعلى): الأحياء بألوان، والسهم الأصفر يشير لاتجاه الكاميرا.

const MAP_SIZE := 260.0
const VIEW_M := 220.0
const DISTRICT_COLORS := [
    Color(0.4, 0.55, 0.7),
    Color(0.85, 0.72, 0.4),
    Color(0.72, 0.45, 0.35),
    Color(0.45, 0.62, 0.45),
    Color(0.52, 0.52, 0.58),
]

var city = null
var player: Node3D = null
var cam_rig = null


func _ready() -> void:
    position = Vector2(30.0, 30.0)
    custom_minimum_size = Vector2(MAP_SIZE, MAP_SIZE)
    size = Vector2(MAP_SIZE, MAP_SIZE)
    clip_contents = true
    mouse_filter = Control.MOUSE_FILTER_IGNORE


func _process(_delta: float) -> void:
    queue_redraw()


func _draw() -> void:
    draw_rect(Rect2(Vector2.ZERO, Vector2(MAP_SIZE, MAP_SIZE)), Color(0.14, 0.14, 0.16, 0.92))
    if city == null or player == null:
        return
    var px: float = MAP_SIZE / VIEW_M
    var center := Vector2(player.global_position.x, player.global_position.z)
    var mid := Vector2(MAP_SIZE * 0.5, MAP_SIZE * 0.5)
    var bs: float = city.block_size
    var half_view: float = VIEW_M * 0.5 + bs
    for b in city.blocks:
        var bc: Vector2 = b["center"]
        var delta_pos: Vector2 = bc - center
        if absf(delta_pos.x) > half_view or absf(delta_pos.y) > half_view:
            continue
        var top_left: Vector2 = mid + (delta_pos - Vector2(bs, bs) * 0.5) * px
        var di: int = b["district"]
        draw_rect(Rect2(top_left, Vector2(bs, bs) * px), DISTRICT_COLORS[di])

    var yaw: float = 0.0
    if cam_rig != null:
        yaw = cam_rig.yaw
    var dir := Vector2(-sin(yaw), -cos(yaw))
    var perp := Vector2(-dir.y, dir.x)
    var tri := PackedVector2Array([mid + dir * 14.0, mid - dir * 8.0 + perp * 8.0, mid - dir * 8.0 - perp * 8.0])
    draw_colored_polygon(tri, Color(1.0, 0.9, 0.2))
    draw_rect(Rect2(Vector2.ZERO, Vector2(MAP_SIZE, MAP_SIZE)), Color(1, 1, 1, 0.6), false, 3.0)
