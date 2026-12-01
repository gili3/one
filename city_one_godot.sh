#!/usr/bin/env bash
# CITY ONE - الانتقال إلى Godot (بدون ترخيص) + بناء APK على GitHub Actions
# شغّله من داخل مجلد المستودع: cd ~/storage/shared/YXR/one && bash ~/storage/downloads/city_one_godot.sh
set -e

if ! git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "خطأ: لست داخل مستودع Git."
  exit 1
fi

if [ -f "project.godot" ]; then
  echo "يوجد project.godot بالفعل. لن أعدّل شيئاً."
  exit 1
fi

echo "== إزالة ملفات Unity التي أنشأناها (تبقى في تاريخ Git) =="
git rm -r -q --ignore-unmatch Assets Packages ProjectSettings \
  .github/workflows/android-build.yml .github/workflows/activation.yml \
  city_one_phase1.sh || true
rm -rf Assets Packages ProjectSettings

echo "== المجلدات =="
mkdir -p .github/workflows docs scenes
for d in core player camera vehicles traffic npc police missions economy inventory properties world environment ui audio save; do
  mkdir -p "scripts/$d"
done
for d in player camera vehicles traffic npc police missions economy inventory properties world environment ui audio; do
  touch "scripts/$d/.gitkeep"
done

echo "== .gitignore =="
cat > .gitignore <<'EOF'
# Godot
.godot/
.import/
*.translation
export_credentials.cfg
build/

# Android
*.apk
*.aab
*.idsig
*.keystore
*.jks

# IDE
.vscode/
.idea/

# Termux
.termux/
EOF

echo "== project.godot =="
cat > project.godot <<'EOF'
; Engine configuration file.
config_version=5

[application]

config/name="CITY ONE"
run/main_scene="res://scenes/boot.tscn"
config/features=PackedStringArray("4.4", "GL Compatibility")

[display]

window/size/viewport_width=1920
window/size/viewport_height=1080
window/stretch/mode="canvas_items"
window/handheld/orientation=0

[rendering]

renderer/rendering_method="gl_compatibility"
renderer/rendering_method.mobile="gl_compatibility"
textures/vram_compression/import_etc2_astc=true
EOF

echo "== export_presets.cfg =="
cat > export_presets.cfg <<'EOF'
[preset.0]

name="Android"
platform="Android"
runnable=true
advanced_options=false
dedicated_server=false
custom_features=""
export_filter="all_resources"
include_filter=""
exclude_filter=""
export_path=""
encryption_include_filters=""
encryption_exclude_filters=""
encrypt_pck=false
encrypt_directory=false

[preset.0.options]

custom_template/debug=""
custom_template/release=""
gradle_build/use_gradle_build=false
gradle_build/export_format=0
architectures/armeabi-v7a=false
architectures/arm64-v8a=true
architectures/x86=false
architectures/x86_64=false
keystore/debug=""
keystore/debug_user=""
keystore/debug_password=""
keystore/release=""
keystore/release_user=""
keystore/release_password=""
version/code=1
version/name="0.1.0"
package/unique_name="com.cityone.game"
package/name="CITY ONE"
package/signed=true
package/app_category=2
package/retain_data_on_uninstall=false
package/exclude_from_recents=false
graphics/opengl_debug=false
screen/immersive_mode=true
EOF

echo "== المشهد والأكواد =="
cat > scenes/boot.tscn <<'EOF'
[gd_scene load_steps=2 format=3]

[ext_resource type="Script" path="res://scripts/core/boot.gd" id="1"]

[node name="Boot" type="Node3D"]
script = ExtResource("1")
EOF

cat > scripts/save/save_service.gd <<'EOF'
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
EOF

cat > scripts/core/boot.gd <<'EOF'
extends Node3D
## نقطة بداية اللعبة: إعدادات الأداء + تحميل/حفظ التقدم + مشهد اختبار بسيط.

const SaveService = preload("res://scripts/save/save_service.gd")

var _save: Dictionary = {}
var _cube: MeshInstance3D
var _label: Label
var _fps: float = 60.0


func _ready() -> void:
    Engine.max_fps = 60
    DisplayServer.screen_set_keep_on(true)
    _save = SaveService.load_game()
    _build_world()
    _build_ui()
    var timer := Timer.new()
    timer.wait_time = 30.0
    timer.autostart = true
    timer.timeout.connect(_autosave)
    add_child(timer)


func _build_world() -> void:
    var cam := Camera3D.new()
    cam.position = Vector3(0, 1.5, 5)
    add_child(cam)

    var light := DirectionalLight3D.new()
    light.rotation_degrees = Vector3(-50, 30, 0)
    add_child(light)

    _cube = MeshInstance3D.new()
    _cube.mesh = BoxMesh.new()
    _cube.position = Vector3(0, 1, 0)
    add_child(_cube)

    var env := Environment.new()
    env.background_mode = Environment.BG_COLOR
    env.background_color = Color(0.07, 0.12, 0.2)
    env.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
    env.ambient_light_color = Color(0.5, 0.5, 0.6)
    var world_env := WorldEnvironment.new()
    world_env.environment = env
    add_child(world_env)


func _build_ui() -> void:
    var layer := CanvasLayer.new()
    add_child(layer)
    _label = Label.new()
    _label.position = Vector2(30, 30)
    _label.add_theme_font_size_override("font_size", 44)
    layer.add_child(_label)


func _process(delta: float) -> void:
    _fps = lerpf(_fps, float(Engine.get_frames_per_second()), 0.1)
    _save["play_time"] = float(_save.get("play_time", 0.0)) + delta
    _cube.rotate_y(deg_to_rad(45.0) * delta)
    _label.text = "مدينة النور | CITY ONE\nFPS: %d\nالمال: %d" % [int(_fps), int(_save.get("money", 0))]


func _autosave() -> void:
    SaveService.save_game(_save)


func _notification(what: int) -> void:
    if what == NOTIFICATION_APPLICATION_PAUSED or what == NOTIFICATION_WM_CLOSE_REQUEST:
        SaveService.save_game(_save)
EOF

echo "== GitHub Actions =="
cat > .github/workflows/android-build.yml <<'EOF'
name: Android Build (Godot)

on:
  workflow_dispatch:
  push:
    branches: [main, master]

concurrency:
  group: android-build-${{ github.ref }}
  cancel-in-progress: true

env:
  GODOT_VERSION: 4.7.2
  EXPORT_NAME: CityOne

jobs:
  android:
    name: Build debug APK
    runs-on: ubuntu-latest
    timeout-minutes: 30
    container:
      image: barichello/godot-ci:4.7.2
    steps:
      - name: Checkout
        uses: actions/checkout@v4

      - name: Setup Godot templates
        run: |
          mkdir -v -p ~/.local/share/godot/export_templates/ ~/.config/
          mv /root/.config/godot ~/.config/godot || true
          mv /root/.local/share/godot/export_templates/${GODOT_VERSION}.stable ~/.local/share/godot/export_templates/${GODOT_VERSION}.stable || true

      - name: Import project
        run: godot --headless --verbose --import || true

      - name: Export Android APK
        run: |
          mkdir -v -p build/android
          godot --headless --verbose --export-debug "Android" build/android/${EXPORT_NAME}.apk
          ls -la build/android

      - name: Upload APK
        uses: actions/upload-artifact@v4
        with:
          name: CityOne-Android-APK
          path: build/android/*.apk
          if-no-files-found: error
EOF

echo "== التوثيق =="
cat > docs/PROGRESS.md <<'EOF'
# CITY ONE - سجل التقدم

## القرار الهندسي
تم الانتقال من Unity إلى Godot 4 لأن ترخيص Unity Personal لا يمكن تفعيله بدون كمبيوتر.
Godot مجاني بلا ترخيص ويبني APK على GitHub Actions. ملفات Unity السابقة باقية في تاريخ Git.

## المرحلة 1: التأسيس
- [x] مشروع Godot 4 (project.godot) + أنظمة منفصلة تحت scripts/
- [x] SaveService: حفظ محلي + نسخة احتياطية + تحقق من السلامة
- [x] مشهد اختبار (مكعب يدور + FPS + نص عربي)
- [x] Workflow لبناء APK debug: .github/workflows/android-build.yml
- [ ] أول بناء ناجح (لم يُختبر بعد)
- [ ] تثبيت الـ APK على الهاتف وتأكيد ظهور المكعب والنص العربي

## بعد نجاح أول APK
- تحويل الرندر إلى Mobile (Vulkan) للأجهزة القوية
- المرحلة 2: الشخصية والكاميرا والتحكم باللمس
EOF

git add -A
git commit -m "Switch to Godot 4: project skeleton, save system, Android CI"

echo ""
echo "تم. الآن ارفع الملفات بالأمر: git push origin main"
