# TRISM+ release (R8) rules.
#
# Goal: shrink + obfuscate safely. The app's own code is NOT blanket-kept;
# only the entry points and reflection/native surfaces below are protected.
# Audited against the source on 2026-12-18:
#  - Media extraction uses WebView.evaluateJavascript + org.json parsing
#    (no addJavascriptInterface today; the annotated-method rule below
#    protects any future JS bridge).
#  - Store.kt persists DownloadStatus by name and restores it with
#    DownloadStatus.valueOf(...), so enum names must survive.
#  - Scheduler.kt runs through WorkManager, which instantiates the worker
#    reflectively by class name.
#  - AudioConverter.kt calls FFmpegKit (com.arthenica.ffmpegkit), which
#    loads native .so libraries through JNI.

# --- Attributes needed by reflection, coroutines and crash reports ---
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes InnerClasses
-keepattributes EnclosingMethod
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# --- App entry points (also kept via the manifest; explicit for safety) ---
-keep class com.jaafar.prismdownload.PrismApp { *; }
-keep class com.jaafar.prismdownload.MainActivity { *; }
-keep class com.jaafar.prismdownload.ShareActivity { *; }
-keep class com.jaafar.prismdownload.DownloadService { *; }

# --- Enums persisted by name (Store.kt: DownloadStatus.valueOf) ---
-keepclassmembers enum com.jaafar.prismdownload.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    <fields>;
}

# --- WebView JavaScript bridge surface (present or future) ---
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.jaafar.prismdownload.FacebookPhotoBridge { *; }
-keep class * extends android.webkit.WebViewClient { *; }
-keep class * extends android.webkit.WebChromeClient { *; }

# --- WorkManager: workers are created reflectively by class name ---
-keep class * extends androidx.work.ListenableWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.jaafar.prismdownload.ScheduledDownloadWorker { *; }
-dontwarn androidx.work.**

# --- FFmpegKit: Java API + JNI native methods must keep their names ---
-keep class com.arthenica.ffmpegkit.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
-dontwarn com.arthenica.ffmpegkit.**

# --- Compose / AndroidX: consumer rules in the libraries cover most of
#     this; keep the runtime entry points R8 sometimes strips. ---
-keep class androidx.compose.runtime.** { *; }
-dontwarn androidx.compose.**

# --- Kotlin / coroutines ---
-keepclassmembers class kotlin.Metadata { *; }
-dontwarn kotlin.**
-dontwarn kotlinx.coroutines.**

# --- OkHttp / Okio (platform-specific optional classes) ---
-dontwarn okhttp3.**
-dontwarn okio.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# --- org.json is part of the Android framework; nothing to keep. ---
-dontwarn org.json.**

# FrostWire jlibtorrent: native methods and SWIG directors are looked up
# by name from C++; the AAR also ships its own consumer rules.
-keep class com.frostwire.jlibtorrent.swig.libtorrent_jni { *; }
-keepclasseswithmembernames,includedescriptorclasses class com.frostwire.jlibtorrent.** {
    native <methods>;
}
-keep class com.frostwire.jlibtorrent.swig.add_files_listener { *; }
-keep class com.frostwire.jlibtorrent.swig.alert_notify_callback { *; }
-keep class com.frostwire.jlibtorrent.swig.posix_wrapper { *; }
-keep class com.frostwire.jlibtorrent.swig.set_piece_hashes_listener { *; }
-keep class * extends com.frostwire.jlibtorrent.swig.add_files_listener { *; }
-keep class * extends com.frostwire.jlibtorrent.swig.alert_notify_callback { *; }
-keep class * extends com.frostwire.jlibtorrent.swig.posix_wrapper { *; }
-keep class * extends com.frostwire.jlibtorrent.swig.set_piece_hashes_listener { *; }
