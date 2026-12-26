package com.jaafar.prismdownload

import android.content.Context
import com.frostwire.jlibtorrent.AlertListener
import com.frostwire.jlibtorrent.AnnounceEntry
import com.frostwire.jlibtorrent.Priority
import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.Sha1Hash
import com.frostwire.jlibtorrent.Sha256Hash
import com.frostwire.jlibtorrent.TorrentFlags
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.TorrentInfo
import com.frostwire.jlibtorrent.alerts.AddTorrentAlert
import com.frostwire.jlibtorrent.alerts.Alert
import com.frostwire.jlibtorrent.alerts.AlertType
import com.frostwire.jlibtorrent.alerts.SaveResumeDataAlert
import com.frostwire.jlibtorrent.alerts.TorrentAlert
import com.frostwire.jlibtorrent.alerts.TorrentErrorAlert
import com.frostwire.jlibtorrent.swig.remove_flags_t
import com.frostwire.jlibtorrent.swig.settings_pack
import com.frostwire.jlibtorrent.swig.torrent_flags_t
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class TorrentSnapshot(
    val name: String = "",
    val infoHash: String = "",
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val downloadSpeedBps: Long = 0L,
    val uploadSpeedBps: Long = 0L,
    val peers: Int = 0,
    val seeds: Int = 0,
    val files: List<String> = emptyList(),
    val fileSizes: List<Long> = emptyList(),
    val localPath: String = "",
    val finished: Boolean = false,
    val diag: String = ""
)

/**
 * Real BitTorrent engine on FrostWire jlibtorrent (MIT wrapper around
 * libtorrent; native libraries per ABI). One lazy session is shared by
 * all torrent downloads. Metadata and resume data are kept in the app's
 * private files (torrents/<id>.torrent / .resume) so magnet metadata,
 * file selection and progress survive process death. Seeding stops when
 * the selected files finish: the handle is paused at completion.
 */
object TorrentManager {
    private lateinit var appContext: Context
    private var session: SessionManager? = null
    // itemId -> last known valid info hash. NEVER a TorrentHandle: a
    // stored handle outlives its session, and the next call into it is a
    // SIGSEGV inside torrent_handle_is_valid (seen in 1.0.32).
    private val knownHashes = ConcurrentHashMap<String, String>()
    // Hashes with an add in flight: one add per hash at a time, ever.
    private val adding = ConcurrentHashMap.newKeySet<String>()
    private val addMutex = Mutex()
    private val errors = ConcurrentHashMap<String, String>()
    private val metadataSaved = ConcurrentHashMap.newKeySet<String>()
    // Which download is currently checking its files. A second checker
    // starting on top of the first is what killed the process in 1.0.31.
    private val checkingOwner = java.util.concurrent.atomic.AtomicReference<String?>(null)
    // jlibtorrent's SWIG objects are NOT thread-safe: two coroutines
    // calling resume()/status()/torrentFile() on the same handle at the
    // same time corrupt the native object. The crash signature is
    // SIGBUS inside torrent_handle_resume (shared_weak_count::lock).
    // Every libtorrent call therefore goes through this one lock.
    private val handleLock = Any()
    // One dedicated thread for every jlibtorrent call. A lock serializes
    // coroutines but still leaves a window between "is the handle
    // alive?" and the call; on one thread nothing can slip in between.
    private val torrentDispatcher = java.util.concurrent.Executors
        .newSingleThreadExecutor { runnable ->
            Thread(runnable, "trism-torrent").apply { isDaemon = true }
        }.asCoroutineDispatcher()

    private suspend fun <T> onTorrentThread(block: () -> T): T =
        withContext(torrentDispatcher) { block() }

    /**
     * The handle the session itself reports for this hash, or null.
     * Callers use it and let it go: nothing here is cached, because a
     * cached handle is exactly what crashed the app.
     */
    private fun handleHash(handle: TorrentHandle): String = runCatching {
        handle.infoHashes()?.getV1()?.toHex()?.lowercase(Locale.US)
            ?: handle.infoHashes()?.getV2()?.toHex()?.lowercase(Locale.US)
            ?: ""
    }.getOrDefault("")

    private fun sessionHandle(manager: SessionManager, hash: String): TorrentHandle? {
        if (!isValidInfoHash(hash)) return null
        val clean = hash.trim().lowercase(Locale.US)
        return runCatching {
            when (clean.length) {
                40 -> manager.find(Sha1Hash(clean))
                64 -> manager.find(Sha256Hash(clean))
                else -> null
            }
        }.getOrNull()
    }

    /** Fire-and-forget for the non-suspend callers (pause, remove, …). */
    private fun postTorrent(block: () -> Unit) {
        runCatching { torrentDispatcher.executor.execute { runCatching(block) } }
    }
    @Volatile private var sessionGeneration = 0

    private suspend fun lockIsValid(h: TorrentHandle): Boolean =
        onTorrentThread { runCatching { h.isValid }.getOrDefault(false) }

    /**
     * Alive-check and resume in one block on the torrent thread: the
     * handle cannot die between the two, which is what made the SIGBUS
     * in torrent_handle_resume possible.
     */
    private suspend fun lockResume(h: TorrentHandle): Boolean = onTorrentThread {
        if (!runCatching { h.isValid }.getOrDefault(false)) return@onTorrentThread false
        runCatching { h.resume() }
        true
    }

    private suspend fun lockPause(h: TorrentHandle) {
        onTorrentThread { runCatching { h.pause() } }
    }

    private suspend fun lockStatus(h: TorrentHandle) = onTorrentThread {
        runCatching { h.status() }.getOrNull()
    }

    private suspend fun lockTorrentFile(h: TorrentHandle) = onTorrentThread {
        runCatching { h.torrentFile() }.getOrNull()
    }

    private suspend fun lockTrackers(h: TorrentHandle): Int = onTorrentThread {
        runCatching { h.trackers().size }.getOrDefault(-1)
    }

    private suspend fun lockSavePath(h: TorrentHandle): String? = onTorrentThread {
        runCatching { h.savePath() }.getOrNull()
    }

    private suspend fun lockInfoHash(h: TorrentHandle): String = onTorrentThread {
        runCatching {
            h.infoHashes()?.getV1()?.toHex() ?: h.infoHashes()?.getV2()?.toHex()
        }.getOrNull().orEmpty()
    }

    private suspend fun lockDhtNodes(manager: SessionManager): Long = onTorrentThread {
        runCatching { manager.dhtNodes() }.getOrDefault(-1L)
    }

    private suspend fun lockReannounce(h: TorrentHandle) {
        onTorrentThread { runCatching { h.forceReannounce() } }
    }

    private suspend fun lockDhtAnnounce(h: TorrentHandle) {
        onTorrentThread { runCatching { h.forceDHTAnnounce() } }
    }

    private suspend fun lockSaveResume(h: TorrentHandle) {
        onTorrentThread { runCatching { h.saveResumeData() } }
    }

    private suspend fun lockSetLimit(h: TorrentHandle, limit: Int) {
        onTorrentThread { runCatching { h.setDownloadLimit(limit) } }
    }

    private suspend fun lockSequential(h: TorrentHandle) {
        onTorrentThread {
            runCatching { h.setFlags(torrent_flags_t.from_int(h.flags().to_int() or 0x200)) }
        }
    }

    private suspend fun lockPrioritize(h: TorrentHandle, priorities: Array<Priority>) {
        onTorrentThread { runCatching { h.prioritizeFiles(priorities) } }
    }
    private val publicTrackers = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://tracker.bittor.pw:1337/announce",
        "udp://public.popcorn-tracker.org:6969/announce",
        "udp://tracker.dler.org:6969/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://open.demonii.com:1337/announce"
    )

    private fun addPublicTrackers(info: TorrentInfo) {
        if (runCatching { info.isPrivate }.getOrDefault(false)) return
        publicTrackers.forEachIndexed { index, tracker ->
            runCatching { info.addTracker(tracker, index + 1) }
        }
    }

    /**
     * vc94: an upgrade keeps its own state — a session and handles from
     * the previous build are dropped, so the new build starts clean.
     */
    fun resetSessionForUpgrade() {
        runCatching { session?.let { runCatching { it.stopDht() } } }
        synchronized(handleLock) {
            knownHashes.clear()
            session = null
            sessionGeneration++
        }
        Diagnostics.trace("torrent", "session reset for upgrade")
    }

    private fun addTrackersToHandle(handle: TorrentHandle) = synchronized(handleLock) {
        addTrackersToHandleLocked(handle)
    }

    private fun addTrackersToHandleLocked(handle: TorrentHandle) {
        val info = runCatching { handle.torrentFile() }.getOrNull()
        if (info != null && runCatching { info.isPrivate }.getOrDefault(false)) return
        publicTrackers.forEachIndexed { index, tracker ->
            runCatching {
                val entry = AnnounceEntry(tracker)
                entry.tier((index + 1).toShort())
                handle.addTracker(entry)
            }
        }
    }

    private fun magnetWithPublicTrackers(magnet: String): String {
        val existing = magnet.lowercase(Locale.US)
        val extra = publicTrackers.filterNot { existing.contains(it.lowercase(Locale.US)) }
            .joinToString("") { "&tr=" + URLEncoder.encode(it, "UTF-8") }
        return magnet + extra
    }

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun privateDir(): File = File(appContext.filesDir, "torrents").apply { mkdirs() }

    // Ids come from persisted JSON: never let one traverse out of the
    // private torrents directory.
    private fun safeId(id: String): String =
        id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
            .ifBlank { "unknown" }

    fun torrentFile(id: String): File = File(privateDir(), "${safeId(id)}.torrent")
    private fun resumeFile(id: String): File = File(privateDir(), "${safeId(id)}.resume")

    /** All file paths a torrent declares, or null when unreadable. */
    fun torrentFilePaths(info: TorrentInfo): List<String>? = runCatching {
        val storage = info.files() ?: return@runCatching null
        (0 until storage.numFiles()).map { index ->
            runCatching { storage.filePath(index) }.getOrDefault("")
        }
    }.getOrNull()

    /**
     * A torrent is safe to add only when its name and every declared
     * file path stay inside the save directory (no ../, no absolute
     * paths). Checked before the handle is added whenever metadata is
     * already available (.torrent file / fetched bytes).
     */
    fun isSafeTorrentInfo(info: TorrentInfo): Boolean {
        if (!runCatching { info.isValid }.getOrDefault(false)) return false
        val name = runCatching { info.name() }.getOrDefault("")
        if (name.isNotBlank() && !SecurityPolicy.isSafeTorrentPath(name)) {
            return false
        }
        val paths = torrentFilePaths(info) ?: return false
        return paths.isNotEmpty() &&
            paths.all { SecurityPolicy.isSafeTorrentPath(it) }
    }

    /**
     * A torrent that cannot fit is stopped before it starts: a full disk
     * half way through a multi-GB download ends as a silent crash.
     */
    private fun requireSpaceFor(saveDirectory: File, info: TorrentInfo) {
        val size = runCatching { info.totalSize() }.getOrDefault(-1L)
        if (size > 0L) Diagnostics.requireSpace(saveDirectory, size, tr("التورنت"))
    }

    /**
     * Delete only this item's own partial data: the staging folder is
     * shared with every other torrent, so a blanket wipe would take
     * their files with it.
     */
    private fun clearOwnData(item: DownloadItem, saveDirectory: File) {
        val names = (item.torrentFiles + item.fileName)
            .filter { it.isNotBlank() }.distinct()
        names.forEach { path ->
            val child = SecurityPolicy.safeChild(saveDirectory, path) ?: return@forEach
            runCatching { child.deleteRecursively() }
            runCatching { File(child.absolutePath + ".part").delete() }
        }
        if (item.torrentFiles.size > 1) {
            val root = SecurityPolicy.safeChild(
                saveDirectory, FileTypes.sanitize(item.fileName)
            )
            if (root != null && root.absolutePath != saveDirectory.absolutePath) {
                runCatching { root.deleteRecursively() }
            }
        }
    }

    /**
     * "Start over" for one torrent: drop the handle, the resume data and
     * the partial files, so the next run adds it clean instead of
     * re-checking gigabytes of leftovers.
     */
    fun resetTorrentData(item: DownloadItem, saveDirectory: File) {
        runCatching {
            session?.let { manager ->
                val handle = runCatching { findHandle(manager, item) }.getOrNull()
                if (handle != null) {
                    postTorrent {
                        runCatching { manager.remove(handle, remove_flags_t.from_int(0)) }
                    }
                }
            }
            errors.remove(item.id)
            metadataSaved.remove(item.id)
            if (checkingOwner.get() == item.id) checkingOwner.set(null)
            clearOwnData(item, saveDirectory)
            runCatching { resumeFile(item.id).delete() }
            runCatching { torrentFile(item.id).delete() }
            Diagnostics.diag(item.id, "reset: own staging + resume cleared")
        }
    }

    /**
     * A hash worth keeping: 40 (v1) or 64 (v2) hex digits, and not the
     * all-zero placeholder jlibtorrent returns for a handle that has no
     * metadata yet. Writing a placeholder onto an item loses the
     * download for good (1.0.31 wrote hash=0000...0 after a restart).
     */
    fun isValidInfoHash(hash: String): Boolean {
        val clean = hash.trim().lowercase(Locale.US)
        if (clean.length != 40 && clean.length != 64) return false
        if (!clean.all { it in '0'..'9' || it in 'a'..'f' }) return false
        return clean.any { it != '0' }
    }

    /** Everything the add path needs, from a single TorrentInfo parse. */
    data class TorrentInspection(
        val hash: String,
        val safe: Boolean,
        val name: String,
        val totalSize: Long,
        val files: List<String>,
        val fileSizes: List<Long>
    )

    /**
     * Parse a .torrent once and answer everything at once: hash, safety,
     * name, size and file list. Parsing it three times (as the 1.0.31
     * add path did) builds three Storages and one FileStorage per file
     * on the caller's thread.
     */
    fun inspectTorrentBytes(bytes: ByteArray): TorrentInspection? = runCatching {
        val info = TorrentInfo(bytes)
        val valid = runCatching { info.isValid }.getOrDefault(false)
        val hash = runCatching {
            info.infoHashV1()?.toHex()?.lowercase(Locale.US)
                ?: info.infoHashV2()?.toHex()?.lowercase(Locale.US)
                ?: ""
        }.getOrDefault("")
        val files = torrentFilePaths(info) ?: emptyList()
        val storage = runCatching { info.files() }.getOrNull()
        val sizes = if (storage == null) emptyList() else {
            (0 until runCatching { storage.numFiles() }.getOrDefault(0)).map { index ->
                runCatching { storage.fileSize(index) }.getOrDefault(0L)
            }
        }
        TorrentInspection(
            hash = hash,
            safe = valid && files.isNotEmpty() &&
                files.all { SecurityPolicy.isSafeTorrentPath(it) },
            name = runCatching { info.name() }.getOrDefault(""),
            totalSize = runCatching { info.totalSize() }.getOrDefault(-1L),
            files = files,
            fileSizes = sizes
        )
    }.getOrNull()

    fun isSafeTorrentBytes(bytes: ByteArray): Boolean = runCatching {
        isSafeTorrentInfo(TorrentInfo(bytes))
    }.getOrDefault(false)

    fun torrentInfoHash(bytes: ByteArray): String = runCatching {
        val info = TorrentInfo(bytes)
        info.infoHashV1()?.toHex()?.lowercase(Locale.US)
            ?: info.infoHashV2()?.toHex()?.lowercase(Locale.US)
            ?: ""
    }.getOrDefault("")

    fun saveTorrentBytes(id: String, bytes: ByteArray) {
        torrentFile(id).writeBytes(bytes)
    }

    /** Display name + info-hash extracted from a magnet URI, if present. */
    fun magnetName(magnet: String): String {
        val dn = magnet.substringAfter("dn=", "").substringBefore('&')
        return runCatching { URLDecoder.decode(dn, "UTF-8") }.getOrDefault(dn)
            .ifBlank { tr("تورنت") }
    }

    fun magnetInfoHash(magnet: String): String {
        val xt = Regex("""xt=urn:(?:btih|btmh):([^&]+)""", RegexOption.IGNORE_CASE)
            .find(magnet)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        return xt.lowercase(Locale.US)
    }

    @Synchronized
    private fun ensureSession(settings: AppSettings): SessionManager {
        session?.let { existing ->
            if (existing.isRunning) {
                applyLimits(existing, settings)
                return existing
            }
        }
        val created = SessionManager()
        created.addListener(object : AlertListener {
            override fun types(): IntArray = AlertType.codes(
                AlertType.ADD_TORRENT,
                AlertType.METADATA_RECEIVED,
                AlertType.TORRENT_FINISHED,
                AlertType.TORRENT_ERROR,
                AlertType.SAVE_RESUME_DATA,
                AlertType.SAVE_RESUME_DATA_FAILED,
                AlertType.TORRENT_REMOVED
            )

            override fun alert(alert: Alert<*>) {
                runCatching { onAlert(alert) }
            }
        })
        created.start()
        // Start the DHT first thing: waiting until after the first add
        // left dhtNodes at 0 for the first seconds of every session.
        runCatching { created.startDht() }
        Diagnostics.diag(
            "session",
            "start dhtRunning=${runCatching { created.isDhtRunning() }.getOrDefault(false)} " +
                "nodes=${runCatching { created.dhtNodes() }.getOrDefault(-1L)}"
        )
        applyLimits(created, settings)
        applyMemoryLimits(created)
        // A fresh session knows none of the old handles: drop them so
        // nothing keeps calling into a dead native object.
        synchronized(handleLock) {
            knownHashes.clear()
            adding.clear()
            sessionGeneration++
        }
        session = created
        return created
    }

    /**
     * Keep libtorrent's appetite in line with a phone: the 1.0.31 crash
     * was the process running out of Java heap while one 1.7 GB torrent
     * was checking its files, so only one torrent may check at a time
     * and the disk queue is capped.
     */
    /**
     * vc89: a stable port per install. The package name decides it, so
     * TRISM+ and TRISM+ Lite never fight over one listening socket.
     */
    private fun listenPortFor(pkg: String): Int {
        val hash = pkg.fold(0) { acc, c -> (acc * 31 + c.code) and 0x7fffffff }
        return 51413 + (hash % 10000)
    }

    private fun applyMemoryLimits(manager: SessionManager) {
        runCatching { manager.maxConnections(200) }
        val pack = runCatching { manager.settings() }.getOrNull() ?: return
        // DHT, LSD, UPnP and NAT-PMP were never switched on: the diag
        // showed dht=0 in every session, so the client only ever had the
        // trackers' peers and crawled at a few hundred bytes a second.
        runCatching {
            pack.setBoolean(settings_pack.bool_types.enable_dht.swigValue(), true)
        }
        runCatching {
            pack.setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), true)
        }
        runCatching {
            pack.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), true)
        }
        runCatching {
            pack.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), true)
        }
        runCatching { pack.activeChecking(1) }
        runCatching { pack.connectionsLimit(200) }
        runCatching { pack.maxQueuedDiskBytes(16 * 1024 * 1024) }
        // No caps of our own: a user-set limit still applies below.
        runCatching { pack.uploadRateLimit(0) }
        // vc89: two installs on one phone both listen on the same port;
        // whichever starts second gets no peers and sits at 0 B with no
        // error at all. The port follows the package name, so the two
        // builds never share a socket.
        val listen = listenPortFor(runCatching { appContext.packageName }.getOrDefault(""))
        runCatching {
            pack.setString(
                settings_pack.string_types.listen_interfaces.swigValue(),
                "0.0.0.0:" + listen + ",[::]:" + listen
            )
        }
        runCatching { manager.applySettings(pack) }
        Diagnostics.trace("torrent", "listen port=" + listen)
        // Start the DHT explicitly (default routers) and confirm it runs.
        runCatching { manager.startDht() }
        Diagnostics.diag(
            "session",
            "dhtRunning=${runCatching { manager.isDhtRunning() }.getOrDefault(false)} " +
                "dhtNodes=${runCatching { manager.dhtNodes() }.getOrDefault(-1L)} " +
                "maxConnections=${runCatching { manager.maxConnections() }.getOrDefault(-1)}"
        )
    }

    private fun applyLimits(manager: SessionManager, settings: AppSettings) {
        runCatching {
            // One torrent at a time: the SIGBUS came from concurrent
            // libtorrent calls, and this keeps the surface small until
            // the lock is proven in the field.
            manager.maxActiveDownloads(1)
            manager.downloadRateLimit(
                settings.globalSpeedLimitBps.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            )
        }
    }

    private fun idForHandle(handle: TorrentHandle): String? {
        val hashes = runCatching {
            listOfNotNull(
                handle.infoHashes()?.getV1()?.toHex(),
                handle.infoHashes()?.getV2()?.toHex()
            ).map { it.lowercase(Locale.US) }
        }.getOrDefault(emptyList())
        if (hashes.isEmpty()) return null
        return Engine.items.value.firstOrNull { item ->
            item.isTorrent && item.torrentInfoHash.lowercase(Locale.US) in hashes
        }?.id
    }

    private fun onAlert(alert: Alert<*>) {
        synchronized(handleLock) { onAlertLocked(alert) }
    }

    private fun onAlertLocked(alert: Alert<*>) {
        when (alert) {
            is AddTorrentAlert -> {
                val handle = alert.handle()
                val id = idForHandle(handle)
                if (id != null) knownHashes[id] = handleHash(handle)
                val error = runCatching { alert.error() }.getOrNull()
                if (id != null && error?.isError == true && error.message().isNotBlank()) {
                    errors[id] = error.message()
                }
            }
            is SaveResumeDataAlert -> {
                val id = idForHandle(alert.handle()) ?: return
                val bytes = runCatching {
                    com.frostwire.jlibtorrent.AddTorrentParams
                        .writeResumeData(alert.params()).bencode()
                }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                    runCatching { resumeFile(id).writeBytes(bytes) }
                }
            }
            is TorrentErrorAlert -> {
                val id = idForHandle(alert.handle()) ?: return
                val message = runCatching { alert.error().message() }.getOrDefault("")
                    .ifBlank { alert.message() }
                if (message.isNotBlank()) errors[id] = message
            }
            is TorrentAlert -> {
                val handle = runCatching { alert.handle() }.getOrNull() ?: return
                val id = idForHandle(handle) ?: return
                knownHashes[id] = handleHash(handle)
                saveMetadata(id, handle)
            }
        }
    }

    @Synchronized
    private fun saveMetadata(id: String, handle: TorrentHandle) {
        // Called from the alert thread and from the download loop. One
        // at a time, and the check happens inside the lock: two
        // concurrent torrentFileWithHashes()+bencode() calls on a big
        // torrent spike the native heap.
        if (id in metadataSaved) return
        if (torrentFile(id).isFile && torrentFile(id).length() > 0L) {
            metadataSaved += id
            return
        }
        val info = runCatching { handle.torrentFileWithHashes() }.getOrNull() ?: return
        val bytes = runCatching { info.bencode() }.getOrNull() ?: return
        if (bytes.isEmpty()) return
        runCatching {
            torrentFile(id).writeBytes(bytes)
            metadataSaved += id
        }
    }

    private fun prioritiesFor(item: DownloadItem, fileCount: Int): Array<Priority> {
        if (fileCount <= 0) return emptyArray()
        if (item.torrentSelectedFiles.isEmpty()) {
            return Array(fileCount) { Priority.NORMAL }
        }
        val selected = item.torrentSelectedFiles.toSet()
        return Array(fileCount) { index ->
            if (index in selected) Priority.NORMAL else Priority.IGNORE
        }
    }

    private fun fetchTorrentBytes(item: DownloadItem): ByteArray {
        // SafeHttp: https -> http refused, cookies/credentials dropped
        // when a redirect crosses to another host.
        val fetchHeaders = mutableListOf("User-Agent" to "TRISM+/1.0 (Android)")
        fetchHeaders += SecurityPolicy.headersForTarget(
            item.headers, item.url, item.url
        )
        val connection = SafeHttp.open(
            item.url, fetchHeaders,
            connectTimeoutMs = 30_000, readTimeoutMs = 60_000
        )
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException(tr("تعذر جلب ملف التورنت: HTTP $code"))
            }
            val bytes = connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > 32 * 1024 * 1024) {
                        throw IllegalStateException(tr("ملف التورنت كبير جداً"))
                    }
                }
                out.toByteArray()
            }
            if (bytes.isEmpty()) throw IllegalStateException(tr("ملف التورنت فارغ"))
            return bytes
        } finally {
            connection.disconnect()
        }
    }

    private fun findHandle(manager: SessionManager, item: DownloadItem): TorrentHandle? {
        // Only the session knows what exists. Nothing is cached here: a
        // cached handle outlived its session in 1.0.32 and the next call
        // into it crashed inside torrent_handle_is_valid.
        sessionHandle(manager, item.torrentInfoHash)?.let { return it }
        val wantedHash = item.torrentInfoHash.lowercase(Locale.US)
            .takeIf { isValidInfoHash(it) }.orEmpty()
        if (wantedHash.isNotBlank()) return null
        val all = runCatching { manager.getTorrentHandles()?.toList().orEmpty() }
            .getOrDefault(emptyList())
        return all.firstOrNull { handle ->
            runCatching { handle.name() }.getOrDefault("") == item.fileName
        }
    }

    suspend fun download(
        item: DownloadItem,
        settings: AppSettings,
        saveDirectory: File,
        isPaused: () -> Boolean,
        onUpdate: (TorrentSnapshot) -> Unit
    ) {
        if (!settings.torrentEnabled) {
            throw IllegalStateException(tr("دعم التورنت متوقف من الإعدادات"))
        }
        errors.remove(item.id)
        if (!isValidInfoHash(item.torrentInfoHash)) {
            // Blank, or a placeholder written by an older build: recover
            // the real hash from the saved .torrent before anything uses
            // it to find or adopt a handle.
            val local = torrentFile(item.id)
            if (local.isFile && local.length() > 0L) {
                val hash = torrentInfoHash(local.readBytes())
                if (isValidInfoHash(hash)) item.torrentInfoHash = hash
            }
        }
        val manager = ensureSession(settings)
        saveDirectory.mkdirs()
        if (item.totalBytes > 0L) {
            Diagnostics.requireSpace(saveDirectory, item.totalBytes, tr("التورنت"))
        }
        val resume = resumeFile(item.id)
        val resumeSize = if (resume.isFile) resume.length() else -1L
        if (resumeSize in 0L..9L) {
            // Truncated resume data (killed while writing): drop it so
            // libtorrent does not start from a half-written state.
            runCatching { resume.delete() }
            Diagnostics.diag(item.id, "resume dropped: $resumeSize bytes")
        }
        if (!isValidInfoHash(item.torrentInfoHash)) {
            // No usable hash means the leftovers cannot be verified or
            // resumed: clear this item's own files and start clean.
            clearOwnData(item, saveDirectory)
            Diagnostics.diag(item.id, "no valid hash: own staging cleared before add")
        }
        // One checker at a time: wait for the download that is already
        // hashing, so two checks never run together.
        var waitedForChecker = 0L
        while (true) {
            val owner = checkingOwner.get()
            if (owner == null || owner == item.id) break
            if (!knownHashes.containsKey(owner)) {
                checkingOwner.compareAndSet(owner, null)
                break
            }
            if (isPaused()) throw CancellationException("paused")
            delay(1_000)
            waitedForChecker += 1_000
            if (waitedForChecker >= 600_000L) break
        }

        // Every step of the add path leaves a synced breadcrumb: the
        // process dies here with no exception and no crash file, so the
        // last line on disk names the call that kills it.
        fun crumb(text: String) = Diagnostics.trace(item.id, text)
        // True when the trackers were already put on the TorrentInfo
        // before the handle was added.
        var trackersOnInfo = false

        // Adding happens in exactly one place, at most once per hash,
        // and only when the session does not already have it.
        suspend fun addOne(): Boolean {
            var onInfo = false
            val localTorrent = torrentFile(item.id)
            when {
                localTorrent.isFile && localTorrent.length() > 0L -> {
                    crumb("TorrentInfo(file) begin bytes=${localTorrent.length()}")
                    val info = TorrentInfo(localTorrent)
                    crumb(
                        "TorrentInfo(file) done files=${runCatching { info.numFiles() }.getOrDefault(-1)} " +
                            "size=${runCatching { info.totalSize() }.getOrDefault(-1L)}"
                    )
                    crumb("isSafeTorrentInfo begin")
                    val safe = isSafeTorrentInfo(info)
                    crumb("isSafeTorrentInfo done safe=$safe")
                    if (!safe) {
                        throw IllegalStateException(
                            tr("ملف التورنت غير صالح أو يحتوي مسارات خطيرة")
                        )
                    }
                    requireSpaceFor(saveDirectory, info)
                    crumb("addPublicTrackers begin")
                    addPublicTrackers(info)
                    onInfo = true
                    crumb("addPublicTrackers done trackers=${runCatching { info.trackers().size }.getOrDefault(-1)}")
                    val resume = resumeFile(item.id).takeIf { it.isFile && it.length() > 0L }
                    crumb("manager.download(file) begin")
                    onTorrentThread {
                        manager.download(
                            info,
                            saveDirectory,
                            resume,
                            prioritiesFor(item, info.numFiles()),
                            null,
                            TorrentFlags.AUTO_MANAGED
                        )
                    }
                    crumb("manager.download(file) done")
                }
                item.url.startsWith("magnet:", true) -> {
                    crumb("manager.download(magnet) begin")
                    onTorrentThread {
                        manager.download(
                            magnetWithPublicTrackers(item.url),
                            saveDirectory,
                            TorrentFlags.AUTO_MANAGED
                        )
                    }
                    crumb("manager.download(magnet) done")
                }
                item.url.startsWith("http://", true) || item.url.startsWith("https://", true) -> {
                    crumb("fetchTorrentBytes begin")
                    val bytes = fetchTorrentBytes(item)
                    crumb("fetchTorrentBytes done bytes=${bytes.size}")
                    crumb("TorrentInfo(bytes) begin")
                    val info = TorrentInfo(bytes)
                    crumb(
                        "TorrentInfo(bytes) done files=${runCatching { info.numFiles() }.getOrDefault(-1)} " +
                            "size=${runCatching { info.totalSize() }.getOrDefault(-1L)}"
                    )
                    crumb("isSafeTorrentInfo begin")
                    val safe = isSafeTorrentInfo(info)
                    crumb("isSafeTorrentInfo done safe=$safe")
                    if (!safe) {
                        throw IllegalStateException(
                            tr("ملف التورنت غير صالح أو يحتوي مسارات خطيرة")
                        )
                    }
                    saveTorrentBytes(item.id, bytes)
                    requireSpaceFor(saveDirectory, info)
                    crumb("addPublicTrackers begin")
                    addPublicTrackers(info)
                    onInfo = true
                    crumb("addPublicTrackers done trackers=${runCatching { info.trackers().size }.getOrDefault(-1)}")
                    crumb("manager.download(url) begin")
                    onTorrentThread {
                        manager.download(
                            info,
                            saveDirectory,
                            resumeFile(item.id).takeIf { it.isFile && it.length() > 0L },
                            prioritiesFor(item, info.numFiles()),
                            null,
                            TorrentFlags.AUTO_MANAGED
                        )
                    }
                    crumb("manager.download(url) done")
                }
                else -> throw IllegalStateException(tr("رابط التورنت غير صالح"))
            }
            return onInfo
        }

        crumb("findHandle begin hash=${item.torrentInfoHash}")
        var handle = onTorrentThread { findHandle(manager, item) }
        crumb("findHandle done found=${handle != null}")
        if (handle != null) {
            knownHashes[item.id] = item.torrentInfoHash
        }
        val itemHash = item.torrentInfoHash
        if (handle == null && isValidInfoHash(itemHash) && !adding.add(itemHash)) {
            // Someone else is adding this hash right now: wait for that
            // add instead of adding a second copy (the 6-second loop).
            crumb("add skipped: add already in flight for $itemHash")
            delay(2_000)
            handle = onTorrentThread { findHandle(manager, item) }
        }
        if (handle == null) {
            addMutex.withLock {
                val inSession = onTorrentThread { sessionHandle(manager, itemHash) }
                if (inSession != null) {
                    handle = inSession
                    knownHashes[item.id] = itemHash
                    crumb("add skipped: session already has it")
                } else {
                    crumb("add begin hash=$itemHash")
                    try {
                        trackersOnInfo = addOne()
                    } finally {
                        if (isValidInfoHash(itemHash)) adding.remove(itemHash)
                    }
                }
            }
        }

        crumb("findHandle(after add) begin")
        val addedHandle = onTorrentThread { findHandle(manager, item) }
        crumb("findHandle(after add) done found=${addedHandle != null}")
        addedHandle?.let { added ->
            knownHashes[item.id] = item.torrentInfoHash
            // The trackers are already on the info when the .torrent
            // came from a file or a URL: re-adding them here doubles the
            // announce traffic for nothing. The peer-search fallback
            // below still adds them when peers stay at zero.
            if (!trackersOnInfo) {
                crumb("addTrackersToHandle begin")
                addTrackersToHandle(added)
                crumb("addTrackersToHandle done")
            }
            crumb("forceReannounce begin")
            lockReannounce(added)
            crumb("forceReannounce done")
            crumb("forceDHTAnnounce begin")
            lockDhtAnnounce(added)
            crumb("forceDHTAnnounce done")
        }
        Diagnostics.diag(
            item.id,
            "add hash=${item.torrentInfoHash} dir=${saveDirectory.absolutePath} " +
                "free=${runCatching { saveDirectory.usableSpace }.getOrDefault(-1L)} " +
                Diagnostics.memoryLine()
        )
        var prioritiesApplied = false
        var lastPeerSearchAt = 0L
        var lastDiagAt = 0L
        var spaceChecked = false
        // Metadata cache: read once, never per poll.
        var cachedFiles: List<String>? = null
        var cachedSizes: List<Long>? = null
        var cachedName = ""
        var cachedTotal = -1L
        var pathsChecked = false
        var firstLoop = true
        var loopCount = 0
        var resumed = false
        var resumeAttempts = 0
        var inactiveSince = 0L
        var stallLogged = false
        var dhtRetried = false
        while (true) {
            if (isPaused()) {
                pause(item)
                throw CancellationException("paused")
            }
            errors[item.id]?.let { message ->
                Diagnostics.diag(item.id, "error $message")
                throw IllegalStateException(tr("خطأ في التورنت: $message"))
            }
            if (firstLoop) crumb("loop1 start")
            if (handle == null) handle = onTorrentThread { findHandle(manager, item) }
            val current = handle
            if (current == null) {
                onUpdate(TorrentSnapshot(name = item.fileName, infoHash = item.torrentInfoHash))
                delay(1_000)
                continue
            }
            loopCount++
            val alive = lockIsValid(current)
            if (!alive) {
                // The native object died (session restart, removal):
                // forget it and let the loop re-find or re-add.
                knownHashes.remove(item.id)
                Diagnostics.diag(item.id, "handle invalid: re-find next tick")
                handle = null
                delay(1_000)
                continue
            }
            knownHashes[item.id] = item.torrentInfoHash
            val peersNow = runCatching { lockStatus(current)?.numPeers() }.getOrDefault(0)
            val nowMs = System.currentTimeMillis()
            if (peersNow == 0 && nowMs - lastPeerSearchAt >= 20_000L) {
                lastPeerSearchAt = nowMs
                android.util.Log.i(
                    "TRISM-Torrent",
                    "diag id=${item.id} hash=${item.torrentInfoHash} peers=$peersNow " +
                        "dhtNodes=${lockDhtNodes(manager)} " +
                        "trackers=${lockTrackers(current)}"
                )
                addTrackersToHandle(current)
                lockReannounce(current)
                lockDhtAnnounce(current)
            }
            val effectiveLimit = listOf(item.speedLimitBps, settings.globalSpeedLimitBps)
                .filter { it > 0L }.minOrNull() ?: 0L
            lockSetLimit(
                current,
                effectiveLimit.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            )
            if (settings.sequentialDownload) {
                // libtorrent torrent_flags::sequential_download.
                lockSequential(current)
            }
            if (firstLoop) crumb("loop1 status begin")
            val status = lockStatus(current)
            if (firstLoop) crumb("loop1 status done null=${status == null}")
            if (status == null) {
                delay(1_000)
                continue
            }
            val errorCode = runCatching { status.errorCode() }.getOrNull()
            if (errorCode?.isError == true && errorCode.message().isNotBlank()) {
                throw IllegalStateException(tr("خطأ في التورنت: ${errorCode.message()}"))
            }
            val wanted = runCatching { status.totalWanted() }.getOrDefault(-1L)
            val wantedDone = runCatching { status.totalWantedDone() }.getOrDefault(0L)
            // Metadata is read ONCE per torrent (and again only when the
            // total size changes): every torrentFile() call builds a new
            // native TorrentInfo, a Storage and one FileStorage per file,
            // and repeating that every poll is what killed 1.0.31.
            if (cachedFiles == null || cachedTotal != wanted) {
                if (firstLoop) crumb("loop1 torrentFile begin")
                val info = lockTorrentFile(current)
                if (firstLoop) crumb("loop1 torrentFile done null=${info == null}")
                // vc94: the log stopped here every time. This line says
                // whether the parsed torrent is usable at all.
                if (firstLoop) {
                    crumb(
                        "loop1 valid=" + runCatching { info?.isValid }.getOrNull() +
                            " name=" + runCatching { info?.name() }.getOrNull() +
                            " err=" + runCatching { info?.isValid }
                                .exceptionOrNull()?.javaClass?.simpleName
                    )
                }
                if (info != null &&
                    runCatching { info.isValid }.getOrDefault(false)
                ) {
                    // Magnet metadata arrives after the handle is added:
                    // as soon as paths are known, refuse the torrent
                    // (paused, never resumed) if one would escape the
                    // save folder.
                    // One Storage read serves both the safety check and
                    // the file list: the 1.0.31 loop built two.
                    if (firstLoop) crumb("loop1 file loop begin")
                    val fileList = mutableListOf<String>()
                    val sizeList = mutableListOf<Long>()
                    val storage = runCatching { info.files() }.getOrNull()
                    if (storage != null) {
                        for (index in 0 until runCatching { storage.numFiles() }.getOrDefault(0)) {
                            fileList += runCatching { storage.filePath(index) }
                                .getOrDefault("file-${index + 1}")
                            sizeList += runCatching { storage.fileSize(index) }
                                .getOrDefault(0L)
                        }
                    }
                    if (!pathsChecked) {
                        pathsChecked = true
                        if (fileList.isNotEmpty() &&
                            fileList.any { !SecurityPolicy.isSafeTorrentPath(it) }
                        ) {
                            lockPause(current)
                            throw IllegalStateException(
                                tr("التورنت يحتوي مسارات خطيرة، أُوقف ولم يُنزَّل")
                            )
                        }
                    }
                    if (firstLoop) crumb("loop1 file loop done files=${fileList.size}")
                    if (fileList.isNotEmpty()) {
                        cachedFiles = fileList
                        cachedSizes = sizeList
                        cachedName = runCatching { info.name() }.getOrDefault("")
                        cachedTotal = wanted
                        saveMetadata(item.id, current)
                        Diagnostics.diag(
                            item.id,
                            "metadata files=${fileList.size} total=$wanted"
                        )
                    }
                }
            }
            val files = cachedFiles ?: emptyList()
            val sizes = cachedSizes ?: emptyList()
            if (!prioritiesApplied && files.isNotEmpty()) {
                if (firstLoop) crumb("loop1 prioritize begin")
                lockPrioritize(current, prioritiesFor(item, files.size))
                if (firstLoop) crumb("loop1 prioritize done")
                prioritiesApplied = true
            }
            val name = runCatching { status.name() }.getOrDefault("")
                .ifBlank { cachedName }
                .ifBlank { item.fileName }
            val finished = runCatching { status.isFinished }.getOrDefault(false) ||
                (wanted > 0L && wantedDone >= wanted)
            // The size is only final once metadata is in: check the disk
            // against the real total before the first byte is written.
            if (!spaceChecked && wanted > 0L) {
                spaceChecked = true
                if (!Diagnostics.hasSpace(saveDirectory, wanted)) {
                    lockPause(current)
                    Diagnostics.diag(item.id, "no-space wanted=$wanted")
                    Diagnostics.requireSpace(saveDirectory, wanted, tr("التورنت"))
                }
            }
            val stateName = runCatching { status.state().name }.getOrDefault("?")
            if (loopCount <= 2 && !dhtRetried &&
                !runCatching { manager.isDhtRunning() }.getOrDefault(true)
            ) {
                dhtRetried = true
                crumb("dht not running at loop=$loopCount: retry startDht")
                runCatching { manager.startDht() }
                Diagnostics.diag(
                    item.id,
                    "dht retry nodes=${runCatching { manager.dhtNodes() }.getOrDefault(-1L)}"
                )
            }
            // Resume after the add, but the first call can land before
            // libtorrent has the handle ready and is lost (the download
            // sat at 0/0 until the user paused and resumed by hand). Retry
            // only while it stays inactive, at most 3 times per hash:
            // calling resume every tick gave a dead handle a hundred
            // chances a minute to crash us.
            val rateNow = runCatching { status.downloadRate() }.getOrDefault(0)
            val inactive = stateName.contains("PAUSED", ignoreCase = true) ||
                stateName.contains("QUEUED", ignoreCase = true) || rateNow == 0
            if (inactive) {
                if (inactiveSince == 0L) inactiveSince = System.currentTimeMillis()
            } else {
                inactiveSince = 0L
                resumeAttempts = 0
            }
            val stalledFor = if (inactiveSince == 0L) 0L
            else System.currentTimeMillis() - inactiveSince
            val wantResume = !resumed || stalledFor >= 3_000L
            if (wantResume && resumeAttempts < 3) {
                resumeAttempts++
                crumb(
                    "resume begin loop=$loopCount attempt=$resumeAttempts " +
                        "state=$stateName rate=$rateNow stalled=$stalledFor"
                )
                resumed = lockResume(current)
                crumb("resume done loop=$loopCount ok=$resumed")
                inactiveSince = System.currentTimeMillis()
            } else if (stalledFor >= 3_000L && resumeAttempts >= 3 && !stallLogged) {
                stallLogged = true
                crumb("resume gave up after $resumeAttempts attempts state=$stateName")
                Diagnostics.diag(
                    item.id,
                    "stalled after $resumeAttempts resumes state=$stateName rate=$rateNow"
                )
            }
            if (stateName.contains("CHECKING", ignoreCase = true)) {
                checkingOwner.compareAndSet(null, item.id)
            } else if (checkingOwner.get() == item.id) {
                checkingOwner.set(null)
            }
            if (firstLoop) crumb("loop1 diag begin")
            val diagNow = System.currentTimeMillis()
            // vc96: 3s of torrent state per row was a lot of file work on
            // a phone. Fifteen seconds, and only while diagnostics are on.
            if (diagNow - lastDiagAt >= 15_000L && Diagnostics.isEnabled()) {
                lastDiagAt = diagNow
                // vc92: the same facts in the plain trace file, so a
                // torrent that never starts can be read without the diag
                // stream.
                runCatching {
                    Diagnostics.trace(
                        "torrent",
                        "state=" + stateName +
                            " peers=" + runCatching { status.numPeers() }.getOrDefault(0) +
                            " seeds=" + runCatching { status.numSeeds() }.getOrDefault(0) +
                            " dht=" + lockDhtNodes(manager) +
                            " meta=" + (if (cachedFiles != null) 1 else 0) +
                            " trk=" + lockTrackers(current) +
                            " done=" + runCatching { status.totalDone() }.getOrDefault(0L) +
                            " id=" + item.id.takeLast(6)
                    )
                }
                Diagnostics.diag(
                    item.id,
                    "state=$stateName " +
                        "meta=${cachedFiles != null} " +
                        "trk=${lockTrackers(current)} " +
                        "dht=${lockDhtNodes(manager)} " +
                        "peers=${runCatching { status.numPeers() }.getOrDefault(0)} " +
                        "seeds=${runCatching { status.numSeeds() }.getOrDefault(0)} " +
                        "done=$wantedDone/$wanted " +
                        "totalDone=${runCatching { status.totalDone() }.getOrDefault(0L)} " +
                        "pieces=${runCatching { status.numPieces() }.getOrDefault(-1)}/" +
                        "have=${runCatching { status.pieces()?.count() }.getOrDefault(-1)} " +
                        "rate=${runCatching { status.downloadRate() }.getOrDefault(0)} " +
                        "up=${runCatching { status.uploadRate() }.getOrDefault(0)} " +
                        "conn=${runCatching { status.numConnections() }.getOrDefault(0)} " +
                        "peerInfo=${runCatching { current.peerInfo()?.size }.getOrDefault(-1)} " +
                        Diagnostics.memoryLine() + " " + Diagnostics.nativeLine()
                )
            }
            if (firstLoop) crumb("loop1 diag done")
            if (firstLoop) crumb("loop1 savePath begin")
            val savePath = lockSavePath(current) ?: saveDirectory.absolutePath
            val saveDirFile = File(savePath)
            val localPath = when {
                files.size == 1 ->
                    SecurityPolicy.safeChild(saveDirFile, files.first())
                        ?.absolutePath
                        ?: File(saveDirFile, FileTypes.sanitize(name)).absolutePath
                else -> File(saveDirFile, FileTypes.sanitize(name)).absolutePath
            }
            if (firstLoop) crumb("loop1 infoHashes begin")
            val hash = lockInfoHash(current).ifBlank { item.torrentInfoHash }
                .let { if (isValidInfoHash(it)) it else item.torrentInfoHash }
            if (firstLoop) crumb("loop1 onUpdate begin")
            onUpdate(
                TorrentSnapshot(
                    name = name,
                    infoHash = hash.orEmpty(),
                    totalBytes = if (wanted > 0L) wanted else -1L,
                    downloadedBytes = wantedDone.coerceAtLeast(0L),
                    downloadSpeedBps = runCatching { status.downloadRate().toLong() }.getOrDefault(0L),
                    uploadSpeedBps = runCatching { status.uploadRate().toLong() }.getOrDefault(0L),
                    peers = runCatching { status.numPeers() }.getOrDefault(0),
                    seeds = runCatching { status.numSeeds() }.getOrDefault(0),
                    files = files,
                    fileSizes = sizes,
                    localPath = localPath,
                    finished = finished,
                    diag = "state=${runCatching { status.state().name }.getOrDefault("?")} " +
                        "meta=${cachedFiles != null} trk=${lockTrackers(current)} " +
                        "dht=${lockDhtNodes(manager)} " +
                        "peers=${runCatching { status.numPeers() }.getOrDefault(0)} " +
                        "seeds=${runCatching { status.numSeeds() }.getOrDefault(0)} " +
                        "down=${runCatching { status.downloadRate() }.getOrDefault(0)}"
                )
            )
            if (firstLoop) {
                crumb("loop1 onUpdate done")
                firstLoop = false
            }
            if (finished) {
                if (checkingOwner.get() == item.id) checkingOwner.set(null)
                Diagnostics.diag(item.id, "finished done=$wantedDone/$wanted")
                lockSaveResume(current)
                // Stop seeding at completion; the user asked for a
                // downloader, and the completed file stays on disk.
                lockPause(current)
                return
            }
            delay(1_700)
        }
    }

    fun pause(item: DownloadItem) {
        val manager = session ?: return
        val handle = runCatching { findHandle(manager, item) }.getOrNull() ?: return
        // Same thread as every other native call.
        postTorrent {
            runCatching { handle.saveResumeData() }
            runCatching { handle.pause() }
        }
    }

    fun setFileSelected(item: DownloadItem, index: Int, selected: Boolean) {
        val manager = session ?: return
        val handle = runCatching { findHandle(manager, item) }.getOrNull() ?: return
        postTorrent {
            runCatching {
                handle.filePriority(index, if (selected) Priority.NORMAL else Priority.IGNORE)
            }
        }
    }

    fun remove(item: DownloadItem, deleteData: Boolean) {
        val manager = session
        val handle = manager?.let { runCatching { findHandle(it, item) }.getOrNull() }
        knownHashes.remove(item.id)
        if (isValidInfoHash(item.torrentInfoHash)) adding.remove(item.torrentInfoHash)
        if (checkingOwner.get() == item.id) checkingOwner.set(null)
        runCatching { resumeFile(item.id).delete() }
        runCatching { torrentFile(item.id).delete() }
        Diagnostics.diag(item.id, "remove: hash+resume+staging cleared")
        // libtorrent's delete_files is trusted only when every known
        // torrent path is safe and the local path sits inside the
        // app's own roots. Otherwise the handle is removed without
        // the delete flag and only the guarded local path is deleted.
        val pathsKnownSafe = item.torrentFiles.isNotEmpty() &&
            item.torrentFiles.all { SecurityPolicy.isSafeTorrentPath(it) }
        val localFile = File(item.localPath)
        val localSafe = item.localPath.isNotBlank() &&
            Engine.isSafeDeleteTarget(localFile)
        val libtorrentDelete = deleteData && pathsKnownSafe && localSafe
        if (manager != null && handle != null) {
            postTorrent {
                runCatching {
                    // libtorrent remove_flags::delete_files == 1.
                    manager.remove(
                        handle,
                        remove_flags_t.from_int(if (libtorrentDelete) 1 else 0)
                    )
                }
            }
        }
        if (deleteData && !libtorrentDelete && localSafe) {
            runCatching { localFile.deleteRecursively() }
        }
        errors.remove(item.id)
        metadataSaved.remove(item.id)
        runCatching { torrentFile(item.id).delete() }
        runCatching { resumeFile(item.id).delete() }
    }
}
