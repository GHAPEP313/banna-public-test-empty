package com.jaafar.prismdownload

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URL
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

private val URL_REGEX = Regex("https?://[^\\s\"'<>]+|magnet:\\?[^\\s\"'<>]+")

fun extractFirstUrl(text: String?): String? =
    text?.let { URL_REGEX.find(it)?.value }?.trimEnd('.', ',', ')', ']', '"', '\'')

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
