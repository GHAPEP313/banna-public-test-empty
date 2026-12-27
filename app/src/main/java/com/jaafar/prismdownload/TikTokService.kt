package com.jaafar.prismdownload

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * vc109 (staged): TikTok through the service.
 *
 * The CDN answers 451 from whole regions, and elsewhere it refuses the
 * signed rendition it handed out moments earlier. The service resolves the
 * video server-side and streams it back with Range support, so a blocked
 * row becomes an ordinary resumable download instead of a dead end.
 *
 * The contract is explicit: the JSON body decides, never the HTTP status.
 * Cloudflare replaces any 5xx with its own HTML page, so a failed stream
 * arrives as HTTP 200 carrying {"ok":false,"error":…,"detail":…}.
 */
object TikTokService {
    private const val BASE = "https://jaafar-stack.go.altare.global"
    private const val CONNECT_TIMEOUT_MS = 8000
    private const val READ_TIMEOUT_MS = 20000

    /** What /yt/tt/info settled about one video. */
    data class Info(
        val id: String,
        val title: String,
        val sizeBytes: Long,
        val source: String,
        val streamUrl: String
    )

    val configured: Boolean get() = YouTubeService.configured

    private fun endpoint(path: String, idOrUrl: String): String =
        BASE + path + "?v=" + urlEncode(idOrUrl)

    private fun urlEncode(value: String): String =
        runCatching { URLEncoder.encode(value, "UTF-8") }.getOrDefault(value)

    /**
     * GET /yt/tt/info. Returns null when the service cannot serve this
     * video — the caller then says the fact and stops, without downloading.
     */
    fun info(idOrUrl: String): Info? {
        if (idOrUrl.isBlank() || !configured) return null
        val url = endpoint("/yt/tt/info", idOrUrl)
        val body = runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("x-trism-key", YouTubeService.serviceKey())
            }
            try {
                val code = conn.responseCode
                val text = if (code in 200..299) {
                    conn.inputStream.use { it.readBytes() }
                        .toString(Charsets.UTF_8)
                } else {
                    conn.errorStream?.use { it.readBytes() }
                        ?.toString(Charsets.UTF_8).orEmpty()
                }
                runCatching {
                    Diagnostics.trace(
                        "tt-svc",
                        "info http=" + code + " url=" + url +
                            " body=" + text.replace('\n', ' ').take(120)
                    )
                }
                text
            } finally {
                runCatching { conn.disconnect() }
            }
        }.getOrNull().orEmpty()
        if (body.isBlank()) return null
        val root = runCatching { org.json.JSONObject(body) }.getOrNull() ?: return null
        // The status is not the answer: a blocked or failed resolve comes
        // back as 200 with ok:false.
        if (!root.optBoolean("ok", false)) {
            runCatching {
                Diagnostics.trace(
                    "tt-svc",
                    "info not-ok error=" + root.optString("error", "-") +
                        " detail=" + root.optString("detail", "").take(80)
                )
            }
            return null
        }
        val id = root.optString("id", "")
        val size = root.optLong("size", -1L)
        val declared = root.optString("stream", "")
        val stream = when {
            declared.startsWith("http") -> declared
            declared.isNotBlank() -> BASE + declared
            else -> endpoint("/yt/tt/stream", id.ifBlank { idOrUrl })
        }
        runCatching {
            Diagnostics.trace(
                "tt-svc",
                "info ok id=" + id + " size=" + size +
                    " source=" + root.optString("source", "-") +
                    " cached=" + (if (root.optBoolean("cached", false)) 1 else 0)
            )
        }
        return Info(
            id = id,
            title = root.optString("title", ""),
            sizeBytes = size,
            source = root.optString("source", ""),
            streamUrl = stream
        )
    }

    /** The resumable stream URL for a video the service can serve. */
    fun streamUrl(idOrUrl: String): String =
        endpoint("/yt/tt/stream", idOrUrl)

    fun proxyHeaders(): String = YouTubeService.proxyHeaders()
}
