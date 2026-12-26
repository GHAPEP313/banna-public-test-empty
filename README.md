# TRISM+ DOWNLOAD MANAGER

مشروع أندرويد أصلي بـ Kotlin + Jetpack Compose، بواجهة Prism البلورية
بثلاثة أوضاع: حسب الجهاز، فاتح Prism، داكن Prism، وخمس لغات
(العربية الفصحى، الإنجليزية، الفرنسية، الألمانية، التركية).
المالك: Jaafar (جعفر الصادق الإبراهيم) — https://jaafarai.cv

- الحزمة: `com.jaafar.prismdownload`
- `minSdk 26`، `compileSdk/targetSdk 35`
- لم يُبنَ APK في بيئة الإعداد، ولم يُختبر المشروع على جهاز بعد. البناء والاختبار عند Jaafar.

> نزّل فقط المحتوى الذي تملك حق تنزيله أو لديك إذن صريح بتنزيله.

## البناء

### Android Studio
1. افتح مجلد المشروع في Android Studio.
2. انتظر مزامنة Gradle وتنزيل الاعتماديات من Google Maven وMaven Central.
3. إذا طلب Android Studio إنشاء Gradle Wrapper، وافق؛ ملف `gradle/wrapper/gradle-wrapper.properties`
   موجود، لكن `gradle-wrapper.jar` و`gradlew` غير مضمّنين في هذه الحزمة.
4. للتجربة: Run على جهاز/محاكي، أو Build ← Build APK(s).
5. للإصدار: Build ← Generate Signed App Bundle / APK، وأنشئ مفتاح توقيع خاصاً واحتفظ بنسخة احتياطية آمنة منه.

### Banna
1. ارفع ZIP المشروع إلى Banna.
2. اختر مشروع Gradle/Android الموجود في جذر الحزمة.
3. ابنِ `assembleDebug` للتجربة أو `assembleRelease` مع توقيعك للإصدار.
4. إذا اشتكى Banna من غياب Wrapper، ولّده أولاً من Android Studio أو من Gradle محلي:
   `gradle wrapper --gradle-version 8.9`

### GitHub Actions
يوجد Workflow جاهز في `.github/workflows/android.yml`. عند الدفع إلى GitHub:
- يثبّت JDK 17 وAndroid SDK.
- يولّد Gradle Wrapper.
- يبني `assembleDebug`.
- يرفع APK التجريبي كـ Artifact.

هذا Workflow للتجربة فقط؛ APK الإصدار يحتاج مفتاح توقيعك وأسرار GitHub الخاصة بك،
ولا تضع مفتاح التوقيع أو كلمات المرور داخل المستودع.

## الصلاحيات ولماذا

| الصلاحية | السبب |
|---|---|
| `INTERNET` | تنزيل الملفات وتصفح الويب |
| `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE` | معرفة الاتصال وتطبيق Wi-Fi فقط |
| `POST_NOTIFICATIONS` | إشعارات التقدم والاكتمال على Android 13+ |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC` | استمرار التنزيل بالخلفية |
| `WAKE_LOCK` | منع نوم المعالج أثناء تنزيل نشط |
| `VIBRATE` | اهتزاز اختياري عند الاكتمال |
| `RECEIVE_BOOT_COMPLETED` | محفوظة لاستئناف الجدولة بعد الإقلاع؛ WorkManager يدير جدولة v1 |
| `WRITE_EXTERNAL_STORAGE` حتى API 28 | Android 8/9 فقط لكتابة مجلد Download العام؛ Android 10+ عبر MediaStore بلا صلاحية تخزين |

التنزيلات المكتملة تُنشر افتراضياً في مجلد Download العام، داخل مجلد
التطبيق ثم مجلد حسب نوع الملف:
`Download/TRISM+/فيديو/` و`Download/TRISM+/صوت/` و`Download/TRISM+/صور/`
و`Download/TRISM+/مستندات/` و`Download/TRISM+/أرشيف/`
و`Download/TRISM+/تطبيقات/` و`Download/TRISM+/ترجمة/`
و`Download/TRISM+/تورنت/` و`Download/TRISM+/أخرى/`.
أثناء التنزيل تبقى الأجزاء في staging خاص بالتطبيق (مع `.nomedia`)
لأن Scoped Storage لا يسمح بالكتابة المباشرة الحرة في Download العام
على Android 10+، ولأن الكتابة متعددة الأجزاء/التورنت تحتاج ملفاً حقيقياً
قابلاً للبحث. عند الاكتمال يُنسخ الملف عبر MediaStore.Downloads مع
`RELATIVE_PATH=Download/TRISM+/<النوع>` وMIME حقيقي و`IS_PENDING`
حتى نهاية النسخ، فتُفهرس الفيديوهات والصوتيات والصور وتظهر في
الاستوديو. الخزنة داخل مساحة التطبيق الخاصة ولا تُنشر في MediaStore.

## ما يعمل فعلياً في v1

- HTTP/HTTPS مباشر، مع Probe لمعرفة الحجم ودعم Range.
- Multi-part حتى 32 اتصالاً عندما يدعم الخادم Range وحجم الملف مناسب،
  وFallback لاتصال واحد عند غياب Range أو صغر الملف.
- Pause / Resume / Cancel / Retry، وحفظ مواضع الأجزاء في `downloads.json`
  وملف `.part` للاستئناف بعد إغلاق التطبيق.
- Foreground Service وإشعار تقدم وإجراء «إيقاف الكل»، وإشعار اكتمال مع صوت/اهتزاز اختياريين.
- طابور وحد تنزيلات متزامنة حتى 30، وطوابير مسماة وبدء/إيقاف/حذف لكل طابور.
- حد سرعة عام ولكل تنزيل، Wi-Fi only، إعادة محاولة بعدد وتأخير قابلين للضبط.
- Proxy HTTP مع مصادقة اختيارية، Headers مخصصة، وBasic Auth.
- تحديث رابط منتهي مع الاحتفاظ بمواضع الأجزاء المحفوظة.
- Checksum MD5 وSHA-256 وحساب/مقارنة البصمة.
- فتح ومشاركة الملف عبر FileProvider.
- تصنيف تلقائي، بحث، فرز، وفلترة بالتصنيف والحالة.
- Pause/Start/Remove all، واستيراد روابط من نص وتصدير الروابط للحافظة.
- الحافظة تُقرأ فقط عند ضغط زر اللصق، ولا تُراقب عند فتح التطبيق.
- جدولة فردية عبر WorkManager.
- خزنة ملفات مخفية داخل مساحة التطبيق، محمية بـ PIN محفوظ بـ PBKDF2.
  الملفات المكتملة تُشفَّر AES-256-GCM، ولا تظهر في قائمة التنزيلات حتى تُفتح الخزنة.
- متصفح WebView فعلي: تبويبات، إشارات مرجعية، سجل، وضع خاص،
  اعتراض روابط التنزيل، واستخراج روابط ملفات/وسائط من الصفحة وإرسالها للمحرك.
- استقبال روابط HTTP/HTTPS عبر VIEW ومشاركة نص من تطبيقات أخرى.
- HLS: اختيار أعلى Variant، تنزيل المقاطع بالتسلسل، دعم `#EXT-X-MAP`
  وفك تشفير AES-128، وحفظ رقم المقطع التالي للاستئناف، ودمج المقاطع في `.ts`.
- Torrent حقيقي بمحرك FrostWire jlibtorrent (MIT): روابط magnet، ملفات
  `.torrent` محلية أو عبر HTTP، تقدم وسرعة تنزيل/رفع وأقران وبذور،
  إيقاف واستئناف وحذف، اختيار ملفات من التفاصيل، حفظ Metadata وResume
  داخل مساحة التطبيق، وإيقاف البذر عند اكتمال الملفات المختارة.
- FTP/FTPS: وضع سلبي ثنائي، استئناف بـ REST، وAUTH TLS لـ FTPS.
- DASH أساسي ومباشر: SegmentTemplate/SegmentList/SegmentBase، والبث
  المباشر ينزّل النافذة المتاحة حالياً. إذا وُجد مسار صوت مرافق يُدمجان بعد التنزيل.

## حدود صريحة

- المحتوى المحمي بـ DRM أو الروابط الموقّعة التي لا يعرضها المشغّل لا تُفكّ.
- إذا لم يتوفر مسار صوت مرافق، يُحفظ مسار DASH المختار وحده.
- الحفظ المكتمل في `Download/TRISM+/<النوع>` العام عبر MediaStore؛ staging أثناء التنزيل خاص بالتطبيق، واسم مجلد التطبيق قابل للتغيير من الإعدادات مع بقاء مجلد النوع دائماً.
- ملف الخزنة أثناء التنزيل يبقى نصياً حتى يكتمل ثم يُشفَّر.
- لا حسابات ولا مزامنة سحابية ولا إعلانات. يوجد عدّاد تثبيت مجهول يرسل معرّفاً عشوائياً واسم الإصدار إلى `https://jaafarai.cv/trism/count` مرة كل 7 أيام، بلا بيانات جهاز أو تنزيلات.

## مصفوفة ميزات صادقة

| المجال | Prism | 1DM+ | هذا المشروع v1 |
|---|---|---|---|
| Multi-connection | حتى 32 | حتى 32 جزءاً | حتى 32 عند دعم Range |
| Resume بعد الإغلاق | نعم | نعم | نعم، بمواضع أجزاء محفوظة |
| Browser integration | إضافة خارجية | متصفح داخلي | متصفح داخلي + مشاركة روابط |
| Video/MP3 extraction | نعم | نعم | نعم من المتصفح والمشاركة + تحويل صوت |
| Torrent/magnet | نعم | نعم | نعم، jlibtorrent + اختيار ملفات |
| HLS | نعم | نعم | نعم + AES-128، دمج `.ts` |
| DASH / FTP | نعم | محدود/حسب النسخة | DASH أساسي/مباشر + FTP/FTPS |
| Queues/Scheduler | نعم | نعم | نعم |
| Speed limit | نعم | عام ولكل تنزيل | عام ولكل تنزيل |
| Proxy/Auth/Headers | جزئي/حسب الإعداد | نعم | HTTP Proxy + Basic Auth + Headers |
| Checksum | SHA-256 لملفات AI | MD5 | MD5 + SHA-256 |
| Hidden vault | لا | إخفاء ملفات | خزنة PIN مع تشفير الملفات المكتملة |
| Clipboard monitor | نعم | Smart download | عند فتح التطبيق فقط |
| Hugging Face models | نعم | لا | لا، إلا كرابط ملف مباشر |
| MCP/CLI للوكلاء | نعم | لا | لا |

## بنية المشروع

```text
app/src/main/java/com/jaafar/prismdownload/
  MainActivity.kt      الواجهة العربية وشاشات التنزيلات/الطوابير/الإحصائيات/الإعدادات
  Browser.kt           متصفح WebView والتبويبات والتقاط الروابط
  Engine.kt            محركات HTTP/FTP/HLS/DASH/Torrent والطابور والخزنة
  Store.kt             حفظ التنزيلات والإعدادات والإشارات والسجل وPIN
  Models.kt            النماذج والتصنيف والتنسيق والبصمات
  PublicDownloads.kt   نشر المكتمل في Download/TRISM+/<النوع> عبر MediaStore وفهرسة الاستوديو
  DownloadService.kt   Foreground Service وWakeLock
  Notifications.kt     قنوات وإشعارات التقدم والاكتمال
  Scheduler.kt         WorkManager للجدولة
  TorrentManager.kt    محرك BitTorrent الحقيقي (jlibtorrent)
  L10n.kt              خمس لغات: عربية فصحى/إنجليزية/فرنسية/ألمانية/تركية
```

## الإسناد والتراخيص

- Prism مشروع مفتوح المصدر برخصة MIT، Copyright (c) 2026 Jan Sechovec and Prism contributors.
  هذا المشروع تنفيذ أندرويد أصلي مستوحى من أفكار Prism وشكله العام، مع حفظ إشعار الترخيص في
  `THIRD_PARTY_NOTICES.md`.
- 1DM+ تطبيق مملوك لأصحابه. لم يُنسخ كوده أو أصوله ولم يُفكّ؛ أُخذت الميزات العامة فقط
  ونُفذت أصلياً.
- OkHttp وAndroidX وJetpack Compose وWorkManager تخضع لتراخيصها الخاصة،
  وتُجلب كاعتماديات عند البناء.
