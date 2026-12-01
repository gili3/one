extends RefCounted
## الصحة والدرع: منطق بحت بلا مشاهد، فيسهل اختباره. الدرع يمتص الضرر أولاً.

const MAX_HEALTH := 100.0
const MAX_ARMOR := 100.0

var health: float = MAX_HEALTH
var armor: float = 0.0
var dead: bool = false


func take_damage(amount: float) -> void:
    if dead or amount <= 0.0:
        return
    var rest: float = amount
    if armor > 0.0:
        var absorbed: float = minf(armor, rest)
        armor -= absorbed
        rest -= absorbed
    health = maxf(0.0, health - rest)
    if health <= 0.0:
        dead = true


func heal(amount: float) -> void:
    if dead or amount <= 0.0:
        return
    health = minf(MAX_HEALTH, health + amount)


func add_armor(amount: float) -> void:
    if dead or amount <= 0.0:
        return
    armor = minf(MAX_ARMOR, armor + amount)


func reset() -> void:
    health = MAX_HEALTH
    armor = 0.0
    dead = false
