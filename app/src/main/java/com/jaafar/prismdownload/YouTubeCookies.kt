package com.jaafar.prismdownload

import android.content.Context
import android.webkit.CookieManager
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * vc105: the YouTube extraction service can only answer for videos that
 * demand a signed-in session if it holds the user's YouTube/Google
 * cookies. The cookies come from the app's own WebView — the user signs
 * in to a spare account in the in-app browser and no password ever
 * passes through the agent or the service.
 *
 * Android's CookieManager.getCookie() returns the store's cookies for a
 * URL, including HttpOnly ones (the JS `document.cookie` view is the one
 * that hides them). Whether the set actually carries a session is not
 * decided here: the service answers has_auth, and only that counts.
 */
object YouTubeCookies {
    private const val BASE = "https://jaafar-stack.go.altare.global"
    private const val MAX_BYTES = 512 * 1024
    private const val MIN_INTERVAL_MS = 10 * 60 * 1000L
    // vc107: how many times a host-resolution failure is retried before
    // the upload reports failure.
    private const val UPLOAD_DNS_MAX = 4

    /** Hosts whose cookies make up the session. Order matters only for merging. */
    private val HOSTS = listOf(
        "https://www.youtube.com",
        "https://accounts.google.com",
        "https://www.google.com"
    )

    /**
     * Cookie names Google keeps HttpOnly. The Netscape format wants the
     * httpOnly flag, and getCookie() does not say which ones had it.
     */
    private val HTTP_ONLY_NAMES = setOf(
        "SID", "HSID", "SSID", "APISID", "SAPISID", "LSID",
        "SIDCC", "ACCOUNT_CHOOSER", "OSID", "LSOLH"
    )

    private var lastUploadAt = 0L
    private var lastHasAuth = false

    /** True once a session was accepted with real auth cookies. */
    fun sessionAccepted(): Boolean = lastHasAuth

    /** Whether a session looks alive: a YouTube cookie exists at all. */
    fun sessionPresent(context: Context): Boolean =
        runCatching { collect(context).isNotEmpty() }.getOrDefault(false)

    /**
     * Builds a Netscape cookie file from the WebView store. Returns an
     * empty string when there is no session to send.
     */
    fun collect(context: Context): String {
        val manager = CookieManager.getInstance()
        val seen = LinkedHashMap<String, String>()
        HOSTS.forEach { host ->
            val header = runCatching { manager.getCookie(host) }.getOrNull().orEmpty()
            if (header.isBlank()) return@forEach
            header.split(';').forEach { pair ->
                val at = pair.indexOf('=')
                if (at <= 0) return@forEach
                val name = pair.substring(0, at).trim()
                val value = pair.substring(at + 1).trim()
                if (name.isEmpty() || value.isEmpty()) return@forEach
                // First host wins: www.youtube.com's own copies are the
                // ones the extraction actually uses.
                if (!seen.containsKey(name)) seen[name] = value
            }
        }
        if (seen.isEmpty()) return ""
        val expires = System.currentTimeMillis() / 1000L + 30L * 24 * 60 * 60
        val body = buildString {
            appendLine("# Netscape HTTP Cookie File")
            seen.forEach { (name, value) ->
                val domain = if (name.startsWith("__Host-")) ".google.com" else ".youtube.com"
                val httpOnly = if (name in HTTP_ONLY_NAMES ||
                    name.startsWith("__Secure-") || name.startsWith("__Host-")
                ) "TRUE" else "FALSE"
                append(domain).append('\t')
                append("TRUE").append('\t')      // include subdomains
                append("/").append('\t')
                append("TRUE").append('\t')      // secure
                append(expires).append('\t')
                append(httpOnly).append('\t')
                append(name).append('\t')
                append(value).append('\n')
            }
        }
        return if (body.toByteArray(Charsets.UTF_8).size > MAX_BYTES) "" else body
    }

    /**
     * Uploads the cookie file in the background. Returns the service's
     * has_auth, so callers can say plainly whether it worked.
     */
    fun upload(context: Context, force: Boolean = false): Boolean {
        if (!YouTubeService.configured) return false
        val now = System.currentTimeMillis()
        if (!force && now - lastUploadAt < MIN_INTERVAL_MS) return lastHasAuth
        val body = runCatching { collect(context) }.getOrDefault("")
        if (body.isBlank()) {
            runCatching { Diagnostics.trace("yt-cookies", "upload skipped reason=no-cookies") }
            return false
        }
        lastUploadAt = now
        // vc107: a host-resolution failure under a VPN is a network
        // problem, not a rejected upload — the request never left the
        // phone. Retry it with backoff before reporting a failure.
        var attempt = runCatching { post(body) }
        var dnsTries = 0
        while (dnsTries < UPLOAD_DNS_MAX &&
            attempt.exceptionOrNull()?.let { isHostFailure(it) } == true
        ) {
            dnsTries++
            runCatching {
                Diagnostics.trace(
                    "yt-cookies",
                    "upload dns-retry " + dnsTries + "/" + UPLOAD_DNS_MAX +
                        " url=" + BASE + "/yt/cookies"
                )
            }
            runCatching { Thread.sleep(minOf(20000L, 2000L * dnsTries)) }
            attempt = runCatching { post(body) }
        }
        val result = attempt.getOrNull()
        val hasAuth = result ?: false
        lastHasAuth = hasAuth
        // vc107: a null here used to say only ok=0. Name the exception so
        // a rejected or unreadable upload is diagnosable from the log.
        attempt.exceptionOrNull()?.let { failure ->
            runCatching {
                Diagnostics.trace(
                    "yt-cookies",
                    "upload error=" + failure.javaClass.simpleName +
                        ": " + (failure.message ?: "").take(120) +
                        " url=" + BASE + "/yt/cookies"
                )
            }
        }
        runCatching {
            Diagnostics.trace(
                "yt-cookies",
                "upload ok=" + (if (result != null) 1 else 0) +
                    " has_auth=" + (if (hasAuth) 1 else 0) +
                    " bytes=" + body.toByteArray(Charsets.UTF_8).size +
                    " lines=" + body.lines().count { it.isNotBlank() } +
                    " dns_tries=" + dnsTries
            )
        }
        return hasAuth
    }

    /** True when the request never got as far as the server. */
    private fun isHostFailure(t: Throwable): Boolean =
        t is java.net.UnknownHostException ||
            (t.message ?: "").contains("Unable to resolve host", true)

    /** GET /yt/cookies — the server's own view of what it holds. */
    fun serverStatus(): String {
        if (!YouTubeService.configured) return ""
        return runCatching {
            val conn = (URL(BASE + "/yt/cookies").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 9000
                setRequestProperty("x-trism-key", YouTubeService.serviceKey())
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode !in 200..299) "" else
                    conn.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
            } finally {
                runCatching { conn.disconnect() }
            }
        }.getOrDefault("")
    }

    /** DELETE /yt/cookies — drop the stored session on the server. */
    fun clearOnServer(): Boolean {
        if (!YouTubeService.configured) return false
        return runCatching {
            val conn = (URL(BASE + "/yt/cookies").openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
                connectTimeout = 6000
                readTimeout = 9000
                setRequestProperty("x-trism-key", YouTubeService.serviceKey())
            }
            try {
                conn.responseCode in 200..299
            } finally {
                runCatching { conn.disconnect() }
            }
        }.getOrDefault(false)
    }

    /**
     * POST the cookie file. Returns null on any failure (including a body
     * that says has_auth:false), so "success" always means the server
     * really holds a usable session.
     */
    private fun post(body: String): Boolean? {
        val conn = (URL(BASE + "/yt/cookies").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            setRequestProperty("x-trism-key", YouTubeService.serviceKey())
            setRequestProperty("Accept", "application/json")
        }
        return try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = runCatching {
                    conn.errorStream?.use { it.readBytes() }?.toString(Charsets.UTF_8)
                }.getOrNull().orEmpty()
                runCatching {
                    Diagnostics.trace(
                        "yt-cookies",
                        "upload http=" + code +
                            " url=" + BASE + "/yt/cookies" +
                            " body=" + err.take(120)
                    )
                }
                null
            } else {
                val text = conn.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
                val root = org.json.JSONObject(text)
                val cookies = root.optJSONObject("cookies")
                val hasAuth = cookies?.optBoolean("has_auth", false) ?: false
                runCatching {
                    Diagnostics.trace(
                        "yt-cookies",
                        "server accepted=" + root.optInt("accepted", 0) +
                            " yt=" + (cookies?.optInt("youtube_entries", 0) ?: 0) +
                            " google=" + (cookies?.optInt("google_entries", 0) ?: 0) +
                            " has_auth=" + (if (hasAuth) 1 else 0) +
                            " url=" + BASE + "/yt/cookies" +
                            " body=" + text.take(120)
                    )
                }
                hasAuth
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    /** One line for the UI: the state, never a suggestion. */
    fun statusMessage(context: Context): String {
        val hasAuth = lastHasAuth
        return if (hasAuth) {
            tr("جلسة يوتيوب مرفوعة — الاستخراج بيشتغل بحسابك")
        } else {
            tr("يوتيوب طلب تسجيل دخول لهالفيديو — ما قدرنا نجيبو")
        }
    }

    /** True for the hosts whose pages mean the session may have changed. */
    fun isSessionHost(url: String): Boolean {
        val host = runCatching { URL(url).host.orEmpty().lowercase(Locale.US) }
            .getOrDefault("")
        return host.endsWith("youtube.com") || host.endsWith("google.com")
    }
}
