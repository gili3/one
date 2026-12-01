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
