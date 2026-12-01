extends Node
## دورة ليل ونهار: الشمس والقمر، ألوان السماء والضباب، إضاءة النوافذ والأعمدة.
## اليوم كاملاً = day_length_seconds ثانية حقيقية. البداية الساعة 17:00 (قبل الغروب).

const DAY_SKY := Color(0.53, 0.72, 0.9)
const DUSK_SKY := Color(0.95, 0.55, 0.3)
const NIGHT_SKY := Color(0.02, 0.03, 0.09)
const DAY_AMBIENT := Color(0.62, 0.62, 0.66)
const NIGHT_AMBIENT := Color(0.09, 0.11, 0.22)
const SUN_DAY := Color(1.0, 0.96, 0.88)
const SUN_DUSK := Color(1.0, 0.6, 0.35)
const MOON := Color(0.55, 0.65, 1.0)

var env = null
var sun = null
var building_material = null
var lamp_material = null
var hour: float = 17.0
var day_length_seconds: float = 480.0


func _ready() -> void:
    _apply()


func time_text() -> String:
    var h: int = int(floorf(hour))
    var m: int = int((hour - floorf(hour)) * 60.0)
    return "%02d:%02d" % [h, m]


func _process(delta: float) -> void:
    hour = fposmod(hour + delta * 24.0 / day_length_seconds, 24.0)
    _apply()


func _apply() -> void:
    var elev: float = sin((hour - 6.0) / 24.0 * TAU) * 80.0
    var day_f: float = clampf(elev / 25.0, 0.0, 1.0)
    var dusk_f: float = clampf(1.0 - absf(elev) / 18.0, 0.0, 1.0)
    var night_f: float = 1.0 - clampf((elev + 8.0) / 20.0, 0.0, 1.0)

    var sky: Color = NIGHT_SKY.lerp(DAY_SKY, day_f).lerp(DUSK_SKY, dusk_f * 0.7)
    if env != null:
        env.background_color = sky
        env.fog_light_color = sky
        env.ambient_light_color = NIGHT_AMBIENT.lerp(DAY_AMBIENT, day_f)
    if sun != null:
        sun.rotation_degrees = Vector3(-maxf(elev, 10.0), (hour - 12.0) * 15.0, 0.0)
        sun.light_energy = lerpf(0.2, 1.1, day_f)
        var sun_col: Color = MOON.lerp(SUN_DAY, day_f)
        sun.light_color = sun_col.lerp(SUN_DUSK, dusk_f * 0.6)
    if building_material != null:
        building_material.set_shader_parameter("night", night_f)
    if lamp_material != null:
        lamp_material.emission_energy_multiplier = night_f * 3.0
