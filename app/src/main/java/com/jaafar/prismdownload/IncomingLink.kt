package com.jaafar.prismdownload

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URL
import java.net.URLDecoder
import java.util.Locale

/** Where a link came from; EXTERNAL gets the normal 1DM+-style dialog. */
enum class IncomingSource { SHARE, CLIPBOARD, VIEW, EXTERNAL }

data class IncomingLink(val url: String, val source: IncomingSource)

/**
 * Links handed to TRISM+ from outside the browser: a share from Facebook /
 * Instagram / another app, a VIEW intent, or a video link found in the
 * clipboard when the app opens. The browser picks the link up, opens it in
 * a tab so the normal media capture runs on the real page, and pops the
 * download sheet by itself once formats are detected — the flow Jaafar
 * asked for, implemented originally in TRISM+'s own identity.
 */
object IncomingLinks {
    private val _pending = MutableStateFlow<IncomingLink?>(null)
    val pending: StateFlow<IncomingLink?> = _pending.asStateFlow()

    fun post(url: String, source: IncomingSource) {
        val clean = url.trim().trimEnd('.', ',', ')', ']', '"', '\'')
        if (clean.isBlank()) return
        _pending.value = IncomingLink(clean, source)
    }

    fun consume(link: IncomingLink) {
        if (_pending.value == link) _pending.value = null
    }
}

/**
 * A download/torrent handed in from outside the app (another app's
 * intent, a share, a web page) that must NOT start until the user
 * confirms it in TRISM+'s own dialog. Nothing is added to the engine
 * before that tap.
 */
data class PendingConfirmation(
    val url: String? = null,
    val torrentBytes: ByteArray? = null,
    val displayName: String,
    val isTorrent: Boolean
)

object PendingConfirmations {
    private val _pending = MutableStateFlow<PendingConfirmation?>(null)
    val pending: StateFlow<PendingConfirmation?> = _pending.asStateFlow()

    fun post(confirmation: PendingConfirmation) {
        _pending.value = confirmation
    }

    fun consume(confirmation: PendingConfirmation) {
        if (_pending.value === confirmation) _pending.value = null
    }
}

private val URL_REGEX = Regex("(?:https?|ftps?)://[^\\s\"'<>]+|magnet:\\?[^\\s\"'<>]+")

// Facebook/Instagram shares do not always carry a scheme: the link can
// arrive as bare "fb.watch/xyz", "www.facebook.com/share/r/…" or inside
// prose. Missing those is exactly how a Facebook share used to land on
// the downloads list with no sheet at all.
private val SCHEMELESS_REGEX = Regex(
    "(?i)(?<![\\w.-])((?:(?:vm|vt)\\.tiktok\\.com|(?:www\\.|m\\.)?(?:facebook\\.com|fb\\.watch|instagram\\.com|instagr\\.am|youtu\\.be|youtube\\.com|tiktok\\.com|twitter\\.com|x\\.com))/[^\\s\"'<>]+)"
)

fun extractFirstUrl(text: String?): String? {
    if (text.isNullOrBlank()) return null
    // Instagram app deep links shared as text (instagram://media?shortcode=…,
    // instagram://reel/CODE): no https URL for URL_REGEX to find, but the
    // shortcode is right there and the canonical page is derivable.
    Regex("(?i)instagram://[^\\s\"'<>]+").find(text)?.value
        ?.trimEnd('.', ',', ')', ']', '"', '\'')
        ?.let { deep ->
            instagramCanonicalUrl(deep)?.let { return it }
            Regex("(?i)[?&]username=([A-Za-z0-9._]+)").find(deep)
                ?.groupValues?.get(1)
                ?.let { return "https://www.instagram.com/$it/" }
        }
    URL_REGEX.find(text)?.value
        ?.trimEnd('.', ',', ')', ']', '"', '\'')
        ?.let { return unwrapRedirectUrl(it) }
    SCHEMELESS_REGEX.find(text)?.groupValues?.get(1)
        ?.trimEnd('.', ',', ')', ']', '"', '\'')
        ?.let { return unwrapRedirectUrl("https://$it") }
    return null
}

/** First usable URL across every place a share intent can hide one. */
fun extractSharedUrl(candidates: List<String?>): String? {
    for (candidate in candidates) {
        extractFirstUrl(candidate)?.let { return normalizeSharedPageUrl(it) }
    }
    return null
}

/** l.facebook.com/l.php?u=<encoded> and l.instagram.com/?u=<encoded>. */
fun unwrapRedirectUrl(raw: String): String {
    val parsed = runCatching { URL(raw) }.getOrNull() ?: return raw
    val host = (parsed.host ?: "").lowercase(Locale.US)
    if (host == "l.facebook.com" || host == "l.instagram.com" || host == "lm.facebook.com") {
        val target = (parsed.query ?: "").split('&')
            .firstOrNull { it.startsWith("u=") }?.substringAfter('=')
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
        if (!target.isNullOrBlank()) return target
    }
    return raw
}

/**
 * Canonical page URL for extraction. Facebook share links come in many
 * shapes (fb.watch, /share/r/, /share/v/, watch/?v=, /reel/, m./www.);
 * keep the identifying path+query, drop tracking params, and use www.
 * so og:video metadata and the hidden WebView see the same page.
 */
fun normalizeSharedPageUrl(raw: String): String {
    val unwrapped = unwrapRedirectUrl(raw.trim())
    val parsed = runCatching { URL(unwrapped) }.getOrNull() ?: return unwrapped
    val host = (parsed.host ?: "").lowercase(Locale.US)
    val isFacebook = host == "facebook.com" || host.endsWith(".facebook.com")
    val isInstagram = host == "instagram.com" || host.endsWith(".instagram.com") ||
        host == "instagr.am" || host.endsWith(".instagr.am")
    val isTikTok = host == "tiktok.com" || host.endsWith(".tiktok.com")
    val isX = host == "x.com" || host.endsWith(".x.com") ||
        host == "twitter.com" || host.endsWith(".twitter.com")
    if (!isFacebook && !isInstagram && !isTikTok && !isX) return unwrapped
    // Instagram: every shape that carries a shortcode (username prefix,
    // /share/reel/, instagr.am, /reels/, embed suffix, tracking query)
    // collapses to the one canonical page extraction keys off. A bare
    // /share/<token> has no shortcode and stays as-is for redirect
    // resolution in the share sheet.
    if (isInstagram) instagramCanonicalUrl(unwrapped)?.let { return it }
    // TikTok short links (vm./vt. and www.tiktok.com/t/<code>) carry the
    // video identity in the path code only: keep host+path+query exactly
    // as shared and let the server redirect resolve them. Rewriting the
    // host or dropping the code is what landed on tiktok.com/404.
    if (isTikTok && (host == "vm.tiktok.com" || host == "vt.tiktok.com" ||
            parsed.path.startsWith("/t/"))
    ) return unwrapped
    val dropParams = setOf(
        "fbclid", "mibextid", "ref", "__tn__", "sfnsn", "rdid", "share_url",
        "igsh", "igshid", "_t", "_r", "is_from_webapp", "sender_device",
        "s", "t", "ref_src", "ref_url",
        "utm_source", "utm_medium", "utm_campaign"
    )
    val keptQuery = (parsed.query ?: "").split('&')
        .filter { it.isNotBlank() && it.substringBefore('=').lowercase(Locale.US) !in dropParams }
        .joinToString("&")
    val path = parsed.path.ifBlank { "/" }
    val canonicalHost = when {
        isFacebook -> "www.facebook.com"
        isInstagram -> "www.instagram.com"
        isX -> "x.com"
        else -> "www.tiktok.com"
    }
    return "https://$canonicalHost$path" + if (keptQuery.isBlank()) "" else "?$keptQuery"
}

private val VIDEO_PAGE_HOSTS = listOf(
    "facebook.com", "fb.watch", "instagram.com", "instagr.am", "tiktok.com",
    "youtube.com", "youtu.be", "x.com", "twitter.com", "vimeo.com",
    "dailymotion.com", "twitch.tv", "reddit.com", "snapchat.com",
    "pinterest.com", "linkedin.com"
)

/**
 * The ONLY sources that get the SnapTube-style music/video format sheet:
 * a share from WhatsApp / Facebook / Instagram / TikTok / X (and YouTube,
 * whose share flow Jaafar already uses). Everything else — external apps,
 * browsers, direct file links such as MediaFire — gets the normal
 * 1DM+-style download dialog, never the music/video list.
 */
private val SOCIAL_SHARE_HOSTS = listOf(
    "whatsapp.com", "wa.me", "facebook.com", "fb.watch", "instagram.com", "instagr.am",
    "tiktok.com", "x.com", "twitter.com", "youtube.com", "youtu.be"
)

private val SOCIAL_SHARE_PACKAGES = listOf(
    "com.whatsapp", "com.whatsapp.w4b",
    "com.facebook.katana", "com.facebook.lite", "com.facebook.orca",
    "com.instagram.android", "com.instagram.lite",
    "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
    "com.ss.android.ugc.aweme", "com.twitter.android",
    "com.google.android.youtube"
)

/** True for a WhatsApp/Facebook/Instagram/TikTok/X/YouTube page link. */
fun isSocialShareUrl(rawUrl: String?): Boolean {
    if (rawUrl.isNullOrBlank()) return false
    val host = runCatching { URL(rawUrl).host ?: "" }
        .getOrDefault("").lowercase(Locale.US)
    return SOCIAL_SHARE_HOSTS.any { host == it || host.endsWith(".$it") }
}

/** True when the sharing app itself is a social app (referrer package). */
fun isSocialSharePackage(packageName: String?): Boolean {
    val pkg = packageName?.trim()?.lowercase(Locale.US).orEmpty()
    return pkg.isNotEmpty() && SOCIAL_SHARE_PACKAGES.any {
        pkg == it || pkg.startsWith("$it.")
    }
}

/**
 * SnapTube sheet only for a social page link. The sharing app's
 * package (referrer) is deliberately NOT trusted: any app can claim
 * to be WhatsApp, so a MediaFire link shared from anywhere — WhatsApp
 * included — gets the normal download dialog, and only an actual
 * WhatsApp/Facebook/Instagram/TikTok/X/YouTube page link gets the
 * music/video sheet. [referrerPackage] is accepted for call-site
 * compatibility and ignored.
 */
fun useSnapTubeShareSheet(url: String?, referrerPackage: String? = null): Boolean {
    // A direct file (a .mp4 on a video host, a .jpg on a CDN) is a
    // download, not a page to parse: the share sheet must not open for
    // it even when the host is a social site.
    if (isDirectFileUrl(url)) return false
    return isSocialShareUrl(url)
}

/** A URL whose own path names a media/archive file. */
fun isDirectFileUrl(url: String?): Boolean {
    val raw = url?.trim().orEmpty()
    if (raw.isBlank()) return false
    val path = runCatching { URL(raw).path.orEmpty() }.getOrDefault("")
        .lowercase(Locale.US)
    if (path.isBlank()) return false
    val name = path.substringAfterLast('/')
    if (name.isBlank() || !name.contains('.')) return false
    val ext = name.substringAfterLast('.')
    return ext in DIRECT_FILE_EXTENSIONS
}

private val DIRECT_FILE_EXTENSIONS = setOf(
    "mp4", "m4v", "mkv", "webm", "mov", "avi", "flv", "ts", "3gp",
    "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac",
    "jpg", "jpeg", "png", "webp", "gif", "heic", "bmp",
    "pdf", "zip", "rar", "7z", "tar", "gz", "apk", "epub",
    "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "torrent"
)

/** True for a page that holds a video (share/clipboard sheet applies). */
fun isVideoPageUrl(rawUrl: String): Boolean {
    val parsed = runCatching { URL(rawUrl) }.getOrNull() ?: return false
    val host = (parsed.host ?: "").lowercase(Locale.US)
    if (VIDEO_PAGE_HOSTS.any { host == it || host.endsWith(".$it") }) return true
    val path = (parsed.path ?: "").lowercase(Locale.US)
    return listOf("/reel/", "/reels/", "/watch", "/shorts/", "/video/", "/videos/", "/status/")
        .any { path.contains(it) }
}

private val DIRECT_FILE_EXTS = listOf(
    ".mp4", ".m4v", ".webm", ".mkv", ".mov", ".avi", ".ts",
    ".mp3", ".m4a", ".aac", ".ogg", ".opus", ".flac", ".wav",
    ".zip", ".rar", ".7z", ".tar", ".gz", ".apk", ".apks", ".aab",
    ".pdf", ".iso", ".exe", ".msi", ".dmg", ".srt", ".bin"
)

/** True when the link is the file itself, not a page holding it. */
fun isDirectFileUrl(rawUrl: String): Boolean {
    val path = rawUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
    return DIRECT_FILE_EXTS.any { path.endsWith(it) }
}

/** True for an Instagram web host (incl. the instagr.am short host). */
fun isInstagramHost(host: String): Boolean {
    val h = host.lowercase(Locale.US)
    return h == "instagram.com" || h.endsWith(".instagram.com") ||
        h == "instagr.am" || h.endsWith(".instagr.am")
}

private val INSTAGRAM_RESERVED_SEGMENTS = setOf(
    "accounts", "about", "api", "challenge", "direct", "embed", "explore",
    "graphql", "legal", "oauth", "p", "reel", "reels", "share", "stories",
    "story", "tv", "web"
)

/**
 * (kind, shortcode) from every Instagram URL shape a share can carry:
 * /reel/CODE, /reels/CODE, /p/CODE, /tv/CODE, /<user>/reel/CODE,
 * /share/reel/CODE, /share/p/CODE, instagr.am/p/CODE, an /embed/ or
 * /embed/captioned/ suffix, tracking queries, and the app deep links
 * instagram://reel/CODE and instagram://media?shortcode=CODE.
 * A bare /share/<token> is a redirect token, NOT a shortcode: it
 * returns null here and must be redirect-resolved first (treating the
 * token as a shortcode built a dead embed URL and extraction found
 * nothing). Stories carry a numeric id, not a shortcode: also null.
 */
fun instagramShortcode(rawUrl: String): Pair<String, String>? {
    val raw = rawUrl.trim()
    fun valid(kind: String, code: String): Pair<String, String>? {
        val cleanKind = when (kind.lowercase(Locale.US)) {
            "p", "tv" -> kind.lowercase(Locale.US)
            else -> "reel"
        }
        val cleanCode = code.trim()
        if (cleanCode.length !in 5..30) return null
        if (!cleanCode.all { it.isLetterOrDigit() || it == '_' || it == '-' }) {
            return null
        }
        if (cleanCode.lowercase(Locale.US) in INSTAGRAM_RESERVED_SEGMENTS) {
            return null
        }
        // A shortcode mixes letters/digits; a pure word is a route
        // segment (e.g. /reel/embed/) and a pure number is a media id.
        if (cleanCode.all { it.isDigit() }) return null
        return cleanKind to cleanCode
    }
    if (raw.startsWith("instagram://", true)) {
        Regex("(?i)[?&](?:shortcode|code)=([A-Za-z0-9_-]+)").find(raw)
            ?.groupValues?.get(1)?.let { return valid("reel", it) }
        val path = raw.substringAfter("://").substringBefore('?')
            .substringBefore('#')
        val segments = path.split('/').filter { it.isNotBlank() }
        for (i in segments.indices) {
            val seg = segments[i].lowercase(Locale.US)
            if (seg in setOf("reel", "reels", "p", "tv") &&
                i + 1 < segments.size
            ) {
                return valid(seg, segments[i + 1])
            }
        }
        return null
    }
    val parsed = runCatching { URL(raw) }.getOrNull() ?: return null
    if (!isInstagramHost(parsed.host ?: "")) return null
    val segments = (parsed.path ?: "").split('/')
        .filter { it.isNotBlank() }
        .map {
            runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it)
        }
    for (i in segments.indices) {
        val seg = segments[i].lowercase(Locale.US)
        if (seg in setOf("reel", "reels", "p", "tv") && i + 1 < segments.size) {
            // /<user>/reel/CODE and /share/reel/CODE both land here;
            // the segment before the kind is never part of the code.
            return valid(seg, segments[i + 1])
        }
    }
    // Login-wall bounce: /accounts/login/?next=%2Freel%2FCODE%2F — the
    // shortcode survives inside the encoded next parameter.
    val next = (parsed.query ?: "").split('&')
        .firstOrNull { it.startsWith("next=") }?.substringAfter('=')
        ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
    if (!next.isNullOrBlank()) {
        val nextUrl = if (next.startsWith("http", true)) next
            else "https://www.instagram.com" +
                if (next.startsWith("/")) next else "/$next"
        return instagramShortcode(nextUrl)
    }
    return null
}

/** Canonical https://www.instagram.com/<kind>/<code>/ page, or null. */
fun instagramCanonicalUrl(rawUrl: String): String? =
    instagramShortcode(rawUrl)?.let { (kind, code) ->
        "https://www.instagram.com/$kind/$code/"
    }

/**
 * Instagram's public embed page for a reel/post. The main page bounces
 * logged-out visitors to a login wall, but /embed/ is served for other
 * sites to iframe and usually carries the video element / video_versions
 * JSON. Returns null when the URL has no reel/post shortcode.
 */
fun instagramEmbedUrl(rawUrl: String): String? =
    instagramShortcode(rawUrl)?.let { (kind, code) ->
        "https://www.instagram.com/$kind/$code/embed/"
    }

/** Captioned embed variant; some posts only serve media JSON here. */
fun instagramEmbedCaptionedUrl(rawUrl: String): String? =
    instagramShortcode(rawUrl)?.let { (kind, code) ->
        "https://www.instagram.com/$kind/$code/embed/captioned/"
    }

/**
 * Numeric media id for a shortcode (base-64 over Instagram's alphabet).
 * The /api/v1/media/<id>/info/ fallback keys off this id, not the
 * shortcode. Pure arithmetic on the public shortcode, nothing secret.
 */
fun instagramMediaId(rawUrlOrCode: String): String? {
    val code = instagramShortcode(rawUrlOrCode)?.second
        ?: rawUrlOrCode.trim().takeIf {
            it.length in 5..30 &&
                it.all { c -> c.isLetterOrDigit() || c == '_' || c == '-' }
        }
        ?: return null
    val alphabet =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    var id = java.math.BigInteger.ZERO
    for (c in code) {
        val value = alphabet.indexOf(c)
        if (value < 0) return null
        id = id.multiply(java.math.BigInteger.valueOf(64L))
            .add(java.math.BigInteger.valueOf(value.toLong()))
    }
    return id.toString()
}

/** TikTok video id from a resolved /@user/video/<id> (or /video/<id>) URL. */
fun tiktokVideoId(rawUrl: String): String? {
    val parsed = runCatching { URL(rawUrl) }.getOrNull() ?: return null
    val host = (parsed.host ?: "").lowercase(Locale.US)
    if (host != "tiktok.com" && !host.endsWith(".tiktok.com")) return null
    return Regex("/video/(\\d+)").find(parsed.path ?: "")?.groupValues?.get(1)
}

/** True for short share links that must be redirect-resolved first. */
fun isShortShareLink(rawUrl: String): Boolean {
    val parsed = runCatching { URL(rawUrl) }.getOrNull() ?: return false
    val host = (parsed.host ?: "").lowercase(Locale.US)
    return host == "vm.tiktok.com" || host == "vt.tiktok.com" ||
        host == "fb.watch" ||
        (host.endsWith("tiktok.com") && (parsed.path ?: "").startsWith("/t/")) ||
        (host.endsWith("facebook.com") && (parsed.path ?: "").startsWith("/share/")) ||
        (isInstagramHost(host) && instagramShortcode(rawUrl) == null &&
            ((parsed.path ?: "").startsWith("/share/") ||
                host == "instagr.am" || host.endsWith(".instagr.am")))
}

/** Result of checking a pasted/external link without downloading it. */
data class LinkProbeResult(
    val fileName: String,
    val extension: String,
    val sizeBytes: Long = -1L,
    val contentType: String = "",
    val error: String = "",
    /** Range/resume support: true/false when the check settled it. */
    val supportsResume: Boolean? = null
) {
    val ok: Boolean get() = error.isBlank()
}

/** Split "movie.mp4" into ("movie", "mp4"); no extension -> ("movie", ""). */
fun splitFileName(name: String): Pair<String, String> {
    val clean = name.trim().trimEnd('.')
    val dot = clean.lastIndexOf('.')
    if (dot <= 0 || clean.length - dot > 12) return clean to ""
    return clean.substring(0, dot) to clean.substring(dot + 1).lowercase(Locale.US)
}

/** Join the separate Save-as name + extension fields back into one name. */
fun joinFileName(base: String, extension: String): String {
    val cleanBase = base.trim().trimEnd('.').ifBlank { "download" }
    val ext = extension.trim().trimStart('.').lowercase(Locale.US)
        .filter { it.isLetterOrDigit() }
    return FileTypes.sanitize(if (ext.isBlank()) cleanBase else "$cleanBase.$ext")
}

private val MIME_EXTENSIONS = mapOf(
    "video/mp4" to "mp4", "video/x-matroska" to "mkv", "video/webm" to "webm",
    "video/quicktime" to "mov", "video/x-msvideo" to "avi",
    "audio/mpeg" to "mp3", "audio/mp4" to "m4a", "audio/ogg" to "ogg",
    "audio/opus" to "opus", "audio/flac" to "flac", "audio/wav" to "wav",
    "application/pdf" to "pdf", "application/zip" to "zip",
    "application/x-rar-compressed" to "rar", "application/x-7z-compressed" to "7z",
    "application/vnd.android.package-archive" to "apk",
    "application/octet-stream" to "", "image/jpeg" to "jpg",
    "image/png" to "png", "image/gif" to "gif", "image/webp" to "webp",
    "text/plain" to "txt"
)

/**
 * Build a probe result from response headers (pure, unit-tested):
 * name from Content-Disposition, else the final URL tail; extension
 * from the name, else the content type; size from Content-Range total
 * or Content-Length.
 */
fun linkProbeFromHeaders(
    url: String,
    disposition: String?,
    contentType: String?,
    contentLength: Long,
    contentRange: String?,
    acceptRanges: String? = null,
    statusCode: Int = 0,
    rangeRequested: Boolean = false
): LinkProbeResult {
    val type = contentType.orEmpty().substringBefore(';').trim().lowercase(Locale.US)
    var name = disposition?.let { dispositionFileName(it) }
        ?.takeIf { it.isNotBlank() }
        ?: FileTypes.fileNameFromUrl(url)
    var (base, ext) = splitFileName(FileTypes.sanitize(name))
    if (ext.isBlank() || ext == "bin") {
        val fromType = MIME_EXTENSIONS[type].orEmpty()
        if (fromType.isNotBlank()) ext = fromType
    }
    name = joinFileName(base, ext)
    val rangeTotal = contentRange?.substringAfterLast('/')?.trim()?.toLongOrNull()
    val size = when {
        rangeTotal != null && rangeTotal > 0 -> rangeTotal
        contentLength > 0 && contentRange.isNullOrBlank() -> contentLength
        else -> -1L
    }
    val resume: Boolean? = when {
        statusCode == 206 || !contentRange.isNullOrBlank() -> true
        acceptRanges?.contains("bytes", true) == true -> true
        acceptRanges?.trim().equals("none", true) -> false
        rangeRequested && statusCode == 200 -> false
        else -> null
    }
    return LinkProbeResult(name, ext, size, type, supportsResume = resume)
}

/**
 * Check a link the way 1DM+ does when it is pasted: HEAD first, then a
 * one-byte Range GET, reading headers only — the file itself is never
 * downloaded. Long signed links (MediaFire etc.) are sent exactly as
 * pasted, never rewritten. Signed CDN links that a probe can burn
 * (googlevideo / TikTok / fbcdn / cdninstagram) are not probed at all;
 * name and extension still come from the URL tail. Blocking: call off
 * the main thread.
 */
fun probeDownloadLink(rawUrl: String, refererUrl: String = ""): LinkProbeResult {
    val url = rawUrl.trim()
    val fallback = linkProbeFromHeaders(url, null, null, -1L, null)
    if (url.startsWith("magnet:", true)) {
        val dn = Regex("[?&]dn=([^&]+)").find(url)?.groupValues?.get(1)
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
        val name = FileTypes.sanitize(dn?.takeIf { it.isNotBlank() } ?: "download.torrent")
        return LinkProbeResult(name, splitFileName(name).second, supportsResume = true)
    }
    if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
        return fallback
    }
    val host = runCatching { URL(url).host ?: "" }.getOrDefault("").lowercase(Locale.US)
    if (host.contains("googlevideo.com") || host.contains("tiktokcdn") ||
        host.contains("fbcdn.net") || host.contains("cdninstagram.com")
    ) return fallback

    fun open(method: String, range: Boolean): java.net.HttpURLConnection {
        // SafeHttp: manual redirects, https -> http refused.
        val probeHeaders = mutableListOf(
            "User-Agent" to
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
        )
        if (refererUrl.isNotBlank()) probeHeaders += "Referer" to refererUrl
        if (range) probeHeaders += "Range" to "bytes=0-0"
        return SafeHttp.open(
            url, probeHeaders, method = method,
            connectTimeoutMs = 8000, readTimeoutMs = 8000
        )
    }

    var lastError = ""
    var headResult: LinkProbeResult? = null
    // HEAD first; a one-byte Range GET settles size and resume support
    // (206 = resume yes, 200 to a Range request = resume no) whenever
    // HEAD was refused or silent about either.
    for ((method, range) in listOf("HEAD" to false, "GET" to true)) {
        try {
            val conn = open(method, range)
            val code = conn.responseCode
            val result = linkProbeFromHeaders(
                conn.url.toString(),
                conn.getHeaderField("Content-Disposition"),
                conn.contentType,
                conn.contentLengthLong,
                conn.getHeaderField("Content-Range"),
                conn.getHeaderField("Accept-Ranges"),
                code,
                range
            )
            conn.disconnect()
            if (code in 200..299) {
                if (range) {
                    // Range answer is final; keep a better HEAD name.
                    val head = headResult
                    return if (head != null && result.sizeBytes <= 0) {
                        head.copy(supportsResume = result.supportsResume)
                    } else result
                }
                if (result.sizeBytes > 0 && result.supportsResume != null) {
                    return result
                }
                headResult = result
                lastError = ""
            } else {
                lastError = "HTTP $code"
                if (code == 404 || code == 410) break
            }
        } catch (e: Exception) {
            lastError = e.message?.take(120) ?: e.javaClass.simpleName
        }
    }
    headResult?.let { return it }
    return fallback.copy(
        error = if (lastError.isBlank()) "probe failed" else lastError
    )
}
