# جرّبت — Monorepo

```
/user-app  /admin-app  /shared/core  /firebase  /.github/workflows  /docs
```

- لا يوجد Gradle Wrapper؛ GitHub Actions يثبّت Gradle 8.14.3 عبر `gradle/actions/setup-gradle`.
- الإصدارات كلها في `gradle/libs.versions.toml` (قيم أولية؛ ارفعها إن فشل الحل).
- الخطوات: عدّل Application IDs ← أضف الأسرار (`docs/SECRETS.md`) ← Push ← راقب Actions.
- المرجع: `docs/MASTER_PROMPT.md` — الحالة: `docs/PROJECT_CONTEXT.md`.
- Backend: `firebase/` (rules + indexes + Functions + اختبارات). التوقيع: `docs/SIGNING.md`.

## التصميم والهوية
- design/ : شاشات التصميم
- brand/ : ألوان الهوية Arctic Teal وصورة المرجع
