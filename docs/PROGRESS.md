# CITY ONE - سجل التقدم

## المرحلة 1: التأسيس
- [x] هيكل مشروع Unity (Assets / Packages / ProjectSettings)
- [x] أنظمة المشروع كمجلدات مستقلة تحت Assets/Scripts
- [x] SaveService: حفظ محلي + نسخة احتياطية + تحقق من السلامة
- [x] GameBootstrap + مشهد اختبار يُنشأ برمجياً
- [x] سكربت بناء أندرويد (Assets/Editor/BuildScript.cs)
- [x] Workflow: .github/workflows/android-build.yml
- [ ] إعداد الترخيص UNITY_LICENSE (يحتاج تدخل المستخدم)
- [ ] أول بناء ناجح لـ APK (لم يُختبر بعد)
- [ ] تثبيت الـ APK على الهاتف وتأكيد ظهور المكعب والـ FPS

## قيد الانتظار (بعد نجاح أول APK)
- إعداد URP Asset وإعدادات الجودة (منخفض/متوسط/مرتفع/فائق)
- دعم العربية RTL في الواجهة (يتطلب حل تشكيل الحروف العربية)
- اختبارات EditMode
