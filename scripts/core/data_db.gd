extends Node
## طبقة البيانات (Autoload باسم DB): تقرأ ملفات JSON من res://data بدل كتابة القيم داخل الكود.
## أي خطأ في ملف يُسجَّل ولا يوقف اللعبة (تبقى القائمة فارغة).

var vehicles: Array = []
var vehicle_types: Dictionary = {}


func _ready() -> void:
    vehicles = load_array("res://data/vehicles.json", "spawns")
    var vd: Dictionary = load_json("res://data/vehicles.json")
    var t = vd.get("types", {})
    vehicle_types = t if typeof(t) == TYPE_DICTIONARY else {}


## يقرأ ملف JSON ويرجع القاموس، أو {} عند الفشل.
func load_json(path: String) -> Dictionary:
    if not FileAccess.file_exists(path):
        push_error("[DB] الملف غير موجود: " + path)
        return {}
    var parsed = JSON.parse_string(FileAccess.get_file_as_string(path))
    if typeof(parsed) != TYPE_DICTIONARY:
        push_error("[DB] ملف JSON غير صالح: " + path)
        return {}
    return parsed


func load_array(path: String, key: String) -> Array:
    var d: Dictionary = load_json(path)
    var arr = d.get(key, [])
    if typeof(arr) != TYPE_ARRAY:
        push_error("[DB] المفتاح '%s' ليس قائمة في %s" % [key, path])
        return []
    return arr
