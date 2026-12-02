# الأسرار المطلوبة (GitHub → Settings → Secrets and variables → Actions)

كل ملف يُحوَّل إلى base64 قبل لصقه: `base64 -w0 file` (على الجوال: أي أداة base64 أو اطلب مني تحويله).

## البناء التجريبي (اختياري في أول بناء)
| Secret | المحتوى |
|---|---|
| USER_GOOGLE_SERVICES_DEV | google-services.json لتطبيق المستخدمين (Firebase dev) |
| ADMIN_GOOGLE_SERVICES_DEV | google-services.json لتطبيق الإدارة (Firebase dev) |

## الإصدار (release.yml)
| Secret | المحتوى |
|---|---|
| USER_GOOGLE_SERVICES_PROD / ADMIN_GOOGLE_SERVICES_PROD | ملفات prod |
| KEYSTORE_BASE64 | ملف keystore (upload key) |
| KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD | بيانات المفتاح |

## نشر Firebase (firebase-deploy.yml وset-super-admin.yml) — أنشئ Environments باسم dev وprod
| Secret | المحتوى |
|---|---|
| FIREBASE_SA_DEV / FIREBASE_SA_PROD | مفتاح Service Account (JSON، base64). الأدوار: Firebase Admin، Cloud Functions Admin، Service Account User، Artifact Registry Writer |
| FIREBASE_PROJECT_DEV / FIREBASE_PROJECT_PROD | معرّف مشروع Firebase |

## قبل أول بناء
عدّل `userAppId` و`adminAppId` في `gradle.properties`. البناء يفشل عمداً برسالة واضحة إن بقيا `CHANGE_ME`.

## ترتيب التشغيل بعد الأسرار
1. Firebase tests (تلقائي) ← 2. Deploy Firebase (dev) ← 3. سجّل دخولاً بحسابك من التطبيق مرة ← 4. Set Super Admin (dev) ← 5. كرّر لـ prod.
