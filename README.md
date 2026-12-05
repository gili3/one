# جرّبت — Monorepo

```
/user-app  /admin-app  /shared  /firebase  /assets  /.github/workflows  /docs
```

- لا يوجد Gradle Wrapper؛ GitHub Actions يثبّت Gradle 8.14.3 عبر `gradle/actions/setup-gradle`.
- الإصدارات كلها في `gradle/libs.versions.toml` (قيم أولية؛ ارفعها إن فشل الحل).
- الخطوات: عدّل Application IDs ← أضف الأسرار (`docs/SECRETS.md`) ← Push ← راقب Actions.
- الحالة وما تبقى: `docs/REMAINING.md`. تعليمات العمل: `CLAUDE.md`.
- Backend: `firebase/` (rules + indexes + Functions + اختبارات). التوقيع: `docs/SIGNING.md`.

## التصميم والهوية
- assets/design/ : شاشات التصميم
- assets/brand/ : ألوان الهوية Arctic Teal والشعار
- assets/store/ : أيقونات Google Play

## التطويرات المستقبلية
بنود مؤجّلة عمداً، لكلٍّ منها شرط يحدّد وقت تنفيذه (التفاصيل في `docs/REMAINING.md`):

- **سقف 300 مكان في البحث:** البحث والخريطة يحمّلان حتى 300 مكان لكل مدينة ويبحثان في الذاكرة (`SEARCH_PLACES_CAP` في `SearchViewModel.kt` و`mapPlaces` في `PlacesRepository.kt`). المكان رقم 301 فما بعده لا يظهر في البحث. **متى:** حين تقترب أي مدينة من 300 مكان فعّال. **الحل:** فهرس بحث خارجي (Algolia أو Typesense أو Firebase Extension لـTypesense) مع مزامنة من Firestore؛ هو **خدمة مدفوعة** فيلزم قرار التكلفة قبله.
- **المنطقة الزمنية لكل مدينة:** حساب «مفتوح الآن» يستعمل منطقة الجهاز؛ يلزم حقل منطقة في المدينة ونموذج Manage عند إضافة مدينة خارج السودان.
- **صورة مصغّرة للفيديو:** تحتاج تبعية Coil للفيديو أو Media3.
- **Snackbar لأخطاء Manage** بدل النص الثابت (شكلي).
