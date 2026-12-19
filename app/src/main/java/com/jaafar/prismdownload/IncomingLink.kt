package com.jaafar.prismdownload

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URL
import java.net.URLDecoder
import java.util.Locale

/** Where a video-page link came from, for the download sheet heading. */
enum class IncomingSource { SHARE, CLIPBOARD, VIEW }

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

private val URL_REGEX = Regex("(?:https?|ftps?)://[^\\s\"'<>]+|magnet:\\?[^\\s\"'<>]+")

// Facebook/Instagram shares do not always carry a scheme: the link can
// arrive as bare "fb.watch/xyz", "www.facebook.com/share/r/…" or inside
// prose. Missing those is exactly how a Facebook share used to land on
// the downloads list with no sheet at all.
private val SCHEMELESS_REGEX = Regex(
    "(?i)(?<![\\w.-])((?:(?:vm|vt)\\.tiktok\\.com|(?:www\\.|m\\.)?(?:facebook\\.com|fb\\.watch|instagram\\.com|youtu\\.be|youtube\\.com|tiktok\\.com|twitter\\.com|x\\.com))/[^\\s\"'<>]+)"
)

fun extractFirstUrl(text: String?): String? {
    if (text.isNullOrBlank()) return null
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
    val isInstagram = host == "instagram.com" || host.endsWith(".instagram.com")
    val isTikTok = host == "tiktok.com" || host.endsWith(".tiktok.com")
    val isX = host == "x.com" || host.endsWith(".x.com") ||
        host == "twitter.com" || host.endsWith(".twitter.com")
    if (!isFacebook && !isInstagram && !isTikTok && !isX) return unwrapped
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
    "facebook.com", "fb.watch", "instagram.com", "tiktok.com",
    "youtube.com", "youtu.be", "x.com", "twitter.com", "vimeo.com",
    "dailymotion.com", "twitch.tv", "reddit.com", "snapchat.com",
    "pinterest.com", "linkedin.com"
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
    ".mp4", ".m4v", ".webm", ".mkv", ".mov", ".mp3", ".m4a", ".aac",
    ".zip", ".rar", ".7z", ".apk", ".pdf", ".iso", ".exe", ".dmg"
)

/** True when the link is the file itself, not a page holding it. */
fun isDirectFileUrl(rawUrl: String): Boolean {
    val path = rawUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
    return DIRECT_FILE_EXTS.any { path.endsWith(it) }
}

/**
 * Instagram's public embed page for a reel/post. The main page bounces
 * logged-out visitors to a login wall, but /embed/ is served for other
 * sites to iframe and usually carries the video element / video_versions
 * JSON. Returns null when the URL has no reel/post shortcode.
 */
fun instagramEmbedUrl(rawUrl: String): String? {
    val parsed = runCatching { URL(rawUrl) }.getOrNull() ?: return null
    val host = (parsed.host ?: "").lowercase(Locale.US)
    if (host != "instagram.com" && !host.endsWith(".instagram.com")) return null
    val match = Regex("^/(reel|reels|p|tv)/([A-Za-z0-9_-]+)")
        .find(parsed.path ?: "") ?: return null
    val kind = if (match.groupValues[1] == "p") "p" else "reel"
    return "https://www.instagram.com/$kind/${match.groupValues[2]}/embed/"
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
        (host.endsWith("facebook.com") && (parsed.path ?: "").startsWith("/share/"))
}
