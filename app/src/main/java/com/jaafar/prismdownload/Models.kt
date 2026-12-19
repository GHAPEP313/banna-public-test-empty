package com.jaafar.prismdownload

import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

enum class DownloadStatus { QUEUED, SCHEDULED, DOWNLOADING, CONVERTING, PAUSED, COMPLETED, FAILED, CANCELLED }

data class DownloadItem(
    val id: String = UUID.randomUUID().toString(),
    var url: String,
    var fileName: String,
    var status: DownloadStatus = DownloadStatus.QUEUED,
    var totalBytes: Long = -1L,
    var downloadedBytes: Long = 0L,
    var speedBytesPerSec: Long = 0L,
    var connections: Int = 8,
    var queue: String = "الافتراضية",
    var category: String = "أخرى",
    var createdAt: Long = System.currentTimeMillis(),
    var completedAt: Long = 0L,
    var scheduledAt: Long = 0L,
    var localPath: String = "",
    var error: String = "",
    var etag: String = "",
    var lastModified: String = "",
    var supportsRange: Boolean = false,
    var speedLimitBps: Long = 0L,
    var headers: String = "",
    var username: String = "",
    var password: String = "",
    var proxyHost: String = "",
    var proxyPort: Int = 0,
    var proxyUsername: String = "",
    var proxyPassword: String = "",
    var checksumAlgorithm: String = "SHA-256",
    var expectedChecksum: String = "",
    var actualChecksum: String = "",
    var hiddenInVault: Boolean = false,
    var isHls: Boolean = false,
    var hlsNextSegment: Int = 0,
    var hlsTotalSegments: Int = 0,
    var isDash: Boolean = false,
    var dashRepresentationId: String = "",
    var dashNextSegment: Int = 0,
    var dashTotalSegments: Int = 0,
    var segmentProgress: MutableList<Long> = mutableListOf(),
    var convertToAudio: String = "",
    var retryCount: Int = 0,
    // Page the signed media URL was extracted from (e.g. YouTube watch
    // page) + chosen itag, so an expired googlevideo link can be
    // re-extracted fresh instead of failing forever on the dead URL.
    var sourceUrl: String = "",
    var sourceItag: String = "",
    // Chosen rendition quality (e.g. TikTok 720p) so a re-extracted
    // fresh signed URL matches what the user picked.
    var sourceQuality: String = "",
    // Real BitTorrent state (jlibtorrent). File lists are persisted so
    // selection survives process death; resume/metadata live in private
    // files named by the download id.
    var isTorrent: Boolean = false,
    var torrentInfoHash: String = "",
    var torrentFiles: MutableList<String> = mutableListOf(),
    var torrentFileSizes: MutableList<Long> = mutableListOf(),
    var torrentSelectedFiles: MutableList<Int> = mutableListOf(),
    var torrentPeers: Int = 0,
    var torrentSeeds: Int = 0,
    var torrentUploadSpeedBps: Long = 0L,
    // Per-download options from the 1DM+-style dialog. Modes are
    // tri-state: -1 inherit the global setting, 0 off, 1 on.
    var wifiOnlyMode: Int = -1,
    var autoRetryMode: Int = -1,
    var advancedMethodMode: Int = -1,
    var refererUrl: String = "",
    var saveFolder: String = "",
    // Ciphertext that could not be decrypted on load (keystore reset /
    // restored backup). Preserved verbatim so a later save cannot erase
    // it silently; cleared when the user supplies a fresh secret.
    var headersEnc: String = "",
    var usernameEnc: String = "",
    var passwordEnc: String = "",
    var proxyUsernameEnc: String = "",
    var proxyPasswordEnc: String = ""
) {
    val progress: Float
        get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    val isActive: Boolean get() = status == DownloadStatus.DOWNLOADING || status == DownloadStatus.CONVERTING
    fun copyItem(): DownloadItem = copy(
        segmentProgress = segmentProgress.toMutableList(),
        torrentFiles = torrentFiles.toMutableList(),
        torrentFileSizes = torrentFileSizes.toMutableList(),
        torrentSelectedFiles = torrentSelectedFiles.toMutableList()
    )
}

data class AppSettings(
    var maxConcurrent: Int = 3,
    var defaultConnections: Int = 8,
    var globalSpeedLimitBps: Long = 0L,
    var wifiOnly: Boolean = false,
    // Deprecated: the clipboard is read only when the user taps a paste
    // button. Kept so old settings files still parse; never monitored.
    var clipboardMonitor: Boolean = false,
    var notifySound: Boolean = true,
    var notifyVibration: Boolean = true,
    var autoRetry: Boolean = true,
    var maxRetries: Int = 5,
    var retryDelaySeconds: Int = 10,
    var downloadFolderName: String = "JaafarPrism",
    var advancedMethod: Boolean = false,
    var useProxy: Boolean = false,
    var torrentEnabled: Boolean = true,
    var sequentialDownload: Boolean = false,
    var wakeLock: Boolean = true,
    var wifiLock: Boolean = true,
    var notificationsEnabled: Boolean = true,
    var theme: String = "system",
    var language: String = "ar",
    var dataLimitMb: Long = 0L,
    var autoCategorize: Boolean = true,
    var restartNonResumable: Boolean = false
)

object FileTypes {
    fun categoryFor(nameOrUrl: String): String {
        val clean = nameOrUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        val ext = clean.substringAfterLast('.', "")
        return when (ext) {
            "mp4", "mkv", "webm", "mov", "avi", "m3u8", "mpd", "ts" -> "فيديو"
            "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac" -> "صوت"
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "svg" -> "صور"
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md" -> "مستندات"
            "zip", "rar", "7z", "tar", "gz", "xz", "bz2" -> "أرشيف"
            "apk", "apks", "aab", "exe", "msi", "dmg", "deb", "rpm", "appimage" -> "تطبيقات"
            "srt", "vtt", "ass", "ssa", "sub" -> "ترجمة"
            "torrent" -> "تورنت"
            else -> "أخرى"
        }
    }

    fun fileNameFromUrl(url: String): String {
        val clean = url.substringBefore('?').substringBefore('#').trimEnd('/')
        var name = clean.substringAfterLast('/').ifBlank { "download" }
        name = try { java.net.URLDecoder.decode(name, "UTF-8") } catch (_: Exception) { name }
        if (!name.contains('.')) name += ".bin"
        return sanitize(name)
    }

    fun sanitize(name: String): String {
        val cleaned = name.replace(Regex("[\\/:*?\"<>|\u0000-\u001F]"), "_").trim()
            .ifBlank { "download.bin" }
        // Android/Linux filename limit is 255 BYTES: long Arabic titles
        // used to fail with ENAMETOOLONG. Budget bytes, keep extension.
        val dot = cleaned.lastIndexOf('.')
        val extension = if (dot > 0 && cleaned.length - dot <= 12) cleaned.substring(dot) else ""
        val base = if (extension.isNotEmpty()) cleaned.dropLast(extension.length) else cleaned
        val budget = (220 - extension.toByteArray(Charsets.UTF_8).size).coerceAtLeast(32)
        var used = 0
        val kept = StringBuilder()
        for (ch in base) {
            val size = ch.toString().toByteArray(Charsets.UTF_8).size
            if (used + size > budget) break
            kept.append(ch); used += size
        }
        return kept.toString().trim().ifBlank { "download" } + extension
    }
}

object Format {
    // U+2066/U+2069 isolate Latin numbers+units so RTL text never reorders them.
    private fun ltr(text: String): String = "\u2066$text\u2069"

    fun bytes(value: Long): String {
        if (value < 0) return tr("غير معروف")
        if (value < 1024) return ltr("$value B")
        val units = arrayOf("KB", "MB", "GB", "TB")
        var size = value.toDouble() / 1024.0
        var index = 0
        while (size >= 1024 && index < units.lastIndex) { size /= 1024.0; index++ }
        val formatted = if (size >= 100) String.format(Locale.US, "%.0f", size)
            else String.format(Locale.US, "%.2f", size)
        return ltr("$formatted ${units[index]}")
    }

    fun speed(value: Long): String =
        if (value <= 0) "—" else ltr(bytes(value).trim('\u2066', '\u2069') + "/s")

    fun eta(item: DownloadItem): String {
        if (item.totalBytes <= 0 || item.speedBytesPerSec <= 0) return "—"
        val seconds = (item.totalBytes - item.downloadedBytes).coerceAtLeast(0) / item.speedBytesPerSec
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        val clock = if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
            else String.format(Locale.US, "%02d:%02d", m, s)
        return ltr(clock)
    }

    fun percent(progress: Float): String =
        ltr(String.format(Locale.US, "%d%%", (progress * 100).toInt()))
}

object Checksums {
    fun hash(file: File, algorithm: String): String {
        val digest = MessageDigest.getInstance(if (algorithm.equals("MD5", true)) "MD5" else "SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
    fun sha256Text(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
