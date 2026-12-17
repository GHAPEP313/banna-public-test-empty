# أول بناء — مدير تنزيل جعفر (Kotlin)

هذه النسخة المحدثة أصلحت نقطتين وقائيتين قبل أول بناء:
- إضافة `@OptIn(ExperimentalMaterial3Api::class)` فوق `AddDownloadDialog`.
- إعلان مكتبة `kotlinx-coroutines-android:1.8.1` صراحة بدل الاعتماد على مكتبة وسيطة.

مراجعة ثابتة للكود والمانيفست والموارد لم تجد خطأ ترجمة مؤكداً، لكن المشروع لم يُبنَ بعد؛ النتيجة الحقيقية تظهر عند بنائك.

## الخطوات
1. فك ضغط ZIP وافتح مجلد `jaafar-prism-android` نفسه في Android Studio (ليس المجلد الذي فوقه).
2. إذا طلب Android Studio إنشاء Gradle Wrapper وافق — ملفات `gradlew` و`gradle-wrapper.jar` غير مضمّنة، و`gradle-wrapper.properties` يحدد Gradle 8.9.
3. إذا طلب SDK، ثبّت **Android SDK Platform 35** من SDK Manager.
4. انتظر انتهاء Gradle Sync وتنزيل المكتبات.
5. للتجربة: **Build ← Build APK(s)** أو Run على تلفونك.
6. APK التجريبي يظهر عادة في `app/build/outputs/apk/debug/`.

إذا وقف البناء، ابعث لقطة شاشة لرسالة الخطأ الحمراء كاملة مع اسم الملف ورقم السطر، ومنصلحها من هناك.
