package com.jaafar.prismdownload

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/** Failures retrying the same URL cannot fix (expired signed link, HTML page). */
private class NonRetryableDownload(message: String) : IllegalStateException(message)
// vc108: the local extractor handed back a video-only format and the file
// landed without sound. Not final until the service has been asked for a
// format with companion audio.
private class YouTubeServiceRetry(message: String) : Exception(message)
// vc109 (staged): a TikTok row landed without sound. Not final until the
// service has been asked whether it can serve the same video whole.
private class TikTokServiceRetry(message: String) : Exception(message)

/** First hop of a request, carried through redirects via Request.tag. */
internal class OriginalHost(val host: String)

/**
 * Status after a run ends with an error. A user pause/cancel is not a
 * failure: segments still in flight when pause is pressed can surface
 * HTTP 403 / socket errors, and those must land as PAUSED (or stay
 * CANCELLED) with no error message, never FAILED. Only a genuine
 * network/server error with no pause requested may fail (or requeue
 * for an automatic retry).
 */
internal fun statusAfterRunError(
    pauseRequested: Boolean,
    current: DownloadStatus,
    canRetry: Boolean
): DownloadStatus = when {
    current == DownloadStatus.COMPLETED -> DownloadStatus.COMPLETED
    current == DownloadStatus.CANCELLED -> DownloadStatus.CANCELLED
    pauseRequested -> DownloadStatus.PAUSED
    canRetry -> DownloadStatus.QUEUED
    else -> DownloadStatus.FAILED
}

/**
 * Pure completeness check used before any network resume. Lengths are
 * -1 when the corresponding file is absent. A preallocated multi-part
 * `.part` file is not trusted by length alone: its saved segment offsets
 * must also add up to the whole file, otherwise it may contain holes.
 */
/**
 * Video-only byte length for an adaptive mux item whose [DownloadItem.totalBytes]
 * includes [DownloadItem.muxAudioBytes], or [DownloadItem.totalBytes] otherwise.
 */
internal fun expectedVideoBytes(item: DownloadItem): Long =
    if (item.muxAudioUrl.isNotBlank() &&
        item.muxAudioBytes > 0L &&
        item.totalBytes > item.muxAudioBytes
    ) {
        item.totalBytes - item.muxAudioBytes
    } else {
        item.totalBytes
    }

/**
 * Detects Facebook CDN video-only DASH renditions from the base64 JSON
 * carried in the `efg=` query parameter (e.g. `vencode_tag: "...dash_..."`).
 * Progressive MP4s and audio tracks return false. Pure & unit-tested.
 */
internal fun isFacebookVideoOnlyUrl(rawUrl: String): Boolean {
    if (rawUrl.isBlank()) return false
    val lower = rawUrl.lowercase(Locale.US)
    if (!lower.contains("fbcdn.net") && !lower.contains("cdninstagram.com")) return false
    val efgRaw = Regex("""[?&]efg=([^&]+)""").find(rawUrl)?.groupValues?.get(1) ?: return false
    val decoded = runCatching {
        val urlDec = java.net.URLDecoder.decode(efgRaw, "UTF-8")
        val padded = urlDec.replace('-', '+').replace('_', '/').let { s ->
            val rem = s.length % 4
            if (rem == 0) s else s + "=".repeat(4 - rem)
        }
        String(java.util.Base64.getDecoder().decode(padded), Charsets.UTF_8)
    }.getOrNull() ?: return false
    val tag = Regex(""""vencode_tag"\s*:\s*"([^"]+)"""").find(decoded)?.groupValues?.get(1)
        ?.lowercase(Locale.US) ?: return false
    if (tag.contains("audio")) return false
    if (tag.contains("progressive") || tag.contains("xpv_progressive")) return false
    return tag.contains("dash") || tag.contains("vfrag")
}

/** True when neither the recorded offsets nor the real files hold bytes. */
internal fun nothingLandedOnDisk(
    downloadedBytes: Long,
    stagingLength: Long,
    partLength: Long
): Boolean = downloadedBytes <= 0L && stagingLength <= 0L && partLength <= 0L

/**
 * vc85: the public address, hashed. YouTube signs a link to the address
 * that asked for it; a VPN hop between extract and download turns every
 * request into a 403, and this is what makes that visible in the log.
 */
// vc113: one refresh is enough. Five blind retries on the same gated
// answer only turned a fast failure into a 30-second 403 loop.
private const val YT_MAX_ATTEMPTS = 1

/** vc86: automatic retries for a dropped socket before the row pauses. */
private const val RESET_MAX_ATTEMPTS = 5
// vc107: DNS under a VPN can drop for a while; a few more tries than a
// dropped socket, with a longer backoff.
private const val DNS_MAX_ATTEMPTS = 6
// vc109 (staged): how many times a service-side 5xx is retried before the
// row ends with the service message.
private const val SERVICE_MAX_ATTEMPTS = 2L

internal fun publicIpHash(): String = runCatching {
    val conn = java.net.URL("https://api.ipify.org")
        .openConnection() as java.net.HttpURLConnection
    conn.connectTimeout = 3000
    conn.readTimeout = 3000
    conn.requestMethod = "GET"
    val ip = conn.inputStream.bufferedReader().use { it.readText() }.trim()
    conn.disconnect()
    if (ip.isBlank()) "-" else ip.hashCode().toUInt().toString(16)
}.getOrDefault("-")

/** googlevideo 403/404/410 all mean the signed URL is dead: refresh. */
internal fun googleVideoStatusNeedsRefresh(code: Int): Boolean =
    code == 403 || code == 404 || code == 410

internal fun isDownloadCompleteOnDisk(
    item: DownloadItem,
    finalLength: Long,
    partLength: Long
): Boolean {
    if (item.localPath.isBlank()) return false
    val landedLength = max(finalLength, partLength)
    if (landedLength <= 0L) return false

    val streamSegmentsComplete =
        (item.isHls && item.hlsTotalSegments > 0 && item.hlsNextSegment >= item.hlsTotalSegments) ||
            (item.isDash && item.dashTotalSegments > 0 && item.dashNextSegment >= item.dashTotalSegments)
    if (streamSegmentsComplete) return true

    val expected = expectedVideoBytes(item)
    if (expected > 0L) {
        if (finalLength >= expected) return true
        if (partLength >= expected) {
            if (item.segmentProgress.isEmpty()) {
                return item.downloadedBytes >= expected
            }
            return item.segmentProgress.sum() >= expected
        }
        return false
    }

    // Unknown-size downloads are only trusted once finalizeFile has
    // already moved them to the final path before a process death.
    return item.downloadedBytes > 0L && finalLength == item.downloadedBytes && partLength < 0L
}

object Engine {
    private const val SHARED_COPY_TTL_MS = 5 * 60_000L
    private lateinit var appContext: Context
    private lateinit var store: Store
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Vault crypto is AndroidKeyStore-backed and streams the whole
     * file, so it can block the UI thread for seconds. Entry points
     * reachable from a click handler hop to [scope] when they are
     * called on the main thread.
     */
    private fun onMainThread(): Boolean =
        android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
    private val jobs = ConcurrentHashMap<String, Job>()
    private val pendingStarts = ArrayDeque<String>()
    private var activeDownloads = 0
    private val pauseFlags = ConcurrentHashMap<String, Boolean>()
    // Last YouTube refresh outcome per download, shown in the final
    // 403 error so a failure says WHY (LOGIN_REQUIRED, probe 403,
    // no source page...) instead of a bare HTTP 403.
    private val youTubeDiag = ConcurrentHashMap<String, String>()
    // 1.0.22: downloads whose proxy stream already died once in this
    // process; refresh must not re-adopt the proxy for them, or the
    // proxy <-> googlevideo fallback could ping-pong forever.
    private val youTubeProxyFailed: MutableSet<String> =
        ConcurrentHashMap.newKeySet()
    // Bumped on every start/pause/cancel so a dying run can tell it is
    // stale and must not overwrite the state of a newer run (e.g. a
    // segment error arriving after pause+quick resume).
    private val runGenerations = ConcurrentHashMap<String, Long>()

    private fun bumpGeneration(id: String): Long =
        runGenerations.merge(id, 1L) { old, inc -> old + inc } ?: 1L
    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()
    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()
    private val _message = MutableStateFlow("")
    val message: StateFlow<String> = _message.asStateFlow()

    @Volatile private var initialized = false
    @Volatile private var globalWindowStart = System.currentTimeMillis()
    @Volatile private var globalWindowBytes = 0L

    fun init(context: Context) {
        appContext = context.applicationContext
        synchronized(this) {
            if (initialized) return
            // Claim the init slot now: a second caller (MainActivity
            // onResume) must never redo this work on the main thread.
            initialized = true
            store = Store(appContext)
        }
        // Everything that touches storage — settings, the download
        // list, the secret purge — runs off the main thread so the
        // first frame is never waiting on it.
        Thread {
            runCatching { finishInit() }.onFailure { initialized = false }
        }.apply { isDaemon = true }.start()
    }

    /**
     * vc94: a new build must not answer from anything an older build
     * cached. On the first start after an upgrade every extraction cache
     * is dropped and the torrent session is rebuilt, and the boot line
     * says so.
     */
    private fun purgeCachesOnUpgrade() {
        runCatching {
            val prefs = appContext.getSharedPreferences(
                "trism-boot", Context.MODE_PRIVATE
            )
            val last = prefs.getInt("lastVersionCode", 0)
            val info = appContext.packageManager
                .getPackageInfo(appContext.packageName, 0)
            val now = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                info.versionCode
            }
            val upgraded = last != 0 && last != now
            var purged = 0
            if (upgraded) {
                purged = clearYouTubeFormatCache()
                TorrentManager.resetSessionForUpgrade()
            }
            prefs.edit().putInt("lastVersionCode", now).apply()
            Diagnostics.trace(
                "boot",
                "versionCode=" + now +
                    " purge=" + (if (upgraded) "yes" else "no") +
                    " purged=" + purged +
                    " from=" + last
            )
        }
    }

    private fun finishInit() {
        synchronized(this) {
            TorrentManager.init(appContext)
            purgeCachesOnUpgrade()
            _settings.value = store.loadSettings()
            L10n.set(_settings.value.language)
            val loaded = store.loadDownloads().map { it.copyItem() }
            // Completed downloads no longer need cookies/credentials:
            // purge them from memory and disk on load as well.
            var purgedCompletedSecrets = false
            loaded.forEach { item ->
                if (item.status == DownloadStatus.COMPLETED &&
                    (item.password.isNotBlank() || item.proxyPassword.isNotBlank() ||
                        item.headersEnc.isNotBlank() ||
                        item.passwordEnc.isNotBlank() ||
                        item.proxyPasswordEnc.isNotBlank() ||
                        item.headers.lines().any {
                            SecurityPolicy.isSensitiveHeader(
                                it.substringBefore(':', "")
                            )
                        })
                ) {
                    item.headers = SecurityPolicy.stripSensitiveHeaders(item.headers)
                    item.password = ""
                    item.proxyPassword = ""
                    item.headersEnc = ""
                    item.passwordEnc = ""
                    item.proxyPasswordEnc = ""
                    purgedCompletedSecrets = true
                }
            }
            // Loading happens on a background thread, so the user can
            // already have queued downloads by the time it lands. Merge
            // instead of overwriting, or those new items vanish from the
            // list while their workers keep running.
            val added = _items.value
            if (added.isEmpty()) {
                _items.value = loaded
            } else {
                val known = added.map { it.id }.toHashSet()
                _items.value = added + loaded.filterNot { it.id in known }
            }
            if (store.undecryptableSecretCount > 0) {
                showMessage(
                    tr(
                        "تعذر فك تشفير بعض كلمات السر المحفوظة، " +
                            "وهي محفوظة كما هي. أعد إدخالها عند الحاجة"
                    )
                )
            }
            if (store.hadLegacyPlaintextSecrets || purgedCompletedSecrets) {
                // Rewrite downloads.json (+ .bak) with secrets encrypted
                // and legacy plaintext purged from both copies.
                runCatching { store.saveDownloads(_items.value) }
            }
            // Encrypt vault files left plaintext by older versions, in
            // the background. Each file is replaced only after its
            // encrypted copy is complete and persisted, so a crash
            // mid-migration loses nothing.
            // Plaintext vault copies materialized for open/share in a
            // previous session do not survive a restart.
            runCatching {
                File(appContext.cacheDir, "shared").deleteRecursively()
            }
            scope.launch {
                delay(3_000L)
                _items.value.filter {
                    it.hiddenInVault && it.status == DownloadStatus.COMPLETED
                }.forEach { runCatching { encryptCompletedVaultItem(it.id) } }
                // Publish every completed download still trapped in
                // app-specific storage: 1.0.5 staging leftovers (death
                // after completion, before the MediaStore publish)
                // AND pre-1.0.5 items whose file sits at localPath
                // under Android/data with blank stagingPath/mediaUri.
                // Those old files are invisible to the gallery and
                // die with an uninstall, so they migrate automatically
                // to Download/TRISM+/<type> on first launch.
                val migrated = runCatching {
                    migrateLegacyCompletedDownloads()
                }.getOrDefault(0)
                if (migrated > 0) {
                    showMessage(
                        tr(
                            "نُقل $migrated تنزيل مكتمل قديم إلى " +
                                "مجلد Download/TRISM+ العام"
                        )
                    )
                }
            }
            // A process death at 100% used to resurrect as PAUSED and a
            // resume redownloaded from zero. Reconcile landed files first:
            // verify/finalize/mark COMPLETED locally, with no network.
            // Off the main thread: reconciling can publish a multi-GB
            // file through MediaStore, and init runs inside onCreate.
            scope.launch {
                _items.value
                    .filter {
                        it.status == DownloadStatus.PAUSED ||
                            it.status == DownloadStatus.QUEUED ||
                            it.status == DownloadStatus.FAILED
                    }
                    .forEach { runCatching { tryCompleteFromDisk(it.id) } }
            }
        }
    }

    fun store(): Store = store
    @Volatile var vaultSessionUnlocked: Boolean = false
    fun showMessage(text: String) { _message.value = text }
    fun clearMessage() { _message.value = "" }

    fun updateSettings(settings: AppSettings) {
        val wasTorrentEnabled = _settings.value.torrentEnabled
        _settings.value = settings.copy(
            maxConcurrent = settings.maxConcurrent.coerceIn(1, 30),
            defaultConnections = settings.defaultConnections.coerceIn(1, 32),
            theme = P.normalizeTheme(settings.theme),
            language = L10n.normalize(settings.language)
        )
        L10n.set(_settings.value.language)
        store.saveSettings(_settings.value)
        if (wasTorrentEnabled && !_settings.value.torrentEnabled) {
            _items.value.filter { it.isTorrent && it.isActive }.forEach { pause(it.id) }
        }
        pumpQueue()
    }

    private val pathMigrationRunning =
        java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * User picked a custom download folder (SAF, persistable grant
     * already taken by the UI). Existing completed content migrates
     * to it safely; new completions publish there by type folder.
     */
    fun setCustomDownloadPath(treeUri: String, label: String) {
        updateSettings(
            _settings.value.copy(
                customDownloadTreeUri = treeUri,
                customDownloadTreeLabel = label
            )
        )
        migrateCompletedToCurrentPath()
    }

    /** Back to default Download/TRISM+/<type>, migrating content back. */
    fun clearCustomDownloadPath() {
        updateSettings(
            _settings.value.copy(
                customDownloadTreeUri = "",
                customDownloadTreeLabel = ""
            )
        )
        migrateCompletedToCurrentPath()
    }

    /**
     * Migrate every completed, non-vault download to the current
     * destination. Safety contract per item: copy first, verify the
     * copied size equals the source size, persist the new location,
     * and only then delete the old copy. Any failure or interruption
     * leaves the old copy untouched and the item pointing at it, so
     * rerunning (re-pick the folder) resumes the migration. Vault
     * items stay private; incomplete downloads stay in staging and
     * publish to the new path when they complete.
     */
    fun migrateCompletedToCurrentPath() {
        if (!pathMigrationRunning.compareAndSet(false, true)) {
            showMessage(tr("ترحيل المسار شغال أصلاً"))
            return
        }
        scope.launch {
            try {
                val ids = _items.value.filter {
                    it.status == DownloadStatus.COMPLETED && !it.hiddenInVault
                }.map { it.id }
                if (ids.isEmpty()) {
                    showMessage(tr("ما في محتوى مكتمل للترحيل"))
                    return@launch
                }
                showMessage(tr("بدأ ترحيل المحتوى إلى المسار الجديد"))
                var moved = 0
                var failed = 0
                var already = 0
                ids.forEach { id ->
                    when (runCatching { migrateOneToCurrentPath(id) }
                        .getOrDefault(-1)) {
                        1 -> moved++
                        0 -> already++
                        else -> failed++
                    }
                }
                showMessage(
                    tr(
                        "خلص الترحيل: نُقل $moved، كان بمكانو $already، " +
                            "فشل $failed. القديم انحذف بس بعد نسخ وتحقق"
                    )
                )
            } finally {
                pathMigrationRunning.set(false)
            }
        }
    }

    /** 1 = migrated, 0 = already at target / nothing to move, -1 = failed. */
    private fun migrateOneToCurrentPath(id: String): Int {
        val item = find(id) ?: return 0
        if (item.hiddenInVault || item.status != DownloadStatus.COMPLETED) return 0
        val customTree = _settings.value.customDownloadTreeUri
        val category = if (item.isTorrent) "تورنت"
            else FileTypes.categoryFor(item.fileName)
        val oldUris = (item.mediaUris + item.mediaUri)
            .filter { it.isNotBlank() }.distinct()
        if (oldUris.isEmpty()) {
            // Still in app staging / legacy local file: publish path
            // already targets the current destination and deletes the
            // old copy only after a verified size match.
            val source = stagingFile(item)
            if (!source.exists()) return 0
            return if (publishCompleted(id, notifyFailure = false)) 1 else -1
        }
        val alreadyThere = if (customTree.isNotBlank()) {
            oldUris.all { PublicDownloads.isInsideTree(it, customTree) }
        } else {
            oldUris.none { PublicDownloads.isSafDocument(appContext, it) } &&
                item.localPath.startsWith(
                    destinationDirectory(
                        false, item.saveFolder, item.fileName, category
                    ).absolutePath
                )
        }
        if (alreadyThere) return 0
        // Copy every file first; nothing old is deleted in this loop.
        val published = mutableListOf<PublicDownloads.Published>()
        try {
            oldUris.forEachIndexed { index, oldUri ->
                val sourceSize = PublicDownloads.querySize(appContext, oldUri) ?: -1L
                val name = PublicDownloads.queryDisplayName(
                    appContext, android.net.Uri.parse(oldUri)
                ) ?: item.fileName
                val sub = if (item.isTorrent) {
                    val rel = item.torrentFiles.getOrNull(index)
                        ?.substringBeforeLast('/', "")
                        ?.split('/')
                        ?.dropWhile { it == item.fileName }
                        ?.joinToString("/")
                        .orEmpty()
                    listOf(item.fileName, rel)
                        .filter { it.isNotBlank() }.joinToString("/")
                } else ""
                val copy = PublicDownloads.publishStream(
                    appContext,
                    { PublicDownloads.openInputStream(appContext, oldUri) },
                    sourceSize, item.saveFolder, category, name, sub,
                    customTree, reuseExisting = false
                )
                val verified = PublicDownloads.publishedSize(appContext, copy)
                val sizeOk = copy.copiedBytes > 0 &&
                    (sourceSize < 0 || copy.copiedBytes == sourceSize) &&
                    (verified == null || verified == copy.copiedBytes)
                if (!sizeOk) {
                    if (copy.uri.isNotBlank()) {
                        PublicDownloads.delete(appContext, copy.uri)
                    }
                    throw IOException("migration size mismatch")
                }
                published += copy
            }
        } catch (e: Exception) {
            // Roll back the new copies; old content is untouched.
            published.forEach {
                if (it.uri.isNotBlank()) {
                    runCatching { PublicDownloads.delete(appContext, it.uri) }
                }
            }
            return -1
        }
        // Persist the new location BEFORE deleting anything old.
        update(id) {
            it.mediaUris = published.map { p -> p.uri }
                .filter { u -> u.isNotBlank() }.toMutableList()
            it.mediaUri = it.mediaUris.firstOrNull().orEmpty()
            it.localPath = if (item.isTorrent && published.size > 1) {
                destinationLabel(false, item.saveFolder, item.fileName, category) +
                    "/" + FileTypes.sanitize(item.fileName)
            } else published.first().path
            it.category = category
            it.stagingPath = ""
        }
        persist()
        // Only now delete the old copies (never a just-created one).
        val newUris = published.map { it.uri }.toSet()
        oldUris.filter { it !in newUris }.forEach {
            runCatching { PublicDownloads.delete(appContext, it) }
        }
        return 1
    }

    fun add(
        url: String,
        fileName: String = "",
        connections: Int = _settings.value.defaultConnections,
        queue: String = tr("الافتراضية"),
        scheduledAt: Long = 0L,
        speedLimitBps: Long = 0L,
        headers: String = "",
        username: String = "",
        password: String = "",
        proxyHost: String = "",
        proxyPort: Int = 0,
        proxyUsername: String = "",
        proxyPassword: String = "",
        expectedChecksum: String = "",
        checksumAlgorithm: String = "SHA-256",
        startNow: Boolean = true,
        streamType: String = "",
        dashRepresentationId: String = "",
        convertToAudio: String = "",
        muxAudioUrl: String = "",
        muxAudioItag: String = "",
        muxAudioBytes: Long = -1L,
        sourceUrl: String = "",
        sourceQuality: String = "",
        wifiOnly: Boolean? = null,
        autoRetry: Boolean? = null,
        advancedMethod: Boolean? = null,
        hiddenFile: Boolean = false,
        refererUrl: String = "",
        saveFolder: String = "",
        subFolder: String = "",
        totalBytes: Long = -1L,
        preMerged: Boolean = false
    ): DownloadItem? {
        // vc67: a Meta CDN URL captured mid-playback carries
        // bytestart/byteend windows; the same signed URL without them
        // serves the whole file. Normalising here is what stops a
        // 54.7 MB Facebook video from "completing" at 893 bytes.
        val cleanUrl = normalizeMediaUrl(url.trim())
        if (cleanUrl.startsWith("magnet:", true) || isTorrentUrl(cleanUrl)) {
            return addTorrent(
                cleanUrl, fileName, queue, scheduledAt, speedLimitBps,
                headers, startNow, saveFolder, hiddenFile
            )
        }
        if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true) &&
            !cleanUrl.startsWith("ftp://", true) && !cleanUrl.startsWith("ftps://", true)) {
            showMessage(tr("أدخل رابط HTTP أو HTTPS أو FTP أو magnet أو ملف .torrent"))
            return null
        }
        // One share tap must never queue the same YouTube format
        // twice: a double-fired button / redelivered intent returns
        // the item already queued moments ago instead of a copy.
        // A deliberate re-download later (or after failure) is
        // unaffected.
        if (isGoogleVideoUrl(cleanUrl) || isYouTubeProxyUrl(cleanUrl)) {
            val videoId = youTubeVideoId(sourceUrl, cleanUrl)
            val itag = mediaUrlParam(cleanUrl, "itag") ?: ""
            if (videoId != null && itag.isNotBlank()) {
                val now = System.currentTimeMillis()
                val duplicate = _items.value.firstOrNull { existing ->
                    existing.status != DownloadStatus.FAILED &&
                        existing.status != DownloadStatus.CANCELLED &&
                        existing.status != DownloadStatus.COMPLETED &&
                        now - existing.createdAt in 0..120_000L &&
                        existing.convertToAudio == convertToAudio &&
                        existing.muxAudioUrl == muxAudioUrl &&
                        youTubeVideoId(existing.sourceUrl, existing.url) == videoId &&
                        (existing.sourceItag.ifBlank {
                            mediaUrlParam(existing.url, "itag") ?: ""
                        }) == itag
                }
                if (duplicate != null) return duplicate
            }
        }
        // A photo batch must never queue the same photo twice: a rescan,
        // a second tap or a second sweep all re-offer the same CDN file
        // with a fresh signed query. Same photo id, or the same
        // canonical URL, within ten minutes is the same download.
        run {
            val nowMs = System.currentTimeMillis()
            val canonical = canonicalMediaKey(cleanUrl)
            val photo = isPostPhotoUrl(cleanUrl)
            val photoId = if (photo) postPhotoId(cleanUrl) else ""
            val duplicate = _items.value.firstOrNull { existing ->
                    existing.status != DownloadStatus.FAILED &&
                    existing.status != DownloadStatus.CANCELLED &&
                    existing.status != DownloadStatus.COMPLETED &&
                    nowMs - existing.createdAt in 0..600_000L &&
                    (canonicalMediaKey(existing.url) == canonical ||
                        (photo && isPostPhotoUrl(existing.url) &&
                            postPhotoId(existing.url) == photoId))
            }
            if (duplicate != null) {
                Diagnostics.trace(
                    "dl-all",
                    "queue-dup skipped ${cleanUrl.take(90)} -> ${duplicate.id}"
                )
                return duplicate
            }
        }
        val hls = streamType.equals("hls", true) || isHlsUrl(cleanUrl)
        val dash = streamType.equals("dash", true) || isDashUrl(cleanUrl)
        val name = FileTypes.sanitize(fileName.ifBlank { FileTypes.fileNameFromUrl(cleanUrl) })
        val item = DownloadItem(
            url = cleanUrl,
            fileName = when {
                hls && !name.endsWith(".ts", true) && !name.endsWith(".mp4", true) ->
                    name.substringBeforeLast('.', name) + ".ts"
                dash && (name.endsWith(".mpd", true) || name.endsWith(".bin", true)) ->
                    name.substringBeforeLast('.', name) + ".mp4"
                else -> name
            },
            status = if (scheduledAt > System.currentTimeMillis()) DownloadStatus.SCHEDULED else DownloadStatus.QUEUED,
            connections = connections.coerceIn(1, 32),
            queue = queue.ifBlank { tr("الافتراضية") },
            category = if (_settings.value.autoCategorize) {
                FileTypes.categoryFor(
                    when {
                        hls && !name.endsWith(".ts", true) &&
                            !name.endsWith(".mp4", true) ->
                            name.substringBeforeLast('.', name) + ".ts"
                        dash && (name.endsWith(".mpd", true) ||
                            name.endsWith(".bin", true)) ->
                            name.substringBeforeLast('.', name) + ".mp4"
                        else -> name
                    }
                )
            } else "أخرى",
            scheduledAt = scheduledAt,
            speedLimitBps = speedLimitBps,
            username = username,
            password = password,
            proxyHost = proxyHost,
            proxyPort = proxyPort,
            proxyUsername = proxyUsername,
            proxyPassword = proxyPassword,
            expectedChecksum = expectedChecksum.trim().lowercase(),
            checksumAlgorithm = checksumAlgorithm,
            isHls = hls,
            isDash = dash,
            dashRepresentationId = dashRepresentationId,
            convertToAudio = convertToAudio,
            muxAudioUrl = muxAudioUrl,
            muxAudioItag = muxAudioItag,
            muxAudioBytes = muxAudioBytes,
            totalBytes = totalBytes,
            wifiOnlyMode = wifiOnly?.let { if (it) 1 else 0 } ?: -1,
            autoRetryMode = autoRetry?.let { if (it) 1 else 0 } ?: -1,
            advancedMethodMode = advancedMethod?.let { if (it) 1 else 0 } ?: -1,
            hiddenInVault = hiddenFile,
            refererUrl = refererUrl.trim(),
            saveFolder = saveFolder.trim(),
            subFolder = subFolder.trim(),
            headers = if (refererUrl.isNotBlank() &&
                headers.lines().none { it.startsWith("Referer:", true) }
            ) (headers.trim() + "\nReferer: " + refererUrl.trim()).trim() else headers,
            sourceUrl = sourceUrl.ifBlank {
                // A googlevideo item without its watch page can
                // never refresh; recover it from the captured
                // Referer header when the caller forgot sourceUrl.
                val referer = headers.lines()
                    .firstOrNull { it.startsWith("Referer:", true) }
                    ?.substringAfter(':')?.trim() ?: ""
                if (youTubeVideoId(referer) != null) referer else ""
            },
            sourceItag = if (isGoogleVideoUrl(cleanUrl) ||
                isYouTubeProxyUrl(cleanUrl)
            ) mediaUrlParam(cleanUrl, "itag") ?: "" else "",
            sourceQuality = sourceQuality,
            // vc107: bind the row to the video id the page resolved to, so
            // a later re-extraction can refuse another video's rendition.
            preMergedFormat = preMerged,
            sourceVideoId = tiktokVideoId(sourceUrl).orEmpty().ifBlank {
                headers.lines()
                    .firstOrNull { it.startsWith("Referer:", true) }
                    ?.let { tiktokVideoId(it.substringAfter(':').trim()) }
                    .orEmpty()
            }
        )
        assignDestination(item)
        mutate { it.add(0, item) }
        if (item.status == DownloadStatus.SCHEDULED) {
            Scheduler.schedule(appContext, item.id, item.scheduledAt)
        } else if (startNow) {
            start(item.id)
        }
        return item
    }

    private fun isTorrentUrl(url: String): Boolean {
        val clean = url.substringBefore('?').substringBefore('#')
        return clean.endsWith(".torrent", true)
    }

    private fun addTorrent(
        url: String,
        fileName: String,
        queue: String,
        scheduledAt: Long,
        speedLimitBps: Long,
        headers: String,
        startNow: Boolean,
        saveFolder: String = "",
        hiddenFile: Boolean = false
    ): DownloadItem? {
        if (!_settings.value.torrentEnabled) {
            showMessage(tr("دعم التورنت متوقف من الإعدادات"))
            return null
        }
        val magnet = url.startsWith("magnet:", true)
        val name = FileTypes.sanitize(
            fileName.ifBlank {
                if (magnet) TorrentManager.magnetName(url)
                else FileTypes.fileNameFromUrl(url).removeSuffix(".torrent")
            }
        )
        runCatching {
            Diagnostics.trace(
                "torrent",
                "add id=" + java.util.UUID.randomUUID().toString().take(8) +
                    " magnet=" + (if (magnet) 1 else 0) +
                    " name=" + name.take(40)
            )
        }
        val item = DownloadItem(
            url = url,
            fileName = name,
            status = if (scheduledAt > System.currentTimeMillis()) DownloadStatus.SCHEDULED else DownloadStatus.QUEUED,
            connections = 0,
            queue = queue.ifBlank { tr("الافتراضية") },
            category = "تورنت",
            scheduledAt = scheduledAt,
            speedLimitBps = speedLimitBps,
            headers = headers,
            supportsRange = true,
            hiddenInVault = hiddenFile,
            saveFolder = saveFolder.trim(),
            isTorrent = true,
            torrentInfoHash = if (magnet) TorrentManager.magnetInfoHash(url) else ""
        )
        assignDestination(item)
        mutate { it.add(0, item) }
        if (item.status == DownloadStatus.SCHEDULED) {
            Scheduler.schedule(appContext, item.id, item.scheduledAt)
        } else if (startNow) {
            start(item.id)
        }
        return item
    }

    /**
     * Add a .torrent file (bytes, not a path). Callers outside the app
     * must obtain the user's confirmation first; the in-app file picker
     * is itself that confirmation.
     */
    fun addTorrentBytes(
        bytes: ByteArray,
        fileName: String,
        startNow: Boolean = true
    ) {
        if (bytes.isEmpty() || bytes.size > 32 * 1024 * 1024) {
            showMessage(tr("ملف التورنت غير صالح أو كبير جداً"))
            return
        }
        // Reading a .torrent builds a TorrentInfo, a Storage and one
        // FileStorage per file. On a 1.7 GB torrent that froze the main
        // thread for 41 s in 1.0.31 and the system killed the app, so
        // all of it runs on the IO scope and the row appears when done.
        showMessage(tr("جاري التحقق من ملف التورنت…"))
        scope.launch {
            val inspection = withContext(Dispatchers.IO) {
                TorrentManager.inspectTorrentBytes(bytes)
            }
            if (inspection == null || !inspection.safe) {
                showMessage(tr("ملف التورنت غير صالح أو يحتوي مسارات خطيرة"))
                return@launch
            }
            _items.value.firstOrNull {
                it.isTorrent && inspection.hash.isNotBlank() &&
                    it.torrentInfoHash.equals(inspection.hash, ignoreCase = true)
            }?.let { existing ->
                showMessage(tr("التورنت موجود أصلاً بالقائمة"))
                if (startNow) start(existing.id)
                return@launch
            }
            val item = addTorrent(
                url = "torrent-file",
                fileName = fileName.removeSuffix(".torrent"),
                queue = tr("الافتراضية"),
                scheduledAt = 0L,
                speedLimitBps = 0L,
                headers = "",
                startNow = false
            ) ?: return@launch
            val saved = withContext(Dispatchers.IO) {
                runCatching { TorrentManager.saveTorrentBytes(item.id, bytes) }.isSuccess
            }
            if (!saved) {
                showMessage(tr("تعذر حفظ ملف التورنت"))
                remove(item.id, deleteFile = false)
                return@launch
            }
            if (inspection.hash.isNotBlank()) {
                update(item.id) { it.torrentInfoHash = inspection.hash }
            }
            if (startNow) start(item.id)
            showMessage(tr("أُضيف التورنت إلى التنزيلات"))
        }
    }

    fun setTorrentFileSelected(id: String, index: Int, selected: Boolean) {
        val item = find(id) ?: return
        if (!item.isTorrent || index < 0) return
        val current = item.torrentSelectedFiles.toMutableSet()
        if (item.torrentFiles.isNotEmpty() && current.isEmpty()) {
            current += item.torrentFiles.indices
        }
        if (selected) current += index else current -= index
        if (current.isEmpty()) {
            showMessage(tr("اختر ملفاً واحداً على الأقل من التورنت"))
            return
        }
        update(id) { it.torrentSelectedFiles = current.sorted().toMutableList() }
        find(id)?.let { TorrentManager.setFileSelected(it, index, selected) }
    }

    fun importLinks(text: String, queue: String = tr("المستوردة")): Int {
        val urls = Regex("(?:https?|ftps?)://[^\\s\"'<>]+|magnet:\\?[^\\s\"'<>]+")
            .findAll(text).map { it.value.trimEnd(',', ';', ')', ']') }.distinct().toList()
        // Start only the links just imported (the user's explicit
        // import/paste tap), never older paused items in the queue.
        val addedIds = urls.mapNotNull {
            add(it, queue = queue, startNow = false)?.id
        }
        addedIds.forEach { start(it) }
        return urls.size
    }

    fun exportLinks(): String =
        _items.value.visibleLibrary().joinToString("\n") { it.url }

    fun start(id: String) {
        val existing = find(id) ?: return
        if (existing.localPath.isBlank()) {
            val assigned = existing.copyItem()
            assignDestination(assigned)
            update(id) {
                it.fileName = assigned.fileName
                it.category = assigned.category
                it.saveFolder = assigned.saveFolder
                it.localPath = assigned.localPath
                it.stagingPath = assigned.stagingPath
            }
        }
        // A manual start supersedes any scheduled start for this item.
        runCatching { Scheduler.cancel(appContext, id) }
        // Resume at 100% is a local verify/finalize only. It must never
        // probe or redownload a file that is already complete on disk.
        if (runCatching { tryCompleteFromDisk(id) }.getOrDefault(false)) return
        if (existing.status == DownloadStatus.COMPLETED) {
            // The completed file vanished externally; only then is a
            // fresh download meaningful, from clean offsets.
            update(id) {
                it.downloadedBytes = 0L
                it.segmentProgress = mutableListOf()
                it.hlsNextSegment = 0
                it.dashNextSegment = 0
                it.completedAt = 0L
            }
        }
        synchronized(this) {
            if (jobs[id]?.isActive == true || pendingStarts.contains(id)) return
        }
        bumpGeneration(id)
        pauseFlags[id] = false
        // A fresh manual start may try the proxy again (1.0.22).
        youTubeProxyFailed.remove(id)
        update(id) {
            it.status = DownloadStatus.QUEUED
            it.error = ""
            it.scheduledAt = 0L
        }
        synchronized(this) {
            if (!pendingStarts.contains(id)) pendingStarts.addLast(id)
        }
        pumpQueue()
        ensureService()
    }

    private fun pumpQueue() {
        while (true) {
            var nextId: String? = null
            synchronized(this) {
                val limit = if (_settings.value.sequentialDownload) 1
                    else _settings.value.maxConcurrent.coerceIn(1, 30)
                if (activeDownloads < limit) {
                    while (pendingStarts.isNotEmpty()) {
                        val candidate = pendingStarts.pollFirst()
                        if (pauseFlags[candidate] != true) {
                            nextId = candidate
                            activeDownloads++
                            break
                        }
                    }
                }
            }
            val downloadId = nextId ?: return
            val generation = runGenerations[downloadId] ?: 0L
            val job = scope.launch {
                try {
                    runDownload(downloadId, generation)
                } finally {
                    synchronized(this@Engine) {
                        activeDownloads = (activeDownloads - 1).coerceAtLeast(0)
                        jobs.remove(downloadId)
                    }
                    runCatching { pumpQueue() }
                    runCatching { stopServiceIfIdle() }
                }
            }
            jobs[downloadId] = job
            ensureService()
        }
    }

    fun pause(id: String) {
        // Pausing also cancels a pending scheduled start, so a paused
        // download can never resurrect itself after a reboot.
        runCatching { Scheduler.cancel(appContext, id) }
        find(id)?.takeIf { it.isTorrent }?.let { TorrentManager.pause(it) }
        bumpGeneration(id)
        pauseFlags[id] = true
        synchronized(this) { pendingStarts.remove(id) }
        jobs[id]?.cancel()
        update(id) {
            if (it.status != DownloadStatus.COMPLETED) it.status = DownloadStatus.PAUSED
            it.error = ""
            it.speedBytesPerSec = 0L
        }
        tracePause(id, "user-pause")
        stopServiceIfIdle()
    }

    fun cancel(id: String) {
        runCatching { Scheduler.cancel(appContext, id) }
        find(id)?.takeIf { it.isTorrent }?.let { TorrentManager.pause(it) }
        bumpGeneration(id)
        pauseFlags[id] = true
        synchronized(this) { pendingStarts.remove(id) }
        jobs[id]?.cancel()
        update(id) {
            it.status = DownloadStatus.CANCELLED
            it.error = ""
            it.speedBytesPerSec = 0L
        }
        stopServiceIfIdle()
    }

    fun retry(id: String) {
        update(id) { it.retryCount = 0; it.error = "" }
        start(id)
    }

    /**
     * "Start over" for a torrent: throw away its partial files, resume
     * data and handle, then add it clean. The public copy of a finished
     * torrent is untouched; this only clears staging.
     */
    fun restartTorrent(id: String) {
        val item = find(id) ?: return
        if (!item.isTorrent) return
        scope.launch {
            val current = find(id) ?: return@launch
            jobs[id]?.cancel()
            pauseFlags[id] = true
            val saveDirectory = stagingFile(current).parentFile
                ?: PublicDownloads.stagingDirectory(appContext, current.saveFolder, "تورنت")
            TorrentManager.resetTorrentData(current, saveDirectory)
            update(id, persist = true) {
                it.downloadedBytes = 0L
                it.totalBytes = -1L
                it.speedBytesPerSec = 0L
                it.error = ""
                it.retryCount = 0
                it.stagingPath = ""
                it.status = DownloadStatus.QUEUED
            }
            showMessage(tr("مُسحت بيانات التورنت المؤقتة، رح يبدأ من جديد"))
            start(id)
        }
    }

    fun remove(id: String, deleteFile: Boolean) {
        val existing = find(id)
        if (existing?.hiddenInVault == true && !vaultSessionUnlocked) {
            showMessage(tr("افتح الخزنة أولاً"))
            return
        }
        runCatching { Scheduler.cancel(appContext, id) }
        bumpGeneration(id)
        pauseFlags[id] = true
        synchronized(this) { pendingStarts.remove(id) }
        jobs[id]?.cancel()
        val item = find(id)
        if (item?.isTorrent == true) {
            // Public torrent copies are MediaStore entries; delete
            // those first, then let libtorrent remove only staging.
            if (deleteFile) {
                item.mediaUris.forEach { PublicDownloads.delete(appContext, it) }
                if (item.mediaUri.isNotBlank()) {
                    PublicDownloads.delete(appContext, item.mediaUri)
                }
            }
            TorrentManager.remove(item, deleteFile)
            if (deleteFile && item.stagingPath.isNotBlank()) {
                val staging = File(item.stagingPath)
                if (isSafeDeleteTarget(staging)) {
                    runCatching { staging.deleteRecursively() }
                }
            }
        }
        if (deleteFile && item != null && !item.isTorrent) {
            // Delete only inside the app's own download/vault/cache
            // roots: a corrupted or torrent-supplied localPath must
            // never turn "delete download" into deleting elsewhere.
            val deletedFromMediaStore =
                PublicDownloads.delete(appContext, item.mediaUri)
            val target = File(item.localPath)
            if (!deletedFromMediaStore && isSafeDeleteTarget(target)) {
                runCatching { target.deleteRecursively() }
            } else if (!deletedFromMediaStore && target.exists() &&
                item.mediaUri.isBlank()
            ) {
                showMessage(tr("لم يُحذف الملف لأنه خارج مجلدات التطبيق"))
            }
            val staging = stagingFile(item)
            if (staging.absolutePath != target.absolutePath &&
                isSafeDeleteTarget(staging)
            ) {
                runCatching { staging.deleteRecursively() }
            }
            val part = partFile(item)
            if (isSafeDeleteTarget(part)) runCatching { part.delete() }
        }
        mutate { list -> list.removeAll { it.id == id } }
        stopServiceIfIdle()
    }

    fun startAll(queue: String? = null) {
        _items.value.filter {
            (queue == null || it.queue == queue) &&
                it.status in listOf(DownloadStatus.QUEUED, DownloadStatus.PAUSED, DownloadStatus.FAILED, DownloadStatus.CANCELLED)
        }.forEach { start(it.id) }
    }

    fun pauseAll(queue: String? = null) {
        _items.value.filter { (queue == null || it.queue == queue) && it.isActive }.forEach { pause(it.id) }
    }

    fun removeAll(queue: String? = null, deleteFiles: Boolean = false) {
        _items.value.filter {
            (queue == null || it.queue == queue) &&
                (!it.hiddenInVault || vaultSessionUnlocked)
        }.map { it.id }.forEach { remove(it, deleteFiles) }
    }

    fun updateUrl(id: String, newUrl: String) {
        if (!applyUpdatedUrl(id, newUrl)) return
        showMessage(tr("تم تحديث الرابط. اضغط استئناف للمتابعة من نفس المواضع المحفوظة."))
    }

    /**
     * Replace an expired link and resume immediately. Downloaded bytes,
     * segment offsets, HLS/DASH position and the .part file are all kept,
     * so the download continues from where it stopped — never from zero
     * (unless the new link is a different-sized file, which is refused
     * in downloadHttp instead of silently restarting).
     */
    fun updateUrlAndResume(id: String, newUrl: String) {
        val item = find(id) ?: return
        if (item.status == DownloadStatus.COMPLETED) return
        val wasActive = jobs[id]?.isActive == true
        if (!applyUpdatedUrl(id, newUrl)) return
        showMessage(tr("تم تحديث الرابط، ويكمل التنزيل من نفس الموضع."))
        if (wasActive) {
            // Let the old job die before starting on the new link.
            val oldJob = jobs[id]
            pauseFlags[id] = true
            oldJob?.cancel()
            scope.launch {
                runCatching { oldJob?.join() }
                pauseFlags[id] = false
                start(id)
            }
        } else {
            start(id)
        }
    }

    private fun applyUpdatedUrl(id: String, newUrl: String): Boolean {
        val clean = newUrl.trim()
        if (!clean.startsWith("http://", true) && !clean.startsWith("https://", true) &&
            !clean.startsWith("ftp://", true) && !clean.startsWith("ftps://", true) &&
            !clean.startsWith("magnet:", true) && !isTorrentUrl(clean)) {
            showMessage(tr("أدخل رابطاً جديداً صالحاً لنفس الملف"))
            return false
        }
        update(id, persist = true) {
            it.url = clean
            if (clean.startsWith("magnet:", true) || isTorrentUrl(clean)) {
                it.isTorrent = true
                it.category = "تورنت"
                if (clean.startsWith("magnet:", true)) {
                    it.torrentInfoHash = TorrentManager.magnetInfoHash(clean)
                }
            }
            it.error = ""
            it.etag = ""
            it.lastModified = ""
            it.retryCount = 0
            it.speedBytesPerSec = 0L
            if (it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED ||
                it.status == DownloadStatus.SCHEDULED) {
                it.status = DownloadStatus.PAUSED
                it.scheduledAt = 0L
            }
            // downloadedBytes / segmentProgress / hlsNextSegment /
            // dashNextSegment / totalBytes intentionally untouched:
            // they are the resume position.
        }
        return true
    }

    /**
     * Rename a download for real: the finished file and/or its .part move
     * on disk and the stored name/path follow. Active downloads must be
     * paused first so the writer never chases a moved file. Torrents keep
     * their on-disk layout (jlibtorrent owns it); only the shown name
     * changes there.
     */
    fun rename(id: String, newName: String) {
        val item = find(id) ?: return
        val clean = FileTypes.sanitize(newName.trim())
        if (clean.isBlank() || clean == "." || clean == "..") {
            showMessage(tr("أدخل اسم ملف صالحاً")); return
        }
        if (clean == item.fileName) return
        if (item.isActive) {
            showMessage(tr("أوقف التنزيل مؤقتاً أولاً قبل إعادة التسمية"))
            return
        }
        if (item.isTorrent || item.hiddenInVault || item.localPath.isBlank()) {
            // Torrents keep libtorrent's staging layout; vault files are
            // encrypted blobs whose on-disk name must not be renamed
            // away from the .enc record. Display name only for both.
            update(id) { it.fileName = clean }
            showMessage(tr("تمت إعادة التسمية")); return
        }
        if (item.mediaUri.isNotBlank()) {
            val published = PublicDownloads.rename(
                appContext, item.mediaUri, item.localPath, clean
            )
            if (published == null) {
                showMessage(tr("تعذرت إعادة التسمية")); return
            }
            update(id) {
                it.fileName = published.displayName
                it.localPath = published.path
                it.category = FileTypes.categoryFor(published.displayName)
            }
            showMessage(tr("تمت إعادة التسمية")); return
        }
        val current = stagingFile(item)
        val target = File(current.parentFile, clean)
        val currentPart = partFile(item)
        val targetPart = File(target.absolutePath + ".part")
        if ((target.exists() && target.absolutePath != current.absolutePath) ||
            (targetPart.exists() && targetPart.absolutePath != currentPart.absolutePath)) {
            showMessage(tr("يوجد ملف بهذا الاسم")); return
        }
        val movedFile = !current.exists() || current.renameTo(target)
        val movedPart = !currentPart.exists() || currentPart.renameTo(targetPart)
        if (!movedFile || !movedPart) {
            if (movedFile && !current.exists() && target.exists()) {
                target.renameTo(current)
            }
            if (movedPart && !currentPart.exists() && targetPart.exists()) {
                targetPart.renameTo(currentPart)
            }
            showMessage(tr("تعذرت إعادة التسمية")); return
        }
        update(id) {
            it.fileName = clean
            if (it.stagingPath.isNotBlank()) {
                it.stagingPath = target.absolutePath
                it.localPath = File(
                    destinationDirectory(false, it.saveFolder, clean), clean
                ).absolutePath
            } else {
                it.localPath = target.absolutePath
            }
            it.category = FileTypes.categoryFor(clean)
        }
        showMessage(tr("تمت إعادة التسمية"))
    }

    /** A schedule missed by >24h parks as PAUSED instead of starting. */
    fun parkMissedSchedule(id: String) {
        update(id) {
            if (it.status == DownloadStatus.SCHEDULED) {
                it.status = DownloadStatus.PAUSED
            }
            it.scheduledAt = 0L
            it.speedBytesPerSec = 0L
        }
        showMessage(tr("فات موعد التنزيل المجدول، أوقفته مؤقتاً بانتظارك"))
    }

    fun schedule(id: String, atMillis: Long) {
        pause(id)
        update(id) {
            it.scheduledAt = atMillis
            it.status = DownloadStatus.SCHEDULED
        }
        Scheduler.schedule(appContext, id, atMillis)
    }

    fun verifyChecksum(id: String) {
        val item = find(id) ?: return
        val file = stagingFile(item).takeIf { it.isFile }
            ?: File(item.localPath)
        if (!file.exists() && item.mediaUri.isBlank()) {
            showMessage(tr("الملف غير موجود بعد")); return
        }
        scope.launch {
            try {
                val hash = if (file.isFile) {
                    Checksums.hash(file, item.checksumAlgorithm)
                } else {
                    val input = PublicDownloads.openInputStream(
                        appContext, item.mediaUri
                    ) ?: throw IllegalStateException(
                        tr("الملف غير موجود بعد")
                    )
                    input.use { Checksums.hash(it, item.checksumAlgorithm) }
                }
                update(id) { it.actualChecksum = hash }
                val expected = item.expectedChecksum.trim().lowercase()
                showMessage(
                    if (expected.isBlank()) "${item.checksumAlgorithm}: $hash"
                    else if (expected == hash) tr("البصمة مطابقة ✓")
                    else tr("البصمة غير مطابقة ✗")
                )
            } catch (e: Exception) {
                showMessage(tr("فشل حساب البصمة: ${e.message}"))
            }
        }
    }

    fun deleteOrphanParts(): Int {
        val known = _items.value.map { partFile(it).absolutePath }.toSet()
        var deleted = 0
        val roots = listOf(
            PublicDownloads.stagingRoot(
                appContext, _settings.value.downloadFolderName
            ),
            downloadDirectory()
        )
        roots.forEach { root ->
            root.walkTopDown()
                .filter {
                    it.isFile && it.name.endsWith(".part", true) &&
                        it.absolutePath !in known && isSafeDeleteTarget(it)
                }
                .forEach {
                    if (runCatching { it.delete() }.getOrDefault(false)) deleted++
                }
        }
        showMessage(
            if (deleted > 0) tr("حُذف $deleted ملف أجزاء متبقٍ")
            else tr("لا ملفات أجزاء يتيمة")
        )
        return deleted
    }

    fun clearBrowserData() {
        runCatching { store.saveBookmarks(emptyList()) }
        runCatching { store.saveHistory(emptyList()) }
        runCatching { appContext.cacheDir.deleteRecursively() }
    }

    fun vaultDirectory(): File =
        File(appContext.filesDir, "vault").apply { mkdirs() }

    /**
     * True only for paths strictly inside the app's own roots
     * (downloads, vault, private files, cache, public Download).
     * Guards every recursive delete.
     */
    fun isSafeDeleteTarget(file: File): Boolean {
        if (file.path.isBlank()) return false
        val roots = listOfNotNull(
            runCatching { downloadDirectory() }.getOrNull(),
            runCatching {
                PublicDownloads.stagingRoot(
                    appContext, _settings.value.downloadFolderName
                )
            }.getOrNull(),
            vaultDirectory(),
            appContext.filesDir,
            appContext.cacheDir,
            runCatching {
                appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            }.getOrNull(),
            runCatching {
                @Suppress("DEPRECATION")
                Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS
                )
            }.getOrNull()
        )
        val canonical = runCatching { file.canonicalPath }
            .getOrDefault(file.absolutePath)
        return roots.any { root ->
            val rootPath = runCatching { root.canonicalPath }
                .getOrDefault(root.absolutePath)
            canonical != rootPath &&
                SecurityPolicy.isPathInside(file, root)
        }
    }

    private fun uniqueTarget(dir: File, name: String): File {
        var target = File(dir, name)
        if (!target.exists()) return target
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        var counter = 1
        while (target.exists()) {
            target = File(
                dir,
                if (ext.isBlank()) "$base-$counter" else "$base-$counter.$ext"
            )
            counter++
        }
        return target
    }

    /**
     * Encrypt a completed vault file in place (name -> name.enc) with
     * the AndroidKeyStore vault key. Crash-safe order: encrypt to a
     * temp file, rename to .enc, persist the new localPath, and only
     * then delete the plaintext. Any failure leaves the plaintext file
     * untouched. Returns true when the file is encrypted afterwards.
     */
    fun encryptCompletedVaultItem(id: String): Boolean {
        if (onMainThread()) {
            scope.launch { runCatching { encryptCompletedVaultItemNow(id) } }
            return false
        }
        return encryptCompletedVaultItemNow(id)
    }

    private fun encryptCompletedVaultItemNow(id: String): Boolean {
        val item = find(id) ?: return false
        // Only completed files: encrypting a partial download would
        // break resume offsets and the .part file pairing.
        if (!item.hiddenInVault ||
            item.status != DownloadStatus.COMPLETED
        ) return false
        val source = File(item.localPath)
        if (!source.isFile) return false
        if (VaultCrypto.isEncrypted(source)) return true
        val key = SecretVault.vaultKey() ?: return false
        val vaultDir = vaultDirectory()
        val encrypted = uniqueTarget(vaultDir, source.name + ".enc")
        val temp = File(vaultDir, encrypted.name + ".tmp")
        val done = runCatching {
            source.inputStream().use { input ->
                temp.outputStream().use { output ->
                    VaultCrypto.encryptStream(input, output, key, encrypted.name)
                }
            }
            temp.isFile && temp.length() > 0L && temp.renameTo(encrypted)
        }.getOrDefault(false)
        if (!done) {
            runCatching { temp.delete() }
            runCatching { encrypted.delete() }
            return false
        }
        update(id) {
            it.localPath = encrypted.absolutePath
            it.stagingPath = ""
            it.mediaUri = ""
            it.mediaUris = mutableListOf()
        }
        persist()
        if (item.mediaUri.isNotBlank()) {
            PublicDownloads.delete(appContext, item.mediaUri)
        } else if (source.absolutePath != encrypted.absolutePath) {
            runCatching { source.delete() }
        }
        return true
    }

    fun moveToVault(id: String) {
        if (onMainThread()) {
            scope.launch { runCatching { moveToVaultNow(id) } }
            return
        }
        moveToVaultNow(id)
    }

    private fun moveToVaultNow(id: String) {
        if (!store.hasVaultPin()) {
            showMessage(tr("عيّن PIN الخزنة أولاً"))
            return
        }
        val item = find(id) ?: return
        val source = stagingFile(item).takeIf { it.exists() }
            ?: File(item.localPath)
        if (!source.exists() && item.mediaUri.isBlank()) {
            showMessage(tr("الملف غير موجود")); return
        }
        val vaultDir = vaultDirectory()
        if ((source.isFile || item.mediaUri.isNotBlank()) &&
            item.status == DownloadStatus.COMPLETED &&
            !(source.isFile && VaultCrypto.isEncrypted(source))
        ) {
            val key = SecretVault.vaultKey()
            if (key != null) {
                // Encrypt straight into the vault; plaintext is deleted
                // only after the encrypted copy is persisted.
                val encrypted = uniqueTarget(
                    vaultDir,
                    FileTypes.sanitize(item.fileName) + ".enc"
                )
                val temp = File(vaultDir, encrypted.name + ".tmp")
                val done = runCatching {
                    openItemInputStream(item, source).use { input ->
                        temp.outputStream().use { output ->
                            VaultCrypto.encryptStream(input, output, key, encrypted.name)
                        }
                    }
                    temp.isFile && temp.length() > 0L &&
                        temp.renameTo(encrypted)
                }.getOrDefault(false)
                if (done) {
                    update(id) {
                        it.localPath = encrypted.absolutePath
                        it.stagingPath = ""
                        it.mediaUri = ""
                        it.mediaUris = mutableListOf()
                        it.hiddenInVault = true
                    }
                    persist()
                    if (item.mediaUri.isNotBlank()) {
                        PublicDownloads.delete(appContext, item.mediaUri)
                    } else {
                        runCatching { source.delete() }
                    }
                    showMessage(tr("نُقل الملف إلى الخزنة المخفية ومشفّراً"))
                    return
                }
                runCatching { temp.delete() }
                runCatching { encrypted.delete() }
                // Encryption unavailable: fall through to a plain move
                // inside private storage rather than losing the file.
            }
        }
        val target = uniqueTarget(vaultDir, source.name)
        val moved = source.renameTo(target) || runCatching {
            if (source.isDirectory) {
                source.copyRecursively(target, overwrite = false)
                source.deleteRecursively()
            } else {
                source.copyTo(target, overwrite = false); source.delete()
            }
            true
        }.getOrDefault(false)
        if (moved) {
            // Keep a partial download resumable inside the vault:
            // its .part file moves with it.
            val part = File(source.absolutePath + ".part")
            if (part.isFile) {
                val targetPart = File(target.absolutePath + ".part")
                if (!part.renameTo(targetPart)) {
                    runCatching {
                        part.copyTo(targetPart, overwrite = true)
                        part.delete()
                    }
                }
            }
            update(id) {
                it.localPath = target.absolutePath
                it.stagingPath = ""
                it.mediaUri = ""
                it.mediaUris = mutableListOf()
                it.hiddenInVault = true
            }
            if (item.mediaUri.isNotBlank()) {
                PublicDownloads.delete(appContext, item.mediaUri)
            }
            showMessage(tr("نُقل الملف إلى الخزنة المخفية"))
        } else showMessage(tr("تعذر نقل الملف إلى الخزنة"))
    }

    fun moveFromVault(id: String) {
        if (onMainThread()) {
            scope.launch { runCatching { moveFromVaultNow(id) } }
            return
        }
        moveFromVaultNow(id)
    }

    private fun moveFromVaultNow(id: String) {
        if (!vaultSessionUnlocked) {
            showMessage(tr("افتح الخزنة أولاً"))
            return
        }
        val item = find(id) ?: return
        val source = File(item.localPath)
        if (!source.exists()) {
            showMessage(tr("ملف الخزنة غير موجود")); return
        }
        val category = if (item.isTorrent) "تورنت" else {
            FileTypes.categoryFor(item.fileName)
        }
        val stagingDir = PublicDownloads.stagingDirectory(
            appContext, item.saveFolder, category, item.fileName
        )
        // Decrypt/move into staging first. A completed file is then
        // published to Download/TRISM+/<type> via MediaStore; a
        // partial file keeps its .part beside the staging target.
        val target = uniqueTarget(
            stagingDir, FileTypes.sanitize(item.fileName)
        )
        val moved = if (source.isFile && VaultCrypto.isEncrypted(source)) {
            val key = SecretVault.vaultKey()
            if (key == null) {
                showMessage(tr("تعذر فك تشفير ملف الخزنة"))
                return
            }
            val temp = File(stagingDir, target.name + ".tmp")
            val done = runCatching {
                source.inputStream().use { input ->
                    temp.outputStream().use { output ->
                        VaultCrypto.decryptStream(
                            input, output, key, source.name
                        )
                    }
                }
                temp.isFile && temp.renameTo(target)
            }.getOrDefault(false)
            if (!done) runCatching { temp.delete() }
            done
        } else {
            source.renameTo(target) || runCatching {
                if (source.isDirectory) {
                    source.copyRecursively(target, overwrite = false)
                    source.deleteRecursively()
                } else {
                    source.copyTo(target, overwrite = false)
                    source.delete()
                }
                true
            }.getOrDefault(false)
        }
        if (!moved) {
            showMessage(tr("تعذر إخراج الملف من الخزنة"))
            return
        }
        val part = File(source.absolutePath + ".part")
        if (part.isFile) {
            val targetPart = File(target.absolutePath + ".part")
            if (!part.renameTo(targetPart)) {
                runCatching {
                    part.copyTo(targetPart, overwrite = true)
                    part.delete()
                }
            }
        }
        update(id) {
            it.fileName = target.name
            it.stagingPath = target.absolutePath
            it.localPath = File(
                destinationDirectory(
                    false, it.saveFolder, target.name, category
                ),
                target.name
            ).absolutePath
            it.hiddenInVault = false
            it.mediaUri = ""
            it.mediaUris = mutableListOf()
        }
        persist()
        if (source.exists() && source.absolutePath != target.absolutePath) {
            runCatching { source.deleteRecursively() }
        }
        if (item.status == DownloadStatus.COMPLETED && target.isFile) {
            publishCompleted(id)
        }
        showMessage(tr("أُعيد الملف من الخزنة"))
    }

    /**
     * File to hand to FileProvider for open/share. Vault files are
     * never exposed directly (the provider does not list the vault):
     * they are decrypted/copied into cacheDir/shared under their real
     * name, replacing any previous materialized copy. Blocking IO —
     * call off the main thread.
     */
    fun materializeForOpen(item: DownloadItem): File? {
        val source = stagingFile(item).takeIf { it.isFile }
            ?: File(item.localPath)
        if ((!source.exists() || source.isDirectory) &&
            item.mediaUri.isNotBlank() && !item.hiddenInVault
        ) {
            val safeId = item.id.filter {
                it.isLetterOrDigit() || it == '-' || it == '_'
            }.ifBlank { "item" }
            val sharedDir = File(
                File(appContext.cacheDir, "shared"),
                safeId + "-" + java.util.UUID.randomUUID()
            ).apply { mkdirs() }
            val target = File(sharedDir, FileTypes.sanitize(item.fileName))
            val copied = runCatching {
                val input = PublicDownloads.openInputStream(
                    appContext, item.mediaUri
                ) ?: return@runCatching false
                input.use { inp ->
                    target.outputStream().use { out -> inp.copyTo(out) }
                }
                target.isFile && target.length() > 0L
            }.getOrDefault(false)
            if (!copied) {
                runCatching { sharedDir.deleteRecursively() }
                return null
            }
            scheduleSharedCleanup(sharedDir)
            return target
        }
        if (!source.exists() || source.isDirectory) return null
        val inVault = item.hiddenInVault ||
            SecurityPolicy.isPathInside(source, vaultDirectory())
        if (!inVault) return source
        // Unique per-open subdir: multi-share keeps every file, and a
        // scheduled cleanup can delete this copy without touching a
        // newer materialization of the same item.
        val safeId = item.id.filter {
            it.isLetterOrDigit() || it == '-' || it == '_'
        }.ifBlank { "item" }
        val sharedDir = File(
            File(appContext.cacheDir, "shared"),
            safeId + "-" + java.util.UUID.randomUUID()
        ).apply { mkdirs() }
        val target = File(sharedDir, FileTypes.sanitize(item.fileName))
        return runCatching {
            if (VaultCrypto.isEncrypted(source)) {
                val key = SecretVault.vaultKey() ?: return@runCatching null
                source.inputStream().use { input ->
                    target.outputStream().use { output ->
                        VaultCrypto.decryptStream(input, output, key, source.name)
                    }
                }
            } else {
                source.copyTo(target, overwrite = true)
            }
            if (target.isFile) {
                // Plaintext exists only long enough for the receiving
                // app to open/share it; it is not kept for the session.
                scheduleSharedCleanup(sharedDir)
                target
            } else {
                runCatching { sharedDir.deleteRecursively() }
                null
            }
        }.getOrElse {
            runCatching { sharedDir.deleteRecursively() }
            null
        }
    }

    /** Delete a materialized shared copy after a short grace period. */
    fun scheduleSharedCleanup(dir: File) {
        scope.launch {
            delay(SHARED_COPY_TTL_MS)
            runCatching { dir.deleteRecursively() }
        }
    }

    /**
     * If the bytes are already complete on disk, verify/finalize/mark
     * COMPLETED locally. Returns true when the item was handled here
     * (completed, invalidated, or safely paused for a later local retry),
     * so callers do not fall through to a network redownload from zero.
     */
    private fun tryCompleteFromDisk(id: String): Boolean {
        val item = find(id) ?: return false
        if (item.isTorrent) {
            val landed = stagingFile(item)
            val complete = landed.exists() && item.totalBytes > 0L &&
                item.downloadedBytes >= item.totalBytes
            if (item.status == DownloadStatus.COMPLETED) {
                if (!item.hiddenInVault && item.stagingPath.isNotBlank() &&
                    item.mediaUris.isEmpty() && landed.exists()
                ) publishCompleted(id)
                return landed.exists() || File(item.localPath).exists()
            }
            if (!complete) return false
            completeDownload(id, item)
            return true
        }
        val finalFile = stagingFile(item)
        val part = partFile(item)
        val finalLength = if (finalFile.isFile) finalFile.length() else -1L
        val partLength = if (part.isFile) part.length() else -1L
        if (item.status == DownloadStatus.COMPLETED) {
            if (!item.hiddenInVault && item.stagingPath.isNotBlank() &&
                item.mediaUri.isBlank() && finalFile.isFile
            ) publishCompleted(id)
            return finalLength > 0L || File(item.localPath).isFile ||
                item.mediaUri.isNotBlank() ||
                isDownloadCompleteOnDisk(item, finalLength, partLength)
        }
        if (!isDownloadCompleteOnDisk(item, finalLength, partLength)) return false
        return try {
            completeDownload(id, item)
            true
        } catch (e: NonRetryableDownload) {
            // Fake/HTML bytes at 100%: validateDownloaded removed the
            // candidate. Reset offsets so an explicit retry is clean,
            // but do not silently redownload in this same tap.
            update(id) {
                it.status = DownloadStatus.FAILED
                it.error = e.message ?: tr("الملف المنزَّل غير صالح")
                it.speedBytesPerSec = 0L
                it.downloadedBytes = 0L
                it.segmentProgress = mutableListOf()
                it.hlsNextSegment = 0
                it.dashNextSegment = 0
                it.convertToAudio = ""
            }
            true
        } catch (e: Throwable) {
            // Finalize/rename trouble must neither crash nor erase the
            // completed bytes. Keep them and let the next resume retry
            // the local finalize only.
            // vc86: a mux/audio refusal is a failure, not a pause — the
            // row says FAILED and shows the reason instead of sitting
            // "paused" with a message nobody acts on.
            update(id) {
                if (it.status != DownloadStatus.COMPLETED) {
                    it.status = if (e is java.io.IOException) {
                        DownloadStatus.PAUSED
                    } else {
                        DownloadStatus.FAILED
                    }
                }
                it.error = e.message ?: e.javaClass.simpleName
                it.speedBytesPerSec = 0L
            }
            true
        }
    }

    private fun markCompletedFromDisk(id: String, fallback: DownloadItem) {
        val landed = find(id) ?: fallback
        // vc104: say which of the three YouTube paths actually delivered
        // this file: direct from the service, a re-extracted link, or the
        // proxy.
        if (YouTubeServiceHeaders.has(landed.url) ||
            landed.url.contains("/yt/stream")
        ) {
            runCatching {
                Diagnostics.trace(
                    "yt-path",
                    (if (landed.url.contains("/yt/stream")) "proxy" else "direct") +
                        " attempt=0 id=" + id.takeLast(6)
                )
            }
        }
        val landedBytes = stagingFile(landed).let {
            if (it.isFile) it.length() else 0L
        }
        if (isVideoDownload(landed)) {
            // vc71: proves which file actually landed, for which post.
            // vc107: and for which video id — two different requests that
            // end on the same url hash and byte count are visible here.
            runCatching {
                Diagnostics.trace(
                    "dl-all",
                    "fb-video ok id=" + id.takeLast(6) +
                        " post=" + videoPostId(landed) +
                        " vid=" + landed.sourceVideoId.ifBlank { "-" } +
                        " src=" + cleanUrlHash(landed.sourceUrl) +
                        " url=" + cleanUrlHash(landed.url) +
                        " bytes=" + landedBytes
                )
            }
        }
        update(id) {
            it.status = DownloadStatus.COMPLETED
            if (it.completedAt <= 0L) it.completedAt = System.currentTimeMillis()
            it.speedBytesPerSec = 0L
            it.error = ""
            it.scheduledAt = 0L
            // Post-processing is attempted once, after this state is
            // persisted. Clearing the flag here prevents a crash during
            // conversion from looping back into it on every resume.
            it.convertToAudio = ""
            it.muxAudioUrl = ""
            it.muxAudioItag = ""
            it.muxAudioBytes = -1L
            // A completed download needs no cookies/credentials any
            // more: purge them so they are not kept at rest.
            it.headers = SecurityPolicy.stripSensitiveHeaders(it.headers)
            it.password = ""
            it.proxyPassword = ""
            if (landedBytes > 0L && !it.isTorrent) {
                it.totalBytes = landedBytes
                it.downloadedBytes = landedBytes
            } else if (it.totalBytes > 0L) {
                it.downloadedBytes = it.totalBytes
            }
        }
        persist()
    }

    /**
     * Finish line, in crash-safe order:
     * 1) validate the landed bytes, 2) finalize .part -> final file,
     * 3) mark COMPLETED and persist, and only then 4) optional audio
     * conversion and the completion notification. Step 4 is fully
     * isolated: it can fail, but it can never un-complete the download
     * or take the app down with it.
     */
    private fun completeDownload(id: String, downloadedItem: DownloadItem) {
        if (downloadedItem.isTorrent) {
            markCompletedFromDisk(id, downloadedItem)
            if (downloadedItem.hiddenInVault) {
                runCatching { encryptCompletedVaultItem(id) }
            } else {
                publishCompleted(id)
            }
            runCatching {
                Notifications.completed(
                    appContext, find(id) ?: downloadedItem, _settings.value
                )
            }
            return
        }
        val audioFormat = AudioFormats.byId(downloadedItem.convertToAudio)
        val finalFile = stagingFile(downloadedItem)
        val part = partFile(downloadedItem)
        val candidateLength = max(
            if (finalFile.isFile) finalFile.length() else -1L,
            if (part.isFile) part.length() else -1L
        )
        val expectedVideo = expectedVideoBytes(downloadedItem)
        if (expectedVideo > 0L &&
            candidateLength < expectedVideo &&
            !downloadedItem.isHls && !downloadedItem.isDash
        ) {
            throw IllegalStateException(
                tr(
                    "انقطع التنزيل قبل الاكتمال " +
                        "($candidateLength/$expectedVideo بايت)"
                )
            )
        }
        validateDownloaded(downloadedItem)
        finalizeFile(downloadedItem)
        // Adaptive YouTube / Facebook row: download the companion audio and mux
        // BEFORE COMPLETED/publish, so a silent file can never be
        // presented as the finished download.
        if (downloadedItem.muxAudioUrl.isNotBlank()) {
            // vc103: a rendition that already carries sound is a merged
            // file — the muxer must not touch it, whatever row was picked.
            val alreadyHasAudio = fileHasAudioTrack(stagingFile(downloadedItem)) == true
            if (!alreadyHasAudio) {
                muxCompanionAudio(id, downloadedItem)
            } else {
                runCatching {
                    Diagnostics.trace(
                        "mux-skip",
                        "reason=already-has-audio id=" + id.takeLast(6)
                    )
                }
            }
        } else if (isVideoDownload(downloadedItem)) {
            // vc84: whatever the site, a video with no audio track is not
            // a finished download. The file itself is asked, not a list.
            // has=-1 (unreadable) is retried once before the file is accepted.
            var hasAudio = fileHasAudioTrack(stagingFile(downloadedItem))
            if (hasAudio == null) {
                // vc84: an unreadable file is retried once, then the row
                // is accepted with a line that says the check did not run.
                Thread.sleep(150L)
                hasAudio = fileHasAudioTrack(stagingFile(downloadedItem))
            }
            if (hasAudio == null) {
                runCatching {
                    Diagnostics.trace(
                        "mux-audio",
                        "audio-track unknown id=" + id.takeLast(6) +
                            " bytes=" + downloadedItem.downloadedBytes
                    )
                }
            }
            runCatching {
                Diagnostics.trace(
                    "mux-audio",
                    "audio-track id=" + id.takeLast(6) +
                        " has=" + (hasAudio?.let { if (it) 1 else 0 } ?: -1) +
                        " itag=" + downloadedItem.sourceItag.ifBlank { "-" } +
                        " bytes=" + downloadedItem.downloadedBytes
                )
            }
            if (hasAudio == false) {
                // vc111: a progressive format (itag 18/22/...) carries its
                // audio inside the same bytes, so a "no audio track" reading
                // there means the probe is wrong, not the file. That row is
                // accepted instead of being failed as silent.
                val rowItag = downloadedItem.sourceItag.ifBlank {
                    mediaUrlParam(downloadedItem.url, "itag") ?: ""
                }
                val rowIsProgressive = youTubeItagIsProgressive(rowItag)
                if (rowIsProgressive) {
                    runCatching {
                        Diagnostics.trace(
                            "mux-audio",
                            "progressive-accepted id=" + id.takeLast(6) +
                                " itag=" + rowItag
                        )
                    }
                }
                // vc108: a YouTube file with no sound is not the end of the
                // row — the service may still answer with a format that has
                // companion audio. Ask it once before failing.
                if (!rowIsProgressive) {
                val ytId = youTubeVideoId(
                    downloadedItem.sourceUrl, downloadedItem.url
                )
                if (ytId != null && youTubeServiceRetried.putIfAbsent(id, true) == null) {
                    throw YouTubeServiceRetry(
                        tr("الفيديو نزّل بلا صوت — سؤال الخدمة عن صيغة بصوت")
                    )
                }
                // vc109 (staged): an older TikTok row can land silent too.
                // The service may hold the whole file, so ask before the row
                // is judged.
                val ttSource = downloadedItem.sourceUrl
                    .ifBlank { downloadedItem.url }
                val isTikTokRow = tiktokVideoId(ttSource) != null ||
                    isTikTokCdnUrl(downloadedItem.url)
                if (isTikTokRow && ttServiceTried.putIfAbsent(id, true) == null) {
                    throw TikTokServiceRetry(
                        tr("الفيديو نزّل بلا صوت — سؤال الخدمة عن نسخة كاملة")
                    )
                }
                // vc103: retrying the same file cannot add an audio track,
                // so this is final: the row ends FAILED with the reason
                // instead of sitting in "بانتظار" forever.
                throw NonRetryableDownload(
                    tr("الفيديو نزّل بلا صوت وما في مسار صوت مرافق — ما بحفظه كأنه نجح.")
                )
                }
            }
            if (isFacebookVideoOnlyUrl(downloadedItem.url) && hasAudio != true) {
                throw NonRetryableDownload(
                    tr("هالصيغة فيديو بلا صوت وما في مسار صوت مرافق — ما بحفظها كأنها نجحت. جرّب صيغة تانية.")
                )
            }
        }
        markCompletedFromDisk(id, downloadedItem)

        if (audioFormat != null) {
            runCatching {
                ensureService()
                val landed = find(id) ?: downloadedItem
                val source = stagingFile(landed)
                val parent = PublicDownloads.stagingDirectory(
                    appContext, landed.saveFolder, "صوت"
                )
                val baseName = landed.fileName.substringBeforeLast(
                    '.', landed.fileName
                )
                var output = File(parent, "$baseName.${audioFormat.extension}")
                var counter = 1
                while (output.exists() &&
                    output.absolutePath != source.absolutePath
                ) {
                    output = File(
                        parent, "$baseName-$counter.${audioFormat.extension}"
                    )
                    counter++
                }
                val converted = AudioConverter.convert(
                    source, output, audioFormat
                )
                if (!converted || !output.isFile || output.length() <= 0L) {
                    showMessage(tr("فشل تحويل الصوت، بقي الملف الأصلي"))
                } else {
                    // Point at converted staging file and persist before
                    // deleting source/publishing, so a crash still leaves
                    // a valid completed download to publish on restart.
                    update(id) {
                        it.status = DownloadStatus.COMPLETED
                        it.fileName = output.name
                        it.stagingPath = output.absolutePath
                        it.localPath = File(
                            destinationDirectory(
                                false, it.saveFolder, output.name
                            ), output.name
                        ).absolutePath
                        it.category = "صوت"
                        it.totalBytes = output.length()
                        it.downloadedBytes = output.length()
                        it.speedBytesPerSec = 0L
                        it.error = ""
                    }
                    persist()
                    if (output.absolutePath != source.absolutePath) {
                        runCatching { source.delete() }
                    }
                }
            }.onFailure {
                runCatching {
                    showMessage(tr("فشل تحويل الصوت، بقي الملف الأصلي"))
                }
            }
        }
        if (find(id)?.hiddenInVault == true) {
            runCatching { encryptCompletedVaultItem(id) }
        } else {
            publishCompleted(id)
        }
        runCatching {
            Notifications.completed(
                appContext, find(id) ?: downloadedItem, _settings.value
            )
        }
    }

    /**
     * Roots that count as app-specific storage: internal files plus
     * every Android/data/<package>/files volume. A completed file
     * inside one of these (but outside the vault) is invisible to
     * the gallery and deleted on uninstall, so it migrates out.
     * Anything else — public Download, a user-chosen SAF folder —
     * is never touched by migration.
     */
    private fun appSpecificRoots(): List<File> {
        val roots = mutableListOf(appContext.filesDir)
        runCatching { appContext.getExternalFilesDirs(null) }
            .getOrNull()?.filterNotNull()?.forEach { roots += it }
        runCatching {
            appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        }.getOrNull()?.let { roots += it }
        return roots.distinctBy {
            runCatching { it.canonicalPath }.getOrDefault(it.absolutePath)
        }
    }

    private fun isInsideAppStorage(file: File): Boolean {
        // The vault lives under filesDir but must never migrate out.
        if (SecurityPolicy.isPathInside(file, vaultDirectory())) {
            return false
        }
        return appSpecificRoots().any { root ->
            SecurityPolicy.isPathInside(file, root) &&
                runCatching { file.canonicalPath }.getOrNull() !=
                runCatching { root.canonicalPath }.getOrNull()
        }
    }

    /** Total bytes of a file, or of the publishable files in a
     *  torrent tree (.part leftovers never count as completed). */
    private fun completedSourceSize(item: DownloadItem, source: File): Long =
        if (source.isDirectory) {
            source.walkTopDown()
                .filter { it.isFile && !it.name.endsWith(".part", true) }
                .sumOf { it.length() }
        } else if (source.isFile) source.length() else 0L


    /**
     * Download the companion audio for an adaptive YouTube row and
     * mux it into the landed video. Runs in CONVERTING with visible
     * phases; throws (never silently completes) when audio download
     * or mux fails. Temp files live beside staging and only those
     * exact files are cleaned up.
     */
    /**
     * vc84: does this file actually carry an audio track?
     * null means "could not tell" (file not readable here), and the
     * download is not failed on a guess.
     */
    private fun fileHasAudioTrack(file: File): Boolean? {
        if (!file.isFile || file.length() == 0L) return null
        return audioTrackOf(file)
    }

    private fun audioTrackOf(file: File): Boolean? = runCatching {
        val ex = android.media.MediaExtractor()
        var found = false
        try {
            ex.setDataSource(file.absolutePath)
            for (i in 0 until ex.trackCount) {
                val mime = runCatching {
                    ex.getTrackFormat(i)
                        .getString(android.media.MediaFormat.KEY_MIME)
                }.getOrNull().orEmpty()
                if (mime.startsWith("audio/")) {
                    found = true
                    break
                }
            }
        } finally {
            runCatching { ex.release() }
        }
        found
    }.getOrNull()

    private fun muxCompanionAudio(id: String, item: DownloadItem) {
        val perfStart = Perf.now()
        try {
            muxCompanionAudioInner(id, item)
        } finally {
            Perf.line("mux", perfStart, "peakmb=" + Perf.usedMb())
        }
    }

    private fun muxCompanionAudioInner(id: String, item: DownloadItem) {
        val video = stagingFile(item)
        if (!video.isFile || video.length() == 0L) {
            throw IllegalStateException(
                tr("ملف الفيديو غير موجود لدمج الصوت")
            )
        }
        // vc72: never mux over a short video. Facebook videos landed at
        // 3.48 of 3.94 MB and the mux then failed on a file that was
        // only incomplete; a retryable error lets the normal Range
        // resume finish the video first.
        // vc82: totalBytes is mutated to video+audio once the mux starts,
        // so a retry compared the video against that sum and refused a
        // complete file. The video's own expected size is the reference.
        val expectedVideo = expectedVideoBytes(item)
        if (expectedVideo > 0L && video.length() < expectedVideo) {
            Diagnostics.trace(
                "mux-audio",
                "video short id=" + id.takeLast(6) + " have=" + video.length() +
                    " want=" + expectedVideo
            )
            throw IllegalStateException(
                tr("الفيديو ناقص قبل الدمج (${video.length()}/${item.totalBytes} بايت) — أكمل التنزيل ثم الدمج")
            )
        }
        val dir = video.parentFile ?: File(appContext.filesDir, "mux")
        dir.mkdirs()
        val audioTemp = File(dir, item.id + ".mux-audio.tmp")
        val outputTemp = File(dir, item.id + ".mux-output.mp4")
        val videoBytes = video.length()
        try {
            update(id, persist = true) {
                it.status = DownloadStatus.CONVERTING
                it.error = tr("جارٍ تنزيل الصوت للدمج…")
                it.speedBytesPerSec = 0L
                if (it.muxAudioBytes > 0) {
                    it.totalBytes = videoBytes + it.muxAudioBytes
                    it.downloadedBytes = videoBytes
                }
            }
            ensureService()
            var audioUrl = item.muxAudioUrl
            runCatching {
                Diagnostics.trace(
                    "mux-audio",
                    "start video=" + videoBytes +
                        " declared=" + item.muxAudioBytes +
                        " itag=" + item.muxAudioItag.ifBlank { "-" } +
                        " url=" + audioUrl.hashCode().toUInt().toString(16)
                )
            }
            var downloaded = downloadCompanionAudio(
                id, item, audioUrl, audioTemp, videoBytes
            )
            if (!downloaded) {
                // Signed audio link may have expired while the video
                // downloaded: re-extract once and retry with the
                // fresh companion for the same video/itag.
                val videoId = youTubeVideoId(item.sourceUrl, item.url)
                val fresh = videoId?.let {
                    runCatching { fetchYouTubeFormats(it) }.getOrNull()
                }
                val freshRow = fresh?.second?.firstOrNull {
                    mediaUrlParam(it.url, "itag") == item.sourceItag &&
                        it.companionAudioUrl.isNotBlank()
                }
                val freshAudio = freshRow?.companionAudioUrl
                    ?: fresh?.second?.let { rows ->
                        bestYouTubeCompanionAudio(
                            DetectedMedia(
                                url = item.url, kind = "فيديو",
                                format = item.fileName
                                    .substringAfterLast('.', "")
                            ),
                            rows.filter { it.kind == "صوت" }
                        )?.url
                    }
                if (!freshAudio.isNullOrBlank() && freshAudio != audioUrl) {
                    audioUrl = freshAudio
                    update(id, persist = true) {
                        it.muxAudioUrl = freshAudio
                        it.muxAudioItag =
                            mediaUrlParam(freshAudio, "itag") ?: ""
                        if (freshRow != null &&
                            freshRow.companionAudioBytes > 0) {
                            it.muxAudioBytes =
                                freshRow.companionAudioBytes
                        }
                    }
                    downloaded = downloadCompanionAudio(
                        id, find(id) ?: item, audioUrl,
                        audioTemp, videoBytes
                    )
                }
            }
            runCatching {
                Diagnostics.trace(
                    "mux-audio",
                    "audio-done ok=" + (if (downloaded) 1 else 0) +
                        " bytes=" + (if (audioTemp.isFile) audioTemp.length() else 0L) +
                        " url=" + audioUrl.hashCode().toUInt().toString(16)
                )
            }
            // vc85: a second audio source before the row is called a
            // failure — the same itag from another response, then any
            // other audio row for the same video.
            if (!downloaded || !audioTemp.isFile ||
                audioTemp.length() == 0L) {
                val videoId = youTubeVideoId(item.sourceUrl, item.url)
                val alternatives = runCatching {
                    val rows = videoId?.let { fetchYouTubeFormats(it) }?.second
                        ?: emptyList()
                    val sameItag = rows.filter {
                        it.kind == "صوت" &&
                            mediaUrlParam(it.url, "itag") == item.muxAudioItag &&
                            it.url != audioUrl
                    }
                    val anyAudio = rows.filter {
                        it.kind == "صوت" && it.url != audioUrl
                    }
                    (sameItag + anyAudio).map { it.url }.distinct().take(2)
                }.getOrDefault(emptyList())
                for (alt in alternatives) {
                    runCatching {
                        Diagnostics.trace(
                            "mux-audio",
                            "audio-alt try itag=" +
                                (mediaUrlParam(alt, "itag") ?: "-") +
                                " url=" + alt.hashCode().toUInt().toString(16)
                        )
                    }
                    if (downloadCompanionAudio(
                            id, find(id) ?: item, alt, audioTemp, videoBytes
                        ) && audioTemp.isFile && audioTemp.length() > 0L
                    ) {
                        audioUrl = alt
                        update(id, persist = true) {
                            it.muxAudioUrl = alt
                            it.muxAudioItag = mediaUrlParam(alt, "itag") ?: ""
                        }
                        downloaded = true
                        break
                    }
                }
            }
            if (!downloaded || !audioTemp.isFile ||
                audioTemp.length() == 0L) {
                throw IllegalStateException(
                    tr("فشل تنزيل الصوت المرافق — لم يكتمل الفيديو بلا صوت، أعد المحاولة")
                )
            }
            update(id, persist = true) {
                it.status = DownloadStatus.CONVERTING
                it.error = tr("جارٍ دمج الفيديو والصوت…")
                // vc82: record the audio size, so a retry can still
                // tell the video's own size apart from the sum.
                if (it.muxAudioBytes <= 0L) it.muxAudioBytes = audioTemp.length()
                it.totalBytes = videoBytes + audioTemp.length()
                it.downloadedBytes = videoBytes + audioTemp.length()
                it.speedBytesPerSec = 0L
            }
            if (outputTemp.exists()) outputTemp.delete()
            val muxed = VideoAudioMuxer.muxVideoAudio(
                video, audioTemp, outputTemp
            )
            runCatching {
                Diagnostics.trace(
                    "mux-audio",
                    "merge ok=" + (if (muxed) 1 else 0) +
                        " out=" + (if (outputTemp.isFile) outputTemp.length() else 0L) +
                        " in=" + videoBytes + "+" +
                        (if (audioTemp.isFile) audioTemp.length() else 0L)
                )
            }
            if (!muxed || !outputTemp.isFile ||
                outputTemp.length() == 0L) {
                throw NonRetryableDownload(
                    tr("فشل دمج الفيديو والصوت — لم يُعلَّم التنزيل مكتملاً بلا صوت")
                )
            }
            // vc84: a mux that produced a file is not enough. The saved
            // file itself must contain an audio track, or the download fails.
            var muxedAudio = fileHasAudioTrack(outputTemp)
            if (muxedAudio == null) muxedAudio = fileHasAudioTrack(outputTemp)
            runCatching {
                Diagnostics.trace(
                    "mux-audio",
                    "audio-track id=" + id.takeLast(6) +
                        " has=" + (muxedAudio?.let { if (it) 1 else 0 } ?: -1) +
                        " itag=" + item.muxAudioItag.ifBlank { "-" } +
                        " bytes=" + outputTemp.length()
                )
            }
            if (muxedAudio != true) {
                throw NonRetryableDownload(
                    tr("فشل دمج الفيديو والصوت — لم يُعلَّم التنزيل مكتملاً بلا صوت")
                )
            }
            // Replace staging only after a verified mux that has audio.
            val backup = File(dir, item.id + ".mux-video.bak")
            if (backup.exists()) backup.delete()
            if (!video.renameTo(backup)) {
                video.copyTo(backup, overwrite = true)
                if (backup.length() != videoBytes) {
                    throw IllegalStateException(
                        tr("تعذر حفظ نسخة الفيديو قبل الدمج")
                    )
                }
                video.delete()
            }
            try {
                if (!outputTemp.renameTo(video)) {
                    outputTemp.copyTo(video, overwrite = true)
                    if (!video.isFile ||
                        video.length() != outputTemp.length()) {
                        throw IllegalStateException(
                            tr("تعذر نقل الفيديو المدمج إلى مكانه")
                        )
                    }
                    outputTemp.delete()
                }
            } catch (e: Throwable) {
                // Restore the landed video; never lose it on mux IO.
                runCatching {
                    if (video.exists()) video.delete()
                    if (!backup.renameTo(video)) {
                        backup.copyTo(video, overwrite = true)
                    }
                }
                throw e
            }
            runCatching { backup.delete() }
            update(id, persist = true) {
                it.totalBytes = video.length()
                it.downloadedBytes = video.length()
                it.error = ""
                it.speedBytesPerSec = 0L
            }
        } catch (e: Throwable) {
            // Restore the video's own byte count so a retry sees the landed
            // video as complete and re-runs only the merge (never falsely
            // failing with "size mismatch" or "download interrupted").
            update(id, persist = true) {
                it.totalBytes = videoBytes
                it.downloadedBytes = videoBytes
                it.speedBytesPerSec = 0L
            }
            throw e
        } finally {
            // Only the exact temp files created above.
            runCatching { if (audioTemp.exists()) audioTemp.delete() }
            runCatching { if (outputTemp.exists()) outputTemp.delete() }
            runCatching {
                val backup = File(dir, item.id + ".mux-video.bak")
                if (backup.exists() && video.isFile &&
                    video.length() > 0L) backup.delete()
            }
        }
    }

    /**
     * vc69: the companion audio track of a YouTube format, fetched the
     * way googlevideo actually serves it: bounded `range=` windows that
     * append to the target, resuming from what already landed. Every
     * window logs its HTTP status and byte count, so a merge failure
     * says whether the server refused (403/416) or cut the body short.
     */
    private fun downloadGoogleVideoAudioWindows(
        id: String,
        item: DownloadItem,
        client: OkHttpClient,
        audioUrl: String,
        target: File,
        videoBytes: Long
    ): Boolean {
        val window = 1024L * 1024
        var landed = if (target.isFile) target.length() else 0L
        var total = item.muxAudioBytes.takeIf { it > 0L } ?: -1L
        var windows = 0
        var lastStatus = 0
        while (windows < 8192) {
            windows++
            if (pauseFlags[id] == true) throw CancellationException("paused")
            if (total > 0L && landed >= total) break
            val end = if (total > 0L) min(landed + window - 1, total - 1)
                else landed + window - 1
            val url = googleVideoRangeUrl(audioUrl, landed, end)
            val builder = requestBuilder(item, url)
            builder.header("Referer", "https://www.youtube.com/")
            builder.header("Origin", "https://www.youtube.com")
            val response = runCatching {
                client.newCall(builder.build()).execute()
            }.getOrNull() ?: break
            var got = 0L
            try {
                lastStatus = response.code
                Diagnostics.trace(
                    "mux-audio",
                    "win=" + windows + " status=" + response.code +
                        " from=" + landed + " to=" + end + " total=" + total
                )
                if (response.code == 416) {
                    // The partial no longer matches the file.
                    landed = 0L
                    runCatching { target.delete() }
                    return false
                }
                if (!response.isSuccessful && response.code != 206) return false
                rejectHtmlBody(item, response.header("Content-Type"))
                val body = response.body ?: return false
                val length = body.contentLength()
                if (total <= 0L && response.code == 200 && length > 0L) {
                    total = landed + length
                }
                if (total > 0L) {
                    update(id) {
                        it.totalBytes = videoBytes + total
                        it.downloadedBytes = videoBytes + landed
                    }
                }
                java.io.FileOutputStream(target, landed > 0L).use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            if (pauseFlags[id] == true) {
                                throw CancellationException("paused")
                            }
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            landed += read
                            got += read
                        }
                    }
                }
                update(id, persist = true) {
                    it.downloadedBytes = videoBytes + landed
                }
            } finally {
                runCatching { response.close() }
            }
            Diagnostics.trace(
                "mux-audio",
                "win=" + windows + " got=" + got + " landed=" + landed +
                    " status=" + lastStatus
            )
            if (got == 0L) return false
        }
        val complete = landed > 0L && (total <= 0L || landed >= total)
        Diagnostics.trace(
            "mux-audio",
            "windows end landed=" + landed + " total=" + total +
                " windows=" + windows + " complete=" + complete +
                " status=" + lastStatus
        )
        return complete
    }

    /**
     * vc67: the companion audio used to be one GET, so a connection
     * that dropped at 4.2 of 4.4 MB failed the whole merge ("فشل دمج
     * الفيديو والصوت"). It now resumes in up to three passes on the
     * same signed URL: each pass asks for what is still missing with a
     * Range header and appends, a 416 drops the partial and starts
     * clean, and only exhausted passes report failure.
     */
    private fun downloadCompanionAudio(
        id: String,
        item: DownloadItem,
        audioUrl: String,
        target: File,
        videoBytes: Long
    ): Boolean {
        val direct = downloadCompanionAudioOnce(id, item, audioUrl, target, videoBytes)
        if (direct) return true
        // vc104 (rule 7): audio that the CDN refuses may go through the
        // service proxy, which speaks Range. Audio only — never a video.
        if (YouTubeServiceHeaders.has(audioUrl) && YouTubeService.configured) {
            val proxied = YouTubeService.streamUrl(audioUrl)
            if (proxied.isNotBlank()) {
                YouTubeServiceHeaders.put(proxied, YouTubeService.proxyHeaders())
                runCatching { target.delete() }
                runCatching {
                    Diagnostics.trace("yt-svc", "audio-proxy id=" + id.takeLast(6))
                }
                val viaProxy = downloadCompanionAudioOnce(
                    id, item, proxied, target, videoBytes
                )
                if (viaProxy) return true
            }
        }
        return false
    }

    private fun downloadCompanionAudioOnce(
        id: String,
        item: DownloadItem,
        audioUrl: String,
        target: File,
        videoBytes: Long
    ): Boolean {
        if (target.exists()) target.delete()
        val client = clientFor(item)
        // vc69: a googlevideo audio URL answers a plain GET with 403 or
        // a short body; it only serves bounded `range=` windows, exactly
        // like the video track. Without this the merge could never get
        // a complete audio file however many times it retried.
        if (isGoogleVideoUrl(audioUrl)) {
            return downloadGoogleVideoAudioWindows(
                id, item, client, audioUrl, target, videoBytes
            )
        }
        var landed = 0L
        var audioTotal = item.muxAudioBytes.takeIf { it > 0L } ?: -1L
        var lastStatus = 0
        var passes = 0
        while (passes < 3) {
            passes++
            if (passes > 1) {
                // A dropped connection, not a dead link: give the same
                // URL a moment and resume where it stopped.
                runCatching { Thread.sleep(700L) }
            }
            if (pauseFlags[id] == true) throw CancellationException("paused")
            val done = runCatching {
                val builder = requestBuilder(item, audioUrl)
                if (landed > 0L) {
                    builder.header("Range", "bytes=" + landed + "-")
                }
                client.newCall(builder.build()).execute().use { response ->
                    lastStatus = response.code
                    if (response.code == 416) {
                        // The partial no longer matches the file:
                        // drop it and take the next pass from zero.
                        landed = 0L
                        runCatching { target.delete() }
                        return@use false
                    }
                    if (!response.isSuccessful && response.code != 206) {
                        return@use false
                    }
                    rejectHtmlBody(item, response.header("Content-Type"))
                    val body = response.body ?: return@use false
                    if (response.code == 206 && landed > 0L) {
                        // Appending: the total is what is on disk plus
                        // what this response still carries.
                        val remaining = body.contentLength()
                        if (remaining > 0L) audioTotal = landed + remaining
                    } else {
                        if (landed > 0L) {
                            landed = 0L
                            runCatching { target.delete() }
                        }
                        val length = body.contentLength()
                        if (length > 0L) audioTotal = length
                    }
                    if (audioTotal > 0L) {
                        update(id) {
                            it.totalBytes = videoBytes + audioTotal
                            it.downloadedBytes = videoBytes + landed
                        }
                    }
                    var lastPersist = System.currentTimeMillis()
                    java.io.FileOutputStream(target, landed > 0L).use { output ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                if (pauseFlags[id] == true) {
                                    throw CancellationException("paused")
                                }
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                landed += read
                                val now = System.currentTimeMillis()
                                if (now - lastPersist > 700) {
                                    lastPersist = now
                                    val snapshot = landed
                                    update(id, persist = true) {
                                        it.downloadedBytes =
                                            videoBytes + snapshot
                                    }
                                    Notifications.progress(
                                        appContext, find(id)
                                    )
                                }
                            }
                        }
                    }
                    true
                }
            }.getOrDefault(false)
            if (landed > 0L && (audioTotal <= 0L || landed >= audioTotal)) {
                return true
            }
            Diagnostics.trace(
                "mux-audio",
                "pass=" + passes + " landed=" + landed +
                    " total=" + audioTotal + " passOk=" + done +
                    " status=" + lastStatus
            )
        }
        return landed > 0L && (audioTotal <= 0L || landed >= audioTotal)
    }

    /**
     * Startup migration (1.0.6): every COMPLETED, non-vault item with
     * no MediaStore entry whose bytes still sit in app-specific
     * storage is published to Download/TRISM+/<type> — pre-1.0.5
     * items at localPath under Android/data (blank stagingPath)
     * exactly like 1.0.5 staging leftovers, because stagingFile()
     * already falls back to localPath. Each item is persisted by
     * publishCompleted before its old copy is removed, and an item
     * with mediaUri/mediaUris set is never republished, so rerunning
     * cannot duplicate. Returns how many items migrated.
     */
    private fun migrateLegacyCompletedDownloads(): Int {
        var migrated = 0
        _items.value.map { it.id }.forEach { id ->
            // Re-read per item: the user may delete / vault an item
            // while earlier (possibly multi-GB) copies are running.
            val item = find(id) ?: return@forEach
            val source = stagingFile(item)
            val eligible = LegacyMigration.isEligible(
                item = item,
                insideAppStorage = isInsideAppStorage(source),
                exists = source.exists(),
                isDirectory = source.isDirectory,
                sizeBytes = completedSourceSize(item, source)
            )
            if (!eligible) return@forEach
            if (runCatching {
                    publishCompleted(id, notifyFailure = false)
                }.getOrDefault(false)
            ) migrated++
        }
        return migrated
    }

    /**
     * Publish a completed file/tree from app-specific storage to
     * public Download/TRISM+/<type>. The source is stagingPath when
     * set, else localPath (pre-1.0.5 completed items). Failure never
     * un-completes the download: the app-specific copy remains and
     * publish is retried on next launch. The old copy is deleted
     * ONLY after the item update is persisted AND the published
     * size is verified equal to the source size; if the published
     * size cannot be measured, the old copy is kept (the persisted
     * mediaUri still prevents any duplicate on rerun).
     */
    private fun publishCompleted(
        id: String,
        notifyFailure: Boolean = true
    ): Boolean {
        val item = find(id) ?: return false
        if (item.hiddenInVault || item.status != DownloadStatus.COMPLETED) {
            return false
        }
        val source = stagingFile(item)
        if (!source.exists()) return item.mediaUri.isNotBlank() ||
            item.mediaUris.isNotEmpty()
        return try {
            if (item.isTorrent) {
                publishCompletedTorrent(item, source)
            } else {
                if (!source.isFile) return false
                if (source.length() <= 0L) return false
                val category = FileTypes.categoryFor(item.fileName)
                val published = PublicDownloads.publish(
                    appContext, source, item.saveFolder, category,
                    item.fileName,
                    subDirectory = item.subFolder,
                    customTreeUri = _settings.value.customDownloadTreeUri
                )
                val publishedSize = PublicDownloads.publishedSize(
                    appContext, published
                )
                if (publishedSize != null &&
                    publishedSize != source.length()
                ) {
                    // Truncated public copy: remove it and fail, so
                    // the intact app-specific file stays the download
                    // and the next launch retries the publish.
                    if (published.uri.isNotBlank()) {
                        PublicDownloads.delete(appContext, published.uri)
                    }
                    throw IOException("published size mismatch")
                }
                update(id) {
                    it.fileName = published.displayName
                    it.localPath = published.path
                    it.mediaUri = published.uri
                    it.mediaUris = if (published.uri.isBlank()) {
                        mutableListOf()
                    } else mutableListOf(published.uri)
                    it.category = category
                    it.stagingPath = ""
                }
                persist()
                // Persisted first; delete the old copy only on a
                // verified size match. Unmeasurable size keeps it.
                if (publishedSize == source.length() &&
                    source.absolutePath != published.path &&
                    isInsideAppStorage(source)
                ) {
                    runCatching { source.delete() }
                }
                true
            }
        } catch (e: Exception) {
            // Keep the app-specific copy + completed status. The file
            // is still openable from there and init retries publish.
            if (item.stagingPath.isBlank()) {
                update(id) { it.stagingPath = source.absolutePath }
                persist()
            }
            if (notifyFailure) {
                showMessage(
                    tr("اكتمل التنزيل، لكن تعذر نشره في مجلد التنزيل المختار")
                )
            }
            false
        }
    }

    private fun publishCompletedTorrent(
        item: DownloadItem,
        source: File
    ): Boolean {
        val allFiles = if (source.isDirectory) {
            source.walkTopDown().filter { it.isFile }.toList()
        } else listOf(source)
        // .part leftovers are incomplete data: never published.
        val files = allFiles.filter {
            !it.name.endsWith(".part", ignoreCase = true)
        }
        if (files.isEmpty() || files.sumOf { it.length() } <= 0L) {
            return false
        }
        val published = files.map { file ->
            val relativeParent = if (source.isDirectory) {
                file.parentFile?.let { parent ->
                    runCatching {
                        parent.canonicalPath.removePrefix(
                            source.canonicalPath
                        ).trim('/')
                    }.getOrDefault("")
                }.orEmpty()
            } else ""
            val subDirectory = listOf(item.fileName, relativeParent)
                .filter { it.isNotBlank() }
                .joinToString("/")
            PublicDownloads.publish(
                appContext, file, item.saveFolder, "تورنت",
                file.name, subDirectory,
                _settings.value.customDownloadTreeUri
            )
        }
        // Verify every published file before anything is deleted.
        val sizes = published.map {
            PublicDownloads.publishedSize(appContext, it)
        }
        val mismatch = files.indices.any { index ->
            val size = sizes[index]
            size != null && size != files[index].length()
        }
        if (mismatch) {
            published.forEach {
                if (it.uri.isNotBlank()) {
                    PublicDownloads.delete(appContext, it.uri)
                }
            }
            throw IOException("published torrent size mismatch")
        }
        val allVerified = files.indices.all { index ->
            sizes[index] == files[index].length()
        }
        val publicRoot = File(
            destinationLabel(false, item.saveFolder, item.fileName, "تورنت"),
            FileTypes.sanitize(item.fileName)
        )
        update(item.id) {
            it.localPath = if (source.isDirectory) {
                publicRoot.absolutePath
            } else published.first().path
            it.mediaUri = published.firstOrNull()?.uri.orEmpty()
            it.mediaUris = published.map { it.uri }
                .filter { it.isNotBlank() }.toMutableList()
            it.category = "تورنت"
            it.stagingPath = ""
        }
        persist()
        // Seeding already stops at completion. Remove the handle
        // without libtorrent delete, then delete the app-specific
        // tree ourselves — only when every file verified AND no
        // unpublished .part leftover would be destroyed with it.
        // Unverified sizes keep the tree; the persisted mediaUris
        // prevent duplicates on rerun.
        runCatching { TorrentManager.remove(item, deleteData = false) }
        if (allVerified && files.size == allFiles.size &&
            isInsideAppStorage(source) && isSafeDeleteTarget(source)
        ) {
            runCatching { source.deleteRecursively() }
        }
        return true
    }

    private suspend fun runDownload(id: String, generation: Long) {
        fun isStale() = (runGenerations[id] ?: 0L) != generation
        var attempt = 0
        while (true) {
            try {
                if (runCatching { tryCompleteFromDisk(id) }.getOrDefault(false)) return
                val item = find(id) ?: return
                val wifiOnly = when (item.wifiOnlyMode) { 1 -> true; 0 -> false; else -> _settings.value.wifiOnly }
                if (wifiOnly && !isWifiConnected()) {
                    update(id) {
                        it.status = DownloadStatus.PAUSED
                        it.error = tr("بانتظار Wi-Fi لأن خيار Wi-Fi فقط مفعّل")
                        it.speedBytesPerSec = 0L
                    }
                    tracePause(id, "wifi-only")
                    return
                }
                val dataLimit = _settings.value.dataLimitMb * 1024L * 1024L
                if (dataLimit > 0L && item.totalBytes > dataLimit) {
                    update(id) {
                        it.status = DownloadStatus.PAUSED
                        it.error = tr("تجاوز حجم الملف حد استخدام البيانات في الإعدادات")
                        it.speedBytesPerSec = 0L
                    }
                    tracePause(id, "data-limit")
                    return
                }
                // vc111: the block is only for a format the row's own
                // metadata is certain about. A progressive file (itag
                // 18/22/...) already carries its sound inside the same
                // bytes, and an unknown itag is no proof of silence — those
                // rows download exactly as they did before the guard
                // existed, because a wrong block costs a download that
                // used to work.
                val ytRowId = youTubeVideoId(item.sourceUrl, item.url)
                if (ytRowId != null && isVideoDownload(item) &&
                    item.isCertainlyVideoOnly()
                ) {
                    // Once per row: the swap either gives a format with
                    // audio or the row ends. This is what keeps the loop
                    // from re-entering on the same state.
                    if (youTubeServiceRetried.putIfAbsent(id, true) == null &&
                        swapToServiceYouTubeFormat(id, ytRowId)
                    ) {
                        update(id) { it.status = DownloadStatus.DOWNLOADING }
                        continue
                    }
                    throw NonRetryableDownload(
                        tr("يوتيوب ما رجّع صيغة بصوت لهالفيديو")
                    )
                }
                update(id) { it.status = DownloadStatus.DOWNLOADING; it.error = "" }
                ensureService()
                when {
                    item.isTorrent -> downloadTorrent(id)
                    item.url.startsWith("ftp://", true) ||
                        item.url.startsWith("ftps://", true) -> downloadFtp(id)
                    item.isDash || isDashUrl(item.url) -> downloadDash(id)
                    item.isHls || isHlsUrl(item.url) -> downloadHls(id)
                    else -> downloadHttp(id)
                }

                val done = find(id) ?: return
                if (isStale() || pauseFlags[id] == true) return
                completeDownload(id, done)
                return
            } catch (e: CancellationException) {
                if (isStale()) return
                if (pauseFlags[id] == true) {
                    // User pause: stay PAUSED, no error message.
                    update(id) {
                        if (it.status != DownloadStatus.COMPLETED &&
                            it.status != DownloadStatus.CANCELLED
                        ) it.status = DownloadStatus.PAUSED
                        it.error = ""
                        it.speedBytesPerSec = 0L
                    }
                    tracePause(id, "user-pause")
                } else if (!runCatching { tryCompleteFromDisk(id) }.getOrDefault(false)) {
                    update(id) {
                        if (it.status == DownloadStatus.DOWNLOADING ||
                            it.status == DownloadStatus.CONVERTING
                        ) it.status = DownloadStatus.PAUSED
                        it.speedBytesPerSec = 0L
                    }
                    tracePause(id, "cancelled")
                }
                return
            } catch (e: Throwable) {
                if (isStale()) return
                // vc108: the row landed a silent video. Ask the service for
                // a format with companion audio and restart on it instead of
                // ending the row.
                if (e is TikTokServiceRetry) {
                    val outcome = swapToServiceTikTokStream(id)
                    if (outcome == TikTokSwap.OK) {
                        update(id) {
                            it.status = DownloadStatus.DOWNLOADING
                            it.error = ""
                        }
                        continue
                    }
                    throw NonRetryableDownload(tiktokSwapMessage(outcome))
                }
                if (e is YouTubeServiceRetry) {
                    val ytItem = find(id)
                    val ytId = ytItem?.let {
                        youTubeVideoId(it.sourceUrl, it.url)
                    }
                    if (ytId != null && swapToServiceYouTubeFormat(id, ytId)) {
                        update(id) {
                            it.status = DownloadStatus.DOWNLOADING
                            it.error = ""
                        }
                        continue
                    }
                    throw NonRetryableDownload(
                        tr("الفيديو نزّل بلا صوت وما في مسار صوت مرافق — ما بحفظه كأنه نجح.")
                    )
                }
                // Errors (native FFmpeg linkage, OOM, service restrictions)
                // must not kill the whole app at the finish line.
                runCatching { Diagnostics.reportError("run-error", e) }
                runCatching {
                    Diagnostics.trace(
                        "dl-all",
                        "fail id=" + id.takeLast(6) +
                            " reason=" + (e.message ?: e.javaClass.simpleName).take(160) +
                            " url=" + cleanUrlHash(find(id)?.url.orEmpty())
                    )
                }
                val failed = find(id)
                if (failed != null && isVideoDownload(failed)) {
                    runCatching {
                        val landedBytes = stagingFile(failed).let {
                            if (it.isFile) it.length() else 0L
                        }
                        Diagnostics.trace(
                            "dl-all",
                            "fb-video id=" + id.takeLast(6) +
                                " post=" + videoPostId(failed) +
                                " vid=" + failed.sourceVideoId.ifBlank { "-" } +
                                " attempt=" + (attempt + 1) +
                                " url=" + cleanUrlHash(failed.url) +
                                " head=" + failed.totalBytes +
                                " actual=" + landedBytes +
                                " err=" + (e.message ?: "").take(80)
                        )
                    }
                    val alternate = nextVideoAlternate(failed)
                    if (alternate != null) {
                        runCatching { partFile(failed).delete() }
                        runCatching { stagingFile(failed).delete() }
                        update(id, persist = true) {
                            it.url = alternate
                            it.error = ""
                            it.downloadedBytes = 0L
                            it.totalBytes = -1L
                            it.segmentProgress = mutableListOf()
                            it.status = DownloadStatus.DOWNLOADING
                        }
                        Diagnostics.trace(
                            "dl-all",
                            "fb-video retry id=" + id.takeLast(6) +
                                " post=" + videoPostId(failed) +
                                " attempt=" + (attempt + 1) +
                                " url=" + cleanUrlHash(alternate) +
                                " sameVideo=1"
                        )
                        attempt = 0
                        continue
                    }
                }
                attempt++
                // vc88: 403, 404 and 410 are one case — the signed link
                // ran out. Ask for a new one and keep the bytes already
                // downloaded, instead of ending the row with a message
                // about a missing file.
                if (e is UrlRefreshMidway) {
                    val cur = find(id)
                    if (cur != null && attempt <= 5) {
                        update(id) {
                            it.status = DownloadStatus.QUEUED
                            it.error = tr("تجديد الرابط والاستمرار من نفس الموضع…")
                            it.speedBytesPerSec = 0L
                        }
                        delay(500L)
                        val refreshed = runCatching {
                            refreshGoogleVideoUrl(id, clientFor(cur), attempt)
                        }.getOrDefault(false)
                        if (refreshed) {
                            update(id) { it.status = DownloadStatus.DOWNLOADING }
                            continue
                        }
                    }
                }
                if (e is LinkExpired) {
                    val serviceItem = find(id)
                    // vc109 (staged): the service proxies AUDIO only — a
                    // full video through it costs minutes and double the
                    // traffic for nothing. The audio track (3-4 MB) is the
                    // piece the VPN case needs, and it is proxied at the
                    // mux step (downloadCompanionAudio). The video is never
                    // proxied; a link that cannot be refreshed ends the row
                    // with the fact instead.
                    if (serviceItem != null &&
                        serviceItem.url.contains("/yt/stream")
                    ) {
                        runCatching {
                            Diagnostics.trace(
                                "yt-path",
                                "no-video-proxy id=" + id.takeLast(6)
                            )
                        }
                    }
                    val failed = find(id)
                    val pageUrl = (
                        failed?.sourceUrl?.takeIf { it.isNotBlank() } ?: failed?.url
                        ).orEmpty()
                    val youTube = youTubeVideoId(pageUrl) != null ||
                        isGoogleVideoUrl(failed?.url.orEmpty())
                    if (youTube && attempt <= 3) {
                        // vc96: a dead link is the one case that must
                        // throw the cached extraction away.
                        runCatching {
                            youTubeVideoId(
                                failed?.sourceUrl.orEmpty(), failed?.url.orEmpty()
                            )?.let { dropYouTubeFormatCache(it) }
                        }
                        runCatching {
                            Diagnostics.trace(
                                "link-expired",
                                "code=" + e.code + " attempt=" + attempt +
                                    " landed=" + (failed?.downloadedBytes ?: 0L)
                            )
                        }
                        update(id) {
                            it.status = DownloadStatus.QUEUED
                            it.error = tr("انتهى الرابط — جاري التجديد")
                            it.speedBytesPerSec = 0L
                        }
                        delay(1000L * attempt)
                        val refreshed = failed != null &&
                            runCatching {
                                refreshGoogleVideoUrl(id, clientFor(failed), attempt)
                            }.getOrDefault(false)
                        if (refreshed) {
                            update(id) { it.status = DownloadStatus.DOWNLOADING }
                            continue
                        }
                    }
                    if (failed?.url?.contains("/yt/stream") == true) {
                        // vc109 (staged): a proxied stream whose link ran out
                        // is not "no links" — say what actually happened.
                        throw NonRetryableDownload(
                            tr("انتهى رابط الوسيط")
                        )
                    }
                    if (youTube) {
                        // The ladder has nothing left to try: say the fact,
                        // with no advice and no half-downloaded file.
                        throw NonRetryableDownload(
                            tr("يوتيوب ما رجّع روابط لهالفيديو")
                        )
                    }
                }
                // vc109 (staged): a fault on our own service is temporary.
                // Two retries with backoff, then a message that names the
                // service instead of blaming TikTok.
                if (e is ServiceUnavailable && pauseFlags[id] != true) {
                    val svcTries = serviceTries.merge(id, 1L, Long::plus) ?: 1L
                    if (svcTries <= SERVICE_MAX_ATTEMPTS) {
                        runCatching {
                            Diagnostics.trace(
                                "svc-retry",
                                "n=" + svcTries + "/" + SERVICE_MAX_ATTEMPTS +
                                    " id=" + id.takeLast(6) +
                                    " url=" + cleanUrlHash(
                                        find(id)?.url.orEmpty()
                                    )
                            )
                        }
                        update(id) {
                            it.retryCount = svcTries.toInt()
                            it.status = DownloadStatus.QUEUED
                            it.error = tr("خدمة الوسيط رجعت خطأ مؤقت") +
                                " " + svcTries + "/" + SERVICE_MAX_ATTEMPTS
                            it.speedBytesPerSec = 0L
                        }
                        delay(minOf(20000L, 2000L shl (svcTries.toInt() - 1)))
                        if (isStale() || pauseFlags[id] == true) return
                        update(id) { it.status = DownloadStatus.DOWNLOADING }
                        continue
                    }
                    throw NonRetryableDownload(
                        tr("خدمة الوسيط رجعت خطأ مؤقت")
                    )
                }
                // vc107: a VPN that drops DNS is a network problem, not a
                // dead link. Name it, retry with backoff, and only park the
                // row after the cap with a message that says what it was —
                // instead of leaving it at 0% on the raw exception text.
                val dnsFailure = e is java.net.UnknownHostException ||
                    (e.message ?: "").contains("Unable to resolve host", true)
                if (dnsFailure && pauseFlags[id] != true &&
                    e !is NonRetryableDownload
                ) {
                    if (attempt <= DNS_MAX_ATTEMPTS) {
                        runCatching {
                            Diagnostics.trace(
                                "dl-dns",
                                "n=" + attempt + "/" + DNS_MAX_ATTEMPTS +
                                    " host=" + SecurityPolicy.hostOf(
                                        find(id)?.url.orEmpty()
                                    )
                            )
                        }
                        update(id) {
                            it.retryCount = attempt
                            it.status = DownloadStatus.QUEUED
                            it.error = tr("مشكلة شبكة — تعذّر الوصول للخادم (DNS)") +
                                " " + attempt + "/" + DNS_MAX_ATTEMPTS
                            it.speedBytesPerSec = 0L
                        }
                        delay(minOf(30000L, 2000L shl (attempt - 1)))
                        if (isStale() || pauseFlags[id] == true) return
                        update(id) { it.status = DownloadStatus.DOWNLOADING }
                        continue
                    }
                    update(id) {
                        it.retryCount = attempt
                        it.status = DownloadStatus.PAUSED
                        it.error = tr(
                            "مشكلة شبكة — تعذّر الوصول للخادم (DNS). أوقفنا المحاولة مؤقتاً"
                        )
                        it.speedBytesPerSec = 0L
                    }
                    tracePause(id, "dns")
                    return
                }
                // vc86: a dropped socket is not a reason to stop. Five
                // automatic tries from the same byte with a growing
                // wait, then the row pauses with the reason on it.
                val transientNet = e is java.net.SocketException ||
                    e is java.net.SocketTimeoutException ||
                    e is java.io.EOFException ||
                    (e is java.io.IOException &&
                        e !is java.io.FileNotFoundException)
                if (transientNet && pauseFlags[id] != true &&
                    e !is NonRetryableDownload
                ) {
                    val landed = find(id)?.downloadedBytes ?: 0L
                    if (attempt <= RESET_MAX_ATTEMPTS) {
                        runCatching {
                            Diagnostics.trace(
                                "reset-retry",
                                "n=" + attempt + "/" + RESET_MAX_ATTEMPTS +
                                    " at=" + landed
                            )
                        }
                        update(id) {
                            it.retryCount = attempt
                            it.status = DownloadStatus.QUEUED
                            it.error = "انقطاع الاتصال — إعادة المحاولة " +
                                attempt + "/" + RESET_MAX_ATTEMPTS
                            it.speedBytesPerSec = 0L
                        }
                        delay(minOf(16000L, 1000L shl (attempt - 1)))
                        if (isStale() || pauseFlags[id] == true) return
                        update(id) { it.status = DownloadStatus.DOWNLOADING }
                        continue
                    }
                    update(id) {
                        it.retryCount = attempt
                        it.status = DownloadStatus.PAUSED
                        it.error = e.message ?: e.javaClass.simpleName
                        it.speedBytesPerSec = 0L
                    }
                    tracePause(id, e.message ?: e.javaClass.simpleName)
                    return
                }
                val current = find(id) ?: return
                val retryAllowed = when (current.autoRetryMode) {
                    1 -> true; 0 -> false; else -> _settings.value.autoRetry
                }
                val canRetry = e is Exception && retryAllowed &&
                    attempt <= _settings.value.maxRetries &&
                    pauseFlags[id] != true && e !is NonRetryableDownload
                val pausedByUser = pauseFlags[id] == true
                update(id) {
                    it.retryCount = attempt
                    // An error racing a user pause (in-flight segment
                    // answering 403/socket reset after pause) is not a
                    // failure: PAUSED with no error, resume continues
                    // from the saved offsets as before.
                    it.error = if (pausedByUser) "" else e.message ?: e.javaClass.simpleName
                    it.speedBytesPerSec = 0L
                    it.status = statusAfterRunError(pausedByUser, it.status, canRetry)
                }
                if (!canRetry) return
                delay(_settings.value.retryDelaySeconds.coerceIn(1, 3600) * 1000L)
                if (isStale() || pauseFlags[id] == true) return
                update(id) { it.status = DownloadStatus.DOWNLOADING }
            } finally {
                runCatching { persist() }
                runCatching { stopServiceIfIdle() }
            }
        }
    }

    private suspend fun downloadTorrent(id: String) {
        val item = find(id) ?: return
        // vc73: stall watchdog state for this run.
        var torrentWatchLastBytes = item.downloadedBytes
        var torrentWatchLastAt = System.currentTimeMillis()
        TorrentManager.download(
            item = item,
            settings = _settings.value,
            saveDirectory = stagingFile(item).parentFile
                ?: PublicDownloads.stagingDirectory(
                    appContext, item.saveFolder, "تورنت"
                ),
            isPaused = { pauseFlags[id] == true }
        ) { snapshot ->
            // vc73: a torrent with no peers never finishes and used to
            // sit in DOWNLOADING forever ("stalled after 3 resumes
            // rate=0 peers=0 seeds=0"). After eight minutes without a
            // single new byte the item is paused with a clear reason,
            // and the normal resume button continues it.
            run {
                val now = System.currentTimeMillis()
                if (snapshot.downloadedBytes > torrentWatchLastBytes) {
                    torrentWatchLastBytes = snapshot.downloadedBytes
                    torrentWatchLastAt = now
                } else if (torrentWatchLastAt == 0L) {
                    torrentWatchLastAt = now
                } else if (now - torrentWatchLastAt > 8 * 60_000L &&
                    snapshot.peers <= 0 && snapshot.downloadSpeedBps <= 0L
                ) {
                    Diagnostics.trace(
                        "torrent",
                        "stalled id=" + id.takeLast(6) +
                            " done=" + snapshot.downloadedBytes +
                            " peers=" + snapshot.peers +
                            " seeds=" + snapshot.seeds +
                            " waitedMs=" + (now - torrentWatchLastAt)
                    )
                    // vc74: say it in the UI, never stop the task. The
                    // download keeps looking for peers; only the label
                    // changes, and it clears as soon as bytes arrive.
                    torrentWatchLastAt = now
                    update(id) {
                        if (it.status == DownloadStatus.DOWNLOADING) {
                            it.error = tr(
                                "بانتظار مصادر — لا أقران منذ 8 دقائق (التنزيل مستمر)"
                            )
                        }
                    }
                }
            }
            val dataLimit = _settings.value.dataLimitMb * 1024L * 1024L
            if (dataLimit > 0L && snapshot.downloadedBytes > dataLimit) {
                find(id)?.let { TorrentManager.pause(it) }
                throw NonRetryableDownload(tr("وصل التنزيل إلى حد استخدام البيانات في الإعدادات"))
            }
            update(id, persist = true) {
                if (snapshot.name.isNotBlank()) {
                    it.fileName = FileTypes.sanitize(snapshot.name)
                    if (!it.hiddenInVault && it.mediaUris.isEmpty()) {
                        it.localPath = File(
                            destinationDirectory(
                                false, it.saveFolder, it.fileName, "تورنت"
                            ), it.fileName
                        ).absolutePath
                    }
                }
                // Never overwrite a real hash with jlibtorrent's
                // all-zero placeholder: that poisons the item.
                if (TorrentManager.isValidInfoHash(snapshot.infoHash)) {
                    it.torrentInfoHash = snapshot.infoHash
                }
                if (snapshot.totalBytes > 0L) it.totalBytes = snapshot.totalBytes
                it.downloadedBytes = snapshot.downloadedBytes
                it.speedBytesPerSec = snapshot.downloadSpeedBps
                it.torrentUploadSpeedBps = snapshot.uploadSpeedBps
                it.torrentPeers = snapshot.peers
                it.torrentSeeds = snapshot.seeds
                it.supportsRange = true
                it.category = "تورنت"
                if (snapshot.files.isNotEmpty()) {
                    it.torrentFiles = snapshot.files.toMutableList()
                    it.torrentFileSizes = snapshot.fileSizes.toMutableList()
                    if (it.torrentSelectedFiles.isEmpty()) {
                        it.torrentSelectedFiles = snapshot.files.indices.toMutableList()
                    }
                }
                // Never trust a torrent-supplied path outside the
                // staging/vault roots. Snapshot path is staging only;
                // localPath remains the intended public destination
                // until publishCompleted swaps in the MediaStore copy.
                if (snapshot.localPath.isNotBlank()) {
                    val candidate = File(snapshot.localPath)
                    val stagingRoot = PublicDownloads.stagingRoot(
                        appContext, it.saveFolder
                    )
                    if (SecurityPolicy.isPathInside(candidate, stagingRoot) ||
                        SecurityPolicy.isPathInside(candidate, vaultDirectory())
                    ) {
                        it.stagingPath = snapshot.localPath
                        if (it.hiddenInVault) it.localPath = snapshot.localPath
                    }
                }
            }
            Notifications.progress(appContext, find(id))
        }
    }

    /**
     * Minimal original FTP/FTPS client: passive binary mode, REST resume,
     * AUTH TLS + PBSZ/PROT P for ftps://. Credentials come from the URL
     * user-info or the item's Basic Auth fields; anonymous otherwise.
     */
    private suspend fun downloadFtp(id: String) {
        val item = find(id) ?: return
        val uri = URI(item.url)
        val secure = item.url.startsWith("ftps://", true)
        val host = uri.host ?: throw IllegalStateException(tr("رابط FTP غير صالح"))
        val port = if (uri.port > 0) uri.port else if (secure) 990 else 21
        val remotePath = uri.path?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException(tr("رابط FTP لا يحتوي مسار ملف"))
        val userInfo = uri.userInfo.orEmpty()
        val username = item.username.ifBlank {
            userInfo.substringBefore(':').ifBlank { "anonymous" }
        }
        val password = item.password.ifBlank {
            userInfo.substringAfter(':', "").ifBlank { "trism@jaafarai.cv" }
        }
        val part = partFile(item)
        part.parentFile?.mkdirs()
        var existing = if (part.isFile) part.length() else 0L

        fun readReply(reader: java.io.BufferedReader): Pair<Int, String> {
            var line = reader.readLine() ?: throw IllegalStateException(tr("انقطع اتصال FTP"))
            val code = line.take(3).toIntOrNull() ?: 0
            val text = StringBuilder(line)
            if (line.length > 3 && line[3] == '-') {
                while (true) {
                    line = reader.readLine() ?: break
                    text.append('\n').append(line)
                    if (line.length >= 4 && line.take(3).toIntOrNull() == code && line[3] == ' ') break
                }
            }
            return code to text.toString()
        }

        var control: java.net.Socket? = null
        try {
            control = if (secure && port == 990) {
                javax.net.ssl.SSLSocketFactory.getDefault().createSocket(host, port)
            } else {
                java.net.Socket(host, port)
            }
            control.soTimeout = 60_000
            var reader = control.getInputStream().bufferedReader(Charsets.UTF_8)
            var writer = control.getOutputStream().bufferedWriter(Charsets.UTF_8)
            fun command(text: String): Pair<Int, String> {
                if (text.any { Character.isISOControl(it) }) {
                    throw IllegalArgumentException(tr("رابط FTP غير صالح"))
                }
                writer.write(text + "\r\n"); writer.flush()
                return readReply(reader)
            }
            readReply(reader) // greeting
            if (secure && port != 990) {
                val auth = command("AUTH TLS")
                if (auth.first !in 200..299) {
                    throw IllegalStateException(tr("خادم FTPS رفض AUTH TLS: ${auth.second}"))
                }
                val ssl = (javax.net.ssl.SSLSocketFactory.getDefault() as javax.net.ssl.SSLSocketFactory)
                    .createSocket(control, host, port, true) as javax.net.ssl.SSLSocket
                ssl.startHandshake()
                control = ssl
                reader = ssl.getInputStream().bufferedReader(Charsets.UTF_8)
                writer = ssl.getOutputStream().bufferedWriter(Charsets.UTF_8)
                command("PBSZ 0")
                command("PROT P")
            }
            var reply = command("USER $username")
            if (reply.first == 331) reply = command("PASS $password")
            if (reply.first !in 200..299) {
                throw IllegalStateException(tr("فشل تسجيل الدخول إلى FTP: ${reply.second}"))
            }
            command("TYPE I")
            val sizeReply = command("SIZE $remotePath")
            val total = if (sizeReply.first == 213) {
                Regex("(?m)^213\\s+(\\d+)\\s*$").findAll(sizeReply.second)
                    .lastOrNull()?.groupValues?.get(1)?.toLongOrNull() ?: -1L
            } else -1L
            if (total > 0L) update(id) { it.totalBytes = total; it.supportsRange = true }
            if (existing > 0L && total > 0L && existing >= total) {
                update(id) { it.downloadedBytes = existing }
                runCatching { command("QUIT") }
                return
            }
            val epsv = command("EPSV")
            val dataSocket: java.net.Socket = if (epsv.first == 229) {
                val dataPort = Regex("""\(\|\|\|(\d+)\|\)""").find(epsv.second)
                    ?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: throw IllegalStateException(tr("تعذر فتح اتصال بيانات FTP"))
                if (secure) {
                    javax.net.ssl.SSLSocketFactory.getDefault().createSocket(host, dataPort)
                } else java.net.Socket(host, dataPort)
            } else {
                val pasv = command("PASV")
                if (pasv.first != 227) {
                    throw IllegalStateException(tr("خادم FTP رفض الوضع السلبي: ${pasv.second}"))
                }
                val numbers = Regex("""(\d+),(\d+),(\d+),(\d+),(\d+),(\d+)""")
                    .find(pasv.second)?.groupValues
                    ?: throw IllegalStateException(tr("رد PASV غير صالح من خادم FTP"))
                val dataHost = (1..4).joinToString(".") { numbers[it] }
                val dataPort = numbers[5].toInt() * 256 + numbers[6].toInt()
                if (secure) {
                    javax.net.ssl.SSLSocketFactory.getDefault().createSocket(dataHost, dataPort)
                } else java.net.Socket(dataHost, dataPort)
            }
            dataSocket.soTimeout = 60_000
            if (existing > 0L) {
                val rest = command("REST $existing")
                if (rest.first !in 300..399) {
                    if (!_settings.value.restartNonResumable) {
                        dataSocket.close()
                        throw NonRetryableDownload(
                            tr("خادم FTP لا يدعم الاستئناف من الموضع الحالي")
                        )
                    }
                    existing = 0L
                    part.delete()
                }
            }
            val retr = command("RETR $remotePath")
            if (retr.first !in 100..299) {
                dataSocket.close()
                throw IllegalStateException(tr("رفض خادم FTP تنزيل الملف: ${retr.second}"))
            }
            var downloaded = existing
            var sessionBytes = 0L
            val startedAt = System.currentTimeMillis()
            var lastPersist = System.currentTimeMillis()
            RandomAccessFile(part, "rw").use { raf ->
                if (existing == 0L) raf.setLength(0L)
                raf.seek(existing)
                dataSocket.getInputStream().use { input ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        if (pauseFlags[id] == true) throw CancellationException("paused")
                        val read = input.read(buffer)
                        if (read <= 0) break
                        raf.write(buffer, 0, read)
                        downloaded += read
                        sessionBytes += read
                        throttle(id, read, startedAt, sessionBytes)
                        val now = System.currentTimeMillis()
                        if (now - lastPersist > 700) {
                            lastPersist = now
                            val snapshot = downloaded
                            update(id, persist = true) {
                                it.downloadedBytes = snapshot
                                it.segmentProgress = mutableListOf(snapshot)
                                it.speedBytesPerSec = estimateSpeed(snapshot)
                            }
                            Notifications.progress(appContext, find(id))
                        }
                    }
                }
            }
            runCatching { dataSocket.close() }
            val doneReply = runCatching { readReply(reader) }.getOrNull()
            if (doneReply != null && doneReply.first !in 200..299 && total > 0L && downloaded < total) {
                throw IllegalStateException(tr("انقطع تنزيل FTP قبل الاكتمال: ${doneReply.second}"))
            }
            if (total > 0L && downloaded < total) {
                throw IllegalStateException(tr("انقطع تنزيل FTP قبل الاكتمال ($downloaded/$total بايت)"))
            }
            update(id) {
                it.downloadedBytes = downloaded
                if (it.totalBytes <= 0L) it.totalBytes = downloaded
                it.segmentProgress = mutableListOf(downloaded)
            }
            runCatching { command("QUIT") }
        } finally {
            runCatching { control?.close() }
        }
    }

    private suspend fun downloadHttp(id: String) {
        val perfStart = Perf.now()
        val before = find(id)?.downloadedBytes ?: 0L
        try {
            downloadHttpInner(id)
        } finally {
            val after = find(id)
            val bytes = ((after?.downloadedBytes ?: 0L) - before).coerceAtLeast(0L)
            Perf.line(
                "download", perfStart,
                Perf.rate(bytes, perfStart) + " " + Perf.httpSummary()
            )
        }
    }

    private suspend fun downloadHttpInner(id: String) {
        val item = find(id) ?: return
        val client = clientFor(item)
        // vc73: the YouTube proxy only ever serves YouTube. A Facebook
        // video that ended up on yt.jaafarai.cv answered 502 / DNS
        // failures and burned retries; fail once, clearly, instead.
        if (isYouTubeProxyUrl(item.url) &&
            youTubeVideoId(item.sourceUrl, item.url) == null
        ) {
            Diagnostics.trace(
                "dl-all",
                "proxy-blocked id=" + id.takeLast(6) +
                    " src=" + cleanUrlHash(item.sourceUrl)
            )
            throw NonRetryableDownload(
                tr("هذا رابط بروكسي يوتيوب ولا يصلح لفيديو فيسبوك — أعد المشاركة من التطبيق لاستخراج الرابط الأصلي")
            )
        }
        // 1.0.22: proxy stream URLs bypass the googlevideo 403 shape
        // ladder entirely — normal resumable HTTP (Range resume).
        if (isYouTubeProxyUrl(item.url)) {
            downloadYouTubeProxy(id, client)
            return
        }
        if (isGoogleVideoUrl(item.url)) {
            downloadGoogleVideo(id, client)
            return
        }
        if (isTikTokCdnUrl(item.url) || isTikTokPageUrl(item.sourceUrl)) {
            downloadTikTok(id, client)
            return
        }
        if (item.muxAudioUrl.isNotBlank() &&
            runCatching { tryCompleteFromDisk(id) }.getOrDefault(false)
        ) return
        val probe = probe(client, item)
        // vc84: with nothing on disk a different size is a different
        // rendition of the same request, not mixed bytes: adopt the new
        // link and its size. Only a partial download keeps the refusal.
        val expectedVideo = expectedVideoBytes(item)
        val nothingLanded = nothingLandedOnDisk(
            item.downloadedBytes,
            runCatching { stagingFile(item).let { if (it.isFile) it.length() else 0L } }.getOrDefault(0L),
            runCatching { partFile(item).let { if (it.isFile) it.length() else 0L } }.getOrDefault(0L)
        )
        if (nothingLanded && probe.totalBytes > 0L &&
            probe.totalBytes != expectedVideo
        ) {
            Diagnostics.trace(
                "dl-all",
                "fresh-size id=" + id.takeLast(6) +
                    " old=" + expectedVideo + " new=" + probe.totalBytes
            )
            update(id, persist = true) {
                it.totalBytes = probe.totalBytes
                it.downloadedBytes = 0L
            }
        } else if (item.downloadedBytes > 0 && expectedVideo > 0 && probe.totalBytes > 0 &&
            probe.totalBytes != expectedVideo) {
            // A refreshed link for the same file has the same size. A
            // different size means a different file: refuse and keep the
            // partial instead of mixing bytes or restarting silently.
            throw NonRetryableDownload(
                tr("حجم الرابط الجديد مختلف عن الملف الأصلي، فلم يُستبدل حتى لا يختلط التنزيل أو يعيد من الصفر. الصق رابط نفس الملف."))
        }
        update(id) {
            it.totalBytes = probe.totalBytes
            it.supportsRange = probe.supportsRange
            it.etag = probe.etag
            it.lastModified = probe.lastModified
            if (it.fileName.isBlank()) it.fileName = probe.fileName
            if (_settings.value.autoCategorize) it.category = FileTypes.categoryFor(it.fileName)
            if (it.localPath.isBlank()) it.localPath = destinationFile(it).absolutePath
        }
        val current = find(id) ?: return
        if (runCatching { tryCompleteFromDisk(id) }.getOrDefault(false)) return
        val part = partFile(current)
        part.parentFile?.mkdirs()

        // Signed CDN links (googlevideo / fbcdn / cdninstagram) reject
        // parallel Range windows with HTTP 403; one connection with the
        // browser's UA/Referer/cookies is what the player itself uses.
        // Advanced method off (explicit per-download choice) means a
        // single stream; on/inherit keeps parallel Range segments.
        if (probe.totalBytes <= 0 || !probe.supportsRange || current.connections <= 1 ||
            current.advancedMethodMode == 0 || isSignedCdnUrl(current.url)
        ) {
            runRangeRestartOnce { downloadSingle(id, client, part) }
            return
        }

        val connections = min(current.connections.coerceIn(1, 32), max(1, (probe.totalBytes / (1024 * 1024)).toInt()))
        val ranges = buildRanges(probe.totalBytes, connections)
        val existingProgress = current.segmentProgress
        val progress = MutableList(ranges.size) { index ->
            val saved = existingProgress.getOrNull(index) ?: 0L
            saved.coerceIn(0L, ranges[index].second - ranges[index].first + 1)
        }
        if (!part.exists() || part.length() != probe.totalBytes) {
            // If the partial file disappeared or changed size, saved offsets are not trustworthy.
            progress.replaceAll { 0L }
            RandomAccessFile(part, "rw").use { it.setLength(probe.totalBytes) }
        }
        update(id) {
            it.segmentProgress = progress.toMutableList()
            it.downloadedBytes = progress.sum()
        }

        try {
            coroutineScope {
                ranges.mapIndexed { index, range ->
                    async(Dispatchers.IO) {
                        downloadSegment(id, client, part, index, range.first, range.second, progress)
                    }
                }.awaitAll()
            }
        } catch (e: RangeRestartException) {
            runCatching { part.delete() }
            update(id, persist = true) {
                it.downloadedBytes = 0L
                it.segmentProgress = mutableListOf()
            }
            runRangeRestartOnce { downloadSingle(id, client, part) }
            return
        }
        val finished = find(id) ?: return
        if (finished.downloadedBytes < probe.totalBytes) {
            throw IllegalStateException(tr("لم تكتمل كل الأجزاء (${finished.downloadedBytes}/${probe.totalBytes})"))
        }
    }


    /**
     * 1.0.23: parallel Range segments for a fresh proxy download,
     * reusing buildRanges/downloadSegment. Eligibility is strict:
     * total > 2 MB, probe confirmed Range (206), user connections
     * > 1 and advanced method not explicitly off. Cap 4 connections.
     * A valid segmented partial (offsets saved, file preallocated to
     * total) resumes with its own segment count. Any other existing
     * partial — segmentProgress empty/single with bytes on disk —
     * is a single-stream prefix and stays single-stream, so the two
     * layouts never mix in one file. If the proxy rejects segment
     * requests before any byte lands, fall back to single-stream on
     * the same item instead of failing the download.
     */
    private suspend fun downloadYouTubeProxyBody(
        id: String,
        client: OkHttpClient,
        part: File,
        probe: Probe
    ) {
        val current = find(id) ?: return
        val total = probe.totalBytes
        val partLength = if (part.exists()) part.length() else 0L
        val savedProgress = current.segmentProgress
        val segmentedResume = savedProgress.size > 1 &&
            total > 0L && partLength == total
        val freshStart = partLength == 0L &&
            savedProgress.all { it == 0L }
        val invalidSegmented = savedProgress.size > 1 && !segmentedResume
        val eligible = total > 2L * 1024L * 1024L && probe.supportsRange &&
            current.connections > 1 && current.advancedMethodMode != 0 &&
            (segmentedResume || freshStart || invalidSegmented)
        if (!eligible) {
            if (savedProgress.size > 1) {
                // Untrustworthy segmented state that cannot resume
                // as segments: never single-stream-append over a
                // preallocated file with holes. Reset, then single.
                runCatching { part.delete() }
                update(id, persist = true) {
                    it.downloadedBytes = 0L
                    it.segmentProgress = mutableListOf()
                }
            }
            runRangeRestartOnce { downloadSingle(id, client, part) }
            return
        }
        val connections = if (segmentedResume) {
            savedProgress.size
        } else {
            min(
                current.connections.coerceIn(1, 4),
                max(1, (total / (1024L * 1024L)).toInt())
            )
        }
        if (connections <= 1) {
            runRangeRestartOnce { downloadSingle(id, client, part) }
            return
        }
        val ranges = buildRanges(total, connections)
        val progress = MutableList(ranges.size) { index ->
            if (segmentedResume) {
                (savedProgress.getOrNull(index) ?: 0L).coerceIn(
                    0L, ranges[index].second - ranges[index].first + 1
                )
            } else 0L
        }
        if (!segmentedResume) {
            // Fresh (or untrustworthy segmented state): preallocate
            // exactly total; offsets start at zero.
            RandomAccessFile(part, "rw").use { it.setLength(total) }
        }
        update(id, persist = true) {
            it.segmentProgress = progress.toMutableList()
            it.downloadedBytes = progress.sum()
        }
        try {
            coroutineScope {
                ranges.mapIndexed { index, range ->
                    async(Dispatchers.IO) {
                        downloadSegment(
                            id, client, part, index,
                            range.first, range.second, progress
                        )
                    }
                }.awaitAll()
            }
        } catch (e: RangeRestartException) {
            // A stale segmented partial must never be reused as a
            // preallocated file for a different rendition.
            runCatching { part.delete() }
            update(id, persist = true) {
                it.downloadedBytes = 0L
                it.segmentProgress = mutableListOf()
            }
            runRangeRestartOnce { downloadSingle(id, client, part) }
            return
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Network drop: stay retryable; resume continues the
            // segments (or the outer proxy-dead fallback decides
            // when nothing landed). Never restart as single-stream
            // over a preallocated file.
            throw e
        } catch (e: Exception) {
            val landed = synchronized(progress) { progress.sum() }
            if (landed > 0L || segmentedResume) throw e
            // Proxy rejected the segment shape (e.g. answered 200 to
            // a Range request) before any byte landed: reset the
            // preallocation and take the proven single stream.
            runCatching { part.delete() }
            update(id, persist = true) {
                it.downloadedBytes = 0L
                it.segmentProgress = mutableListOf()
            }
            runRangeRestartOnce { downloadSingle(id, client, part) }
            return
        }
        val finished = synchronized(progress) { progress.sum() }
        update(id, persist = true) {
            it.segmentProgress = synchronized(progress) {
                progress.toMutableList()
            }
            it.downloadedBytes = finished
        }
        if (finished < total) {
            throw IllegalStateException(
                tr("لم تكتمل كل الأجزاء ($finished/$total)")
            )
        }
    }

    /**
     * 1.0.22 proxy path, 1.0.23 parallel: the proxy /stream is
     * ordinary resumable HTTP — never the googlevideo shape ladder.
     * A fresh file over 2 MB with confirmed Range support downloads
     * in up to 4 parallel Range segments (the single connection was
     * the slow path on Jaafar's phone); everything else keeps the
     * single-stream Range resume (downloadSingle sends
     * `Range: bytes=<landed>-` and appends on 206, restarts cleanly
     * on 200). An existing single-stream partial is NEVER converted
     * to segments mid-file — that would mix a contiguous prefix with
     * a preallocated sparse file and corrupt it. If the proxy itself
     * refuses (403/404/410/HTML stub) or is unreachable before any
     * byte landed, the SAME item falls back on-device: a fresh
     * Innertube/player googlevideo URL for the same itag is adopted
     * on this item (no alternate items are ever queued). A mid-file
     * network drop stays retryable on the proxy so resume continues
     * where it stopped instead of switching paths.
     */
    private suspend fun downloadYouTubeProxy(id: String, client: OkHttpClient) {
        try {
            val item = find(id) ?: return
            if (item.muxAudioUrl.isNotBlank() &&
                runCatching { tryCompleteFromDisk(id) }.getOrDefault(false)
            ) return
            val probe = probe(client, item)
            // A segmented partial is preallocated to full length:
            // its landed bytes are the segment offsets, not the file
            // length (which would read as "complete" with holes).
            val landedBefore = if (item.segmentProgress.size > 1) {
                item.segmentProgress.sum()
            } else {
                maxOf(item.downloadedBytes, runCatching {
                    val existingPart = partFile(item)
                    if (existingPart.exists()) existingPart.length() else 0L
                }.getOrDefault(0L))
            }
            val expectedVideo = expectedVideoBytes(item)
            if (landedBefore > 0 && expectedVideo > 0 &&
                probe.totalBytes > 0 && probe.totalBytes != expectedVideo) {
                throw NonRetryableDownload(
                    tr("حجم الرابط الجديد مختلف عن الملف الأصلي، فلم يُستبدل حتى لا يختلط التنزيل أو يعيد من الصفر. الصق رابط نفس الملف."))
            }
            update(id) {
                if (probe.totalBytes > 0) it.totalBytes = probe.totalBytes
                it.supportsRange = probe.supportsRange
                it.etag = probe.etag
                it.lastModified = probe.lastModified
                if (_settings.value.autoCategorize) {
                    it.category = FileTypes.categoryFor(it.fileName)
                }
                if (it.localPath.isBlank()) {
                    it.localPath = destinationFile(it).absolutePath
                }
            }
            val current = find(id) ?: return
            if (runCatching { tryCompleteFromDisk(id) }.getOrDefault(false)) return
            val part = partFile(current)
            part.parentFile?.mkdirs()
            downloadYouTubeProxyBody(id, client, part, probe)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (pauseFlags[id] == true) throw e
            val current = find(id) ?: throw e
            val segmented = current.segmentProgress.size > 1
            val landed = if (segmented) {
                current.segmentProgress.sum()
            } else {
                runCatching {
                    val part = partFile(current)
                    if (part.exists()) part.length() else 0L
                }.getOrDefault(0L)
            }
            val proxyDead = e is NonRetryableDownload ||
                (e is IOException && landed == 0L)
            if (!proxyDead) throw e
            if (segmented) {
                // The on-device ladder resumes by contiguous offset;
                // handing it a preallocated file with holes would
                // "complete" a corrupt file. Reset this item's
                // partial first — same item, fresh bytes.
                runCatching { partFile(current).delete() }
                update(id, persist = true) {
                    it.downloadedBytes = 0L
                    it.segmentProgress = mutableListOf()
                }
            }
            youTubeProxyFailed.add(id)
            // Fall back on-device (Innertube, then player page). The
            // proxy must not be re-adopted here or the two paths
            // would ping-pong; refreshGoogleVideoUrl(allowProxy=false).
            youTubeDiag[id] = "proxy failed, on-device fallback"
            if (!refreshGoogleVideoUrl(id, client, 0, allowProxy = false)) throw e
            val refreshed = find(id) ?: throw e
            if (isGoogleVideoUrl(refreshed.url)) {
                downloadGoogleVideo(id, client)
                return
            }
            throw e
        }
    }

    /**
     * YouTube googlevideo path. The old flow probed with a Range header,
     * then a plain GET whose body was thrown away, then downloaded —
     * fresh signed URLs answer that dance with an instant HTTP 403 at
     * 0%. The player instead asks for sequential byte windows with the
     * `range` query parameter and the page's UA/Referer/cookies, which
     * is exactly what happens here. On 403 (or an already-expired link)
     * a fresh signed URL for the same itag is re-extracted from the
     * source page and the download continues from the landed offset;
     * the dead URL is never retried as-is.
     */
    private suspend fun downloadGoogleVideo(id: String, client: OkHttpClient) {
        var refreshes = 0
        // Request shape: 0 = `range` query windows (player style),
        // 3 = same windows over HttpURLConnection (the transport
        // the listing deep-probe passed with on the phone),
        // 1 = one plain GET, 2 = Range-header windows. Captured
        // MWEB itag-18 URLs 403 on shape 0 from some edges while the
        // same URL serves shape 1/2, and vice versa for VR URLs, so
        // a 403 walks the shapes before the URL is declared dead.
        // كعبورة edit merged: player-captured URL starts with a
        // Range HEADER (shape 2, as the player session expects);
        // Innertube-minted URL starts with range QUERY (shape 0).
        // The ladder still walks every shape before refresh.
        fun shapeOrder(url: String): List<Int> =
            if (isInnertubeGoogleVideoUrl(url)) listOf(0, 3, 1, 2)
            else listOf(2, 0, 3, 1)
        var shapes = shapeOrder(find(id)?.url ?: "")
        var shapeIndex = 0
        var shape = shapes[0]
        // The captured URL is tried FIRST, exactly as the player
        // minted it. Pre-swapping it for an Innertube URL (the old
        // behaviour) destroyed the one working path whenever the
        // swapped URL was PO-gated on this egress: every shape and
        // refresh retried the dead swap and the captured original
        // was never attempted. Refresh happens only after a real 403.
        while (true) {
            val item = find(id) ?: return
            if (item.muxAudioUrl.isNotBlank() &&
                runCatching { tryCompleteFromDisk(id) }.getOrDefault(false)
            ) return
            // 1.0.22: a refresh may adopt the proxy stream URL; it
            // downloads as normal resumable HTTP, not via the shapes
            // below. If the proxy then dies, downloadYouTubeProxy
            // falls back on-device itself.
            if (isYouTubeProxyUrl(item.url)) {
                downloadYouTubeProxy(id, client)
                return
            }
            // vc86: a resume reuses the URL stored when the row was
            // created — by then the signed link is dead. Anything that
            // expires within the next two minutes is replaced first, so
            // the retry starts on a fresh link instead of a 403.
            val nowSec = System.currentTimeMillis() / 1000L
            val stale = isExpiredGoogleVideoUrl(item.url, nowSec + 180L)
            if (stale) {
                runCatching {
                    Diagnostics.trace(
                        "url-fresh",
                        "reason=stale id=" + id.takeLast(6) +
                            " expire=" + (mediaUrlParam(item.url, "expire") ?: "-") +
                            " now=" + nowSec +
                            " landed=" + item.downloadedBytes
                    )
                }
            }
            if (stale && refreshes < YT_MAX_ATTEMPTS) {
                if (!refreshGoogleVideoUrl(id, client, refreshes)) break
                refreshes++
                shapes = shapeOrder(find(id)?.url ?: "")
                shapeIndex = 0
                shape = shapes[0]
                continue
            }
            try {
                downloadGoogleVideoWindows(id, client, shape)
                if (refreshes > 0) {
                    runCatching {
                        Diagnostics.trace("yt-retry", "ok after=" + refreshes)
                    }
                }
                return
            } catch (e: GoogleVideoForbidden) {
                runCatching {
                    val now = System.currentTimeMillis() / 1000L
                    val u = find(id)?.url ?: item.url
                    val itag = mediaUrlParam(u, "itag") ?: "-"
                    val expire = mediaUrlParam(u, "expire")?.toLongOrNull()
                    val landed = max(
                        stagingFile(item).let { if (it.isFile) it.length() else 0L },
                        partFile(item).let { if (it.isFile) it.length() else 0L }
                    )
                    Diagnostics.trace(
                        "yt-403",
                        "role=" + (
                            if (itag == item.muxAudioItag && item.muxAudioItag.isNotBlank())
                                "audio" else "video"
                            ) +
                            " itag=" + itag +
                            " expire=" + (expire ?: -1L) +
                            " age=" + (if (expire != null) now - expire else -1L) +
                            " landed=" + landed +
                            " refreshes=" + refreshes +
                            " attempt=" + (refreshes + 1) + "/" + YT_MAX_ATTEMPTS +
                            " shape=" + shape +
                            " ip=" + publicIpHash() +
                            " url=" + u.hashCode().toUInt().toString(16)
                    )
                }
                if (shapeIndex < shapes.lastIndex) {
                    shapeIndex++
                    shape = shapes[shapeIndex]
                    continue
                }
                // vc85: a 403 here is often temporary — wait, then ask
                // for a brand new link instead of retrying the dead one.
                val before = find(id)?.url.orEmpty()
                if (refreshes >= YT_MAX_ATTEMPTS) {
                    val diag = youTubeDiag[id]
                        ?: if (youTubeVideoId(item.sourceUrl, item.url) == null)
                            "no source page" else "refresh failed"
                    throw NonRetryableDownload(
                        tr("HTTP 403: الخادم رفض رابط التحميل — غالباً انتهت صلاحية الرابط الموقّع. ") +
                            "(" + diag + ")"
                    )
                }
                runCatching {
                    update(id) {
                        it.error = "محاولة " + (refreshes + 2) + "/" + YT_MAX_ATTEMPTS + "…"
                    }
                }
                kotlinx.coroutines.delay(
                    minOf(8000L, 1000L shl minOf(refreshes, 3))
                )
                if (!refreshGoogleVideoUrl(id, client, refreshes)) {
                    val diag = youTubeDiag[id]
                        ?: if (youTubeVideoId(item.sourceUrl, item.url) == null)
                            "no source page" else "refresh failed"
                    throw NonRetryableDownload(
                        tr("HTTP 403: الخادم رفض رابط التحميل — غالباً انتهت صلاحية الرابط الموقّع. ") +
                            "(" + diag + ")"
                    )
                }
                refreshes++
                runCatching {
                    val after = find(id)?.url.orEmpty()
                    Diagnostics.trace(
                        "yt-403",
                        "refresh ok n=" + refreshes +
                            " changed=" + (if (after != before) 1 else 0) +
                            " ip=" + publicIpHash()
                    )
                }
                shapes = shapeOrder(find(id)?.url ?: "")
                shapeIndex = 0
                shape = shapes[0]
            }
        }
        throw httpFailure(403, "HTTP 403")
    }

    private class GoogleVideoForbidden : Exception("googlevideo 403")

    private suspend fun downloadGoogleVideoWindows(id: String, client: OkHttpClient, shape: Int = 0) {
        val item = find(id) ?: return
        val clen = mediaUrlParam(item.url, "clen")?.toLongOrNull() ?: -1L
        // A googlevideo URL advertising a few dozen bytes is an
        // error stub, not a video: treat it as forbidden so the
        // refresh ladder replaces it instead of "completing" a
        // 31-byte file.
        if (clen in 1 until 16 * 1024L) throw GoogleVideoForbidden()
        update(id) {
            if (clen > 0) it.totalBytes = clen
            it.supportsRange = true
            if (_settings.value.autoCategorize) it.category = FileTypes.categoryFor(it.fileName)
            if (it.localPath.isBlank()) it.localPath = destinationFile(it).absolutePath
        }
        val current = find(id) ?: return
        if (runCatching { tryCompleteFromDisk(id) }.getOrDefault(false)) return
        val part = partFile(current)
        part.parentFile?.mkdirs()
        // vc67: a fresh file over 4 MB downloads as N contiguous
        // chunks on several connections instead of one at ~28 KB/s.
        // Only the two range-window shapes qualify; any failure here
        // deletes the preallocation and falls through to the proven
        // single-stream window loop on the same URL.
        val partLength = if (part.isFile) part.length() else 0L
        // vc78: parallel windows are off. "404 لم يعد موجوداً" reports on
        // YouTube started after this path went in; the single stream is
        // the proven shape and comes back only once logs show the server
        // accepts the parallel requests.
        if (false && (shape == 0 || shape == 2) &&
            clen > 4L * 1024L * 1024L &&
            current.connections > 1 && current.speedLimitBps <= 0L &&
            partLength == 0L
        ) {
            val parallelOk = runCatching {
                downloadGoogleVideoParallel(id, client, shape, clen)
            }.isSuccess
            if (parallelOk) return
            runCatching { part.delete() }
            update(id, persist = true) {
                it.downloadedBytes = 0L
                it.segmentProgress = mutableListOf()
            }
            Diagnostics.trace("yt-parallel", "fallback single id=" + id.takeLast(6))
        }
        var offset = if (part.exists()) part.length() else 0L
        if (clen > 0 && offset > clen) { part.delete(); offset = 0L }
        update(id) { it.downloadedBytes = offset; it.segmentProgress = mutableListOf(offset) }
        // Bounded 1 MiB windows: several googlevideo clients
        // 403 larger/open-ended range requests while serving
        // bounded ones, and the player itself asks in windows.
        val window = 1024L * 1024
        RandomAccessFile(part, "rw").use { raf ->
            raf.seek(offset)
            while (clen <= 0 || offset < clen) {
                if (pauseFlags[id] == true) throw CancellationException("paused")
                // Plain GET (shape 1) takes the whole remainder in one
                // request; re-asking plain per window would append the
                // file to itself. Resuming (offset > 0) cannot go
                // plain, so it falls back to a Range header.
                val plain = shape == 1 && offset == 0L
                val end = when {
                    plain && clen > 0 -> clen - 1
                    clen > 0 -> min(offset + window - 1, clen - 1)
                    else -> offset + window - 1
                }
                val baseUrl = find(id)?.url ?: return
                val url = if (shape == 0 || shape == 3) googleVideoRangeUrl(baseUrl, offset, end)
                    else normalizeMediaUrl(baseUrl)
                val builder = requestBuilder(find(id) ?: return, url)
                // VR URLs: VR UA, never browser cookies. Captured
                // player URLs (MWEB/WEB): keep the exact WebView
                // session UA/cookies stored on the item — that is
                // what the player sent and what worked on
                // 2026-12-19; overriding with a synthetic UA and
                // stripping cookies 403s fresh captures at 0%.
                val gvClient = googleVideoClient(baseUrl)
                if (isInnertubeGoogleVideoUrl(baseUrl)) {
                    builder.header("User-Agent", youTubeUaForClient(gvClient))
                    builder.removeHeader("Cookie")
                } else if ((find(id)?.headers ?: "").lines()
                        .none { it.startsWith("User-Agent:", true) }
                ) {
                    builder.header("User-Agent", youTubeUaForClient(gvClient))
                }
                val src = find(id)?.sourceUrl ?: ""
                builder.header(
                    "Referer",
                    if (youTubeVideoId(src) != null) src
                    else if (gvClient == "MWEB") "https://m.youtube.com/"
                    else "https://www.youtube.com/"
                )
                builder.header("Origin", "https://www.youtube.com")
                if (!plain && shape != 0 && shape != 3) {
                    builder.header("Range", "bytes=" + offset + "-" + end)
                }
                val request = builder.build()
                var windowBytes = 0L
                var fullBody = false
                // Shape 3 mirrors the deep-probe transport exactly
                // (HttpURLConnection, range query, same headers):
                // on the phone the probe passed while the OkHttp
                // download 403'd, so transport is part of the ladder
                // before the URL is declared dead and refreshed.
                val shape3Conn = if (shape == 3) {
                    (java.net.URL(url).openConnection()
                        as java.net.HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        connectTimeout = 30000
                        readTimeout = 60000
                        for (name in request.headers.names()) {
                            setRequestProperty(name, request.header(name))
                        }
                    }
                } else null
                val responseCode = shape3Conn?.responseCode ?: -1
                runCatching {
                    Diagnostics.trace(
                        "yt-window",
                        "shape=" + shape + " from=" + offset + " to=" + end +
                            " expire=" + (mediaUrlParam(baseUrl, "expire") ?: "-") +
                            " clen=" + clen +
                            " itag=" + (mediaUrlParam(baseUrl, "itag") ?: "-") +
                            " status=" + responseCode +
                            " url=" + baseUrl.hashCode().toUInt().toString(16)
                    )
                }
                val okHttpResponse = if (shape3Conn == null) {
                    client.newCall(request).execute()
                } else null
                try {
                    val code = okHttpResponse?.code ?: responseCode
                    if (code in HTTP_COUNTED_CODES) Perf.http(code)
                    if (googleVideoStatusNeedsRefresh(code)) throw GoogleVideoForbidden()
                    if (shape == 2 && code == 200) {
                        // Server ignored the Range header: at offset 0
                        // this is the whole file; mid-file it would
                        // corrupt the partial, so try the next shape.
                        if (offset > 0) throw GoogleVideoForbidden()
                        fullBody = true
                    }
                    if (code !in 200..299 && code != 206) {
                        throw httpFailure(code, "HTTP $code")
                    }
                    rejectHtmlBody(
                        current,
                        okHttpResponse?.header("Content-Type")
                            ?: shape3Conn?.getHeaderField("Content-Type")
                    )
                    val bodyStream = okHttpResponse?.body?.byteStream()
                        ?: shape3Conn?.inputStream
                        ?: throw IllegalStateException(tr("استجابة فارغة من الخادم"))
                    val startedAt = System.currentTimeMillis()
                    var sessionBytes = 0L
                    var lastPersist = System.currentTimeMillis()
                    bodyStream.use { input ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            if (pauseFlags[id] == true) throw CancellationException("paused")
                            val read = input.read(buffer)
                            if (read <= 0) break
                            raf.write(buffer, 0, read)
                            offset += read
                            windowBytes += read
                            sessionBytes += read
                            throttle(id, read, startedAt, sessionBytes)
                            val now = System.currentTimeMillis()
                            if (now - lastPersist > 700) {
                                lastPersist = now
                                val snapshot = offset
                                update(id, persist = true) {
                                    it.downloadedBytes = snapshot
                                    it.segmentProgress = mutableListOf(snapshot)
                                    it.speedBytesPerSec = estimateSpeed(snapshot)
                                }
                                Notifications.progress(appContext, find(id))
                            }
                        }
                    }
                } finally {
                    okHttpResponse?.close()
                    shape3Conn?.disconnect()
                }
                update(id) {
                    it.downloadedBytes = offset
                    it.segmentProgress = mutableListOf(offset)
                }
                if (windowBytes == 0L) break
                if (fullBody) break
                if (clen <= 0 && windowBytes < window) break
            }
        }
        if (clen > 0 && offset < clen) {
            throw IllegalStateException(tr("انقطع التنزيل قبل الاكتمال ($offset/$clen بايت)"))
        }
        update(id) {
            it.downloadedBytes = offset
            it.segmentProgress = mutableListOf(offset)
            if (it.totalBytes <= 0) it.totalBytes = offset
        }
    }

    /**
     * vc67: googlevideo window requests are independent bounded
     * ranges, so a fresh file is split into contiguous chunks and each
     * worker loops its own 1 MiB windows with its own handle on the
     * preallocated .part. A fresh share tap used to crawl at ~28 KB/s
     * on one connection while the player itself runs several.
     */
    private suspend fun downloadGoogleVideoParallel(
        id: String,
        client: OkHttpClient,
        shape: Int,
        clen: Long
    ) {
        val item = find(id) ?: return
        val part = partFile(item)
        part.parentFile?.mkdirs()
        val wanted = item.connections.coerceIn(1, 8)
        val chunkCount = min(wanted, max(1, (clen / (2L * 1024L * 1024L)).toInt()))
        if (chunkCount <= 1) throw IllegalStateException("no parallel chunks")
        val chunk = clen / chunkCount
        val progress = MutableList(chunkCount) { 0L }
        RandomAccessFile(part, "rw").use { it.setLength(clen) }
        update(id, persist = true) {
            it.downloadedBytes = 0L
            it.segmentProgress = MutableList(chunkCount) { 0L }
        }
        Diagnostics.trace(
            "yt-parallel",
            "chunks=" + chunkCount + " clen=" + clen + " shape=" + shape
        )
        coroutineScope {
            (0 until chunkCount).map { index ->
                async(Dispatchers.IO) {
                    val start = index.toLong() * chunk
                    val endExclusive = if (index == chunkCount - 1) clen
                        else (index + 1).toLong() * chunk
                    googleVideoChunk(
                        id, client, shape, start, endExclusive, progress, index
                    )
                }
            }.awaitAll()
        }
        val landed = synchronized(progress) { progress.sum() }
        if (landed < clen) {
            throw IllegalStateException(
                tr("لم تكتمل كل الأجزاء ($landed/$clen)")
            )
        }
        update(id, persist = true) {
            it.downloadedBytes = clen
            it.totalBytes = clen
            it.segmentProgress = mutableListOf(clen)
        }
    }

    /** One contiguous chunk of a parallel googlevideo download. */
    private fun googleVideoChunk(
        id: String,
        client: OkHttpClient,
        shape: Int,
        start: Long,
        endExclusive: Long,
        progress: MutableList<Long>,
        index: Int
    ) {
        val item = find(id) ?: return
        val part = partFile(item)
        val window = 1024L * 1024
        var lastPersist = System.currentTimeMillis()
        RandomAccessFile(part, "rw").use { raf ->
            var offset = start
            while (offset < endExclusive) {
                if (pauseFlags[id] == true) throw CancellationException("paused")
                val current = find(id) ?: return
                val end = min(offset + window - 1, endExclusive - 1)
                val request = googleVideoWindowRequest(current, client, shape, offset, end)
                client.newCall(request).execute().use { response ->
                    val code = response.code
                    if (googleVideoStatusNeedsRefresh(code) || code == 416) throw GoogleVideoForbidden()
                    if (code !in 200..299 && code != 206) {
                        throw httpFailure(code, "HTTP $code")
                    }
                    // Shape 2 (Range header) answered 200: the server
                    // ignored the range, so this chunk would corrupt
                    // the file. Let the ladder take another shape.
                    if (shape == 2 && code == 200) throw GoogleVideoForbidden()
                    rejectHtmlBody(current, response.header("Content-Type"))
                    val body = response.body
                        ?: throw IllegalStateException(tr("استجابة فارغة من الخادم"))
                    var windowBytes = 0L
                    raf.seek(offset)
                    body.byteStream().use { input ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            if (pauseFlags[id] == true) {
                                throw CancellationException("paused")
                            }
                            val read = input.read(buffer)
                            if (read <= 0) break
                            raf.write(buffer, 0, read)
                            offset += read
                            windowBytes += read
                            val snapshot = synchronized(progress) {
                                progress[index] = progress[index] + read
                                progress.sum()
                            }
                            val now = System.currentTimeMillis()
                            if (now - lastPersist > 700) {
                                lastPersist = now
                                update(id, persist = true) {
                                    it.downloadedBytes = snapshot
                                    it.speedBytesPerSec = estimateSpeed(snapshot)
                                }
                                Notifications.progress(appContext, find(id))
                            }
                        }
                    }
                    if (windowBytes == 0L) {
                        throw IllegalStateException(tr("نافذة فارغة من الخادم"))
                    }
                }
            }
        }
    }

    /** A googlevideo window request in the given shape. */
    private fun googleVideoWindowRequest(
        item: DownloadItem,
        client: OkHttpClient,
        shape: Int,
        offset: Long,
        end: Long
    ): Request {
        val baseUrl = item.url
        val url = if (shape == 0) googleVideoRangeUrl(baseUrl, offset, end)
            else normalizeMediaUrl(baseUrl)
        val builder = requestBuilder(item, url)
        val gvClient = googleVideoClient(baseUrl)
        if (isInnertubeGoogleVideoUrl(baseUrl)) {
            builder.header("User-Agent", youTubeUaForClient(gvClient))
            builder.removeHeader("Cookie")
        } else if (item.headers.lines().none { it.startsWith("User-Agent:", true) }) {
            builder.header("User-Agent", youTubeUaForClient(gvClient))
        }
        val src = item.sourceUrl
        builder.header(
            "Referer",
            if (youTubeVideoId(src) != null) src
            else if (gvClient == "MWEB") "https://m.youtube.com/"
            else "https://www.youtube.com/"
        )
        builder.header("Origin", "https://www.youtube.com")
        if (shape == 2) {
            builder.header("Range", "bytes=" + offset + "-" + end)
        }
        return builder.build()
    }

    /**
     * Probe a candidate with the download stack itself (OkHttp,
     * 1 MiB range-query window, download headers). The listing
     * deep-probe uses HttpURLConnection and passed on the phone
     * while the OkHttp download answered 403, so a refreshed URL
     * is only adopted when OkHttp can actually read it (1.0.20).
     */
    private fun googleVideoOkHttpProbeOk(
        client: OkHttpClient,
        url: String,
        ua: String,
        videoId: String
    ): Boolean = runCatching {
        val clen = mediaUrlParam(url, "clen")?.toLongOrNull() ?: -1L
        val end = if (clen > 0) min(1024L * 1024 - 1, clen - 1)
            else 1024L * 1024 - 1
        val request = Request.Builder()
            .url(googleVideoRangeUrl(url, 0L, end))
            .header("User-Agent", ua)
            .header("Referer", "https://www.youtube.com/watch?v=" + videoId)
            .header("Origin", "https://www.youtube.com")
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
            .build()
        client.newCall(request).execute().use { response ->
            (response.code == 200 || response.code == 206) &&
                (response.body?.byteStream()?.read() ?: -1) >= 0
        }
    }.getOrDefault(false)

    /**
     * Ask YouTube's Innertube player endpoint for this video as an
     * ANDROID_VR client and adopt the matching itag's direct
     * URL. Uses the API key the watch page itself publishes; no
     * signatureCipher deciphering and no DRM bypass — only formats the
     * endpoint returns with a plain `url`.
     */
    private fun refreshViaInnertube(
        id: String,
        client: OkHttpClient,
        item: DownloadItem,
        videoId: String,
        itag: String,
        attempt: Int = 0
    ): Boolean {
        // Rotate the ladder on each refresh: re-minting from the
        // client whose URL just 403'd on this egress loops the
        // same failure (1.0.20). IOS_PRODUCER leads on odd attempts.
        val clientLadder = if (attempt % 2 == 1 &&
            YOUTUBE_INNERTUBE_CLIENTS.size > 1
        ) {
            listOf(
                YOUTUBE_INNERTUBE_CLIENTS[1],
                YOUTUBE_INNERTUBE_CLIENTS[0]
            ) + YOUTUBE_INNERTUBE_CLIENTS.drop(2)
        } else {
            YOUTUBE_INNERTUBE_CLIENTS
        }
        // Client ladder (VISIONOS -> IOS_PRODUCER -> ANDROID_VR last:
        // VR was leashed by YouTube and 403s mid-file). Verified live
        // 2026-12-21: VISIONOS answers LOGIN_REQUIRED with no
        // visitorData, but that response carries
        // responseContext.visitorData and retrying with it returns OK
        // + direct URLs that deep-probe clean; ANDROID_VR stays
        // LOGIN_REQUIRED even with it. So: pass 1 collects the token,
        // pass 2 retries the ladder with it. Every candidate is
        // deep-probed (start/middle/end) before adoption.
        val progressiveItags = setOf("18", "22", "37", "38", "43", "44", "45", "46")
        var visitorData: String? = null
        for (pass in 0..1) {
        for (innertube in clientLadder) {
            val payload = org.json.JSONObject().apply {
                put("videoId", videoId)
                put("context", org.json.JSONObject().put("client", org.json.JSONObject().apply {
                    put("clientName", innertube.name)
                    put("clientVersion", innertube.version)
                    put("hl", "en")
                    put("gl", "US")
                    put("userAgent", innertube.userAgent)
                    for ((k, v) in innertube.extra) put(k, v)
                    if (!visitorData.isNullOrBlank()) {
                        put("visitorData", visitorData)
                    }
                }))
                put("playbackContext", org.json.JSONObject().put(
                    "contentPlaybackContext",
                    org.json.JSONObject().put("html5Preference", "HTML5_PREF_WANTS")
                ))
                put("racyCheckOk", true)
                put("contentCheckOk", true)
            }
            val request = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .header("User-Agent", innertube.userAgent)
                .header("Content-Type", "application/json")
                .header("X-YouTube-Client-Name", innertube.id)
                .header("X-YouTube-Client-Version", innertube.version)
                .header("Origin", "https://www.youtube.com")
                .header("Referer", "https://www.youtube.com/watch?v=" + videoId)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            val body = runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) null else response.body?.string()
                }
            }.getOrNull() ?: continue
            val root = runCatching { org.json.JSONObject(body) }.getOrNull() ?: continue
            if (visitorData.isNullOrBlank()) {
                visitorData = youTubeResponseVisitorData(root)
            }
            val status = root.optJSONObject("playabilityStatus")?.optString("status") ?: ""
            if (status.isNotBlank() && status != "OK") {
                youTubeDiag[id] = innertube.name + ": " + status
                // Go straight to the visitorData pass: VISIONOS with
                // the token beats IOS_PRODUCER adaptive-only formats.
                if (pass == 0 && !visitorData.isNullOrBlank()) break
                continue
            }
            val streaming = root.optJSONObject("streamingData") ?: continue
            val formats = mutableListOf<org.json.JSONObject>()
            for (listKey in listOf("formats", "adaptiveFormats")) {
                val array = streaming.optJSONArray(listKey) ?: continue
                for (i in 0 until array.length()) {
                    array.optJSONObject(i)?.let { formats += it }
                }
            }
            val direct = formats.filter {
                val u = it.optString("url")
                u.startsWith("http") && !isExpiredGoogleVideoUrl(u)
            }
            val exact = direct.filter { it.optInt("itag", -1).toString() == itag }
            val candidates = when {
                exact.isNotEmpty() || item.downloadedBytes > 0L -> exact
                // A progressive (video+audio) item must never silently
                // become a video-only adaptive stream.
                itag in progressiveItags -> direct.filter {
                    it.optInt("itag", -1).toString() in progressiveItags
                }.ifEmpty {
                    // VISIONOS/IOS_PRODUCER carry no progressive itag;
                    // with nothing downloaded yet, the closest-height
                    // adaptive video beats a dead ANDROID_VR 403.
                    val wantHeight = when (itag) {
                        "18", "43" -> 360; "22", "44" -> 720
                        "37", "45" -> 1080; else -> 360
                    }
                    direct.filter {
                        it.optString("mimeType").startsWith("video/")
                    }.sortedWith(compareBy(
                        { kotlin.math.abs(it.optInt("height", 0) - wantHeight) },
                        { if (it.optString("mimeType").contains("mp4")) 0 else 1 }
                    ))
                }
                else -> {
                    val wantAudio = itag in setOf(
                        "139", "140", "141", "249", "250", "251", "256", "258"
                    )
                    val wantHeight = item.sourceQuality.let {
                        Regex("(\\d{3,4})p").find(it)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    }
                    direct
                        .filter {
                            val mime = it.optString("mimeType")
                            if (wantAudio) mime.startsWith("audio/")
                            else mime.startsWith("video/")
                        }
                        .sortedWith(compareBy(
                            { kotlin.math.abs((it.optInt("height", 0)) - wantHeight) },
                            { if (it.optString("mimeType").contains("mp4")) 0 else 1 }
                        ))
                }
            }
            for (format in candidates) {
                val fresh = format.optString("url")
                if (!googleVideoDeepProbeOk(fresh, innertube.userAgent, videoId) ||
                    !googleVideoOkHttpProbeOk(client, fresh, innertube.userAgent, videoId)
                ) {
                    youTubeDiag[id] = innertube.name + " OK, deep probe 403"
                    continue
                }
                update(id, persist = true) {
                    it.url = normalizeMediaUrl(fresh)
                    it.error = ""
                    it.sourceItag = format.optInt("itag", -1).toString()
                    if (it.sourceUrl.isBlank()) {
                        it.sourceUrl = "https://www.youtube.com/watch?v=" + videoId
                    }
                    val kept = SecurityPolicy.stripSensitiveHeaders(it.headers)
                        .lines()
                        .filter { line -> !line.startsWith("User-Agent:", true) }
                        .filter { line -> !line.startsWith("Referer:", true) }
                    it.headers = (listOf(
                        "User-Agent: " + innertube.userAgent,
                        "Referer: https://www.youtube.com/watch?v=" + videoId
                    ) + kept).joinToString("\n")
                    it.headersEnc = ""
                    val freshClen = mediaUrlParam(fresh, "clen")?.toLongOrNull()
                        ?: format.optString("contentLength").toLongOrNull() ?: -1L
                    if (freshClen > 0) it.totalBytes = freshClen
                }
                return true
            }
        }
        if (visitorData.isNullOrBlank()) break
        }
        return false
    }

    /**
     * Adopt the proxy stream URL for the same video+itag (1.0.22).
     * Refuses when the proxy reports a size that contradicts a known
     * total with bytes already landed (mixing two renditions would
     * corrupt the partial); the on-device ladder then decides.
     */
    private fun refreshViaYouTubeProxy(
        id: String,
        item: DownloadItem,
        videoId: String,
        itag: String
    ): Boolean {
        val result = runCatching { fetchYouTubeProxyFormats(videoId) }
            .getOrNull() ?: return false
        val media = result.second.firstOrNull {
            mediaUrlParam(it.url, "itag") == itag
        } ?: return false
        val freshAudio = if (item.muxAudioUrl.isNotBlank()) {
            bestYouTubeCompanionAudio(
                media, result.second.filter { it.kind == "صوت" }
            )
        } else null
        val landed = maxOf(item.downloadedBytes, runCatching {
            val part = partFile(item)
            if (part.exists()) part.length() else 0L
        }.getOrDefault(0L))
        if (item.totalBytes > 0 && media.sizeBytes > 0 &&
            media.sizeBytes != item.totalBytes &&
            landed > 0) return false
        update(id, persist = true) {
            it.url = media.url
            it.error = ""
            it.sourceItag = itag
            if (it.sourceUrl.isBlank()) {
                it.sourceUrl = "https://www.youtube.com/watch?v=" + videoId
            }
            // Proxy requests carry no browser cookies/session headers.
            it.headers = listOf(
                "User-Agent: " + YOUTUBE_MWEB_UA,
                "Referer: https://www.youtube.com/watch?v=" + videoId
            ).joinToString("\n")
            it.headersEnc = ""
            if (media.sizeBytes > 0) it.totalBytes = media.sizeBytes
            if (freshAudio != null) {
                it.muxAudioUrl = freshAudio.url
                it.muxAudioItag =
                    mediaUrlParam(freshAudio.url, "itag") ?: ""
                it.muxAudioBytes = freshAudio.sizeBytes
            }
            it.supportsRange = true
        }
        youTubeDiag[id] = "proxy stream adopted"
        return true
    }

    /**
     * Re-extract a fresh signed googlevideo URL for the same itag from
     * the source page (watch page, then embed page) using the captured
     * browser headers/cookies. Returns false when no fresh URL exists.
     */
    /** Height of the row an item was created from, 0 when unknown. */
    private fun serviceHeight(item: DownloadItem): Int =
        runCatching {
            item.sourceQuality.takeIf { it.isNotBlank() }
                ?.substringBefore('p')?.toIntOrNull() ?: 0
        }.getOrDefault(0)

    private fun refreshGoogleVideoUrl(
        id: String,
        client: OkHttpClient,
        attempt: Int = 0,
        allowProxy: Boolean = true
    ): Boolean {
        val item = find(id) ?: return false
        // vc104: a stream that came from the extraction service is
        // re-extracted, never retried on the same URL (rule 5). The new
        // pair arrives with fresh headers, which travel with the item.
        if (YouTubeServiceHeaders.has(item.url) && YouTubeService.configured) {
            val vid = youTubeVideoId(item.sourceUrl, item.url) ?: ""
            val outcome = runCatching {
                YouTubeService.extractOutcome(vid, serviceHeight(item))
            }.getOrNull()
            if (outcome?.signInRequired == true) {
                // vc105: a session-locked video cannot be fetched by
                // retrying — the row ends with the reason.
                throw NonRetryableDownload(
                    tr("يوتيوب طلب تسجيل دخول لهالفيديو")
                )
            }
            val fresh = outcome?.result
            val video = fresh?.video
            val freshAudio = fresh?.audio
            // vc115: compare the URL the item actually carries — the
            // proxied one — or every refresh looks like a new link and the
            // row resets forever.
            val proxiedVideo = video
                ?.let { YouTubeService.proxiedStream(it.url, "video") }
                .orEmpty()
            if (video != null && proxiedVideo.isNotBlank() && proxiedVideo != item.url) {
                update(id, persist = true) {
                    // vc115: the re-extracted stream is server-minted too,
                    // so it goes through the proxy like every other one.
                    it.url = proxiedVideo
                    it.headers = YouTubeServiceHeaders.get(proxiedVideo)
                    if (video.filesize > 0L) it.totalBytes = video.filesize
                    it.downloadedBytes = 0L
                    it.segmentProgress = mutableListOf()
                    it.error = ""
                    if (freshAudio != null) {
                        it.muxAudioUrl = YouTubeService.proxiedStream(freshAudio.url, "audio")
                        it.muxAudioItag = freshAudio.formatId
                        it.muxAudioBytes = freshAudio.filesize
                    }
                }
                runCatching { partFile(item).delete() }
                runCatching {
                    Diagnostics.trace(
                        "yt-path",
                        "reextract attempt=" + attempt + " kind=video id=" + id.takeLast(6)
                    )
                }
                runCatching {
                    Diagnostics.trace(
                        "yt-svc",
                        "reextract id=" + id.takeLast(6) +
                            " h=" + video.height + " audio=" +
                            (if (freshAudio != null) 1 else 0)
                    )
                }
                return true
            }
            return false
        }
        // vc96: the cache is not dropped here any more. A refresh is
        // rare; dropping it on every attempt turned each retry into a
        // full extraction. The dead-link path clears it explicitly.
        val itag = item.sourceItag.ifBlank { mediaUrlParam(item.url, "itag") ?: "" }
        if (itag.isBlank()) {
            // vc92: a row whose link carries no itag could never be
            // refreshed — the old code returned false here, so the retry
            // walked the same dead URL four times. It now re-extracts the
            // page and adopts a genuinely different link for the video.
            val vid = youTubeVideoId(item.sourceUrl, item.url) ?: return false
            val rows = runCatching { fetchYouTubeFormats(vid) }.getOrNull()
                ?.second ?: return false
            val pick = rows.firstOrNull {
                it.kind == "فيديو" && it.url.isNotBlank() && it.url != item.url
            } ?: return false
            if (pick.url == item.url) return false
            applyUpdatedUrl(id, pick.url)
            youTubeDiag[id] = "refreshed without itag"
            runCatching {
                Diagnostics.trace(
                    "yt-refresh",
                    "no-itag id=" + id.takeLast(6) +
                        " new=" + pick.url.hashCode().toUInt().toString(16)
                )
            }
            return true
        }
        // 1.0.22: the proxy is the FIRST refresh path too — a dead
        // googlevideo URL is replaced by the proxy stream for the
        // same itag before any on-device re-extraction. Callers that
        // just watched the proxy fail pass allowProxy=false.
        val proxyVideoId = youTubeVideoId(item.sourceUrl, item.url)
        if (allowProxy && id !in youTubeProxyFailed &&
            proxyVideoId != null &&
            refreshViaYouTubeProxy(id, item, proxyVideoId, itag)) return true
        // General cause, not one video: formats handed to the WebView
        // player increasingly carry a PO-token / throttling signature
        // that googlevideo answers 403 to any non-player client, fresh
        // or not. The same video requested through YouTube's own
        // Innertube player endpoint as an ANDROID_VR client
        // returns direct format URLs that download normally, so that
        // is tried first; the watch-page re-extract below is fallback.
        val videoId = youTubeVideoId(item.sourceUrl, item.url)
        if (videoId != null && refreshViaInnertube(id, client, item, videoId, itag, attempt)) return true
        val pages = mutableListOf<String>()
        if (item.sourceUrl.startsWith("http")) pages += item.sourceUrl
        if (videoId != null) {
            pages += "https://www.youtube.com/watch?v=" + videoId
            pages += "https://www.youtube.com/embed/" + videoId
        }
        for (page in pages.distinct()) {
            // Fetch as a mobile browser, never with the item's
            // captured/VR headers: those return a bot/consent page
            // with no player response on the phone's egress.
            val html = runCatching {
                val request = Request.Builder().url(page)
                    .header("User-Agent", YOUTUBE_MWEB_UA)
                    .header("Accept-Language", "en-US,en;q=0.8")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) null else response.body?.string()
                }
            }.getOrNull() ?: continue
            val fresh = freshYouTubeFormatUrl(html, itag) ?: continue
            if (fresh == item.url || isExpiredGoogleVideoUrl(fresh)) continue
            // Probe before adopting: an unprobed watch-page URL
            // that still 403s must not replace the captured one.
            val probeOk = runCatching {
                val probe = Request.Builder()
                    .url(googleVideoRangeUrl(fresh, 0L, 0L))
                    .header("User-Agent", YOUTUBE_MWEB_UA)
                    .header("Referer", page)
                    .header("Origin", "https://www.youtube.com")
                    .build()
                client.newCall(probe).execute().use { response ->
                    response.code == 200 || response.code == 206
                }
            }.getOrDefault(false)
            if (!probeOk) continue
            update(id, persist = true) {
                it.url = fresh
                it.error = ""
                val kept = SecurityPolicy.stripSensitiveHeaders(it.headers)
                    .lines()
                    .filter { line -> !line.startsWith("User-Agent:", true) }
                    .filter { line -> !line.startsWith("Referer:", true) }
                it.headers = (listOf(
                    "User-Agent: " + YOUTUBE_MWEB_UA,
                    "Referer: " + page
                ) + kept).joinToString("\n")
                it.headersEnc = ""
                val freshClen = mediaUrlParam(fresh, "clen")?.toLongOrNull() ?: -1L
                if (freshClen > 0) it.totalBytes = freshClen
            }
            return true
        }
        return false
    }

    /** Signed TikTok link went stale: HTML page, 403, 404 or 410. */
    private class TikTokStaleLink(message: String) : Exception(message)

    /**
     * TikTok CDN path. The generic flow probed the signed URL with a
     * one-byte Range request (and the sheet/browser size check probed
     * with HEAD/Range before that), then downloaded — TikTok answers
     * that dance, or a request without its player's UA/Referer/cookies,
     * with an HTML page at 0% while Facebook/Instagram download fine.
     * Here there is no probe at all: one connection with the captured
     * browser headers, resuming by Range only from landed bytes. On
     * HTML/403/expired a fresh signed URL is re-extracted from the
     * source page (clean no-watermark rendition first, same quality)
     * and the download continues; the dead URL is never retried.
     */
    private suspend fun downloadTikTok(id: String, client: OkHttpClient) {
        var refreshes = 0
        while (true) {
            try {
                downloadTikTokOnce(id, client)
                return
            } catch (e: TikTokBlocked) {
                // vc109 (staged): the CDN blocked this address, not this
                // video. The service resolves and streams it, with Range,
                // so the row continues instead of ending.
                runCatching {
                    Diagnostics.trace(
                        "tt-svc",
                        "blocked id=" + id.takeLast(6) +
                            " reason=" + (e.message ?: "").take(60)
                    )
                }
                if (ttServiceTried.putIfAbsent(id, true) == null) {
                    val outcome = swapToServiceTikTokStream(id)
                    if (outcome == TikTokSwap.OK) continue
                    // vc110 (staged): a gated video only has a second chance
                    // once the session is actually on the service. Retry the
                    // row once in that case, never otherwise.
                    if (outcome == TikTokSwap.GATED &&
                        ttGatedRetried.putIfAbsent(id, true) == null
                    ) {
                        val uploaded = runCatching {
                            TikTokCookies.upload(appContext, force = true)
                        }.getOrDefault(false)
                        if (uploaded) {
                            runCatching {
                                Diagnostics.trace(
                                    "tt-cookies",
                                    "gated-retry id=" + id.takeLast(6)
                                )
                            }
                            continue
                        }
                    }
                    throw NonRetryableDownload(tiktokSwapMessage(outcome))
                }
                throw NonRetryableDownload(
                    tr("تيك توك ما رجّع روابط لهالفيديو")
                )
            } catch (e: TikTokStaleLink) {
                if (refreshes >= 2 || !refreshTikTokUrl(id, client)) {
                    // vc109 (staged): the row states the fact only. The old
                    // text carried "HTTP 403" and told him to re-share.
                    runCatching {
                        Diagnostics.trace(
                            "tt-resolve",
                            "give-up id=" + id.takeLast(6) +
                                " reason=" + (e.message ?: "").take(100)
                        )
                    }
                    throw NonRetryableDownload(
                        tr("تيك توك ما رجّع روابط لهالفيديو")
                    )
                }
                refreshes++
            }
        }
    }

    private suspend fun downloadTikTokOnce(id: String, client: OkHttpClient) {
        val item = find(id) ?: return
        update(id) {
            it.supportsRange = true
            if (_settings.value.autoCategorize) it.category = FileTypes.categoryFor(it.fileName)
            if (it.localPath.isBlank()) it.localPath = destinationFile(it).absolutePath
        }
        val current = find(id) ?: return
        if (runCatching { tryCompleteFromDisk(id) }.getOrDefault(false)) return
        val part = partFile(current)
        part.parentFile?.mkdirs()
        var existing = if (part.exists()) part.length() else 0L
        if (current.totalBytes > 0 && existing > current.totalBytes) {
            part.delete(); existing = 0L
        }
        val request = requestBuilder(current).apply {
            if (existing > 0) header("Range", "bytes=$existing-")
        }.build()
        client.newCall(request).execute().use { response ->
            if (response.code == 416 && existing > 0 &&
                current.totalBytes > 0 && existing >= current.totalBytes) {
                return // already complete on disk; validation decides
            }
            if (response.code == 403 || response.code == 404 ||
                response.code == 410 || response.code == 416
            ) {
                throw TikTokStaleLink(
                    tr("HTTP ${response.code}: الخادم رفض رابط تيك توك — غالباً انتهت صلاحية الرابط الموقّع. ") +
                        tr("أعد الشير من التطبيق لاستخراج رابط جديد ثم حمّل من جديد")
                )
            }
            if (!response.isSuccessful && response.code != 206) {
                throw httpFailure(
                    response.code,
                    "HTTP ${response.code}: ${response.message}",
                    SecurityPolicy.hostOf(item.url)
                )
            }
            if (isHtmlContentType(response.header("Content-Type"))) {
                // vc109 (staged): Cloudflare turns a service 5xx into an
                // HTML page. On our own service that is a service fault,
                // never a stale TikTok link.
                if (TikTokService.isServiceUrl(item.url)) {
                    throw ServiceUnavailable(
                        tr("خدمة الوسيط رجعت صفحة خطأ")
                    )
                }
                throw TikTokStaleLink(
                    tr("الخادم رجّع صفحة HTML بدل ملف الفيديو — الرابط منتهي الصلاحية ") +
                        tr("أو يحتاج تسجيل دخول. أعد الشير من التطبيق لاستخراج رابط جديد")
                )
            }
            val append = existing > 0 && response.code == 206
            if (append) {
                val rangeStart = response.header("Content-Range")
                    ?.substringAfter("bytes ", "")?.substringBefore('-')
                    ?.toLongOrNull()
                if (rangeStart != null && rangeStart != existing) {
                    throw TikTokStaleLink(tr("الخادم أعاد نطاقاً غير متطابق — أعد الشير لاستخراج رابط جديد"))
                }
            }
            if (!append && existing > 0 && !_settings.value.restartNonResumable &&
                item.downloadedBytes > 0L && item.supportsRange.not() &&
                response.header("Accept-Ranges")?.contains("none", true) == true) {
                throw NonRetryableDownload(
                    tr("الخادم لا يدعم الاستئناف، وبقي الجزء المنزَّل محفوظاً")
                )
            }
            if (!append && existing > 0) {
                part.delete()
                update(id) { it.downloadedBytes = 0L; it.segmentProgress = mutableListOf() }
            }
            val body = response.body ?: throw IllegalStateException(tr("استجابة فارغة من الخادم"))
            val totalFromHeader = response.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
                ?: body.contentLength().takeIf { it > 0 }?.plus(if (append) existing else 0L)
                ?: current.totalBytes
            update(id) {
                it.totalBytes = totalFromHeader
                it.downloadedBytes = if (append) existing else 0L
            }
            RandomAccessFile(part, "rw").use { raf ->
                raf.seek(if (append) existing else 0L)
                if (!append) raf.setLength(0L)
                val buffer = ByteArray(128 * 1024)
                var downloaded = if (append) existing else 0L
                var sessionBytes = 0L
                var firstChunk = true
                val startedAt = System.currentTimeMillis()
                var lastPersist = System.currentTimeMillis()
                body.byteStream().use { input ->
                    while (true) {
                        if (pauseFlags[id] == true) throw CancellationException("paused")
                        val read = input.read(buffer)
                        if (read <= 0) break
                        if (firstChunk) {
                            firstChunk = false
                            // An HTML error page can arrive with a
                            // video Content-Type; never write it to disk.
                            val head = String(buffer, 0, min(read, 512), Charsets.UTF_8)
                                .trimStart('\uFEFF', ' ', '\t', '\r', '\n').lowercase()
                            if (head.startsWith("<!doctype") || head.startsWith("<html") ||
                                head.startsWith("<?xml") ||
                                (head.startsWith("{") && head.contains("\"error\""))) {
                                if (TikTokService.isServiceUrl(item.url)) {
                                    throw ServiceUnavailable(
                                        tr("خدمة الوسيط رجعت صفحة خطأ")
                                    )
                                }
                                throw TikTokStaleLink(
                                    tr("الخادم رجّع صفحة HTML بدل ملف الفيديو — الرابط منتهي الصلاحية ") +
                                        tr("أو يحتاج تسجيل دخول. أعد الشير من التطبيق لاستخراج رابط جديد")
                                )
                            }
                        }
                        raf.write(buffer, 0, read)
                        downloaded += read
                        sessionBytes += read
                        throttle(id, read, startedAt, sessionBytes)
                        val now = System.currentTimeMillis()
                        if (now - lastPersist > 700) {
                            lastPersist = now
                            val snapshot = downloaded
                            update(id, persist = true) {
                                it.downloadedBytes = snapshot
                                it.segmentProgress = mutableListOf(snapshot)
                                it.speedBytesPerSec = estimateSpeed(snapshot)
                            }
                            Notifications.progress(appContext, find(id))
                        }
                    }
                }
                if (downloaded <= 0L) {
                    throw TikTokStaleLink(
                        tr("الخادم رجّع صفحة HTML بدل ملف الفيديو — الرابط منتهي الصلاحية ") +
                            tr("أو يحتاج تسجيل دخول. أعد الشير من التطبيق لاستخراج رابط جديد")
                    )
                }
                if (totalFromHeader > 0 && downloaded < totalFromHeader) {
                    throw IllegalStateException(
                        tr("انقطع التنزيل قبل الاكتمال ($downloaded/$totalFromHeader بايت)")
                    )
                }
                update(id) {
                    it.downloadedBytes = downloaded
                    it.segmentProgress = mutableListOf(downloaded)
                    if (it.totalBytes <= 0) it.totalBytes = downloaded
                }
            }
        }
    }

    /**
     * Re-extract a fresh signed TikTok URL from the source page using
     * the same staged routes as the share sheet (browser view, crawler
     * og:video, embed page, oEmbed), with the captured cookies/UA.
     * Clean no-watermark renditions at the chosen quality win; the
     * watermarked downloadAddr is only a last resort. Landed bytes are
     * kept only when the fresh rendition is the same size, otherwise
     * the partial file is reset so two renditions never mix.
     */
    private fun refreshTikTokUrl(id: String, client: OkHttpClient): Boolean {
        val item = find(id) ?: return false
        // 1.0.19: recover the id from wherever it survived (source,
        // the signed URL itself, headers Referer, or a numeric name)
        // so refresh does not give up and surface the HTML page.
        val videoId = tiktokVideoId(item.sourceUrl)
            ?: tiktokVideoId(item.url)
            ?: item.headers.lines()
                .firstOrNull { it.startsWith("Referer:", true) }
                ?.let { tiktokVideoId(it.substringAfter(':').trim()) }
            ?: Regex("""\d{15,25}""").find(item.fileName)?.value
        val source = item.sourceUrl.takeIf { isTikTokPageUrl(it) }
            ?: videoId?.let { "https://www.tiktok.com/video/$it" }
            ?: return false
        val crawlerUa = "facebookexternalhit/1.1 " +
            "(+http://www.facebook.com/externalhit_uatext.php)"
        // vc107: the id comes first and every rung is tagged with whether
        // its URL names the requested video. Under a VPN TikTok answers a
        // region page, a feed or an "unavailable" page that carries
        // someone else's renditions; adopting one handed him a different
        // video under the requested name.
        val requiredId = item.sourceVideoId.ifBlank { videoId.orEmpty() }
        val pages = mutableListOf<Triple<String, String?, Boolean>>()
        if (requiredId.isNotBlank()) {
            pages += Triple(
                "https://www.tiktok.com/embed/v2/$requiredId", null, true
            )
        }
        pages += Triple(source, null, false)
        pages += Triple(source, crawlerUa, false)
        pages += Triple(
            "https://www.tiktok.com/oembed?url=" +
                java.net.URLEncoder.encode(source, "UTF-8"), null, false
        )

        val collected = mutableListOf<DetectedMedia>()
        var resolvedSource = source
        // Session cookies the watch page sets while re-extracting.
        // The fresh CDN rendition is only served with them (without,
        // TikTok answers an HTML 403 page at 0%), so they are adopted
        // into the item headers together with the fresh URL.
        var sessionCookies = ""
        for ((page, uaOverride, idBound) in pages.distinctBy { it.first }) {
            val fetched = runCatching {
                val builder = requestBuilder(item, page)
                    .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                    .header("Referer", "https://www.tiktok.com/")
                // A bare downloader UA gets a bot page with no
                // rendition in it; the watch page must look like the
                // phone browser that captured the link.
                val capturedUa = item.headers.lines()
                    .firstOrNull { it.startsWith("User-Agent:", true) }
                    ?.substringAfter(':')?.trim().orEmpty()
                if (uaOverride != null) {
                    builder.header("User-Agent", uaOverride)
                } else if (capturedUa.isBlank() ||
                    capturedUa.startsWith("JaafarPrismDownload")
                ) {
                    builder.header("User-Agent", mobileChromeUa(appContext))
                }
                // vc109 (staged): ride the app's own tiktok.com session the
                // same way the sheet does at extraction. Without it the
                // watch page answers with static assets only and no
                // rendition at all, so a re-extraction could never find the
                // requested video's file.
                runCatching {
                    val live = android.webkit.CookieManager.getInstance()
                        .getCookie("https://www.tiktok.com")
                    if (!live.isNullOrBlank()) {
                        val stored = item.headers.lines()
                            .firstOrNull { it.startsWith("Cookie:", true) }
                            ?.substringAfter(':')?.trim().orEmpty()
                        builder.header(
                            "Cookie", mergeCookieValues(stored, live)
                        )
                    }
                }
                client.newCall(builder.build()).execute().use { response ->
                    sessionCookies = mergeCookieValues(
                        sessionCookies,
                        cookieHeaderFromSetCookie(
                            response.headers("Set-Cookie")
                        )
                    )
                    if (!response.isSuccessful) null
                    else response.request.url.toString() to (response.body?.string() ?: "")
                }
            }.getOrNull() ?: continue
            if (isTikTokPageUrl(fetched.first)) resolvedSource = fetched.first
            val pageFound = parseEmbeddedMedia(fetched.second, item.fileName)
            val pageIds = pageFound.map { it.pageItemId }
                .filter { it.isNotBlank() }
                .distinct()
            // A page that names another item is not this video's page:
            // skip it entirely instead of letting its renditions into the
            // candidate list.
            if (requiredId.isNotBlank() && pageIds.isNotEmpty() &&
                requiredId !in pageIds
            ) {
                runCatching {
                    Diagnostics.trace(
                        "tt-resolve",
                        "req=" + cleanUrlHash(item.sourceUrl) +
                            " reqid=" + requiredId +
                            " page=" + SecurityPolicy.hostOf(fetched.first) +
                            " pageid=" + pageIds.joinToString(",").take(40) +
                            " cand=" + pageFound.size +
                            " skip=other-item"
                    )
                }
                continue
            }
            // This page's own URL names the requested video (embed/v2/<id>
            // or the watch page it resolved to): its unattributed files
            // belong to that video.
            val pageBound = idBound || (requiredId.isNotBlank() &&
                (fetched.first.contains("/video/" + requiredId) ||
                    page.contains("/embed/v2/" + requiredId)))
            collected += if (pageBound) {
                pageFound.map {
                    if (it.pageItemId.isBlank()) it.copy(pageItemId = requiredId)
                    else it
                }
            } else {
                pageFound
            }
            val early = pickFreshTikTokMedia(
                collected, item.url, item.sourceQuality, item.totalBytes,
                requiredId
            )
            // Stop early only on a clean rendition; a watermarked-only
            // hit keeps looking for the clean one on later routes.
            if (early != null && !early.note.contains("بعلامة مائية")) {
                traceTikTokResolve(item, requiredId, fetched.first, pageIds, early)
                return adoptFreshTikTokUrl(
                    id, item, early, resolvedSource, sessionCookies, requiredId
                )
            }
        }
        val fresh = pickFreshTikTokMedia(
            collected, item.url, item.sourceQuality, item.totalBytes,
            requiredId
        ) ?: run {
            runCatching {
                Diagnostics.trace(
                    "tt-resolve",
                    "req=" + cleanUrlHash(item.sourceUrl) +
                        " reqid=" + requiredId +
                        " page=" + SecurityPolicy.hostOf(resolvedSource) +
                        " cand=" + collected.size +
                        " pick=- out=" + item.fileName.take(40)
                )
            }
            return false
        }
        traceTikTokResolve(item, requiredId, resolvedSource, emptyList(), fresh)
        return adoptFreshTikTokUrl(
            id, item, fresh, resolvedSource, sessionCookies, requiredId
        )
    }

    /** vc110 (staged): one gated retry per row, after a cookie upload. */
    private val ttGatedRetried =
        java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** vc109 (staged): service 5xx retries per row. */
    private val serviceTries =
        java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** vc109 (staged): one service attempt per TikTok row. */
    private val ttServiceTried =
        java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /**
     * vc109 (staged): move a blocked TikTok row onto the service stream.
     * /yt/tt/info decides — the JSON body, not the status — and its size
     * becomes the row's size, so the bar and the resume maths are real.
     */
    private fun swapToServiceTikTokStream(id: String): TikTokSwap {
        val item = find(id) ?: return TikTokSwap.SERVICE
        if (!TikTokService.configured) return TikTokSwap.SERVICE
        val info = TikTokService.info(item.sourceUrl.ifBlank { item.url })
            ?: TikTokService.info(item.url)
            ?: run {
                runCatching {
                    Diagnostics.trace(
                        "tt-svc",
                        "swap none id=" + id.takeLast(6)
                    )
                }
                return TikTokSwap.SERVICE
            }
        if (!info.ok) {
            runCatching {
                Diagnostics.trace(
                    "tt-svc",
                    "swap refused id=" + id.takeLast(6) +
                        " failure=" + info.failure.name
                )
            }
            return when (info.failure) {
                TikTokService.Failure.GATED -> TikTokSwap.GATED
                TikTokService.Failure.DELETED -> TikTokSwap.DELETED
                else -> TikTokSwap.UNAVAILABLE
            }
        }
        runCatching { partFile(item).delete() }
        runCatching { stagingFile(item).delete() }
        // The key rides with the stream URL the same way the YouTube proxy
        // does: in memory for this run, and on the row (encrypted at rest)
        // so a resumed download after a restart still authenticates.
        YouTubeServiceHeaders.put(info.streamUrl, TikTokService.proxyHeaders())
        update(id, persist = true) {
            it.url = info.streamUrl
            it.headers = TikTokService.proxyHeaders()
            it.supportsRange = true
            if (info.sizeBytes > 0L) it.totalBytes = info.sizeBytes
            it.downloadedBytes = 0L
            it.segmentProgress = mutableListOf()
            it.error = ""
        }
        runCatching {
            Diagnostics.trace(
                "tt-svc",
                "swap id=" + id.takeLast(6) +
                    " ttid=" + info.id +
                    " size=" + info.sizeBytes +
                    " source=" + info.source
            )
        }
        return TikTokSwap.OK
    }

    /** vc109 (staged): what the service said about a blocked TikTok row. */
    private enum class TikTokSwap { OK, GATED, DELETED, UNAVAILABLE, SERVICE }

    /** vc109 (staged): one message per fact, never a guess. */
    private fun tiktokSwapMessage(outcome: TikTokSwap): String = when (outcome) {
        // vc109 (staged): he chose the original wording for the blocked
        // case; the gated/deleted/service split stays in the code.
        TikTokSwap.GATED -> tr(
            "تيك توك حاجب هالفيديو في بلدك أو شبكة الـVPN (HTTP 451)"
        )
        TikTokSwap.DELETED -> tr(
            "الفيديو محذوف من تيك توك"
        )
        TikTokSwap.UNAVAILABLE -> tr(
            "تيك توك ما رجّع روابط لهالفيديو"
        )
        TikTokSwap.SERVICE, TikTokSwap.OK -> tr(
            "خدمة الوسيط رجعت خطأ مؤقت"
        )
    }

    /** vc108: one service retry per row, so a silent file cannot loop. */
    private val youTubeServiceRetried =
        java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /**
     * vc108: replace a silent YouTube row with a format that carries its
     * audio — video plus companion audio to mux, or a pre-merged file.
     * Runs the full ladder (extract, then the player's session data, then
     * the playerResponse) through fetchYouTubeFormats.
     */
    private fun swapToServiceYouTubeFormat(id: String, videoId: String): Boolean {
        val item = find(id) ?: return false
        dropYouTubeFormatCache(videoId)
        runCatching { captureYouTubePlayerOverHttp(videoId) }
        val rows = runCatching { fetchYouTubeFormats(videoId) }
            .getOrNull()?.second.orEmpty()
        val chosen = rows.firstOrNull {
            it.streamType.isEmpty() && it.companionAudioUrl.isNotBlank()
        } ?: rows.firstOrNull {
            it.streamType.isEmpty() && it.isPreMergedFormat()
        }
        if (chosen == null) {
            runCatching {
                Diagnostics.trace(
                    "yt-svc",
                    "swap none id=" + id.takeLast(6) +
                        " rows=" + rows.size
                )
            }
            return false
        }
        runCatching { partFile(item).delete() }
        runCatching { stagingFile(item).delete() }
        update(id, persist = true) {
            it.url = chosen.url
            it.muxAudioUrl = chosen.companionAudioUrl
            it.muxAudioItag = chosen.companionAudioItag
            it.muxAudioBytes = chosen.companionAudioBytes
            it.sourceQuality = chosen.quality
            it.sourceItag = mediaUrlParam(chosen.url, "itag") ?: ""
            it.headers = YouTubeServiceHeaders.get(chosen.url)
                .ifBlank { it.headers }
            it.totalBytes = -1L
            it.downloadedBytes = 0L
            it.segmentProgress = mutableListOf()
            it.error = ""
            // vc109 (staged): record that the chosen format carries its own
            // sound, so the pre-download check cannot fire a second time on
            // the same row.
            it.preMergedFormat = chosen.isPreMergedFormat()
        }
        runCatching {
            Diagnostics.trace(
                "yt-svc",
                "swap id=" + id.takeLast(6) +
                    " q=" + chosen.quality +
                    " audio=" + (if (chosen.companionAudioUrl.isNotBlank()) 1 else 0) +
                    " premerged=" + (if (chosen.isPreMergedFormat()) 1 else 0)
            )
        }
        return true
    }

    /** One line per TikTok resolution: what was asked for, what the page
     *  named, what was picked, and the name the file will land under. */
    private fun traceTikTokResolve(
        item: DownloadItem,
        requiredId: String,
        page: String,
        pageIds: List<String>,
        picked: DetectedMedia
    ) {
        runCatching {
            Diagnostics.trace(
                "tt-resolve",
                "req=" + cleanUrlHash(item.sourceUrl) +
                    " reqid=" + requiredId +
                    " page=" + SecurityPolicy.hostOf(page) +
                    " pageid=" + (pageIds.joinToString(",").take(40)
                        .ifBlank { picked.pageItemId.ifBlank { "-" } }) +
                    " cand=" + (if (pageIds.isEmpty()) 1 else pageIds.size) +
                    " pick=" + SecurityPolicy.hostOf(picked.url) +
                    " size=" + picked.sizeBytes +
                    " out=" + item.fileName.take(40)
            )
        }
    }

    private fun adoptFreshTikTokUrl(
        id: String,
        item: DownloadItem,
        fresh: DetectedMedia,
        resolvedSource: String,
        sessionCookies: String = "",
        requiredId: String = ""
    ): Boolean {
        if (fresh.url == item.url && sessionCookies.isBlank()) return false
        // vc107: never swap in a file that provably belongs to another
        // video. A row that ends with the fact is worth more than a
        // finished file that is not the one he asked for.
        val freshId = fresh.pageItemId
        val wanted = requiredId.ifBlank { item.sourceVideoId }
        if (wanted.isNotBlank() && freshId.isNotBlank() && freshId != wanted) {
            runCatching {
                Diagnostics.trace(
                    "tt-adopt",
                    "reqid=" + wanted + " pageid=" + freshId + " same=0"
                )
            }
            throw NonRetryableDownload(
                tr("رابط تيك توك تغيّر — الملف اللي رجع مش نفس الفيديو")
            )
        }
        runCatching {
            Diagnostics.trace(
                "tt-adopt",
                "reqid=" + wanted + " pageid=" +
                    freshId.ifBlank { "-" } + " same=1" +
                    " pick=" + SecurityPolicy.hostOf(fresh.url) +
                    " out=" + item.fileName.take(40)
            )
        }
        val part = partFile(item)
        val landed = if (part.exists()) part.length() else 0L
        val sameSize = fresh.sizeBytes > 0 && item.totalBytes > 0 &&
            fresh.sizeBytes == item.totalBytes
        val sameQuality = fresh.quality.isBlank() || item.sourceQuality.isBlank() ||
            fresh.quality == item.sourceQuality
        val keepBytes = landed > 0 && (sameSize ||
            (fresh.sizeBytes <= 0 && sameQuality))
        if (landed > 0 && !keepBytes) runCatching { part.delete() }
        // Point the captured Referer at the resolved watch page and
        // merge in the session cookies the re-extraction just set
        // (ttwid / tt_chain_token): without them the fresh rendition
        // is answered with an HTML 403 page, exactly like the stale
        // one. Cookies captured at extraction are kept, fresh values
        // win per name; the UA stays untouched.
        val capturedCookies = item.headers.lines()
            .firstOrNull { it.startsWith("Cookie:", true) }
            ?.substringAfter(':')?.trim()
        val mergedCookies = mergeCookieValues(capturedCookies, sessionCookies)
        val headerLines = item.headers.lines()
            .filterNot { it.startsWith("Referer:", true) }
            .filterNot { it.startsWith("Cookie:", true) }
            .toMutableList()
        headerLines += "Referer: $resolvedSource"
        if (mergedCookies.isNotBlank()) {
            headerLines += "Cookie: $mergedCookies"
        }
        update(id, persist = true) {
            it.url = fresh.url
            it.sourceUrl = resolvedSource
            if (fresh.quality.isNotBlank()) it.sourceQuality = fresh.quality
            it.headers = headerLines.joinToString("\n")
            it.error = ""
            it.etag = ""
            it.lastModified = ""
            if (fresh.sizeBytes > 0) it.totalBytes = fresh.sizeBytes
            else if (!keepBytes) it.totalBytes = -1L
            if (!keepBytes) {
                it.downloadedBytes = 0L
                it.segmentProgress = mutableListOf()
            }
        }
        return true
    }

    /** A 416 on a stale partial: the caller restarts once from zero. */
    private class RangeRestartException : Exception("range restart")

    private data class HttpContentRange(
        val start: Long,
        val end: Long,
        val total: Long?
    )

    private fun parseHttpContentRange(value: String?): HttpContentRange? {
        val match = Regex("bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)", RegexOption.IGNORE_CASE)
            .matchEntire(value?.trim().orEmpty()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull()
        if (end < start || (total != null && end >= total)) return null
        return HttpContentRange(start, end, total)
    }

    private suspend fun downloadSegment(
        id: String,
        client: OkHttpClient,
        part: File,
        index: Int,
        start: Long,
        end: Long,
        progress: MutableList<Long>
    ) {
        var offset = start + progress[index]
        if (offset > end) return
        val item = find(id) ?: return
        val request = requestBuilder(item)
            .header("Range", "bytes=$offset-$end")
            .apply {
                if (item.etag.isNotBlank()) header("If-Range", item.etag)
                else if (item.lastModified.isNotBlank()) header("If-Range", item.lastModified)
            }
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 416) {
                throw RangeRestartException()
            }
            if (response.code != 206) {
                throw httpFailure(response.code, tr("الخادم رفض طلب الجزء ${index + 1}"))
            }
            rejectHtmlBody(item, response.header("Content-Type"))
            val range = parseHttpContentRange(response.header("Content-Range"))
                ?: throw IllegalStateException(tr("استجابة نطاق HTTP غير صالحة"))
            if (range.start != offset || range.end > end ||
                (range.total != null && item.totalBytes > 0 && range.total != item.totalBytes)
            ) {
                throw IllegalStateException(tr("استجابة نطاق HTTP غير متطابقة"))
            }
            val expectedEnd = min(end, (range.total ?: item.totalBytes.takeIf { it > 0 } ?: end + 1L) - 1L)
            if (range.end != expectedEnd) {
                throw IllegalStateException(tr("استجابة نطاق HTTP غير مكتملة"))
            }
            val body = response.body ?: throw IllegalStateException(tr("استجابة فارغة من الخادم"))
            RandomAccessFile(part, "rw").use { raf ->
                raf.seek(offset)
                val buffer = ByteArray(128 * 1024)
                val startedAt = System.currentTimeMillis()
                var sessionBytes = 0L
                var lastPersist = System.currentTimeMillis()
                body.byteStream().use { input ->
                    while (true) {
                        if (pauseFlags[id] == true) throw CancellationException("paused")
                        // A sibling segment failed: stop writing so
                        // the caller's reset/fallback cannot race us.
                        if (!currentCoroutineContext().isActive) {
                            throw CancellationException("segment cancelled")
                        }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        val allowed = min(read.toLong(), end - offset + 1).toInt()
                        if (allowed <= 0) break
                        raf.write(buffer, 0, allowed)
                        offset += allowed
                        sessionBytes += allowed
                        synchronized(progress) { progress[index] += allowed }
                        throttle(id, allowed, startedAt, sessionBytes)
                        val now = System.currentTimeMillis()
                        if (now - lastPersist > 700) {
                            lastPersist = now
                            val snapshot = synchronized(progress) { progress.toMutableList() }
                            update(id, persist = true) {
                                it.segmentProgress = snapshot
                                it.downloadedBytes = snapshot.sum()
                                it.speedBytesPerSec = estimateSpeed(snapshot.sum())
                            }
                            Notifications.progress(appContext, find(id))
                        }
                    }
                }
                if (offset - range.start != range.end - range.start + 1L) {
                    throw IllegalStateException(tr("انقطع تنزيل الجزء قبل الاكتمال"))
                }
            }
        }
        val snapshot = synchronized(progress) { progress.toMutableList() }
        update(id) {
            it.segmentProgress = snapshot
            it.downloadedBytes = snapshot.sum()
        }
    }

    /**
     * One clean restart per download: a stale partial that the server
     * now answers with 416 is dropped and fetched again from zero,
     * never retried on the same unsatisfiable range.
     */
    private suspend fun runRangeRestartOnce(block: suspend () -> Unit) {
        var restarts = 0
        while (true) {
            try {
                block()
                return
            } catch (e: RangeRestartException) {
                // Two clean restarts from zero, then a real failure.
                restarts++
                if (restarts > 2) {
                    throw httpFailure(
                        416,
                        tr("HTTP 416: الخادم رفض النطاق المطلوب — احذف العنصر وأعد التنزيل")
                    )
                }
            }
        }
    }

    /**
     * Drop every byte a 416 could have been answered against: the
     * part file, its segment sidecars and the stored validator, so
     * the next attempt starts at 0 with no Range header at all.
     */
    private fun resetPartialForRestart(id: String, part: File) {
        val existing = runCatching { if (part.exists()) part.length() else 0L }
            .getOrDefault(0L)
        runCatching { if (part.exists()) part.delete() }
        runCatching {
            val dir = part.parentFile
            val stem = part.name.substringBeforeLast('.')
            dir?.listFiles()?.forEach { f ->
                if (f != part && f.name.startsWith(stem)) runCatching { f.delete() }
            }
        }
        update(id, persist = true) {
            it.downloadedBytes = 0L
            it.segmentProgress = mutableListOf()
            it.etag = ""
        }
        Diagnostics.trace(
            "dl-all",
            "416 reset partial " + id.takeLast(6) + " dropped=" + existing + "B"
        )
    }

    private suspend fun downloadSingle(id: String, client: OkHttpClient, part: File) {
        val item = find(id) ?: return
        var existing = if (part.exists()) part.length() else 0L
        // vc101: when the CDN closes the connection before the last
        // byte, keep what landed and ask for the rest with a Range
        // instead of throwing the file away or handing a short file to
        // the muxer.
        var resumeTries = 0
        while (true) {
        var needResume = false
        val request = requestBuilder(item).apply {
            if (existing > 0) {
                // Always ask for the remainder when a partial exists,
                // even if the probe could not confirm Range support
                // (signed CDNs often refuse the probe but honour Range).
                header("Range", "bytes=$existing-")
                if (item.etag.isNotBlank()) header("If-Range", item.etag)
            }
        }.build()
        client.newCall(request).execute().use { response ->
            if (response.code == 416 && existing <= 0L) {
                throw httpFailure(
                    416,
                    tr("HTTP 416: الخادم رفض النطاق المطلوب — احذف العنصر وأعد التنزيل")
                )
            }
            if (response.code == 416 && existing > 0L) {
                // The partial we hold is past the file the server has
                // now (expired/replaced CDN file): the range can never
                // be satisfied. This is not corruption — drop every
                // byte, clear the validator, and start over from zero
                // with no Range header.
                resetPartialForRestart(id, part)
                throw RangeRestartException()
            }
            if (!response.isSuccessful && response.code != 206) {
                throw httpFailure(
                    response.code,
                    "HTTP ${response.code}: ${response.message}",
                    SecurityPolicy.hostOf(item.url)
                )
            }
            rejectHtmlBody(item, response.header("Content-Type"))
            val contentRange = if (response.code == 206) {
                parseHttpContentRange(response.header("Content-Range"))
                    ?: throw IllegalStateException(tr("استجابة نطاق HTTP غير صالحة"))
            } else null
            if (contentRange != null && contentRange.start != existing) {
                throw IllegalStateException(tr("استجابة نطاق HTTP غير متطابقة"))
            }
            Diagnostics.trace(
                "dl-all",
                "http id=" + id.takeLast(6) +
                    " code=" + response.code +
                    " from=" + existing +
                    " to=" + (contentRange?.end ?: -1L) +
                    " total=" + (contentRange?.total ?: item.totalBytes) +
                    " len=" + (response.body?.contentLength() ?: -1L) +
                    " url=" + cleanUrlHash(item.url)
            )
            val append = existing > 0 && response.code == 206
            if (!append && existing > 0) {
                part.delete()
                update(id) { it.downloadedBytes = 0L; it.segmentProgress = mutableListOf() }
            }
            val body = response.body ?: throw IllegalStateException(tr("استجابة فارغة من الخادم"))
            val totalFromHeader = contentRange?.total
                ?: body.contentLength().takeIf { it > 0 }?.plus(if (append) existing else 0L)
                ?: item.totalBytes
            if (response.code == 206 && totalFromHeader <= 0L) {
                throw IllegalStateException(tr("استجابة نطاق HTTP بلا حجم كلي صالح"))
            }
            update(id) {
                it.totalBytes = totalFromHeader
                it.downloadedBytes = if (append) existing else 0L
            }
            RandomAccessFile(part, "rw").use { raf ->
                raf.seek(if (append) existing else 0L)
                if (!append) raf.setLength(0L)
                val buffer = ByteArray(128 * 1024)
                var downloaded = if (append) existing else 0L
                var sessionBytes = 0L
                val startedAt = System.currentTimeMillis()
                var lastPersist = System.currentTimeMillis()
                var lastLifeCheck = System.currentTimeMillis()
                body.byteStream().use { input ->
                    while (true) {
                        if (pauseFlags[id] == true) throw CancellationException("paused")
                        val read = input.read(buffer)
                        // vc91: a big file outlives its signed link.
                        // When the link is about to run out, the stream is
                        // dropped on purpose: the caller gets a new link
                        // and resumes from this same byte.
                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastLifeCheck > 10_000L) {
                            lastLifeCheck = nowMs
                            val liveUrl = find(id)?.url.orEmpty()
                            if (liveUrl.isNotBlank() &&
                                isExpiredGoogleVideoUrl(liveUrl, nowMs / 1000L + 120L)
                            ) {
                                runCatching {
                                    Diagnostics.trace(
                                        "url-refresh",
                                        "mid at=" + downloaded +
                                            " expire=" + (mediaUrlParam(liveUrl, "expire") ?: "-") +
                                            " now=" + (nowMs / 1000L)
                                    )
                                }
                                throw UrlRefreshMidway()
                            }
                        }
                        if (read <= 0) break
                        raf.write(buffer, 0, read)
                        downloaded += read
                        sessionBytes += read
                        throttle(id, read, startedAt, sessionBytes)
                        val now = System.currentTimeMillis()
                        if (now - lastPersist > 700) {
                            lastPersist = now
                            val snapshot = downloaded
                            update(id, persist = true) {
                                it.downloadedBytes = snapshot
                                it.segmentProgress = mutableListOf(snapshot)
                                it.speedBytesPerSec = estimateSpeed(snapshot)
                            }
                            Notifications.progress(appContext, find(id))
                        }
                    }
                }
                if (totalFromHeader > 0 && downloaded < totalFromHeader) {
                    existing = downloaded
                    needResume = true
                } else {
                    update(id) {
                        it.downloadedBytes = downloaded
                        it.segmentProgress = mutableListOf(downloaded)
                        if (it.totalBytes <= 0) it.totalBytes = downloaded
                    }
                }
            }
        }
        if (!needResume) return
        resumeTries++
        runCatching {
            Diagnostics.trace(
                "dl-all",
                "resume from=" + existing + " head=" + (find(id)?.totalBytes ?: 0L) +
                    " n=" + resumeTries
            )
        }
        if (resumeTries >= 4) {
            throw IllegalStateException(
                tr("انقطع التنزيل قبل الاكتمال ($existing/${find(id)?.totalBytes ?: 0L} بايت)")
            )
        }
        }
    }

    private suspend fun downloadHls(id: String) {
        val item = find(id) ?: return
        val client = clientFor(item)
        val playlistUrl = item.url
        val playlist = fetchText(client, item, playlistUrl)
        val resolvedPlaylist = resolveVariant(client, item, playlistUrl, playlist)
        val segmentUrls = parseHlsSegments(resolvedPlaylist.first, resolvedPlaylist.second)
        if (segmentUrls.isEmpty()) throw IllegalStateException(tr("لم أجد مقاطع HLS في قائمة التشغيل"))
        val part = partFile(item)
        part.parentFile?.mkdirs()
        var next = item.hlsNextSegment.coerceIn(0, segmentUrls.size)
        if (!part.exists()) next = 0
        update(id) {
            it.isHls = true
            it.hlsTotalSegments = segmentUrls.size
            it.hlsNextSegment = next
            it.totalBytes = -1L
            it.downloadedBytes = if (part.exists()) part.length() else 0L
        }
        RandomAccessFile(part, "rw").use { raf ->
            if (next == 0) raf.setLength(0L)
            raf.seek(raf.length())
            while (next < segmentUrls.size) {
                if (pauseFlags[id] == true) throw CancellationException("paused")
                val segment = segmentUrls[next]
                val request = requestBuilder(item, segment.url).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException(tr("فشل مقطع HLS ${next + 1}: HTTP ${response.code}"))
                    val body = response.body ?: throw IllegalStateException(tr("مقطع HLS فارغ"))
                    val buffer = ByteArray(128 * 1024)
                    val startedAt = System.currentTimeMillis()
                    var sessionBytes = 0L
                    val rawInput = body.byteStream()
                    val input = if (segment.keyUrl == null) {
                        rawInput
                    } else {
                        val key = hlsKeyCache[segment.keyUrl]
                            ?: fetchBytes(client, item, segment.keyUrl).also {
                                hlsKeyCache[segment.keyUrl] = it
                            }
                        val iv = segment.iv ?: ByteArray(16).also { bytes ->
                            if (segment.sequence < 0L) {
                                throw IllegalStateException(tr("رقم مقطع HLS غير صالح"))
                            }
                            var sequence = segment.sequence
                            for (index in bytes.indices.reversed()) {
                                bytes[index] = (sequence and 0xffL).toByte()
                                sequence = sequence ushr 8
                            }
                        }
                        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
                        cipher.init(
                            javax.crypto.Cipher.DECRYPT_MODE,
                            javax.crypto.spec.SecretKeySpec(key, "AES"),
                            javax.crypto.spec.IvParameterSpec(iv)
                        )
                        javax.crypto.CipherInputStream(rawInput, cipher)
                    }
                    input.use { inputStream ->
                        while (true) {
                            if (pauseFlags[id] == true) throw CancellationException("paused")
                            val read = inputStream.read(buffer)
                            if (read <= 0) break
                            raf.write(buffer, 0, read)
                            sessionBytes += read
                            throttle(id, read, startedAt, sessionBytes)
                        }
                    }
                }
                next++
                val downloaded = raf.length()
                val snapshotNext = next
                update(id, persist = true) {
                    it.hlsNextSegment = snapshotNext
                    it.downloadedBytes = downloaded
                    it.speedBytesPerSec = estimateSpeed(downloaded)
                }
                Notifications.progress(appContext, find(id))
            }
        }
        update(id) {
            it.totalBytes = part.length()
            it.downloadedBytes = part.length()
        }
    }

    // ── DASH (MPD) ──────────────────────────────────────────────────────────
    // Basic original DASH support: SegmentTemplate (with SegmentTimeline or
    // fixed duration), SegmentList, and SegmentBase single-file manifests.
    // Downloads ONE representation (the quality the user picked, otherwise
    // the highest-bandwidth video track). Audio is a separate track in DASH
    // and is not muxed here — the UI says so honestly. DRM-protected
    // manifests are refused; live/dynamic manifests download the
    // currently available window.

    private data class DashTemplate(
        var media: String = "",
        var initialization: String = "",
        var timescale: Long = 1L,
        var duration: Long = 0L,
        var startNumber: Long = 1L,
        val timeline: MutableList<LongArray> = mutableListOf() // [t, d, r]
    )

    private data class DashRep(
        var id: String = "",
        var bandwidth: Long = 0L,
        var width: Int = 0,
        var height: Int = 0,
        var mimeType: String = "",
        var baseUrl: String = "",
        var template: DashTemplate? = null,
        var segmentListInit: String = "",
        val segmentList: MutableList<String> = mutableListOf(),
        var segmentBase: Boolean = false
    )

    private suspend fun downloadDash(id: String) {
        val item = find(id) ?: return
        val client = clientFor(item)
        val manifest = fetchText(client, item, item.url)
        val segmentUrls = parseDashSegments(item.url, manifest, item.dashRepresentationId)
        if (segmentUrls.isEmpty()) {
            throw IllegalStateException(tr("لم أجد مقاطع DASH قابلة للتنزيل في هذا البيان"))
        }
        val part = partFile(item)
        part.parentFile?.mkdirs()
        var next = item.dashNextSegment.coerceIn(0, segmentUrls.size)
        if (!part.exists()) next = 0
        update(id) {
            it.isDash = true
            it.dashTotalSegments = segmentUrls.size
            it.dashNextSegment = next
            it.totalBytes = -1L
            it.downloadedBytes = if (part.exists()) part.length() else 0L
        }
        RandomAccessFile(part, "rw").use { raf ->
            if (next == 0) raf.setLength(0L)
            raf.seek(raf.length())
            while (next < segmentUrls.size) {
                if (pauseFlags[id] == true) throw CancellationException("paused")
                val segmentUrl = segmentUrls[next]
                val request = requestBuilder(item, segmentUrl).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException(tr("فشل مقطع DASH ${next + 1}: HTTP ${response.code}"))
                    }
                    val body = response.body ?: throw IllegalStateException(tr("مقطع DASH فارغ"))
                    val buffer = ByteArray(128 * 1024)
                    val startedAt = System.currentTimeMillis()
                    var sessionBytes = 0L
                    body.byteStream().use { input ->
                        while (true) {
                            if (pauseFlags[id] == true) throw CancellationException("paused")
                            val read = input.read(buffer)
                            if (read <= 0) break
                            raf.write(buffer, 0, read)
                            sessionBytes += read
                            throttle(id, read, startedAt, sessionBytes)
                        }
                    }
                }
                next++
                val downloaded = raf.length()
                val snapshotNext = next
                update(id, persist = true) {
                    it.dashNextSegment = snapshotNext
                    it.downloadedBytes = downloaded
                    it.speedBytesPerSec = estimateSpeed(downloaded)
                }
                Notifications.progress(appContext, find(id))
            }
        }
        update(id) {
            it.totalBytes = part.length()
            it.downloadedBytes = part.length()
        }
        // vc70: DASH keeps the audio in its own representation, so a
        // video-only download played silent and still counted as done.
        muxDashAudio(id, find(id) ?: item, client, manifest)
    }

    /**
     * vc70: fetch the audio representation of the same DASH manifest and
     * mux it into the downloaded video. A manifest with no audio track is
     * reported in the trace instead of shipping a silent file that claims
     * success.
     */
    private suspend fun muxDashAudio(
        id: String,
        item: DownloadItem,
        client: OkHttpClient,
        manifest: String
    ) {
        if (item.muxAudioUrl.isNotBlank()) return
        // vc72: say exactly what the manifest holds before deciding.
        runCatching {
            val videoReps = Regex("""mimeType="video""").findAll(manifest).count()
            val audioReps = Regex("""mimeType="audio""").findAll(manifest).count()
            val drm = manifest.contains("ContentProtection", true)
            Diagnostics.trace(
                "dash-audio",
                "manifest id=" + id.takeLast(6) + " bytes=" + manifest.length +
                    " repsVideo=" + videoReps + " repsAudio=" + audioReps +
                    " drm=" + drm
            )
        }
        val audioSegments = runCatching {
            parseDashSegments(item.url, manifest, "", preferAudio = true)
        }.getOrElse { err ->
            Diagnostics.trace(
                "dash-audio",
                "parse failed id=" + id.takeLast(6) +
                    " err=" + (err.message ?: err.javaClass.simpleName).take(90)
            )
            emptyList()
        }
        if (audioSegments.isEmpty()) {
            Diagnostics.trace(
                "dash-audio",
                "none id=" + id.takeLast(6) + " reason=no-audio-representation"
            )
            return
        }
        Diagnostics.trace(
            "dash-audio",
            "segments=" + audioSegments.size +
                " first=" + cleanUrlHash(audioSegments.first())
        )
        val video = partFile(item)
        if (!video.isFile || video.length() == 0L) {
            throw IllegalStateException(
                tr("ملف الفيديو غير موجود لدمج الصوت")
            )
        }
        val dir = video.parentFile ?: throw IllegalStateException(
            tr("ملف الفيديو غير موجود لدمج الصوت")
        )
        val audioTemp = File(dir, item.id + ".dash-audio.tmp")
        if (audioTemp.exists()) audioTemp.delete()
        var bytes = 0L
        try {
            audioTemp.outputStream().use { output ->
                audioSegments.forEachIndexed { index, segmentUrl ->
                    if (pauseFlags[id] == true) throw CancellationException("paused")
                    val request = requestBuilder(item, segmentUrl).build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            Diagnostics.trace(
                                "dash-audio",
                                "seg=" + index + " code=" + response.code
                            )
                            throw IllegalStateException(
                                tr("فشل مقطع صوت DASH ${index + 1}")
                            )
                        }
                        val body = response.body ?: return@use
                        body.byteStream().use { input ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                if (pauseFlags[id] == true) {
                                    throw CancellationException("paused")
                                }
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                bytes += read
                            }
                        }
                    }
                }
            }
            Diagnostics.trace(
                "dash-audio",
                "segments=" + audioSegments.size + " bytes=" + bytes
            )
            if (bytes <= 0L) {
                throw NonRetryableDownload(
                    tr("فشل دمج الفيديو والصوت — لم يُعلَّم التنزيل مكتملاً بلا صوت")
                )
            }
            val muxed = File(dir, item.id + ".dash-mux.mp4")
            if (muxed.exists()) muxed.delete()
            val ok = VideoAudioMuxer.muxVideoAudio(video, audioTemp, muxed)
            if (!ok || !muxed.isFile || muxed.length() == 0L) {
                Diagnostics.trace("dash-audio", "mux failed audio=" + bytes)
                runCatching { muxed.delete() }
                throw NonRetryableDownload(
                    tr("فشل دمج الفيديو والصوت — لم يُعلَّم التنزيل مكتملاً بلا صوت")
                )
            }
            var muxedAudio = fileHasAudioTrack(muxed)
            if (muxedAudio == null) muxedAudio = fileHasAudioTrack(muxed)
            Diagnostics.trace(
                "dash-audio",
                "audio-track id=" + id.takeLast(6) +
                    " has=" + (muxedAudio?.let { if (it) 1 else 0 } ?: -1) +
                    " bytes=" + muxed.length()
            )
            if (muxedAudio != true) {
                runCatching { muxed.delete() }
                throw NonRetryableDownload(
                    tr("فشل دمج الفيديو والصوت — لم يُعلَّم التنزيل مكتملاً بلا صوت")
                )
            }
            if (video.delete()) muxed.renameTo(video)
            update(id, persist = true) {
                it.totalBytes = video.length()
                it.downloadedBytes = video.length()
            }
            Diagnostics.trace(
                "dash-audio",
                "muxed bytes=" + video.length() + " audio=" + bytes
            )
        } finally {
            runCatching { if (audioTemp.exists()) audioTemp.delete() }
        }
    }

    private fun parseDashSegments(
        manifestUrl: String,
        manifest: String,
        wantedRepId: String,
        preferAudio: Boolean = false
    ): List<String> {
        if (manifest.contains("ContentProtection", ignoreCase = true)) {
            throw IllegalStateException(tr("هذا البث محمي بـ DRM، ولا يمكن تنزيله"))
        }
        var presentationDurationSec = 0.0
        var dynamic = false
        var availabilityStartEpochSec = 0L
        var timeShiftBufferSec = 0.0
        val reps = mutableListOf<DashRep>()
        val baseStack = mutableListOf(manifestUrl)
        val templateStack = mutableListOf<DashTemplate>()
        var adaptationMime = ""
        var current: DashRep? = null
        var inBaseUrl = false
        var inSegmentList = false
        val baseUrlText = StringBuilder()

        val factory = org.xmlpull.v1.XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = true
        val parser = factory.newPullParser()
        parser.setInput(manifest.reader())
        var event = parser.eventType
        while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            when (event) {
                org.xmlpull.v1.XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "MPD" -> {
                            dynamic = parser.getAttributeValue(null, "type")
                                ?.equals("dynamic", true) == true
                            presentationDurationSec = parseIsoDuration(
                                parser.getAttributeValue(null, "mediaPresentationDuration") ?: ""
                            )
                            availabilityStartEpochSec = runCatching {
                                java.time.Instant.parse(
                                    parser.getAttributeValue(null, "availabilityStartTime") ?: ""
                                ).epochSecond
                            }.getOrDefault(0L)
                            timeShiftBufferSec = parseIsoDuration(
                                parser.getAttributeValue(null, "timeShiftBufferDepth") ?: ""
                            )
                        }
                        "Period" -> {
                            val periodDuration = parseIsoDuration(
                                parser.getAttributeValue(null, "duration") ?: ""
                            )
                            if (periodDuration > 0) presentationDurationSec = periodDuration
                        }
                        "BaseURL" -> { inBaseUrl = true; baseUrlText.setLength(0) }
                        "AdaptationSet" -> {
                            adaptationMime = parser.getAttributeValue(null, "mimeType")
                                ?: parser.getAttributeValue(null, "contentType") ?: ""
                        }
                        "Representation" -> {
                            current = DashRep(
                                id = parser.getAttributeValue(null, "id") ?: "",
                                bandwidth = parser.getAttributeValue(null, "bandwidth")?.toLongOrNull() ?: 0L,
                                width = parser.getAttributeValue(null, "width")?.toIntOrNull() ?: 0,
                                height = parser.getAttributeValue(null, "height")?.toIntOrNull() ?: 0,
                                mimeType = parser.getAttributeValue(null, "mimeType") ?: adaptationMime,
                                baseUrl = baseStack.last(),
                                template = templateStack.lastOrNull()
                            )
                        }
                        "SegmentTemplate" -> {
                            val template = DashTemplate(
                                media = parser.getAttributeValue(null, "media") ?: "",
                                initialization = parser.getAttributeValue(null, "initialization") ?: "",
                                timescale = parser.getAttributeValue(null, "timescale")?.toLongOrNull() ?: 1L,
                                duration = parser.getAttributeValue(null, "duration")?.toLongOrNull() ?: 0L,
                                startNumber = parser.getAttributeValue(null, "startNumber")?.toLongOrNull() ?: 1L
                            )
                            templateStack += template
                            current?.template = template
                        }
                        "S" -> {
                            val template = templateStack.lastOrNull()
                            if (template != null) {
                                val t = parser.getAttributeValue(null, "t")?.toLongOrNull() ?: -1L
                                val d = parser.getAttributeValue(null, "d")?.toLongOrNull() ?: 0L
                                val r = parser.getAttributeValue(null, "r")?.toLongOrNull() ?: 0L
                                if (d > 0) template.timeline += longArrayOf(t, d, r)
                            }
                        }
                        "SegmentList" -> inSegmentList = true
                        "Initialization" -> {
                            val source = parser.getAttributeValue(null, "sourceURL") ?: ""
                            if (inSegmentList && source.isNotBlank()) {
                                current?.segmentListInit = resolveUrl(baseStack.last(), source)
                            }
                        }
                        "SegmentURL" -> {
                            val media = parser.getAttributeValue(null, "media") ?: ""
                            if (media.isNotBlank()) {
                                current?.segmentList?.add(resolveUrl(baseStack.last(), media))
                            }
                        }
                        "SegmentBase" -> current?.segmentBase = true
                    }
                }
                org.xmlpull.v1.XmlPullParser.TEXT -> {
                    if (inBaseUrl) baseUrlText.append(parser.text ?: "")
                }
                org.xmlpull.v1.XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "BaseURL" -> {
                            inBaseUrl = false
                            val value = baseUrlText.toString().trim()
                            if (value.isNotBlank()) {
                                baseStack += resolveUrl(baseStack.last(), value)
                                current?.baseUrl = baseStack.last()
                            }
                        }
                        "SegmentTemplate" -> {
                            if (templateStack.isNotEmpty()) templateStack.removeAt(templateStack.lastIndex)
                        }
                        "SegmentList" -> inSegmentList = false
                        "Representation" -> {
                            current?.let { reps += it }
                            current = null
                        }
                        "AdaptationSet", "Period" -> {
                            // BaseURL entries pushed inside a set/period do not
                            // apply to later siblings; keep the manifest root.
                            while (baseStack.size > 1) baseStack.removeAt(baseStack.lastIndex)
                            adaptationMime = ""
                        }
                    }
                }
            }
            event = parser.next()
        }

        if (reps.isEmpty()) return emptyList()
        val audioRep: DashRep? = if (preferAudio) {
            reps.filter { it.mimeType.contains("audio", true) }
                .maxByOrNull { it.bandwidth }
        } else null
        val chosen = reps.firstOrNull { wantedRepId.isNotBlank() && it.id == wantedRepId }
            ?: audioRep
            ?: reps.filter { it.mimeType.contains("video", true) || it.height > 0 }
                .maxByOrNull { it.bandwidth }
            ?: reps.maxByOrNull { it.bandwidth }
            ?: reps.first()

        val segments = mutableListOf<String>()
        val template = chosen.template
        when {
            chosen.segmentList.isNotEmpty() -> {
                if (chosen.segmentListInit.isNotBlank()) segments += chosen.segmentListInit
                segments += chosen.segmentList
            }
            template != null && template.media.isNotBlank() -> {
                if (template.initialization.isNotBlank()) {
                    segments += resolveUrl(
                        chosen.baseUrl,
                        dashSubstitute(template.initialization, chosen, template.startNumber, 0L)
                    )
                }
                val times = mutableListOf<Long>()
                if (template.timeline.isNotEmpty()) {
                    var cursor = 0L
                    template.timeline.forEachIndexed { index, entry ->
                        var t = if (entry[0] >= 0) entry[0] else cursor
                        val d = entry[1]
                        var repeats = entry[2]
                        if (repeats < 0) {
                            val nextT = template.timeline.getOrNull(index + 1)?.get(0) ?: -1L
                            val endTime = when {
                                nextT > t -> nextT
                                presentationDurationSec > 0 ->
                                    (presentationDurationSec * template.timescale).toLong()
                                else -> t + d
                            }
                            repeats = ((endTime - t) / d - 1).coerceAtLeast(0)
                        }
                        var count = 0L
                        while (count <= repeats && times.size < 20000) {
                            times += t
                            t += d
                            count++
                        }
                        cursor = t
                    }
                }
                if (times.isNotEmpty()) {
                    times.forEachIndexed { index, time ->
                        segments += resolveUrl(
                            chosen.baseUrl,
                            dashSubstitute(template.media, chosen, template.startNumber + index, time)
                        )
                    }
                } else if (dynamic && template.duration > 0 && availabilityStartEpochSec > 0L) {
                    // Live DASH: download the currently available window.
                    val segmentSeconds = template.duration.toDouble() /
                        template.timescale.coerceAtLeast(1)
                    val elapsed = (System.currentTimeMillis() / 1000L -
                        availabilityStartEpochSec).coerceAtLeast(0L)
                    val latest = (elapsed / segmentSeconds).toLong()
                    val window = if (timeShiftBufferSec > 0) {
                        (timeShiftBufferSec / segmentSeconds).toLong().coerceIn(1L, 20000L)
                    } else 120L
                    val first = (latest - window + 1).coerceAtLeast(0L)
                    for (index in first..latest) {
                        segments += resolveUrl(
                            chosen.baseUrl,
                            dashSubstitute(
                                template.media, chosen,
                                template.startNumber + index,
                                index * template.duration
                            )
                        )
                    }
                } else if (template.duration > 0 && presentationDurationSec > 0) {
                    val segmentSeconds = template.duration.toDouble() / template.timescale.coerceAtLeast(1)
                    val count = kotlin.math.ceil(presentationDurationSec / segmentSeconds).toInt()
                        .coerceIn(1, 20000)
                    for (index in 0 until count) {
                        segments += resolveUrl(
                            chosen.baseUrl,
                            dashSubstitute(
                                template.media, chosen,
                                template.startNumber + index,
                                index * template.duration
                            )
                        )
                    }
                }
            }
            chosen.segmentBase || chosen.baseUrl != manifestUrl -> {
                // Single-file representation: BaseURL is the media file itself.
                segments += chosen.baseUrl
            }
        }
        return segments.distinct()
    }

    private fun dashSubstitute(template: String, rep: DashRep, number: Long, time: Long): String {
        var result = template
            .replace("\$RepresentationID\$", rep.id)
            .replace("\$Bandwidth\$", rep.bandwidth.toString())
        result = Regex("""\${'$'}Number%0(\d+)d\$""").replace(result) { match ->
            val width = match.groupValues[1].toIntOrNull() ?: 1
            number.toString().padStart(width, '0')
        }
        result = result.replace("\$Number\$", number.toString())
        result = Regex("""\${'$'}Time%0(\d+)d\$""").replace(result) { match ->
            val width = match.groupValues[1].toIntOrNull() ?: 1
            time.toString().padStart(width, '0')
        }
        result = result.replace("\$Time\$", time.toString())
        return result.replace("\$\$", "\$")
    }

    private fun parseIsoDuration(value: String): Double {
        if (value.isBlank()) return 0.0
        val match = Regex("""P(?:(\d+(?:\.\d+)?)D)?T?(?:(\d+(?:\.\d+)?)H)?(?:(\d+(?:\.\d+)?)M)?(?:(\d+(?:\.\d+)?)S)?""")
            .find(value) ?: return 0.0
        val days = match.groupValues[1].toDoubleOrNull() ?: 0.0
        val hours = match.groupValues[2].toDoubleOrNull() ?: 0.0
        val minutes = match.groupValues[3].toDoubleOrNull() ?: 0.0
        val seconds = match.groupValues[4].toDoubleOrNull() ?: 0.0
        return days * 86400 + hours * 3600 + minutes * 60 + seconds
    }

    private fun resolveVariant(
        client: OkHttpClient,
        item: DownloadItem,
        baseUrl: String,
        playlist: String
    ): Pair<String, String> {
        if (!playlist.contains("#EXT-X-STREAM-INF")) return baseUrl to playlist
        val lines = playlist.lines()
        var bestUrl: String? = null
        var bestBandwidth = -1L
        for (index in lines.indices) {
            val line = lines[index].trim()
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                val bandwidth = Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val uri = lines.drop(index + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.trim()
                if (uri != null && bandwidth >= bestBandwidth) {
                    bestBandwidth = bandwidth
                    bestUrl = resolveUrl(baseUrl, uri)
                }
            }
        }
        val variantUrl = bestUrl ?: return baseUrl to playlist
        return variantUrl to fetchText(client, item, variantUrl)
    }

    private data class HlsSegment(
        val url: String,
        val keyUrl: String? = null,
        val iv: ByteArray? = null,
        val sequence: Long = 0L
    )

    private fun parseHlsSegments(baseUrl: String, playlist: String): List<HlsSegment> {
        val segments = mutableListOf<HlsSegment>()
        var sequence = 0L
        var keyUrl: String? = null
        var keyIv: ByteArray? = null
        playlist.lines().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    sequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val method = Regex("METHOD=([^,]+)").find(line)?.groupValues?.get(1)
                        ?.trim()?.uppercase(Locale.US) ?: "NONE"
                    when (method) {
                        "NONE" -> { keyUrl = null; keyIv = null }
                        "AES-128" -> {
                            val uri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                                ?: throw IllegalStateException(tr("قائمة HLS بلا رابط مفتاح AES-128"))
                            keyUrl = resolveUrl(baseUrl, uri)
                            val ivHex = Regex("IV=0x([0-9a-fA-F]+)").find(line)?.groupValues?.get(1)
                            keyIv = ivHex?.let { hex ->
                                val padded = hex.padStart(32, '0').takeLast(32)
                                ByteArray(16) { index ->
                                    padded.substring(index * 2, index * 2 + 2).toInt(16).toByte()
                                }
                            }
                        }
                        else -> throw IllegalStateException(
                            tr("هذا البث محمي بتشفير DRM، ولا يمكن تنزيله")
                        )
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)?.let {
                        segments += HlsSegment(resolveUrl(baseUrl, it), keyUrl, keyIv, sequence)
                    }
                }
                line.isNotBlank() && !line.startsWith("#") -> {
                    segments += HlsSegment(resolveUrl(baseUrl, line), keyUrl, keyIv, sequence)
                    sequence++
                }
            }
        }
        return segments
    }

    private fun fetchBytes(client: OkHttpClient, item: DownloadItem, url: String): ByteArray {
        client.newCall(requestBuilder(item, url).build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException(tr("HTTP ${response.code} عند جلب مفتاح HLS"))
            }
            val body = response.body ?: throw IllegalStateException(tr("مفتاح HLS فارغ"))
            val bytes = body.byteStream().use { SecurityPolicy.readLimited(it, 16) }
                ?: throw IllegalStateException(tr("مفتاح HLS AES-128 غير صالح"))
            if (bytes.size != 16) throw IllegalStateException(tr("مفتاح HLS AES-128 غير صالح"))
            return bytes
        }
    }

    private fun fetchText(client: OkHttpClient, item: DownloadItem, url: String): String {
        client.newCall(requestBuilder(item, url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException(tr("HTTP ${response.code} عند قراءة قائمة البث"))
            return response.body?.string() ?: throw IllegalStateException(tr("قائمة البث فارغة"))
        }
    }

    private fun resolveUrl(base: String, relative: String): String {
        return try { URI(base).resolve(relative).toString() } catch (_: Exception) { relative }
    }

    private data class Probe(
        val totalBytes: Long,
        val supportsRange: Boolean,
        val etag: String,
        val lastModified: String,
        val fileName: String
    )

    private fun probe(client: OkHttpClient, item: DownloadItem): Probe {
        // A one-byte Range request is more reliable than HEAD on many file hosts.
        val request = requestBuilder(item).header("Range", "bytes=0-0").build()
        client.newCall(request).execute().use { response ->
            if (response.code == 403 || response.code == 405 || response.code == 416) {
                // Some signed CDNs refuse the Range probe itself while the
                // plain GET works; retry once without Range, single-stream.
                return probePlainGet(client, item, response.code)
            }
            if (!response.isSuccessful && response.code != 206) {
                throw httpFailure(
                    response.code,
                    "HTTP ${response.code}: ${response.message}",
                    SecurityPolicy.hostOf(item.url)
                )
            }
            rejectHtmlBody(item, response.header("Content-Type"))
            val contentRange = response.header("Content-Range")
            val total = contentRange?.substringAfter('/')?.toLongOrNull()
                ?: response.body?.contentLength()?.takeIf { it > 0 }
                ?: -1L
            val disposition = response.header("Content-Disposition") ?: ""
            val nameFromHeader = Regex("filename\\*=UTF-8''([^;]+)|filename=\"?([^\";]+)\"?")
                .find(disposition)?.groupValues?.firstOrNull { it.isNotBlank() && !it.contains("filename") }
            return Probe(
                totalBytes = total,
                supportsRange = response.code == 206,
                etag = response.header("ETag") ?: "",
                lastModified = response.header("Last-Modified") ?: "",
                fileName = FileTypes.sanitize(nameFromHeader ?: item.fileName)
            )
        }
    }

    private fun probePlainGet(client: OkHttpClient, item: DownloadItem, probeCode: Int): Probe {
        client.newCall(requestBuilder(item).build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw httpFailure(
                    response.code,
                    "HTTP ${response.code}: ${response.message}",
                    SecurityPolicy.hostOf(item.url)
                )
            }
            rejectHtmlBody(item, response.header("Content-Type"))
            return Probe(
                totalBytes = response.body?.contentLength()?.takeIf { it > 0 } ?: -1L,
                supportsRange = false,
                etag = response.header("ETag") ?: "",
                lastModified = response.header("Last-Modified") ?: "",
                fileName = item.fileName
            )
        }
    }

    /**
     * vc71: renditions of ONE video, bucketed by the post it came from
     * AND the video file itself. vc67 bucketed by the page only, so on a
     * page holding several videos a failed download retried another
     * post's video and the user got a file they never picked. A bucket
     * that does not name the same video is never offered.
     */
    private val videoAlternates =
        ConcurrentHashMap<String, MutableList<String>>()

    /** In-memory only: a retry happens inside one run. */
    private val triedVideoUrls =
        ConcurrentHashMap<String, MutableSet<String>>()

    fun registerVideoAlternates(sourceUrl: String, urls: List<String>) {
        val post = sourceUrl.trim().substringBefore('#')
        if (post.isBlank() || urls.isEmpty()) return
        urls.forEach { raw ->
            val clean = normalizeMediaUrl(raw)
            if (!clean.startsWith("http")) return@forEach
            val key = post + "|" + videoIdentity(clean)
            val list = videoAlternates.getOrPut(key) { mutableListOf() }
            if (clean !in list) list.add(clean)
        }
    }

    /**
     * Identity of one video file across its renditions: the numeric pair
     * in the CDN file name (the same video served at another size keeps
     * it). A URL with no numbers falls back to its file name.
     */
    private fun videoIdentity(url: String): String {
        val path = url.substringBefore('?').substringBefore('#')
        val file = path.substringAfterLast('/')
        val nums = Regex("""\d{6,}""").findAll(file).map { it.value }.toList()
        if (nums.isNotEmpty()) return nums.take(2).joinToString("_")
        return file.lowercase(Locale.US)
    }

    /** True for a row whose bytes are a video container. */
    private fun isVideoDownload(item: DownloadItem): Boolean {
        val ext = item.fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in setOf("mp4", "m4v", "mov", "webm", "mkv", "3gp", "ts")
    }

    /** Post id an item came from, for the trace. */
    private fun videoPostId(item: DownloadItem): String =
        facebookPostIdFromUrl(item.sourceUrl).ifBlank { "-" }

    /**
     * Next untried rendition of the SAME video from the SAME post, or
     * null. Different videos never share a bucket, so a failure can no
     * longer land on someone else's video.
     */
    private fun nextVideoAlternate(item: DownloadItem): String? {
        val post = item.sourceUrl.trim().substringBefore('#')
        if (post.isBlank()) return null
        val list = videoAlternates[post + "|" + videoIdentity(item.url)]
            ?: return null
        if (list.size < 2) return null
        val tried = triedVideoUrls.getOrPut(item.id) {
            java.util.Collections.synchronizedSet(mutableSetOf(item.url))
        }
        tried.add(item.url)
        return list.firstOrNull { it !in tried }
    }

    private fun isSignedCdnUrl(url: String): Boolean {
        val lower = url.lowercase()
        return isGoogleVideoUrl(url) || isTikTokCdnUrl(url) ||
            isYouTubeProxyUrl(url) ||
            lower.contains("fbcdn.net") || lower.contains("cdninstagram.com")
    }

    /** 403/404/410 on a signed link will not heal by retrying the same URL. */
    /** Short stable fingerprint of a URL, safe to write to a log. */
    private fun cleanUrlHash(url: String): String = runCatching {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(url.substringBefore('?').toByteArray(Charsets.UTF_8))
        digest.take(4).joinToString("") { String.format("%02x", it) }
    }.getOrDefault("-")

    private fun httpFailure(
        code: Int,
        detail: String,
        host: String = ""
    ): Exception {
        // vc104: these counters are the diagnosis, so they are counted
        // where the failure is actually raised.
        if (code in HTTP_COUNTED_CODES) runCatching { Perf.http(code) }
        return when (code) {
            403, 404, 410 -> LinkExpired(
                code,
                tr("انتهى الرابط — جاري التجديد") + " (HTTP $code)"
            )
            // vc104: 451 is a legal/regional block decided by the CDN, not
            // by anything the app sends. Retrying cannot change it, so the
            // row says why and ends FAILED instead of cycling.
            451 -> if (host.contains("tiktok", true)) {
                TikTokBlocked(
                    tr("تيك توك حاجب هالفيديو في بلدك أو شبكة الـVPN (HTTP 451)")
                )
            } else {
                NonRetryableDownload(
                    tr("الخادم رفض الطلب بحجب قانوني أو إقليمي (HTTP 451)")
                )
            }
            in 500..599 -> if (host.contains("altare.global", true)) {
                ServiceUnavailable(
                    tr("خدمة الوسيط رجعت خطأ مؤقت") + " (HTTP " + code + ")"
                )
            } else {
                IllegalStateException(detail)
            }
            else -> IllegalStateException(detail)
        }
    }

    /** vc88: a signed link that ran out. 403, 404 and 410 are one case. */
    private class LinkExpired(val code: Int, message: String) : Exception(message)

    /**
     * vc109 (staged): the TikTok CDN refused the file for a legal or
     * regional reason. Not final any more — the service can resolve and
     * stream the same video from its own address.
     */
    private class TikTokBlocked(message: String) : Exception(message)

    /**
     * vc109 (staged): the service itself answered wrong — a 502/503/504 or
     * a Cloudflare HTML page. That is a service fault, not "TikTok gave no
     * links", so it retries with backoff and then says so plainly.
     */
    private class ServiceUnavailable(message: String) : Exception(message)

    /** vc91: the link is about to expire mid-stream; refresh and resume. */
    private class UrlRefreshMidway : Exception("signed link near expiry")

    private fun expectsMedia(item: DownloadItem): Boolean {
        if (item.convertToAudio.isNotBlank() || item.isHls || item.isDash) return true
        val ext = item.fileName.substringAfterLast('.', "").lowercase()
        return ext in setOf(
            "mp4", "m4v", "mov", "webm", "mkv", "avi", "3gp", "ogv", "ts",
            "mp3", "m4a", "aac", "ogg", "oga", "wav", "flac", "opus"
        )
    }

    private fun rejectHtmlBody(item: DownloadItem, contentType: String?) {
        if (expectsMedia(item) && isHtmlContentType(contentType)) {
            throw NonRetryableDownload(
                tr("الخادم رجّع صفحة HTML بدل ملف الفيديو — الرابط منتهي الصلاحية ") +
                    tr("أو يحتاج تسجيل دخول. أعد الشير من التطبيق لاستخراج رابط جديد")
            )
        }
    }

    /**
     * Last gate before a download may call itself completed: sniff the
     * landed bytes so a tiny HTML error page never becomes "Instagram.mp4
     * مكتمل 892 B" again. The fake part file is removed.
     */
    /** A photo download: an image file taken from a social post page. */
    private fun isPhotoDownload(item: DownloadItem): Boolean {
        val name = item.fileName.lowercase(java.util.Locale.US)
        val photo = name.endsWith(".jpg") || name.endsWith(".jpeg") ||
            name.endsWith(".png") || name.endsWith(".webp")
        if (!photo) return false
        val src = item.sourceUrl.lowercase(java.util.Locale.US)
        return item.sourceQuality == "أصلي" || src.contains("facebook") ||
            src.contains("instagram") || src.contains("fb.watch")
    }

    /**
     * Blank placeholders (a silhouette avatar, a flat colour block) and
     * sub-300px thumbnails are Facebook chrome, not post photos.
     */
    private fun isUnusablePhoto(file: File): Boolean = runCatching {
        val bounds = android.graphics.BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth in 1..299 || bounds.outHeight in 1..299) {
            return@runCatching true
        }
        val small = android.graphics.BitmapFactory.decodeFile(
            file.absolutePath,
            android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 }
        ) ?: return@runCatching false
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        var y = 0
        while (y < small.height) {
            var x = 0
            while (x < small.width) {
                val c = small.getPixel(x, y)
                val lum = 0.299 * android.graphics.Color.red(c) +
                    0.587 * android.graphics.Color.green(c) +
                    0.114 * android.graphics.Color.blue(c)
                sum += lum
                sumSq += lum * lum
                n++
                x += 2
            }
            y += 2
        }
        runCatching { small.recycle() }
        if (n == 0) return@runCatching false
        val mean = sum / n
        val variance = (sumSq / n) - mean * mean
        variance < 4.0
    }.getOrDefault(false)

    private fun validateDownloaded(item: DownloadItem) {
        if (!expectsMedia(item)) return
        val part = partFile(item)
        val finalFile = stagingFile(item)
        val partLength = if (part.isFile) part.length() else -1L
        val finalLength = if (finalFile.isFile) finalFile.length() else -1L
        // Prefer whichever candidate is actually complete; a partial
        // final file from an interrupted copy must not hide a complete
        // .part, and a stale .part must not hide a complete final file.
        val file = when {
            item.totalBytes > 0L && partLength >= item.totalBytes -> part
            item.totalBytes > 0L && finalLength >= item.totalBytes -> finalFile
            partLength > 0L -> part
            else -> finalFile
        }
        if (!file.isFile) return
        // A post photo that is a blank placeholder (one flat colour) or
        // a UI-sized thumbnail is suspicious, but the file belongs to the
        // user: flag it and keep it.
        if (isPhotoDownload(item) && isUnusablePhoto(file)) {
            // Never delete the user's file on a guess: a solid-colour
            // frame can still be a real photo (a logo post, a dark
            // shot). Record it and leave the decision to the user.
            Diagnostics.trace(
                "dl-all",
                "photo-suspect id=" + item.id.takeLast(6) +
                    " name=" + item.fileName.take(40)
            )
        }
        val head = ByteArray(512)
        val read = runCatching {
            file.inputStream().use { input ->
                var n = 0
                while (n < head.size) {
                    val r = input.read(head, n, head.size - n)
                    if (r < 0) break
                    n += r
                }
                n
            }
        }.getOrDefault(0).coerceAtLeast(0)
        val ext = if (item.isHls) "ts" else item.fileName.substringAfterLast('.', "")
        // 1.0.19: real video, wrong extension (Iconicma): rename to
        // the detected container instead of failing after 100%.
        val detectedExt = detectedContainerExtension(head.copyOf(read))
        val aliasExts = mapOf(
            "mp4" to setOf("mp4", "m4v", "mov", "3gp", "m4a"),
            "webm" to setOf("webm", "mkv"),
            "ogv" to setOf("ogv", "ogg", "oga", "opus"),
            "avi" to setOf("avi", "wav")
        )
        if (detectedExt != null && ext.isNotBlank() &&
            ext.lowercase() !in (aliasExts[detectedExt] ?: setOf(detectedExt)) &&
            !item.isHls && !item.isDash && item.muxAudioUrl.isBlank()
        ) {
            val newName = item.fileName.substringBeforeLast('.', item.fileName) +
                "." + detectedExt
            update(item.id, persist = true) {
                it.fileName = newName
                it.localPath = File(
                    destinationDirectory(false, it.saveFolder, newName), newName
                ).absolutePath
                if (it.stagingPath.isNotBlank()) {
                    it.stagingPath = File(
                        File(it.stagingPath).parentFile, newName
                    ).absolutePath
                }
            }
            item.fileName = newName
        }
        val error = validateMediaBytes(head.copyOf(read), file.length(), ext)
        if (error != null) {
            // Never delete a large landed file on a container guess:
            // keep bytes for retry/inspection, delete only tiny/HTML.
            if (file.length() < 1024 * 1024L) runCatching { file.delete() }
            throw NonRetryableDownload(error)
        }
    }

    private fun clientFor(item: DownloadItem): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            // http -> https upgrades still follow; https -> http is
            // refused by the network interceptor below (OkHttp's
            // followSslRedirects=false would block both directions).
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .addNetworkInterceptor { chain ->
                var request = chain.request()
                val original = request.tag(OriginalHost::class.java)
                if (original != null &&
                    !request.url.host.equals(original.host, ignoreCase = true)
                ) {
                    // Redirect crossed hosts: credentials/API keys stay
                    // behind. A Cookie may follow only to a sibling CDN
                    // host on the same registrable domain, matching
                    // browser cookie scope for segment downloads.
                    val builder = request.newBuilder()
                        .removeHeader("Authorization")
                        .removeHeader("X-Api-Key")
                    if (!SecurityPolicy.sameSiteHosts(
                            original.host, request.url.host
                        )
                    ) {
                        builder.removeHeader("Cookie")
                    }
                    request = builder.build()
                }
                val response = chain.proceed(request)
                if (response.isRedirect) {
                    val location = response.header("Location")
                    val target = location?.let { request.url.resolve(it) }
                    if (request.url.scheme == "https" &&
                        target?.scheme == "http"
                    ) {
                        response.close()
                        throw IOException(
                            tr("حُظر تحويل من HTTPS إلى HTTP غير الآمن")
                        )
                    }
                }
                response
            }
        if (item.proxyHost.isNotBlank() && item.proxyPort in 1..65535) {
            builder.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(item.proxyHost, item.proxyPort)))
            if (item.proxyUsername.isNotBlank()) {
                builder.proxyAuthenticator { _, response ->
                    val credential = Credentials.basic(item.proxyUsername, item.proxyPassword)
                    if (response.request.header("Proxy-Authorization") == credential) null
                    else response.request.newBuilder().header("Proxy-Authorization", credential).build()
                }
            }
        }
        return builder.build()
    }

    private fun requestBuilder(item: DownloadItem, url: String = item.url): Request.Builder {
        val builder = Request.Builder().url(url)
            .header("User-Agent", "JaafarPrismDownload/1.0 (Android)")
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
            .tag(OriginalHost::class.java, OriginalHost(SecurityPolicy.hostOf(url)))
        // Item headers (browser User-Agent / Referer / Cookie captured
        // for the final media URL) replace the defaults via header().
        // Authorization/API keys go only to the exact host; a Cookie
        // may follow to a same-site CDN segment host (see
        // SecurityPolicy.headersForTarget).
        SecurityPolicy.headersForTarget(item.headers, item.url, url)
            .forEach { (name, value) ->
                runCatching { builder.header(name, value) }
            }
        // vc104: a stream the extraction service handed out carries its
        // own headers and sends them back exactly as issued.
        YouTubeServiceHeaders.get(url).takeIf { it.isNotBlank() }?.let { block ->
            block.split('\n').forEach { line ->
                val at = line.indexOf(':')
                if (at > 0) {
                    val name = line.substring(0, at).trim()
                    val value = line.substring(at + 1).trim()
                    if (name.isNotEmpty() && value.isNotEmpty()) {
                        runCatching { builder.header(name, value) }
                    }
                }
            }
        }
        if (item.username.isNotBlank() &&
            SecurityPolicy.sameHost(item.url, url)
        ) {
            builder.header("Authorization", Credentials.basic(item.username, item.password))
        }
        if (isYouTubeProxyUrl(url)) {
            // 1.0.22: nothing sensitive ever rides to the proxy, even
            // if an old item stored browser cookies for this host.
            builder.removeHeader("Cookie")
            builder.removeHeader("Authorization")
            builder.removeHeader("X-Api-Key")
            val hasReferer = item.headers.lines()
                .any { it.startsWith("Referer:", true) }
            if (!hasReferer && youTubeVideoId(item.sourceUrl) != null) {
                builder.header("Referer", item.sourceUrl)
            }
        }
        if (isGoogleVideoUrl(url)) {
            // The player sends the YouTube origin; a bare downloader UA
            // with no Referer/Origin is what fresh signed URLs 403 on.
            val hasReferer = item.headers.lines().any { it.startsWith("Referer:", true) }
            if (!hasReferer) {
                builder.header("Referer", item.sourceUrl.ifBlank { "https://www.youtube.com/" })
            }
            builder.header("Origin", "https://www.youtube.com")
        }
        if (isTikTokCdnUrl(url)) {
            // TikTok's CDN answers an HTML page (not the file) when the
            // request does not look like its own player: captured
            // browser UA/cookies stay, Referer is the watch page the
            // link was extracted from, Origin is TikTok itself.
            val hasUa = item.headers.lines().any { it.startsWith("User-Agent:", true) }
            if (!hasUa) builder.header("User-Agent", mobileChromeUa(appContext))
            builder.header(
                "Referer",
                if (isTikTokPageUrl(item.sourceUrl)) item.sourceUrl
                else "https://www.tiktok.com/"
            )
            builder.header("Origin", "https://www.tiktok.com")
            builder.header("Accept", "video/mp4,video/*;q=0.9,*/*;q=0.8")
            builder.header("Sec-Fetch-Dest", "video")
            builder.header("Sec-Fetch-Mode", "no-cors")
            builder.header("Sec-Fetch-Site", "cross-site")
        }
        return builder
    }

    private fun buildRanges(total: Long, connections: Int): List<Pair<Long, Long>> {
        val count = connections.coerceIn(1, 32)
        val chunk = total / count
        return List(count) { index ->
            val start = index * chunk
            val end = if (index == count - 1) total - 1 else (index + 1) * chunk - 1
            start to end
        }.filter { it.second >= it.first }
    }

    private suspend fun throttle(id: String, bytes: Int, startedAt: Long, sessionBytes: Long) {
        val item = find(id)
        val perItemLimit = item?.speedLimitBps ?: 0L
        if (perItemLimit > 0) {
            val expectedMs = sessionBytes * 1000L / perItemLimit
            val elapsed = System.currentTimeMillis() - startedAt
            if (expectedMs > elapsed) delay(min(expectedMs - elapsed, 1000L))
        }
        val globalLimit = _settings.value.globalSpeedLimitBps
        if (globalLimit > 0) {
            synchronized(this) {
                val now = System.currentTimeMillis()
                if (now - globalWindowStart >= 1000L) {
                    globalWindowStart = now
                    globalWindowBytes = 0L
                }
                globalWindowBytes += bytes
            }
            val over = synchronized(this) { globalWindowBytes - globalLimit }
            if (over > 0) delay(min(1000L, max(10L, over * 1000L / globalLimit)))
        }
    }

    private val speedSamples = ConcurrentHashMap<String, Pair<Long, Long>>()
    private val hlsKeyCache = ConcurrentHashMap<String, ByteArray>()
    private fun estimateSpeed(downloaded: Long): Long {
        // Coarse UI speed from total progress changes; exact per-connection accounting is in notifications.
        val now = System.currentTimeMillis()
        val key = "global"
        val previous = speedSamples[key]
        speedSamples[key] = now to downloaded
        if (previous == null || now <= previous.first) return 0L
        return ((downloaded - previous.second).coerceAtLeast(0L) * 1000L) / (now - previous.first)
    }

    private fun finalizeFile(item: DownloadItem) {
        val part = partFile(item)
        val target = stagingFile(item)
        target.parentFile?.mkdirs()
        val partLength = if (part.isFile) part.length() else -1L
        val targetLength = if (target.isFile) target.length() else -1L
        val partComplete = partLength > 0L &&
            (item.totalBytes <= 0L || partLength >= item.totalBytes)
        val targetComplete = targetLength > 0L &&
            (item.totalBytes <= 0L || targetLength >= item.totalBytes)

        if (targetComplete && !partComplete) {
            // Already finalized before a process death; drop any stale
            // partial .part so it can never shadow the real file.
            if (part.exists()) runCatching { part.delete() }
            return
        }
        if (!part.isFile) {
            if (target.isFile) return
            throw IllegalStateException(tr("ملف التنزيل المؤقت غير موجود"))
        }
        if (target.exists() && !target.delete()) {
            throw IllegalStateException(tr("تعذر استبدال الملف النهائي"))
        }
        if (!part.renameTo(target)) {
            // Copy fallback: only delete the .part after the copy is
            // verified byte-for-byte by length. An interrupted copy
            // leaves the complete .part for the next local finalize.
            part.copyTo(target, overwrite = true)
            if (!target.isFile || target.length() != partLength) {
                runCatching { target.delete() }
                throw IllegalStateException(tr("تعذر نقل ملف التنزيل إلى مكانه النهائي"))
            }
            part.delete()
        }
    }

    /** Public Download/<app folder> root (path only on Android 10+). */
    fun downloadDirectory(folderName: String? = null): File =
        PublicDownloads.publicRoot(
            folderName?.takeIf { it.isNotBlank() }
                ?: _settings.value.downloadFolderName
        )

    /**
     * Public destination directory for a new download:
     * Download/TRISM+/<type> (hidden file = private vault). The file
     * is staged app-specifically while downloading and published here
     * through MediaStore on completion.
     */
    fun destinationDirectory(
        hiddenFile: Boolean,
        saveFolder: String,
        fileName: String = "",
        category: String? = null
    ): File = if (hiddenFile) vaultDirectory() else {
        PublicDownloads.publicDirectory(
            saveFolder.takeIf { it.isNotBlank() }
                ?: _settings.value.downloadFolderName,
            category,
            fileName
        )
    }

    /** Current download root label for UI (custom SAF or default). */
    fun currentDownloadRootLabel(): String =
        _settings.value.customDownloadTreeLabel.ifBlank {
            downloadDirectory().absolutePath
        }

    /** Display destination incl. type folder, custom-path aware. */
    fun destinationLabel(
        hiddenFile: Boolean,
        saveFolder: String,
        fileName: String = "",
        category: String? = null
    ): String {
        if (hiddenFile) return vaultDirectory().absolutePath
        val cat = DownloadPaths.categoryFolder(category, fileName)
        val custom = _settings.value.customDownloadTreeLabel
        return if (custom.isNotBlank()) "$custom/$cat"
        else destinationDirectory(false, saveFolder, fileName, category).absolutePath
    }

    private fun stagingFile(item: DownloadItem): File =
        if (item.stagingPath.isNotBlank()) File(item.stagingPath)
        else File(item.localPath)

    private fun openItemInputStream(
        item: DownloadItem,
        source: File
    ): java.io.InputStream {
        if (source.isFile) {
            runCatching { return source.inputStream() }
        }
        return PublicDownloads.openInputStream(appContext, item.mediaUri)
            ?: throw IllegalStateException(tr("الملف غير موجود"))
    }

    /** Assign intended public path + staging path for a new item. */
    private fun assignDestination(item: DownloadItem) {
        val category = if (item.isTorrent) "تورنت" else {
            DownloadPaths.categoryFolder(item.category, item.fileName)
        }
        // The public folder is always by file type, regardless of
        // the auto-categorize display setting.
        item.category = category
        val folder = item.saveFolder.takeIf { it.isNotBlank() }
            ?: _settings.value.downloadFolderName
        item.saveFolder = DownloadPaths.appFolder(folder)
        if (item.hiddenInVault) {
            val target = uniqueTarget(
                vaultDirectory(), FileTypes.sanitize(item.fileName)
            )
            item.fileName = target.name
            item.localPath = target.absolutePath
            item.stagingPath = target.absolutePath
            return
        }
        val publicDir = destinationDirectory(
            false, item.saveFolder, item.fileName, category
        )
        val stagingDir = PublicDownloads.stagingDirectory(
            appContext, item.saveFolder, category, item.fileName
        )
        val existing = PublicDownloads.existingNames(
            appContext, item.saveFolder, category, item.fileName,
            _settings.value.customDownloadTreeUri
        ).toMutableSet()
        _items.value.forEach { other ->
            if (other.id != item.id) {
                existing += File(other.localPath).name
                if (other.stagingPath.isNotBlank()) {
                    existing += File(other.stagingPath).name
                }
            }
        }
        var name = FileTypes.sanitize(item.fileName)
        var counter = 1
        while (name in existing || File(publicDir, name).exists() ||
            File(stagingDir, name).exists() ||
            File(stagingDir, "$name.part").exists()
        ) {
            val ext = item.fileName.substringAfterLast('.', "")
            val base = item.fileName.substringBeforeLast('.', item.fileName)
            name = FileTypes.sanitize(
                if (ext.isBlank()) "$base-$counter" else "$base-$counter.$ext"
            )
            counter++
        }
        item.fileName = name
        item.localPath = File(publicDir, name).absolutePath
        item.stagingPath = File(stagingDir, name).absolutePath
    }

    private fun destinationFile(item: DownloadItem): File {
        if (item.localPath.isBlank()) assignDestination(item)
        return File(item.localPath)
    }

    private fun partFile(item: DownloadItem): File =
        File(stagingFile(item).absolutePath + ".part")

    /**
     * vc107: true when the phone is on Wi-Fi, whatever network happens to
     * be the default one. With a VPN up the active network is the VPN and
     * its capabilities do not always carry WIFI, so a Wi-Fi-only row
     * paused at 0% on a phone that was on Wi-Fi. The judgement is made on
     * the underlying transports instead: the active network first, then
     * any other validated Wi-Fi network the VPN is riding on.
     */
    private fun isWifiConnected(): Boolean {
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE)
            as ConnectivityManager
        fun wifi(caps: NetworkCapabilities?): Boolean = caps != null &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        val active = manager.activeNetwork
        val activeCaps = active?.let { manager.getNetworkCapabilities(it) }
        if (wifi(activeCaps)) return true
        val isVpn = activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        if (!isVpn) return false
        return runCatching {
            manager.allNetworks.any { net ->
                val caps = manager.getNetworkCapabilities(net) ?: return@any false
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@any false
                wifi(caps) && caps.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_VALIDATED
                )
            }
        }.getOrDefault(false)
    }

    /** vc107: one line per pause, with the network it happened on. */
    private fun tracePause(id: String, reason: String) {
        runCatching {
            val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE)
                as ConnectivityManager
            val vpn = runCatching {
                val caps = manager.activeNetwork
                    ?.let { manager.getNetworkCapabilities(it) }
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }.getOrDefault(false)
            Diagnostics.trace(
                "dl-pause",
                "id=" + id.takeLast(6) +
                    " net=wifi:" + (if (isWifiConnected()) 1 else 0) +
                    " vpn:" + (if (vpn) 1 else 0) +
                    " err=" + reason.take(120) +
                    " url=" + cleanUrlHash(find(id)?.url.orEmpty())
            )
        }
    }

    private fun ensureService() {
        // Foreground-service start can be refused by the system; that
        // must never crash a download that is otherwise fine.
        runCatching {
            val intent = Intent(appContext, DownloadService::class.java)
            ContextCompat.startForegroundService(appContext, intent)
        }
    }

    private fun stopServiceIfIdle() {
        runCatching {
            if (_items.value.none { it.isActive }) {
                appContext.stopService(Intent(appContext, DownloadService::class.java))
            }
        }
    }

    fun find(id: String): DownloadItem? = _items.value.firstOrNull { it.id == id }?.copyItem()

    private fun mutate(block: (MutableList<DownloadItem>) -> Unit) {
        synchronized(this) {
            val list = _items.value.map { it.copyItem() }.toMutableList()
            block(list)
            _items.value = list
            persistLocked(list)
        }
    }

    private fun update(id: String, persist: Boolean = true, block: (DownloadItem) -> Unit) {
        synchronized(this) {
            val list = _items.value.map { it.copyItem() }.toMutableList()
            val item = list.firstOrNull { it.id == id } ?: return
            block(item)
            // Active-time accounting: fold the running stretch into
            // activeMillis on every update (progress updates land
            // ~every 700ms, so persisted state stays accurate across
            // process death) and freeze the timer the moment the
            // item leaves DOWNLOADING/CONVERTING — failed, paused,
            // cancelled and completed items never keep counting.
            val now = System.currentTimeMillis()
            if (item.activeSince > 0L) {
                item.activeMillis += (now - item.activeSince).coerceAtLeast(0L)
                item.activeSince = 0L
            }
            if (item.isActive) item.activeSince = now
            _items.value = list
            if (persist) persistLocked(list)
        }
    }

    private fun persist() {
        synchronized(this) { persistLocked(_items.value) }
    }
    private fun persistLocked(list: List<DownloadItem>) {
        // A storage hiccup while saving state must not crash the app,
        // least of all at the completion moment.
        if (initialized) runCatching { store.saveDownloads(list) }
    }
}

// vc84: YouTube adaptive formats that carry no audio at all.
private val YOUTUBE_VIDEO_ONLY_ITAGS = setOf(
    "133", "134", "135", "136", "137", "160", "212", "213", "214", "215",
    "216", "242", "243", "244", "247", "248", "264", "266", "271", "272",
    "278", "298", "299", "302", "303", "308", "313", "315", "330", "331",
    "332", "333", "334", "335", "336", "337", "394", "395", "396", "397"
)

/**
 * vc111: true only when the row's own metadata is certain that the file
 * carries picture with no sound at all. A progressive itag holds its audio
 * inside the same bytes, an unknown itag proves nothing, and a wrong block
 * costs a download that used to work — so anything the metadata does not
 * settle goes down the normal path.
 */
internal fun DownloadItem.isCertainlyVideoOnly(): Boolean {
    if (preMergedFormat) return false
    if (muxAudioUrl.isNotBlank()) return false
    if (muxAudioItag.isNotBlank()) return false
    val itag = sourceItag.ifBlank { mediaUrlParam(url, "itag") ?: "" }
    if (youTubeItagIsProgressive(itag)) return false
    if (itag.isNotBlank() && itag in YOUTUBE_VIDEO_ONLY_ITAGS) return true
    val meta = sourceQuality.lowercase(Locale.US)
    return meta.contains("video-only") || meta.contains("video only") ||
        meta.contains("no audio") || meta.contains("بلا صوت")
}

// vc84: the statuses the comparison counts (dead signed links).
internal val HTTP_COUNTED_CODES = setOf(403, 404, 410)
