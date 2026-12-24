package com.jaafar.prismdownload

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.io.File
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
 * Everything here is best effort: each entry point swallows its own
 * failures, because a diagnostics error must never become a second
 * crash. Nothing here touches the download itself.
 *
 * Files, in the app's private files/logs folder and mirrored (when the
 * phone allows it) into Download/TRISM+/مستندات/سجلات so they can be
 * attached to a message:
 *
 *   crash-<timestamp>.txt  uncaught exception: stack, memory, last diag lines
 *   anr-<timestamp>.txt    main thread stalled: its stack, memory
 *   diag-<id>.log          rolling torrent state log (last 200 lines)
 */
object Diagnostics {
    private const val CHANNEL = "diagnostics"
    private const val CRASH_NOTIFICATION_ID = 7101
    private const val DIAG_MAX_LINES = 200
    private const val DIAG_TRIM_AT = 320
    private const val DIAG_TAIL_LINES = 40
    private const val MIRROR_INTERVAL_MS = 30_000L
    private const val STALL_TICK_MS = 2_000L
    private const val STALL_REPORT_MS = 8_000L
    private const val STALL_REPEAT_MS = 30_000L
    private const val MB = 1_048_576L

    @Volatile private var appContext: Context? = null
    private val mirroredAt = ConcurrentHashMap<String, Long>()
    private val mirroredUri = ConcurrentHashMap<String, String>()
    private val stampFormat = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
    private val clockFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    /** Called once from Application.onCreate, before anything else. */
    fun init(context: Context) {
        runCatching {
            appContext = context.applicationContext
            logsDir()
            installCrashHandler()
            startStallWatch()
        }
    }

    fun logsPath(): String = logsDir()?.absolutePath.orEmpty()

    private fun logsDir(): File? {
        val ctx = appContext ?: return null
        return File(ctx.filesDir, "logs").apply { runCatching { mkdirs() } }
    }

    private fun stamp(): String = synchronized(stampFormat) {
        stampFormat.format(Date())
    }

    private fun clock(): String = synchronized(clockFormat) {
        clockFormat.format(Date())
    }

    fun memoryLine(): String {
        val runtime = Runtime.getRuntime()
        val max = runtime.maxMemory() / MB
        val total = runtime.totalMemory() / MB
        val free = runtime.freeMemory() / MB
        val used = (runtime.totalMemory() - runtime.freeMemory()) / MB
        return "mem max=${max}MB total=${total}MB used=${used}MB free=${free}MB"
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
            val name = runCatching { writeReport("crash", thread.name, error) }
                .getOrNull()
            if (name != null) runCatching { notifyReport(name) }
            // Keep the platform's own behaviour after our record is on
            // disk: the system still shows "the app stopped" and ends
            // the process, so nothing is swallowed.
            if (previous != null) {
                previous.uncaughtException(thread, error)
            }
        }
    }

    /**
     * A handled error that still matters in the field (an OOM caught by
     * the download runner, a torrent error). Same file shape as a crash
     * so one reader handles both.
     */
    fun reportError(tag: String, error: Throwable?) {
        runCatching { writeReport(tag, Thread.currentThread().name, error) }
    }

    private fun writeReport(kind: String, threadName: String, error: Throwable?): String? {
        val dir = logsDir() ?: return null
        val file = File(dir, "$kind-${stamp()}.txt")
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
            appendLine("error=${error?.javaClass?.name ?: "(none)"}")
            appendLine("message=${error?.message ?: ""}")
            appendLine("--- stack ---")
            appendLine(trace.ifBlank { "(no java stack: native crash or no throwable)" })
            appendLine("--- last diag ---")
            append(lastDiagTail())
        }
        file.writeText(body)
        mirror(file)
        return file.name
    }

    /**
     * Java cannot catch SIGSEGV, so the useful evidence for a native
     * crash is the state right before it: the tail of the newest diag
     * log, written every two seconds by the torrent loop.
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
     * watchdog notices the stall, records what the main thread was
     * doing, and lets the process continue.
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
                        val dir = logsDir() ?: return@runCatching
                        val file = File(dir, "anr-${stamp()}.txt")
                        file.writeText(
                            buildString {
                                appendLine("TRISM+ main-thread stall report")
                                appendLine("time=${Date()}")
                                appendLine("app=${appVersion()}")
                                appendLine("device=${deviceLine()}")
                                appendLine("stalledMs=$stalledFor")
                                appendLine(memoryLine())
                                appendLine("--- main stack ---")
                                appendLine(stack.ifBlank { "(empty)" })
                                appendLine("--- last diag ---")
                                append(lastDiagTail())
                            }
                        )
                        mirror(file)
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
        val text = tr("حُفظ التقرير $fileName — أرسله للدعم لمعرفة سبب التوقف")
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

    /** One line of torrent state. Cheap enough to call every 2 seconds. */
    fun diag(id: String, text: String) {
        runCatching {
            val dir = logsDir() ?: return@runCatching
            val file = File(dir, "diag-${safe(id)}.log")
            file.appendText("${clock()} $text\n")
            trim(file)
            val nowMs = System.currentTimeMillis()
            val last = mirroredAt[id] ?: 0L
            if (nowMs - last >= MIRROR_INTERVAL_MS) {
                mirroredAt[id] = nowMs
                mirror(file, id)
            }
        }
    }

    private fun trim(file: File) {
        runCatching {
            if (!file.isFile || file.length() < 64 * 1024L) return
            val lines = file.readLines()
            if (lines.size <= DIAG_TRIM_AT) return
            file.writeText(lines.takeLast(DIAG_MAX_LINES).joinToString("\n") + "\n")
        }
    }

    private fun safe(id: String): String =
        id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifBlank { "unknown" }

    /**
     * Copy a report to the public folder so it can be sent from a file
     * manager. The previous public copy of the same log is replaced
     * instead of piling up.
     */
    private fun mirror(file: File, key: String = file.name) {
        runCatching {
            val ctx = appContext ?: return@runCatching
            if (!file.isFile || file.length() <= 0L) return@runCatching
            mirroredUri[key]?.let { old ->
                runCatching { PublicDownloads.delete(ctx, old) }
            }
            val published = PublicDownloads.publish(
                ctx, file, "TRISM+", "مستندات", file.name, "سجلات", ""
            )
            if (published.uri.isNotBlank()) mirroredUri[key] = published.uri
        }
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
