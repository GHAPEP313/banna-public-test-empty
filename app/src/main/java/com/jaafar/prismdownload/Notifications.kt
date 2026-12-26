package com.jaafar.prismdownload

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object Notifications {
    const val CHANNEL_DOWNLOADS = "downloads"
    const val CHANNEL_DONE = "downloads_done"
    private const val CHANNEL_DONE_SOUND = "downloads_done_sound"
    private const val CHANNEL_DONE_SILENT = "downloads_done_silent"
    const val CHANNEL_UPDATES = "app_updates"
    const val SERVICE_ID = 1001
    const val UPDATE_ID = 3001

    fun ensureChannels(context: Context) {
        runCatching { ensureChannelsInternal(context) }
    }

    private fun ensureChannelsInternal(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_DOWNLOADS, tr("التنزيلات"), NotificationManager.IMPORTANCE_LOW).apply {
                description = tr("تقدم التنزيلات الجارية")
                setSound(null, null)
                enableVibration(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE_SOUND, tr("اكتمل التنزيل"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = tr("تنبيه عند اكتمال تنزيل")
                enableVibration(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE_SILENT, tr("اكتمل التنزيل بصمت"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = tr("تنبيه عند اكتمال تنزيل دون صوت")
                setSound(null, null)
                enableVibration(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_UPDATES, tr("تحديثات التطبيق"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = tr("تنبيه عند توفر إصدار جديد من TRISM+")
            }
        )
    }

    /** One notification per new TRISM+ version; tap opens the update dialog. */
    fun updateAvailable(context: Context, info: UpdateInfo) {
        runCatching {
            ensureChannels(context)
            if (!canNotify(context)) return
            val openIntent = PendingIntent.getActivity(
                context, UPDATE_ID,
                Intent(context, MainActivity::class.java)
                    .putExtra(AppUpdate.EXTRA_CHECK_UPDATE, true)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = NotificationCompat.Builder(context, CHANNEL_UPDATES)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(tr("يتوفر تحديث TRISM+ ${info.versionName}"))
                .setContentText(
                    info.notes.lineSequence().firstOrNull()?.takeIf { it.isNotBlank() }
                        ?: tr("اضغط للتحديث من داخل التطبيق")
                )
                .setContentIntent(openIntent)
                .setAutoCancel(true)
            try {
                NotificationManagerCompat.from(context).notify(UPDATE_ID, builder.build())
            } catch (_: SecurityException) {}
        }
    }

    fun serviceNotification(context: Context): android.app.Notification {
        ensureChannels(context)
        val active = Engine.items.value.filter { it.isActive }
        val first = active.firstOrNull()
        val percent = if (first != null && first.totalBytes > 0) (first.progress * 100).toInt() else 0
        val text = when {
            active.isEmpty() -> tr("جاهز")
            active.size == 1 -> "${first?.fileName} • $percent% • ${Format.speed(first?.speedBytesPerSec ?: 0)}"
            else -> tr("${active.size} تنزيلات جارية")
        }
        val openIntent = PendingIntent.getActivity(
            context, 1,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseIntent = PendingIntent.getService(
            context, 2,
            Intent(context, DownloadService::class.java).setAction(DownloadService.ACTION_PAUSE_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("TRISM+")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent, first == null || first.totalBytes <= 0)
            .addAction(android.R.drawable.ic_media_pause, tr("إيقاف الكل"), pauseIntent)
            .build()
    }

    fun progress(context: Context, item: DownloadItem?) {
        // Progress notifications are decoration; they must never crash
        // or fail the download they describe.
        runCatching {
            if (item == null || !canNotify(context)) return
            val manager = NotificationManagerCompat.from(context)
            try {
                manager.notify(SERVICE_ID, serviceNotification(context))
            } catch (_: SecurityException) {}
        }
    }

    fun completed(context: Context, item: DownloadItem, settings: AppSettings) {
        // Completion notification is post-processing: any failure here
        // (permission, vibrator, ringtone, manager) stays here.
        runCatching { completedInternal(context, item, settings) }
    }

    private fun completedInternal(context: Context, item: DownloadItem, settings: AppSettings) {
        if (!settings.notificationsEnabled) return
        ensureChannels(context)
        if (!canNotify(context)) return
        if (settings.notifyVibration) vibrate(context)
        val openIntent = PendingIntent.getActivity(
            context, item.id.hashCode(),
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val channel = if (settings.notifySound) CHANNEL_DONE_SOUND else CHANNEL_DONE_SILENT
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(tr("اكتمل التنزيل"))
            .setContentText(
                if (item.hiddenInVault) tr("ملف مخفي في الخزنة") else item.fileName
            )
            .setContentIntent(openIntent)
            .setAutoCancel(true)
        if (settings.notifySound) {
            builder.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
        }
        try {
            NotificationManagerCompat.from(context).notify(
                "download-${item.id}", 2000, builder.build()
            )
        } catch (_: SecurityException) {}
    }

    private fun canNotify(context: Context): Boolean {
        return Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    private fun vibrate(context: Context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(VibratorManager::class.java)
                manager.defaultVibrator.vibrate(VibrationEffect.createOneShot(180, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                vibrator.vibrate(VibrationEffect.createOneShot(180, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Throwable) {
            // Vibration is optional; download completion must not fail because of it.
        }
    }
}
