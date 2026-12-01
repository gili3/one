extends Node
## دورة ليل ونهار: الشمس والقمر، السماء والضباب، إضاءة النوافذ والأعمدة.
## اليوم كاملاً = day_length_seconds ثانية حقيقية. البداية الساعة 17:00 (قبل الغروب).

const DAY_TOP := Color(0.18, 0.42, 0.85)
const DUSK_TOP := Color(0.35, 0.35, 0.6)
const NIGHT_TOP := Color(0.01, 0.015, 0.05)
const DAY_HOR := Color(0.72, 0.84, 0.95)
const DUSK_HOR := Color(0.98, 0.55, 0.3)
const NIGHT_HOR := Color(0.03, 0.05, 0.12)
const DAY_GROUND := Color(0.62, 0.55, 0.42)
const NIGHT_GROUND := Color(0.02, 0.02, 0.04)
const DAY_AMBIENT := Color(0.62, 0.62, 0.66)
const NIGHT_AMBIENT := Color(0.09, 0.11, 0.22)
const SUN_DAY := Color(1.0, 0.96, 0.88)
const SUN_DUSK := Color(1.0, 0.6, 0.35)
const MOON := Color(0.55, 0.65, 1.0)

var env = null
var sun = null
var sky_material = null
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

    var top: Color = NIGHT_TOP.lerp(DAY_TOP, day_f).lerp(DUSK_TOP, dusk_f * 0.6)
    var hor: Color = NIGHT_HOR.lerp(DAY_HOR, day_f).lerp(DUSK_HOR, dusk_f * 0.8)
    var ground: Color = NIGHT_GROUND.lerp(DAY_GROUND, day_f)
    var sun_col: Color = MOON.lerp(SUN_DAY, day_f).lerp(SUN_DUSK, dusk_f * 0.6)

    if env != null:
        env.fog_light_color = hor
        env.ambient_light_color = NIGHT_AMBIENT.lerp(DAY_AMBIENT, day_f)
        if sky_material == null:
            env.background_color = hor

    if sky_material != null:
        var el: float = deg_to_rad(elev)
        var az: float = deg_to_rad((hour - 12.0) * 15.0)
        var to_sun := Vector3(cos(el) * sin(az), sin(el), cos(el) * cos(az))
        sky_material.set_shader_parameter("top_color", top)
        sky_material.set_shader_parameter("horizon_color", hor)
        sky_material.set_shader_parameter("ground_color", ground)
        sky_material.set_shader_parameter("sun_color", sun_col)
        sky_material.set_shader_parameter("sun_dir", to_sun)
        sky_material.set_shader_parameter("night", night_f)
        sky_material.set_shader_parameter("dusk", dusk_f)

    if sun != null:
        sun.rotation_degrees = Vector3(-maxf(elev, 10.0), (hour - 12.0) * 15.0, 0.0)
        sun.light_energy = lerpf(0.2, 1.1, day_f)
        sun.light_color = sun_col

    if building_material != null:
        building_material.set_shader_parameter("night", night_f)
        building_material.set_shader_parameter("sky_tint", hor)
    if lamp_material != null:
        lamp_material.emission_energy_multiplier = night_f * 3.0
