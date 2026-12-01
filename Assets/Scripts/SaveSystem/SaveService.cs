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
