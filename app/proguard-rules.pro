# Jaafar Prism Download - keep app entry points and WorkManager workers.
-keep class com.jaafar.prismdownload.** { *; }
-keep class * extends androidx.work.ListenableWorker { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class com.arthenica.ffmpegkit.** { *; }
-dontwarn com.arthenica.ffmpegkit.**
