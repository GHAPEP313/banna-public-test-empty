package com.jaafar.prismdownload

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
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
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID

// TRISM+ browser identity (dark Prism-style), not 1DM+ white.
private val Bg = P.Canvas
private val Surface = P.Base
private val Surface2 = P.Raised
private val Violet = P.Accent
private val Primary = P.AccentSolid
private val TextMain = P.Text1
private val TextMuted = P.Text2
private val Green = P.Success

private const val HOME_URL = "https://www.google.com"

// Built-in Google start page: shown immediately for the first tab and every
// new tab, with no network round-trip and no sign-in/consent interstitial.
// The search field submits to Google Search exactly like the real homepage.
private const val GOOGLE_START_PAGE_HTML = """
<!DOCTYPE html>
<html lang="en" dir="ltr">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Google</title>
<style>
  * { box-sizing: border-box; }
  html, body { margin: 0; padding: 0; background: #f8f9fa; font-family: Arial, Helvetica, sans-serif; }
  body { min-height: 100vh; display: flex; flex-direction: column; align-items: center; padding: 28vh 20px 40px; }
  .logo { font-size: clamp(64px, 18vw, 92px); font-weight: 500; letter-spacing: -4px; line-height: 1; user-select: none; }
  .b { color: #4285f4; } .r { color: #ea4335; } .y { color: #fbbc05; } .g { color: #34a853; }
  form { width: min(92vw, 560px); margin-top: 34px; }
  .search { display: flex; align-items: center; gap: 8px; background: #fff; border: 1px solid #e8eaed;
            border-radius: 999px; padding: 6px 8px 6px 22px; box-shadow: 0 1px 6px rgba(32,33,36,.18); }
  input { flex: 1; min-width: 0; border: 0; outline: 0; background: transparent; font-size: 17px; color: #202124; padding: 10px 0; }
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

private fun WebView.loadGoogleHome() {
    loadDataWithBaseURL(HOME_URL, GOOGLE_START_PAGE_HTML, "text/html", "UTF-8", HOME_URL)
}

private fun WebView.loadBrowserUrl(url: String) {
    if (isGoogleHomeUrl(url)) loadGoogleHome() else loadUrl(url)
}

private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private val AD_HOSTS = listOf(
    "doubleclick.net", "googlesyndication.com", "googleadservices.com",
    "adservice.google.", "ads.yahoo.com", "amazon-adsystem.com",
    "adnxs.com", "adsrvr.org", "taboola.com", "outbrain.com",
    "criteo.com", "moatads.com", "scorecardresearch.com",
    "popads.net", "popcash.net", "propellerads.com", "adsterra.com",
    "exoclick.com", "juicyads.com", "trafficjunky.net", "mgid.com",
    "revcontent.com", "zedo.com", "adform.net", "smartadserver.com"
)

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    var url: String = HOME_URL,
    var title: String = "تبويب جديد",
    val incognito: Boolean = false
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen() {
    val context = LocalContext.current
    val store = remember { Engine.store() }
    val tabs = remember { mutableStateListOf(BrowserTab()) }
    var selectedId by remember { mutableStateOf(tabs.first().id) }
    val selected = tabs.firstOrNull { it.id == selectedId } ?: tabs.first()
    var address by remember(selected.id) { mutableStateOf(selected.url) }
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
    var linksTitle by remember { mutableStateOf("روابط قابلة للتنزيل") }
    var extractedLinks by remember { mutableStateOf<List<String>>(emptyList()) }
    var showFind by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var pageSource by remember { mutableStateOf<String?>(null) }
    val webViews = remember { mutableMapOf<String, WebView>() }
    val capturedMedia = remember { mutableMapOf<String, MutableSet<String>>() }
    val pageLinks = remember { mutableMapOf<String, MutableSet<String>>() }
    var detectedCount by remember { mutableStateOf(0) }
    var showDetected by remember { mutableStateOf(false) }
    var detectedSizes by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    val sizeRequested = remember { mutableSetOf<String>() }
    var selectedDetected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sortMode by remember { mutableStateOf(0) } // 0 default, 1 size, 2 name
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun detectedFor(tabId: String): List<String> =
        ((capturedMedia[tabId] ?: emptySet()) + (pageLinks[tabId] ?: emptySet())).distinct()

    fun refreshDetectedCount() {
        detectedCount = detectedFor(selectedId).size
    }

    fun fetchSize(url: String) {
        if (url in detectedSizes || !sizeRequested.add(url)) return
        Thread {
            var size = -1L
            try {
                var conn = URL(url).openConnection() as HttpURLConnection
                conn.requestMethod = "HEAD"
                conn.instanceFollowRedirects = true
                conn.connectTimeout = 6000
                conn.readTimeout = 6000
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) TRISMPlus/1.0")
                size = conn.contentLengthLong
                conn.disconnect()
                if (size <= 0) {
                    conn = URL(url).openConnection() as HttpURLConnection
                    conn.instanceFollowRedirects = true
                    conn.connectTimeout = 6000
                    conn.readTimeout = 6000
                    conn.setRequestProperty("Range", "bytes=0-0")
                    conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) TRISMPlus/1.0")
                    val range = conn.getHeaderField("Content-Range")
                    size = range?.substringAfterLast('/')?.toLongOrNull() ?: conn.contentLengthLong
                    conn.disconnect()
                }
            } catch (_: Exception) {
                size = -1L
            }
            if (size > 0) {
                mainHandler.post { detectedSizes = detectedSizes + (url to size) }
            }
        }.start()
    }

    fun scanPageLinks(webView: WebView?) {
        webView ?: return
        val tabId = selectedId
        val script = """
            (function() {
              var out = [];
              document.querySelectorAll('a[href],video[src],audio[src],source[src]').forEach(function(el) {
                var u = el.href || el.src || el.currentSrc;
                if (u && (u.indexOf('http://') === 0 || u.indexOf('https://') === 0)) out.push(u);
              });
              return JSON.stringify(Array.from(new Set(out)).slice(0, 400));
            })()
        """.trimIndent()
        webView.evaluateJavascript(script) { raw ->
            val found = parseJsStringArray(raw).filter { isLikelyDownloadable(it) }
            val set = pageLinks.getOrPut(tabId) { mutableSetOf() }
            set.addAll(found)
            if (tabId == selectedId) refreshDetectedCount()
            detectedFor(tabId).take(60).forEach { fetchSize(it) }
        }
    }

    fun openDetected() {
        scanPageLinks(webViews[selected.id])
        val files = detectedFor(selected.id)
        if (files.isEmpty()) {
            Engine.showMessage("لا ملفات قابلة للتنزيل مكتشفة في هذه الصفحة بعد")
        } else {
            selectedDetected = emptySet()
            sortMode = 0
            files.take(60).forEach { fetchSize(it) }
            showDetected = true
        }
    }

    val adBlockState by rememberUpdatedState(adBlock)
    val captureState by rememberUpdatedState(captureMedia)
    val darkState by rememberUpdatedState(darkPage)

    DisposableEffect(Unit) {
        onDispose {
            webViews.values.forEach { it.destroy() }
            webViews.clear()
        }
    }

    fun normalize(input: String): String {
        val value = input.trim()
        return when {
            value.startsWith("http://", true) || value.startsWith("https://", true) -> value
            value.contains('.') && !value.contains(' ') -> "https://$value"
            else -> "https://www.google.com/search?q=" + java.net.URLEncoder.encode(value, "UTF-8")
        }
    }

    fun load(url: String) {
        val normalized = normalize(url)
        val target = if (isGoogleHomeUrl(normalized)) HOME_URL else normalized
        selected.url = target
        address = target
        webViews[selected.id]?.loadBrowserUrl(target)
    }

    fun newTab(url: String = HOME_URL, incognito: Boolean = false) {
        val tab = BrowserTab(url = url, title = if (incognito) "خاص" else "تبويب جديد", incognito = incognito)
        tabs += tab
        selectedId = tab.id
        address = tab.url
        progress = 0
        detectedCount = 0
    }

    fun closeTab(tab: BrowserTab) {
        webViews.remove(tab.id)?.destroy()
        capturedMedia.remove(tab.id)
        pageLinks.remove(tab.id)
        tabs.remove(tab)
        if (tabs.isEmpty()) {
            val fresh = BrowserTab()
            tabs += fresh
            selectedId = fresh.id
            address = fresh.url
        } else if (selectedId == tab.id) {
            selectedId = tabs.last().id
            address = tabs.last().url
        }
        refreshDetectedCount()
    }

    fun extractLinks(mediaOnly: Boolean, title: String) {
        val webView = webViews[selected.id]
        if (webView == null) {
            Engine.showMessage("المتصفح لم يجهز بعد")
            return
        }
        val script = """
            (function() {
              var out = [];
              document.querySelectorAll('a[href],video[src],audio[src],source[src],img[src]').forEach(function(el) {
                var u = el.href || el.src || el.currentSrc;
                if (u && (u.indexOf('http://') === 0 || u.indexOf('https://') === 0)) out.push(u);
              });
              return JSON.stringify(Array.from(new Set(out)).slice(0, 400));
            })()
        """.trimIndent()
        webView.evaluateJavascript(script) { raw ->
            val found = parseJsStringArray(raw)
            val captured = capturedMedia[selected.id]?.toList() ?: emptyList()
            val merged = (captured + found).distinct()
            extractedLinks = if (mediaOnly) merged.filter { isMediaUrl(it) }
                else merged.filter { isLikelyDownloadable(it) }
            linksTitle = title
            if (extractedLinks.isEmpty()) {
                Engine.showMessage("لم أجد روابط قابلة للتنزيل في هذه الصفحة")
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
                        Icon(Icons.Default.Lock, contentDescription = "اتصال آمن", tint = Green, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    BasicTextField(
                        value = address,
                        onValueChange = { address = it },
                        singleLine = true,
                        textStyle = TextStyle(color = TextMain, fontSize = 14.sp),
                        cursorBrush = SolidColor(Violet),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { load(address) }),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Default.Refresh, contentDescription = "تحديث", tint = TextMuted,
                        modifier = Modifier.size(20.dp).clickable {
                            val webView = webViews[selected.id]
                            if (isGoogleHomeUrl(selected.url)) webView?.loadGoogleHome() else webView?.reload()
                        }
                    )
                }
                Box {
                    IconButton(onClick = { openDetected() }) {
                        Icon(Icons.Default.Download, contentDescription = "ملفات مكتشفة قابلة للتنزيل", tint = TextMain)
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
                        Icon(Icons.Default.MoreVert, contentDescription = "القائمة", tint = TextMain)
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        modifier = Modifier.background(P.Overlay).border(1.dp, P.BorderSubtle, RoundedCornerShape(10.dp)).width(290.dp)
                    ) {
                        // No nested verticalScroll here: DropdownMenu scrolls itself;
                        // a scrollable Column inside it crashes with infinite height.
                        Column(Modifier.width(290.dp)) {
                            MenuRow("تبويب جديد") { showMenu = false; newTab() }
                            MenuRow("تصفح خاص") { showMenu = false; newTab(incognito = true) }
                            MenuRow("رجوع إلى TRISM+") { showMenu = false; Engine.showMessage("أنت في متصفح TRISM+") }
                            HorizontalDivider(color = P.BorderDefault)
                            MenuToggle("حظر الإعلانات", adBlock) { adBlock = it; webViews[selected.id]?.reload() }
                            MenuToggle("التقاط صوت/فيديو", captureMedia) { captureMedia = it }
                            MenuRow("الملفات المكتشفة ($detectedCount)") {
                                showMenu = false; openDetected()
                            }
                            MenuRow("موارد الصفحة") {
                                showMenu = false; extractLinks(mediaOnly = false, title = "موارد الصفحة")
                            }
                            HorizontalDivider(color = P.BorderDefault)
                            MenuRow("السجل") { showMenu = false; showHistory = true }
                            MenuRow("الإشارات المرجعية") { showMenu = false; showBookmarks = true }
                            MenuRow("إضافة إشارة مرجعية") {
                                showMenu = false
                                val current = webViews[selected.id]?.url ?: selected.url
                                if (current !in bookmarks) {
                                    bookmarks = (listOf(current) + bookmarks).toMutableList()
                                    store.saveBookmarks(bookmarks)
                                }
                                Engine.showMessage("حُفظت الإشارة المرجعية")
                            }
                            MenuRow("نسخ الرابط") {
                                showMenu = false
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("url", webViews[selected.id]?.url ?: selected.url))
                                Engine.showMessage("نُسخ الرابط")
                            }
                            MenuRow("مشاركة الرابط") {
                                showMenu = false
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, webViews[selected.id]?.url ?: selected.url)
                                }
                                context.startActivity(Intent.createChooser(intent, "مشاركة الرابط"))
                            }
                            HorizontalDivider(color = P.BorderDefault)
                            MenuToggle("الوضع الليلي للصفحة", darkPage) {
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
                            MenuToggle("موقع سطح المكتب", desktopSite) {
                                desktopSite = it
                                webViews[selected.id]?.let { wv ->
                                    wv.settings.userAgentString =
                                        if (it) DESKTOP_UA else WebSettings.getDefaultUserAgent(context)
                                    wv.reload()
                                }
                            }
                            MenuToggle("تفعيل JavaScript", jsEnabled) {
                                jsEnabled = it
                                webViews[selected.id]?.let { wv ->
                                    wv.settings.javaScriptEnabled = it
                                    wv.reload()
                                }
                            }
                            MenuRow("بحث في الصفحة") { showMenu = false; showFind = true }
                            MenuRow("عرض مصدر الصفحة") {
                                showMenu = false
                                webViews[selected.id]?.evaluateJavascript(
                                    "(function(){return document.documentElement.outerHTML.slice(0,60000);})()"
                                ) { raw -> pageSource = parseJsString(raw) ?: "تعذر قراءة المصدر" }
                            }
                            HorizontalDivider(color = P.BorderDefault)
                            MenuRow("استنساخ التبويب") { showMenu = false; newTab(selected.url, selected.incognito) }
                            MenuRow("فتح روابط الحافظة بتبويبات") {
                                showMenu = false
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString() ?: ""
                                val urls = Regex("""https?://[^\s"'<>]+""").findAll(text).map { it.value }.distinct().take(20).toList()
                                if (urls.isEmpty()) Engine.showMessage("لا روابط في الحافظة")
                                else urls.forEach { newTab(it) }
                            }
                            MenuRow("مسح بيانات التصفح") {
                                showMenu = false
                                CookieManager.getInstance().removeAllCookies(null)
                                WebStorage.getInstance().deleteAllData()
                                webViews.values.forEach { it.clearCache(true); it.clearHistory() }
                                history = mutableListOf()
                                store.saveHistory(history)
                                Engine.showMessage("مُسحت بيانات التصفح والسجل")
                            }
                        }
                    }
                }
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
                    Modifier.fillMaxWidth().background(Color(0x332EC5E6)).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.VisibilityOff, contentDescription = null, tint = Color(0xFFFF7F8F), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("تصفح خاص: لا يُحفظ السجل، والكوكيز معطلة قدر ما يسمح WebView.", color = Color(0xFFFF7F8F), fontSize = 12.sp)
                }
            }

            // ── WebView ──
            Box(Modifier.fillMaxWidth().weight(1f)) {
                key(selected.id) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                webViews[selected.id] = this
                                settings.javaScriptEnabled = jsEnabled
                                settings.domStorageEnabled = true
                                settings.loadsImagesAutomatically = true
                                settings.mediaPlaybackRequiresUserGesture = true
                                settings.cacheMode = if (selected.incognito) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
                                settings.userAgentString =
                                    if (desktopSite) DESKTOP_UA else WebSettings.getDefaultUserAgent(ctx)
                                settings.setSupportZoom(true)
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                CookieManager.getInstance().setAcceptCookie(!selected.incognito)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, !selected.incognito)
                                webChromeClient = object : WebChromeClient() {
                                    override fun onReceivedTitle(view: WebView?, title: String?) {
                                        if (!title.isNullOrBlank()) selected.title = title
                                    }
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        progress = newProgress
                                        canBack = view?.canGoBack() == true
                                        canForward = view?.canGoForward() == true
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                        val url = request?.url?.toString() ?: return false
                                        if (request.isForMainFrame && isGoogleHomeUrl(url)) {
                                            selected.url = HOME_URL
                                            address = HOME_URL
                                            view?.loadGoogleHome()
                                            return true
                                        }
                                        if (url.startsWith("magnet:", true)) {
                                            Engine.showMessage("روابط magnet تحتاج محرك Torrent غير المفعّل في هذه النسخة")
                                            return true
                                        }
                                        if (isLikelyDownloadable(url) && request.isForMainFrame) {
                                            Engine.add(url)
                                            Engine.showMessage("أُرسل الرابط إلى محرك التنزيل")
                                            return true
                                        }
                                        return false
                                    }
                                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                        val url = request?.url?.toString() ?: return null
                                        val host = request.url.host?.lowercase() ?: ""
                                        if (adBlockState && AD_HOSTS.any { host.contains(it) }) {
                                            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                        }
                                        if (captureState && isMediaUrl(url)) {
                                            val set = capturedMedia.getOrPut(selected.id) { mutableSetOf() }
                                            if (set.add(url)) { refreshDetectedCount(); fetchSize(url) }
                                        }
                                        return null
                                    }
                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        if (url != null && url != selected.url) {
                                            capturedMedia.remove(selected.id)
                                            pageLinks.remove(selected.id)
                                            refreshDetectedCount()
                                        }
                                        if (url != null) {
                                            selected.url = url
                                            address = url
                                        }
                                        progress = 1
                                    }
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        progress = 100
                                        canBack = view?.canGoBack() == true
                                        canForward = view?.canGoForward() == true
                                        if (url != null) {
                                            selected.url = url
                                            address = url
                                            if (!selected.incognito) {
                                                history = (listOf(url) + history.filter { it != url }).toMutableList()
                                                store.saveHistory(history)
                                            }
                                        }
                                        if (darkState) applyDark(view)
                                        scanPageLinks(view)
                                    }
                                }
                                setDownloadListener { url, _, contentDisposition, mimeType, _ ->
                                    val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                                    Engine.add(url, fileName = fileName)
                                    Engine.showMessage("بدأ تنزيل $fileName")
                                }
                                loadBrowserUrl(selected.url)
                            }
                        },
                        update = { webView -> webViews[selected.id] = webView },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Floating captured-media button (1DM+-style grabber)
                if (captureMedia && detectedCount > 0) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(16.dp).size(52.dp)
                            .clip(RoundedCornerShape(16.dp)).background(Primary)
                            .border(1.dp, P.CrystalRim, RoundedCornerShape(16.dp))
                            .clickable { openDetected() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Download, contentDescription = "وسائط مكتشفة", tint = Color.White)
                        Box(
                            Modifier.align(Alignment.TopEnd).size(19.dp).clip(CircleShape).background(P.Danger),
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
                        Text("التبويبات", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                        Icon(Icons.Default.Search, contentDescription = "بحث", tint = TextMuted, modifier = Modifier.size(20.dp))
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
                                if (tabSearch.isEmpty()) Text("بحث بالتبويبات", color = TextMuted, fontSize = 13.sp)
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
                                        address = tab.url
                                        refreshDetectedCount()
                                        showTabs = false
                                    }
                                    .padding(horizontal = 14.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${index + 1}.", color = TextMuted, fontSize = 14.sp, modifier = Modifier.width(34.dp))
                                if (tab.incognito) {
                                    Icon(Icons.Default.VisibilityOff, contentDescription = "خاص", tint = Color(0xFFFF7F8F), modifier = Modifier.size(18.dp))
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
                                    Icon(Icons.Default.Close, contentDescription = "إغلاق التبويب", tint = TextMuted, modifier = Modifier.size(18.dp))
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
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = if (canBack) TextMain else TextMuted)
                        }
                        IconButton(onClick = { showTabs = false; load(HOME_URL) }) {
                            Icon(Icons.Default.Home, contentDescription = "الرئيسية", tint = TextMain)
                        }
                        IconButton(onClick = { webViews[selected.id]?.let { if (it.canGoForward()) it.goForward() } }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "تقدم", tint = if (canForward) TextMain else TextMuted)
                        }
                        IconButton(onClick = { newTab(); showTabs = false }) {
                            Icon(Icons.Default.Add, contentDescription = "تبويب جديد", tint = TextMain)
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight().background(Color(0x99000000)).clickable { showTabs = false })
            }
        }
    }

    if (showDetected) {
        val allFiles = detectedFor(selected.id)
        val files = when (sortMode) {
            1 -> allFiles.sortedByDescending { detectedSizes[it] ?: -1L }
            2 -> allFiles.sortedBy { detectedName(it).lowercase() }
            else -> allFiles
        }
        AlertDialog(
            onDismissRequest = { showDetected = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("تم اكتشاف ملفات!", color = TextMain, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Icon(Icons.Default.FilterList, contentDescription = "فرز", tint = TextMuted, modifier = Modifier.size(20.dp))
                }
            },
            text = {
                Column {
                    Text("اختر أي ملف لتنزيله (${files.size})", color = TextMuted, fontSize = 13.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "ملاحظة: عاين الرابط قبل التنزيل لتتجنب مشاكل مثل غياب الصوت أو شاشة فارغة بعد التنزيل.",
                        color = P.Warning, fontSize = 12.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = files.isNotEmpty() && selectedDetected.size == files.size,
                            onCheckedChange = { checked ->
                                selectedDetected = if (checked) files.toSet() else emptySet()
                            },
                            colors = CheckboxDefaults.colors(checkedColor = Primary, uncheckedColor = TextMuted, checkmarkColor = Color.White)
                        )
                        Text("تحديد الكل", color = TextMain, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Button(
                            onClick = { selectedDetected = emptySet(); sortMode = 0 },
                            colors = ButtonDefaults.buttonColors(containerColor = Primary)
                        ) { Text("إعادة تعيين", color = Color.White, fontSize = 12.sp) }
                    }
                    LazyColumn(Modifier.height(340.dp)) {
                        items(files, key = { it }) { link ->
                            val size = detectedSizes[link]
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    selectedDetected =
                                        if (link in selectedDetected) selectedDetected - link else selectedDetected + link
                                }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = link in selectedDetected,
                                    onCheckedChange = { checked ->
                                        selectedDetected =
                                            if (checked) selectedDetected + link else selectedDetected - link
                                    },
                                    colors = CheckboxDefaults.colors(checkedColor = Primary, uncheckedColor = TextMuted, checkmarkColor = Color.White)
                                )
                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(52.dp)) {
                                    FileTile(detectedIcon(link), FileTypes.categoryFor(link), size = 32.dp)
                                    if (size != null) {
                                        Text(formatSize(size), color = TextMuted, fontSize = 10.sp, maxLines = 1)
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(link, color = TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            detectedName(link), color = TextMain, fontSize = 13.sp,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                                        )
                                        val res = resolutionOf(link)
                                        if (res != null) {
                                            Spacer(Modifier.width(6.dp))
                                            Box(
                                                Modifier.clip(RoundedCornerShape(6.dp)).background(Primary)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text(res, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(color = P.Divider)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = {
                            capturedMedia.remove(selected.id)
                            pageLinks.remove(selected.id)
                            selectedDetected = emptySet()
                            refreshDetectedCount()
                            showDetected = false
                        }) { Text("مسح الكل", color = Violet, fontSize = 12.sp) }
                        TextButton(onClick = { sortMode = (sortMode + 1) % 3 }) {
                            Text(
                                when (sortMode) { 1 -> "فرز: الحجم"; 2 -> "فرز: الاسم"; else -> "فرز" },
                                color = Violet, fontSize = 12.sp
                            )
                        }
                        TextButton(onClick = {
                            val chosen = if (selectedDetected.isEmpty()) files else files.filter { it in selectedDetected }
                            chosen.forEach { Engine.add(it, fileName = detectedName(it), startNow = false) }
                            Engine.startAll()
                            Engine.showMessage("أُضيف ${chosen.size} ملف إلى التنزيلات")
                            showDetected = false
                        }) {
                            Text(
                                if (selectedDetected.isEmpty()) "تنزيل الكل" else "تنزيل (${selectedDetected.size})",
                                color = Violet, fontWeight = FontWeight.Bold, fontSize = 12.sp
                            )
                        }
                        TextButton(onClick = { showDetected = false }) { Text("إغلاق", color = Violet, fontSize = 12.sp) }
                    }
                }
            },
            confirmButton = {},
            containerColor = P.Overlay,
            shape = RoundedCornerShape(16.dp)
        )
    }

    if (showFind) {
        AlertDialog(
            onDismissRequest = { showFind = false; webViews[selected.id]?.clearMatches() },
            title = { Text("بحث في الصفحة", color = TextMain) },
            text = {
                OutlinedTextField(
                    value = findQuery,
                    onValueChange = { findQuery = it },
                    singleLine = true,
                    label = { Text("كلمة البحث") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (findQuery.isNotBlank()) webViews[selected.id]?.findAllAsync(findQuery)
                    showFind = false
                }) { Text("ابحث", color = Violet) }
            },
            dismissButton = {
                TextButton(onClick = { showFind = false; webViews[selected.id]?.clearMatches() }) { Text("إغلاق", color = TextMuted) }
            },
            containerColor = P.Overlay,
            shape = RoundedCornerShape(16.dp)
        )
    }

    if (pageSource != null) {
        AlertDialog(
            onDismissRequest = { pageSource = null },
            title = { Text("مصدر الصفحة", color = TextMain) },
            text = {
                Box(Modifier.height(420.dp).verticalScroll(rememberScrollState())) {
                    Text(pageSource ?: "", color = TextMuted, fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("source", pageSource ?: ""))
                    Engine.showMessage("نُسخ المصدر")
                }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Violet, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp)); Text("نسخ", color = Violet)
                }
            },
            dismissButton = { TextButton(onClick = { pageSource = null }) { Text("إغلاق", color = TextMuted) } },
            containerColor = P.Overlay,
            shape = RoundedCornerShape(16.dp)
        )
    }

    if (showBookmarks) {
        LinkListDialog(
            title = "الإشارات المرجعية",
            links = bookmarks,
            onDismiss = { showBookmarks = false },
            onOpen = { showBookmarks = false; load(it) },
            onDelete = {
                bookmarks = bookmarks.filter { link -> link != it }.toMutableList()
                store.saveBookmarks(bookmarks)
            }
        )
    }
    if (showHistory) {
        LinkListDialog(
            title = "السجل",
            links = history,
            onDismiss = { showHistory = false },
            onOpen = { showHistory = false; load(it) },
            onDelete = {
                history = history.filter { link -> link != it }.toMutableList()
                store.saveHistory(history)
            },
            extraActionLabel = "مسح السجل",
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
                                Engine.add(link)
                                Engine.showMessage("أُضيف الرابط إلى التنزيلات")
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
                    extractedLinks.forEach { Engine.add(it, startNow = false) }
                    Engine.startAll()
                    extractedLinks = emptyList()
                }) { Text("تنزيل الكل", color = Violet) }
            },
            dismissButton = {
                TextButton(onClick = { extractedLinks = emptyList() }) { Text("إغلاق", color = TextMuted) }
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
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextMain, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Checkbox(
            checked = checked,
            onCheckedChange = onChange,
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
            if (links.isEmpty()) Text("لا يوجد شيء محفوظ بعد", color = TextMuted)
            else LazyColumn(Modifier.height(420.dp)) {
                items(links) { link ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(link, Modifier.weight(1f).clickable { onOpen(link) }, maxLines = 2, color = TextMain, fontSize = 13.sp)
                        IconButton(onClick = { onDelete(link) }) {
                            Icon(Icons.Default.Close, contentDescription = "حذف", tint = TextMuted)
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
        dismissButton = { TextButton(onClick = onDismiss) { Text("إغلاق", color = TextMuted) } },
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

private fun parseJsString(raw: String?): String? {
    if (raw.isNullOrBlank() || raw == "null") return null
    return try {
        JSONArray("[$raw]").optString(0).ifBlank { null }
    } catch (_: Exception) {
        null
    }
}

private fun isMediaUrl(url: String): Boolean {
    val clean = url.substringBefore('?').substringBefore('#').lowercase()
    return listOf(".mp4", ".mkv", ".webm", ".mov", ".mp3", ".m4a", ".aac", ".ogg", ".wav", ".flac", ".m3u8")
        .any { clean.endsWith(it) }
}

fun isLikelyDownloadable(url: String): Boolean {
    val clean = url.substringBefore('?').substringBefore('#').lowercase()
    val extensions = listOf(
        ".zip", ".rar", ".7z", ".tar", ".gz", ".xz", ".apk", ".apks", ".aab",
        ".mp4", ".mkv", ".webm", ".mov", ".mp3", ".m4a", ".aac", ".ogg", ".wav", ".flac",
        ".pdf", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx",
        ".jpg", ".jpeg", ".png", ".gif", ".webp", ".iso", ".exe", ".msi", ".dmg",
        ".deb", ".rpm", ".appimage", ".m3u8", ".torrent"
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

private fun detectedIcon(url: String) = when {
    isMediaUrl(url) && listOf(".mp3", ".m4a", ".aac", ".ogg", ".wav", ".flac")
        .any { url.substringBefore('?').lowercase().endsWith(it) } -> Icons.Default.MusicNote
    isMediaUrl(url) -> Icons.Default.Movie
    listOf(".jpg", ".jpeg", ".png", ".gif", ".webp")
        .any { url.substringBefore('?').lowercase().endsWith(it) } -> Icons.Default.Image
    listOf(".zip", ".rar", ".7z", ".tar", ".gz", ".xz", ".apk", ".apks", ".iso")
        .any { url.substringBefore('?').lowercase().endsWith(it) } -> Icons.Default.Archive
    else -> Icons.Default.Description
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2fGB", bytes / 1073741824.0)
    bytes >= 1024L * 1024 -> String.format(Locale.US, "%.1fMB", bytes / 1048576.0)
    bytes >= 1024L -> String.format(Locale.US, "%.0fKB", bytes / 1024.0)
    else -> "${bytes}B"
}
