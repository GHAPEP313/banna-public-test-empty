package com.jaafar.prismdownload

import android.os.SystemClock

/**
 * vc84: the same five numbers in both builds (main and Lite), so the
 * comparison is fair: extraction, download, mux, size, http failures.
 * One line each, tag "perf"; nothing here changes app behaviour.
 */
internal object Perf {
    fun now(): Long = SystemClock.elapsedRealtime()

    fun line(name: String, startMs: Long, extra: String = "") {
        val ms = now() - startMs
        runCatching {
            Diagnostics.trace(
                "perf",
                name + " ms=" + ms + (if (extra.isBlank()) "" else " " + extra)
            )
        }
    }

    /** MB/s over the elapsed window, one decimal. */
    fun rate(bytes: Long, startMs: Long): String {
        val ms = (now() - startMs).coerceAtLeast(1L)
        val mbps = (bytes.toDouble() / (1024.0 * 1024.0)) / (ms.toDouble() / 1000.0)
        return "mb=" + String.format(java.util.Locale.US, "%.1f", bytes / (1024.0 * 1024.0)) +
            " mbps=" + String.format(java.util.Locale.US, "%.2f", mbps)
    }

    /** APK size on disk and installed bytes, plus the package id, once. */
    fun appSize(ctx: android.content.Context) {
        runCatching {
            val ai = ctx.packageManager.getApplicationInfo(ctx.packageName, 0)
            val apk = java.io.File(ai.sourceDir).length()
            var install = -1L
            runCatching {
                val mgr = ctx.getSystemService(android.content.Context.STORAGE_STATS_SERVICE)
                    as android.app.usage.StorageStatsManager
                install = mgr.getStorageStats(
                    ai.storageUuid, ctx.packageName, android.os.Process.myUserHandle()
                ).appBytes
            }
            Diagnostics.trace(
                "perf",
                "size apk=" + apk + " install=" + install +
                    " id=" + ctx.packageName
            )
        }
    }

    fun usedMb(): Long {
        val rt = Runtime.getRuntime()
        return (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)
    }
}
