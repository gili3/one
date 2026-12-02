# PROJECT_CONTEXT — Locway

المرجع الكامل: `docs/MASTER_PROMPT.md` (النسخة المعدّلة). هذا الملف يلخّص الحالة والقرارات.

## الوصف
منصة اجتماعية لاكتشاف الأماكن ومشاركة التجارب. تطبيقان Android مستقلان (User / Admin) على Firebase. العربية RTL أولاً. السوق الأول: الخرطوم.

## القرارات المعتمدة
- Firestore: **europe-west3 (فرانكفورت)** — لا تُغيَّر بعد الإنشاء.
- مراجعة التجارب: **قبل النشر** (status: pending ← approved/rejected). الحقل يدعم التحويل لاحقاً عبر app_settings.
- الأسماء: تطبيق المستخدمين **Locway**، تطبيق الإدارة **Locway Manage**. الأيقونات من الصور المرفقة (store-assets/ للمتجر).
- تسجيل الدخول: Google + البريد + **ضيف** (Firebase Anonymous: تصفّح فقط، الكتابة ممنوعة بالقواعد). الهاتف في v3. تطبيق الإدارة بلا ضيف.
- Firebase: **مشروع واحد** يضم التطبيقين (قبل الإطلاق العام يُنصح بفصل مشروع إنتاج).
- target API 36. إصدارات المكتبات تُختار عند Phase 1 (أحدث مستقر متوافق).
- الفيديو، الفعاليات، الإشعارات: مؤجلة (الفيديو v3، الفعاليات والإشعارات v2).
- الإدارة: مصغّرة في v1.
- الاسم: **Locway** (تطبيق المستخدمين) و**Locway Manage** (الإدارة). الأيقونات خضراء/ذهبية؛ ثيم التطبيق الحالي Arctic Teal (#176B70 / #70B9B1 / #D8E9E5 / #F5F7F3 / #202F35) وقد يُعدَّل ليطابق الأيقونات.

## قرارات معلّقة
- [ ] Application ID لكل تطبيق (يحجب Phase 1).
- [ ] التحقق من تفعيل Blaze على مشروع جرّبت.
- [x] مزود الخرائط: **Google Maps** (maps-compose + clustering).
- [ ] اعتماد التصميم النهائي ونظام التنقل.

## المراحل
0 قرارات | 1 Foundation | 2 Auth & Security | 3 Places & Map | 4 Experiences & Feed | 5 Mini Admin + Google Play | 6 Test & Release v1 | 7 Events+Notifications+Full Admin (v2) | 8 Video, Phone, Perf (v3)

## قرارات تصميمية معتمدة (Phase 2)
- تجربة واحدة لكل مستخدم لكل مكان: معرّف المستند `{placeId}_{uid}`؛ التقييم داخل التجربة. أي تعديل يعيدها إلى `pending`.
- المتوسط وتوزيع النجوم والعدادات تُحسب بـ Cloud Functions (لا يكتبها العميل).
- الصلاحيات عبر Custom Claims: `admin`, `superAdmin`, `perms[]`. Super Admin يُنشأ فقط عبر workflow Set Super Admin.
- لا مجموعة `reviews` منفصلة؛ المحفوظات في `users/{uid}/savedPlaces`، والحظر في `users/{uid}/blocked`.
- التوقيع: Play App Signing + upload key (docs/SIGNING.md). Functions region: europe-west3 (نفس منطقة Firestore).

## تقدّم التنفيذ
- Phase 1–2 (أساس + دخول/أدوار/قواعد): مكتوبة، تنتظر نتيجة CI.
- Phase 3 (جزئي): أماكن + تصنيفات + مدن + بحث بالاسم + تفاصيل + حفظ، وإدارتها في Manage. **الخريطة التفاعلية معلّقة** بانتظار قرار المزود؛ حالياً زر «فتح في الخرائط» (geo: intent).
- المدينة مطلوبة دائماً في استعلام الأماكن (تطابق الفهارس). بحث الاسم prefix على `nameLower`.

## الحالة الحالية
Phase 2 مكتوب: وحدة `shared/auth` (دخول Google والبريد، تأكيد البريد، إعادة تعيين كلمة المرور، الملف الشخصي، حذف الحساب، بوابة الإدارة بالـ claims). الأيقونات مضافة. التالي: اختبار Phase 2 على جهاز ثم Phase 3 (الأماكن والخريطة).

## تحديث الخريطة (Phase 3 Map)
- تبويب «الخريطة» في تطبيق المستخدمين: علامات مجمّعة (Clustering)، فلاتر مدينة/تصنيف، بطاقة المكان (اسم، صورة، تقييم، عرض التفاصيل)، موقع المستخدم بإذنه.
- «أماكن حولك» بنطاقات 500 م / 1 كم / 3 كم عبر خلايا Geohash (الخلية + 8 جيران) ثم فلترة بالمسافة؛ يستعمل الفهرس الموجود (status + geohash).
- المفتاح: سرّ `MAPS_API_KEY` يُحقن عبر `manifestPlaceholders` (docs/SECRETS.md). لم يُبنَ بعد.
- مؤجل لـ Phase 4: «آخر تجربتين» و«عرض كل التجارب» في البطاقة، و«تجارب هذه المنطقة» (تعتمد على جمع experiences؛ الاستعلام الجغرافي جاهز بنفس الأسلوب).

## تحديث: اكتمال v1 كتابةً
- **التقييمات:** `RatingsScreen` تعرض توزيع النجوم من `places.ratingDist` (يُحسب بـ Function) وتُرشّح التجارب بنجمة معيّنة أو ترتّبها (الأحدث/الأعلى). فهرس إضافي: placeId + status + rating↑ + createdAt↓.
- **المحفوظات:** `SavedPlacesScreen` من تبويب «حسابي»؛ تُقرأ من `users/{uid}/savedPlaces` وتُتجاهل الأماكن المؤرشفة.
- **الخريطة:** بطاقة المكان تعرض آخر تجربتين معتمدتين (تُحمَّل عند اختيار المكان، وتُفلتر بقائمة الحظر).
- **Manage:** تبويب المراجعة له ثلاث قوائم (قيد المراجعة/منشورة/مخفية) عبر `moderateExperience`؛ تبويب «النظام» فيه سجل العمليات (`audit.read`) وإدارة الأدوار (Super Admin فقط). البحث عن مستخدم لمنحه دوراً يتم بالبريد عبر Function `lookupUserByEmail`.
- **App Check:** `AppCheckInstaller` في مجلدي `src/debug` و`src/release` لكل تطبيق (debug provider / Play Integrity) ويُستدعى من `Application.onCreate`.
- **الخصوصية:** صفحتا `/privacy` و`/delete-account` في `firebase/hosting/public` تُنشران بـ workflow `Deploy Firebase Hosting` (منفصل عن النشر الرئيسي).
