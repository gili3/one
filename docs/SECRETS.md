# الأسرار المطلوبة (مشروع Firebase واحد للتطبيقين)

GitHub ← Settings ← Secrets and variables ← Actions. الملفات تُحوَّل إلى base64: `base64 -w0 file`.

| Secret | المحتوى |
|---|---|
| USER_GOOGLE_SERVICES | google-services.json لتطبيق المستخدمين (base64) |
| ADMIN_GOOGLE_SERVICES | google-services.json لتطبيق الإدارة (base64) |
| KEYSTORE_BASE64 | ملف مفتاح الرفع (base64) |
| KEYSTORE_PASSWORD | كلمة مرور المخزن |
| KEY_ALIAS | `one` |
| KEY_PASSWORD | كلمة مرور المفتاح (نفس المخزن غالباً) |
| FIREBASE_SA | مفتاح Service Account (JSON، base64). الأدوار: Firebase Admin، Cloud Functions Admin، Service Account User، Artifact Registry Writer |
| FIREBASE_PROJECT | معرّف مشروع Firebase |

## Firebase Authentication — فعّل ثلاثة مزودين
Google، Email/Password، **Anonymous** (للضيف).

## قبل أول بناء
عدّل `userAppId` و`adminAppId` في `gradle.properties` (يفشل البناء عمداً إن بقيا `CHANGE_ME`).

## بصمة SHA (واحدة)
كل البناءات (debug وrelease) تُوقَّع بـ one-release.jks، فسجّل بصمته فقط لكل تطبيق في Firebase:
- SHA-1 `72:5C:EB:0C:97:99:51:CC:41:86:9E:4E:C1:EE:CC:05:E1:76:3D:B5`
- SHA-256 `9F:72:0E:35:A9:4C:55:DD:F3:B0:8D:D3:A5:5B:D6:15:53:2C:33:8F:9E:64:90:C0:0D:56:C4:9C:AE:36:78:FE`
- بعد أول AAB: بصمة App signing key من Play Console.
ثم نزّل google-services.json بعد الإضافة.

## ترتيب التشغيل
CI ← Deploy Firebase ← سجّل دخولاً بحسابك من التطبيق مرة ← Set Super Admin.

## ملاحظة
مشروع واحد يعني أن بيانات التجربة والإنتاج مشتركة. قبل الإطلاق العام يُنصح بمشروع إنتاج منفصل (يكفي تغيير الأسرار الأربعة: الملفين و FIREBASE_SA و FIREBASE_PROJECT).

## مفتاح Google Maps (Phase 3)
- Secret جديد: `MAPS_API_KEY` (يُحقن في Manifest عبر `manifestPlaceholders`؛ إن غاب يُبنى التطبيق وتظهر الخريطة رمادية).
- Google Cloud Console ← APIs & Services ← فعّل **Maps SDK for Android** ← Credentials ← Create API key.
- قيّد المفتاح: Android apps ← package `userAppId` + بصمة SHA-1 أعلاه. وقيّد الـ API على Maps SDK for Android فقط.
- التكلفة: Maps SDK for Android (تحميل الخرائط الديناميكية) مجاني بلا حد حالياً، لكن راجع تسعير Google قبل الإطلاق.

## مفتاح الخرائط في تطبيق الإدارة
- تطبيق Manage يستعمل الخريطة الآن لتحديد موقع المكان (بدل كتابة خط الطول والعرض)، ويقرأ نفس السر `MAPS_API_KEY`.
- في Google Cloud ← Credentials: أضف لقيد المفتاح تطبيق Android ثانياً: package `adminAppId` + نفس بصمة SHA-1 (أو أنشئ مفتاحاً ثانياً للإدارة).
- بلا مفتاح يُبنى التطبيق وتظهر الخريطة رمادية ولا يمكن اختيار الموقع.

## بيئتان: staging وproduction (D11)
- GitHub ← Settings ← Environments ← أنشئ `staging` و`production`. سرّ البيئة يحلّ محل سرّ المستودع بالاسم نفسه، فيكفي أن تضع في `production` الأسرار الأربعة: `USER_GOOGLE_SERVICES` و`ADMIN_GOOGLE_SERVICES` و`FIREBASE_SA` و`FIREBASE_PROJECT` لمشروع Firebase الإنتاج. وعلى `production` فعّل **Required reviewers** ليحتاج كل بناء أو نشر موافقتك.
- الأسرار المشتركة (`KEYSTORE_*` و`KEY_*` و`MAPS_API_KEY`) تبقى على مستوى المستودع.
- متغير مستودع (Variables لا Secrets) اسمه `FIREBASE_TOOLS_VERSION`: أحدث إصدار مستقر من `npm view firebase-tools version`. النشر يفشل عمداً بدونه.
- **Build release:** يشغّل اختبارات Android (CI) أولاً ولا يبني إن فشل. اختر `environment` و`version_name`، أو ادفع وسم `v1.2.0` فيُبنى التطبيقان لـ`production` بـ`versionName 1.2.0`.
- **Deploy Firebase:** مستقل، يشغّل اختبارات Firebase (CI) أولاً، بلا `--force`. اختر `environment` والخطوة بالترتيب: `indexes` ثم `functions` ثم `rules` ثم `hosting` (أو `all`).

## الحد الأدنى للإصدار (R-02)
- أنشئ في Firestore (Console) المستند `app_settings/versions` بحقل رقمي `minUserVersionCode`. النسخة التي `versionCode` لها أقل منه ترى شاشة «يلزم تحديث التطبيق» بدل التطبيق.
- `versionCode` لبناء CI = رقم تشغيل GitHub Actions (يظهر في اسم التشغيل). ضع الحد الأدنى برقم أقدم بناء تريد السماح به.
- بناء التطوير المحلي `versionCode = 1`: لا تضع حداً أدنى قبل نشر بناء أحدث من أي نسخة تريد استمرارها.
- حذف المستند أو القيمة 0 يلغي الحد. فشل قراءته لا يمنع أحداً.

## متغيرات البيئة (Variables لا Secrets) — تُضبط لكل بيئة: Settings ← Environments
| المتغير | الاستعمال |
|---|---|
| `FIREBASE_STORAGE_BUCKET` | **إلزامي للنشر.** اسم الـbucket كما في Console ← Storage (مثل `my-project.firebasestorage.app`). يُحقن في `firestore.rules`؛ بدونه يتوقف النشر. لا تنشر القواعد يدوياً من Console أو `firebase deploy`: الملف المحفوظ فيه رمز `__STORAGE_BUCKET__` فترفض القواعد كل روابط الصور. |
| `FIREBASE_TOOLS_VERSION` | إصدار firebase-tools المثبّت (إلزامي للنشر). |
| `STAFF_GOOGLE_ONLY` | `true` لإلزام الموظفين بالدخول بـGoogle. شغّل أولاً دالة فحص الموظفين (Super Admin) وتأكد أن كل موظف مربوط بـGoogle. الافتراضي: مطفأ. |
| `ANDROID_PACKAGE` و`ANDROID_CERT_SHA256` | لملف App Links وزر Play في صفحة المشاركة (كلاهما أو لا شيء). |
| `LINK_HOST` | النطاق المجرد لروابط المشاركة في تطبيق المستخدمين (يُقرأ عند بناء release)؛ إن تُرك فارغاً اختفت أزرار المشاركة. |

## Bootstrap (مرة واحدة)
شغّل workflow **Bootstrap** على فرعك: ينشئ `package-lock.json` وملفي `lint-baseline.xml` ويلتزم بها. بعده يصير فحص lint إلزامياً في CI. ثم شغّل CI يدوياً على الفرع.
