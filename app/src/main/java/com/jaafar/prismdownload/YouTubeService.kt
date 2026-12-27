package com.jaafar.prismdownload

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * vc104: YouTube extraction runs on Jaafar's server, not on the phone.
 *
 * The service answers with one finished pair (a video stream and, unless
 * the video is already merged, an audio stream) plus the exact headers
 * each stream needs and an expiry. Everything the local extractor used to
 * guess — client identity, ciphers, signed URLs — is decided there.
 *
 * The local extractor stays in place as the fallback: any failure here
 * returns null and the caller carries on exactly as before.
 */
data class YouTubeServiceStream(
    val url: String,
    val formatId: String = "",
    val ext: String = "",
    val vcodec: String = "",
    val acodec: String = "",
    val height: Int = 0,
    val width: Int = 0,
    val abr: Double = 0.0,
    val filesize: Long = -1L,
    val headers: String = "",
    val expiry: Long = 0L
)

data class YouTubeServiceResult(
    val id: String,
    val title: String,
    val durationSeconds: Long,
    val thumbnail: String,
    val extractedAt: Long,
    val video: YouTubeServiceStream?,
    val audio: YouTubeServiceStream?,
    val premerged: Boolean
)

/**
 * Headers the service handed out, keyed by the exact stream URL.
 *
 * The downloader builds its header block in headersFor(url); a service
 * stream must send back the headers it was issued with verbatim (rule 1),
 * so this map is consulted before anything else.
 */
/**
 * vc105: the service can answer "this video needs a signed-in session".
 * That is not a reason to fall through to the local extractor — it would
 * end in a vague "no audio" row. The caller says it plainly instead.
 */
data class YouTubeFormatsOutcome(
    val result: YouTubeServiceResult?,
    val blockReason: String?
)

data class YouTubeServiceOutcome(
    val result: YouTubeServiceResult?,
    val signInRequired: Boolean
)

object YouTubeServiceHeaders {
    private val map = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun put(url: String, headers: String) {
        if (url.isNotBlank() && headers.isNotBlank()) map[url] = headers
    }

    fun get(url: String): String = map[url].orEmpty()

    fun has(url: String): Boolean = map.containsKey(url)

    fun forget(url: String) {
        map.remove(url)
    }
}

object YouTubeService {
    private const val BASE = "https://jaafar-stack.go.altare.global"

    /** vc113: one public Piped instance, used only as a last-resort fallback. */
    private const val PIPED_INSTANCE = "https://pipedapi.kavin.rocks"
    private const val CONNECT_TIMEOUT_MS = 6000
    private const val READ_TIMEOUT_MS = 9000

    /** True when a key was compiled in; without one the service is skipped. */
    val configured: Boolean
        get() = runCatching { BuildConfig.YT_SVC_KEY.isNotBlank() }.getOrDefault(false)

    private fun key(): String = runCatching { BuildConfig.YT_SVC_KEY }.getOrDefault("")

    /** The service key, for the cookie uploader. Never logged. */
    fun serviceKey(): String = key()

    /**
     * GET /yt/extract. Returns null on any problem (no key, no network,
     * non-200, unparseable body) so the caller falls back to the local
     * extractor without a special case.
     */
    fun extract(idOrUrl: String, height: Int = 0): YouTubeServiceResult? =
        extractOutcome(idOrUrl, height).result

    fun extractOutcome(idOrUrl: String, height: Int = 0): YouTubeServiceOutcome {
        val videoId = youTubeVideoId(idOrUrl) ?: return YouTubeServiceOutcome(null, false)
        if (!configured) return YouTubeServiceOutcome(null, false)
        val query = buildString {
            append(BASE).append("/yt/extract?v=").append(urlEncode(videoId))
            if (height > 0) append("&height=").append(height)
        }
        val body = runCatching { get(query) }.getOrNull()
            ?: return YouTubeServiceOutcome(null, false)
        val signIn = runCatching { needsSignIn(body) }.getOrDefault(false)
        if (signIn) {
            runCatching {
                Diagnostics.trace(
                    "yt-svc",
                    "signin-required id=" + videoId.takeLast(6)
                )
            }
            return YouTubeServiceOutcome(null, true)
        }
        val parsed = runCatching { parse(body) }.getOrNull()
            ?: return YouTubeServiceOutcome(null, false)
        if (parsed.video == null) return YouTubeServiceOutcome(null, false)
        parsed.video?.let { YouTubeServiceHeaders.put(it.url, it.headers) }
        parsed.audio?.let { YouTubeServiceHeaders.put(it.url, it.headers) }
        runCatching {
            Diagnostics.trace(
                "yt-svc",
                "extract id=" + videoId.takeLast(6) +
                    " height=" + height +
                    " v=" + (parsed.video?.height ?: 0) +
                    " audio=" + (if (parsed.audio != null) 1 else 0) +
                    " premerged=" + (if (parsed.premerged) 1 else 0) +
                    " expiry=" + (parsed.video?.expiry ?: 0L)
            )
        }
        return YouTubeServiceOutcome(parsed, false)
    }

    /**
     * The service answers ok:false with a detail when YouTube wants a
     * signed-in session. Match that, not the whole body.
     */
    private fun needsSignIn(body: String): Boolean {
        val root = org.json.JSONObject(body)
        if (root.optBoolean("ok", false)) return false
        val detail = buildString {
            append(root.optString("error", ""))
            append(' ')
            append(root.optString("detail", ""))
            append(' ')
            append(root.optString("message", ""))
        }.lowercase(Locale.US)
        return detail.contains("sign in to confirm") ||
            detail.contains("sign in") && detail.contains("bot")
    }

    /**
     * POST /yt/session — hand the service the player's visitorData and
     * poToken so it can ask YouTube the way this device just did. A bad
     * token is not fatal: the service falls back to cookieless itself.
     */
    fun postSession(
        visitorData: String,
        poToken: String,
        client: String = "web"
    ): Boolean {
        if (!configured) return false
        if (visitorData.isBlank() && poToken.isBlank()) return false
        val payload = org.json.JSONObject().apply {
            put("visitor_data", visitorData)
            put("po_token", poToken)
            put("client", client)
        }.toString()
        val ok = runCatching { postJson(BASE + "/yt/session", payload) }.getOrNull()
            ?: false
        runCatching {
            Diagnostics.trace(
                "yt-svc",
                "session ok=" + (if (ok) 1 else 0) +
                    " vd=" + visitorData.length + " pt=" + poToken.length
            )
        }
        return ok
    }

    /**
     * POST /yt/formats — the WebView's own playerResponse, turned into
     * stream URLs. One call returns both the rows and, when there are
     * none, the reason (sabr_only / needs_decipher), so the sheet can say
     * what happened instead of hanging.
     */
    fun postFormats(
        playerResponseJson: String,
        height: Int = 0
    ): YouTubeFormatsOutcome {
        if (!configured || playerResponseJson.isBlank()) {
            return YouTubeFormatsOutcome(null, null)
        }
        val query = buildString {
            append(BASE).append("/yt/formats")
            if (height > 0) append("?height=").append(height)
        }
        val body = runCatching { postJsonRaw(query, playerResponseJson) }
            .getOrNull().orEmpty()
        if (body.isBlank()) return YouTubeFormatsOutcome(null, null)
        val root = runCatching { org.json.JSONObject(body) }.getOrNull()
            ?: return YouTubeFormatsOutcome(null, null)
        val reason = when {
            root.optBoolean("sabr_only", false) -> "sabr"
            root.optBoolean("needs_decipher", false) -> "decipher"
            else -> null
        }
        val parsed = runCatching { parseFormats(body) }.getOrNull()
        parsed?.video?.let { YouTubeServiceHeaders.put(it.url, it.headers) }
        parsed?.audio?.let { YouTubeServiceHeaders.put(it.url, it.headers) }
        runCatching {
            Diagnostics.trace(
                "yt-svc",
                "formats v=" + (parsed?.video?.height ?: 0) +
                    " audio=" + (if (parsed?.audio != null) 1 else 0) +
                    " sabr=" + (if (reason == "sabr") 1 else 0) +
                    " decipher=" + (if (reason == "decipher") 1 else 0)
            )
        }
        return YouTubeFormatsOutcome(parsed, reason)
    }

    private fun postJson(url: String, payload: String): Boolean {
        val body = postJsonRaw(url, payload) ?: return false
        return runCatching { org.json.JSONObject(body).optBoolean("ok", false) }
            .getOrDefault(false)
    }

    private fun postJsonRaw(url: String, payload: String): String? {
        val conn = runCatching {
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("x-trism-key", key())
                setRequestProperty("Accept", "application/json")
            }
        }.getOrNull() ?: return null
        return try {
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = runCatching {
                    conn.errorStream?.use { it.readBytes() }
                        ?.toString(Charsets.UTF_8)
                }.getOrNull().orEmpty()
                traceCall("POST", url, code, err)
                null
            } else {
                val body = conn.inputStream.use { it.readBytes() }
                    .toString(Charsets.UTF_8)
                traceCall("POST", url, code, body)
                body
            }
        } catch (failure: Throwable) {
            traceCallError("POST", url, failure)
            null
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    /**
     * vc108: one line per service call — the full URL, the HTTP status and
     * the first 120 characters of the body — so a request that never left
     * the phone is distinguishable from one the service refused. The key
     * header is never logged.
     */
    private fun traceCall(method: String, url: String, code: Int, body: String) {
        runCatching {
            Diagnostics.trace(
                "yt-svc",
                "call " + method + " url=" + url +
                    " http=" + code +
                    " body=" + body.replace('\n', ' ').take(120)
            )
        }
    }

    private fun traceCallError(method: String, url: String, failure: Throwable) {
        runCatching {
            Diagnostics.trace(
                "yt-svc",
                "call " + method + " url=" + url + " http=0 error=" +
                    failure.javaClass.simpleName + ": " +
                    (failure.message ?: "").take(120)
            )
        }
    }

    /** The /yt/formats answer has the same shape as /yt/extract. */
    private fun parseFormats(body: String): YouTubeServiceResult? {
        val root = org.json.JSONObject(body)
        if (!root.optBoolean("ok", true) &&
            !root.has("video")
        ) return null
        val video = stream(root.optJSONObject("video")) ?: return null
        return YouTubeServiceResult(
            id = root.optString("id", ""),
            title = root.optString("title", ""),
            durationSeconds = root.optLong("duration", 0L),
            thumbnail = root.optString("thumbnail", ""),
            extractedAt = root.optLong("extracted_at", 0L),
            video = video,
            audio = stream(root.optJSONObject("audio")),
            premerged = root.optBoolean("premerged", false)
        )
    }

    /**
     * /yt/stream proxies the bytes with Range support. vc115: used for
     * every service stream, video included — a service-minted googlevideo
     * URL is signed for the server's IP and answers the phone 403.
     */
    /**
     * vc113: last resort. A Piped instance extracts with its own tokens, so it
     * can answer when both the player and the service are gated. One call, a
     * short timeout, and any failure simply returns null — the download path
     * carries on exactly as before.
     */
    fun pipedFallback(videoId: String): Pair<String, List<DetectedMedia>>? {
        if (videoId.isBlank()) return null
        val body = runCatching {
            getWithTimeout(PIPED_INSTANCE + "/streams/" + urlEncode(videoId), 4_000, 6_000)
        }.getOrNull().orEmpty()
        if (body.isBlank()) return null
        val root = runCatching { org.json.JSONObject(body) }.getOrNull() ?: return null
        val title = root.optString("title")
        val rows = mutableListOf<DetectedMedia>()
        // A progressive stream (videoOnly=false) already carries its sound.
        val videos = root.optJSONArray("videoStreams")
        if (videos != null) {
            for (i in 0 until videos.length()) {
                val v = videos.optJSONObject(i) ?: continue
                if (v.optBoolean("videoOnly", true)) continue
                val url = v.optString("url")
                if (!url.startsWith("http")) continue
                rows += DetectedMedia(
                    // vc115: Piped signs its URLs for its own IP too.
                    url = proxiedStream(url, "video"),
                    title = title,
                    quality = v.optString("quality"),
                    format = v.optString("format", "MP4").uppercase(Locale.US),
                    kind = "فيديو",
                    note = tr("فيديو + صوت"),
                    source = "piped"
                )
            }
        }
        if (rows.isEmpty()) return null
        runCatching {
            Diagnostics.trace("yt-piped", "rows=" + rows.size + " id=" + videoId.takeLast(6))
        }
        return title.ifBlank { videoId } to rows
    }

    fun streamUrl(streamUrl: String, kind: String = "audio"): String {
        if (streamUrl.isBlank()) return ""
        return BASE + "/yt/stream?kind=" + kind + "&url=" + urlEncode(streamUrl)
    }

    /** Headers the proxy endpoint itself needs (never logged). */
    fun proxyHeaders(): String = "x-trism-key: " + key()

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    private fun getWithTimeout(url: String, connectMs: Int, readMs: Int): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectMs
            readTimeout = readMs
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("x-trism-key", key())
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.errorStream?.use { it.readBytes() }
                ""
            } else {
                conn.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
            }
        } catch (failure: Throwable) {
            ""
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    private fun get(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("x-trism-key", key())
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = runCatching {
                    conn.errorStream?.use { it.readBytes() }
                        ?.toString(Charsets.UTF_8)
                }.getOrNull().orEmpty()
                traceCall("GET", url, code, err)
                ""
            } else {
                val body = conn.inputStream.use { it.readBytes() }
                    .toString(Charsets.UTF_8)
                traceCall("GET", url, code, body)
                body
            }
        } catch (failure: Throwable) {
            traceCallError("GET", url, failure)
            ""
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    // ------------------------------------------------------------- parsing

    private fun parse(body: String): YouTubeServiceResult {
        val root = org.json.JSONObject(body)
        if (!root.optBoolean("ok", false)) {
            throw IllegalStateException("service said not ok")
        }
        return YouTubeServiceResult(
            id = root.optString("id", ""),
            title = root.optString("title", ""),
            durationSeconds = root.optLong("duration", 0L),
            thumbnail = root.optString("thumbnail", ""),
            extractedAt = root.optLong("extracted_at", 0L),
            video = stream(root.optJSONObject("video")),
            audio = stream(root.optJSONObject("audio")),
            premerged = root.optBoolean("premerged", false)
        )
    }

    private fun stream(node: org.json.JSONObject?): YouTubeServiceStream? {
        if (node == null) return null
        val url = node.optString("url", "")
        if (url.isBlank()) return null
        return YouTubeServiceStream(
            url = url,
            formatId = node.optString("format_id", ""),
            ext = node.optString("ext", ""),
            vcodec = node.optString("vcodec", ""),
            acodec = node.optString("acodec", ""),
            height = node.optInt("height", 0),
            width = node.optInt("width", 0),
            abr = node.optDouble("abr", 0.0),
            filesize = node.optLong("filesize", -1L),
            headers = headersToLines(node.optJSONObject("headers")),
            expiry = node.optLong("expiry", 0L)
        )
    }

    /**
     * The service returns headers as a JSON object. The downloader keeps
     * headers as "Name: value" lines, so they are converted once here and
     * sent back verbatim (rule 1).
     */
    private fun headersToLines(node: org.json.JSONObject?): String {
        if (node == null) return ""
        val lines = mutableListOf<String>()
        val keys = node.keys()
        while (keys.hasNext()) {
            val name = keys.next()
            val value = node.optString(name, "")
            if (name.isBlank() || value.isBlank()) continue
            lines += name + ": " + value
        }
        return lines.joinToString("\n")
    }

    /** Rows for the share sheet / browser sheet, in the app's own shape. */
    /**
     * vc115: every stream the service mints carries the server's own IP
     * inside the googlevideo signature (`ip=...`). The phone's IP is a
     * different one, so a direct download of that URL is answered 403.
     * Every service stream therefore goes through /yt/stream — video
     * included, not only audio.
     */
    fun proxiedStream(url: String, kind: String): String {
        if (url.isBlank()) return url
        val proxied = streamUrl(url, kind)
        YouTubeServiceHeaders.put(proxied, proxyHeaders())
        return proxied
    }

    fun rowsFor(result: YouTubeServiceResult): List<DetectedMedia> {
        val video = result.video ?: return emptyList()
        val height = if (video.height > 0) video.height else 0
        val quality = if (height > 0) height.toString() + "p" else
            video.formatId.ifBlank { "MP4" }
        val title = result.title
        // vc109 (staged): a video with no audio stream is NOT a finished
        // file. It used to be labelled "جاهز" here, which is what made the
        // app download a silent video and only then discover it had no
        // sound. Only the service's own premerged flag means ready.
        if (result.audio == null && !result.premerged) {
            runCatching {
                Diagnostics.trace(
                    "yt-svc",
                    "rows none reason=no-audio id=" +
                        result.video?.formatId.orEmpty()
                )
            }
            return emptyList()
        }
        if (result.premerged || result.audio == null) {
            return listOf(
                DetectedMedia(
                    url = proxiedStream(video.url, "video"),
                    title = title,
                    quality = quality,
                    format = video.ext.uppercase(Locale.US).ifBlank { "MP4" },
                    kind = "فيديو",
                    note = "فيديو + صوت (جاهز)",
                    sizeBytes = video.filesize,
                    source = "yt-svc-premerged"
                )
            )
        }
        val audio = result.audio
        return listOf(
            DetectedMedia(
                url = proxiedStream(video.url, "video"),
                title = title,
                quality = quality,
                format = video.ext.uppercase(Locale.US).ifBlank { "MP4" },
                kind = "فيديو",
                note = "فيديو + صوت — دمج تلقائي",
                sizeBytes = video.filesize,
                source = "yt-svc",
                companionAudioUrl = proxiedStream(audio.url, "audio"),
                companionAudioItag = audio.formatId,
                companionAudioBytes = audio.filesize
            )
        )
    }
}
