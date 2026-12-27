package com.jaafar.prismdownload

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * vc113: YouTube proof-of-origin tokens, minted on the device.
 *
 * YouTube answers a session-less client with "Sign in to confirm you are not a
 * bot" and hands out SABR-only player responses, which is why every download
 * path that asked a server for a link failed. The token that clears that gate
 * is computed by Google's own BotGuard VM, and the VM runs offline — so it is
 * minted here, in a hidden WebView with blockNetworkLoads = true, and handed to
 * the extraction service (which already expects it: /yt/session answers
 * "missing_po_token" without one).
 *
 * The BotGuard client bundled in assets/po_token.js is bgutils-js 4.0.3
 * (MIT). Only the VM runs in the page; every network call is made here.
 */
object YouTubePoToken {
    /** The public BotGuard request key the VM expects for YouTube. */
    private const val REQUEST_KEY = "O43z0dpjhgX20SCx4KAo"
    private const val CREATE_URL = "https://www.youtube.com/api/jnn/v1/Create"
    private const val GENERATE_IT_URL = "https://www.youtube.com/api/jnn/v1/GenerateIT"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    /** The public BotGuard API key bgutils-js sends with every JNN call. */
    private const val GOOG_API_KEY = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw"
    private const val TIMEOUT_MS = 25_000L
    private const val TOKEN_TTL_MS = 5 * 60 * 1000L

    @Volatile private var appContext: Context? = null
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun install(context: Context) {
        appContext = context.applicationContext
    }

    /**
     * A token bound to [videoId], or "" when the VM could not produce one.
     * Empty is an answer, not an error: the caller says so plainly instead of
     * retrying a gate that cannot open.
     */
    fun token(videoId: String, visitorData: String = ""): String {
        if (videoId.isBlank()) return ""
        val context = appContext ?: return ""
        val key = videoId + "|" + visitorData.take(24)
        cache[key]?.let { (value, expiresAt) ->
            if (System.currentTimeMillis() < expiresAt) return value
        }
        val minted = runCatching { mintBlocking(context, videoId) }.getOrDefault("")
        if (minted.isNotBlank()) {
            cache[key] = minted to (System.currentTimeMillis() + TOKEN_TTL_MS)
            Diagnostics.trace("yt-potoken", "minted len=" + minted.length + " id=" + videoId.takeLast(6))
        } else {
            Diagnostics.trace("yt-potoken", "empty id=" + videoId.takeLast(6))
        }
        return minted
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun mintBlocking(context: Context, videoId: String): String {
        val latch = CountDownLatch(1)
        val out = arrayOf("")
        var web: WebView? = null
        mainHandler.post {
            val view = WebView(context)
            web = view
            view.settings.javaScriptEnabled = true
            // The page never loads anything: the VM is offline by design.
            view.settings.blockNetworkLoads = true
            view.settings.domStorageEnabled = true
            view.settings.userAgentString = USER_AGENT
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(v: WebView?, url: String?) {
                    runCatching {
                        Diagnostics.trace("yt-potoken", "page loaded=" + (url ?: ""))
                    }
                    runCatching { v?.evaluateJavascript("window.__trismPo?'ok':'missing'", null) }
                    Thread { drive(view, videoId, latch, out) }.start()
                }
            }
            view.loadUrl("file:///android_asset/po_token.html")
        }
        val finished = latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        if (!finished) {
            Diagnostics.trace("yt-potoken", "timeout id=" + videoId.takeLast(6))
        }
        mainHandler.post { runCatching { web?.destroy() } }
        return out[0]
    }

    /** Runs the VM: challenge → botguardResponse → integrity token → mint. */
    private fun drive(web: WebView, videoId: String, latch: CountDownLatch, out: Array<String>) {
        fun finish(value: String) {
            if (out[0].isBlank()) out[0] = value
            latch.countDown()
        }
        val challenge = postJson(CREATE_URL, "[ " + quote(REQUEST_KEY) + " ]")
        if (challenge.isBlank()) return finish("")
        val globalName = evalSync(web, "window.__trismPo.challenge(" + quote(challenge) + ")")
        if (globalName.isBlank() || globalName.startsWith("ERR") || globalName == "no-interpreter") {
            Diagnostics.trace("yt-potoken", "challenge failed=" + globalName.take(40))
            return finish("")
        }
        val botguard = evalSync(web, "window.__trismPo.run(" + quote(REQUEST_KEY) + ")")
        if (botguard.isBlank() || botguard.startsWith("ERR")) {
            Diagnostics.trace("yt-potoken", "vm failed=" + botguard.take(40))
            return finish("")
        }
        val integrity = postJson(
            GENERATE_IT_URL,
            "[ " + quote(REQUEST_KEY) + ", " + quote(botguard) + " ]"
        )
        if (integrity.isBlank()) return finish("")
        val prepared = evalSync(web, "window.__trismPo.integrity(" + quote(integrity) + ")")
        if (prepared != "ok") {
            Diagnostics.trace("yt-potoken", "integrity failed=" + prepared.take(40))
            return finish("")
        }
        val token = evalSync(web, "window.__trismPo.mint(" + quote(videoId) + ")")
        if (token.startsWith("ERR")) {
            Diagnostics.trace("yt-potoken", "mint failed=" + token.take(40))
            return finish("")
        }
        finish(token)
    }

    /** evaluateJavascript, synchronously, for this worker thread. */
    private fun evalSync(web: WebView, script: String): String {
        val latch = CountDownLatch(1)
        var value = ""
        mainHandler.post {
            runCatching {
                web.evaluateJavascript(script) { raw ->
                    value = unquoteJs(raw)
                    latch.countDown()
                }
            }.onFailure { latch.countDown() }
        }
        latch.await(15, TimeUnit.SECONDS)
        return value
    }

    private fun postJson(url: String, body: String): String {
        val endpoint = when (url) {
            CREATE_URL -> "create"
            GENERATE_IT_URL -> "generateit"
            else -> "post"
        }
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json+protobuf")
                setRequestProperty("User-Agent", USER_AGENT)
                // vc115: without these two Google answers the BotGuard
                // endpoints 403 "Permission denied on the service"
                // (waa-pa.googleapis.com) and no token is ever minted.
                setRequestProperty("x-goog-api-key", GOOG_API_KEY)
                setRequestProperty("x-user-agent", "grpc-web-javascript/0.1")
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.use { it.readBytes() }?.toString(Charsets.UTF_8).orEmpty()
            conn.disconnect()
            // vc115: the answer is traced whatever it is, so a refusal shows
            // up in the log instead of an unexplained empty token.
            runCatching {
                Diagnostics.trace(
                    "yt-potoken", endpoint + " http=" + code + " bytes=" + text.length
                )
            }
            if (code in 200..299) text else ""
        }.getOrElse { failure ->
            runCatching {
                Diagnostics.trace(
                    "yt-potoken", endpoint + " failed=" + failure.javaClass.simpleName
                )
            }
            ""
        }
    }

    private fun quote(value: String): String =
        runCatching { org.json.JSONObject.quote(value) }.getOrDefault("\"\"")

    /** Turns the JSON string evaluateJavascript hands back into plain text. */
    private fun unquoteJs(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return runCatching {
            org.json.JSONTokener(raw).nextValue() as? String ?: ""
        }.getOrDefault("")
    }
}
