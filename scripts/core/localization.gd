extends Node
## النصوص والخط (Autoload باسم Loc). كل نص ظاهر للاعب يأتي من data/strings_ar.json.
## لإضافة لغة لاحقاً: ملف strings_xx.json جديد واختيارها في GameSettings.

const STRINGS_PATH := "res://data/strings_%s.json"
const FONT_PATH := "res://assets/fonts/arabic.ttf"

var lang: String = "ar"
var font: Font = null
var _strings: Dictionary = {}


func _ready() -> void:
    load_language(lang)
    _setup_font()


func load_language(code: String) -> void:
    var path: String = STRINGS_PATH % code
    if not FileAccess.file_exists(path):
        push_error("[Loc] ملف اللغة غير موجود: " + path)
        return
    var parsed = JSON.parse_string(FileAccess.get_file_as_string(path))
    if typeof(parsed) != TYPE_DICTIONARY:
        push_error("[Loc] ملف اللغة غير صالح: " + path)
        return
    _strings = parsed
    lang = code


## يرجع النص، أو المفتاح نفسه إن لم يوجد (فيظهر الخطأ بوضوح أثناء التطوير).
func t(key: String) -> String:
    if _strings.has(key):
        return str(_strings[key])
    push_warning("[Loc] مفتاح ترجمة مفقود: " + key)
    return key


## نص مع قيم، مثل Loc.tf("hud_fps", [60]).
func tf(key: String, args: Array) -> String:
    return t(key) % args


func _setup_font() -> void:
    font = ThemeDB.fallback_font
    if ResourceLoader.exists(FONT_PATH):
        var f = load(FONT_PATH)
        if f is Font:
            font = f
            var theme := Theme.new()
            theme.default_font = f
            get_tree().root.theme = theme
