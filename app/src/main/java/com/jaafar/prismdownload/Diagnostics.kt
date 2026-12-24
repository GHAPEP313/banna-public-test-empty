package com.jaafar.prismdownload

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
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
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Field diagnostics for the torrent crash hunt.
 *
 * Reports are written straight into the public folder
 * Download/TRISM+/مستندات/سجلات so a phone that dies mid-download still
 * leaves the evidence behind: the private copy in files/logs is a second
 * copy, never the only one. When the public write fails the text is held
 * in memory and retried on the next write.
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
    private const val PUBLIC_ROTATE_BYTES = 200_000L
    private const val PENDING_MAX_CHARS = 64_000
    private const val STALL_TICK_MS = 2_000L
    private const val STALL_REPORT_MS = 8_000L
    private const val STALL_REPEAT_MS = 30_000L
    private const val MB = 1_048_576L

    private const val PUBLIC_RELATIVE = "Download/TRISM+/مستندات/سجلات"

    @Volatile private var appContext: Context? = null
    private val publicUris = ConcurrentHashMap<String, Uri>()
    private val pending = ConcurrentHashMap<String, String>()
    private val stampFormat = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
    private val clockFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    /** Called once from Application.onCreate, before anything else. */
    fun init(context: Context) {
        runCatching {
            appContext = context.applicationContext
            logsDir()
            installCrashHandler()
            startStallWatch()
            flushPending()
        }
    }

    fun logsPath(): String = logsDir()?.absolutePath.orEmpty()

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
                if (stalledFor >= STALL_REPORT_MS && nowMs - reportedAt >= STALL_REPEAT_MS) {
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
        val text = tr("حُفظ التقرير $fileName في Download/TRISM+/مستندات/سجلات")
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

    /** One line of torrent state, once per second. */
    fun diag(id: String, text: String) {
        append("diag-${safe(id)}.log", "${clock()} $text\n")
    }

    /**
     * A breadcrumb for the add path: written and fsynced on the spot, so
     * a process that dies with no exception still leaves its last step
     * on disk. Buffered writes would lose exactly the line that matters.
     */
    fun trace(id: String, text: String) {
        val line = "${clock()} trace $text\n"
        runCatching {
            val dir = logsDir() ?: return@runCatching
            FileOutputStream(File(dir, "trace-${safe(id)}.log"), true).use { out ->
                out.write(line.toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
        }
        runCatching { publicAppend("trace-${safe(id)}.log", line, sync = true) }
    }

    private fun safe(id: String): String =
        id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifBlank { "unknown" }

    // ------------------------------------------------------- log plumbing

    /** Append to the public log (and the private copy behind it). */
    private fun append(name: String, text: String) {
        runCatching { privateAppend(name, text) }
        val written = runCatching { publicAppend(name, text) }.getOrDefault(false)
        if (written) {
            flushPending()
        } else {
            hold(name, text)
        }
    }

    /** Write a whole report: private copy first, then the public file. */
    private fun writeWhole(name: String, text: String) {
        runCatching {
            logsDir()?.let { dir -> File(dir, name).writeText(text) }
        }
        val written = runCatching { publicWrite(name, text) }.getOrDefault(false)
        if (!written) hold(name, text)
    }

    private fun hold(name: String, text: String) {
        val held = pending[name].orEmpty()
        if (held.length > PENDING_MAX_CHARS) return
        pending[name] = held + text
    }

    private fun flushPending() {
        if (pending.isEmpty()) return
        pending.keys.toList().forEach { name ->
            val text = pending[name] ?: return@forEach
            val written = runCatching { publicAppend(name, text) }.getOrDefault(false)
            if (written) pending.remove(name, text)
        }
    }

    private fun privateAppend(name: String, text: String) {
        val dir = logsDir() ?: return
        val file = File(dir, name)
        file.appendText(text)
        if (file.length() > PUBLIC_ROTATE_BYTES * 2) {
            val lines = file.readLines()
            file.writeText(lines.takeLast(200).joinToString("\n") + "\n")
        }
    }

    // Public sink: MediaStore on Android 10+, a plain file on 8/9. A
    // failed public write keeps the text in memory for the next attempt.
    private fun publicAppend(name: String, text: String, sync: Boolean = false): Boolean {
        val ctx = appContext ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val uri = ensurePublicUri(ctx, name) ?: return false
            rotateIfHuge(ctx, name, uri)
            val target = publicUris[name] ?: uri
            val pfd = ctx.contentResolver.openFileDescriptor(target, "wa") ?: return false
            pfd.use { descriptor ->
                FileOutputStream(descriptor.fileDescriptor).use { out ->
                    out.write(text.toByteArray(Charsets.UTF_8))
                    out.flush()
                    if (sync) runCatching { descriptor.fileDescriptor.sync() }
                }
            }
            return true
        }
        val file = legacyPublicFile(name) ?: return false
        FileOutputStream(file, true).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            if (sync) runCatching { out.fd.sync() }
        }
        return true
    }

    private fun publicWrite(name: String, text: String): Boolean {
        val ctx = appContext ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            deletePublic(ctx, name)
            val uri = ensurePublicUri(ctx, name) ?: return false
            val pfd = ctx.contentResolver.openFileDescriptor(uri, "wa") ?: return false
            pfd.use { descriptor ->
                FileOutputStream(descriptor.fileDescriptor).use { out ->
                    out.write(text.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }
            return true
        }
        val file = legacyPublicFile(name) ?: return false
        file.writeText(text)
        return true
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun ensurePublicUri(ctx: Context, name: String): Uri? {
        publicUris[name]?.let { return it }
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$PUBLIC_RELATIVE/")
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        val uri = runCatching { ctx.contentResolver.insert(collection, values) }.getOrNull()
            ?: return null
        publicUris[name] = uri
        return uri
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun rotateIfHuge(ctx: Context, name: String, uri: Uri) {
        val size = runCatching {
            ctx.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
        }.getOrNull() ?: return
        if (size < PUBLIC_ROTATE_BYTES) return
        runCatching { ctx.contentResolver.delete(uri, null, null) }
        publicUris.remove(name)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun deletePublic(ctx: Context, name: String) {
        publicUris.remove(name)?.let { uri ->
            runCatching { ctx.contentResolver.delete(uri, null, null) }
            return
        }
        runCatching {
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            ctx.contentResolver.delete(
                collection,
                "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND " +
                    "${MediaStore.MediaColumns.RELATIVE_PATH}=?",
                arrayOf(name, "$PUBLIC_RELATIVE/")
            )
        }
    }

    private fun legacyPublicFile(name: String): File? = runCatching {
        val dir = File(
            Environment.getExternalStorageDirectory(),
            PUBLIC_RELATIVE
        ).apply { mkdirs() }
        File(dir, name)
    }.getOrNull()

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
