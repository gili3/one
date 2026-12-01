extends RefCounted
## حفظ محلي: ملف رئيسي + نسخة احتياطية + بصمة للتحقق من سلامة البيانات.
## الكتابة تتم في ملف مؤقت ثم يُستبدل الملف الرئيسي لتقليل خطر التلف.

const FILE_MAIN := "city_one_save.json"
const FILE_BACKUP := "city_one_save.json.bak"
const FILE_TEMP := "city_one_save.json.tmp"
const SAVE_DIR := "user://"
const SALT := "CITYONE-v1-integrity"


static func default_data() -> Dictionary:
    return {"version": 1, "money": 500, "play_time": 0.0, "last_saved": ""}


static func load_game() -> Dictionary:
    var data = _try_read(SAVE_DIR + FILE_MAIN)
    if data != null:
        return data
    data = _try_read(SAVE_DIR + FILE_BACKUP)
    if data != null:
        push_warning("[SaveService] الملف الرئيسي تالف، تمت الاستعادة من النسخة الاحتياطية.")
        return data
    return default_data()


static func save_game(data: Dictionary) -> bool:
    data["last_saved"] = Time.get_datetime_string_from_system(true)
    var payload := JSON.stringify(data)
    var envelope := JSON.stringify({"payload": payload, "hash": _hash(payload)})

    var f := FileAccess.open(SAVE_DIR + FILE_TEMP, FileAccess.WRITE)
    if f == null:
        push_error("[SaveService] تعذر فتح الملف المؤقت للكتابة")
        return false
    f.store_string(envelope)
    f.close()

    var dir := DirAccess.open(SAVE_DIR)
    if dir == null:
        push_error("[SaveService] تعذر فتح مجلد الحفظ")
        return false
    if dir.file_exists(FILE_MAIN):
        # لا نستبدل النسخة الاحتياطية إلا إذا كان الملف الحالي سليماً
        if _try_read(SAVE_DIR + FILE_MAIN) != null:
            if dir.file_exists(FILE_BACKUP):
                dir.remove(FILE_BACKUP)
            dir.copy(FILE_MAIN, FILE_BACKUP)
        dir.remove(FILE_MAIN)
    return dir.rename(FILE_TEMP, FILE_MAIN) == OK


static func _try_read(path: String):
    if not FileAccess.file_exists(path):
        return null
    var text := FileAccess.get_file_as_string(path)
    var envelope = JSON.parse_string(text)
    if typeof(envelope) != TYPE_DICTIONARY:
        return null
    if not envelope.has("payload") or not envelope.has("hash"):
        return null
    if envelope["hash"] != _hash(str(envelope["payload"])):
        return null
    var data = JSON.parse_string(str(envelope["payload"]))
    if typeof(data) != TYPE_DICTIONARY:
        return null
    return data


static func _hash(payload: String) -> String:
    return (payload + SALT).sha256_text()
