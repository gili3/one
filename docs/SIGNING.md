# التوقيع (Play App Signing)

## المبدأ
جوجل تحتفظ بمفتاح التوقيع النهائي (**app signing key**) وتوقّع به تطبيقك للمستخدمين. أنت توقّع الـ AAB بمفتاح **رفع** (upload key) فقط، ولو ضاع يمكن استبداله من Play Console. اختر «Play App Signing» عند إنشاء التطبيق.

## الخطوات
1. شغّل workflow **Generate Play upload key** مرة واحدة (في مستودع **خاص**).
2. نزّل الـ artifact `upload-key-PRIVATE` خلال يوم واحد، واحفظ الملفات في مكان آمن خارج GitHub (مدير كلمات مرور)، ثم احذف الـ artifact.
3. أضف الأسرار من `secrets.txt`: `KEYSTORE_BASE64` و`KEYSTORE_PASSWORD` و`KEY_ALIAS` و`KEY_PASSWORD`.
4. في Play Console عند رفع أول AAB: اختر Play App Signing (يستخدم المفتاح الذي وقّعت به كمفتاح رفع). `upload_certificate.pem` للمرجع إن طُلب منك تسجيل شهادة الرفع.
5. ينفع مفتاح الرفع نفسه للتطبيقين.

## بصمات SHA لتسجيل الدخول بـ Google (مهم جداً)
أضفها في Firebase → Project settings → كل تطبيق Android، ثم **نزّل google-services.json من جديد**:

| البيئة | البصمات |
|---|---|
| dev | بصمة `keystore/debug.keystore` الثابتة (في المستودع) |
| prod | بصمة مفتاح الرفع **و**بصمة **App signing key** من Play Console ← Test and release ← App integrity |

بدون بصمة App signing key من Play، يعمل تسجيل الدخول في البناء المحلي ويفشل في النسخة المنزّلة من المتجر.

بصمة debug الثابتة:
- SHA-1: `DC:95:80:72:3F:D8:A7:71:80:E1:C8:FE:6C:71:62:0B:94:E5:0A:DD`
- SHA-256: `7F:1A:9C:15:95:AB:85:E1:CF:D2:24:D1:78:71:F6:FA:23:A4:00:D3:BF:03:10:62:F6:5C:17:9F:25:64:CF:C1`

## تحذيرات
- لا ترفع ملف upload.jks ولا كلمات المرور إلى المستودع (`.gitignore` يمنعه).
- مفتاح debug الموجود في المستودع غير سري عمداً؛ لا تستخدمه للإنتاج.
