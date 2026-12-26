package com.jaafar.prismdownload

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Field diagnostics for the torrent crash hunt.
 *
 * Reports are kept in the app-private files/logs directory and mirrored to
 * Download/TRISM+/مستندات/سجلات. The in-app email action is user-initiated
 * and shows a warning before opening the email/share chooser.
 *
 *   crash-<timestamp>.txt  uncaught exception: stack, memory, last diag lines
 *   anr-<timestamp>.txt    main thread stalled: its stack, memory
 *   diag-<id>.log          torrent state, one line per second (rolling)
 *
 * Nothing here touches the download itself, and every entry point
 * swallows its own failures: diagnostics must never cause a crash.
 */
object Diagnostics {
    private const val CHANNEL = "diagnostics"
    private const val CRASH_NOTIFICATION_ID = 7101
    private const val DIAG_TAIL_LINES = 40
    private const val PRIVATE_ROTATE_BYTES = 200_000L
    private const val PUBLIC_ROTATE_BYTES = 200_000L
    private const val PENDING_MAX_CHARS = 64_000
    private const val MAX_SHARE_LOG_FILES = 40
    private const val MAX_SHARE_BYTES = 10L * 1024L * 1024L
    private const val PUBLIC_RELATIVE = "Download/TRISM+/مستندات/سجلات"
    const val DEVELOPER_EMAIL = "ghapep@gmail.com"
    private const val STALL_TICK_MS = 2_000L
    private const val STALL_REPORT_MS = 8_000L
    private const val STALL_REPEAT_MS = 30_000L
    private const val STALL_INTERACTION_WINDOW_MS = 60_000L
    private const val MB = 1_048_576L

    @Volatile private var appContext: Context? = null
    private val publicUris = ConcurrentHashMap<String, Uri>()
    private val pending = ConcurrentHashMap<String, String>()
    private val logWriteLock = Any()
    private val stampFormat = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
    private val clockFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    /**
     * vc96: the trace is off unless the user asks for it. Every line used
     * to open a file, write it, flush and fsync it — twice, private and
     * public — which is what made the app crawl on a phone.
     */
    @Volatile private var diagnosticsEnabled = false
    private val pending = java.util.concurrent.ConcurrentHashMap<String, StringBuilder>()
    @Volatile private var flushThread: Thread? = null

    fun isEnabled(): Boolean = diagnosticsEnabled

    fun setEnabled(context: Context, on: Boolean) {
        diagnosticsEnabled = on
        runCatching {
            context.applicationContext
                .getSharedPreferences("trism-boot", Context.MODE_PRIVATE)
                .edit().putBoolean("diagnostics", on).apply()
        }
        if (on) startFlushThread()
    }

    private fun startFlushThread() {
        if (flushThread?.isAlive == true) return
        flushThread = Thread {
            while (true) {
                runCatching { Thread.sleep(5_000L) }
                runCatching { flushPendingToDisk() }
            }
        }.apply { isDaemon = true; name = "trism-diag-flush" }
        flushThread?.start()
    }

    /** One write per file per five seconds, no fsync per line. */
    private fun flushPendingToDisk() {
        if (pending.isEmpty()) return
        val batch = mutableMapOf<String, String>()
        for (key in pending.keys.toList()) {
            val buf = pending.remove(key) ?: continue
            if (buf.isEmpty()) continue
            batch[key] = buf.toString()
        }
        if (batch.isEmpty()) return
        synchronized(logWriteLock) {
            val dir = runCatching { logsDir() }.getOrNull() ?: return
            batch.forEach { (name, text) ->
                runCatching {
                    FileOutputStream(File(dir, name), true).use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                }
                runCatching { publicAppend(name, text) }
            }
        }
    }

    private fun queueLine(name: String, line: String) {
        val buf = pending.getOrPut(name) { StringBuilder() }
        synchronized(buf) {
            buf.append(line)
            // A burst must not grow without bound before the next flush.
            if (buf.length > 64 * 1024) {
                val text = buf.toString()
                buf.setLength(0)
                runCatching {
                    synchronized(logWriteLock) {
                        val dir = logsDir() ?: return@runCatching
                        FileOutputStream(File(dir, name), true).use { out ->
                            out.write(text.toByteArray(Charsets.UTF_8))
                            out.flush()
                        }
                    }
                }
            }
        }
    }

    /** Called once from Application.onCreate, before anything else. */
    fun init(context: Context) {
        runCatching {
            appContext = context.applicationContext
            diagnosticsEnabled = runCatching {
                context.applicationContext
                    .getSharedPreferences("trism-boot", Context.MODE_PRIVATE)
                    .getBoolean("diagnostics", false)
            }.getOrDefault(false)
            if (diagnosticsEnabled) startFlushThread()
            // Only the crash handler belongs on the cold-start path.
            // The log directory, the public mirror and the stall watch
            // are file and MediaStore work: on the main thread they put
            // a black frame in front of the first screen.
            installCrashHandler()
            Thread {
                runCatching {
                    logsDir()
                    retryPublicLogs()
                    startStallWatch()
                }
            }.apply { isDaemon = true }.start()
        }
    }

    @Volatile private var processStartMs = 0L

    /** Called first thing in Application.onCreate. */
    fun markProcessStart() {
        if (processStartMs == 0L) processStartMs = System.currentTimeMillis()
    }

    /** Cold start up to the first drawn frame, once per process. */
    fun logColdStart() {
        val start = processStartMs
        if (start <= 0L) return
        processStartMs = 0L
        val ms = System.currentTimeMillis() - start
        trace("startup", "cold start ms=" + ms)
    }

    fun logsPath(): String = PUBLIC_RELATIVE

    private fun logsDir(): File? {
        val ctx = appContext ?: return null
        return File(ctx.filesDir, "logs").apply { runCatching { mkdirs() } }
    }

    private fun stamp(): String = synchronized(stampFormat) { stampFormat.format(Date()) }

    private fun clock(): String = synchronized(clockFormat) { clockFormat.format(Date()) }

    fun memoryLine(): String {
        val runtime = Runtime.getRuntime()
        return "mem max=${runtime.maxMemory() / MB}MB " +
            "total=${runtime.totalMemory() / MB}MB " +
            "used=${(runtime.totalMemory() - runtime.freeMemory()) / MB}MB " +
            "free=${runtime.freeMemory() / MB}MB"
    }

    /**
     * Java heap says nothing about a native crash: the native heap size
     * and the core count tell an OOM in libtorrent's own allocations
     * apart from the system killing the process.
     */
    fun nativeLine(): String {
        val cores = runCatching { Runtime.getRuntime().availableProcessors() }.getOrDefault(-1)
        val allocated = runCatching { Debug.getNativeHeapAllocatedSize() }.getOrDefault(-1L)
        val nativeSize = runCatching { Debug.getNativeHeapSize() }.getOrDefault(-1L)
        val javaTotal = Runtime.getRuntime().totalMemory() / MB
        return "cores=$cores nativeAlloc=${allocated / 1024}KB " +
            "nativeSize=${nativeSize / 1024}KB javaTotal=${javaTotal}MB"
    }

    private fun appVersion(): String = runCatching {
        val ctx = appContext ?: return@runCatching "?"
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        "${info.versionName} ($code)"
    }.getOrDefault("?")

    private fun deviceLine(): String =
        "${Build.MANUFACTURER} ${Build.MODEL} sdk=${Build.VERSION.SDK_INT}"

    // ---------------------------------------------------------------- crash

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val name = runCatching { writeReport("crash", thread.name, error) }.getOrNull()
            if (name != null) runCatching { notifyReport(name) }
            // Keep the platform's own behaviour after our record is on
            // disk: the system still shows "the app stopped".
            if (previous != null) {
                previous.uncaughtException(thread, error)
            }
        }
    }

    /**
     * A handled error that still matters in the field (an OOM caught by
     * the download runner, a torrent error). Same shape as a crash so
     * one reader handles both.
     */
    fun reportError(tag: String, error: Throwable?) {
        runCatching { writeReport(tag, Thread.currentThread().name, error) }
    }

    private fun writeReport(kind: String, threadName: String, error: Throwable?): String? {
        val name = "$kind-${stamp()}.txt"
        val trace = StringWriter().also { writer ->
            runCatching { error?.printStackTrace(PrintWriter(writer)) }
        }.toString()
        val body = buildString {
            appendLine("TRISM+ $kind report")
            appendLine("time=${Date()}")
            appendLine("app=${appVersion()}")
            appendLine("device=${deviceLine()}")
            appendLine("thread=$threadName")
            appendLine(memoryLine())
            appendLine(nativeLine())
            appendLine("error=${error?.javaClass?.name ?: "(none)"}")
            appendLine("message=${error?.message ?: ""}")
            appendLine("--- stack ---")
            appendLine(trace.ifBlank { "(no java stack: native crash or no throwable)" })
            appendLine("--- last diag ---")
            append(lastDiagTail())
        }
        writeWhole(name, body)
        return name
    }

    /**
     * Java cannot catch SIGSEGV, so the useful evidence for a native
     * crash is the state right before it: the tail of the newest diag
     * log, written every second by the torrent loop.
     */
    private fun lastDiagTail(): String = runCatching {
        val dir = logsDir() ?: return@runCatching ""
        val newest = dir.listFiles { file ->
            file.isFile && file.name.startsWith("diag-") && file.name.endsWith(".log")
        }?.maxByOrNull { it.lastModified() } ?: return@runCatching ""
        val lines = newest.readLines().takeLast(DIAG_TAIL_LINES)
        buildString {
            appendLine("# ${newest.name}")
            lines.forEach { appendLine(it) }
        }
    }.getOrDefault("")

    /**
     * A main thread that stops answering is the other silent death: the
     * watchdog records what the main thread was doing, and lets the
     * process continue.
     */
    @Volatile private var lastInteractionMs = 0L

    /** Called from the UI on every user interaction. */
    fun noteInteraction() {
        lastInteractionMs = System.currentTimeMillis()
    }

    /**
     * A stalled main thread only matters while the user is looking at
     * the app: a paused activity, a backgrounded WebView or a sleeping
     * process produces hours of "stall" that is not an ANR at all.
     */
    private fun userIsWaiting(): Boolean {
        val ctx = appContext ?: return false
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastInteractionMs > STALL_INTERACTION_WINDOW_MS) return false
        val foreground = runCatching {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE)
                as? android.app.ActivityManager ?: return@runCatching false
            val procs = am.runningAppProcesses ?: return@runCatching false
            procs.any {
                it.processName == ctx.packageName &&
                    it.importance <= android.app.ActivityManager
                        .RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
            }
        }.getOrDefault(false)
        return foreground
    }

    private fun startStallWatch() {
        val mainLooper = Looper.getMainLooper() ?: return
        val handler = Handler(mainLooper)
        val lastAck = AtomicLong(System.currentTimeMillis())
        val tick = object : Runnable {
            override fun run() {
                lastAck.set(System.currentTimeMillis())
                runCatching { handler.postDelayed(this, STALL_TICK_MS) }
            }
        }
        handler.postDelayed(tick, STALL_TICK_MS)
        val watcher = Thread({
            var reportedAt = 0L
            while (true) {
                runCatching { Thread.sleep(STALL_TICK_MS) }
                val stalledFor = System.currentTimeMillis() - lastAck.get()
                val nowMs = System.currentTimeMillis()
                if (stalledFor >= STALL_REPORT_MS && nowMs - reportedAt >= STALL_REPEAT_MS &&
                    userIsWaiting()
                ) {
                    reportedAt = nowMs
                    runCatching {
                        val mainThread = mainLooper.thread
                        val stack = mainThread?.stackTrace
                            ?.joinToString("\n") { "    at $it" }
                            .orEmpty()
                        writeWhole(
                            "anr-${stamp()}.txt",
                            buildString {
                                appendLine("TRISM+ main-thread stall report")
                                appendLine("time=${Date()}")
                                appendLine("app=${appVersion()}")
                                appendLine("device=${deviceLine()}")
                                appendLine("stalledMs=$stalledFor")
                                appendLine(memoryLine())
                                appendLine(nativeLine())
                                appendLine("--- main stack ---")
                                appendLine(stack.ifBlank { "(empty)" })
                                appendLine("--- last diag ---")
                                append(lastDiagTail())
                            }
                        )
                    }
                }
            }
        }, "trism-stall-watch")
        watcher.isDaemon = true
        watcher.start()
    }

    private fun notifyReport(fileName: String) {
        val ctx = appContext ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                ctx, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = ctx.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                tr("سجلات التشخيص"),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = tr("تقارير أخطاء التطبيق")
            }
        )
        val text = tr("حُفظ تقرير التشخيص في Download/TRISM+/مستندات/سجلات")
        val notification = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(tr("توقف TRISM+ بسبب خطأ"))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        manager.notify(CRASH_NOTIFICATION_ID, notification)
    }

    // ----------------------------------------------------------------- diag

    /** One line of torrent state, only while diagnostics are on. */
    fun diag(id: String, text: String) {
        if (!diagnosticsEnabled) return
        queueLine("diag-${safe(id)}.log", "${clock()} $text\n")
    }

    /**
     * A breadcrumb for the add path: written and fsynced on the spot, so
     * a process that dies with no exception still leaves its last step
     * on disk. Buffered writes would lose exactly the line that matters.
     */
    fun trace(id: String, text: String) {
        // vc96: off by default, and buffered when on. The old path did a
        // private write, an fsync and a public mirror per line.
        if (!diagnosticsEnabled) return
        queueLine("trace-${safe(id)}.log", "${clock()} trace $text\n")
    }

    /** A line that must reach disk even with diagnostics off. */
    fun traceAlways(id: String, text: String) {
        queueLine("trace-${safe(id)}.log", "${clock()} trace $text\n")
        runCatching { flushPendingToDisk() }
    }

    private fun safe(id: String): String =
        id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifBlank { "unknown" }

    // ------------------------------------------------------- log plumbing

    /** Append to public Download logs while retaining a private recovery copy. */
    private fun append(name: String, text: String) {
        synchronized(logWriteLock) {
            flushPendingLocked()
            runCatching { privateAppend(name, text) }
            val written = runCatching { publicAppend(name, text) }.getOrDefault(false)
            if (!written) hold(name, text)
        }
    }

    /**
     * Save a diagnostic artefact (an HTML/JSON dump) exactly as captured,
     * so a field problem can be read instead of guessed at.
     */
    fun capture(name: String, text: String) {
        // Private only. This is page content from the user's own account
        // (a Facebook post, a viewer dialog): it must never land in the
        // shared Download folder where any app with storage access can
        // read it. createShareArchive() adds it to the diagnostics zip
        // only when the user exports one.
        synchronized(logWriteLock) {
            runCatching {
                flushPendingLocked()
                logsDir()?.let { dir -> File(dir, name).writeText(text) }
            }
        }
    }

    /** Write a whole report to public Download logs and keep a private copy. */
    private fun writeWhole(name: String, text: String) {
        synchronized(logWriteLock) {
            flushPendingLocked()
            runCatching {
                logsDir()?.let { dir -> File(dir, name).writeText(text) }
            }
            val written = runCatching { publicWrite(name, text) }.getOrDefault(false)
            if (!written) hold(name, text)
        }
    }

    private fun hold(name: String, text: String) {
        val held = pending[name].orEmpty()
        val remaining = PENDING_MAX_CHARS - held.length
        if (remaining <= 0) return
        pending[name] = held + if (text.length <= remaining) text else text.takeLast(remaining)
    }

    fun retryPublicLogs() {
        runCatching {
            synchronized(logWriteLock) {
                flushPendingLocked()
                publishPrivateLogsLocked()
            }
        }
    }

    private fun flushPendingLocked() {
        pending.keys.toList().forEach { name ->
            val text = pending[name] ?: return@forEach
            val written = runCatching { publicAppend(name, text) }.getOrDefault(false)
            if (written) pending.remove(name, text)
        }
    }

    /**
     * A diagnostic artefact: the logs plus the captured HTML/JSON dumps
     * (fb-post.html, fb-post-images.json, ...). Only the export zip
     * collects these; they are never published to the shared folder.
     */
    private fun isLogArtefact(name: String): Boolean =
        name.endsWith(".log") || name.endsWith(".txt") ||
            name.endsWith(".html") || name.endsWith(".json")

    /** Publish older private logs once, without overwriting public history. */
    private fun publishPrivateLogsLocked() {
        val ctx = appContext ?: return
        val files = logsDir()?.listFiles { file ->
            file.isFile && file.length() > 0L &&
                (file.name.endsWith(".log") || file.name.endsWith(".txt"))
        }?.sortedBy { it.lastModified() } ?: return
        files.forEach { file ->
            val alreadyPublic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                findExistingPublicUri(ctx, file.name) != null
            } else {
                legacyPublicFile(ctx, file.name)?.exists() == true
            }
            if (alreadyPublic) return@forEach
            val text = runCatching { file.readText() }.getOrNull() ?: return@forEach
            runCatching { publicWrite(file.name, text) }
        }
    }

    private fun privateAppend(name: String, text: String) {
        val dir = logsDir() ?: return
        val file = File(dir, name)
        file.appendText(text)
        if (file.length() > PRIVATE_ROTATE_BYTES * 2) {
            val lines = file.readLines()
            file.writeText(lines.takeLast(200).joinToString("\n") + "\n")
        }
    }

    private fun publicAppend(name: String, text: String, sync: Boolean = false): Boolean {
        val ctx = appContext ?: return false
        val result = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val uri = ensurePublicUri(ctx, name) ?: return@runCatching false
                rotateIfHuge(ctx, uri)
                val descriptor = ctx.contentResolver.openFileDescriptor(uri, "wa")
                    ?: return@runCatching false
                descriptor.use { pfd ->
                    FileOutputStream(pfd.fileDescriptor).use { output ->
                        output.write(text.toByteArray(Charsets.UTF_8))
                        output.flush()
                        if (sync) runCatching { pfd.fileDescriptor.sync() }
                    }
                }
            } else {
                val file = legacyPublicFile(ctx, name) ?: return@runCatching false
                FileOutputStream(file, true).use { output ->
                    output.write(text.toByteArray(Charsets.UTF_8))
                    output.flush()
                    if (sync) runCatching { output.fd.sync() }
                }
            }
            true
        }
        if (result.isFailure) publicUris.remove(name)
        return result.getOrDefault(false)
    }

    private fun publicWrite(name: String, text: String): Boolean {
        val ctx = appContext ?: return false
        val result = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val uri = ensurePublicUri(ctx, name) ?: return@runCatching false
                val output = ctx.contentResolver.openOutputStream(uri, "wt")
                    ?: return@runCatching false
                output.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            } else {
                val file = legacyPublicFile(ctx, name) ?: return@runCatching false
                file.writeText(text)
            }
            true
        }
        if (result.isFailure) publicUris.remove(name)
        return result.getOrDefault(false)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun ensurePublicUri(ctx: Context, name: String): Uri? {
        publicUris[name]?.let { return it }
        findExistingPublicUri(ctx, name)?.let { return it }
        val collection = MediaStore.Downloads.getContentUri(
            MediaStore.VOLUME_EXTERNAL_PRIMARY
        )
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$PUBLIC_RELATIVE/")
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        return runCatching { ctx.contentResolver.insert(collection, values) }
            .getOrNull()?.also { publicUris[name] = it }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun findExistingPublicUri(ctx: Context, name: String): Uri? {
        publicUris[name]?.let { return it }
        val collection = MediaStore.Downloads.getContentUri(
            MediaStore.VOLUME_EXTERNAL_PRIMARY
        )
        val found = runCatching {
            ctx.contentResolver.query(
                collection,
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.OWNER_PACKAGE_NAME
                ),
                "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND " +
                    "${MediaStore.MediaColumns.RELATIVE_PATH}=?",
                arrayOf(name, "$PUBLIC_RELATIVE/"),
                null
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val ownerIndex = cursor.getColumnIndex(
                    MediaStore.MediaColumns.OWNER_PACKAGE_NAME
                )
                var match: Uri? = null
                if (idIndex >= 0 && ownerIndex >= 0) {
                    while (cursor.moveToNext() && match == null) {
                        if (cursor.getString(ownerIndex) == ctx.packageName) {
                            match = Uri.withAppendedPath(
                                collection, cursor.getLong(idIndex).toString()
                            )
                        }
                    }
                }
                match
            }
        }.getOrNull()
        if (found != null) publicUris[name] = found
        return found
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun rotateIfHuge(ctx: Context, uri: Uri) {
        val size = runCatching {
            ctx.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
        }.getOrNull() ?: return
        if (size < PUBLIC_ROTATE_BYTES) return
        val tail = runCatching {
            ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                it.readLines().takeLast(200)
            }
        }.getOrNull() ?: return
        val trimmed = if (tail.isEmpty()) "" else tail.joinToString("\n") + "\n"
        runCatching {
            ctx.contentResolver.openOutputStream(uri, "wt")?.use {
                it.write(trimmed.toByteArray(Charsets.UTF_8))
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun legacyPublicFile(ctx: Context, name: String): File? {
        if (ContextCompat.checkSelfPermission(
                ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) return null
        return runCatching {
            val downloads = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS
            )
            val directory = File(downloads, "TRISM+/مستندات/سجلات")
            if (!directory.exists() && !directory.mkdirs()) return@runCatching null
            File(directory, name)
        }.getOrNull()
    }

    private fun createShareArchive(context: Context): File? {
        val sourceDir = logsDir() ?: return null
        val candidates = sourceDir.listFiles { file ->
            file.isFile && isLogArtefact(file.name)
        }?.sortedByDescending { it.lastModified() } ?: return null
        val chosen = mutableListOf<File>()
        var totalBytes = 0L
        for (file in candidates) {
            if (chosen.size >= MAX_SHARE_LOG_FILES) break
            val size = file.length()
            if (size <= 0L || totalBytes + size > MAX_SHARE_BYTES) continue
            chosen += file
            totalBytes += size
        }
        if (chosen.isEmpty()) return null
        val sharedDir = File(context.cacheDir, "shared").apply { mkdirs() }
        val archive = File(sharedDir, "TRISM-diagnostics-${stamp()}.zip")
        return runCatching {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(archive))).use { zip ->
                chosen.forEach { file ->
                    zip.putNextEntry(ZipEntry(file.name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            archive.takeIf { it.isFile && it.length() > 0L }
        }.getOrElse {
            runCatching { archive.delete() }
            null
        }
    }

    /** Opens a draft addressed to the developer; the user presses Send. */
    fun shareLogsToDeveloper(context: Context): Boolean {
        val ctx = context.applicationContext
        val archive = createShareArchive(ctx) ?: return false
        val uri = runCatching {
            FileProvider.getUriForFile(
                ctx, "${ctx.packageName}.fileprovider", archive
            )
        }.getOrNull() ?: return false
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_EMAIL, arrayOf(DEVELOPER_EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, tr("سجلات تشخيص TRISM+"))
            putExtra(
                Intent.EXTRA_TEXT,
                tr("مرحباً، أرفقت سجلات تشخيص TRISM+ للمساعدة في مراجعة المشكلة. أضف وصف المشكلة أو وقتها إن أمكن.")
            )
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(ctx.contentResolver, archive.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, tr("إرسال سجل للمطور"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    // -------------------------------------------------------------- storage

    /**
     * Refuse to start (or continue) a torrent when the free space on the
     * target volume cannot hold the download plus 20% headroom. A zero
     * reading means the filesystem did not answer: that is not evidence
     * of a full disk, so the check stays quiet and the download runs.
     */
    fun hasSpace(directory: File, neededBytes: Long): Boolean {
        if (neededBytes <= 0L) return true
        val required = neededBytes + neededBytes / 5
        val available = runCatching { directory.usableSpace }.getOrDefault(0L)
        return available <= 0L || available >= required
    }

    fun requireSpace(directory: File, neededBytes: Long, what: String) {
        if (neededBytes <= 0L) return
        if (hasSpace(directory, neededBytes)) return
        val required = neededBytes + neededBytes / 5
        val available = runCatching { directory.usableSpace }.getOrDefault(0L)
        throw IllegalStateException(
            tr(
                "مساحة التخزين غير كافية لـ$what: المطلوب ${sizeText(required)} " +
                    "والمتاح ${sizeText(available)}. فرّغ مساحة وأعد المحاولة."
            )
        )
    }

    private fun sizeText(bytes: Long): String {
        val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 1.0) {
            String.format(Locale.US, "%.2f GB", gb)
        } else {
            String.format(Locale.US, "%.0f MB", bytes.toDouble() / (1024.0 * 1024.0))
        }
    }
}
