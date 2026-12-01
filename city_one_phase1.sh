#!/usr/bin/env bash
# CITY ONE - المرحلة 1: بنية مشروع Unity + GitHub Actions لبناء APK
# شغّله من داخل مجلد المستودع (مثال: cd ~/one && bash city_one_phase1.sh)
set -e

UNITY_VERSION="6000.3.28f1"

if ! git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "خطأ: لست داخل مستودع Git. نفّذ: cd ~/one"
  exit 1
fi

if [ -d "Assets" ] || [ -d "ProjectSettings" ]; then
  echo "تنبيه: يوجد مجلد Assets أو ProjectSettings بالفعل. لن أعدّل شيئاً حفاظاً على ملفاتك."
  echo "أرسل لي ناتج: ls -R | head -50"
  exit 1
fi

echo "== إنشاء المجلدات =="
mkdir -p .github/workflows docs build-tools
mkdir -p Packages ProjectSettings
mkdir -p Assets/Editor
for d in Core Player Camera Vehicles Traffic NPC Police Missions Economy Inventory Properties World Environment UI Audio SaveSystem; do
  mkdir -p "Assets/Scripts/$d"
  touch "Assets/Scripts/$d/.gitkeep"
done
mkdir -p Assets/Data Assets/Art Assets/Audio Assets/Prefabs
touch Assets/Data/.gitkeep Assets/Art/.gitkeep Assets/Audio/.gitkeep Assets/Prefabs/.gitkeep

echo "== .gitignore =="
cat > .gitignore <<'EOF'
# Unity
/[Ll]ibrary/
/[Tt]emp/
/[Oo]bj/
/[Bb]uild/
/[Bb]uilds/
/[Ll]ogs/
/[Uu]ser[Ss]ettings/
/[Mm]emoryCaptures/
/[Rr]ecordings/

# IDE
.vs/
.idea/
.vscode/
*.csproj
*.unityproj
*.sln
*.suo
*.user
*.pidb
*.booproj
*.svd

# Android / builds
*.apk
*.aab
*.unitypackage
*.app
sysinfo.txt
crashlytics-build.properties

# Secrets - ممنوع رفعها
*.keystore
*.jks
*.alf
*.ulf
*.pem
.env

# Termux
.termux/
EOF

echo "== ملفات المشروع =="
cat > ProjectSettings/ProjectVersion.txt <<EOF
m_EditorVersion: ${UNITY_VERSION}
EOF

cat > Packages/manifest.json <<'EOF'
{
  "dependencies": {
    "com.unity.render-pipelines.universal": "17.3.0",
    "com.unity.ugui": "2.0.0",
    "com.unity.modules.ai": "1.0.0",
    "com.unity.modules.androidjni": "1.0.0",
    "com.unity.modules.animation": "1.0.0",
    "com.unity.modules.audio": "1.0.0",
    "com.unity.modules.imgui": "1.0.0",
    "com.unity.modules.jsonserialize": "1.0.0",
    "com.unity.modules.particlesystem": "1.0.0",
    "com.unity.modules.physics": "1.0.0",
    "com.unity.modules.terrain": "1.0.0",
    "com.unity.modules.ui": "1.0.0",
    "com.unity.modules.uielements": "1.0.0"
  }
}
EOF

echo "== ملفات C# =="
cat > Assets/Scripts/SaveSystem/SaveService.cs <<'EOF'
using System;
using System.IO;
using System.Security.Cryptography;
using System.Text;
using UnityEngine;

namespace CityOne.SaveSystem
{
    [Serializable]
    public class PlayerSaveData
    {
        public int version = 1;
        public long money = 500;
        public float playTimeSeconds;
        public string lastSavedUtc = "";
    }

    [Serializable]
    public class SaveEnvelope
    {
        public string payload;
        public string hash;
    }

    /// <summary>
    /// حفظ محلي: ملف رئيسي + نسخة احتياطية + بصمة للتحقق من سلامة البيانات.
    /// الكتابة تتم في ملف مؤقت ثم يُستبدل الملف الرئيسي، لتقليل خطر التلف.
    /// </summary>
    public static class SaveService
    {
        private const string FileName = "city_one_save.json";
        private const string Salt = "CITYONE-v1-integrity";

        private static string MainPath { get { return Path.Combine(Application.persistentDataPath, FileName); } }
        private static string BackupPath { get { return MainPath + ".bak"; } }
        private static string TempPath { get { return MainPath + ".tmp"; } }

        public static PlayerSaveData Load()
        {
            PlayerSaveData data;
            if (TryRead(MainPath, out data)) return data;

            if (TryRead(BackupPath, out data))
            {
                Debug.LogWarning("[SaveService] الملف الرئيسي تالف أو غير موجود، تمت الاستعادة من النسخة الاحتياطية.");
                return data;
            }

            return new PlayerSaveData();
        }

        public static bool Save(PlayerSaveData data)
        {
            if (data == null) return false;
            try
            {
                data.lastSavedUtc = DateTime.UtcNow.ToString("o");
                string payload = JsonUtility.ToJson(data);
                var envelope = new SaveEnvelope { payload = payload, hash = ComputeHash(payload) };
                File.WriteAllText(TempPath, JsonUtility.ToJson(envelope), Encoding.UTF8);

                PlayerSaveData existing;
                if (File.Exists(MainPath))
                {
                    // لا نستبدل النسخة الاحتياطية إلا إذا كان الملف الحالي سليماً
                    if (TryRead(MainPath, out existing)) File.Copy(MainPath, BackupPath, true);
                    File.Delete(MainPath);
                }
                File.Move(TempPath, MainPath);
                return true;
            }
            catch (Exception e)
            {
                Debug.LogError("[SaveService] فشل الحفظ: " + e.Message);
                return false;
            }
        }

        private static bool TryRead(string path, out PlayerSaveData data)
        {
            data = null;
            try
            {
                if (!File.Exists(path)) return false;
                var envelope = JsonUtility.FromJson<SaveEnvelope>(File.ReadAllText(path, Encoding.UTF8));
                if (envelope == null || string.IsNullOrEmpty(envelope.payload)) return false;
                if (envelope.hash != ComputeHash(envelope.payload)) return false;
                data = JsonUtility.FromJson<PlayerSaveData>(envelope.payload);
                return data != null;
            }
            catch (Exception)
            {
                return false;
            }
        }

        private static string ComputeHash(string payload)
        {
            using (var sha = SHA256.Create())
            {
                byte[] bytes = sha.ComputeHash(Encoding.UTF8.GetBytes(payload + Salt));
                return Convert.ToBase64String(bytes);
            }
        }
    }
}
EOF

cat > Assets/Scripts/Core/GameBootstrap.cs <<'EOF'
using CityOne.SaveSystem;
using UnityEngine;

namespace CityOne.Core
{
    /// <summary>
    /// نقطة بداية اللعبة: إعدادات الأداء الأساسية + تحميل/حفظ التقدم + شاشة اختبار بسيطة.
    /// </summary>
    public class GameBootstrap : MonoBehaviour
    {
        private PlayerSaveData _save;
        private Transform _cube;
        private float _fps = 60f;
        private GUIStyle _style;

        private void Awake()
        {
            Application.targetFrameRate = 60;
            QualitySettings.vSyncCount = 0;
            Screen.sleepTimeout = SleepTimeout.NeverSleep;
            _save = SaveService.Load();
        }

        private void Start()
        {
            var cube = GameObject.Find("TestCube");
            if (cube != null) _cube = cube.transform;
            InvokeRepeating(nameof(AutoSave), 30f, 30f);
        }

        private void Update()
        {
            float dt = Mathf.Max(Time.unscaledDeltaTime, 0.0001f);
            _fps = Mathf.Lerp(_fps, 1f / dt, 0.1f);
            _save.playTimeSeconds += Time.unscaledDeltaTime;
            if (_cube != null) _cube.Rotate(0f, 45f * Time.deltaTime, 0f);
        }

        private void AutoSave() { SaveService.Save(_save); }

        private void OnApplicationPause(bool paused) { if (paused && _save != null) SaveService.Save(_save); }

        private void OnApplicationQuit() { if (_save != null) SaveService.Save(_save); }

        private void OnGUI()
        {
            if (_style == null)
            {
                _style = new GUIStyle(GUI.skin.label);
                _style.normal.textColor = Color.white;
            }
            _style.fontSize = Mathf.Max(20, Screen.height / 20);
            string text = "CITY ONE  v" + Application.version +
                          "\nFPS: " + Mathf.RoundToInt(_fps) +
                          "\nSave OK: " + _save.lastSavedUtc;
            GUI.Label(new Rect(20, 20, Screen.width - 40, Screen.height / 2), text, _style);
        }
    }
}
EOF

cat > Assets/Editor/BuildScript.cs <<'EOF'
using System;
using System.IO;
using UnityEditor;
using UnityEditor.Build;
using UnityEditor.Build.Reporting;
using UnityEditor.SceneManagement;
using UnityEngine;

namespace CityOne.EditorTools
{
    /// <summary>
    /// سكربت البناء الذي يستدعيه GameCI. ينشئ المشهد الأول برمجياً (لا حاجة لـ Unity Editor)
    /// ويضبط إعدادات أندرويد ثم يبني APK.
    /// </summary>
    public static class BuildScript
    {
        private const string ScenePath = "Assets/Scenes/Boot.unity";

        public static void BuildAndroid()
        {
            try
            {
                CreateBootScene();
                ConfigureAndroid();

                string outPath = GetArg("-customBuildPath");
                if (string.IsNullOrEmpty(outPath)) outPath = "build/Android/CityOne.apk";
                string dir = Path.GetDirectoryName(outPath);
                if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);

                var options = new BuildPlayerOptions
                {
                    scenes = new[] { ScenePath },
                    locationPathName = outPath,
                    target = BuildTarget.Android,
                    options = BuildOptions.None
                };

                BuildReport report = BuildPipeline.BuildPlayer(options);
                BuildSummary summary = report.summary;
                if (summary.result != BuildResult.Succeeded)
                {
                    Debug.LogError("CITYONE_BUILD_FAILED: " + summary.result + " errors=" + summary.totalErrors);
                    EditorApplication.Exit(1);
                    return;
                }
                Debug.Log("CITYONE_BUILD_OK: " + summary.outputPath + " size=" + summary.totalSize);
            }
            catch (Exception e)
            {
                Debug.LogError("CITYONE_BUILD_EXCEPTION: " + e);
                EditorApplication.Exit(1);
            }
        }

        private static void ConfigureAndroid()
        {
            PlayerSettings.companyName = "CityOne";
            PlayerSettings.productName = "CITY ONE";
            PlayerSettings.bundleVersion = "0.1.0";
            PlayerSettings.SetApplicationIdentifier(NamedBuildTarget.Android, "com.cityone.game");
            PlayerSettings.SetScriptingBackend(NamedBuildTarget.Android, ScriptingImplementation.IL2CPP);
            PlayerSettings.Android.targetArchitectures = AndroidArchitecture.ARM64;
            PlayerSettings.Android.minSdkVersion = AndroidSdkVersions.AndroidApiLevel26;
            PlayerSettings.Android.targetSdkVersion = AndroidSdkVersions.AndroidApiLevelAuto;
            PlayerSettings.Android.bundleVersionCode = 1;
            PlayerSettings.defaultInterfaceOrientation = UIOrientation.LandscapeLeft;
            EditorUserBuildSettings.buildAppBundle = false;
        }

        private static void CreateBootScene()
        {
            Directory.CreateDirectory("Assets/Scenes");
            var scene = EditorSceneManager.NewScene(NewSceneSetup.EmptyScene, NewSceneMode.Single);

            var camGo = new GameObject("Main Camera");
            camGo.tag = "MainCamera";
            var cam = camGo.AddComponent<Camera>();
            cam.clearFlags = CameraClearFlags.SolidColor;
            cam.backgroundColor = new Color(0.07f, 0.12f, 0.2f);
            camGo.transform.position = new Vector3(0f, 1f, -4f);

            var lightGo = new GameObject("Directional Light");
            var light = lightGo.AddComponent<Light>();
            light.type = LightType.Directional;
            lightGo.transform.rotation = Quaternion.Euler(50f, -30f, 0f);

            var cube = GameObject.CreatePrimitive(PrimitiveType.Cube);
            cube.name = "TestCube";
            cube.transform.position = new Vector3(0f, 1f, 0f);

            var boot = new GameObject("GameBootstrap");
            boot.AddComponent<CityOne.Core.GameBootstrap>();

            EditorSceneManager.SaveScene(scene, ScenePath);
            AssetDatabase.Refresh();
        }

        private static string GetArg(string name)
        {
            string[] args = Environment.GetCommandLineArgs();
            for (int i = 0; i < args.Length - 1; i++)
            {
                if (args[i] == name) return args[i + 1];
            }
            return null;
        }
    }
}
EOF

echo "== GitHub Actions =="
cat > .github/workflows/android-build.yml <<'EOF'
name: Android Build

on:
  workflow_dispatch:
  push:
    branches: [main, master]

concurrency:
  group: android-build-${{ github.ref }}
  cancel-in-progress: true

jobs:
  build:
    name: Build APK
    runs-on: ubuntu-latest
    timeout-minutes: 90
    steps:
      - name: Free disk space
        run: |
          sudo rm -rf /usr/share/dotnet /usr/local/lib/android /opt/ghc /opt/hostedtoolcache/CodeQL || true
          df -h /

      - name: Checkout
        uses: actions/checkout@v4

      - name: Check Unity license secret
        env:
          UNITY_LICENSE: ${{ secrets.UNITY_LICENSE }}
        run: |
          if [ -z "$UNITY_LICENSE" ]; then
            echo "::error title=UNITY_LICENSE missing::أضف السر UNITY_LICENSE في Settings > Secrets and variables > Actions"
            exit 1
          fi

      - name: Cache Library
        uses: actions/cache@v4
        with:
          path: Library
          key: Library-Android-${{ hashFiles('Packages/manifest.json', 'ProjectSettings/ProjectVersion.txt') }}
          restore-keys: |
            Library-Android-

      - name: Build Android APK
        uses: game-ci/unity-builder@v4
        env:
          UNITY_LICENSE: ${{ secrets.UNITY_LICENSE }}
        with:
          targetPlatform: Android
          buildMethod: CityOne.EditorTools.BuildScript.BuildAndroid
          buildName: CityOne
          androidExportType: androidPackage
          versioning: None

      - name: Upload APK
        uses: actions/upload-artifact@v4
        with:
          name: CityOne-Android-APK
          path: build/Android/*.apk
          if-no-files-found: error
EOF

echo "== التوثيق =="
cat > docs/PROGRESS.md <<'EOF'
# CITY ONE - سجل التقدم

## المرحلة 1: التأسيس
- [x] هيكل مشروع Unity (Assets / Packages / ProjectSettings)
- [x] أنظمة المشروع كمجلدات مستقلة تحت Assets/Scripts
- [x] SaveService: حفظ محلي + نسخة احتياطية + تحقق من السلامة
- [x] GameBootstrap + مشهد اختبار يُنشأ برمجياً
- [x] سكربت بناء أندرويد (Assets/Editor/BuildScript.cs)
- [x] Workflow: .github/workflows/android-build.yml
- [ ] إعداد الترخيص UNITY_LICENSE (يحتاج تدخل المستخدم)
- [ ] أول بناء ناجح لـ APK (لم يُختبر بعد)
- [ ] تثبيت الـ APK على الهاتف وتأكيد ظهور المكعب والـ FPS

## قيد الانتظار (بعد نجاح أول APK)
- إعداد URP Asset وإعدادات الجودة (منخفض/متوسط/مرتفع/فائق)
- دعم العربية RTL في الواجهة (يتطلب حل تشكيل الحروف العربية)
- اختبارات EditMode
EOF

git add -A
git commit -m "Phase 1: Unity project skeleton, save system, Android build workflow"

echo ""
echo "تم. الآن ارفع الملفات بالأمر: git push"
echo "إذا طلب كلمة مرور فاستخدم Personal Access Token."
