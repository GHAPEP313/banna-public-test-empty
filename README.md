# مدير تنزيل جعفر — Jaafar Prism Download

مشروع أندرويد أصلي بـ Kotlin + Jetpack Compose، واجهة عربية RTL داكنة بأسلوب Prism
(liquid glass وشعاع ألوان)، ومحرك تنزيل HTTP/HTTPS وHLS فعلي.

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
| `WRITE_EXTERNAL_STORAGE` حتى API 32 | توافق الأجهزة القديمة فقط |

الملفات تُحفظ افتراضياً في مجلد Downloads الخاص بالتطبيق على Android 10+:
`Android/data/com.jaafar.prismdownload/files/Download/JaafarPrism/`
وهذا بسبب Scoped Storage. الخزنة داخل مساحة التطبيق الخاصة.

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
- مراقبة حافظة اختيارية عند عودة التطبيق للمقدمة، مع تنبيه واضح بحدود أندرويد.
- جدولة فردية عبر WorkManager.
- خزنة ملفات مخفية داخل مساحة التطبيق، محمية بـ PIN محفوظ كبصمة SHA-256 مع Salt ثابت.
  ملاحظة: هذه إخفاء وحماية وصول داخل التطبيق، وليست تشفير ملفات كاملاً.
- متصفح WebView فعلي: تبويبات، إشارات مرجعية، سجل، وضع خاص،
  اعتراض روابط التنزيل، واستخراج روابط ملفات/وسائط من الصفحة وإرسالها للمحرك.
- استقبال روابط HTTP/HTTPS عبر VIEW ومشاركة نص من تطبيقات أخرى.
- HLS غير المشفر: اختيار أعلى Variant من Master Playlist، تنزيل المقاطع بالتسلسل،
  دعم `#EXT-X-MAP`، وحفظ رقم المقطع التالي للاستئناف، ودمج المقاطع في ملف `.ts`.

## غير مكتمل / غير مفعّل صراحة

| الميزة | الحالة |
|---|---|
| Torrent / magnet | غير مفعّل. توجد واجهة `TorrentEngine` فقط، والواجهة تعلن ذلك. |
| كشف فيديو/صوت الصفحات | مفعّل في المتصفح: عناصر video/source، روابط الشبكة، روابط مضمّنة بالسكربتات، وصيغ يوتيوب المباشرة من بيانات المشغّل مع الجودات. الروابط الموقّعة (signatureCipher) وDRM لا تُفكّ. |
| FTP/FTPS | غير منفذ في v1. |
| DASH | أساسي: SegmentTemplate/SegmentList/SegmentBase، مسار واحد بالجودة المختارة بلا دمج صوت. المباشر (live) وDRM مرفوضان برسالة واضحة. |
| HLS مشفر AES-128 أو DRM | يُرفض برسالة واضحة؛ لا يوجد فك تشفير. |
| إضافة متصفح خارجي | غير موجودة؛ المتصفح الداخلي ومشاركة الروابط بديل v1. |
| تنزيل مباشر لبطاقة SD أو مجلد عام اختياري | غير منفذ؛ الحفظ في Downloads الخاص بالتطبيق بسبب Scoped Storage. |
| تشفير الخزنة | غير منفذ؛ PIN وإخفاء فقط. |
| حسابات/مزامنة سحابية/إعلانات/Telemetry | غير موجودة. |

### اعتماديات مقترحة لاحقاً، بعد فحص الترخيص والحجم والدعم
- Torrent: `libtorrent4j` أو مكتبة BitTorrent أندرويد محدثة، مع مكتبات Native لكل ABI،
  واختيار ملفات، DHT/PEX، وحدود Seeding.
- Video/MP3: غلاف yt-dlp لأندرويد + ffmpeg، أو NewPipeExtractor للمواقع المدعومة،
  مع مراجعة قانونية وشروط كل موقع ودمج الصوت/الفيديو والترجمة.
- FTP: محرك بروتوكول صريح واختبارات منفصلة. DASH: دمج صوت/فيديو وبث مباشر لاحقاً.

## مصفوفة ميزات صادقة

| المجال | Prism | 1DM+ | هذا المشروع v1 |
|---|---|---|---|
| Multi-connection | حتى 32 | حتى 32 جزءاً | حتى 32 عند دعم Range |
| Resume بعد الإغلاق | نعم | نعم | نعم، بمواضع أجزاء محفوظة |
| Browser integration | إضافة خارجية | متصفح داخلي | متصفح داخلي + مشاركة روابط |
| Video/MP3 extraction | نعم | نعم | غير مفعّل |
| Torrent/magnet | نعم | نعم | غير مفعّل |
| HLS | نعم | نعم | نعم لغير المشفر، دمج `.ts` |
| DASH / FTP | نعم | محدود/حسب النسخة | غير منفذ |
| Queues/Scheduler | نعم | نعم | نعم |
| Speed limit | نعم | عام ولكل تنزيل | عام ولكل تنزيل |
| Proxy/Auth/Headers | جزئي/حسب الإعداد | نعم | HTTP Proxy + Basic Auth + Headers |
| Checksum | SHA-256 لملفات AI | MD5 | MD5 + SHA-256 |
| Hidden vault | لا | إخفاء ملفات | خزنة PIN بلا تشفير |
| Clipboard monitor | نعم | Smart download | عند فتح التطبيق فقط |
| Hugging Face models | نعم | لا | لا، إلا كرابط ملف مباشر |
| MCP/CLI للوكلاء | نعم | لا | لا |

## بنية المشروع

```text
app/src/main/java/com/jaafar/prismdownload/
  MainActivity.kt      الواجهة العربية وشاشات التنزيلات/الطوابير/الإحصائيات/الإعدادات
  Browser.kt           متصفح WebView والتبويبات والتقاط الروابط
  Engine.kt            محرك HTTP/HLS والطابور والاستئناف والحدود والخزنة
  Store.kt             حفظ التنزيلات والإعدادات والإشارات والسجل وPIN
  Models.kt            النماذج والتصنيف والتنسيق والبصمات
  DownloadService.kt   Foreground Service وWakeLock
  Notifications.kt     قنوات وإشعارات التقدم والاكتمال
  Scheduler.kt         WorkManager للجدولة
  Integrations.kt      واجهات Torrent/Video غير المفعّلة وخطط التكامل
```

## الإسناد والتراخيص

- Prism مشروع مفتوح المصدر برخصة MIT، Copyright (c) 2026 Jan Sechovec and Prism contributors.
  هذا المشروع تنفيذ أندرويد أصلي مستوحى من أفكار Prism وشكله العام، مع حفظ إشعار الترخيص في
  `THIRD_PARTY_NOTICES.md`.
- 1DM+ تطبيق مملوك لأصحابه. لم يُنسخ كوده أو أصوله ولم يُفكّ؛ أُخذت الميزات العامة فقط
  ونُفذت أصلياً.
- OkHttp وAndroidX وJetpack Compose وWorkManager تخضع لتراخيصها الخاصة،
  وتُجلب كاعتماديات عند البناء.
