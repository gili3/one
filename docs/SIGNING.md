# التوقيع (Play App Signing)

## المبدأ
جوجل تحتفظ بمفتاح التوقيع النهائي (**app signing key**) وتوقّع به تطبيقك للمستخدمين. أنت توقّع الـ AAB بمفتاح **رفع** (upload key) فقط، ولو ضاع يمكن استبداله من Play Console. اختر «Play App Signing» عند إنشاء التطبيق.

## الخطوات
1. شغّل workflow **Generate Play upload key** مرة واحدة (في مستودع **خاص**).
2. نزّل الـ artifact `upload-key-PRIVATE` خلال يوم واحد، واحفظ الملفات في مكان آمن خارج GitHub (مدير كلمات مرور)، ثم احذف الـ artifact.
3. أضف الأسرار من `secrets.txt`: `KEYSTORE_BASE64` و`KEYSTORE_PASSWORD` و`KEY_ALIAS` و`KEY_PASSWORD`.
4. في Play Console عند رفع أول AAB: اختر Play App Signing (يستخدم المفتاح الذي وقّعت به كمفتاح رفع). `upload_certificate.pem` للمرجع إن طُلب منك تسجيل شهادة الرفع.
5. ينفع مفتاح الرفع نفسه للتطبيقين.

## مفتاح واحد للجميع
بناء debug وrelease في CI يوقَّعان كلاهما بـ `one-release.jks` (عبر أسرار KEYSTORE_*). فتحتاج Firebase بصمة واحدة فقط:

- SHA-1: `72:5C:EB:0C:97:99:51:CC:41:86:9E:4E:C1:EE:CC:05:E1:76:3D:B5`
- SHA-256: `9F:72:0E:35:A9:4C:55:DD:F3:B0:8D:D3:A5:5B:D6:15:53:2C:33:8F:9E:64:90:C0:0D:56:C4:9C:AE:36:78:FE`

أضفها لكل تطبيق في Firebase، ثم نزّل google-services.json. وبعد أول AAB أضف أيضاً بصمة **App signing key** من Play Console ← Test and release ← App integrity (للنسخة المنزّلة من المتجر).

> `keystore/debug.keystore` في المستودع احتياطي فقط حين لا توجد أسرار (مثل fork)؛ لا تسجّل بصمته في Firebase.

## تحذيرات
- لا ترفع ملف upload.jks ولا كلمات المرور إلى المستودع (`.gitignore` يمنعه).
- مفتاح `keystore/debug.keystore` الاحتياطي غير سري عمداً.
