# بناء Release + R8 لتطبيق TRISM+

## ما هو مهيّأ في المشروع

- بناء `release` فيه `minifyEnabled` و`shrinkResources` مفعّلان (R8: تصغير
  وتعتيم الكود وحذف الموارد غير المستعملة)، و`debuggable` مقفل.
- قواعد الحماية في `app/proguard-rules.pro`، مفحوصة على الكود الحالي:
  استخراج الوسائط عبر WebView و`evaluateJavascript` و`MediaGrabber`،
  وFFmpegKit وJNI، وCompose، وWorkManager، والـenums المحفوظة بالاسم
  (`DownloadStatus.valueOf`). كود التطبيق نفسه غير محمي بالكامل عمداً
  حتى يصغر ويتعتّم فعلياً.
- `app/src/main/res/raw/keep.xml` يحمي رسوم الأيقونة من حذف الموارد.
- التوقيع من متغيرات البيئة نفسها المستعملة للـdebug، بدون أي سر في
  الكود: `ANDROID_KEYSTORE_PATH` (ملف `.jks` مفكوك من
  `ANDROID_KEYSTORE_BASE64`) و`ANDROID_KEYSTORE_PASSWORD` و
  `ANDROID_KEY_ALIAS` و`ANDROID_KEY_PASSWORD`.
- إذا غابت متغيرات التوقيع، بناء release يفشل برسالة واضحة بدل إنتاج
  APK غير موقّع لا يثبّت.

## ما يجب أن تفعله كعبورة في البناء

1. في الـworkflow: فكّ `ANDROID_KEYSTORE_BASE64` إلى ملف `.jks` وصدّر
   مساره في `ANDROID_KEYSTORE_PATH`، ومرّر الأسرار الثلاثة الباقية
   كمتغيرات بيئة لخطوة البناء (نفس ما هو معمول للـdebug).
2. شغّل `./gradlew assembleRelease` بدل `assembleDebug`.
3. الـAPK الناتج في `app/build/outputs/apk/release/*.apk` — عدّل مسار
   رفع الـartifact في الـworkflow ليشير إليه.
4. احفظ ملف الـmapping الناتج
   `app/build/outputs/mapping/release/mapping.txt` مع كل بناء release
   وبشكل خاص (لا يُنشر): بدونه لا يمكن فك تعتيم تقارير الأعطال.
5. قبل الإرسال لجعفر: تأكد أن الـAPK موقّع بنفس الشهادة السابقة حتى
   يثبّت فوق النسخة الحالية، وجرّب على جهاز: الشير من يوتيوب/فيسبوك/
   انستا/تيك توك، وتحويل MP3، والجدولة — هي الأسطح التي يمسّها R8.

ملاحظة: البناء مضبوط على معمارية arm64-v8a فقط (أجهزة حديثة
64-بت) بقرار جعفر، حتى تبقى مكتبات FFmpeg وlibtorrent الأصلية
بنسخة واحدة ويطلع الـAPK أخف. لا تُبنى نسخ armeabi-v7a أو x86.
