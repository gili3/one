# PROJECT_CONTEXT — جرّبت (الاسم مؤقت)

المرجع الكامل: `docs/MASTER_PROMPT.md` (النسخة المعدّلة). هذا الملف يلخّص الحالة والقرارات.

## الوصف
منصة اجتماعية لاكتشاف الأماكن ومشاركة التجارب. تطبيقان Android مستقلان (User / Admin) على Firebase. العربية RTL أولاً. السوق الأول: الخرطوم.

## القرارات المعتمدة
- Firestore: **me-central2 (الدمام)** — لا تُغيَّر بعد الإنشاء.
- مراجعة التجارب: **قبل النشر** (status: pending ← approved/rejected). الحقل يدعم التحويل لاحقاً عبر app_settings.
- تسجيل الدخول: Google + البريد. الهاتف في v3.
- Firebase: **مشروع واحد** يضم التطبيقين (قبل الإطلاق العام يُنصح بفصل مشروع إنتاج).
- target API 36. إصدارات المكتبات تُختار عند Phase 1 (أحدث مستقر متوافق).
- الفيديو، الفعاليات، الإشعارات: مؤجلة (الفيديو v3، الفعاليات والإشعارات v2).
- الإدارة: مصغّرة في v1.
- الهوية Arctic Teal: #176B70 / #70B9B1 / #D8E9E5 / #F5F7F3 / #202F35.

## قرارات معلّقة
- [ ] Application ID لكل تطبيق (يحجب Phase 1).
- [ ] التحقق من تفعيل Blaze على مشروع جرّبت.
- [ ] مزود الخرائط (يُحسم في Phase 3؛ الطبقة قابلة للتبديل).
- [ ] اعتماد التصميم النهائي ونظام التنقل.

## المراحل
0 قرارات | 1 Foundation | 2 Auth & Security | 3 Places & Map | 4 Experiences & Feed | 5 Mini Admin + Google Play | 6 Test & Release v1 | 7 Events+Notifications+Full Admin (v2) | 8 Video, Phone, Perf (v3)

## قرارات تصميمية معتمدة (Phase 2)
- تجربة واحدة لكل مستخدم لكل مكان: معرّف المستند `{placeId}_{uid}`؛ التقييم داخل التجربة. أي تعديل يعيدها إلى `pending`.
- المتوسط وتوزيع النجوم والعدادات تُحسب بـ Cloud Functions (لا يكتبها العميل).
- الصلاحيات عبر Custom Claims: `admin`, `superAdmin`, `perms[]`. Super Admin يُنشأ فقط عبر workflow Set Super Admin.
- لا مجموعة `reviews` منفصلة؛ المحفوظات في `users/{uid}/savedPlaces`، والحظر في `users/{uid}/blocked`.
- التوقيع: Play App Signing + upload key (docs/SIGNING.md). Functions region: me-central2.

## الحالة الحالية
Backend (rules/indexes/functions/tests) و signing جاهزة. التالي: واجهات Phase 2 في التطبيقين (دخول، ملف، حذف حساب، بوابة الأدوار) ثم Phase 3.
