extends RefCounted
## شبكة أرصفة المشاة كدوال ثابتة (بلا مشهد، قابلة للاختبار).
## العقدة = ركن بلوك: (i, j, cx, cz) حيث cx,cz ∈ {0,1} (0 = الجانب السالب، 1 = الموجب).
## من كل ركن أربعة جيران: ركنان على حافتي نفس البلوك (مشي على الرصيف)،
## وركنان عبر الشارع في البلوك المجاور (عبور عند ممر المشاة).

const INSET := 1.5  # بُعد المشاة عن حافة البلوك للداخل (م)


## جيران ركن، بلا الخارجين عن الشبكة. كل عنصر Vector4i(i, j, cx, cz).
static func neighbors(n: Vector4i, grid_n: int) -> Array:
    var out: Array = []
    # على نفس البلوك
    out.append(Vector4i(n.x, n.y, 1 - n.z, n.w))
    out.append(Vector4i(n.x, n.y, n.z, 1 - n.w))
    # عبر الشارع على محور x
    var ni: int = n.x + (1 if n.z == 1 else -1)
    if ni >= 0 and ni < grid_n:
        out.append(Vector4i(ni, n.y, 1 - n.z, n.w))
    # عبر الشارع على محور z
    var nj: int = n.y + (1 if n.w == 1 else -1)
    if nj >= 0 and nj < grid_n:
        out.append(Vector4i(n.x, nj, n.z, 1 - n.w))
    return out


## موضع الركن في العالم (y = ارتفاع بلاطة الرصيف).
static func node_pos(n: Vector4i, grid_n: int, pitch: float, block_size: float) -> Vector3:
    var half_extent: float = float(grid_n) * pitch * 0.5
    var cx: float = (float(n.x) + 0.5) * pitch - half_extent
    var cz: float = (float(n.y) + 0.5) * pitch - half_extent
    var r: float = block_size * 0.5 - INSET
    return Vector3(cx + (r if n.z == 1 else -r), 0.06, cz + (r if n.w == 1 else -r))


## يختار الركن التالي: لا يرجع للركن السابق إلا إن لم يبقَ غيره. r في [0,1).
static func pick_next(current: Vector4i, previous: Vector4i, grid_n: int, r: float) -> Vector4i:
    var opts: Array = neighbors(current, grid_n)
    var filtered: Array = []
    for o in opts:
        if o != previous:
            filtered.append(o)
    if filtered.is_empty():
        filtered = opts
    return filtered[mini(int(r * float(filtered.size())), filtered.size() - 1)]
