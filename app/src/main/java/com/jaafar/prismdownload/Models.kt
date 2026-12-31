package com.jaafar.prismdownload

import java.io.File
import java.io.InputStream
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
    // Accumulated time actually spent DOWNLOADING/CONVERTING. The row
    // timer used to run from createdAt, so failed/paused/cancelled
    // items kept counting forever; now it only advances while active.
    var activeMillis: Long = 0L,
    var activeSince: Long = 0L,
    var scheduledAt: Long = 0L,
    var localPath: String = "",
    // App-specific staging file used while downloading/resuming. On
    // completion the file is published to public Download/TRISM+/<type>
    // through MediaStore and localPath/mediaUri point at that copy.
    var stagingPath: String = "",
    var mediaUri: String = "",
    var mediaUris: MutableList<String> = mutableListOf(),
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
    // YouTube adaptive video-only choice: companion audio stream to
    // download and mux with FFmpeg before the item may COMPLETE.
    var muxAudioUrl: String = "",
    var muxAudioItag: String = "",
    var muxAudioBytes: Long = -1L,
    var retryCount: Int = 0,
    // Page the signed media URL was extracted from (e.g. YouTube watch
    // page) + chosen itag, so an expired googlevideo link can be
    // re-extracted fresh instead of failing forever on the dead URL.
    var sourceUrl: String = "",
    var sourceItag: String = "",
    // Chosen rendition quality (e.g. TikTok 720p) so a re-extracted
    // fresh signed URL matches what the user picked.
    var sourceQuality: String = "",
    // vc107: the video this row was queued for (TikTok /video/<id>), from
    // the resolved page at queue time. A re-extracted rendition is only
    // adopted when the page it came from names this same id.
    var sourceVideoId: String = "",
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
    // Sub-folder inside the category folder (Download/TRISM+/صور/<here>).
    // Set by the photo-batch downloads so one post's photos land in their
    // own folder instead of mixing into the whole gallery.
    var subFolder: String = "",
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
    /** Elapsed active-download time; frozen unless currently active. */
    fun elapsedActiveMillis(now: Long = System.currentTimeMillis()): Long =
        activeMillis + if (isActive && activeSince > 0L) (now - activeSince).coerceAtLeast(0L) else 0L
    fun copyItem(): DownloadItem = copy(
        segmentProgress = segmentProgress.toMutableList(),
        torrentFiles = torrentFiles.toMutableList(),
        torrentFileSizes = torrentFileSizes.toMutableList(),
        torrentSelectedFiles = torrentSelectedFiles.toMutableList(),
        mediaUris = mediaUris.toMutableList()
    )
}

/** Library surfaces hide vault items until the vault is unlocked. */
fun List<DownloadItem>.visibleLibrary(): List<DownloadItem> =
    filter { !it.hiddenInVault }

/** Progressive lock after repeated wrong vault PINs. */
object VaultLockout {
    fun lockMsAfterFailures(failures: Int): Long = when {
        failures < 5 -> 0L
        failures < 8 -> 30_000L
        failures < 12 -> 60_000L
        else -> 5 * 60_000L
    }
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
    // Haptics (spec 2026-12-29): the in-app touch feedback switch,
    // on by default, and it never overrides the system setting.
    var hapticsEnabled: Boolean = true,
    var autoRetry: Boolean = true,
    var maxRetries: Int = 5,
    var retryDelaySeconds: Int = 10,
    var downloadFolderName: String = "TRISM+",
    // User-chosen SAF tree (persistable permission). Blank = default
    // public Download/TRISM+/<type> via MediaStore.
    var customDownloadTreeUri: String = "",
    var customDownloadTreeLabel: String = "",
    var advancedMethod: Boolean = false,
    var useProxy: Boolean = false,
    var torrentEnabled: Boolean = true,
    var sequentialDownload: Boolean = false,
    var wakeLock: Boolean = true,
    var wifiLock: Boolean = true,
    var notificationsEnabled: Boolean = true,
    var theme: String = "system",
    // Themes (2026-12-29): selected theme id, auto(clock)/night/day/system(device), board/paper/stamp.
    var themeId: String = "original",
    var themeMode: String = "auto",
    var themeStyle: String = "board",
    // Toast styles 2-7 (2026-12-31): classic/stacked/progress/confetti/peek/undo/shake.
    var toastStyle: String = "classic",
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
            "mp4", "m4v", "mkv", "webm", "mov", "avi", "3gp", "flv", "wmv",
            "m3u8", "mpd", "ts" -> "فيديو"
            "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac", "amr" -> "صوت"
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "heic",
            "heif", "avif" -> "صور"
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md",
            "csv", "epub" -> "مستندات"
            "zip", "rar", "7z", "tar", "gz", "xz", "bz2", "iso" -> "أرشيف"
            "apk", "apks", "xapk", "aab", "exe", "msi", "dmg", "deb", "rpm",
            "appimage" -> "تطبيقات"
            "srt", "vtt", "ass", "ssa", "sub" -> "ترجمة"
            "torrent" -> "تورنت"
            else -> "أخرى"
        }
    }

    fun fileNameFromUrl(url: String): String {
        val clean = url.substringBefore('?').substringBefore('#').trim()
        val path = runCatching { java.net.URL(clean).path }.getOrDefault(clean)
        var name = if (path.isBlank() || path.endsWith('/')) "download"
            else path.substringAfterLast('/').ifBlank { "download" }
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

/** Pure public-download path rules (unit-testable, no Android APIs). */
object DownloadPaths {
    const val APP_FOLDER = "TRISM+"
    val categoryFolders = listOf(
        "فيديو", "صوت", "صور", "مستندات", "أرشيف", "تطبيقات",
        "ترجمة", "تورنت", "أخرى"
    )

    fun appFolder(folderName: String?): String {
        val clean = FileTypes.sanitize(folderName.orEmpty().trim())
        // The pre-1.0.5 default lived under Android/data and never
        // reached the gallery; migrate it to the public app folder.
        return if (clean.isBlank() || clean == "download.bin" ||
            clean.equals("JaafarPrism", ignoreCase = true)
        ) APP_FOLDER else clean
    }

    fun categoryFolder(category: String?, fileName: String = ""): String {
        val clean = category.orEmpty().trim()
        return if (clean in categoryFolders) clean
        else FileTypes.categoryFor(fileName)
    }

    fun relativePath(
        folderName: String?,
        category: String?,
        fileName: String = "",
        subDirectory: String = ""
    ): String {
        val parts = mutableListOf(
            "Download", appFolder(folderName),
            categoryFolder(category, fileName)
        )
        subDirectory.split('/', '\\')
            .map { FileTypes.sanitize(it.trim()) }
            .filter { it.isNotBlank() && it != "download.bin" && it != "." && it != ".." }
            .forEach { parts += it }
        return parts.joinToString("/")
    }

    fun mimeType(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase(Locale.US)) {
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "avi" -> "video/x-msvideo"
            "3gp" -> "video/3gpp"
            "flv" -> "video/x-flv"
            "wmv" -> "video/x-ms-wmv"
            "ts" -> "video/mp2t"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "aac" -> "audio/aac"
            "ogg", "opus" -> "audio/ogg"
            "wav" -> "audio/x-wav"
            "flac" -> "audio/flac"
            "amr" -> "audio/amr"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "svg" -> "image/svg+xml"
            "heic" -> "image/heic"
            "heif" -> "image/heif"
            "avif" -> "image/avif"
            "pdf" -> "application/pdf"
            "apk", "apks", "xapk" -> "application/vnd.android.package-archive"
            "zip" -> "application/zip"
            "rar" -> "application/vnd.rar"
            "7z" -> "application/x-7z-compressed"
            "tar" -> "application/x-tar"
            "gz" -> "application/gzip"
            "epub" -> "application/epub+zip"
            "txt", "md", "srt", "vtt", "ass", "ssa", "sub" -> "text/plain"
            "csv" -> "text/csv"
            "torrent" -> "application/x-bittorrent"
            else -> "application/octet-stream"
        }
    }

    fun isGalleryMedia(fileName: String): Boolean {
        val mime = mimeType(fileName)
        return mime.startsWith("video/") || mime.startsWith("audio/") ||
            mime.startsWith("image/")
    }
}

/**
 * Pure eligibility rules for migrating completed downloads that still
 * live in app-specific storage (pre-1.0.5 items whose file sits under
 * Android/data/.../files/Download with no MediaStore entry, plus
 * 1.0.5 staging leftovers) to public Download/TRISM+/<type>.
 * Unit-testable, no Android APIs: the caller measures the source on
 * disk and passes the facts in.
 */
object LegacyMigration {
    /** Where the completed bytes actually are: staging wins, else the
     *  pre-1.0.5 localPath (which pointed inside Android/data). */
    fun sourcePath(item: DownloadItem): String =
        item.stagingPath.ifBlank { item.localPath }

    fun isEligible(
        item: DownloadItem,
        insideAppStorage: Boolean,
        exists: Boolean,
        isDirectory: Boolean,
        sizeBytes: Long
    ): Boolean {
        if (item.hiddenInVault) return false
        if (item.status != DownloadStatus.COMPLETED) return false
        // Already published (or partially published torrent): never
        // publish again, so rerunning migration cannot duplicate.
        if (item.mediaUri.isNotBlank() || item.mediaUris.isNotEmpty()) {
            return false
        }
        val source = sourcePath(item)
        if (source.isBlank()) return false
        // Incomplete .part data is never a completed download.
        if (source.endsWith(".part", ignoreCase = true)) return false
        // Only app-specific storage migrates. A file already in a
        // public or user-chosen (SAF) location stays exactly there.
        if (!insideAppStorage) return false
        // Missing / zero-byte: leave the item untouched.
        if (!exists || sizeBytes <= 0L) return false
        // Only torrents may be a directory tree.
        if (isDirectory && !item.isTorrent) return false
        return true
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
    fun hash(file: File, algorithm: String): String =
        file.inputStream().use { hash(it, algorithm) }

    fun hash(input: InputStream, algorithm: String): String {
        val digest = MessageDigest.getInstance(
            if (algorithm.equals("MD5", true)) "MD5" else "SHA-256"
        )
        val buffer = ByteArray(128 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
    fun sha256Text(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
