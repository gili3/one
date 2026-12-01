extends RefCounted
## فيزياء السيارة كدوال ثابتة بلا عقد ولا مشهد، فيمكن اختبارها في الوضع headless.
## car.gd يستدعيها كل إطار فيزياء. كل القيم تأتي من spec (مصدرها data/vehicles.json → types).

const DEFAULTS := {
    "max_speed": 30.0,        # م/ث
    "reverse_max": 8.0,       # م/ث
    "accel": 12.0,            # م/ث²
    "brake": 24.0,            # م/ث²
    "drag": 3.0,              # م/ث² (تباطؤ عند رفع القدم)
    "steer_rate": 1.7,        # راديان/ث عند التوجيه الكامل
    "grip": 38.0,             # م/ث² يلغي السرعة الجانبية (أعلى = ثبات أكثر)
    "handbrake_grip": 7.0,    # الإمساك الجانبي مع فرامل اليد (أقل = انزلاق)
    "handbrake_decel": 14.0,  # م/ث² تباطؤ إضافي من فرامل اليد
    "health": 100.0,
}


## يدمج قيم النوع فوق الافتراضي. يتجاهل المفاتيح المجهولة والقيم غير الرقمية.
static func make_spec(overrides: Dictionary) -> Dictionary:
    var s: Dictionary = DEFAULTS.duplicate()
    for k in DEFAULTS:
        if overrides.has(k):
            var v = overrides[k]
            if typeof(v) == TYPE_FLOAT or typeof(v) == TYPE_INT:
                s[k] = clampf(float(v), 0.1, 1000.0)
    return s


## السرعة الأمامية بعد إطار واحد. occupied=false يعني لا سائق: فرملة تلقائية.
static func longitudinal(v: float, throttle: float, handbrake: bool, occupied: bool, spec: Dictionary, delta: float) -> float:
    var t: float = throttle if occupied else 0.0
    var accel: float = spec["accel"]
    var brake: float = spec["brake"]
    var out: float = v
    if t > 0.05:
        out = move_toward(v, float(spec["max_speed"]) * t, (accel if v >= 0.0 else brake) * delta)
    elif t < -0.05:
        out = move_toward(v, float(spec["reverse_max"]) * t, (brake if v > 0.0 else accel * 0.6) * delta)
    else:
        var drag: float = float(spec["drag"]) if occupied else brake
        out = move_toward(v, 0.0, drag * delta)
    if handbrake and occupied:
        out = move_toward(out, 0.0, float(spec["handbrake_decel"]) * delta)
    return out


## معدل الدوران (موجب = يمين). يُطبَّق: rotation.y -= yaw_rate * delta.
static func yaw_rate(v_fwd: float, steer: float, handbrake: bool, spec: Dictionary) -> float:
    var grip_f: float = clampf(absf(v_fwd) / 5.0, 0.0, 1.0)
    var damp: float = 1.0 - 0.45 * clampf(absf(v_fwd) / float(spec["max_speed"]), 0.0, 1.0)
    var rate: float = steer * float(spec["steer_rate"]) * grip_f * damp * signf(v_fwd)
    if handbrake:
        rate *= 1.35
    return rate


## يحوّل السرعة الأفقية (بعد تدوير الجسم) إلى سرعة جديدة: أمامية + جانبية متناقصة.
## تدوير الجسم مع بقاء السرعة العالمية يولّد مركّبة جانبية تلقائياً = انزلاق.
static func step_velocity(vel: Vector3, fwd: Vector3, right: Vector3, throttle: float, handbrake: bool, occupied: bool, spec: Dictionary, delta: float) -> Vector3:
    var v_fwd: float = vel.x * fwd.x + vel.z * fwd.z
    var v_lat: float = vel.x * right.x + vel.z * right.z
    v_fwd = longitudinal(v_fwd, throttle, handbrake, occupied, spec, delta)
    var g: float = float(spec["handbrake_grip"]) if (handbrake and occupied) else float(spec["grip"])
    v_lat = move_toward(v_lat, 0.0, g * delta)
    return Vector3(fwd.x * v_fwd + right.x * v_lat, 0.0, fwd.z * v_fwd + right.z * v_lat)


## ضرر السيارة من فقدان سرعة مفاجئ (م/ث). تحت العتبة = صفر.
static func crash_damage(lost_speed: float) -> float:
    const THRESHOLD := 4.0
    if lost_speed <= THRESHOLD:
        return 0.0
    return (lost_speed - THRESHOLD) * 3.5
