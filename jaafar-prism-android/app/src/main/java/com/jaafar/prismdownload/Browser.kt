package com.jaafar.prismdownload

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray
import java.util.UUID

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    var url: String = "https://example.com",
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
    var extractedLinks by remember { mutableStateOf<List<String>>(emptyList()) }
    val webViews = remember { mutableMapOf<String, WebView>() }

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
        selected.url = normalized
        address = normalized
        webViews[selected.id]?.loadUrl(normalized)
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (tab.id == selected.id) Color(0xFF164E63) else Color(0xFF111827)
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.clickable {
                        selectedId = tab.id
                        address = tab.url
                    }
                ) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (tab.incognito) {
                            Icon(Icons.Default.VisibilityOff, contentDescription = "تصفح خاص", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(tab.title.take(22), maxLines = 1)
                        if (tabs.size > 1) {
                            IconButton(onClick = {
                                webViews.remove(tab.id)?.destroy()
                                tabs.remove(tab)
                                if (selectedId == tab.id) {
                                    selectedId = tabs.first().id
                                    address = tabs.first().url
                                }
                            }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "إغلاق التبويب", modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }
            IconButton(onClick = {
                val tab = BrowserTab()
                tabs += tab
                selectedId = tab.id
                address = tab.url
            }) { Icon(Icons.Default.Add, contentDescription = "تبويب جديد") }
            IconButton(onClick = {
                val tab = BrowserTab(incognito = true, title = "خاص")
                tabs += tab
                selectedId = tab.id
                address = tab.url
            }) { Icon(Icons.Default.VisibilityOff, contentDescription = "تبويب خاص") }
        }

        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { webViews[selected.id]?.let { if (it.canGoBack()) it.goBack() } }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
            }
            IconButton(onClick = { webViews[selected.id]?.let { if (it.canGoForward()) it.goForward() } }) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "تقدم")
            }
            IconButton(onClick = { webViews[selected.id]?.reload() }) {
                Icon(Icons.Default.Refresh, contentDescription = "تحديث")
            }
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("العنوان أو البحث") }
            )
            Spacer(Modifier.width(6.dp))
            Button(onClick = { load(address) }) { Text("اذهب") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = {
                val current = webViews[selected.id]?.url ?: selected.url
                if (current !in bookmarks) {
                    bookmarks = (listOf(current) + bookmarks).toMutableList()
                    store.saveBookmarks(bookmarks)
                }
                Engine.showMessage("حُفظت الإشارة المرجعية")
            }) {
                Icon(Icons.Default.Bookmark, contentDescription = null)
                Spacer(Modifier.width(4.dp)); Text("إشارة")
            }
            TextButton(onClick = { showBookmarks = true }) { Text("الإشارات") }
            TextButton(onClick = { showHistory = true }) {
                Icon(Icons.Default.History, contentDescription = null)
                Spacer(Modifier.width(4.dp)); Text("السجل")
            }
            TextButton(onClick = {
                val webView = webViews[selected.id]
                if (webView == null) {
                    Engine.showMessage("المتصفح لم يجهز بعد")
                } else {
                    val script = """
                        (function() {
                          var out = [];
                          document.querySelectorAll('a[href],video[src],audio[src],source[src]').forEach(function(el) {
                            var u = el.href || el.src || el.currentSrc;
                            if (u && (u.indexOf('http://') === 0 || u.indexOf('https://') === 0)) out.push(u);
                          });
                          return JSON.stringify(Array.from(new Set(out)).slice(0, 300));
                        })()
                    """.trimIndent()
                    webView.evaluateJavascript(script) { raw ->
                        extractedLinks = parseJsStringArray(raw)
                            .filter { isLikelyDownloadable(it) }
                        if (extractedLinks.isEmpty()) {
                            Engine.showMessage("لم أجد روابط ملفات/وسائط قابلة للتنزيل في هذه الصفحة")
                        }
                    }
                }
            }) {
                Icon(Icons.Default.Download, contentDescription = null)
                Spacer(Modifier.width(4.dp)); Text("التقاط روابط")
            }
        }

        Box(
            Modifier.fillMaxWidth().weight(1f)
                .background(Color(0xFF0B1220), RoundedCornerShape(18.dp))
                .padding(2.dp)
        ) {
            key(selected.id) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        webViews[selected.id] = this
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadsImagesAutomatically = true
                        settings.mediaPlaybackRequiresUserGesture = true
                        settings.cacheMode = if (selected.incognito) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
                        settings.userAgentString = settings.userAgentString + " JaafarPrism/1.0"
                        CookieManager.getInstance().setAcceptCookie(!selected.incognito)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, !selected.incognito)
                        webChromeClient = object : WebChromeClient() {
                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                if (!title.isNullOrBlank()) selected.title = title
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val url = request?.url?.toString() ?: return false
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
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                if (url != null) {
                                    selected.url = url
                                    address = url
                                }
                            }
                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (url != null) {
                                    selected.url = url
                                    address = url
                                    if (!selected.incognito) {
                                        history = (listOf(url) + history.filter { it != url }).toMutableList()
                                        store.saveHistory(history)
                                    }
                                }
                            }
                        }
                        setDownloadListener { url, _, contentDisposition, mimeType, _ ->
                            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                            Engine.add(url, fileName = fileName)
                            Engine.showMessage("بدأ تنزيل $fileName")
                        }
                        loadUrl(selected.url)
                    }
                },
                update = { webView ->
                    webViews[selected.id] = webView
                },
                modifier = Modifier.fillMaxSize()
            )
            }
        }
        if (selected.incognito) {
            Text(
                "وضع خاص: لا يُحفظ السجل، والكوكيز معطلة لهذا التبويب قدر ما يسمح WebView.",
                color = Color(0xFFF9A8D4),
                modifier = Modifier.padding(top = 6.dp)
            )
        }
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
            title = { Text("روابط قابلة للتنزيل (${extractedLinks.size})") },
            text = {
                LazyColumn(Modifier.height(420.dp)) {
                    items(extractedLinks) { link ->
                        Card(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                                Engine.add(link)
                                Engine.showMessage("أُضيف الرابط إلى التنزيلات")
                            },
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text(FileTypes.fileNameFromUrl(link), fontWeight = FontWeight.Bold, maxLines = 1)
                                Text(link, maxLines = 2, color = Color(0xFF94A3B8))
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
                }) { Text("تنزيل الكل") }
            },
            dismissButton = {
                TextButton(onClick = { extractedLinks = emptyList() }) { Text("إغلاق") }
            }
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
        title = { Text(title) },
        text = {
            if (links.isEmpty()) Text("لا يوجد شيء محفوظ بعد")
            else LazyColumn(Modifier.height(420.dp)) {
                items(links) { link ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(link, Modifier.weight(1f).clickable { onOpen(link) }, maxLines = 2)
                        IconButton(onClick = { onDelete(link) }) {
                            Icon(Icons.Default.Close, contentDescription = "حذف")
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (extraActionLabel != null && onExtraAction != null) {
                TextButton(onClick = onExtraAction) { Text(extraActionLabel) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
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
