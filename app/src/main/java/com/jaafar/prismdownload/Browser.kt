package com.jaafar.prismdownload

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Message
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.net.URL
import java.util.Locale
import java.util.UUID

// TRISM+ browser identity: same crystal Prism model, light or dark.
// Getters (not one-time vals) so the browser follows the app theme.
private val Bg get() = P.Canvas
private val Surface get() = P.Base
private val Surface2 get() = P.Raised
private val Violet get() = P.Accent
private val Primary get() = P.AccentSolid
private val TextMain get() = P.Text1
private val TextMuted get() = P.Text2
private val Green get() = P.Success

private const val HOME_URL = "https://www.google.com"

// Built-in Google start page: shown immediately for the first tab and every
// new tab, with no network round-trip and no sign-in/consent interstitial.
// The search field submits to Google Search exactly like the real homepage.
private fun googleStartPageHtml(): String = """
<!DOCTYPE html>
<html lang="en" dir="ltr">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Google</title>
<style>
  * { box-sizing: border-box; }
  html, body { margin: 0; padding: 0; background: ${if (P.dark) "#071222" else "#f8f9fa"}; font-family: Arial, Helvetica, sans-serif; }
  body { min-height: 100vh; display: flex; flex-direction: column; align-items: center; padding: 28vh 20px 40px; }
  .logo { font-size: clamp(64px, 18vw, 92px); font-weight: 500; letter-spacing: -4px; line-height: 1; user-select: none; }
  .b { color: #4285f4; } .r { color: #ea4335; } .y { color: #fbbc05; } .g { color: #34a853; }
  form { width: min(92vw, 560px); margin-top: 34px; }
  .search { display: flex; align-items: center; gap: 8px; background: ${if (P.dark) "#10233b" else "#fff"}; border: 1px solid ${if (P.dark) "#1f4a6b" else "#e8eaed"};
            border-radius: 999px; padding: 6px 8px 6px 22px; box-shadow: 0 1px 6px rgba(32,33,36,.18); }
  input { flex: 1; min-width: 0; border: 0; outline: 0; background: transparent; font-size: 17px; color: ${if (P.dark) "#eceef4" else "#202124"}; padding: 10px 0; }
  input::placeholder { color: #9aa0a6; }
  button { border: 0; background: transparent; padding: 8px; cursor: pointer; display: grid; place-items: center; }
  svg { width: 24px; height: 24px; fill: #5f6368; }
</style>
</head>
<body>
  <div class="logo" aria-label="Google"><span class="b">G</span><span class="r">o</span><span class="y">o</span><span class="b">g</span><span class="g">l</span><span class="r">e</span></div>
  <form action="https://www.google.com/search" method="get" role="search">
    <div class="search">
      <input type="search" name="q" placeholder="Search..." autocomplete="off" autocapitalize="off" enterkeyhint="search" required>
      <button type="submit" aria-label="Search">
        <svg viewBox="0 0 24 24"><path d="M15.5 14h-.79l-.28-.27a6.5 6.5 0 1 0-.7.7l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0A4.5 4.5 0 1 1 14 9.5 4.5 4.5 0 0 1 9.5 14z"/></svg>
      </button>
    </div>
  </form>
</body>
</html>
"""

private fun isGoogleHomeUrl(url: String): Boolean {
    return try {
        val parsed = URL(url.trim())
        val host = parsed.host.lowercase(Locale.US)
        val path = parsed.path.ifEmpty { "/" }
        (host == "google.com" || host == "www.google.com") &&
            (path == "/" || path == "/webhp")
    } catch (_: Exception) {
        false
    }
}

// The Google start page shows an empty address bar (placeholder only),
// like Chrome's new tab: no google.com link written above the page.
internal fun displayAddress(url: String): String =
    if (isGoogleHomeUrl(url)) "" else url

// First link found in clipboard text, for the "link you copied"
// suggestion under the address bar. Trailing punctuation from a
// sentence around the link is not part of it.
internal fun clipboardLink(text: String?): String? {
    if (text.isNullOrBlank()) return null
    val match = Regex("""https?://[^\s"'<>]+""").find(text) ?: return null
    return match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '»')
        .takeIf { it.length > "https://".length }
}

// App deep links (instagram://, intent://, fb://, ...) cannot load in a
// WebView and surface as ERR_UNKNOWN_URL_SCHEME. Rewrite the ones that have
// a web equivalent to https so the page opens in-browser and media capture
// keeps working; return null for schemes with no web equivalent.
internal fun rewriteAppSchemeUrl(url: String): String? {
    val value = url.trim()
    val scheme = value.substringBefore(":", "").lowercase(Locale.US)
    if (scheme.isEmpty() || scheme in setOf("http", "https", "data", "blob", "about", "javascript", "file")) {
        return null
    }
    fun queryParam(name: String): String? =
        Regex("[?&]" + Regex.escape(name) + "=([^&#]+)").find(value)?.groupValues?.get(1)
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
    fun pathAfterHost(): String {
        val rest = value.substringAfter("://", "")
        val path = rest.substringAfter("/", "")
        return if (path.isEmpty()) "" else "/" + path.substringBefore("#")
    }
    return when (scheme) {
        "instagram" -> {
            val shortcode = queryParam("shortcode")
            val username = queryParam("username")
            when {
                !shortcode.isNullOrBlank() -> "https://www.instagram.com/reel/$shortcode/"
                !username.isNullOrBlank() -> "https://www.instagram.com/$username/"
                else -> "https://www.instagram.com" + pathAfterHost()
            }
        }
        "intent" -> {
            // intent://host/path#Intent;...;S.browser_fallback_url=<encoded>;end
            val fallback = Regex("S\\.browser_fallback_url=([^;]+)").find(value)?.groupValues?.get(1)
                ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            if (!fallback.isNullOrBlank()) {
                rewriteAppSchemeUrl(fallback) ?: fallback.takeIf { it.startsWith("http", true) }
            } else {
                val host = value.substringAfter("://", "").substringBefore("/").substringBefore("#")
                if (host.contains('.')) "https://$host" + pathAfterHost() else null
            }
        }
        "fb", "facebook" -> "https://www.facebook.com" + pathAfterHost()
        "twitter", "x" -> "https://x.com" + pathAfterHost()
        "tiktok", "snssdk1233", "musically" -> {
            // tiktok://vm.tiktok.com/<code> must stay on the vm/vt host:
            // moving the code to www.tiktok.com/<code> is a 404.
            val host = value.substringAfter("://", "")
                .substringBefore("/").substringBefore("?").substringBefore("#")
                .lowercase(Locale.US)
            if (host.endsWith("tiktok.com")) {
                val query = value.substringAfter("?", "").substringBefore("#")
                "https://$host" + pathAfterHost() +
                    if (query.isBlank()) "" else "?$query"
            } else {
                "https://www.tiktok.com" + pathAfterHost()
            }
        }
        "youtube", "vnd.youtube" -> {
            val videoId = queryParam("v") ?: value.substringAfter("://", "").substringBefore("?").substringBefore("/")
                .takeIf { it.isNotBlank() && !it.contains('.') }
            if (!videoId.isNullOrBlank()) "https://www.youtube.com/watch?v=$videoId"
            else "https://www.youtube.com" + pathAfterHost()
        }
        "market" -> "https://play.google.com/store/apps" + pathAfterHost()
        else -> {
            // Generic app scheme whose host looks like a domain: open it on the web.
            val host = value.substringAfter("://", "").substringBefore("/").substringBefore("?").substringBefore("#")
            if (host.contains('.')) "https://$host" + pathAfterHost() else null
        }
    }
}

private fun WebView.loadGoogleHome() {
    loadDataWithBaseURL(HOME_URL, googleStartPageHtml(), "text/html", "UTF-8", HOME_URL)
}

/**
 * vc119: the site's user agent is chosen BEFORE the document request. Setting
 * it in onPageStarted (vc116) changed it only after the main frame was already
 * on the wire, so the document and its subresources went out as two different
 * browsers — which is what TikTok sees.
 */
internal fun siteUserAgent(context: Context, url: String, desktopSite: Boolean): String =
    when {
        desktopSite -> DESKTOP_UA
        isTikTokHostUrl(url) -> tiktokChromeUa(context)
        else -> mobileChromeUa(context)
    }

internal fun isTikTokHostUrl(url: String?): Boolean = runCatching {
    android.net.Uri.parse(url.orEmpty()).host.orEmpty().endsWith("tiktok.com")
}.getOrDefault(false)

private fun WebView.loadBrowserUrl(url: String, desktopSite: Boolean = false) {
    val target = rewriteAppSchemeUrl(url) ?: url
    runCatching {
        settings.userAgentString = siteUserAgent(context, target, desktopSite)
    }
    if (isGoogleHomeUrl(target)) loadGoogleHome() else loadUrl(target)
}

/**
 * vc119: what actually arrived for a TikTok page — title, readyState, text
 * length, video and script counts, and the cookie count — so a black page is
 * a fact in the log instead of a guess.
 */
private fun traceTikTokPage(view: WebView?, url: String?) {
    val web = view ?: return
    val cookies = runCatching {
        android.webkit.CookieManager.getInstance()
            .getCookie("https://www.tiktok.com/")
            ?.split(';')?.count { it.isNotBlank() } ?: 0
    }.getOrDefault(0)
    runCatching {
        web.evaluateJavascript(
            "(function(){try{return [document.title||'',document.readyState||''," +
                "(document.body&&document.body.innerText?document.body.innerText.length:0)," +
                "document.querySelectorAll('video').length," +
                "document.querySelectorAll('script').length].join('|');}catch(e){return 'err';}})()"
        ) { raw ->
            runCatching {
                Diagnostics.trace(
                    "tt-page",
                    "summary " + (raw ?: "").take(160) +
                        " cookies=" + cookies +
                        " host=" + (
                            runCatching {
                                android.net.Uri.parse(url.orEmpty()).host
                            }.getOrNull() ?: "-"
                            )
                )
            }
        }
    }
}

private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

// Instagram/Facebook detect the default WebView user agent ("; wv)") and
// bounce the page in a reload/login loop. Present as mobile Chrome instead,
// but keep the device's real Android/model/Chrome version: a made-up
// device + Chrome version contradicts the WebView's client hints and
// navigator data, which is itself a bounce trigger. Only the WebView
// markers ("; wv" and the Build id) are stripped from the default UA.
internal fun mobileChromeUa(context: Context): String =
    WebSettings.getDefaultUserAgent(context)
        .replace("; wv)", ")")
        .replace(Regex(" Build/[^;)]+"), "")

/**
 * vc116: TikTok's sign-in page refuses a WebView identity, loads its assets
 * over http inside an https page, and Safe Browsing swallowed the page with
 * no reason given. This is the same identity with every WebView marker
 * stripped, and it is only ever used for tiktok.com.
 */
internal fun tiktokChromeUa(context: Context): String {
    val cleaned = runCatching {
        WebSettings.getDefaultUserAgent(context)
            .replace(Regex(";\\s*wv\\b"), "")
            .replace(Regex("\\s*Version/[0-9.]+"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }.getOrDefault("")
    val chrome = Regex("Chrome/(\\d+)").find(cleaned)
        ?.groupValues?.get(1)?.toIntOrNull()
    if (cleaned.isBlank() || (chrome != null && chrome < 100)) {
        return "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
    return cleaned
}

/**
 * vc116: the three TikTok-only settings, applied per navigation. Every
 * other host keeps exactly the vc108 values.
 */
private fun applySiteSettings(web: WebView, url: String?, desktopSite: Boolean) {
    val host = runCatching {
        android.net.Uri.parse(url.orEmpty()).host.orEmpty()
    }.getOrDefault("")
    val tiktok = host.endsWith("tiktok.com")
    // vc119: three separate guards. One setter that throws on a given ROM used
    // to skip the user agent and the cookie policy with it.
    runCatching {
        web.settings.mixedContentMode = if (tiktok) {
            WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        } else {
            WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
    }
    runCatching { web.settings.safeBrowsingEnabled = true }
    runCatching {
        web.settings.userAgentString = siteUserAgent(web.context, url.orEmpty(), desktopSite)
    }
    if (tiktok) {
        // vc116: the TikTok session has to survive the app closing.
        runCatching {
            android.webkit.CookieManager.getInstance().setAcceptCookie(true)
        }
    }
}

// Same page for loop/deep-link purposes: scheme + host + path, ignoring
// query/fragment (tracking params change on every bounce).
private fun pageLoopKey(u: String): String = try {
    val parsed = URL(u.trim())
    parsed.protocol.lowercase(Locale.US) + "://" +
        parsed.host.lowercase(Locale.US) +
        parsed.path.trimEnd('/').ifEmpty { "/" }
} catch (_: Exception) {
    u.trim().substringBefore('?').substringBefore('#').trimEnd('/')
}

private fun samePageUrl(a: String?, b: String?): Boolean =
    !a.isNullOrBlank() && !b.isNullOrBlank() && pageLoopKey(a) == pageLoopKey(b)

private val AD_HOSTS = listOf(
    "doubleclick.net", "googlesyndication.com", "googleadservices.com",
    "adservice.google.", "ads.yahoo.com", "amazon-adsystem.com",
    "adnxs.com", "adsrvr.org", "taboola.com", "outbrain.com",
    "criteo.com", "moatads.com", "scorecardresearch.com",
    "popads.net", "popcash.net", "propellerads.com", "adsterra.com",
    "exoclick.com", "juicyads.com", "trafficjunky.net", "mgid.com",
    "revcontent.com", "zedo.com", "adform.net", "smartadserver.com"
)

/** A page-triggered download waiting for the user's confirmation. */
private data class PendingBrowserDownload(
    val url: String,
    val fileName: String,
    val headers: String,
    val streamType: String,
    val sourceUrl: String,
    val sourceQuality: String,
    val isTorrent: Boolean
)

internal const val MAX_BROWSER_TABS = 12

internal fun popupTabAllowed(currentTabCount: Int): Boolean =
    currentTabCount in 1 until MAX_BROWSER_TABS

internal fun popupCloseTargetId(
    remainingTabIds: List<String>,
    openerTabId: String?
): String? = openerTabId?.takeIf { it in remainingTabIds } ?: remainingTabIds.lastOrNull()

// Google sign-in is deliberately NOT intercepted: Jaafar signs into
// Google via YouTube inside TRISM+ and that same in-app session then
// opens Coursera (phone-verified 2026-12-23). Forcing third-party
// OAuth to an external browser would break that exact route, so
// accounts.google.com navigation stays in the popup tab like any
// other login flow.

internal const val DESKTOP_VIEWPORT_WIDTH = 1280

// Desktop-site mode needs more than a desktop user agent: responsive
// pages read the viewport meta, so a phone-width viewport keeps the
// mobile layout no matter what UA is sent. This script widens the
// viewport to a desktop CSS width (scaled to fit the screen) and
// remembers the page's original viewport so mobile mode can restore
// it exactly. It is idempotent: re-running it (SPA navigation, a
// framework replacing <head>) reuses the one meta element and never
// overwrites the saved original with the desktop value.
internal fun desktopViewportScript(enabled: Boolean, screenCssWidth: Int = 0): String = if (enabled) {
    """(function(){try{
var w=window,d=document;
var m=d.querySelector('meta[name="viewport"]');
if(!w.__trismViewportRestore){
  w.__trismViewportRestore={existed:!!m,content:m?(m.getAttribute('content')||''):null};
}
if(!m){m=d.createElement('meta');m.setAttribute('name','viewport');m.id='trism-desktop-viewport';(d.head||d.documentElement).appendChild(m);}
// innerWidth can already be the widened desktop width, which made the
// old scale 1 and cropped the page. Prefer the real WebView CSS width
// passed from Android; fall back to the smaller of inner/screen width.
// Recompute on every run so rotation/resize cannot keep a stale scale.
var vw=$screenCssWidth;
if(!(vw>0)){vw=Math.min(w.innerWidth||360,(w.screen&&w.screen.width)||w.innerWidth||360);}
var sc=Math.min(1,Math.max(0.2,vw/$DESKTOP_VIEWPORT_WIDTH));
m.setAttribute('content','width=$DESKTOP_VIEWPORT_WIDTH, initial-scale='+sc+', minimum-scale='+(sc*0.5)+', maximum-scale=5, user-scalable=yes');
}catch(e){}})()"""
} else {
    """(function(){try{
var w=window,d=document,r=w.__trismViewportRestore;
if(r){
  var m=d.querySelector('meta[name="viewport"]');
  if(m){
    if(r.existed){m.setAttribute('content',r.content||'width=device-width, initial-scale=1');}
    else{m.remove();}
  }
  delete w.__trismViewportRestore;
}
}catch(e){}})()"""
}

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    var url: String = HOME_URL,
    var title: String = tr("تبويب جديد"),
    val incognito: Boolean = false
)

/**
 * vc101: the browser's tabs and their live WebViews outlive the screen.
 * Leaving the browser to check a download and coming back must find the
 * same pages still loaded, not a fresh set of tabs. Only closing a tab
 * (or leaving the app) destroys a WebView.
 */
/**
 * vc103: WebView reports a failed load as a page whose address is an
 * error URL. Writing that into the tab poisons the tab forever, so every
 * write to a tab's URL goes through this check first.
 */
private fun isErrorPageUrl(url: String): Boolean {
    val u = url.trim().lowercase(java.util.Locale.US)
    return u.startsWith("chrome-error:") || u.startsWith("ne-error:") ||
        u.startsWith("chrome:") || u.startsWith("about:") ||
        u.startsWith("data:") || u.startsWith("blob:")
}

object BrowserSession {
    val tabs = mutableStateListOf<BrowserTab>()
    val webViews = mutableMapOf<String, WebView>()
    var selectedId: String = ""
    var booted: Boolean = false
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    incoming: IncomingLink? = null,
    onIncomingConsumed: (IncomingLink) -> Unit = {},
    onBackToDownloads: () -> Unit = {}
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val store = remember { Engine.store() }
    // vc100: restore the tabs that were open when the app last closed.
    // Only URLs are stored; the session itself lives in the WebView's
    // own cookie store, which this never touches.
    val restoredTabs = remember { runCatching { store.loadTabs() }.getOrNull() }
    if (!BrowserSession.booted) {
        BrowserSession.booted = true
        if (BrowserSession.tabs.isEmpty()) {
            val urls = restoredTabs?.first.orEmpty()
            if (urls.isEmpty()) BrowserSession.tabs.add(BrowserTab())
            else urls.forEach { BrowserSession.tabs.add(BrowserTab(url = it)) }
            BrowserSession.selectedId =
                BrowserSession.tabs.getOrNull(restoredTabs?.second ?: 0)?.id
                    ?: BrowserSession.tabs.first().id
        }
    }
    val tabs = BrowserSession.tabs
    var selectedId by remember {
        mutableStateOf(
            BrowserSession.selectedId.takeIf { id -> tabs.any { it.id == id } }
                ?: tabs.first().id
        )
    }
    androidx.compose.runtime.LaunchedEffect(selectedId) {
        BrowserSession.selectedId = selectedId
        // vc103: only the visible tab keeps running. The background ones
        // are paused per view (never pauseTimers(), which is process
        // wide), so ten open tabs do not starve the app — and the one on
        // screen is always resumed, which is what stops the hanging.
        BrowserSession.webViews.forEach { entry ->
            runCatching {
                if (entry.key == selectedId) {
                    entry.value.onResume()
                } else {
                    entry.value.onPause()
                }
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(tabs.map { it.url }, selectedId) {
        runCatching {
            store.saveTabs(
                tabs.map { it.url },
                tabs.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
            )
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            runCatching { store.saveTabs(tabs.map { it.url }, 0) }
            runCatching { CookieManager.getInstance().flush() }
        }
    }
    val selected = tabs.firstOrNull { it.id == selectedId } ?: tabs.first()
    var address by remember(selected.id) { mutableStateOf(displayAddress(selected.url)) }
    var addressEditing by remember { mutableStateOf(false) }
    var clipboardSuggestion by remember { mutableStateOf<String?>(null) }
    var pendingBrowserDownload by remember { mutableStateOf<PendingBrowserDownload?>(null) }
    var bookmarks by remember { mutableStateOf(store.bookmarks()) }
    var history by remember { mutableStateOf(store.history()) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showTabs by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var tabSearch by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf(0) }
    var canBack by remember { mutableStateOf(false) }
    var canForward by remember { mutableStateOf(false) }
    var adBlock by remember { mutableStateOf(true) }
    var captureMedia by remember { mutableStateOf(true) }
    var darkPage by remember { mutableStateOf(false) }
    var desktopSite by remember { mutableStateOf(false) }
    var jsEnabled by remember { mutableStateOf(true) }
    var linksTitle by remember { mutableStateOf(tr("روابط قابلة للتنزيل")) }
    var extractedLinks by remember { mutableStateOf<List<String>>(emptyList()) }
    var showFind by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var pageSource by remember { mutableStateOf<String?>(null) }
    val webViews = BrowserSession.webViews
    val tabRetryCount = remember { mutableMapOf<String, Int>() }
    val popupOpenerIds = remember { mutableMapOf<String, String>() }
    val capturedMedia = remember { mutableMapOf<String, MutableMap<String, DetectedMedia>>() }
    val pageLinks = remember { mutableMapOf<String, MutableMap<String, DetectedMedia>>() }
    val postImagesRequested = remember { mutableSetOf<String>() }
    // One post, one photo set: after the settle window the live DOM
    // stops adding photos, so the count stays put between rescans.
    val photoFrozenTabs = remember { mutableSetOf<String>() }
    val photoFreezeScheduled = remember { mutableSetOf<String>() }
    val lastScanTrace = remember { mutableMapOf<String, String>() }
    val pageNotices = remember { mutableMapOf<String, List<String>>() }
    val expandedManifests = remember { mutableSetOf<String>() }
    val youTubeFormatsRequested = remember { mutableSetOf<String>() }
    val youTubeFormatsInFlight = remember { mutableSetOf<String>() }
    var youTubeFormatsLoading by remember { mutableStateOf(false) }
    var detectedCount by remember { mutableStateOf(0) }
    var videoCount by remember { mutableStateOf(0) }
    var videoTitle by remember { mutableStateOf("") }
    var detectedVersion by remember { mutableStateOf(0) }
    var showDetected by remember { mutableStateOf(false) }
    var detectedSizes by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    val sizeRequested = remember { mutableSetOf<String>() }
    var selectedDetected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sortMode by remember { mutableStateOf(0) } // 0 quality, 1 size, 2 name
    // Shared/copied video link: open it, then pop the download sheet alone.
    var autoSheet by remember { mutableStateOf(false) }
    var sheetHeading by remember { mutableStateOf(tr("تنزيل")) }
    var showAllFormats by remember { mutableStateOf(false) }
    // Top toolbar button lists every downloadable file on the page (old
    // behaviour); the floating bottom bar is for the current video only.
    var sheetVideoOnly by remember { mutableStateOf(true) }
    // Fully separate surface for the top toolbar button: a plain list of
    // every downloadable file/video on the page, each downloadable on its
    // own. The floating bottom bar keeps the current-video format sheet.
    var showAllFiles by remember { mutableStateOf(false) }
    var lastIncomingUrl by remember { mutableStateOf<String?>(null) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun detectedFor(tabId: String): List<DetectedMedia> {
        val merged = linkedMapOf<String, DetectedMedia>()
        fun keepPhoto(media: DetectedMedia): Boolean =
            media.kind != "صورة" || media.sizeBytes <= 0L || media.sizeBytes >= 20_000L
        (capturedMedia[tabId]?.values ?: emptyList()).forEach { media ->
            if (!keepPhoto(media)) return@forEach
            merged[media.key] = merged[media.key]?.mergedWith(media) ?: media
        }
        (pageLinks[tabId]?.values ?: emptyList()).forEach { media ->
            if (!keepPhoto(media)) return@forEach
            merged[media.key] = merged[media.key]?.mergedWith(media) ?: media
        }
        // On a YouTube page only Innertube formats are offered: the
        // same proven path the share sheet uses. Captured player /
        // manifest / script entries are PO-bound to the WebView
        // player and land as HTTP 403 or 31-byte stubs, however
        // fresh they look. Non-media file links stay listed.
        val pageVideoId =
            youTubeVideoId(tabs.firstOrNull { it.id == tabId }?.url ?: "")
        // كعبورة 1.0.20 diagnosis merged (1.0.21): on the phone all
        // Innertube clients answer LOGIN_REQUIRED (no PO token), so
        // filtering non-Innertube discarded the ONLY working URL —
        // the exact player network request carrying its token.
        // No filter now. 1.0.25: YouTube formats collapse to ONE
        // row per kind+quality (1.0.23 used videoId+itag, so one
        // 720p still listed once per itag/path), keeping the proxy
        // stream first, then captured player, then Innertube;
        // non-media file rows stay unfiltered. The counter, the
        // list and the queue button all read this same deduped
        // list, so they can no longer disagree (discovered 4 /
        // selected 3 / queued 11). Order prefers progressive
        // (audio+video), then <=720p; 1080p video-only never heads
        // the list.
        return dedupeDetectedMedia(merged.values.toList(), pageVideoId)
            .sortedWith(
                compareByDescending<DetectedMedia> { it.downloadable }
                    .thenBy { it.note.contains("بعلامة مائية") }
                    .then(browserFormatComparator)
            )
    }

    fun refreshDetectedCount() {
        val all = detectedFor(selectedId).filter { it.downloadable }
        val videos = all.filter { it.kind != "صوت" && it.kind != "ملف" }
        if (all.size != detectedCount || videos.size != videoCount || showDetected) detectedVersion++
        detectedCount = all.size
        videoCount = videos.size
        videoTitle = videos.firstOrNull { it.title.isNotBlank() }?.title ?: ""
    }

    fun browserHeaders(pageUrl: String, mediaUrl: String = ""): String {
        val lines = mutableListOf<String>()
        // VR Innertube URLs download with the VR UA and no cookies.
        // Captured player URLs (MWEB/WEB) are bound to this WebView
        // session: keep its exact UA and fall through to attach the
        // googlevideo-host cookies below, as the player itself sent
        // them (the working 2026-12-19 behaviour). A synthetic UA
        // with cookies stripped 403s at 0% on the phone.
        val ua = if (isInnertubeGoogleVideoUrl(mediaUrl)) youTubeUaForClient(googleVideoClient(mediaUrl))
            else webViews[selectedId]?.settings?.userAgentString
                ?: WebSettings.getDefaultUserAgent(context)
        lines += "User-Agent: $ua"
        if (pageUrl.startsWith("http")) lines += "Referer: $pageUrl"
        if (isInnertubeGoogleVideoUrl(mediaUrl)) return lines.joinToString("\n")
        // 1.0.22 proxy stream: UA + Referer only, never browser cookies.
        if (isYouTubeProxyUrl(mediaUrl)) return lines.joinToString("\n")
        // Cookies for the final media URL only. Page cookies are never
        // merged in: they belong to the page's host and must not leak
        // to the media host or to a redirect target. TikTok is the
        // one exception, and only within its own registrable domain:
        // its CDN answers an HTML 403 page unless the watch page's
        // session cookies (ttwid / tt_chain_token, set on
        // www.tiktok.com) ride along, and a lookup for the CDN host
        // alone does not return them.
        val cookieManager = CookieManager.getInstance()
        val mediaCookies = if (mediaUrl.isBlank()) null else {
            runCatching { cookieManager.getCookie(mediaUrl) }.getOrNull()
        }
        val cookies = if (isTikTokCdnUrl(mediaUrl)) {
            mergeCookieValues(
                mediaCookies,
                pageUrl.takeIf { isTikTokPageUrl(it) }?.let {
                    runCatching { cookieManager.getCookie(it) }.getOrNull()
                },
                runCatching {
                    cookieManager.getCookie("https://www.tiktok.com/")
                }.getOrNull()
            )
        } else {
            mergeCookieValues(mediaCookies)
        }
        if (cookies.isNotBlank()) lines += "Cookie: $cookies"
        return lines.joinToString("\n")
    }

    fun headerPairs(headers: String): List<Pair<String, String>> =
        headers.lines().mapNotNull { line ->
            val parts = line.split(": ", limit = 2)
            if (parts.size == 2) parts[0] to parts[1] else null
        }

    fun fetchSize(media: DetectedMedia) {
        // Probes can burn a fresh signed URL (googlevideo 403, TikTok
        // HTML page); googlevideo size already rides in `clen`.
        if (isGoogleVideoUrl(media.url) || isTikTokCdnUrl(media.url) ||
            isYouTubeProxyUrl(media.url)) return
        if (media.sizeBytes > 0 || media.streamType.isNotEmpty()) return
        if (media.key in detectedSizes || !sizeRequested.add(media.key)) return
        val pageUrl = selected.url
        val headers = browserHeaders(pageUrl, media.url)
        Thread {
            var size = -1L
            try {
                var conn = SafeHttp.open(
                    media.url, headerPairs(headers), method = "HEAD",
                    connectTimeoutMs = 6000, readTimeoutMs = 6000
                )
                size = conn.contentLengthLong
                conn.disconnect()
                if (size <= 0) {
                    conn = SafeHttp.open(
                        media.url,
                        headerPairs(headers) + ("Range" to "bytes=0-0"),
                        connectTimeoutMs = 6000, readTimeoutMs = 6000
                    )
                    val range = conn.getHeaderField("Content-Range")
                    size = range?.substringAfterLast('/')?.toLongOrNull() ?: conn.contentLengthLong
                    conn.disconnect()
                }
            } catch (_: Exception) {
                size = -1L
            }
            if (size > 0) {
                mainHandler.post { detectedSizes = detectedSizes + (media.key to size) }
            }
        }.start()
    }

    /** Fetch an HLS master / DASH manifest once and expand its qualities. */
    fun expandManifest(tabId: String, media: DetectedMedia) {
        if (media.streamType.isEmpty() || !expandedManifests.add(media.key)) return
        val pageUrl = selected.url
        val headers = browserHeaders(pageUrl, media.url)
        Thread {
            val text = try {
                val conn = SafeHttp.open(
                    media.url, headerPairs(headers),
                    connectTimeoutMs = 8000, readTimeoutMs = 8000
                )
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                body
            } catch (_: Exception) {
                ""
            }
            if (text.isBlank()) return@Thread
            val expanded = if (media.streamType == "hls") {
                parseHlsVariants(media.url, text, media.title)
            } else {
                dashEntries(media.url, text, media.title)
            }
            if (expanded.isEmpty()) return@Thread
            mainHandler.post {
                val map = pageLinks.getOrPut(tabId) { mutableMapOf() }
                // Variants/qualities replace the bare manifest entry so the
                // badge counts real choices, not manifest + qualities.
                if (expanded.size > 1 || expanded.first().key != media.key) {
                    map.remove(media.key)
                    capturedMedia[tabId]?.remove(media.key)
                }
                expanded.forEach { entry ->
                    map[entry.key] = map[entry.key]?.mergedWith(entry) ?: entry
                }
                if (tabId == selectedId) refreshDetectedCount()
            }
        }.start()
    }

    fun addDetected(tabId: String, media: DetectedMedia, fromNetwork: Boolean = false) {
        val map = if (fromNetwork) {
            capturedMedia.getOrPut(tabId) { mutableMapOf() }
        } else {
            pageLinks.getOrPut(tabId) { mutableMapOf() }
        }
        if (media.kind == "صورة") {
            val isJson = media.source == "facebook-post" || media.source == "html-img"
            val jsonPhotos = map.values.count {
                it.kind == "صورة" &&
                    (it.source == "facebook-post" || it.source == "html-img")
            }
            // The page's own JSON is the post's real photo set: from its
            // second photo on, the DOM scan stops adding any, and the
            // DOM rows it had collected are dropped.
            if (!isJson && jsonPhotos >= 2) return
            if (isJson && jsonPhotos < 2 && jsonPhotos + 1 >= 2) {
                map.keys.filter { k ->
                    val row = map[k]
                    row != null && row.kind == "صورة" && row.source == "photo"
                }.forEach { map.remove(it) }
            }
        }
        val isNew = media.key !in map
        map[media.key] = map[media.key]?.mergedWith(media) ?: media
        if (isNew) {
            fetchSize(media)
            expandManifest(tabId, media)
        }
        if (tabId == selectedId) refreshDetectedCount()
    }

    /**
     * YouTube in the browser uses the share sheet's extraction for
     * the current video, once per tab+video: Jaafar's proxy FIRST
     * (1.0.22), Innertube fallback, captured player link still listed
     * by detectedFor. Browser and share offer the exact same formats.
     */
    fun ensureYouTubeFormats(tabId: String, pageUrl: String, force: Boolean = false) {
        val videoId = youTubeVideoId(pageUrl) ?: return
        val key = tabId + ":" + videoId
        // 1.0.20: same extractor as the share sheet. The
        // requested-guard alone deadlocked the browser: an SPA rescan
        // could drop the fetched formats while the guard stayed set,
        // so they were never fetched again and the sheet stayed on
        // «لا صيغ» even though share worked. Force (sheet open) now
        // retries whenever no proxy/Innertube formats are actually
        // present and no fetch is already in flight.
        val present = detectedFor(tabId).any {
            (it.source == "ytproxy" || it.source == "innertube") &&
                it.downloadable
        }
        if (present) return
        if (key in youTubeFormatsInFlight) return
        if (!force && !youTubeFormatsRequested.add(key)) return
        youTubeFormatsRequested.add(key)
        youTubeFormatsInFlight.add(key)
        if (tabId == selectedId) youTubeFormatsLoading = true
        Thread {
            // Identical call the share sheet makes (proxy first).
            val result = runCatching { fetchYouTubeFormats(videoId) }
                .getOrNull()
            mainHandler.post {
                youTubeFormatsInFlight.remove(key)
                if (tabId == selectedId) {
                    youTubeFormatsLoading =
                        youTubeFormatsInFlight.any { it.startsWith(selectedId + ":") }
                }
                if (result == null || result.second.isEmpty()) {
                    // Empty/failed must never be cached: next sheet
                    // open or rescan retries the share extractor.
                    youTubeFormatsRequested.remove(key)
                    detectedVersion++
                    return@post
                }
                // Page may have SPA-navigated away mid-fetch; only
                // keep formats for the video still on this tab,
                // otherwise clear the guard so returning refetches.
                val currentId = tabs.firstOrNull { it.id == tabId }
                    ?.url?.let { youTubeVideoId(it) }
                if (currentId != null && currentId != videoId) {
                    youTubeFormatsRequested.remove(key)
                    return@post
                }
                result.second.forEach { media -> addDetected(tabId, media) }
                detectedVersion++
                if (tabId == selectedId) refreshDetectedCount()
            }
        }.start()
    }

    /**
     * A Facebook/Instagram post keeps its photos in the page itself,
     * not in the links a scan can see. Once per tab+page, and only
     * when the scan found fewer than two photos, run the same parsers
     * the share sheet uses over the live DOM's HTML.
     */
    fun fetchPostImagesFromPage(
        webView: WebView?, tabId: String, pageUrl: String, pageTitle: String
    ) {
        if (webView == null) return
        val url = pageUrl.ifBlank {
            tabs.firstOrNull { it.id == tabId }?.url ?: return
        }
        val host = runCatching { java.net.URL(url).host.orEmpty() }
            .getOrDefault("").lowercase(java.util.Locale.US)
        val isFacebook = host.endsWith("facebook.com") || host == "fb.watch"
        val isInstagram = host.endsWith("instagram.com")
        if (!isFacebook && !isInstagram) return
        val key = tabId + ":" + pageIdentity(url)
        if (!postImagesRequested.add(key)) return
        val title = pageTitle.ifBlank {
            tabs.firstOrNull { it.id == tabId }?.title ?: ""
        }
        fun applyHtml(html: String): Int {
            val found = runCatching {
                if (isInstagram) parseInstagramPostImages(html, title, url)
                else parseFacebookPostImages(html, title)
            }.getOrDefault(emptyList())
            found.forEach { media -> addDetected(tabId, media) }
            Diagnostics.trace(
                "media",
                "post-images host=$host found=${found.size} html=${html.length}"
            )
            detectedVersion++
            if (tabId == selectedId) refreshDetectedCount()
            return found.size
        }
        fun readHtml(then: (String) -> Unit) {
            webView.evaluateJavascript(
                "(function(){try{return document.documentElement.outerHTML}catch(e){return ''}})()"
            ) { raw -> then(parseJsString(raw) ?: "") }
        }
        readHtml { html ->
            if (html.isBlank()) {
                postImagesRequested.remove(key)
                return@readHtml
            }
            if (applyHtml(html) >= 2) return@readHtml
            // The page handed over fewer than two photos: scroll it once
            // (and put the reader back where it was) so the deferred
            // photos load, then read the page one more time.
            webView.evaluateJavascript(SCROLL_POST_ONCE_JS) {
                readHtml { again -> if (again.isNotBlank()) applyHtml(again) }
            }
        }
    }

    /**
     * Freeze a tab's photo set on stability, not on a clock: three
     * scans in a row with the same photo count mean the set has
     * settled. Any new photo resets the count.
     */
    fun startPhotoStabilityWatch(tabId: String) {
        var lastCount = -1
        var stableTicks = 0
        fun tick() {
            if (tabId in photoFrozenTabs) return
            val count = pageLinks[tabId]?.values?.count { it.kind == "صورة" } ?: 0
            if (count == lastCount && count > 0) stableTicks++ else stableTicks = 0
            lastCount = count
            if (stableTicks >= 3) {
                photoFrozenTabs.add(tabId)
                return
            }
            mainHandler.postDelayed({ tick() }, 3000)
        }
        mainHandler.postDelayed({ tick() }, 3000)
    }

    fun scanPageLinks(webView: WebView?, onDone: (() -> Unit)? = null) {
        if (webView == null) {
            onDone?.invoke()
            return
        }
        val tabId = selectedId
        webView.evaluateJavascript(MEDIA_SCAN_SCRIPT) { raw ->
            val result = parseMediaScan(parseJsString(raw))
            if (result != null) {
                // SPA navigation (e.g. YouTube) changes the page without a
                // full load: drop the previous video's formats.
                val tab = tabs.firstOrNull { it.id == tabId }
                if (tab != null && result.pageUrl.isNotBlank() &&
                    pageIdentity(result.pageUrl) != pageIdentity(tab.url) &&
                    tab.url != HOME_URL
                ) {
                    capturedMedia.remove(tabId)
                    pageLinks.remove(tabId)
                    pageNotices.remove(tabId)
                    // Dropping fetched Innertube formats must also
                    // drop their requested-guard, or returning to
                    // the same video never refetches (1.0.20).
                    youTubeFormatsRequested.removeAll {
                        it.startsWith(tabId + ":")
                    }
                }
                if (tab != null && result.pageUrl.isNotBlank()) {
                    tab.url = result.pageUrl
                    if (tabId == selectedId && !addressEditing) address = displayAddress(result.pageUrl)
                    if (result.pageTitle.isNotBlank()) tab.title = result.pageTitle
                }
                val photosFrozen = tabId in photoFrozenTabs
                result.items.forEach { media ->
                    if (photosFrozen && media.kind == "صورة") return@forEach
                    addDetected(tabId, media)
                    if (media.kind == "صورة" && photoFreezeScheduled.add(tabId)) {
                        startPhotoStabilityWatch(tabId)
                    }
                }
                // Breadcrumb: how many rows the scan produced, and how
                // many of them are photos (the count Jaafar reads back).
                val scannedPhotos = pageLinks[tabId]?.values?.count { it.kind == "صورة" } ?: 0
                val scanKey = result.items.size.toString() + ":" + scannedPhotos
                if (lastScanTrace[tabId] != scanKey) {
                    lastScanTrace[tabId] = scanKey
                    Diagnostics.trace("media", "img-scan items=${result.items.size} images=$scannedPhotos")
                }
                if (scannedPhotos < 2) {
                    fetchPostImagesFromPage(
                        webView, tabId,
                        result.pageUrl.ifBlank {
                            tabs.firstOrNull { it.id == tabId }?.url ?: ""
                        },
                        result.pageTitle
                    )
                }
                ensureYouTubeFormats(tabId, result.pageUrl)
                if (result.items.any { it.downloadable }) {
                    // Formats exist: any earlier DRM/blob warning was stale.
                    pageNotices[tabId] = (pageNotices[tabId] ?: emptyList())
                        .filterNot { it.contains("DRM") || it.contains("blob") }
                }
                if (result.notices.isNotEmpty()) {
                    pageNotices[tabId] =
                        ((pageNotices[tabId] ?: emptyList()) + result.notices).distinct()
                }
                if (tabId == selectedId) refreshDetectedCount()
            }
            onDone?.invoke()
        }
    }

    fun openDetected(heading: String = tr("تنزيل"), videoOnly: Boolean = true) {
        sheetHeading = heading
        sheetVideoOnly = videoOnly
        selectedDetected = emptySet()
        sortMode = 0
        showAllFormats = !videoOnly
        ensureYouTubeFormats(selected.id, selected.url, force = true)
        scanPageLinks(webViews[selected.id]) {
            val files = detectedFor(selected.id)
            val notices = pageNotices[selected.id] ?: emptyList()
            if (files.isEmpty() && notices.isEmpty() &&
                youTubeVideoId(selected.url) == null
            ) {
                Engine.showMessage(tr("لا فيديو أو ملفات قابلة للتنزيل مكتشفة في هذه الصفحة بعد — شغّل الفيديو ثم جرّب من جديد"))
            } else {
                files.take(80).forEach { fetchSize(it) }
                showDetected = true
            }
        }
    }

    fun openAllFiles() {
        ensureYouTubeFormats(selected.id, selected.url, force = true)
        scanPageLinks(webViews[selected.id]) {
            val files = detectedFor(selected.id)
            val notices = pageNotices[selected.id] ?: emptyList()
            if (files.isEmpty() && notices.isEmpty() &&
                youTubeVideoId(selected.url) == null
            ) {
                Engine.showMessage(tr("لا فيديو أو ملفات قابلة للتنزيل مكتشفة في هذه الصفحة بعد — شغّل الفيديو ثم جرّب من جديد"))
            } else {
                files.take(80).forEach { fetchSize(it) }
                showAllFiles = true
            }
        }
    }

    // A link shared from Facebook/Instagram (or copied, then the app
    // opened) opens in a fresh tab; the sheet follows on its own below.
    LaunchedEffect(incoming) {
        val link = incoming ?: return@LaunchedEffect
        if (link.url == lastIncomingUrl) {
            onIncomingConsumed(link)
            return@LaunchedEffect
        }
        lastIncomingUrl = link.url
        sheetHeading = if (link.source == IncomingSource.CLIPBOARD) {
            tr("المنشور الذي نسخته")
        } else {
            tr("تنزيل")
        }
        // Auto format sheet only for social shares / copied social
        // links. A plain VIEW link just opens in the browser.
        autoSheet = link.source == IncomingSource.SHARE ||
            link.source == IncomingSource.CLIPBOARD
        val tab = BrowserTab(url = link.url, title = tr("فيديو"))
        tabs.add(tab)
        selectedId = tab.id
        address = displayAddress(link.url)
        onIncomingConsumed(link)
    }
    // Once capture finds formats on that page, give them a moment to
    // accumulate, then pop the download sheet without any tap.
    LaunchedEffect(autoSheet, detectedCount) {
        if (autoSheet && detectedCount > 0) {
            kotlinx.coroutines.delay(1500)
            if (autoSheet) {
                autoSheet = false
                openDetected(sheetHeading)
            }
        }
    }

    LaunchedEffect(autoSheet) {
        if (autoSheet) {
            kotlinx.coroutines.delay(60_000)
            autoSheet = false
        }
    }

    val adBlockState by rememberUpdatedState(adBlock)
    // Reload-loop guard state: tabId -> (url -> start times). Only repeats
    // of the SAME url count; a normal redirect chain visits distinct urls.
    val pageStartLog = remember { mutableMapOf<String, MutableMap<String, MutableList<Long>>>() }
    // Last deep-link rewrite per tab (target + time), to swallow the
    // app-open attempts sites like Instagram fire repeatedly on one page.
    val lastRewrite = remember { mutableMapOf<String, Pair<String, Long>>() }
    // Pull-to-refresh state, held as explicit states so the WebView touch
    // listener (created once in the AndroidView factory) always sees them.
    val pullOffsetState = remember { mutableStateOf(0f) }
    val refreshingState = remember { mutableStateOf(false) }
    val addressEditingState by rememberUpdatedState(addressEditing)
    val captureState by rememberUpdatedState(captureMedia)
    val darkState by rememberUpdatedState(darkPage)
    val desktopState by rememberUpdatedState(desktopSite)

    fun applyDesktopViewport(webView: WebView?) {
        webView ?: return
        webView.settings.useWideViewPort = true
        webView.settings.loadWithOverviewMode = true
        val density = webView.resources.displayMetrics.density
        val cssWidth = if (density > 0f) (webView.width / density).toInt() else 0
        // Match WebView's own initial zoom to the viewport scale so a
        // 1280 CSS layout fits the screen instead of cropping sideways.
        webView.setInitialScale(
            if (desktopState && cssWidth > 0) {
                (cssWidth * 100 / DESKTOP_VIEWPORT_WIDTH).coerceIn(20, 100)
            } else {
                0
            }
        )
        webView.evaluateJavascript(
            desktopViewportScript(desktopState, cssWidth), null
        )
    }


    DisposableEffect(Unit) {
        onDispose {
            // vc101: leaving the screen must not kill the pages. Detach
            // each WebView from its host and pause it; it is re-attached
            // unchanged when the browser is opened again.
            webViews.values.forEach { view ->
                runCatching { (view.parent as? android.view.ViewGroup)?.removeView(view) }
                runCatching { view.onPause() }
            }
            runCatching { CookieManager.getInstance().flush() }
        }
    }

    // Players often expose the real stream only after playback starts or
    // after in-page (SPA) navigation, so rescan the visible tab regularly.
    LaunchedEffect(selected.url) {
        ensureYouTubeFormats(selected.id, selected.url)
    }
    LaunchedEffect(selected.id, captureMedia) {
        if (!captureMedia) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(3000)
            // SPA navigation never fires onPageFinished and frameworks
            // can replace the viewport meta; re-assert desktop width.
            if (desktopState) applyDesktopViewport(webViews[selected.id])
            scanPageLinks(webViews[selected.id])
        }
    }

    fun normalize(input: String): String {
        val value = input.trim()
        rewriteAppSchemeUrl(value)?.let { return it }
        return when {
            value.startsWith("http://", true) || value.startsWith("https://", true) -> value
            value.contains('.') && !value.contains(' ') -> "https://$value"
            else -> "https://www.google.com/search?q=" + java.net.URLEncoder.encode(value, "UTF-8")
        }
    }

    fun load(url: String) {
        if (url.isBlank()) return
        // Dismiss the keyboard and drop address-bar focus so the page
        // (e.g. Instagram) is not covered after navigating.
        keyboardController?.hide()
        addressEditing = false
        focusManager.clearFocus()
        pageStartLog.remove(selected.id)
        val normalized = normalize(url)
        val target = if (isGoogleHomeUrl(normalized)) HOME_URL else normalized
        selected.url = target
        address = displayAddress(target)
        webViews[selected.id]?.loadBrowserUrl(target, desktopSite)
    }

    fun newTab(url: String = HOME_URL, incognito: Boolean = false) {
        if (incognito) {
            Engine.showMessage(tr("التصفح الخاص غير متاح مؤقتاً لأن WebView تشارك بيانات الجلسة بين التبويبات"))
            return
        }
        val tab = BrowserTab(url = url, title = if (incognito) tr("خاص") else tr("تبويب جديد"), incognito = incognito)
        tabs += tab
        selectedId = tab.id
        address = displayAddress(tab.url)
        progress = 0
        detectedCount = 0
        videoCount = 0
        videoTitle = ""
    }

    fun closeTab(tab: BrowserTab) {
        val openerId = popupOpenerIds.remove(tab.id)
        webViews.remove(tab.id)?.destroy()
        capturedMedia.remove(tab.id)
        pageLinks.remove(tab.id)
        pageNotices.remove(tab.id)
        pageStartLog.remove(tab.id)
        lastRewrite.remove(tab.id)
        tabs.remove(tab)
        if (tabs.isEmpty()) {
            val fresh = BrowserTab()
            tabs += fresh
            selectedId = fresh.id
            address = displayAddress(fresh.url)
        } else if (selectedId == tab.id) {
            val targetId = popupCloseTargetId(tabs.map { it.id }, openerId)
            val target = tabs.firstOrNull { it.id == targetId } ?: tabs.last()
            selectedId = target.id
            address = displayAddress(target.url)
        }
        refreshDetectedCount()
    }

    fun extractLinks(mediaOnly: Boolean, title: String) {
        val webView = webViews[selected.id]
        if (webView == null) {
            Engine.showMessage(tr("المتصفح لم يجهز بعد"))
            return
        }
        scanPageLinks(webView) {
            val all = detectedFor(selected.id).filter { it.downloadable }
            val chosen = if (mediaOnly) {
                all.filter { it.kind != "ملف" }
            } else all
            extractedLinks = chosen.map { it.url }.distinct()
            linksTitle = title
            if (extractedLinks.isEmpty()) {
                Engine.showMessage(tr("لم أجد روابط قابلة للتنزيل في هذه الصفحة"))
            }
        }
    }

    fun applyDark(webView: WebView?) {
        webView ?: return
        val js = if (darkState) {
            """(function(){var s=document.getElementById('trism-dark');if(!s){s=document.createElement('style');s.id='trism-dark';s.innerHTML='html{filter:invert(1) hue-rotate(180deg);background:#111}img,video{filter:invert(1) hue-rotate(180deg)}';document.documentElement.appendChild(s);}})()"""
        } else {
            """(function(){var s=document.getElementById('trism-dark');if(s)s.remove();})()"""
        }
        webView.evaluateJavascript(js, null)
    }

    fun createBrowserWebView(
        tab: BrowserTab,
        loadInitialUrl: Boolean = true
    ): WebView {
        // vc103: this WebView outlives the browser screen, so it is built
        // on the application context and owned by BrowserSession — never
        // on the composable's Activity context.
        val ctx = context.applicationContext
        return WebView(ctx).apply {
            webViews[tab.id] = this
            settings.javaScriptEnabled = jsEnabled
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.mixedContentMode =
                WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            @Suppress("DEPRECATION")
            settings.allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            settings.allowUniversalAccessFromFileURLs = false
            settings.safeBrowsingEnabled = true
            settings.setSupportMultipleWindows(true)
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.loadsImagesAutomatically = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.cacheMode = if (tab.incognito) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            settings.userAgentString =
                if (desktopSite) DESKTOP_UA else mobileChromeUa(ctx)
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            // Incognito creation is disabled until WebView storage can be
            // isolated per profile; do not toggle the global cookie policy.
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = object : WebChromeClient() {
                override fun onReceivedTitle(view: WebView?, title: String?) {
                    if (!title.isNullOrBlank()) tab.title = title
                }
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (tab.id == selectedId) {
                        progress = newProgress
                        canBack = view?.canGoBack() == true
                        canForward = view?.canGoForward() == true
                    }
                }
                override fun onCreateWindow(
                        view: WebView?,
                        isDialog: Boolean,
                        isUserGesture: Boolean,
                        resultMsg: Message?
                    ): Boolean {
                        // Login flows (Coursera/Google/reCAPTCHA) open a
                        // child window. Give it a real TRISM+ tab built by
                        // this same factory, so settings, cookies, ad-block,
                        // dark page, media capture and download confirmation
                        // behave exactly like the opener tab. The child is
                        // created immediately and handed to the transport
                        // before returning, as WebView requires.
                        val transport = resultMsg?.obj as? WebView.WebViewTransport
                            ?: return false
                        if (view == null || !popupTabAllowed(tabs.size)) return false
                        val popup = BrowserTab(
                            url = "about:blank",
                            title = if (tab.incognito) tr("خاص") else tr("تبويب جديد"),
                            incognito = tab.incognito
                        )
                        tabs += popup
                        popupOpenerIds[popup.id] = tab.id
                        selectedId = popup.id
                        address = ""
                        progress = 0
                        detectedCount = 0
                        videoCount = 0
                        videoTitle = ""
                        val child = createBrowserWebView(popup, loadInitialUrl = false)
                        transport.webView = child
                        resultMsg.sendToTarget()
                        return true
                    }
                override fun onCloseWindow(window: WebView?) {
                        val closingId = webViews.entries
                            .firstOrNull { it.value === window }?.key ?: return
                        tabs.firstOrNull { it.id == closingId }?.let { closeTab(it) }
                    }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false
                    if (request.isForMainFrame && isGoogleHomeUrl(url)) {
                        tab.url = HOME_URL
                        if (tab.id == selectedId) address = ""
                        view?.loadGoogleHome()
                        return true
                    }
                    if (url.startsWith("magnet:", true) ||
                        url.substringBefore('?')
                            .endsWith(".torrent", true)
                    ) {
                        // Page-triggered torrent: confirm
                        // first, never start silently.
                        pendingBrowserDownload =
                            PendingBrowserDownload(
                                url = url,
                                fileName = if (
                                    url.startsWith("magnet:", true)
                                ) {
                                    TorrentManager.magnetName(url)
                                } else {
                                    FileTypes.fileNameFromUrl(url)
                                },
                                headers = "",
                                streamType = "",
                                sourceUrl = tab.url,
                                sourceQuality = "",
                                isTorrent = true
                            )
                        return true
                    }
                    val scheme = url.substringBefore(":", "").lowercase(Locale.US)
                    if (scheme == "file" || scheme == "content") {
                        Engine.showMessage(tr("روابط الملفات المحلية محظورة داخل المتصفح"))
                        return true
                    }
                    if (scheme.isNotEmpty() && scheme !in setOf("http", "https", "data", "blob", "about", "javascript")) {
                        val webUrl = rewriteAppSchemeUrl(url)
                        if (webUrl != null) {
                            // Sites like Instagram repeatedly try to
                            // open their app from the page already
                            // shown. Rewriting that to the same web
                            // page and reloading it is the reload
                            // loop: swallow it and stay put.
                            val nowMs = System.currentTimeMillis()
                            val last = lastRewrite[tab.id]
                            val repeated = last != null && last.first == webUrl &&
                                nowMs - last.second < 15000
                            lastRewrite[tab.id] = webUrl to nowMs
                            val alreadyThere = samePageUrl(webUrl, view?.url) ||
                                samePageUrl(webUrl, tab.url)
                            if (!alreadyThere && !repeated) {
                                tab.url = webUrl
                                if (tab.id == selectedId && !addressEditingState) address = displayAddress(webUrl)
                                view?.loadUrl(webUrl)
                            }
                        } else {
                            val nowMs = System.currentTimeMillis()
                            val last = lastRewrite[tab.id]
                            if (last == null || last.first != url ||
                                nowMs - last.second >= 15000
                            ) {
                                Engine.showMessage(tr("هذا الرابط يفتح تطبيقاً خارجياً ولا يمكن فتحه داخل المتصفح"))
                            }
                            lastRewrite[tab.id] = url to nowMs
                        }
                        return true
                    }
                    if ((isLikelyDownloadable(url) || isMediaStreamUrl(url)) && request.isForMainFrame) {
                        // Drive-by guard: a page (or ad
                        // frame) navigating to a file
                        // never starts a download by
                        // itself. The user confirms in
                        // our dialog, gesture or not.
                        val media = inferMedia(url, "link", tab.title)
                        pendingBrowserDownload =
                            PendingBrowserDownload(
                                url = url,
                                fileName = media?.suggestedFileName(tab.title)
                                    ?: FileTypes.fileNameFromUrl(url),
                                headers = browserHeaders(tab.url, url),
                                streamType = media?.streamType ?: "",
                                sourceUrl = tab.url,
                                sourceQuality = media?.quality ?: "",
                                isTorrent = false
                            )
                        return true
                    }
                    return false
                }
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val url = request?.url?.toString() ?: return null
                    val scheme = request.url.scheme?.lowercase() ?: ""
                    if (scheme == "file" || scheme == "content") {
                        return WebResourceResponse(
                            "text/plain", "utf-8",
                            ByteArrayInputStream(ByteArray(0))
                        )
                    }
                    val host = request.url.host?.lowercase() ?: ""
                    if (adBlockState && AD_HOSTS.any { host.contains(it) }) {
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    if (captureState && isMediaStreamUrl(url)) {
                        inferMedia(url, "network", tab.title)?.let { media ->
                            mainHandler.post { addDetected(tab.id, media, fromNetwork = true) }
                        }
                    }
                    return null
                }
                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    // vc119: a TikTok page that never loads has to say so.
                    val failedUrl = request?.url?.toString().orEmpty()
                    if (isTikTokHostUrl(failedUrl)) {
                        Diagnostics.trace(
                            "tt-page",
                            "error main=" +
                                (if (request?.isForMainFrame == true) 1 else 0) +
                                " code=" + (error?.errorCode ?: 0) +
                                " desc=" + (error?.description ?: "").take(60) +
                                " host=" + (
                                    runCatching {
                                        android.net.Uri.parse(failedUrl).host
                                    }.getOrNull() ?: "-"
                                    )
                        )
                    }
                    // vc103: a restored tab must not stay stuck on the
                    // error page. Retry the tab's real URL once, and
                    // never let the error URL become the tab's address.
                    if (request?.isForMainFrame != true) return
                    val failing = request.url?.toString().orEmpty()
                    if (isErrorPageUrl(failing)) return
                    val real = tab.url.takeIf { it.startsWith("http") } ?: failing
                    if (!real.startsWith("http")) return
                    Diagnostics.trace(
                        "tab-error",
                        "code=" + (error?.errorCode ?: 0) +
                            " url=" + shortUrlHash(real) +
                            " retry=" + (if (tabRetryCount[tab.id] == null) 1 else 0)
                    )
                    if ((tabRetryCount[tab.id] ?: 0) >= 1) return
                    tabRetryCount[tab.id] = 1
                    mainHandler.postDelayed({
                        runCatching { webViews[tab.id]?.loadUrl(real) }
                    }, 1500)
                }
                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?
                ) {
                    // vc119: TikTok's shell loads and answers 4xx/5xx to the
                    // document or to its API — that is the black page.
                    val failedUrl = request?.url?.toString().orEmpty()
                    if (!isTikTokHostUrl(failedUrl)) return
                    Diagnostics.trace(
                        "tt-page",
                        "http main=" + (if (request?.isForMainFrame == true) 1 else 0) +
                            " code=" + (errorResponse?.statusCode ?: 0) +
                            " host=" + (
                                runCatching {
                                    android.net.Uri.parse(failedUrl).host
                                }.getOrNull() ?: "-"
                                )
                    )
                }
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    // vc116: TikTok-only identity and policies, per host.
                    runCatching { view?.let { applySiteSettings(it, url, desktopSite) } }
                    // Reload-loop guard, last resort only: the
                    // SAME page starting over and over. A normal
                    // redirect chain (Instagram reel -> login ->
                    // continue-on-web) visits distinct pages and
                    // must never trip this or show the message.
                    if (url != null) {
                        val now = System.currentTimeMillis()
                        val byPage = pageStartLog.getOrPut(tab.id) { mutableMapOf() }
                        val starts = byPage.getOrPut(pageLoopKey(url)) { mutableListOf() }
                        starts.removeAll { now - it > 10000 }
                        starts.add(now)
                        if (starts.size > 10) {
                            byPage.clear()
                            view?.stopLoading()
                            Engine.showMessage(tr("الصفحة كانت تعيد التحميل بشكل متكرر فأوقفتها — جرّب تحديث الصفحة"))
                            return
                        }
                    }
                    if (url != null && url != tab.url) {
                        capturedMedia.remove(tab.id)
                        pageLinks.remove(tab.id)
                        pageNotices.remove(tab.id)
                        if (tab.id == selectedId) refreshDetectedCount()
                    }
                    if (url != null && !isErrorPageUrl(url)) {
                        tab.url = url
                        if (tab.id == selectedId && !addressEditingState) address = displayAddress(url)
                    }
                    if (tab.id == selectedId) progress = 1
                }
                override fun onPageFinished(view: WebView?, url: String?) {
                    if (isTikTokHostUrl(url)) traceTikTokPage(view, url)
                    if (tab.id == selectedId) {
                        progress = 100
                        refreshingState.value = false
                        pullOffsetState.value = 0f
                    }
                    if (!tab.incognito) {
                        runCatching { CookieManager.getInstance().flush() }
                        // vc105: signing in to YouTube/Google happens in
                        // this browser. Once such a page settles, the
                        // session is handed to the extraction service in
                        // the background (debounced inside the uploader).
                        if (url != null && YouTubeCookies.isSessionHost(url)) {
                            runCatching {
                                Thread {
                                    runCatching { YouTubeCookies.upload(context) }
                                }.apply {
                                    isDaemon = true
                                    name = "trism-yt-cookies"
                                }.start()
                            }
                        }
                    }
                    if (tab.id == selectedId) {
                        canBack = view?.canGoBack() == true
                        canForward = view?.canGoForward() == true
                    }
                    if (url != null && !isErrorPageUrl(url)) {
                        tabRetryCount.remove(tab.id)
                        tab.url = url
                        if (tab.id == selectedId && !addressEditingState) address = displayAddress(url)
                        if (!tab.incognito) {
                            history = (listOf(url) + history.filter { it != url }).toMutableList()
                            store.saveHistory(history)
                        }
                    }
                    if (darkState) applyDark(view)
                    applyDesktopViewport(view)
                    if (tab.id == selectedId) scanPageLinks(view)
                    val finishedTabId = tab.id
                    val finishedUrl = url
                    listOf(1500L, 4000L).forEach { delayMs ->
                        mainHandler.postDelayed({
                            if (selectedId == finishedTabId &&
                                webViews[finishedTabId]?.url == finishedUrl
                            ) {
                                applyDesktopViewport(webViews[finishedTabId])
                                scanPageLinks(webViews[finishedTabId])
                            }
                        }, delayMs)
                    }
                }
            }
            setDownloadListener { url, _, contentDisposition, mimeType, _ ->
                // Same drive-by guard as main-frame
                // navigations: confirm before starting.
                val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                val media = inferMedia(url, "download", tab.title)
                pendingBrowserDownload =
                    PendingBrowserDownload(
                        url = url,
                        fileName = fileName,
                        headers = browserHeaders(tab.url, url),
                        streamType = media?.streamType ?: "",
                        sourceUrl = tab.url,
                        sourceQuality = media?.quality ?: "",
                        isTorrent = url.startsWith("magnet:", true) ||
                            url.substringBefore('?')
                                .endsWith(".torrent", true)
                    )
            }
            // Pull-to-refresh: only from the very top of the
            // page, only a clearly vertical downward drag.
            // Mid-page scrolling, horizontal video scrubbing,
            // taps and pinch zoom never trigger it.
            val density = ctx.resources.displayMetrics.density
            val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop
            var downX = 0f
            var downY = 0f
            var pullEligible = false
            var pulling = false
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        pulling = false
                        pullEligible = !refreshingState.value &&
                            view.scrollY == 0 &&
                            !view.canScrollVertically(-1)
                        false
                    }
                    MotionEvent.ACTION_POINTER_DOWN -> {
                        if (pulling) {
                            pulling = false
                            pullOffsetState.value = 0f
                        }
                        pullEligible = false
                        false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!pullEligible || event.pointerCount != 1) {
                            false
                        } else {
                            val dx = event.x - downX
                            val dy = event.y - downY
                            if (!pulling && dy > touchSlop &&
                                dy > kotlin.math.abs(dx) * 1.5f &&
                                view.scrollY == 0 &&
                                !view.canScrollVertically(-1)
                            ) {
                                pulling = true
                                // Take the gesture over cleanly so
                                // the page/video does not stay pressed.
                                val cancel = MotionEvent.obtain(
                                    event.downTime, event.eventTime,
                                    MotionEvent.ACTION_CANCEL,
                                    event.x, event.y, event.metaState
                                )
                                view.onTouchEvent(cancel)
                                cancel.recycle()
                            }
                            if (pulling) {
                                pullOffsetState.value =
                                    ((dy - touchSlop) * 0.55f / density)
                                        .coerceIn(0f, 90f)
                                true
                            } else {
                                false
                            }
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val wasPulling = pulling
                        pulling = false
                        pullEligible = false
                        if (wasPulling) {
                            if (event.actionMasked == MotionEvent.ACTION_UP &&
                                pullOffsetState.value >= 56f
                            ) {
                                refreshingState.value = true
                                pullOffsetState.value = 56f
                                pageStartLog.remove(tab.id)
                                if (isGoogleHomeUrl(tab.url)) {
                                    loadGoogleHome()
                                } else {
                                    reload()
                                }
                                // Never spin forever if the load stalls.
                                mainHandler.postDelayed({
                                    if (refreshingState.value) {
                                        refreshingState.value = false
                                        pullOffsetState.value = 0f
                                    }
                                }, 20000)
                            } else {
                                pullOffsetState.value = 0f
                            }
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }
            if (loadInitialUrl) loadBrowserUrl(tab.url, desktopSite)
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(Modifier.fillMaxSize()) {
            // ── Top bar: tabs count, address pill, refresh, downloads, menu ──
            Row(
                Modifier.fillMaxWidth().background(Surface).padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(34.dp).clip(RoundedCornerShape(8.dp))
                        .background(P.ControlBg).border(1.dp, P.BorderDefault, RoundedCornerShape(8.dp))
                        .clickable { showTabs = true },
                    contentAlignment = Alignment.Center
                ) {
                    Text("${tabs.size}", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Spacer(Modifier.width(8.dp))
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(P.InputBg)
                        .border(1.dp, P.BorderDefault, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (address.startsWith("https://", true)) {
                        Icon(Icons.Default.Lock, contentDescription = tr("اتصال آمن"), tint = Green, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    BasicTextField(
                        value = address,
                        onValueChange = { address = it },
                        singleLine = true,
                        textStyle = TextStyle(color = TextMain, fontSize = 14.sp, textDirection = TextDirection.Ltr),
                        cursorBrush = SolidColor(Violet),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { load(address) }),
                        // Clipboard is read only from the explicit
                        // paste button, never on focus/open.
                        modifier = Modifier.weight(1f).onFocusChanged { focus ->
                            addressEditing = focus.isFocused
                        },
                        decorationBox = { inner ->
                            Box {
                                if (address.isEmpty()) {
                                    Text(tr("بحث"), color = TextMuted, fontSize = 14.sp)
                                }
                                inner()
                            }
                        }
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Default.ContentPaste, contentDescription = tr("لصق رابط"), tint = TextMuted,
                        modifier = Modifier.size(20.dp).clickable {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val text = runCatching {
                                cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                            }.getOrNull()
                            val link = clipboardLink(text)
                            if (link != null) {
                                clipboardSuggestion = link
                                    .takeIf { it != address && it != selected.url }
                                address = link
                            } else {
                                Engine.showMessage(tr("لا رابط في الحافظة"))
                            }
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        Icons.Default.Refresh, contentDescription = tr("تحديث"), tint = TextMuted,
                        modifier = Modifier.size(20.dp).clickable {
                            val webView = webViews[selected.id]
                            pageStartLog.remove(selected.id)
                            if (isGoogleHomeUrl(selected.url)) webView?.loadGoogleHome() else webView?.reload()
                        }
                    )
                }
                Box {
                    IconButton(onClick = { openAllFiles() }) {
                        Icon(Icons.Default.Download, contentDescription = tr("ملفات مكتشفة قابلة للتنزيل"), tint = TextMain)
                    }
                    if (detectedCount > 0) {
                        Box(
                            Modifier.align(Alignment.TopEnd).size(17.dp).clip(CircleShape).background(P.Danger),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("$detectedCount", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = tr("القائمة"), tint = TextMain)
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        modifier = Modifier.background(P.Overlay).border(1.dp, P.BorderSubtle, RoundedCornerShape(10.dp)).width(290.dp)
                    ) {
                        // No nested verticalScroll here: DropdownMenu scrolls itself;
                        // a scrollable Column inside it crashes with infinite height.
                        Column(Modifier.width(290.dp)) {
                            MenuRow(tr("تبويب جديد")) { showMenu = false; newTab() }
                            MenuRow(tr("تصفح خاص")) { showMenu = false; newTab(incognito = true) }
                            MenuRow(tr("رجوع إلى TRISM+")) { showMenu = false; onBackToDownloads() }
                            HorizontalDivider(color = P.BorderDefault)
                            MenuToggle(tr("حظر الإعلانات"), adBlock) { adBlock = it; webViews[selected.id]?.reload() }
                            MenuToggle(tr("التقاط صوت/فيديو"), captureMedia) { captureMedia = it }
                            MenuRow(tr("الملفات المكتشفة ($detectedCount)")) {
                                showMenu = false; openAllFiles()
                            }
                            MenuRow(tr("موارد الصفحة")) {
                                showMenu = false; extractLinks(mediaOnly = false, title = tr("موارد الصفحة"))
                            }
                            HorizontalDivider(color = P.BorderDefault)
                            MenuRow(tr("السجل")) { showMenu = false; showHistory = true }
                            MenuRow(tr("الإشارات المرجعية")) { showMenu = false; showBookmarks = true }
                            MenuRow(tr("إضافة إشارة مرجعية")) {
                                showMenu = false
                                val current = webViews[selected.id]?.url ?: selected.url
                                if (current !in bookmarks) {
                                    bookmarks = (listOf(current) + bookmarks).toMutableList()
                                    store.saveBookmarks(bookmarks)
                                }
                                Engine.showMessage(tr("حُفظت الإشارة المرجعية"))
                            }
                            MenuRow(tr("نسخ الرابط")) {
                                showMenu = false
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("url", webViews[selected.id]?.url ?: selected.url))
                                Engine.showMessage(tr("نُسخ الرابط"))
                            }
                            MenuRow(tr("مشاركة الرابط")) {
                                showMenu = false
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, webViews[selected.id]?.url ?: selected.url)
                                }
                                context.startActivity(Intent.createChooser(intent, tr("مشاركة الرابط")))
                            }
                            HorizontalDivider(color = P.BorderDefault)
                            MenuToggle(tr("الوضع الليلي للصفحة"), darkPage) {
                                darkPage = it
                                webViews[selected.id]?.let { wv ->
                                    val js = if (it) {
                                        """(function(){var s=document.createElement('style');s.id='trism-dark';s.innerHTML='html{filter:invert(1) hue-rotate(180deg);background:#111}img,video{filter:invert(1) hue-rotate(180deg)}';document.documentElement.appendChild(s);})()"""
                                    } else {
                                        """(function(){var s=document.getElementById('trism-dark');if(s)s.remove();})()"""
                                    }
                                    wv.evaluateJavascript(js, null)
                                }
                            }
                            MenuToggle(tr("موقع سطح المكتب"), desktopSite) {
                                desktopSite = it
                                webViews[selected.id]?.let { wv ->
                                    wv.settings.userAgentString =
                                        if (it) DESKTOP_UA else mobileChromeUa(context)
                                    wv.settings.useWideViewPort = true
                                    wv.settings.loadWithOverviewMode = true
                                    // Widen/restore the viewport and the
                                    // initial zoom right away, then reload
                                    // so the server also sees the new UA;
                                    // onPageFinished re-applies both.
                                    val density = wv.resources.displayMetrics.density
                                    val cssWidth = if (density > 0f) {
                                        (wv.width / density).toInt()
                                    } else {
                                        0
                                    }
                                    wv.setInitialScale(
                                        if (it && cssWidth > 0) {
                                            (cssWidth * 100 / DESKTOP_VIEWPORT_WIDTH)
                                                .coerceIn(20, 100)
                                        } else {
                                            0
                                        }
                                    )
                                    wv.evaluateJavascript(
                                        desktopViewportScript(it, cssWidth), null
                                    )
                                    wv.reload()
                                }
                            }
                            MenuToggle(tr("تفعيل JavaScript"), jsEnabled) {
                                jsEnabled = it
                                webViews[selected.id]?.let { wv ->
                                    wv.settings.javaScriptEnabled = it
                                    wv.reload()
                                }
                            }
                            MenuRow(tr("بحث في الصفحة")) { showMenu = false; showFind = true }
                            MenuRow(tr("عرض مصدر الصفحة")) {
                                showMenu = false
                                webViews[selected.id]?.evaluateJavascript(
                                    "(function(){return document.documentElement.outerHTML.slice(0,60000);})()"
                                ) { raw -> pageSource = parseJsString(raw) ?: tr("تعذر قراءة المصدر") }
                            }
                            HorizontalDivider(color = P.BorderDefault)
                            MenuRow(tr("استنساخ التبويب")) { showMenu = false; newTab(selected.url, selected.incognito) }
                            MenuRow(tr("فتح روابط الحافظة بتبويبات")) {
                                showMenu = false
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString() ?: ""
                                val urls = Regex("""https?://[^\s"'<>]+""").findAll(text).map { it.value }.distinct().take(20).toList()
                                if (urls.isEmpty()) Engine.showMessage(tr("لا روابط في الحافظة"))
                                else urls.forEach { newTab(it) }
                            }
                            MenuRow(tr("مسح بيانات التصفح")) {
                                showMenu = false
                                CookieManager.getInstance().removeAllCookies(null)
                                WebStorage.getInstance().deleteAllData()
                                webViews.values.forEach { it.clearCache(true); it.clearHistory() }
                                history = mutableListOf()
                                store.saveHistory(history)
                                Engine.showMessage(tr("مُسحت بيانات التصفح والسجل"))
                            }
                        }
                    }
                }
            }

            // ── Copied-link suggestion, shown while the address bar is tapped ──
            val suggestion = clipboardSuggestion
            if (addressEditing && suggestion != null) {
                Row(
                    Modifier.fillMaxWidth().background(Surface)
                        .clickable { clipboardSuggestion = null; load(suggestion) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, tint = TextMuted, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(tr("الرابط الذي نسخته"), color = TextMain, fontSize = 15.sp)
                        Text(
                            suggestion, color = TextMuted, fontSize = 13.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(textDirection = TextDirection.Ltr)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Icon(Icons.Default.NorthWest, contentDescription = tr("الرابط الذي نسخته"), tint = TextMuted, modifier = Modifier.size(20.dp))
                }
                HorizontalDivider(color = P.BorderDefault)
            }

            // ── Thin loading progress ──
            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = Violet,
                    trackColor = P.TrackBg
                )
            } else {
                Spacer(Modifier.height(3.dp))
            }

            if (selected.incognito) {
                Row(
                    Modifier.fillMaxWidth().background(P.AccentSoft).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.VisibilityOff, contentDescription = null, tint = P.Danger, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("التصفح الخاص غير متاح مؤقتاً لأن WebView تشارك بيانات الجلسة بين التبويبات"), color = P.Danger, fontSize = 12.sp)
                }
            }

            // ── WebView ──
            Box(Modifier.fillMaxWidth().weight(1f)) {
                key(selected.id) {
                    AndroidView(
                        factory = {
                            val view = webViews[selected.id] ?: createBrowserWebView(selected)
                            runCatching {
                                (view.parent as? android.view.ViewGroup)?.removeView(view)
                            }
                            // vc103: a WebView paused on leave must be
                            // resumed on return, or its network stack
                            // stays parked and every load fails.
                            runCatching { view.onResume() }
                            runCatching { view.resumeTimers() }
                            view
                        },
                        update = { webView -> webViews[selected.id] = webView },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Pull-to-refresh indicator
                if (pullOffsetState.value > 0f || refreshingState.value) {
                    Box(
                        Modifier.align(Alignment.TopCenter)
                            .offset(y = (pullOffsetState.value).dp)
                            .size(40.dp).clip(CircleShape).background(Surface2)
                            .border(1.dp, P.CrystalRim, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (refreshingState.value) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = Violet,
                                strokeWidth = 2.5.dp
                            )
                        } else {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = tr("اسحب للتحديث"),
                                tint = if (pullOffsetState.value >= 56f) Green else TextMuted,
                                modifier = Modifier.size(22.dp)
                                    .rotate(pullOffsetState.value * 3f)
                            )
                        }
                    }
                }

                // Floating download button: small, in the corner, only when
                // the page holds a downloadable video; tapping it opens the
                // current-video download sheet.
                if (captureMedia && (videoCount > 0 || youTubeVideoId(selected.url) != null) && !showDetected) {
                    Box(
                        Modifier.align(Alignment.BottomEnd)
                            .padding(16.dp)
                            .size(56.dp)
                            .clip(RoundedCornerShape(16.dp)).background(Primary)
                            .border(1.dp, P.CrystalRim, RoundedCornerShape(16.dp))
                            .clickable { openDetected() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Download,
                            contentDescription = tr("تنزيل"),
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                        if (detectedCount > 0) Box(
                            Modifier.align(Alignment.TopStart).offset(x = (-4).dp, y = (-4).dp)
                                .size(20.dp).clip(CircleShape).background(P.Danger),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("$detectedCount", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // ── Tabs drawer ──
        if (showTabs) {
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier.fillMaxHeight().width(320.dp).background(Surface)
                        .border(1.dp, P.BorderDefault)
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tr("التبويبات"), color = TextMain, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                        Icon(Icons.Default.Search, contentDescription = tr("بحث"), tint = TextMuted, modifier = Modifier.size(20.dp))
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(10.dp))
                            .background(Surface2).padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicTextField(
                            value = tabSearch,
                            onValueChange = { tabSearch = it },
                            singleLine = true,
                            textStyle = TextStyle(color = TextMain, fontSize = 13.sp),
                            cursorBrush = SolidColor(Violet),
                            modifier = Modifier.weight(1f),
                            decorationBox = { inner ->
                                if (tabSearch.isEmpty()) Text(tr("بحث بالتبويبات"), color = TextMuted, fontSize = 13.sp)
                                inner()
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    val visibleTabs = tabs.withIndex().filter {
                        tabSearch.isBlank() ||
                            it.value.title.contains(tabSearch, true) ||
                            it.value.url.contains(tabSearch, true)
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        items(visibleTabs, key = { it.value.id }) { (index, tab) ->
                            val isCurrent = tab.id == selected.id
                            Row(
                                Modifier.fillMaxWidth()
                                    .background(if (isCurrent) P.AccentSoft else Color.Transparent)
                                    .clickable {
                                        selectedId = tab.id
                                        address = displayAddress(tab.url)
                                        refreshDetectedCount()
                                        showTabs = false
                                    }
                                    .padding(horizontal = 14.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${index + 1}.", color = TextMuted, fontSize = 14.sp, modifier = Modifier.width(34.dp))
                                if (tab.incognito) {
                                    Icon(Icons.Default.VisibilityOff, contentDescription = tr("خاص"), tint = P.Danger, modifier = Modifier.size(18.dp))
                                } else {
                                    Box(
                                        Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(Primary),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(tab.title.take(1).uppercase(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    tab.title,
                                    color = if (isCurrent) TextMain else TextMuted,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { closeTab(tab) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = tr("إغلاق التبويب"), tint = TextMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                            HorizontalDivider(color = P.Divider)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().background(Surface2).padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { webViews[selected.id]?.let { if (it.canGoBack()) it.goBack() } }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("رجوع"), tint = if (canBack) TextMain else TextMuted)
                        }
                        IconButton(onClick = { showTabs = false; load(HOME_URL) }) {
                            Icon(Icons.Default.Home, contentDescription = tr("الرئيسية"), tint = TextMain)
                        }
                        IconButton(onClick = { webViews[selected.id]?.let { if (it.canGoForward()) it.goForward() } }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = tr("تقدم"), tint = if (canForward) TextMain else TextMuted)
                        }
                        IconButton(onClick = { newTab(); showTabs = false }) {
                            Icon(Icons.Default.Add, contentDescription = tr("تبويب جديد"), tint = TextMain)
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight().background(Color(0x99000000)).clickable { showTabs = false })
            }
        }
    }

    if (showAllFiles) {
        // Full-screen detected-files list in the 1DM+ arrangement
        // (header, select-all toolbar, compact rows, bottom action bar),
        // rendered in Prism crystal colours — not a bottom sheet.
        val version = detectedVersion
        val files = detectedFor(selected.id).filter { it.downloadable }
        val notices = pageNotices[selected.id] ?: emptyList()
        var picked by remember(selected.id) { mutableStateOf<Set<String>?>(null) }
        // 1.0.19: preselect the best/first file so the counter and the
        // download button are never "1 file, 0 chosen, disabled".
        // 1.0.21: intersect with live keys so a stale pick can never
        // show "1 of 1" while downloading zero files; preselect is
        // synchronous in the counter below, not a later effect.
        val liveKeys = files.map { it.key }.toSet()
        // 1.0.23: preselect the preferred format (progressive, else
        // <=720p), never the 1080p video-only row.
        val effectivePicked = picked?.intersect(liveKeys)
            ?: preferredBrowserFormat(files)?.let { setOf(it.key) }
            ?: emptySet()
        // 1.0.23 one-shot queue: the first tap snapshots the distinct
        // selected files and queues exactly those; the button then
        // disables itself, so a double-tap or recomposition can
        // never queue the list again. Only user-selected files are
        // queued — never every discovered alternate.
        var queuedOnce by remember(selected.id) { mutableStateOf(false) }
        var queuedRowKeys by remember(selected.id) {
            mutableStateOf<Set<String>>(emptySet())
        }
        fun queue(media: DetectedMedia) {
            val item = Engine.add(
                media.url,
                fileName = media.suggestedFileName(selected.title),
                headers = browserHeaders(selected.url, media.url),
                startNow = false,
                streamType = media.streamType,
                dashRepresentationId = media.dashRepresentationId,
                muxAudioUrl = media.companionAudioUrl,
                muxAudioItag = media.companionAudioItag,
                muxAudioBytes = media.companionAudioBytes,
                sourceUrl = selected.url,
                sourceQuality = media.quality,
                totalBytes = media.sizeBytes
            )
            if (item != null) Engine.start(item.id)
        }
        Box(Modifier.fillMaxSize().background(Bg)) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().background(Surface)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showAllFiles = false }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("إغلاق"), tint = TextMain)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            tr("الملفات المكتشفة") + " (${files.size})",
                            color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold
                        )
                        Text(
                            selected.title.ifBlank { selected.url },
                            color = TextMuted, fontSize = 12.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = {
                        capturedMedia.remove(selected.id)
                        pageLinks.remove(selected.id)
                        pageNotices.remove(selected.id)
                        youTubeFormatsRequested.removeAll {
                            it.startsWith(selected.id + ":")
                        }
                        refreshDetectedCount()
                        showAllFiles = false
                    }) { Text(tr("مسح الكل"), color = Violet, fontSize = 12.sp) }
                }
                HorizontalDivider(color = Violet, thickness = 2.dp)
                notices.forEach { notice ->
                    Text(
                        tr(notice), color = P.Warning, fontSize = 11.sp, maxLines = 2,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
                Row(
                    Modifier.fillMaxWidth().background(Surface2)
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = files.isNotEmpty() && effectivePicked.size == files.size,
                        onCheckedChange = { all ->
                            UiFeedback.light()
                            picked = if (all) files.map { it.key }.toSet() else emptySet()
                        },
                        colors = CheckboxDefaults.colors(
                            checkedColor = Primary, uncheckedColor = TextMuted,
                            checkmarkColor = Color.White
                        )
                    )
                    Text(tr("تحديد الكل"), color = TextMain, fontSize = 13.sp)
                    Spacer(Modifier.weight(1f))
                    Text(tr("المحدد") + " ${effectivePicked.size} " + tr("من") + " ${files.size}", color = TextMuted, fontSize = 12.sp)
                }
                if (files.isEmpty()) {
                    Text(
                        if (youTubeFormatsLoading) {
                            tr("جارٍ جلب صيغ يوتيوب…")
                        } else if (youTubeVideoId(selected.url) != null) {
                            youTubeExtractionFailureMessage()
                        } else {
                            tr("لا صيغ قابلة للتنزيل مكتشفة بعد — شغّل الفيديو قليلاً ثم افتح القائمة من جديد.")
                        },
                        color = TextMuted, fontSize = 13.sp,
                        modifier = Modifier.padding(18.dp)
                    )
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(files, key = { it.key }) { media ->
                        val size = detectedSizes[media.key] ?: media.sizeBytes.takeIf { it > 0 }
                        val checked = media.key in effectivePicked
                        Row(
                            Modifier.fillMaxWidth()
                                .background(if (checked) P.AccentSoft else Color.Transparent)
                                .clickable {
                                    UiFeedback.light()
                                    picked = if (checked) effectivePicked - media.key else effectivePicked + media.key
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { on ->
                                    UiFeedback.light()
                                    picked = if (on) effectivePicked + media.key else effectivePicked - media.key
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = Primary, uncheckedColor = TextMuted,
                                    checkmarkColor = Color.White
                                )
                            )
                            Icon(
                                detectedIcon(media),
                                contentDescription = null,
                                tint = Violet,
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    media.title.ifBlank { detectedName(media.url) },
                                    color = TextMain, fontSize = 14.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    listOf(tr(media.kind), media.quality, media.format, size?.let { formatSize(it) } ?: "")
                                        .filter { it.isNotBlank() }.joinToString(" • "),
                                    color = TextMuted, fontSize = 11.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (media.note.isNotBlank()) {
                                    Text(
                                        tr(media.note), color = TextMuted, fontSize = 11.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    if (queuedOnce ||
                                        media.key in queuedRowKeys
                                    ) return@IconButton
                                    queuedRowKeys = queuedRowKeys + media.key
                                    queue(media)
                                    Engine.showMessage(tr("بدأ التنزيل"))
                                },
                                enabled = !queuedOnce &&
                                    media.key !in queuedRowKeys
                            ) {
                                Icon(
                                    Icons.Default.Download,
                                    contentDescription = tr("تنزيل"),
                                    tint = Violet
                                )
                            }
                        }
                        HorizontalDivider(color = P.Divider)
                    }
                }
                Row(
                    Modifier.fillMaxWidth().background(Surface)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { showAllFiles = false }) {
                        Text(tr("إغلاق"), color = Violet, fontSize = 13.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            if (queuedOnce) return@Button
                            queuedOnce = true
                            // Snapshot at tap time: distinct selected
                            // files only, exactly the counter's number.
                            val snapshot = files
                                .filter { it.key in effectivePicked }
                                .distinctBy { it.key }
                            snapshot.forEach { queue(it) }
                            Engine.showMessage(tr("بدأ التنزيل"))
                            showAllFiles = false
                        },
                        enabled = effectivePicked.isNotEmpty() && !queuedOnce,
                        colors = ButtonDefaults.buttonColors(containerColor = Primary)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("تنزيل") + " (${effectivePicked.size})", fontSize = 14.sp)
                    }
                }
            }
        }
    }

    if (showDetected) {
        // Reading detectedVersion subscribes this sheet to live rescans.
        val version = detectedVersion
        // 1.0.23 one-shot: this sheet queues exactly the one chosen
        // format, once — never every discovered alternate, and a
        // double-tap cannot queue it twice.
        var sheetQueued by remember(selected.id) { mutableStateOf(false) }
        val allFiles = detectedFor(selected.id)
        val notices = pageNotices[selected.id] ?: emptyList()
        val downloadableFiles = allFiles.filter { it.downloadable }
        val audioFiles = downloadableFiles.filter { it.kind == "صوت" }
            .sortedByDescending { detectedSizes[it.key] ?: it.sizeBytes }
        // 1.0.23 order: progressive (audio+video) first, then
        // <=720p; a 1080p video-only row never heads the sheet.
        // All formats stay listed (behind "more" when collapsed).
        val videoFiles = orderBrowserFormats(
            downloadableFiles.filter { it.kind != "صوت" && it.kind != "ملف" }
        )
        val otherFiles = downloadableFiles.filter { it.kind == "ملف" }
        // Default choice: the first row in that order — progressive
        // if one exists, else the best <=720p — else first audio.
        val defaultMedia = videoFiles.firstOrNull()
            ?: audioFiles.firstOrNull()
            ?: otherFiles.firstOrNull()
        // Real conversion choices (MP3 etc.) ride on the best source that
        // actually carries audio: a separate audio track if there is one,
        // else a progressive video file.
        val audioSource = audioFiles.firstOrNull()
            ?: videoFiles.firstOrNull { !it.note.contains("بلا صوت") }
            ?: videoFiles.firstOrNull()
        val convertOptions = when {
            !sheetVideoOnly -> emptyList()
            audioSource == null -> emptyList()
            showAllFormats -> AudioFormats.options
            else -> AudioFormats.options.take(2)
        }
        val chosenKey = selectedDetected.firstOrNull { key ->
            downloadableFiles.any { it.key == key } ||
                (key.startsWith("convert:") && audioSource != null)
        } ?: defaultMedia?.key
        val chosenMedia = downloadableFiles.firstOrNull { it.key == chosenKey }
        val chosenConvert = chosenKey
            ?.takeIf { it.startsWith("convert:") }
            ?.let { AudioFormats.byId(it.removePrefix("convert:")) }
        val visibleAudio = if (showAllFormats) audioFiles else emptyList()
        val visibleVideo = if (showAllFormats) videoFiles else videoFiles.take(3)
        val hiddenCount = (if (audioSource == null) 0
            else AudioFormats.options.size - convertOptions.size) +
            (audioFiles.size - visibleAudio.size) +
            (videoFiles.size - visibleVideo.size) +
            if (showAllFormats) 0 else otherFiles.size

        fun formatLabel(media: DetectedMedia): String {
            val quality = media.quality.ifBlank {
                media.format.takeIf { it.isNotBlank() && !it.contains('/') && it.length <= 12 }
                    ?: if (media.kind == "صوت") "M4A" else "MP4"
            }
            return when {
                media.kind == "صوت" ->
                    if (quality.isBlank()) tr("صوت") else tr("صوت ($quality)")
                media.qualityRank() >= 720 -> tr("جودة عالية ($quality)")
                media.qualityRank() in 1..480 -> tr("سريع ($quality)")
                quality.isNotBlank() -> tr("فيديو ($quality)")
                else -> tr("فيديو (${media.format.ifBlank { "MP4" }})")
            }
        }

        @Composable
        fun FormatRow(media: DetectedMedia) {
            val size = detectedSizes[media.key] ?: media.sizeBytes.takeIf { it > 0 }
            val isChosen = media.key == chosenKey
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { selectedDetected = setOf(media.key) }
                    .padding(horizontal = 10.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (media.kind == "صوت") Icons.Default.MusicNote else Icons.Default.Movie,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        formatLabel(media),
                        color = TextMain, fontSize = 15.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (media.note.isNotBlank()) {
                        Text(tr(media.note), color = TextMuted, fontSize = 11.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
                if (size != null) {
                    Text(formatSize(size), color = TextMuted, fontSize = 12.sp, maxLines = 1)
                    Spacer(Modifier.width(10.dp))
                }
                Box(
                    Modifier.size(26.dp).clip(CircleShape)
                        .background(if (isChosen) P.Warning else Color.Transparent)
                        .border(
                            1.5.dp,
                            if (isChosen) P.Warning else TextMuted,
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isChosen) {
                        Text("✓", color = Color.Black, fontSize = 15.sp,
                            fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        @Composable
        fun ConvertRow(option: AudioFormatOption) {
            val key = "convert:" + option.id
            val isChosen = key == chosenKey
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { selectedDetected = setOf(key) }
                    .padding(horizontal = 10.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        option.label,
                        color = TextMain, fontSize = 15.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        tr("تحويل صوت حقيقي بعد التنزيل"),
                        color = TextMuted, fontSize = 11.sp, maxLines = 1
                    )
                }
                Box(
                    Modifier.size(26.dp).clip(CircleShape)
                        .background(if (isChosen) P.Warning else Color.Transparent)
                        .border(
                            1.5.dp,
                            if (isChosen) P.Warning else TextMuted,
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isChosen) {
                        Text("✓", color = Color.Black, fontSize = 15.sp,
                            fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { showDetected = false },
            containerColor = P.Overlay,
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 22.dp)
            ) {
                Text(
                    sheetHeading, color = TextMain, fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    selected.title.ifBlank { selected.url },
                    color = TextMuted, fontSize = 12.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                notices.forEach { notice ->
                    Spacer(Modifier.height(4.dp))
                    Text(tr(notice), color = P.Warning, fontSize = 11.sp, maxLines = 2)
                }
                if (downloadableFiles.isEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        if (youTubeFormatsLoading) {
                            tr("جارٍ جلب صيغ يوتيوب…")
                        } else if (youTubeVideoId(selected.url) != null) {
                            youTubeExtractionFailureMessage()
                        } else {
                            tr("لا صيغ قابلة للتنزيل مكتشفة بعد — شغّل الفيديو قليلاً ثم افتح القائمة من جديد.")
                        },
                        color = TextMuted, fontSize = 13.sp
                    )
                }
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    if (convertOptions.isNotEmpty() || visibleAudio.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(14.dp))
                            Text(tr("الموسيقى"), color = TextMuted, fontSize = 13.sp)
                        }
                        items(convertOptions, key = { "convert:" + it.id }) { option ->
                            ConvertRow(option)
                        }
                        items(visibleAudio, key = { it.key }) { media -> FormatRow(media) }
                    }
                    if (visibleVideo.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(10.dp))
                            Text(tr("فيديو"), color = TextMuted, fontSize = 13.sp)
                        }
                        items(visibleVideo, key = { it.key }) { media -> FormatRow(media) }
                    }
                    if (showAllFormats && otherFiles.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(10.dp))
                            Text(tr("ملفات"), color = TextMuted, fontSize = 13.sp)
                        }
                        items(otherFiles, key = { it.key }) { media -> FormatRow(media) }
                    }
                }
                if (hiddenCount > 0) {
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { showAllFormats = true }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            tr("المزيد من التنسيقات ($hiddenCount)"),
                            color = TextMain, fontSize = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(tr("الكل ‹"), color = TextMuted, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    enabled = !sheetQueued &&
                        (chosenMedia != null || chosenConvert != null),
                    onClick = {
                        if (sheetQueued) return@Button
                        sheetQueued = true
                        val convert = chosenConvert
                        val media = if (convert != null) audioSource else chosenMedia
                        if (media == null) return@Button
                        val item = Engine.add(
                            media.url,
                            fileName = media.suggestedFileName(selected.title),
                            headers = browserHeaders(selected.url, media.url),
                            startNow = false,
                            streamType = media.streamType,
                            dashRepresentationId = media.dashRepresentationId,
                            convertToAudio = convert?.id ?: "",
                            muxAudioUrl = if (convert == null) {
                                media.companionAudioUrl
                            } else "",
                            muxAudioItag = if (convert == null) {
                                media.companionAudioItag
                            } else "",
                            muxAudioBytes = if (convert == null) {
                                media.companionAudioBytes
                            } else -1L,
                            sourceUrl = selected.url,
                            sourceQuality = media.quality,
                            totalBytes = media.sizeBytes
                        )
                        if (item != null) Engine.start(item.id)
                        Engine.showMessage(
                            if (convert != null) {
                                tr("بدأ التنزيل، وبعده التحويل إلى ${convert.extension.uppercase()}")
                            } else {
                                tr("بدأ تنزيل ${formatLabel(media)}")
                            }
                        )
                        showDetected = false
                    },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = P.Warning)
                ) {
                    Text(
                        tr("تنزيل"), color = Color.Black, fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = {
                        capturedMedia.remove(selected.id)
                        pageLinks.remove(selected.id)
                        pageNotices.remove(selected.id)
                        youTubeFormatsRequested.removeAll {
                            it.startsWith(selected.id + ":")
                        }
                        selectedDetected = emptySet()
                        refreshDetectedCount()
                        showDetected = false
                    }) { Text(tr("مسح الكل"), color = Violet, fontSize = 12.sp) }
                    TextButton(onClick = { showDetected = false }) {
                        Text(tr("إغلاق"), color = Violet, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    pendingBrowserDownload?.let { pending ->
        AlertDialog(
            onDismissRequest = { pendingBrowserDownload = null },
            title = {
                Text(
                    if (pending.isTorrent) tr("تأكيد بدء التورنت")
                    else tr("تأكيد التنزيل"),
                    color = TextMain
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr("طلبت هذه الصفحة بدء تنزيل. لن يبدأ أي شيء إلا بموافقتك."),
                        color = TextMuted, fontSize = 13.sp, lineHeight = 18.sp
                    )
                    Text(
                        pending.fileName, color = TextMain,
                        fontSize = 13.sp, lineHeight = 18.sp
                    )
                    Text(
                        pending.url, color = TextMuted, fontSize = 11.sp,
                        lineHeight = 15.sp, maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingBrowserDownload = null
                    Engine.add(
                        pending.url,
                        fileName = pending.fileName,
                        headers = pending.headers,
                        streamType = pending.streamType,
                        sourceUrl = pending.sourceUrl,
                        sourceQuality = pending.sourceQuality
                    )
                    Engine.showMessage(tr("أُرسل الرابط إلى محرك التنزيل"))
                }) { Text(tr("بدء التنزيل"), color = Violet) }
            },
            dismissButton = {
                TextButton(onClick = { pendingBrowserDownload = null }) {
                    Text(tr("إلغاء"), color = TextMuted)
                }
            },
            containerColor = P.Overlay,
            shape = RoundedCornerShape(16.dp)
        )
    }

    if (showFind) {
        AlertDialog(
            onDismissRequest = { showFind = false; webViews[selected.id]?.clearMatches() },
            title = { Text(tr("بحث في الصفحة"), color = TextMain) },
            text = {
                OutlinedTextField(
                    value = findQuery,
                    onValueChange = { findQuery = it },
                    singleLine = true,
                    label = { Text(tr("كلمة البحث")) }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (findQuery.isNotBlank()) webViews[selected.id]?.findAllAsync(findQuery)
                    showFind = false
                }) { Text(tr("ابحث"), color = Violet) }
            },
            dismissButton = {
                TextButton(onClick = { showFind = false; webViews[selected.id]?.clearMatches() }) { Text(tr("إغلاق"), color = TextMuted) }
            },
            containerColor = P.Overlay,
            shape = RoundedCornerShape(16.dp)
        )
    }

    if (pageSource != null) {
        AlertDialog(
            onDismissRequest = { pageSource = null },
            title = { Text(tr("مصدر الصفحة"), color = TextMain) },
            text = {
                Box(Modifier.height(420.dp).verticalScroll(rememberScrollState())) {
                    Text(pageSource ?: "", color = TextMuted, fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("source", pageSource ?: ""))
                    Engine.showMessage(tr("نُسخ المصدر"))
                }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Violet, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp)); Text(tr("نسخ"), color = Violet)
                }
            },
            dismissButton = { TextButton(onClick = { pageSource = null }) { Text(tr("إغلاق"), color = TextMuted) } },
            containerColor = P.Overlay,
            shape = RoundedCornerShape(16.dp)
        )
    }

    if (showBookmarks) {
        LinkListDialog(
            title = tr("الإشارات المرجعية"),
            links = bookmarks,
            onDismiss = { showBookmarks = false },
            onOpen = { showBookmarks = false; load(it) },
            onDelete = { link ->
                val before = bookmarks.toMutableList()
                bookmarks = bookmarks.filter { it != link }.toMutableList()
                store.saveBookmarks(bookmarks)
                UiFeedback.deleted {
                    bookmarks = before
                    store.saveBookmarks(bookmarks)
                }
            }
        )
    }
    if (showHistory) {
        LinkListDialog(
            title = tr("السجل"),
            links = history,
            onDismiss = { showHistory = false },
            onOpen = { showHistory = false; load(it) },
            onDelete = { link ->
                val before = history.toMutableList()
                history = history.filter { it != link }.toMutableList()
                store.saveHistory(history)
                UiFeedback.deleted {
                    history = before
                    store.saveHistory(history)
                }
            },
            extraActionLabel = tr("مسح السجل"),
            onExtraAction = {
                history = mutableListOf()
                store.saveHistory(history)
                showHistory = false
            }
        )
    }
    if (extractedLinks.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { extractedLinks = emptyList() },
            title = { Text("$linksTitle (${extractedLinks.size})", color = TextMain) },
            text = {
                LazyColumn(Modifier.height(420.dp)) {
                    items(extractedLinks) { link ->
                        Card(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                                val media = inferMedia(link, "resources", selected.title)
                                Engine.add(
                                    link,
                                    fileName = media?.suggestedFileName(selected.title) ?: "",
                                    headers = browserHeaders(selected.url, link),
                                    streamType = media?.streamType ?: "",
                                    sourceUrl = selected.url,
                                    sourceQuality = media?.quality ?: ""
                                )
                                Engine.showMessage(tr("أُضيف الرابط إلى التنزيلات"))
                            },
                            colors = CardDefaults.cardColors(containerColor = Surface)
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text(FileTypes.fileNameFromUrl(link), fontWeight = FontWeight.Bold, maxLines = 1, color = TextMain)
                                Text(link, maxLines = 2, color = TextMuted, fontSize = 12.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    // Explicit "download all" tap only: snapshot the
                    // distinct listed links and clear the dialog
                    // first, so it can never fire twice.
                    val snapshot = extractedLinks.distinct()
                    extractedLinks = emptyList()
                    // One folder per post: a batch that is nothing but
                    // photos lands in its own folder inside الصور, and a
                    // second batch of the same post gets a new folder.
                    // Compose state is read here, on the main thread; the
                    // background thread only works with these values.
                    val title = selected.title
                    val sourcePage = selected.url
                    Thread {
                        val photoBatch = snapshot.isNotEmpty() && snapshot.all {
                            inferMedia(it, "resources", title)?.kind == "صورة"
                        }
                        val batchFolder = if (photoBatch) {
                            uniquePostFolder(title)
                        } else ""
                        val added = mutableListOf<Pair<String, String>>()
                        snapshot.forEach { link ->
                            val media = inferMedia(link, "resources", title)
                            val item = Engine.add(
                                link,
                                fileName = media?.suggestedFileName(title) ?: "",
                                headers = browserHeaders(sourcePage, link),
                                startNow = false,
                                streamType = media?.streamType ?: "",
                                sourceUrl = sourcePage,
                                sourceQuality = media?.quality ?: "",
                                subFolder = batchFolder
                            )
                            Diagnostics.trace(
                                "dl-all",
                                "add " + link.take(120) + " -> " + (item?.id ?: "null")
                            )
                            if (item != null) added += link to item.id
                        }
                        // Start only what the user just picked, never every
                        // paused download in the list. A batch of photos is
                        // started 200 ms apart instead of all at once, and
                        // each start and outcome is breadcrumbed.
                        added.forEachIndexed { index, entry ->
                            if (index > 0) runCatching { Thread.sleep(200) }
                            runCatching { Engine.start(entry.second) }
                            Diagnostics.trace(
                                "dl-all",
                                "start " + entry.second + " " + entry.first.take(120)
                            )
                        }
                        val pending = added.map { it.second }.toMutableSet()
                        val deadline = System.currentTimeMillis() + 180_000L
                        while (pending.isNotEmpty() && System.currentTimeMillis() < deadline) {
                            runCatching { Thread.sleep(2_000) }
                            val current = Engine.items.value
                            pending.toList().forEach { id ->
                                val status = current.firstOrNull { it.id == id }?.status
                                if (status == DownloadStatus.COMPLETED ||
                                    status == DownloadStatus.FAILED ||
                                    status == DownloadStatus.CANCELLED
                                ) {
                                    Diagnostics.trace("dl-all", "done " + id + " " + status)
                                    pending.remove(id)
                                }
                            }
                        }
                    }.start()
                }) { Text(tr("تنزيل الكل"), color = Violet) }
            },
            dismissButton = {
                TextButton(onClick = { extractedLinks = emptyList() }) { Text(tr("إغلاق"), color = TextMuted) }
            },
            containerColor = P.Overlay,
            shape = RoundedCornerShape(16.dp)
        )
    }
}

@Composable
private fun MenuRow(label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextMain, fontSize = 15.sp)
    }
}

@Composable
private fun MenuToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable {
            UiFeedback.light(); onChange(!checked)
        }.padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextMain, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Checkbox(
            checked = checked,
            onCheckedChange = { UiFeedback.light(); onChange(it) },
            colors = CheckboxDefaults.colors(checkedColor = Primary, uncheckedColor = TextMuted, checkmarkColor = Color.White)
        )
    }
}

@Composable
private fun LinkListDialog(
    title: String,
    links: List<String>,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit,
    extraActionLabel: String? = null,
    onExtraAction: (() -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = TextMain) },
        text = {
            if (links.isEmpty()) Text(tr("لا يوجد شيء محفوظ بعد"), color = TextMuted)
            else LazyColumn(Modifier.height(420.dp)) {
                items(links) { link ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(link, Modifier.weight(1f).clickable { onOpen(link) }, maxLines = 2, color = TextMain, fontSize = 13.sp)
                        IconButton(onClick = { onDelete(link) }) {
                            Icon(Icons.Default.Close, contentDescription = tr("حذف"), tint = TextMuted)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (extraActionLabel != null && onExtraAction != null) {
                TextButton(onClick = onExtraAction) { Text(extraActionLabel, color = Violet) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("إغلاق"), color = TextMuted) } },
        containerColor = P.Overlay,
            shape = RoundedCornerShape(16.dp)
    )
}

private fun parseJsStringArray(raw: String?): List<String> {
    if (raw.isNullOrBlank() || raw == "null") return emptyList()
    return try {
        val inner = JSONArray("[$raw]").optString(0)
        val array = JSONArray(inner)
        List(array.length()) { array.optString(it) }.filter { it.isNotBlank() }
    } catch (_: Exception) {
        emptyList()
    }
}

internal fun parseJsString(raw: String?): String? {
    if (raw.isNullOrBlank() || raw == "null") return null
    return try {
        JSONArray("[$raw]").optString(0).ifBlank { null }
    } catch (_: Exception) {
        null
    }
}

private fun isMediaUrl(url: String): Boolean = isMediaStreamUrl(url)

fun isLikelyDownloadable(url: String): Boolean {
    val clean = url.substringBefore('?').substringBefore('#').lowercase()
    val extensions = listOf(
        ".zip", ".rar", ".7z", ".tar", ".gz", ".xz", ".apk", ".apks", ".aab",
        ".mp4", ".m4v", ".mkv", ".webm", ".mov", ".3gp", ".mp3", ".m4a", ".aac", ".ogg", ".wav", ".flac", ".opus",
        ".pdf", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx",
        ".jpg", ".jpeg", ".png", ".gif", ".webp", ".iso", ".exe", ".msi", ".dmg",
        ".deb", ".rpm", ".appimage", ".m3u8", ".mpd", ".torrent"
    )
    return extensions.any { clean.endsWith(it) }
}


private fun resolutionOf(url: String): String? =
    Regex("(?i)(2160|1440|1080|720|480|360|240)p").find(url)?.value?.lowercase()

private fun detectedName(url: String): String {
    var name = FileTypes.fileNameFromUrl(url)
    val generic = name.substringBefore('.').lowercase() in
        listOf("videoplayback", "download", "file", "index", "master", "playlist", "stream")
    if (generic || name.length < 5) {
        val host = try { URL(url).host ?: "" } catch (_: Exception) { "" }
        val ext = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "")
        val res = resolutionOf(url)
        name = listOf(host, res, ext).filter { !it.isNullOrBlank() }.joinToString(" · ")
            .ifBlank { name }
    }
    return name
}

private fun detectedIcon(media: DetectedMedia) = when {
    media.kind == "صوت" -> Icons.Default.MusicNote
    media.kind.contains("فيديو") || media.kind.contains("HLS") || media.kind.contains("DASH") ->
        Icons.Default.Movie
    listOf(".jpg", ".jpeg", ".png", ".gif", ".webp")
        .any { media.url.substringBefore('?').lowercase().endsWith(it) } -> Icons.Default.Image
    listOf(".zip", ".rar", ".7z", ".tar", ".gz", ".xz", ".apk", ".apks", ".iso")
        .any { media.url.substringBefore('?').lowercase().endsWith(it) } -> Icons.Default.Archive
    else -> Icons.Default.Description
}

/** Identity of the current page/video, for SPA navigation detection. */
private fun pageIdentity(url: String): String {
    val lower = url.lowercase()
    val youTubeId = Regex("[?&]v=([A-Za-z0-9_-]{6,})").find(url)?.groupValues?.get(1)
        ?: Regex("youtu\\.be/([A-Za-z0-9_-]{6,})").find(url)?.groupValues?.get(1)
        ?: Regex("/shorts/([A-Za-z0-9_-]{6,})").find(url)?.groupValues?.get(1)
    if (youTubeId != null && (lower.contains("youtube.") || lower.contains("youtu.be"))) {
        return "youtube:$youTubeId"
    }
    return url.substringBefore('#')
}

internal fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2fGB", bytes / 1073741824.0)
    bytes >= 1024L * 1024 -> String.format(Locale.US, "%.1fMB", bytes / 1048576.0)
    bytes >= 1024L -> String.format(Locale.US, "%.0fKB", bytes / 1024.0)
    else -> "${bytes}B"
}
