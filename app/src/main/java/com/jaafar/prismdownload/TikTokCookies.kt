package com.jaafar.prismdownload

import android.content.Context
import android.webkit.CookieManager
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * vc110 (staged): TikTok cookies from the app's own WebView.
 *
 * Same path as the YouTube session: the user signs in to TikTok inside the
 * app's browser, CookieManager hands over the real store (HttpOnly
 * `sessionid` included — the JS `document.cookie` view hides it), and the
 * uploader posts the Netscape file to the service so /yt/tt/* can resolve
 * videos that need a session.
 *
 * No password ever passes through the agent or the service.
 */
object TikTokCookies {
    private const val BASE = "https://jaafar-stack.go.altare.global"
    private const val MAX_BYTES = 512 * 1024
    private const val MIN_INTERVAL_MS = 5 * 60 * 1000L
    private const val UPLOAD_DNS_MAX = 4

    /**
     * vc110 (staged): the service contract, confirmed by its agent:
     * POST /yt/cookies?site=tiktok, key header, plain text body, and the
     * answer's has_auth decides — ok:true with has_auth:false only means
     * the cookies arrived without a session.
     */
    private const val ENDPOINT = "/yt/cookies"
    private const val SITE_PARAM = "site"
    private const val SITE_VALUE = "tiktok"

    /** Every host whose cookies make up the TikTok session. */
    private val HOSTS = listOf(
        "https://www.tiktok.com",
        "https://tiktok.com",
        "https://vt.tiktok.com",
        "https://m.tiktok.com"
    )

    /**
     * Names TikTok keeps HttpOnly (or that only the store carries). The
     * Netscape format wants the flag, and getCookie() does not say which
     * ones had it.
     */
    private val HTTP_ONLY_NAMES = setOf(
        "sessionid", "sessionid_ss", "sid_tt", "sid_guard", "uid_tt",
        "uid_tt_ss", "sid_ucp_v1", "ssid_ucp_v1", "passport_csrf_token",
        "passport_csrf_token_default", "tt_chain_token", "ttwid",
        "odin_tt", "sid_tt_ss"
    )

    private var lastUploadAt = 0L
    private var lastAccepted = false

    /** True when the browser holds any tiktok.com cookie at all. */
    fun sessionPresent(context: Context): Boolean =
        runCatching { collect(context).isNotEmpty() }.getOrDefault(false)

    /** True once the service accepted an upload carrying a session. */
    fun sessionAccepted(): Boolean = lastAccepted

    /** Whether this URL is a TikTok page worth uploading cookies for. */
    fun isSessionHost(url: String): Boolean {
        val host = runCatching { URL(url).host.orEmpty() }.getOrDefault("")
            .lowercase(Locale.US)
        return host == "tiktok.com" || host.endsWith(".tiktok.com")
    }

    /** Every cookie name/value the WebView store holds for TikTok hosts. */
    private fun collectPairs(context: Context): LinkedHashMap<String, String> {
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
                // First host wins: www.tiktok.com's own copies are the
                // ones the player actually uses.
                if (!seen.containsKey(name)) seen[name] = value
            }
        }
        return seen
    }

    /**
     * The body the service accepts for TikTok: plain "name=value; …",
     * carrying every .tiktok.com cookie — sessionid and sessionid_ss as
     * well as ttwid, msToken and sid_guard, which the resolver needs too.
     */
    fun collect(context: Context): String {
        val pairs = collectPairs(context)
        if (pairs.isEmpty()) return ""
        return pairs.entries.joinToString("; ") { it.key + "=" + it.value }
    }

    /** Netscape cookie file, kept for callers that want the jar shape. */
    fun collectNetscape(context: Context): String {
        val seen = collectPairs(context)
        if (seen.isEmpty()) return ""
        val expires = System.currentTimeMillis() / 1000L + 30L * 24 * 60 * 60
        val body = buildString {
            appendLine("# Netscape HTTP Cookie File")
            seen.forEach { (name, value) ->
                append(".tiktok.com").append('\t')
                append("TRUE").append('\t')      // include subdomains
                append("/").append('\t')
                append("TRUE").append('\t')      // secure
                append(expires).append('\t')
                append(if (name in HTTP_ONLY_NAMES) "TRUE" else "FALSE").append('\t')
                append(name).append('\t')
                append(value).append('\n')
            }
        }
        return if (body.toByteArray(Charsets.UTF_8).size > MAX_BYTES) "" else body
    }

    /** Uploads the TikTok session. Returns true when the service took it. */
    fun upload(context: Context, force: Boolean = false): Boolean {
        if (!YouTubeService.configured) return false
        val now = System.currentTimeMillis()
        if (!force && now - lastUploadAt < MIN_INTERVAL_MS) return lastAccepted
        val body = runCatching { collect(context) }.getOrDefault("")
        if (body.isBlank()) {
            runCatching {
                Diagnostics.trace("tt-cookies", "upload skipped reason=no-cookies")
            }
            return false
        }
        lastUploadAt = now
        var attempt = runCatching { post(body) }
        var dnsTries = 0
        while (dnsTries < UPLOAD_DNS_MAX &&
            attempt.exceptionOrNull()?.let { isHostFailure(it) } == true
        ) {
            dnsTries++
            runCatching {
                Diagnostics.trace(
                    "tt-cookies",
                    "upload dns-retry " + dnsTries + "/" + UPLOAD_DNS_MAX
                )
            }
            runCatching { Thread.sleep(minOf(20000L, 2000L * dnsTries)) }
            attempt = runCatching { post(body) }
        }
        val accepted = attempt.getOrNull() ?: false
        lastAccepted = accepted
        attempt.exceptionOrNull()?.let { failure ->
            runCatching {
                Diagnostics.trace(
                    "tt-cookies",
                    "upload error=" + failure.javaClass.simpleName +
                        ": " + (failure.message ?: "").take(120)
                )
            }
        }
        runCatching {
            Diagnostics.trace(
                "tt-cookies",
                "upload ok=" + (if (accepted) 1 else 0) +
                    " bytes=" + body.toByteArray(Charsets.UTF_8).size +
                    " lines=" + body.lines().count { it.isNotBlank() } +
                    " dns_tries=" + dnsTries
            )
        }
        return accepted
    }

    private fun isHostFailure(t: Throwable): Boolean =
        t is java.net.UnknownHostException ||
            (t.message ?: "").contains("Unable to resolve host", true)

    private fun post(body: String): Boolean {
        val url = BASE + ENDPOINT + "?" + SITE_PARAM + "=" + SITE_VALUE
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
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
            val text = if (code in 200..299) {
                conn.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
            } else {
                conn.errorStream?.use { it.readBytes() }
                    ?.toString(Charsets.UTF_8).orEmpty()
            }
            runCatching {
                Diagnostics.trace(
                    "tt-cookies",
                    "http=" + code + " url=" + url +
                        " body=" + text.replace('\n', ' ').take(120)
                )
            }
            if (code !in 200..299) return false
            val root = runCatching { org.json.JSONObject(text) }.getOrNull()
                ?: return false
            // vc110 (staged): has_auth is the criterion, not ok. ok:true
            // with has_auth:false means the cookies arrived without a
            // session, which fixes nothing.
            val hasAuth = root.optBoolean("has_auth", false) ||
                root.optJSONObject("cookies")?.optBoolean("has_auth", false) == true
            if (!hasAuth) {
                runCatching {
                    Diagnostics.trace(
                        "tt-cookies",
                        "upload no-auth ok=" + (if (root.optBoolean("ok", false)) 1 else 0) +
                            " accepted=" + root.optInt("accepted", 0) +
                            " tiktok=" + root.optInt("tiktok_entries", 0) +
                            " error=" + root.optString("error", "-")
                    )
                }
            }
            hasAuth
        } catch (failure: Throwable) {
            runCatching {
                Diagnostics.trace(
                    "tt-cookies",
                    "http=0 error=" + failure.javaClass.simpleName +
                        ": " + (failure.message ?: "").take(120)
                )
            }
            false
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    /** One line for the UI: the state, never a suggestion. */
    fun statusMessage(context: Context): String = when {
        lastAccepted -> tr("جلسة تيك توك مرفوعة — الفيديوهات اللي بدها دخول صارت تنفتح")
        sessionPresent(context) -> tr("كوكيز تيك توك محفوظة بالتطبيق — لسا ما انرفعت")
        else -> tr("ما في جلسة تيك توك بعد")
    }
}
