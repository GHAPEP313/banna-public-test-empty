package com.jaafar.prismdownload

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Transparent share target (original TRISM+ implementation).
 *
 * Sharing a video from YouTube / Instagram / Facebook lands here instead of
 * the main app: the activity window is translucent, so the source app stays
 * visible behind it, and only the download sheet rises over it — the flow
 * Jaafar asked for. Formats are extracted in the background with an
 * invisible WebView running the same MediaGrabber scan + network capture
 * the browser uses; the visible TRISM+ browser is never opened. Downloading
 * goes through the existing Engine (and its audio converter), then the
 * activity finishes and the user is back in the source app.
 */
class ShareActivity : ComponentActivity() {
    // One share window only (singleInstance + excludeFromRecents +
    // autoRemoveFromRecents + noHistory in the manifest): a second share
    // arrives here via onNewIntent and swaps the link in the same sheet
    // instead of stacking another TRISM+ card in the recents switcher.
    private val sharedUrl = mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedUrl.value = urlFromIntent(intent)
    }

    /** Close and drop the task entirely: no recents card left behind. */
    private fun closeShare() {
        finishAndRemoveTask()
    }

    private fun urlFromIntent(intent: Intent?): String? {
        // Facebook / Instagram / TikTok hide the link in different
        // places: EXTRA_TEXT prose, SUBJECT/TITLE, ClipData, or a
        // schemeless fb.watch/vm.tiktok.com string. Check them all —
        // missing it is how a share used to open the downloads list
        // with no sheet at all.
        val extrasText = intent?.extras?.keySet()?.mapNotNull { key ->
            runCatching { intent.extras?.get(key) as? String }.getOrNull()
        } ?: emptyList()
        val raw = extractSharedUrl(
            listOf(
                intent?.dataString,
                intent?.getStringExtra(Intent.EXTRA_TEXT),
                intent?.getStringExtra(Intent.EXTRA_SUBJECT),
                intent?.getStringExtra(Intent.EXTRA_TITLE),
                intent?.clipData?.let { clip ->
                    (0 until clip.itemCount).joinToString("\n") { i ->
                        listOfNotNull(
                            clip.getItemAt(i).text?.toString(),
                            clip.getItemAt(i).uri?.toString(),
                            clip.getItemAt(i).htmlText
                        ).joinToString("\n")
                    }
                }
            ) + extrasText
        )
        return raw?.let { rewriteAppSchemeUrl(it) ?: normalizeSharedPageUrl(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Engine.init(this)
        sharedUrl.value = urlFromIntent(intent)
        setContent {
            val url by sharedUrl
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(
                    colorScheme = darkColorScheme(
                        primary = P.Accent, onPrimary = Color.White,
                        background = Color.Transparent, surface = P.Overlay,
                        onBackground = P.Text1, onSurface = P.Text1,
                        onSurfaceVariant = P.Text2, outline = P.BorderDefault,
                        error = P.Danger
                    )
                ) {
                    // key(url): a second share reuses this activity/window
                    // and only restarts extraction for the new link.
                    key(url) {
                        ShareSheetScreen(
                            pageUrl = url,
                            onClose = { closeShare() },
                            onOpenInBrowser = {
                                if (!url.isNullOrBlank()) {
                                    startActivity(
                                        Intent(this@ShareActivity, MainActivity::class.java).apply {
                                            action = Intent.ACTION_VIEW
                                            data = Uri.parse(url)
                                            // Reuse the one MainActivity task
                                            // (singleTask) instead of a new card.
                                            addFlags(
                                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                                            )
                                        }
                                    )
                                }
                                closeShare()
                            },
                            onDownloadStarted = { label ->
                                Toast.makeText(
                                    this@ShareActivity,
                                    "بدأ التنزيل: $label",
                                    Toast.LENGTH_SHORT
                                ).show()
                                closeShare()
                            }
                        )
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ShareSheetScreen(
    pageUrl: String?,
    onClose: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onDownloadStarted: (String) -> Unit
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageTitle by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<DetectedMedia>>(emptyList()) }
    var notices by remember { mutableStateOf<List<String>>(emptyList()) }
    var sizes by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var failed by remember { mutableStateOf(pageUrl.isNullOrBlank()) }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var showAll by remember { mutableStateOf(false) }
    var retryKey by remember { mutableStateOf(0) }
    val sizeRequested = remember { mutableSetOf<String>() }
    val expandedManifests = remember { mutableSetOf<String>() }
    val directFile = pageUrl != null && isDirectFileUrl(pageUrl)

    fun headersFor(mediaUrl: String): String {
        val lines = mutableListOf<String>()
        val ua = webView?.settings?.userAgentString
            ?: WebSettings.getDefaultUserAgent(context)
        lines += "User-Agent: $ua"
        if (!pageUrl.isNullOrBlank() && pageUrl.startsWith("http")) {
            lines += "Referer: $pageUrl"
        }
        val cookies = listOfNotNull(
            pageUrl?.let { runCatching { CookieManager.getInstance().getCookie(it) }.getOrNull() },
            runCatching { CookieManager.getInstance().getCookie(mediaUrl) }.getOrNull()
        ).flatMap { it.split(';') }.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cookies.isNotEmpty()) lines += "Cookie: " + cookies.joinToString("; ")
        return lines.joinToString("\n")
    }

    fun fetchSize(media: DetectedMedia) {
        if (media.sizeBytes > 0 || media.streamType.isNotEmpty()) return
        if (media.key in sizes || !sizeRequested.add(media.key)) return
        val headers = headersFor(media.url)
        Thread {
            var size = -1L
            try {
                var conn = URL(media.url).openConnection() as HttpURLConnection
                conn.requestMethod = "HEAD"
                conn.instanceFollowRedirects = true
                conn.connectTimeout = 6000
                conn.readTimeout = 6000
                headers.lines().forEach { line ->
                    val parts = line.split(": ", limit = 2)
                    if (parts.size == 2) conn.setRequestProperty(parts[0], parts[1])
                }
                size = conn.contentLengthLong
                conn.disconnect()
                if (size <= 0) {
                    conn = URL(media.url).openConnection() as HttpURLConnection
                    conn.instanceFollowRedirects = true
                    conn.connectTimeout = 6000
                    conn.readTimeout = 6000
                    conn.setRequestProperty("Range", "bytes=0-0")
                    headers.lines().forEach { line ->
                        val parts = line.split(": ", limit = 2)
                        if (parts.size == 2) conn.setRequestProperty(parts[0], parts[1])
                    }
                    val range = conn.getHeaderField("Content-Range")
                    size = range?.substringAfterLast('/')?.toLongOrNull()
                        ?: conn.contentLengthLong
                    conn.disconnect()
                }
            } catch (_: Exception) {
                size = -1L
            }
            if (size > 0) mainHandler.post { sizes = sizes + (media.key to size) }
        }.start()
    }

    fun addMedia(media: DetectedMedia) {
        val merged = linkedMapOf<String, DetectedMedia>()
        items.forEach { merged[it.key] = it }
        val isNew = media.key !in merged
        merged[media.key] = merged[media.key]?.mergedWith(media) ?: media
        items = merged.values.sortedWith(
            compareByDescending<DetectedMedia> { it.downloadable }
                .thenByDescending { it.qualityRank() }
                .thenByDescending { it.sizeBytes }
        )
        if (items.any { it.downloadable }) {
            notices = notices.filterNot { it.contains("DRM") || it.contains("blob") }
            failed = false
        }
        if (isNew) {
            fetchSize(media)
            // Expand an HLS master / DASH manifest into its qualities.
            if (media.streamType.isNotEmpty() && expandedManifests.add(media.key)) {
                val headers = headersFor(media.url)
                Thread {
                    val text = try {
                        val conn = URL(media.url).openConnection() as HttpURLConnection
                        conn.instanceFollowRedirects = true
                        conn.connectTimeout = 8000
                        conn.readTimeout = 8000
                        headers.lines().forEach { line ->
                            val parts = line.split(": ", limit = 2)
                            if (parts.size == 2) conn.setRequestProperty(parts[0], parts[1])
                        }
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        conn.disconnect()
                        body
                    } catch (_: Exception) {
                        ""
                    }
                    if (text.isNotBlank()) {
                        val expanded = if (media.streamType == "hls") {
                            parseHlsVariants(media.url, text, media.title)
                        } else {
                            dashEntries(media.url, text, media.title)
                        }
                        if (expanded.isNotEmpty()) {
                            mainHandler.post {
                                if (expanded.size > 1 ||
                                    expanded.first().key != media.key
                                ) {
                                    items = items.filterNot { it.key == media.key }
                                }
                                expanded.forEach { addMedia(it) }
                            }
                        }
                    }
                }.start()
            }
        }
    }

    // Fallback extraction straight from the page HTML (og:video and the
    // JSON the page embeds: Facebook playable_url / browser_native_*,
    // Instagram video_url / video_versions, TikTok playAddr/downloadAddr).
    // The hidden WebView can hit a login wall on all three networks while
    // the served HTML still carries the stream URL.
    fun fetchHtmlFormats() {
        val base = pageUrl ?: return
        if (directFile) return
        val variants = mutableListOf(base)
        if (base.contains("facebook.com")) {
            variants += base.replace("www.facebook.com", "m.facebook.com")
        }
        val ua = mobileChromeUa(context)
        Thread {
            for (variant in variants) {
                try {
                    val conn = URL(variant).openConnection() as HttpURLConnection
                    conn.instanceFollowRedirects = true
                    conn.connectTimeout = 8000
                    conn.readTimeout = 10000
                    conn.setRequestProperty("User-Agent", ua)
                    conn.setRequestProperty("Accept-Language", "ar,en;q=0.8")
                    conn.setRequestProperty(
                        "Accept",
                        "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
                    )
                    val cookies = listOf(variant, base).mapNotNull {
                        runCatching { CookieManager.getInstance().getCookie(it) }.getOrNull()
                    }.flatMap { it.split(';') }.map { it.trim() }
                        .filter { it.isNotBlank() }.distinct()
                    if (cookies.isNotEmpty()) {
                        conn.setRequestProperty("Cookie", cookies.joinToString("; "))
                    }
                    if (conn.responseCode !in 200..299) {
                        conn.disconnect(); continue
                    }
                    val html = conn.inputStream.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        val out = java.io.ByteArrayOutputStream()
                        while (out.size() < 3 * 1024 * 1024) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                        }
                        String(out.toByteArray(), Charsets.UTF_8)
                    }
                    conn.disconnect()
                    val found = parseEmbeddedMedia(html, pageTitle)
                    if (found.isNotEmpty()) {
                        mainHandler.post { found.forEach { addMedia(it) } }
                        return@Thread
                    }
                } catch (_: Exception) {
                    // WebView extraction is still running in parallel.
                }
            }
        }.start()
    }

    fun scan() {
        val view = webView ?: return
        view.evaluateJavascript(MEDIA_SCAN_SCRIPT) { raw ->
            val result = parseMediaScan(parseJsString(raw)) ?: return@evaluateJavascript
            if (result.pageTitle.isNotBlank()) pageTitle = result.pageTitle
            result.items.forEach { addMedia(it) }
            if (result.notices.isNotEmpty()) {
                notices = (notices + result.notices).distinct()
            }
        }
    }

    // A direct file link needs no extraction at all.
    LaunchedEffect(pageUrl) {
        if (directFile && pageUrl != null) {
            inferMedia(pageUrl, "share")?.let { addMedia(it) }
        }
    }
    // Keep rescanning while the sheet is up: players expose the real
    // stream only after playback starts. Give up after ~30s with the
    // «افتح بالمتصفح» fallback instead of spinning forever.
    LaunchedEffect(pageUrl, retryKey) {
        if (directFile || pageUrl.isNullOrBlank()) return@LaunchedEffect
        failed = false
        fetchHtmlFormats()
        repeat(10) {
            kotlinx.coroutines.delay(3000)
            scan()
        }
        if (items.none { it.downloadable }) failed = true
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
    }

    val downloadable = items.filter { it.downloadable }
    val audioFiles = downloadable.filter { it.kind == "صوت" }
        .sortedByDescending { sizes[it.key] ?: it.sizeBytes }
    val videoFiles = downloadable.filter { it.kind != "صوت" && it.kind != "ملف" }
        .sortedWith(
            compareByDescending<DetectedMedia> { it.qualityRank() }
                .thenByDescending { sizes[it.key] ?: it.sizeBytes }
        )
    val otherFiles = downloadable.filter { it.kind == "ملف" }
    val defaultMedia = videoFiles.firstOrNull { it.qualityRank() in 1..720 }
        ?: videoFiles.firstOrNull()
        ?: audioFiles.firstOrNull()
        ?: otherFiles.firstOrNull()
    val audioSource = audioFiles.firstOrNull()
        ?: videoFiles.firstOrNull { !it.note.contains("بلا صوت") }
        ?: videoFiles.firstOrNull()
    val convertOptions = when {
        audioSource == null -> emptyList()
        showAll -> AudioFormats.options
        else -> AudioFormats.options.take(2)
    }
    val chosenKey = selectedKey?.takeIf { key ->
        downloadable.any { it.key == key } ||
            (key.startsWith("convert:") && audioSource != null)
    } ?: defaultMedia?.key
    val chosenMedia = downloadable.firstOrNull { it.key == chosenKey }
    val chosenConvert = chosenKey
        ?.takeIf { it.startsWith("convert:") }
        ?.let { AudioFormats.byId(it.removePrefix("convert:")) }
    val visibleAudio = if (showAll) audioFiles else emptyList()
    val visibleVideo = if (showAll) videoFiles else videoFiles.take(3)
    val hiddenCount = (AudioFormats.options.size - convertOptions.size) +
        (audioFiles.size - visibleAudio.size) +
        (videoFiles.size - visibleVideo.size) +
        if (showAll) 0 else otherFiles.size

    fun formatLabel(media: DetectedMedia): String {
        val quality = media.quality.ifBlank {
            media.format.takeIf { it.isNotBlank() && !it.contains('/') && it.length <= 12 }
                ?: if (media.kind == "صوت") "M4A" else "MP4"
        }
        return when {
            media.kind == "صوت" ->
                if (quality.isBlank()) "صوت" else "صوت ($quality)"
            media.qualityRank() >= 720 -> "جودة عالية ($quality)"
            media.qualityRank() in 1..480 -> "سريع ($quality)"
            quality.isNotBlank() -> "فيديو ($quality)"
            else -> "فيديو (MP4)"
        }
    }

    @Composable
    fun FormatRow(media: DetectedMedia) {
        val size = sizes[media.key] ?: media.sizeBytes.takeIf { it > 0 }
        val isChosen = media.key == chosenKey
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { selectedKey = media.key }
                .padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (media.kind == "صوت") Icons.Default.MusicNote else Icons.Default.Movie,
                contentDescription = null,
                tint = P.Text2,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    formatLabel(media),
                    color = P.Text1, fontSize = 15.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (media.note.isNotBlank()) {
                    Text(
                        media.note, color = P.Text2, fontSize = 11.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (size != null) {
                Text(formatSize(size), color = P.Text2, fontSize = 12.sp, maxLines = 1)
                Spacer(Modifier.width(10.dp))
            }
            Box(
                Modifier.size(26.dp).clip(CircleShape)
                    .background(if (isChosen) P.Warning else Color.Transparent)
                    .border(
                        1.5.dp,
                        if (isChosen) P.Warning else P.Text2,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isChosen) {
                    Text(
                        "✓", color = Color.Black, fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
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
                .clickable { selectedKey = key }
                .padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.MusicNote,
                contentDescription = null,
                tint = P.Text2,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    option.label,
                    color = P.Text1, fontSize = 15.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "تحويل صوت حقيقي بعد التنزيل",
                    color = P.Text2, fontSize = 11.sp, maxLines = 1
                )
            }
            Box(
                Modifier.size(26.dp).clip(CircleShape)
                    .background(if (isChosen) P.Warning else Color.Transparent)
                    .border(
                        1.5.dp,
                        if (isChosen) P.Warning else P.Text2,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isChosen) {
                    Text(
                        "✓", color = Color.Black, fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        // Invisible extraction WebView: full-size so players initialise,
        // alpha 0 so the source app stays visible behind the sheet.
        if (!directFile && !pageUrl.isNullOrBlank()) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        webView = this
                        // Alpha 0 but still VISIBLE: an INVISIBLE WebView
                        // may never start playback, and capture needs it.
                        alpha = 0f
                        isClickable = false
                        isFocusable = false
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.mixedContentMode =
                            WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        settings.safeBrowsingEnabled = true
                        settings.setSupportMultipleWindows(false)
                        settings.loadsImagesAutomatically = false
                        // Let the player start (muted below) so the real
                        // stream is captured without any visible browser.
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.userAgentString = mobileChromeUa(ctx)
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webChromeClient = object : WebChromeClient() {
                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                if (!title.isNullOrBlank()) pageTitle = title
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val url = request?.url?.toString() ?: return false
                                val scheme = url.substringBefore(":", "")
                                    .lowercase(Locale.US)
                                if (scheme.isNotEmpty() && scheme !in setOf(
                                        "http", "https", "data", "blob",
                                        "about", "javascript", "file"
                                    )
                                ) {
                                    // App-open attempts (instagram:// etc.):
                                    // load the web equivalent only if it is
                                    // not the page already being extracted.
                                    val webUrl = rewriteAppSchemeUrl(url)
                                    if (webUrl != null &&
                                        webUrl.substringBefore('?') !=
                                        (view?.url ?: "").substringBefore('?')
                                    ) {
                                        view?.loadUrl(webUrl)
                                    }
                                    return true
                                }
                                return false
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val url = request?.url?.toString() ?: return null
                                if (isMediaStreamUrl(url)) {
                                    inferMedia(url, "network", pageTitle)?.let { media ->
                                        mainHandler.post { addMedia(media) }
                                    }
                                }
                                return null
                            }

                            override fun onPageStarted(
                                view: WebView?,
                                url: String?,
                                favicon: Bitmap?
                            ) {
                                // New page (redirect chain): drop the
                                // previous page's formats, keep extracting.
                                if (url != null && url != pageUrl &&
                                    url.substringBefore('?') !=
                                    (pageUrl ?: "").substringBefore('?')
                                ) {
                                    items = emptyList()
                                    notices = emptyList()
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                runCatching { CookieManager.getInstance().flush() }
                                // Mute + play so capture sees the stream;
                                // nothing is visible or audible.
                                view?.evaluateJavascript(
                                    "(function(){document.querySelectorAll('video,audio')" +
                                        ".forEach(function(el){el.muted=true;el.volume=0;" +
                                        "var p=el.play&&el.play();if(p&&p.catch)p.catch(function(){});});})()",
                                    null
                                )
                                scan()
                                listOf(1500L, 4000L).forEach { delayMs ->
                                    mainHandler.postDelayed({ scan() }, delayMs)
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true &&
                                    items.none { it.downloadable }
                                ) {
                                    failed = true
                                }
                            }
                        }
                        loadUrl(pageUrl)
                    }
                },
                modifier = Modifier.fillMaxSize().alpha(0f)
            )
        }

        // Tap outside the sheet: back to the source app.
        Box(
            Modifier.fillMaxSize()
                .clickable { onClose() }
        )

        // The download sheet itself, over the transparent background.
        Column(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(Color(0xE6122A47))
                .border(
                    1.dp, P.BorderSubtle,
                    RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
                )
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(horizontal = 18.dp)
                .padding(top = 10.dp, bottom = 22.dp)
        ) {
            Box(
                Modifier.align(Alignment.CenterHorizontally)
                    .width(44.dp).height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(P.Text2)
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "تنزيل", color = P.Text1, fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        pageTitle.ifBlank {
                            pageUrl?.let {
                                runCatching { URL(it).host ?: it }.getOrDefault(it)
                            } ?: ""
                        },
                        color = P.Text2, fontSize = 12.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    Icons.Default.Close,
                    contentDescription = "إغلاق",
                    tint = P.Text2,
                    modifier = Modifier.size(26.dp)
                        .clip(CircleShape)
                        .clickable { onClose() }
                        .padding(2.dp)
                )
            }
            notices.forEach { notice ->
                Spacer(Modifier.height(4.dp))
                Text(notice, color = P.Warning, fontSize = 11.sp, maxLines = 2)
            }

            if (downloadable.isEmpty() && !failed) {
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        color = P.Accent,
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "عم جيب صيغات التحميل…",
                        color = P.Text1, fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        retryKey++
                        webView?.reload()
                    }) {
                        Text("إعادة محاولة", color = P.Accent, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            if (failed && downloadable.isEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(
                    if (pageUrl.isNullOrBlank()) {
                        "ما وصلني رابط من الشير — جرّب الشير مرة تانية، أو انسخ الرابط وافتح التطبيق."
                    } else {
                        "ما قدرت استخرج صيغات قابلة للتنزيل من هالرابط مباشرة."
                    },
                    color = P.Text2, fontSize = 13.sp
                )
                Spacer(Modifier.height(12.dp))
                if (!pageUrl.isNullOrBlank()) {
                    Button(
                        onClick = {
                            retryKey++
                            webView?.reload()
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = P.Warning)
                    ) {
                        Text(
                            "إعادة محاولة الاستخراج", color = Color.Black,
                            fontSize = 15.sp, fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Button(
                    onClick = onOpenInBrowser,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = P.AccentSolid)
                ) {
                    Text(
                        "افتح بالمتصفح", color = Color.White, fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                if (convertOptions.isNotEmpty() || visibleAudio.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(14.dp))
                        Text("الموسيقى", color = P.Text2, fontSize = 13.sp)
                    }
                    items(convertOptions, key = { "convert:" + it.id }) { option ->
                        ConvertRow(option)
                    }
                    items(visibleAudio, key = { it.key }) { media -> FormatRow(media) }
                }
                if (visibleVideo.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(10.dp))
                        Text("فيديو", color = P.Text2, fontSize = 13.sp)
                    }
                    items(visibleVideo, key = { it.key }) { media -> FormatRow(media) }
                }
                if (showAll && otherFiles.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(10.dp))
                        Text("ملفات", color = P.Text2, fontSize = 13.sp)
                    }
                    items(otherFiles, key = { it.key }) { media -> FormatRow(media) }
                }
            }
            if (hiddenCount > 0) {
                Row(
                    Modifier.fillMaxWidth()
                        .clickable { showAll = true }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "المزيد من التنسيقات ($hiddenCount)",
                        color = P.Text1, fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text("الكل ‹", color = P.Text2, fontSize = 13.sp)
                }
            }
            if (downloadable.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Button(
                    enabled = chosenMedia != null || chosenConvert != null,
                    onClick = {
                        val convert = chosenConvert
                        val media = if (convert != null) audioSource else chosenMedia
                        if (media == null) return@Button
                        val item = Engine.add(
                            media.url,
                            fileName = media.suggestedFileName(pageTitle),
                            headers = headersFor(media.url),
                            startNow = false,
                            streamType = media.streamType,
                            dashRepresentationId = media.dashRepresentationId,
                            convertToAudio = convert?.id ?: ""
                        )
                        if (item != null) Engine.startAll()
                        onDownloadStarted(
                            if (convert != null) {
                                "${convert.extension.uppercase()} — تحويل بعد التنزيل"
                            } else {
                                formatLabel(media)
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = P.Warning)
                ) {
                    Text(
                        "تنزيل", color = Color.Black, fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onOpenInBrowser) {
                        Text("افتح بالمتصفح", color = P.Accent, fontSize = 12.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onClose) {
                        Text("إغلاق", color = P.Accent, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

/**
 * Pull stream URLs out of served page HTML: OpenGraph/Twitter meta and
 * the JSON keys Facebook/Instagram/TikTok embed (playable_url,
 * browser_native_sd/hd_url, video_url, playAddr, downloadAddr), plus
 * any direct .mp4/.m3u8 URL. Original parsing of what the page serves.
 */
private fun parseEmbeddedMedia(html: String, pageTitle: String): List<DetectedMedia> {
    fun unescape(value: String): String = value
        .replace("\\/", "/")
        .replace("\\u0026", "&")
        .replace("&amp;", "&")
        .trim()
    val found = linkedMapOf<String, DetectedMedia>()
    fun add(rawUrl: String, quality: String = "") {
        val url = unescape(rawUrl)
        if (!url.startsWith("http")) return
        val media = inferMedia(url, "html", pageTitle) ?: return
        if (!isMediaStreamUrl(url)) return
        val labelled = if (quality.isNotBlank() && media.quality.isBlank()) {
            media.copy(quality = quality)
        } else media
        found[labelled.key] = labelled
    }
    // og:video / twitter stream meta, either attribute order.
    Regex(
        """<meta[^>]+(?:property|name)=["'](?:og:video(?::secure_url|:url)?|twitter:player:stream)["'][^>]+content=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    ).findAll(html).forEach { add(it.groupValues[1]) }
    Regex(
        """<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["'](?:og:video(?::secure_url|:url)?|twitter:player:stream)["']""",
        RegexOption.IGNORE_CASE
    ).findAll(html).forEach { add(it.groupValues[1]) }
    // Embedded JSON keys, HD first so the better rendition wins the key.
    val jsonKeys = listOf(
        "playable_url_quality_hd" to "HD",
        "browser_native_hd_url" to "HD",
        "playable_url" to "SD",
        "browser_native_sd_url" to "SD",
        "video_url" to "",
        "downloadAddr" to "",
        "playAddr" to "",
        "contentUrl" to ""
    )
    for ((key, quality) in jsonKeys) {
        Regex(""""$key"\s*:\s*"((?:https?:)?(?:\\?/){2}[^"]+)"""")
            .findAll(html)
            .forEach { match ->
                var value = match.groupValues[1]
                if (value.startsWith("//")) value = "https:$value"
                add(value, quality)
            }
    }
    // Any direct media URL left in the markup/scripts.
    Regex("""https?:(?:\\?/){2}[^\s"'<>\\]+""").findAll(html).forEach { match ->
        val candidate = unescape(match.value).trimEnd(')', ',', ';')
        if (isMediaStreamUrl(candidate)) add(candidate)
    }
    return found.values.toList()
}
