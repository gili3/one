extends Node
## حالة اللعب والحفظ (Autoload باسم GameState). المصدر الوحيد للمال ووقت اللعب وبيانات الحفظ.
## الوحدات الأخرى تقرأ وتكتب عبر هذا الملف فقط، وتتابع التغيير عبر EventBus.

const SaveService = preload("res://scripts/save/save_service.gd")
const AUTOSAVE_SECONDS := 30.0

## تُطلَق قبل كل حفظ: الوحدات تكتب فيها بياناتها (الموضع، الوقت...) داخل `data`.
signal about_to_save

var data: Dictionary = {}
## يُضبط true من مشهد اللعب فقط ليُحتسب وقت اللعب.
var playing: bool = false

var _timer: Timer


func _ready() -> void:
    data = SaveService.load_game()
    # ترقية v1: كانت الجودة محفوظة داخل ملف الحفظ، صارت في GameSettings.
    if data.has("quality"):
        if GameSettings.fresh:
            GameSettings.quality = clampi(int(data["quality"]), 0, 3)
        data.erase("quality")

    _timer = Timer.new()
    _timer.wait_time = AUTOSAVE_SECONDS
    _timer.autostart = true
    _timer.timeout.connect(save)
    add_child(_timer)


func _process(delta: float) -> void:
    if playing:
        data["play_time"] = float(data.get("play_time", 0.0)) + delta


func get_money() -> int:
    return int(data.get("money", 0))


func add_money(amount: int) -> void:
    data["money"] = maxi(0, get_money() + amount)
    EventBus.money_changed.emit(get_money())


## يخصم المبلغ إن كان الرصيد يكفي، وإلا لا يغيّر شيئاً ويرجع false.
func spend_money(amount: int) -> bool:
    if amount < 0 or get_money() < amount:
        return false
    add_money(-amount)
    return true


func save() -> void:
    about_to_save.emit()
    GameSettings.save()
    SaveService.save_game(data)


func _notification(what: int) -> void:
    if what == NOTIFICATION_APPLICATION_PAUSED or what == NOTIFICATION_WM_CLOSE_REQUEST:
        save()
