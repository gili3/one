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
