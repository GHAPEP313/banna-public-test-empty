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
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    // SnapTube music/video sheet ONLY for social shares (WhatsApp /
    // Facebook / Instagram / TikTok / X / YouTube). External apps,
    // browsers and direct file links (MediaFire etc.) get the normal
    // 1DM+-style download dialog instead.
    private val snapTubeSheet = mutableStateOf(false)
    // External torrent waiting for the user's confirmation. Nothing
    // is added to the engine before that tap.
    private val pendingTorrent = mutableStateOf<PendingConfirmation?>(null)

    private fun acceptShare(intent: Intent?) {
        pendingTorrent.value = null
        val url = urlFromIntent(intent)
        // The sharing app's package/referrer is not trusted (any app
        // can claim to be WhatsApp): the sheet choice depends only on
        // the link itself.
        snapTubeSheet.value = useSnapTubeShareSheet(url)
        sharedUrl.value = url
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!ExternalIntents.allow("share")) {
            Toast.makeText(
                this, tr("طلبات مشاركة كثيرة، حاول بعد قليل"),
                Toast.LENGTH_SHORT
            ).show()
            closeShare()
            return
        }
        if (handleTorrentShare(intent)) return
        acceptShare(intent)
    }

    /**
     * Magnet / .torrent shares wait for confirmation. FTP shares fall
     * through to the normal download dialog instead of starting here.
     */
    private fun handleTorrentShare(intent: Intent?): Boolean {
        val stream = intent?.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
        if (stream != null && stream.scheme == "content" &&
            (intent.type?.contains("bittorrent", true) == true ||
                stream.toString().endsWith(".torrent", true))) {
            lifecycleScope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openInputStream(stream)?.use {
                            SecurityPolicy.readLimited(it, 32 * 1024 * 1024)
                        }
                    }.getOrNull()
                }
                if (isFinishing || isDestroyed) return@launch
                if (bytes != null && bytes.isNotEmpty()) {
                    pendingTorrent.value = PendingConfirmation(
                        torrentBytes = bytes,
                        displayName = stream.lastPathSegment
                            ?.substringAfterLast('/') ?: "download.torrent",
                        isTorrent = true
                    )
                } else {
                    Toast.makeText(
                        this@ShareActivity, tr("تعذّرت قراءة ملف التورنت"),
                        Toast.LENGTH_SHORT
                    ).show()
                    closeShare()
                }
            }
            return true
        }
        val url = urlFromIntent(intent) ?: return false
        if (url.startsWith("magnet:", true) ||
            url.substringBefore('?').endsWith(".torrent", true)) {
            pendingTorrent.value = PendingConfirmation(
                url = url,
                displayName = if (url.startsWith("magnet:", true)) {
                    TorrentManager.magnetName(url)
                } else {
                    FileTypes.fileNameFromUrl(url)
                },
                isTorrent = true
            )
            return true
        }
        return false
    }

    /** Close and drop the task entirely: no recents card left behind. */
    private fun closeShare() {
        finishAndRemoveTask()
    }

    private fun urlFromIntent(intent: Intent?): String? {
        // Only EXTRA_TEXT (and the intent data) may carry the link.
        // Arbitrary string extras, SUBJECT/TITLE and ClipData are
        // ignored so another app cannot smuggle a link past the sheet
        // choice; EXTRA_STREAM is handled as a .torrent file only.
        val raw = extractSharedUrl(
            listOf(
                intent?.dataString,
                intent?.getStringExtra(Intent.EXTRA_TEXT)
            )
        )
        return raw?.let { rewriteAppSchemeUrl(it) ?: normalizeSharedPageUrl(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Engine.init(this)
        if (!ExternalIntents.allow("share")) {
            Toast.makeText(
                this, tr("طلبات مشاركة كثيرة، حاول بعد قليل"),
                Toast.LENGTH_SHORT
            ).show()
            closeShare()
            return
        }
        if (!handleTorrentShare(intent)) {
            acceptShare(intent)
        }
        setContent {
            val url by sharedUrl
            val snapTube by snapTubeSheet
            val settings by Engine.settings.collectAsState()
            val systemDark = isSystemInDarkTheme()
            // Themes (2026-12-29): same selection the main screen uses, so the share
            // sheet never shows a different theme than the app.
            val dark = P.applyThemeSelection(
                settings.themeId, settings.themeMode, settings.themeStyle,
                java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY),
                settings.theme, systemDark
            )
            CompositionLocalProvider(LocalLayoutDirection provides L10n.direction()) {
                MaterialTheme(
                    colorScheme = if (dark) darkColorScheme(
                        primary = P.Accent, onPrimary = Color.White,
                        background = Color.Transparent, surface = P.Overlay,
                        onBackground = P.Text1, onSurface = P.Text1,
                        onSurfaceVariant = P.Text2, outline = P.BorderDefault,
                        error = P.Danger
                    ) else lightColorScheme(
                        primary = P.Accent, onPrimary = Color.White,
                        background = Color.Transparent, surface = P.Overlay,
                        onBackground = P.Text1, onSurface = P.Text1,
                        onSurfaceVariant = P.Text2, outline = P.BorderDefault,
                        error = P.Danger
                    )
                ) {
                    // key(url): a second share reuses this activity/window
                    // and only restarts extraction for the new link.
                    key(url, snapTube) {
                        val openInBrowser: (String) -> Unit = { target ->
                            val dest = target.ifBlank { url.orEmpty() }
                            if (dest.isNotBlank()) {
                                startActivity(
                                    Intent(this@ShareActivity, MainActivity::class.java).apply {
                                        action = Intent.ACTION_VIEW
                                        data = Uri.parse(dest)
                                        addFlags(
                                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                                Intent.FLAG_ACTIVITY_SINGLE_TOP
                                        )
                                    }
                                )
                            }
                            closeShare()
                        }
                        val downloadStarted: (String) -> Unit = { label ->
                            Toast.makeText(
                                this@ShareActivity,
                                tr("بدأ التنزيل: $label"),
                                Toast.LENGTH_SHORT
                            ).show()
                            closeShare()
                        }
                        val confirmation = pendingTorrent.value
                        if (confirmation != null) {
                            AlertDialog(
                                onDismissRequest = { closeShare() },
                                containerColor = P.Overlay,
                                shape = RoundedCornerShape(16.dp),
                                title = {
                                    Text(
                                        tr("تأكيد بدء التورنت"),
                                        color = P.Text1, fontSize = 17.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                },
                                text = {
                                    Column(
                                        verticalArrangement =
                                            Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            tr("وصل هذا التورنت من خارج التطبيق. لن يبدأ أي تنزيل إلا بموافقتك."),
                                            color = P.Text2, fontSize = 13.sp,
                                            lineHeight = 18.sp
                                        )
                                        Text(
                                            confirmation.displayName,
                                            color = P.Text1, fontSize = 13.sp,
                                            lineHeight = 18.sp
                                        )
                                        confirmation.url?.let { torrentUrl ->
                                            Text(
                                                torrentUrl, color = P.Text3,
                                                fontSize = 11.sp,
                                                lineHeight = 15.sp,
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                },
                                confirmButton = {
                                    TextButton(onClick = {
                                        val bytes = confirmation.torrentBytes
                                        if (bytes != null) {
                                            // Verification is async; it
                                            // reports its own result.
                                            Engine.addTorrentBytes(
                                                bytes,
                                                confirmation.displayName
                                            )
                                        } else if (
                                            !confirmation.url.isNullOrBlank()
                                        ) {
                                            Engine.add(confirmation.url)
                                            Toast.makeText(
                                                this@ShareActivity,
                                                tr("أُضيف التورنت إلى التنزيلات"),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                        closeShare()
                                    }) {
                                        Text(
                                            tr("بدء التنزيل"), color = P.Accent,
                                            fontSize = 14.sp
                                        )
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { closeShare() }) {
                                        Text(
                                            tr("إلغاء"), color = P.Accent,
                                            fontSize = 14.sp
                                        )
                                    }
                                }
                            )
                        } else if (snapTube) {
                            ShareSheetScreen(
                                pageUrl = url,
                                onClose = { closeShare() },
                                onOpenInBrowser = { openInBrowser(url.orEmpty()) },
                                onDownloadStarted = downloadStarted
                            )
                        } else {
                            // External app / browser / direct file link:
                            // normal 1DM+-style dialog, no music/video list.
                            DownloadFileDialogScreen(
                                pageUrl = url,
                                onClose = { closeShare() },
                                onOpenInBrowser = openInBrowser,
                                onDownloadStarted = downloadStarted
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * THE download dialog — one single dialog for the internal
 * add-download button AND for external apps / browsers / direct file
 * links, so the two can never drift apart again. 1DM+ arrangement
 * Jaafar specified, in Prism colours: Download file title, link
 * (Resume: yes/no) with copy / play / preview / share / paste /
 * check, optional referrer page, Save as (name + extension filled by
 * the automatic link check), size in bytes, available storage with
 * its percentage, save path with folder choice, Wifi only / Retry /
 * Use proxy / Hidden file, advanced download method, Advance option,
 * and ADD / CANCEL / START. Every option is wired to the engine —
 * nothing here is decorative. The SnapTube music/video list stays
 * reserved for social shares only.
 */
@Composable
internal fun DownloadFileDialogScreen(
    pageUrl: String?,
    onClose: () -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onDownloadStarted: (String) -> Unit
) {
    val settings by Engine.settings.collectAsState()
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var link by remember(pageUrl) { mutableStateOf(pageUrl.orEmpty()) }
    var referer by remember(pageUrl) { mutableStateOf("") }
    val initialName = remember(pageUrl) {
        if (pageUrl.isNullOrBlank()) "" to ""
        else splitFileName(FileTypes.fileNameFromUrl(pageUrl))
    }
    var baseName by remember(pageUrl) { mutableStateOf(initialName.first) }
    var extension by remember(pageUrl) { mutableStateOf(initialName.second) }
    var nameEdited by remember(pageUrl) { mutableStateOf(false) }
    var sizeBytes by remember(pageUrl) { mutableStateOf(-1L) }
    var contentType by remember(pageUrl) { mutableStateOf("") }
    var probing by remember(pageUrl) { mutableStateOf(false) }
    var supportsResume by remember(pageUrl) { mutableStateOf<Boolean?>(null) }
    var probeError by remember(pageUrl) { mutableStateOf("") }
    var probedLink by remember(pageUrl) { mutableStateOf("") }

    var saveFolder by remember(pageUrl) { mutableStateOf(settings.downloadFolderName) }
    var wifiOnly by remember(pageUrl) { mutableStateOf(settings.wifiOnly) }
    var retry by remember(pageUrl) { mutableStateOf(settings.autoRetry) }
    var useProxy by remember(pageUrl) { mutableStateOf(false) }
    var proxy by remember(pageUrl) { mutableStateOf("") }
    var proxyUsername by remember(pageUrl) { mutableStateOf("") }
    var proxyPassword by remember(pageUrl) { mutableStateOf("") }
    var hiddenFile by remember(pageUrl) { mutableStateOf(false) }
    var advancedMethod by remember(pageUrl) { mutableStateOf(true) }
    var connections by remember(pageUrl) {
        mutableStateOf(settings.defaultConnections.toFloat())
    }
    var advanceOpen by remember(pageUrl) { mutableStateOf(false) }
    var queue by remember(pageUrl) { mutableStateOf(tr("الافتراضية")) }
    var speedKb by remember(pageUrl) { mutableStateOf("") }
    var delayMinutes by remember(pageUrl) { mutableStateOf("") }
    var headers by remember(pageUrl) { mutableStateOf("") }
    var username by remember(pageUrl) { mutableStateOf("") }
    var password by remember(pageUrl) { mutableStateOf("") }
    var checksum by remember(pageUrl) { mutableStateOf("") }
    var checksumAlgorithm by remember(pageUrl) { mutableStateOf("SHA-256") }
    var folderPickerOpen by remember(pageUrl) { mutableStateOf(false) }
    var newFolderName by remember(pageUrl) { mutableStateOf("") }

    val direct = link.isNotBlank() &&
        (isDirectFileUrl(link) || link.startsWith("ftp://", true) ||
            link.startsWith("ftps://", true) || link.startsWith("magnet:", true))

    fun runProbe(target: String) {
        val clean = target.trim()
        if (clean.isBlank() || probing) return
        probing = true
        probeError = ""
        val ref = referer.trim()
        Thread {
            val result = probeDownloadLink(clean, ref)
            mainHandler.post {
                probing = false
                probedLink = clean
                sizeBytes = result.sizeBytes
                contentType = result.contentType
                supportsResume = result.supportsResume
                probeError = result.error
                if (!nameEdited) {
                    val (base, ext) = splitFileName(result.fileName)
                    baseName = base
                    if (ext.isNotBlank()) extension = ext
                }
            }
        }.start()
    }

    // Automatic check as soon as the dialog opens with a link, and
    // again (debounced) when the link is pasted/edited by hand.
    LaunchedEffect(link) {
        val clean = link.trim()
        if (clean.isBlank() || clean == probedLink) return@LaunchedEffect
        kotlinx.coroutines.delay(600)
        if (link.trim() == clean && clean != probedLink) runProbe(clean)
    }

    val savePath = Engine.destinationLabel(
        hiddenFile, saveFolder, joinFileName(baseName, extension),
        if (link.trim().startsWith("magnet:", true) ||
            link.substringBefore('?').endsWith(".torrent", true)
        ) "تورنت" else null
    )
    val storageStat = remember(savePath, hiddenFile) {
        runCatching {
            val stat = android.os.StatFs(
                Engine.destinationDirectory(
                    hiddenFile, saveFolder, joinFileName(baseName, extension)
                ).absolutePath
            )
            (stat.availableBlocksLong * stat.blockSizeLong) to
                (stat.totalBytes)
        }.getOrDefault(-1L to -1L)
    }
    val availableBytes = storageStat.first
    val totalStorageBytes = storageStat.second
    val proxyValid = !useProxy ||
        (proxy.substringBeforeLast(':', "").isNotBlank() &&
            (proxy.substringAfterLast(':', "").toIntOrNull() ?: 0) in 1..65535)
    val canSubmit = link.isNotBlank() && baseName.isNotBlank() && proxyValid
    // CONNECT -> START, same button in the same place (1DM+ flow):
    // before the link check succeeds the button says CONNECT and its
    // tap probes the link (filling name/extension/size/resume); once
    // connected it becomes START. Editing the link disconnects again.
    val connected = link.isNotBlank() && !probing &&
        probedLink == link.trim() && probeError.isBlank()

    fun submit(startNow: Boolean) {
        val item = Engine.add(
            url = link.trim(),
            fileName = joinFileName(baseName, extension),
            connections = if (advancedMethod) connections.toInt() else 1,
            queue = queue.trim().ifBlank { tr("الافتراضية") },
            scheduledAt = delayMinutes.toLongOrNull()?.let {
                if (it > 0) System.currentTimeMillis() + it * 60_000L else 0L
            } ?: 0L,
            speedLimitBps = (speedKb.toLongOrNull() ?: 0L) * 1024L,
            headers = headers,
            username = username,
            password = password,
            proxyHost = if (useProxy) proxy.substringBeforeLast(':', "") else "",
            proxyPort = if (useProxy) proxy.substringAfterLast(':', "").toIntOrNull() ?: 0 else 0,
            proxyUsername = if (useProxy) proxyUsername else "",
            proxyPassword = if (useProxy) proxyPassword else "",
            expectedChecksum = checksum,
            checksumAlgorithm = checksumAlgorithm,
            startNow = startNow,
            wifiOnly = wifiOnly,
            autoRetry = retry,
            advancedMethod = advancedMethod,
            hiddenFile = hiddenFile,
            refererUrl = referer.trim(),
            saveFolder = saveFolder.trim(),
            totalBytes = sizeBytes
        )
        if (item != null) {
            if (startNow) onDownloadStarted(item.fileName)
            else {
                Toast.makeText(
                    context, tr("أُضيف إلى التنزيلات: ${item.fileName}"),
                    Toast.LENGTH_SHORT
                ).show()
                onClose()
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().clickable { onClose() })
        Column(
            Modifier.align(Alignment.Center)
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .heightIn(max = 760.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(P.Overlay)
                .border(1.dp, P.AccentBorder, RoundedCornerShape(20.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Download file
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tr("تنزيل ملف"), color = P.Text1, fontSize = 19.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
                )
                Icon(
                    Icons.Default.Close, contentDescription = tr("إغلاق"),
                    tint = P.Text2,
                    modifier = Modifier.size(26.dp).clip(CircleShape)
                        .clickable { onClose() }.padding(2.dp)
                )
            }
            // Link (Resume: yes/no) + copy/play/preview/share/paste/check
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tr("الرابط") + " (" + tr("الاستئناف") + ": " + when {
                        probing -> tr("جارٍ فحص الرابط…")
                        supportsResume == true -> tr("نعم")
                        supportsResume == false -> tr("لا")
                        else -> tr("غير معروف")
                    } + ")",
                    color = if (supportsResume == true) P.Success else P.Text2,
                    fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                ExternalIconButton(tr("نسخ"), Icons.Default.ContentCopy, link.isNotBlank()) {
                    val clipboard = context.getSystemService(
                        android.content.Context.CLIPBOARD_SERVICE
                    ) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(
                        android.content.ClipData.newPlainText("link", link)
                    )
                    Toast.makeText(context, tr("نُسخ الرابط"), Toast.LENGTH_SHORT).show()
                }
                ExternalIconButton(tr("تشغيل"), Icons.Default.PlayArrow, link.isNotBlank()) {
                    val opened = runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(
                                    Uri.parse(link.trim()),
                                    contentType.ifBlank { "*/*" }
                                )
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        )
                    }.isSuccess
                    if (!opened) Toast.makeText(
                        context, tr("تعذّر فتح الرابط للتشغيل"),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                ExternalIconButton(tr("معاينة"), Icons.Default.Visibility, link.isNotBlank()) {
                    if (link.trim().startsWith("http", true)) {
                        onOpenInBrowser(link.trim())
                    } else {
                        Toast.makeText(
                            context, tr("تعذّر فتح الرابط للتشغيل"),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                ExternalIconButton(tr("مشاركة"), Icons.Default.Share, link.isNotBlank()) {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, link)
                            }
                        )
                    }
                }
                ExternalIconButton(tr("لصق"), Icons.Default.ContentPaste, true) {
                    val clipboard = context.getSystemService(
                        android.content.Context.CLIPBOARD_SERVICE
                    ) as android.content.ClipboardManager
                    val pasted = clipboard.primaryClip?.getItemAt(0)
                        ?.coerceToText(context)?.toString().orEmpty()
                    val extracted = extractFirstUrl(pasted) ?: pasted.trim()
                    if (extracted.isNotBlank()) {
                        link = extracted
                        supportsResume = null; sizeBytes = -1L; contentType = ""
                    }
                }
                if (probing) {
                    CircularProgressIndicator(
                        color = P.Accent, modifier = Modifier.size(20.dp)
                            .padding(horizontal = 4.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    ExternalIconButton(
                        tr("فحص الرابط"), Icons.Default.Refresh, link.isNotBlank()
                    ) {
                        probedLink = ""
                        runProbe(link)
                    }
                }
            }
            ExternalField(
                link,
                {
                    link = it
                    if (it.trim() != probedLink) {
                        supportsResume = null; sizeBytes = -1L; contentType = ""
                    }
                },
                tr("رابط HTTP / FTP / Magnet / .torrent"), singleLine = false
            )
            if (probeError.isNotBlank()) {
                Text(
                    tr("تعذّر فحص الرابط: $probeError — يمكنك إدخال الاسم يدوياً والتنزيل"),
                    color = P.Danger, fontSize = 12.sp, lineHeight = 16.sp
                )
            }
            // Referrer page (optional)
            ExternalField(
                referer, { referer = it },
                tr("رابط الصفحة المرجعية (اختياري)"), singleLine = false
            )
            // Save as: name + extension, filled by the check
            Text(tr("حفظ باسم"), color = P.Text2, fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(Modifier.weight(2.4f)) {
                    ExternalField(
                        baseName, { baseName = it; nameEdited = true },
                        tr("اسم الملف")
                    )
                }
                Box(Modifier.weight(1f)) {
                    ExternalField(
                        extension,
                        { extension = it.filter { ch -> ch.isLetterOrDigit() }
                            nameEdited = true },
                        tr("الامتداد")
                    )
                }
            }
            // Size / type, available storage, save path
            ExternalInfoRow(
                tr("الحجم"),
                when {
                    probing -> tr("جارٍ فحص الرابط…")
                    sizeBytes > 0 -> formatSize(sizeBytes) +
                        " ($sizeBytes " + tr("بايت") + ")" +
                        if (contentType.isNotBlank()) " · $contentType" else ""
                    contentType.isNotBlank() -> contentType
                    else -> tr("غير معروف")
                }
            )
            ExternalInfoRow(
                tr("التخزين المتاح"),
                if (availableBytes > 0 && totalStorageBytes > 0) {
                    formatSize(availableBytes) + " / " +
                        formatSize(totalStorageBytes) + " · " +
                        String.format(
                            Locale.US, "%.1f%%",
                            availableBytes * 100.0 / totalStorageBytes
                        ) + " " + tr("حر")
                } else if (availableBytes > 0) formatSize(availableBytes)
                else tr("غير معروف")
            )
            if (!hiddenFile) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f)) {
                        ExternalField(saveFolder, { saveFolder = it }, tr("مجلد الحفظ"))
                    }
                    ExternalSmallButton(
                        tr("اختيار مجلد"), Icons.Default.Folder
                    ) { folderPickerOpen = !folderPickerOpen }
                }
                if (folderPickerOpen) {
                    val folderChoices = remember(saveFolder, folderPickerOpen) {
                        // Scoped storage cannot list the public
                        // Download folder; offer the app folder and
                        // let the user type/create another app folder
                        // name. The type subfolder is always added.
                        listOf(
                            DownloadPaths.APP_FOLDER,
                            saveFolder.trim()
                        ).filter { it.isNotBlank() }.distinct()
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        folderChoices.forEach { choice ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (choice == saveFolder) P.AccentSoft
                                        else P.ControlBg
                                    )
                                    .clickable {
                                        saveFolder = choice
                                        folderPickerOpen = false
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.Folder, contentDescription = null,
                                    tint = P.Accent, modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(choice, color = P.Text1, fontSize = 13.sp)
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.weight(1f)) {
                                ExternalField(
                                    newFolderName, { newFolderName = it },
                                    tr("مجلد جديد")
                                )
                            }
                            ExternalSmallButton(tr("إنشاء"), Icons.Default.Folder) {
                                val clean = FileTypes.sanitize(newFolderName.trim())
                                if (clean.isNotBlank()) {
                                    saveFolder = clean
                                    newFolderName = ""
                                    folderPickerOpen = false
                                }
                            }
                        }
                    }
                }
            }
            ExternalInfoRow(tr("مسار الحفظ"), savePath)
            // Wifi only / Retry / Use proxy / Hidden file
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.weight(1f)) {
                    ExternalCheck(tr("Wi-Fi فقط"), wifiOnly) { wifiOnly = it }
                }
                Box(Modifier.weight(1f)) {
                    ExternalCheck(tr("إعادة المحاولة"), retry) { retry = it }
                }
            }
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.weight(1f)) {
                    ExternalCheck(tr("استخدام بروكسي"), useProxy) { useProxy = it }
                }
                Box(Modifier.weight(1f)) {
                    ExternalCheck(tr("ملف مخفي"), hiddenFile) { hiddenFile = it }
                }
            }
            if (useProxy) {
                ExternalField(proxy, { proxy = it }, tr("Proxy HTTP بصيغة host:port"))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(Modifier.weight(1f)) {
                        ExternalField(proxyUsername, { proxyUsername = it }, tr("مستخدم Proxy"))
                    }
                    Box(Modifier.weight(1f)) {
                        ExternalField(
                            proxyPassword, { proxyPassword = it },
                            tr("كلمة مرور Proxy"), password = true
                        )
                    }
                }
                if (!proxyValid) {
                    Text(
                        tr("أدخل بروكسي بصيغة host:port أو أوقف خيار البروكسي"),
                        color = P.Danger, fontSize = 12.sp
                    )
                }
            }
            // Advanced download method + connections
            ExternalCheck(
                tr("استخدام طريقة التنزيل المتقدمة"), advancedMethod
            ) { advancedMethod = it }
            Row(
                Modifier.fillMaxWidth().alpha(if (advancedMethod) 1f else 0.45f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(tr("الاتصالات"), color = P.Text2, fontSize = 13.sp,
                    modifier = Modifier.weight(1f))
                Text(
                    "${connections.toInt()} / 32", color = P.Accent,
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                )
            }
            Slider(
                value = connections, onValueChange = { connections = it },
                valueRange = 1f..32f, steps = 30, enabled = advancedMethod,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White, activeTrackColor = P.AccentSolid,
                    inactiveTrackColor = P.TrackBg
                )
            )
            // Advance option
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .clickable { advanceOpen = !advanceOpen }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    tr("خيارات متقدمة"), color = P.Accent, fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
                )
                Icon(
                    if (advanceOpen) Icons.Default.KeyboardArrowUp
                    else Icons.Default.KeyboardArrowDown,
                    contentDescription = null, tint = P.Accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            if (advanceOpen) {
                ExternalField(queue, { queue = it }, tr("الطابور"))
                ExternalField(
                    speedKb, { speedKb = it.filter { ch -> ch.isDigit() } },
                    tr("حد السرعة KB/s لهذا التنزيل (0 = بلا حد)"),
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                )
                ExternalField(
                    delayMinutes, { delayMinutes = it.filter { ch -> ch.isDigit() } },
                    tr("تأجيل البدء بالدقائق (اختياري)"),
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                )
                ExternalField(
                    headers, { headers = it },
                    tr("Headers، كل سطر: Name: Value"), singleLine = false
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(Modifier.weight(1f)) {
                        ExternalField(username, { username = it }, tr("اسم مستخدم Basic Auth"))
                    }
                    Box(Modifier.weight(1f)) {
                        ExternalField(
                            password, { password = it },
                            tr("كلمة مرور Basic Auth"), password = true
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("SHA-256", "MD5").forEach { algo ->
                        Box(Modifier.weight(1f)) {
                            Button(
                                onClick = { checksumAlgorithm = algo },
                                modifier = Modifier.fillMaxWidth().height(40.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (checksumAlgorithm == algo)
                                        P.AccentSolid else P.ControlBg,
                                    contentColor = if (checksumAlgorithm == algo)
                                        Color.White else P.Text1
                                )
                            ) { Text(algo, fontSize = 13.sp) }
                        }
                    }
                }
                ExternalField(
                    checksum, { checksum = it },
                    tr("البصمة المتوقعة (اختياري)")
                )
                Text(
                    tr("روابط magnet وملفات .torrent وFTP تعمل من هنا أيضاً. لتنزيل فيديو من صفحة افتحها في المتصفح واضغط أيقونة التنزيل ذات الشارة."),
                    color = P.Text2, fontSize = 12.sp, lineHeight = 17.sp
                )
            }
            if (!direct && link.isNotBlank()) {
                TextButton(onClick = { onOpenInBrowser(link.trim()) }) {
                    Text(tr("افتح بالمتصفح"), color = P.Accent, fontSize = 13.sp)
                }
            }
            // ADD / CANCEL / CONNECT -> START (same place)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { submit(startNow = false) },
                    enabled = canSubmit,
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = P.ControlBg, contentColor = P.Accent,
                        disabledContainerColor = P.ControlBg,
                        disabledContentColor = P.Text3
                    )
                ) {
                    Text(tr("إضافة"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = onClose,
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = P.ControlBg, contentColor = P.Text1
                    )
                ) {
                    Text(tr("إلغاء"), fontSize = 14.sp)
                }
                Button(
                    onClick = {
                        if (connected) submit(startNow = true)
                        else {
                            probedLink = ""
                            runProbe(link)
                        }
                    },
                    enabled = if (connected) canSubmit
                        else link.isNotBlank() && !probing,
                    modifier = Modifier.weight(1.2f).height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = P.AccentSolid, contentColor = Color.White,
                        disabledContainerColor = P.ControlBg,
                        disabledContentColor = P.Text3
                    )
                ) {
                    Text(
                        when {
                            probing -> tr("جارٍ الاتصال…")
                            connected -> tr("بدء")
                            else -> tr("اتصال")
                        },
                        fontSize = 15.sp, fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun ExternalField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    singleLine: Boolean = true,
    password: Boolean = false,
    keyboardType: androidx.compose.ui.text.input.KeyboardType =
        androidx.compose.ui.text.input.KeyboardType.Text
) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange,
        label = { Text(label, color = P.Text3, fontSize = 12.sp) },
        singleLine = singleLine, minLines = if (singleLine) 1 else 2,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = keyboardType
        ),
        visualTransformation = if (password)
            androidx.compose.ui.text.input.PasswordVisualTransformation()
        else androidx.compose.ui.text.input.VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = P.InputBg, unfocusedContainerColor = P.InputBg,
            focusedBorderColor = P.Accent, unfocusedBorderColor = P.BorderDefault,
            focusedTextColor = P.Text1, unfocusedTextColor = P.Text1,
            cursorColor = P.Accent
        )
    )
}

@Composable
private fun ExternalCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(8.dp))
            .clickable { onChange(!checked) }
            .padding(vertical = 4.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.material3.Checkbox(
            checked = checked, onCheckedChange = onChange,
            colors = androidx.compose.material3.CheckboxDefaults.colors(
                checkedColor = P.AccentSolid, uncheckedColor = P.BorderStrong,
                checkmarkColor = Color.White
            )
        )
        Text(label, color = P.Text1, fontSize = 13.sp)
    }
}

@Composable
private fun ExternalSmallButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Row(
        Modifier.clip(RoundedCornerShape(8.dp))
            .background(P.ControlBg)
            .border(1.dp, P.BorderSubtle, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = P.Accent,
            modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, color = P.Accent, fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ExternalIconButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Icon(
        icon, contentDescription = label,
        tint = if (enabled) P.Accent else P.Text3,
        modifier = Modifier.size(34.dp).clip(CircleShape)
            .clickable(enabled = enabled) { onClick() }
            .padding(6.dp)
    )
}

@Composable
private fun ExternalInfoRow(label: String, value: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, color = P.Text3, fontSize = 11.sp)
        Text(
            value, color = P.Text1, fontSize = 13.sp, maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** filename / filename* from a Content-Disposition header. */
internal fun dispositionFileName(header: String): String? {
    val star = Regex("""filename\*\s*=\s*[^']*'[^']*'([^;]+)""", RegexOption.IGNORE_CASE)
        .find(header)?.groupValues?.get(1)?.trim()?.trim('"')
    val plain = Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE)
        .find(header)?.groupValues?.get(1)?.trim()
    val raw = star ?: plain ?: return null
    return runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }
        .getOrDefault(raw).takeIf { it.isNotBlank() }
}

/**
 * vc85: a reel / single video page has no post to scope to. The photo
 * scoping notice does not apply there, and the video is the page.
 */
internal fun isFacebookSingleVideoUrl(raw: String?): Boolean {
    if (raw.isNullOrBlank()) return false
    val parsed = runCatching { URL(raw) }.getOrNull() ?: return false
    val host = parsed.host.lowercase(Locale.US)
    if (host != "facebook.com" && !host.endsWith(".facebook.com")) return false
    val path = parsed.path.orEmpty().lowercase(Locale.US)
    val query = parsed.query.orEmpty().lowercase(Locale.US)
    return path.contains("/reel/") || path.contains("/videos/") ||
        path.contains("/watch") || query.contains("v=")
}

internal fun isFacebookPhotoPostUrl(raw: String?): Boolean {
    if (raw.isNullOrBlank()) return false
    val parsed = runCatching { URL(raw) }.getOrNull() ?: return false
    val host = parsed.host.lowercase(Locale.US)
    if (host != "facebook.com" && !host.endsWith(".facebook.com")) return false
    val path = parsed.path.orEmpty().lowercase(Locale.US)
    val query = parsed.query.orEmpty().lowercase(Locale.US)
    // vc82: a shared video is still one post: /reel/, /share/v/,
    // /videos/ and /watch were outside the scope, so the formats of a
    // video share were never limited to the post.
    return listOf(
        "/posts/", "/photo", "/permalink", "/story.php",
        "/share/p/", "/share/v/", "/share_post.php",
        "/reel/", "/videos/", "/watch"
    ).any(path::contains) || query.contains("story_fbid=") ||
        query.contains("fbid=") || query.contains("v=")
}

private const val FACEBOOK_PHOTO_SWEEP_STEP_SCRIPT = """(function(){try{
  var root=document.scrollingElement||document.documentElement||document.body;
  if(!root)return "done";
  var state=window.__trismFbPhotoSweep;
  if(!state)state=window.__trismFbPhotoSweep={steps:0,lastHeight:0,stable:0};
  var bodyHeight=document.body?document.body.scrollHeight:0;
  var height=Math.max(root.scrollHeight||0,bodyHeight);
  var viewport=Math.max(window.innerHeight||0,500);
  var top=window.pageYOffset||root.scrollTop||0;
  state.steps++;
  if(state.steps>=20){state.done=true;window.scrollTo(0,0);return "done";}
  if(top+viewport<height-12){
    state.lastHeight=height;state.stable=0;
    window.scrollTo(0,Math.min(height,top+Math.max(400,Math.floor(viewport*0.8))));
    return "continue";
  }
  if(height<=state.lastHeight)state.stable++;else{state.lastHeight=height;state.stable=0;}
  if(state.stable>=2){state.done=true;window.scrollTo(0,0);return "done";}
  window.scrollTo(0,height);
  return "continue";
}catch(e){return "done";}})()"""

/**
 * The post's photos are announced in the document head as
 * <link rel="preload" as="image"> and only some of them are also <img>
 * elements. Read both, keep only /v/t39.30808-6/ paths, and scroll one
 * step so Facebook lazy-loads the rest of the album.
 */
/**
 * vc68: photos are read from the post container itself, never from the
 * whole page. A group permalink renders the neighbouring posts too, and
 * their photos carry the same /v/t39.30808-6/ path, so a page-wide read
 * mixes them in. Roots are tried in order: the [role=article] that
 * names this post id, then the photo viewer dialog, then the article
 * holding the most post photos; the page itself only when none exists.
 * Each step also scrolls once so Facebook lazy-loads the rest.
 */
private fun facebookPreloadPhotosScript(postId: String): String {
    val id = facebookScopeToken(postId)
    return """(function(){try{
  var postId='$id';
  function isPhoto(u){
    if(!u)return false;
    var low=String(u).toLowerCase();
    if(low.indexOf('t39.30808-6')<0)return false;
    if(low.indexOf('rsrc.php')>=0||low.indexOf('static.')>=0)return false;
    if(low.indexOf('t39.30808-1')>=0)return false;
    return true;
  }
  function isCover(el){
    if(!el||!el.closest)return false;
    try{
      if(el.closest('[data-pagelet*="Cover" i]'))return true;
      if(el.closest('[role=banner]'))return true;
      var a=el.closest('a');
      if(a){
        var h=(a.getAttribute('href')||'').toLowerCase();
        if(h.indexOf('/cover')>=0||h.indexOf('cover_photo')>=0)return true;
      }
      var alt=(el.getAttribute('alt')||'').toLowerCase();
      if(alt.indexOf('cover')>=0||alt.indexOf('غلاف')>=0)return true;
      var ar=(el.getAttribute('aria-label')||'').toLowerCase();
      if(ar.indexOf('cover')>=0||ar.indexOf('غلاف')>=0)return true;
    }catch(e){}
    return false;
  }
  function photoCount(root){
    var n=0,im=(root.querySelectorAll?root.querySelectorAll('img'):[]);
    for(var i=0;i<im.length;i++){
      if(!isCover(im[i])&&isPhoto(im[i].currentSrc||im[i].src))n++;
    }
    return n;
  }
  // vc69: a /share/ shell carries no id in its URL, but the post page
  // links its own permalink; read the id from that anchor.
  if(!postId){
    var cand=document.querySelectorAll('a[href*="/permalink/"],a[href*="/posts/"],a[href*="story_fbid="]');
    for(var c=0;c<cand.length;c++){
      var h=cand[c].href||'';
      var m1=/(?:permalink|posts)\/(\d{5,})/.exec(h)||/[?&]story_fbid=(\d{5,})/.exec(h);
      if(m1){postId=m1[1];break;}
    }
  }
  var scope='none',roots=[];
  var arts=document.querySelectorAll('[role=article]');
  for(var a=0;a<arts.length;a++){
    if(postId&&(arts[a].innerHTML||'').indexOf(postId)>=0){
      roots.push(arts[a]);scope='article';
    }
  }
  // vc72: a group post has no [role=article] at all (logs: roots=0).
  // Walk up from the permalink anchor until a container holding more
  // than one image, which is the post body.
  if(!roots.length&&postId){
    var anch=document.querySelectorAll('a[href*="'+postId+'"],a[href*="/permalink/"]');
    for(var q=0;q<anch.length&&!roots.length;q++){
      var node=anch[q];
      for(var up=0;up<9&&node;up++){
        node=node.parentElement;
        if(!node)break;
        if((node.querySelectorAll('img')||[]).length>=2){
          roots.push(node);scope='anchor';break;
        }
      }
    }
  }
  if(!roots.length&&!postId){
    var best=null,bestN=1;
    for(var b=0;b<arts.length;b++){
      var n=photoCount(arts[b]);
      if(n>bestN){bestN=n;best=arts[b];}
    }
    if(best){roots.push(best);scope='article';}
  }
  var dlgs=document.querySelectorAll('[role=dialog]');
  for(var d=0;d<dlgs.length;d++){
    roots.push(dlgs[d]);
    if(scope==='none')scope='dialog';
  }
  var out=[],seen={};
  function push(u){
    if(!isPhoto(u))return;
    var low=String(u).toLowerCase();
    var m=/(\d{5,}_\d{5,})/.exec(low);
    var key=m?m[1]:low.substring(0,120);
    if(seen[key])return;
    seen[key]=1;out.push(u);
  }
  var ids=[],idSeen={};
  function pushId(v){
    if(!v)return;
    // Same identity Kotlin uses (postPhotoId): the LAST long number in
    // the file name, query string ignored.
    var path=String(v).split('?')[0].split('#')[0];
    var ms=path.match(/\d{6,}/g);
    if(!ms||!ms.length)return;
    var key=ms[ms.length-1];
    if(idSeen[key])return;
    idSeen[key]=1;ids.push(key);
  }
  for(var r=0;r<roots.length;r++){
    var imgs=roots[r].querySelectorAll('img');
    for(var j=0;j<imgs.length;j++){
      if(isCover(imgs[j]))continue;
      var su=imgs[j].currentSrc||imgs[j].src;
      push(su);
      pushId(su);
    }
    // The album's own links name every photo even when the grid only
    // renders the first few: their fbid is part of this post's set.
    var lnk=roots[r].querySelectorAll('a[href*="fbid="],a[href*="/photo"]');
    for(var q=0;q<lnk.length;q++){
      var hh=lnk[q].getAttribute('href')||'';
      var mm=/fbid=(\d{6,})/.exec(hh)||/\/photo\/(?:[^\/]+\/)?(\d{6,})/.exec(hh);
      if(mm)pushId(mm[1]);
    }
  }
  var root=document.scrollingElement||document.documentElement;
  var top=window.pageYOffset||(root?root.scrollTop:0);
  var vh=window.innerHeight||600;
  try{window.scrollTo(0,top+Math.max(400,Math.floor(vh*0.85)));}catch(e){}
  return JSON.stringify({urls:out,ids:ids,scope:scope,roots:roots.length,id:postId});
}catch(e){return JSON.stringify({urls:[],scope:'error',roots:0,id:''});}})()"""
}

/**
 * vc85: page posts now carry an opaque `pfbid...` id instead of a
 * number. The scripts need an alphanumeric token they can put in a
 * string and a selector; digits alone lose the post.
 */
private fun facebookScopeToken(postId: String): String {
    val token = postId.trim()
    if (token.startsWith("pfbid")) {
        return token.filter { it.isLetterOrDigit() }.take(64)
    }
    return token.filter { it.isDigit() }.take(24)
}

/** The post id a permalink carries, or "" for a /share/ shell. */
internal fun facebookPostIdFromUrl(raw: String?): String {
    val url = raw.orEmpty()
    // vc85: an opaque page-post id has no digits to match on.
    Regex("""pfbid[0-9A-Za-z]{10,}""").find(url)?.value?.let { return it }
    val patterns = listOf(
        """/posts/(\d{5,})""",
        """/permalink/(\d{5,})""",
        """/videos/(\d{5,})""",
        """/reel/(\d{5,})""",
        """[?&]v=(\d{5,})""",
        """[?&]story_fbid=(\d{5,})""",
        """/photo(?:\.php)?\?(?:.*?&)?fbid=(\d{5,})""",
        """fbid=(\d{5,})"""
    )
    for (pattern in patterns) {
        val hit = Regex(pattern).find(url)?.groupValues?.getOrNull(1)
        if (!hit.isNullOrBlank()) return hit
    }
    return ""
}

/**
 * A /share/... link first renders a shell (a handful of rsrc.php icons,
 * no post container). Starting the sweep there burns the viewer attempt
 * and locks the real post out, so the page is probed first: a real post
 * has a container with several non-chrome images.
 */
private const val FACEBOOK_POST_PROBE_SCRIPT = """(function(){try{
  var art=document.querySelector('[role=article]')||document.querySelector('div[data-pagelet]');
  var imgs=(art||document).querySelectorAll('img');
  var real=0,chrome=0;
  for(var i=0;i<imgs.length;i++){
    var s=(imgs[i].currentSrc||imgs[i].src||'').toLowerCase();
    if(!s)continue;
    if(s.indexOf('/rsrc.php/')>=0||s.indexOf('static.')>=0||s.indexOf('hsts-pixel')>=0){chrome++;continue;}
    if((imgs[i].naturalWidth||0)>=200&&(imgs[i].naturalHeight||0)>=200)real++;
  }
  return JSON.stringify({real:real,chrome:chrome,article:!!art});
}catch(e){return '{"real":0,"chrome":0,"article":false}';}})()"""

/**
 * Diagnostic dump of the post container: the markup itself plus every
 * image inside it with the numbers that decide whether it is a post
 * photo (natural size vs rendered size, and whether it sits in a photo
 * link or the viewer dialog).
 */
private const val FACEBOOK_DOM_CAPTURE_SCRIPT = """(function(){try{
  var art=document.querySelector('[role=article]')||document.querySelector('div[data-pagelet]')||document.body;
  var html=art?(art.outerHTML||''):'';
  if(html.length>200000)html=html.substring(0,200000);
  var out=[];
  var list=(art||document).querySelectorAll('img');
  for(var i=0;i<list.length;i++){
    var im=list[i];
    out.push({
      src:(im.currentSrc||im.src||'').substring(0,600),
      nw:im.naturalWidth||0,nh:im.naturalHeight||0,
      cw:im.clientWidth||0,ch:im.clientHeight||0,
      inPhotoLink:!!(im.closest&&im.closest('a[href*="/photo"]')),
      inDialog:!!(im.closest&&im.closest('[role=dialog]'))
    });
    if(out.length>=200)break;
  }
  return JSON.stringify({html:html,imgs:out});
}catch(e){return JSON.stringify({html:'',imgs:[]});}})()"""

/** Diagnostic dump of the photo viewer dialog. */
private const val FACEBOOK_VIEWER_CAPTURE_SCRIPT = """(function(){try{
  var dlg=document.querySelector('[role=dialog]');
  var html=dlg?(dlg.outerHTML||''):'';
  if(html.length>100000)html=html.substring(0,100000);
  var counter='';
  if(dlg){
    var t=dlg.querySelectorAll('div,span');
    for(var i=0;i<t.length;i++){
      var v=(t[i].innerText||'').trim();
      if(v.length<=12&&/^\d{1,3}\s*(?:\/|of|من)\s*\d{1,3}$/i.test(v)){counter=v;break;}
    }
  }
  return JSON.stringify({html:html,counter:counter});
}catch(e){return JSON.stringify({html:'',counter:''});}})()"""

/**
 * Source of truth for a Facebook photo post: the story JSON the page
 * itself fetches. Re-requesting the post with the WebView's own cookies
 * gives all_subattachments (every photo, in order) instead of the few
 * tiles the grid happens to render. Parsing happens in the page so only
 * the photo URLs cross the bridge.
 */

private class FacebookPhotoBridge(
    private val onPayload: (String) -> Unit
) {
    @android.webkit.JavascriptInterface
    fun onGraphqlBody(payload: String?) {
        if (!payload.isNullOrBlank()) onPayload(payload)
    }
}

internal data class FacebookSubattachmentsResult(
    val count: Int,
    val uris: List<String>
)

/**
 * Extract photo URIs strictly scoped to the brace-matched
 * all_subattachments JSON object (never leaking unrelated page URIs),
 * ordered as listed, deduped by photo id keeping the highest-res rendition.
 */
internal fun extractFacebookSubattachments(raw: String): FacebookSubattachmentsResult {
    if (raw.isBlank() || !raw.contains("all_subattachments")) {
        return FacebookSubattachmentsResult(0, emptyList())
    }
    val text = if (raw.contains("""\"all_subattachments\"""")) {
        raw.replace("""\"""", """"""")
    } else raw

    fun findObjectEnd(src: String, openBrace: Int): Int {
        var depth = 0
        var inString = false
        var escape = false
        var i = openBrace
        while (i < src.length) {
            val ch = src[i]
            if (inString) {
                if (escape) {
                    escape = false
                } else if (ch == '\\') {
                    escape = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
            i++
        }
        return -1
    }

    fun unescapeUrl(u: String): String {
        var s = u.replace("\\u002F", "/")
            .replace("\\u002f", "/")
            .replace("\\u0026", "&")
            .replace("\\/", "/")
            .replace("&amp;", "&")
            .trim()
        s = Regex("""\\u([0-9a-fA-F]{4})""").replace(s) { m ->
            m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
        }
        return s
    }

    var bestCount = 0
    var bestUris: List<String> = emptyList()
    var searchFrom = 0
    val marker = "all_subattachments"
    val uriRegex = Regex(""""uri"s*:s*"(https?:[^"]+)"""")
    val countRegex = Regex(""""count"s*:s*(d+)""")

    while (searchFrom < text.length) {
        val idx = text.indexOf(marker, searchFrom)
        if (idx < 0) break
        searchFrom = idx + marker.length
        val colon = text.indexOf(':', searchFrom)
        if (colon < 0 || colon - searchFrom > 8) continue
        var openBrace = colon + 1
        while (openBrace < text.length && text[openBrace].isWhitespace()) openBrace++
        if (openBrace >= text.length || text[openBrace] != '{') continue
        val closeBrace = findObjectEnd(text, openBrace)
        val scoped = if (closeBrace > openBrace) {
            text.substring(openBrace, closeBrace + 1)
        } else {
            text.substring(openBrace, minOf(text.length, openBrace + 250_000))
        }
        val count = countRegex.find(scoped)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        // Preserve first-seen album order while keeping the highest-scored rendition per photo id.
        val order = mutableListOf<String>()
        val bestById = HashMap<String, String>()
        uriRegex.findAll(scoped).forEach { m ->
            val u = unescapeUrl(m.groupValues[1])
            if (!u.startsWith("https://", ignoreCase = true)) return@forEach
            val lower = u.lowercase(Locale.US)
            if (!lower.contains("fbcdn.net") && !lower.contains("cdninstagram.com")) return@forEach
            if (isFacebookUiAsset(u)) return@forEach
            val id = runCatching { postPhotoId(u) }.getOrDefault(u)
            val prev = bestById[id]
            if (prev == null) {
                order += id
                bestById[id] = u
            } else if (postPhotoScore(u) > postPhotoScore(prev)) {
                bestById[id] = u
            }
        }
        val uris = order.mapNotNull { bestById[it] }
        if (uris.size > bestUris.size || (uris.size == bestUris.size && count > bestCount)) {
            bestUris = uris
            bestCount = maxOf(count, uris.size)
        }
        if (closeBrace > openBrace) searchFrom = closeBrace + 1
    }
    return FacebookSubattachmentsResult(bestCount, bestUris)
}

/**
 * In-page fetch/XMLHttpRequest hook + live <script> scanner.
 * Runs inside the WebView so the browser handles cookies, POST bodies,
 * redirects, and gzip/brotli decoding before we inspect response text
 * for all_subattachments and hand scoped slices to __trismFbBridge.
 */
private const val FACEBOOK_NET_HOOK_SCRIPT = """(function(){try{
  var bridge=window.__trismFbBridge;
  if(!bridge||!bridge.onGraphqlBody)return 'no-bridge';
  var sent=window.__trismFbSent||(window.__trismFbSent={});
  function emitFromText(txt){
    if(!txt||typeof txt!=='string'||txt.indexOf('all_subattachments')<0)return;
    var pos=0;
    while(pos<txt.length){
      var idx=txt.indexOf('all_subattachments',pos);
      if(idx<0)break;
      var end=Math.min(txt.length,idx+260000);
      var slice=txt.substring(Math.max(0,idx-2),end);
      var sig=slice.length+':'+slice.substring(0,96);
      if(!sent[sig]){
        sent[sig]=1;
        try{bridge.onGraphqlBody(slice);}catch(e){}
      }
      pos=idx+18;
    }
  }
  function scanScripts(){
    try{
      var list=document.querySelectorAll('script');
      for(var i=0;i<list.length;i++){
        var t=list[i].textContent;
        if(t&&t.indexOf('all_subattachments')>=0)emitFromText(t);
      }
    }catch(e){}
  }
  scanScripts();
  if(window.__trismFbHooked)return 'rescan';
  window.__trismFbHooked=true;
  if(typeof window.fetch==='function'){
    var origFetch=window.fetch;
    window.fetch=function(){
      var args=arguments;
      var url='';
      try{url=typeof args[0]==='string'?args[0]:(args[0]&&args[0].url)||'';}catch(e){}
      var p=origFetch.apply(this,args);
      if(p&&p.then&&(!url||url.indexOf('graphql')>=0||url.indexOf('facebook.com')>=0||url.charAt(0)==='/')){
        p.then(function(res){
          try{
            if(res&&res.ok&&res.clone){
              res.clone().text().then(emitFromText).catch(function(){});
            }
          }catch(e){}
        }).catch(function(){});
      }
      return p;
    };
  }
  if(window.XMLHttpRequest&&XMLHttpRequest.prototype){
    var origOpen=XMLHttpRequest.prototype.open;
    var origSend=XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open=function(m,u){
      try{this.__trismUrl=String(u||'');}catch(e){}
      return origOpen.apply(this,arguments);
    };
    XMLHttpRequest.prototype.send=function(){
      try{
        var self=this;
        var u=self.__trismUrl||'';
        if(!u||u.indexOf('graphql')>=0||u.indexOf('facebook.com')>=0||u.charAt(0)==='/'){
          self.addEventListener('load',function(){
            try{
              if((!self.responseType||self.responseType==='text')&&self.responseText){
                emitFromText(self.responseText);
              }
            }catch(e){}
          });
        }
      }catch(e){}
      return origSend.apply(this,arguments);
    };
  }
  return 'hooked';
}catch(e){return 'err';}})()"""

/**
 * vc72: the post's own videos. Returns the ids the post container
 * names (links, JSON, <video> sources) and any progressive MP4 the
 * page exposes (playable_url / browser_native_* / hd_src / sd_src).
 * A progressive MP4 carries its audio inside the file, which is the
 * reliable route when the DASH manifest has no audio track.
 */
// vc81: count a literal in the response without regex cost on ~1 MB.
// vc84: a thumbnail for the detected-files list. Bounds are read first
// and the bitmap is sampled down, so a 1220x2712 photo costs a few KB.
private fun loadThumbBitmap(url: String, targetPx: Int): Bitmap? {
    return runCatching {
        val conn = SafeHttp.open(
            url,
            listOf("User-Agent" to FACEBOOK_DESKTOP_UA),
            connectTimeoutMs = 8_000, readTimeoutMs = 15_000
        )
        val bytes = conn.inputStream.readBytes()
        conn.disconnect()
        if (bytes.isEmpty()) return null
        val bounds = android.graphics.BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        var w = bounds.outWidth
        var h = bounds.outHeight
        while (w / sample > targetPx * 2 && h / sample > targetPx * 2) sample *= 2
        val opts = android.graphics.BitmapFactory.Options()
        opts.inSampleSize = sample
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()
}

private fun fbCountOf(hay: String, needle: String): Int {
    var i = 0
    var c = 0
    while (c < 9999) {
        val p = hay.indexOf(needle, i)
        if (p < 0) break
        c++
        i = p + needle.length
    }
    return c
}

internal data class FbDashVideoTrack(
    val url: String,
    val width: Int = 0,
    val height: Int = 0,
    val quality: String = "",
    val audioUrl: String = ""
)

internal data class FbDashTracks(
    val videos: List<FbDashVideoTrack>,
    val bestAudioUrl: String
)

internal data class FbPhotoEntry(
    val url: String,
    val width: Int = 0,
    val height: Int = 0,
    val declaredWidth: Int = 0,
    val declaredHeight: Int = 0,
    val isReduced: Boolean = false
)

/**
 * Parses a Facebook/Instagram DASH MPD XML string into video tracks paired
 * with the manifest's best audio BaseURL. Audio-only representations are
 * never emitted as videos; video-only representations carry [FbDashVideoTrack.audioUrl]
 * so the download engine fetches and muxes audio before completing.
 */
internal fun parseFacebookDashManifest(mpdRaw: String): FbDashTracks {
    if (mpdRaw.isBlank()) return FbDashTracks(emptyList(), "")
    val mpd = mpdRaw
        .replace("\\u003C", "<").replace("\\u003c", "<")
        .replace("\\u003E", ">").replace("\\u003e", ">")
        .replace("\\u0026", "&").replace("\\/", "/")
        .replace("&lt;", "<").replace("&gt;", ">")
        .replace("&amp;", "&")
    val audioCandidates = mutableListOf<Pair<Long, String>>()
    val videoCandidates = mutableListOf<FbDashVideoTrack>()

    val adaptRegex = Regex(
        "<AdaptationSet([^>]*)>(.*?)</AdaptationSet>",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    val repRegex = Regex(
        "<Representation([^>]*)>(.*?)</Representation>",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    val baseUrlRegex = Regex(
        """<BaseURL[^>]*>\s*(https?://[^<\s]+)\s*</BaseURL>""",
        RegexOption.IGNORE_CASE
    )
    fun attr(attrs: String, name: String): String =
        Regex("""\b$name\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
            .find(attrs)?.groupValues?.get(1).orEmpty()

    val adaptMatches = adaptRegex.findAll(mpd).toList()
    if (adaptMatches.isNotEmpty()) {
        for (am in adaptMatches) {
            val aAttrs = am.groupValues[1]
            val aBody = am.groupValues[2]
            val aMime = attr(aAttrs, "mimeType").lowercase(Locale.US)
            val aContent = attr(aAttrs, "contentType").lowercase(Locale.US)
            for (rm in repRegex.findAll(aBody)) {
                val rAttrs = rm.groupValues[1]
                val rBody = rm.groupValues[2]
                val baseUrl = baseUrlRegex.find(rBody)?.groupValues?.get(1)
                    ?.replace("&amp;", "&")?.trim().orEmpty()
                if (!baseUrl.startsWith("http")) continue
                val rMime = attr(rAttrs, "mimeType").lowercase(Locale.US).ifBlank { aMime }
                val codecs = attr(rAttrs, "codecs").lowercase(Locale.US)
                val bw = attr(rAttrs, "bandwidth").toLongOrNull() ?: 0L
                val isAudio = rMime.startsWith("audio/") || aContent == "audio" ||
                    (codecs.startsWith("mp4a") && !rMime.startsWith("video/"))
                if (isAudio) {
                    audioCandidates += bw to baseUrl
                } else {
                    val w = attr(rAttrs, "width").toIntOrNull() ?: 0
                    val h = attr(rAttrs, "height").toIntOrNull() ?: 0
                    val shortSide = listOf(w, h).filter { it > 0 }.minOrNull()
                    val q = if (shortSide != null) "${shortSide}p" else ""
                    videoCandidates += FbDashVideoTrack(baseUrl, w, h, q, "")
                }
            }
        }
    } else {
        for (rm in repRegex.findAll(mpd)) {
            val rAttrs = rm.groupValues[1]
            val rBody = rm.groupValues[2]
            val baseUrl = baseUrlRegex.find(rBody)?.groupValues?.get(1)
                ?.replace("&amp;", "&")?.trim().orEmpty()
            if (!baseUrl.startsWith("http")) continue
            val rMime = attr(rAttrs, "mimeType").lowercase(Locale.US)
            val codecs = attr(rAttrs, "codecs").lowercase(Locale.US)
            val bw = attr(rAttrs, "bandwidth").toLongOrNull() ?: 0L
            val isAudio = rMime.startsWith("audio/") ||
                (codecs.startsWith("mp4a") && !rMime.startsWith("video/"))
            if (isAudio) {
                audioCandidates += bw to baseUrl
            } else {
                val w = attr(rAttrs, "width").toIntOrNull() ?: 0
                val h = attr(rAttrs, "height").toIntOrNull() ?: 0
                val shortSide = listOf(w, h).filter { it > 0 }.minOrNull()
                val q = if (shortSide != null) "${shortSide}p" else ""
                videoCandidates += FbDashVideoTrack(baseUrl, w, h, q, "")
            }
        }
    }

    val bestAudio = audioCandidates.maxByOrNull { it.first }?.second.orEmpty()
    val paired = videoCandidates
        .distinctBy { it.url }
        .map { it.copy(audioUrl = bestAudio) }
    return FbDashTracks(paired, bestAudio)
}

// Walk any JSON shape for the object that owns the post id or video id.
// Depth 28 is required: Facebook nests node_v2 / videoDeliveryLegacyFields at depth 18..21.
private fun fbFindPostNode(
    node: Any?, urlId: String, path: String, depth: Int, budget: IntArray
): Pair<Any, String>? {
    if (node == null || depth > 28 || budget[0] <= 0) return null
    budget[0]--
    if (node is org.json.JSONObject) {
        val pid = node.optString("post_id", "")
        if (pid.isNotEmpty() && (urlId.isEmpty() || pid == urlId)) {
            return (node as Any) to path
        }
        val vid = node.optString("video_id", "")
        if (vid.isNotEmpty() && (urlId.isEmpty() || vid == urlId)) {
            return (node as Any) to path
        }
        if (urlId.isNotEmpty() && node.optString("id", "") == urlId &&
            (node.has("videoDeliveryLegacyFields") ||
                node.has("videoDeliveryResponseFragment") ||
                node.has("playable_url") ||
                node.has("browser_native_hd_url") ||
                node.has("browser_native_sd_url") ||
                node.has("dash_manifest_xml_string") ||
                node.has("all_subattachments"))
        ) {
            return (node as Any) to path
        }
        val keys = node.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val hit = fbFindPostNode(node.opt(k), urlId, path + "." + k, depth + 1, budget)
            if (hit != null) return hit
        }
    } else if (node is org.json.JSONArray) {
        for (i in 0 until node.length()) {
            val hit = fbFindPostNode(node.opt(i), urlId, path + "[" + i + "]", depth + 1, budget)
            if (hit != null) return hit
        }
    }
    return null
}

// Reject only true tiny thumbnails (<= 160px), NEVER all stp= URLs:
// modern Facebook photo_image URLs always carry stp= and oh= signatures.
internal fun fbIsThumb(url: String): Boolean {
    val lower = url.lowercase(Locale.US)
    return Regex("""(?:[?&](?:stp|ctp)=[^&]*|[_/])(?:p|s)(?:32|40|50|64|80|96|100|110|130|132|160)x(?:32|40|50|64|80|96|100|110|130|132|160)""")
        .containsMatchIn(lower)
}

internal fun fbIsReducedResolutionPhoto(
    url: String,
    actualWidth: Int = 0,
    declaredWidth: Int = 0
): Boolean {
    val lower = url.lowercase(Locale.US)
    if (Regex("""ctp=[ps](?:2\d\d|3\d\d|4\d\d|5\d\d)x""").containsMatchIn(lower)) return true
    if (Regex("""stp=[^&]*[ps](?:2\d\d|3\d\d|4\d\d|5\d\d)x""").containsMatchIn(lower)) return true
    if (declaredWidth > 0 && actualWidth in 1 until declaredWidth) return true
    return false
}

/** Original = known size and no CDN rendition marker. Unknown size is not original. */
internal fun facebookPhotoIsOriginal(entry: FbPhotoEntry): Boolean {
    if (entry.isReduced) return false
    if (fbRenditionSize(entry.url) != null) return false
    val area = entry.width.toLong() * entry.height.toLong()
    val declared = entry.declaredWidth.toLong() * entry.declaredHeight.toLong()
    return maxOf(area, declared) > 0L
}

internal fun mergeFacebookPhotoEntries(
    base: List<FbPhotoEntry>,
    album: List<FbPhotoEntry>
): List<FbPhotoEntry> {
    val chosen = linkedMapOf<String, FbPhotoEntry>()
    fun consider(entry: FbPhotoEntry) {
        if (!entry.url.startsWith("http")) return
        val id = postPhotoId(entry.url).ifBlank { entry.url }
        val previous = chosen[id]
        if (previous == null) {
            chosen[id] = entry
            return
        }
        val prevOriginal = facebookPhotoIsOriginal(previous)
        val nextOriginal = facebookPhotoIsOriginal(entry)
        val prevArea = previous.width.toLong() * previous.height.toLong()
        val nextArea = entry.width.toLong() * entry.height.toLong()
        if ((nextOriginal && !prevOriginal) ||
            (nextOriginal == prevOriginal && nextArea > prevArea)
        ) {
            chosen[id] = entry
        }
    }
    base.forEach(::consider)
    album.forEach(::consider)
    return chosen.values.toList()
}

// vc84: the rendition size the CDN asks for, e.g. s960x960 / p526x296.
internal fun fbRenditionSize(url: String): Pair<Int, Int>? {
    val m = Regex("""[sp](\d{2,4})x(\d{2,4})""").find(url) ?: return null
    val w = m.groupValues[1].toIntOrNull() ?: return null
    val h = m.groupValues[2].toIntOrNull() ?: return null
    if (w <= 0 || h <= 0) return null
    return w to h
}

private fun fbCollectUris(
    node: Any?, depth: Int, out: MutableSet<FbPhotoEntry>, budget: IntArray,
    inViewer: Boolean = false
) {
    if (node == null || depth > 28 || budget[0] <= 0) return
    budget[0]--
    if (node is org.json.JSONObject) {
        val keys = node.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = node.opt(k)
            val viewer = inViewer || k == "viewer_image" || k == "photo_image"
            if (v is String) {
                if (viewer && v.startsWith("http") && !fbIsThumb(v)) {
                    val u = fbBigImageUrl(v)
                    val w = node.optInt("width", 0)
                    val h = node.optInt("height", 0)
                    out.add(FbPhotoEntry(u, w, h, 0, 0, fbIsReducedResolutionPhoto(u, w, 0)))
                }
            } else {
                fbCollectUris(v, depth + 1, out, budget, viewer)
            }
        }
    } else if (node is org.json.JSONArray) {
        for (i in 0 until node.length()) {
            fbCollectUris(node.opt(i), depth + 1, out, budget, inViewer)
        }
    }
}

private val FB_VIDEO_KEYS = setOf(
    "playable_url", "playable_url_quality_hd", "browser_native_hd_url",
    "browser_native_sd_url", "hd_src", "sd_src", "video_url", "src_hd", "src_sd",
    "progressive_url"
)

private val FB_DASH_MANIFEST_KEYS = setOf(
    "dash_manifest", "dash_manifest_xml_string", "video_dash_manifest", "manifest_xml"
)

private fun fbCollectVideos(
    node: Any?,
    depth: Int,
    tracks: MutableList<FbDashVideoTrack>,
    ids: MutableSet<String>,
    audioUrls: MutableSet<String>,
    budget: IntArray
) {
    if (node == null || depth > 28 || budget[0] <= 0) return
    budget[0]--
    if (node is org.json.JSONObject) {
        val keys = node.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = node.opt(k)
            if (v is String) {
                if (k in FB_VIDEO_KEYS && v.startsWith("http")) {
                    val clean = v.replace("\\/", "/").replace("&amp;", "&")
                    val q = when {
                        k.contains("hd", true) -> "HD"
                        k.contains("sd", true) -> "SD"
                        else -> ""
                    }
                    tracks.add(FbDashVideoTrack(clean, 0, 0, q, ""))
                } else if (k in FB_DASH_MANIFEST_KEYS && v.contains("<")) {
                    val parsed = parseFacebookDashManifest(v)
                    if (parsed.bestAudioUrl.isNotBlank()) audioUrls.add(parsed.bestAudioUrl)
                    tracks.addAll(parsed.videos)
                } else if (k == "video_id" && v.length >= 6 && v.all { it.isDigit() }) {
                    ids.add(v)
                }
            } else if (k == "all_video_dash_prefetch_representations" && v is org.json.JSONArray) {
                for (i in 0 until v.length()) {
                    val entry = v.optJSONObject(i) ?: continue
                    val reps = entry.optJSONArray("representations") ?: continue
                    var bestAudio = ""
                    var bestAudioBw = -1L
                    val vids = mutableListOf<FbDashVideoTrack>()
                    for (j in 0 until reps.length()) {
                        val rep = reps.optJSONObject(j) ?: continue
                        val base = rep.optString("base_url", "")
                            .replace("\\/", "/").replace("&amp;", "&")
                        if (!base.startsWith("http")) continue
                        val mime = rep.optString("mime_type", "").lowercase(Locale.US)
                        val bw = rep.optLong("bandwidth", 0L)
                        if (mime.startsWith("audio/")) {
                            if (bw >= bestAudioBw) {
                                bestAudioBw = bw
                                bestAudio = base
                            }
                        } else if (mime.startsWith("video/") || mime.isBlank()) {
                            val w = rep.optInt("width", 0)
                            val h = rep.optInt("height", 0)
                            val shortSide = listOf(w, h).filter { it > 0 }.minOrNull()
                            vids += FbDashVideoTrack(
                                base, w, h,
                                if (shortSide != null) "${shortSide}p" else "",
                                ""
                            )
                        }
                    }
                    if (bestAudio.isNotBlank()) audioUrls.add(bestAudio)
                    vids.forEach { tracks.add(it.copy(audioUrl = bestAudio)) }
                }
            } else {
                fbCollectVideos(v, depth + 1, tracks, ids, audioUrls, budget)
            }
        }
    } else if (node is org.json.JSONArray) {
        for (i in 0 until node.length()) {
            fbCollectVideos(node.opt(i), depth + 1, tracks, ids, audioUrls, budget)
        }
    }
}

// vc84: fbcdn links are signed, and stripping `stp` returns HTTP 403.
// Keep the URL exactly as the page gave it.
internal fun fbBigImageUrl(raw: String): String = raw

/** If a rewritten photo URL 403s, retry the original signed URL. */
internal fun facebookPhotoUrlAfter403(attempted: String, signedOriginal: String): String {
    if (signedOriginal.isBlank()) return attempted
    if (attempted == signedOriginal) return attempted
    return signedOriginal
}

private class FbJsonResult(
    val postId: String,
    val total: Int,
    val photos: List<FbPhotoEntry>,
    val path: String,
    val keys: String,
    val code: Int,
    val bytes: Int,
    val scripts: Int,
    val videos: List<FbDashVideoTrack> = emptyList(),
    val videoIds: List<String> = emptyList()
)

private fun fbFindKeyNode(
    node: Any?, key: String, path: String, depth: Int, budget: IntArray
): Pair<Any, String>? {
    if (node == null || depth > 28 || budget[0] <= 0) return null
    budget[0]--
    if (node is org.json.JSONObject) {
        if (node.has(key)) {
            val v = node.opt(key) ?: return null
            return v to path
        }
        val keys = node.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val hit = fbFindKeyNode(node.opt(k), key, path + "." + k, depth + 1, budget)
            if (hit != null) return hit
        }
    } else if (node is org.json.JSONArray) {
        for (i in 0 until node.length()) {
            val hit = fbFindKeyNode(node.opt(i), key, path + "[" + i + "]", depth + 1, budget)
            if (hit != null) return hit
        }
    }
    return null
}

private fun fbFetchJson(url: String, cookies: String, urlId: String = ""): FbJsonResult {
    val headers = mutableListOf(
        "User-Agent" to FACEBOOK_DESKTOP_UA,
        "Accept" to "text/html",
        "Accept-Language" to "en-US,en",
        "Sec-Fetch-Mode" to "navigate",
        "Sec-Fetch-Dest" to "document",
        "Sec-Fetch-Site" to "none"
    )
    if (cookies.isNotBlank()) headers.add("Cookie" to cookies)
    val pair = runCatching {
        val conn = SafeHttp.open(
            url, headers,
            connectTimeoutMs = 12_000, readTimeoutMs = 20_000
        )
        val code = conn.responseCode
        val body = conn.inputStream.bufferedReader().readText()
        conn.disconnect()
        code to body
    }.getOrNull()
    val code = pair?.first ?: -1
    val html = pair?.second.orEmpty()
    val blocks = runCatching {
        Regex(
            "<script[^>]+type=\"application/json\"[^>]*>(.*?)</script>",
            RegexOption.DOT_MATCHES_ALL
        ).findAll(html).map { it.groupValues[1] }.toList()
    }.getOrNull().orEmpty()
    var postId = ""
    var total = 0
    var foundPath = ""
    val photos = linkedSetOf<FbPhotoEntry>()
    val videoTracks = mutableListOf<FbDashVideoTrack>()
    val videoIds = linkedSetOf<String>()
    val audioUrls = linkedSetOf<String>()
    blocks.forEach { raw ->
        val parsed: Any? = runCatching {
            org.json.JSONObject(raw) as Any?
        }.getOrNull() ?: runCatching {
            org.json.JSONArray(raw) as Any?
        }.getOrNull() ?: return@forEach
        val byPost = fbFindPostNode(parsed, urlId, "$", 0, intArrayOf(120000))
        val subsHit = fbFindKeyNode(
            parsed, "all_subattachments", "$", 0, intArrayOf(120000)
        )
        val holder = byPost ?: subsHit ?: return@forEach
        if (postId.isBlank()) {
            val holderObj = holder.first as? org.json.JSONObject
            postId = holderObj?.optString("post_id", "").orEmpty()
                .ifBlank { holderObj?.optString("video_id", "").orEmpty() }
                .ifBlank {
                    val hid = holderObj?.optString("id", "").orEmpty()
                    if (urlId.isNotBlank() && hid == urlId) hid else ""
                }
            if (postId.isBlank()) {
                val att = fbFindKeyNode(
                    holder.first, "attachment", "$", 0, intArrayOf(20000)
                )?.first
                postId = (att as? org.json.JSONObject)
                    ?.optString("post_id", "").orEmpty()
            }
        }
        if (foundPath.isBlank()) foundPath = holder.second
        val attach = runCatching {
            (holder.first as org.json.JSONObject)
                .getJSONArray("attachments").getJSONObject(0)
                .getJSONObject("styles").getJSONObject("attachment")
        }.getOrNull()
        val subs = attach?.optJSONObject("all_subattachments")
            ?: subsHit?.first as? org.json.JSONObject
        if (subs != null && total == 0) total = subs.optInt("count", 0)
        fbCollectUris(holder.first, 0, photos, intArrayOf(120000))
        fbCollectVideos(holder.first, 0, videoTracks, videoIds, audioUrls, intArrayOf(120000))
    }
    val fallbackAudio = audioUrls.firstOrNull().orEmpty()
    val dedupedVideos = linkedMapOf<String, FbDashVideoTrack>()
    videoTracks.forEach { t ->
        val paired = if (t.audioUrl.isBlank() && fallbackAudio.isNotBlank() &&
            isFacebookVideoOnlyUrl(t.url)
        ) t.copy(audioUrl = fallbackAudio) else t
        val existing = dedupedVideos[paired.url]
        if (existing == null || (existing.audioUrl.isBlank() && paired.audioUrl.isNotBlank())) {
            dedupedVideos[paired.url] = paired
        }
    }
    val counts = listOf(
        "all_subattachments", "node_v2", "mediaset_token", "post_id",
        "story_fbid", "viewer_image", "data-sjs", "TimeSlice"
    ).joinToString(",") { it + ":" + fbCountOf(html, it) }
    return FbJsonResult(
        postId, total, photos.toList(), foundPath, counts, code,
        html.length, blocks.size, dedupedVideos.values.toList(), videoIds.toList()
    )
}

// Find the Photo node with id == wantId, inspect image/photo_image/viewer_image,
// and return the highest-resolution rendition. Never another photo's image.
// A tiny thumb is kept only as a last resort so the photo does not vanish.
internal fun fbBestImageEntry(parsed: Any?, wantId: String): FbPhotoEntry? {
    if (wantId.isBlank()) return null
    val candidates = mutableListOf<FbPhotoEntry>()
    val thumbs = mutableListOf<FbPhotoEntry>()
    fun walk(node: Any?, depth: Int, budget: IntArray) {
        if (node == null || depth > 28 || budget[0] <= 0) return
        budget[0]--
        if (node is org.json.JSONObject) {
            if (node.optString("id", "").orEmpty() == wantId) {
                val viewerObj = node.optJSONObject("viewer_image")
                val declW = viewerObj?.optInt("width", 0) ?: 0
                val declH = viewerObj?.optInt("height", 0) ?: 0
                for (key in listOf("image", "photo_image", "viewer_image")) {
                    val img = node.optJSONObject(key) ?: continue
                    val uri = img.optString("uri", "").orEmpty()
                        .ifBlank { img.optString("src", "").orEmpty() }
                    if (!uri.startsWith("http")) continue
                    val clean = fbBigImageUrl(uri)
                    val w = img.optInt("width", 0)
                    val h = img.optInt("height", 0)
                    val reduced = fbIsReducedResolutionPhoto(clean, w, declW) ||
                        fbRenditionSize(clean) != null
                    val entry = FbPhotoEntry(clean, w, h, declW, declH, reduced)
                    if (fbIsThumb(uri)) thumbs += entry.copy(isReduced = true)
                    else candidates += entry
                }
            }
            val keys = node.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                walk(node.opt(k), depth + 1, budget)
            }
        } else if (node is org.json.JSONArray) {
            for (i in 0 until node.length()) walk(node.opt(i), depth + 1, budget)
        }
    }
    walk(parsed, 0, intArrayOf(120000))
    val pool = if (candidates.isNotEmpty()) candidates else thumbs
    if (pool.isEmpty()) return null
    return pool.maxWithOrNull(
        compareBy<FbPhotoEntry> { facebookPhotoIsOriginal(it) }
            .thenBy { it.width.toLong() * it.height.toLong() }
    )
}

private fun fbBestImageScored(parsed: Any?, wantId: String): Pair<String, Long> {
    if (wantId.isBlank()) return "" to 0L
    val entry = fbBestImageEntry(parsed, wantId) ?: return "" to 0L
    val area = entry.width.toLong() * entry.height.toLong()
    return entry.url to area
}

private fun fbFetchAlbum(postId: String): List<FbPhotoEntry> {
    val albumUrl = "https://www.facebook.com/media/set/?set=pcb." + postId + "&type=1"
    val baseHeaders = listOf(
        "User-Agent" to FACEBOOK_DESKTOP_UA,
        "Accept" to "text/html",
        "Accept-Language" to "en-US,en",
        "Sec-Fetch-Mode" to "navigate",
        "Sec-Fetch-Dest" to "document",
        "Sec-Fetch-Site" to "none"
    )
    val cookies = runCatching {
        android.webkit.CookieManager.getInstance()
            .getCookie("https://www.facebook.com").orEmpty()
    }.getOrNull().orEmpty()

    fun get(url: String, withCookies: Boolean = false): Pair<Int, String> = runCatching {
        val hdrs = baseHeaders.toMutableList()
        if (withCookies && cookies.isNotBlank()) hdrs.add("Cookie" to cookies)
        val conn = SafeHttp.open(
            url, hdrs, connectTimeoutMs = 12_000, readTimeoutMs = 20_000
        )
        val code = conn.responseCode
        val body = conn.inputStream.bufferedReader().readText()
        conn.disconnect()
        if (facebookUnsupportedBrowser(body)) {
            // vc87: Facebook answers an unknown client with its
            // "update your browser" page, which carries no post at all.
            // One retry with the mobile Chrome identity, then the caller
            // knows the page was refused instead of empty.
            runCatching {
                Diagnostics.trace("media", "fb-blocked=unsupportedbrowser retry=mobile")
            }
            val alt = baseHeaders.filterNot { it.first == "User-Agent" }
                .toMutableList()
            alt.add("User-Agent" to FACEBOOK_MOBILE_UA)
            if (withCookies && cookies.isNotBlank()) alt.add("Cookie" to cookies)
            val retry = SafeHttp.open(
                url, alt, connectTimeoutMs = 12_000, readTimeoutMs = 20_000
            )
            val retryCode = retry.responseCode
            val retryBody = retry.inputStream.bufferedReader().readText()
            retry.disconnect()
            if (facebookUnsupportedBrowser(retryBody)) {
                runCatching {
                    Diagnostics.trace("media", "fb-blocked=unsupportedbrowser twice")
                }
            }
            retryCode to retryBody
        } else {
            code to body
        }
    }.getOrNull() ?: (-1 to "")

    fun blocks(html: String): List<String> = runCatching {
        Regex(
            "<script[^>]+type=\"application/json\"[^>]*>(.*?)</script>",
            RegexOption.DOT_MATCHES_ALL
        ).findAll(html).map { it.groupValues[1] }.toList()
    }.getOrNull().orEmpty()

    fun bestFromHtml(html: String, id: String): FbPhotoEntry? {
        var best: FbPhotoEntry? = null
        blocks(html).forEach { raw ->
            val parsed: Any? = runCatching {
                org.json.JSONObject(raw) as Any?
            }.getOrNull() ?: return@forEach
            val hit = fbBestImageEntry(parsed, id) ?: return@forEach
            if (best == null ||
                (facebookPhotoIsOriginal(hit) && !facebookPhotoIsOriginal(best!!)) ||
                (facebookPhotoIsOriginal(hit) == facebookPhotoIsOriginal(best!!) &&
                    hit.width.toLong() * hit.height.toLong() >
                    best!!.width.toLong() * best!!.height.toLong())
            ) {
                best = hit
            }
        }
        return best
    }

    fun collectStories(html: String, stories: LinkedHashMap<String, String>) {
        blocks(html).forEach { raw ->
            val parsed: Any? = runCatching {
                org.json.JSONObject(raw) as Any?
            }.getOrNull() ?: runCatching {
                org.json.JSONArray(raw) as Any?
            }.getOrNull() ?: return@forEach
            // vc83: only data.album.media.edges — the first "edges" array on
            // the page belongs to something else and brought foreign photos.
            val albumObj = fbFindKeyNode(parsed, "album", "$", 0, intArrayOf(120000))
                ?.first as? org.json.JSONObject
            val edges = runCatching {
                albumObj?.getJSONObject("media")?.getJSONArray("edges")
            }.getOrNull()
            if (edges != null) {
                for (i in 0 until edges.length()) {
                    val node = edges.optJSONObject(i)?.optJSONObject("node") ?: continue
                    val id = node.optString("id", "").orEmpty()
                    val story = node.optJSONObject("creation_story")
                        ?.optString("url", "").orEmpty()
                    if (id.isNotBlank() && story.startsWith("http")) {
                        stories[id] = story
                    }
                }
            }
        }
    }
    // Owner: always deliver originals, but try WITHOUT login first.
    // Main 6d010ad: a rendition marker, not a pixel line, decides
    // whether the session is asked.
    val (albumCode, albumHtml) = get(albumUrl, withCookies = false)
    val stories = linkedMapOf<String, String>()
    collectStories(albumHtml, stories)
    if (stories.isEmpty() && cookies.isNotBlank()) {
        val (_, authedAlbumHtml) = get(albumUrl, withCookies = true)
        collectStories(authedAlbumHtml, stories)
    }

    val out = linkedMapOf<String, FbPhotoEntry>()
    var fullResCount = 0
    var reducedCount = 0
    stories.entries.take(30).forEach { (id, storyUrl) ->
        var chosen: FbPhotoEntry? = null
        val (storyCode, storyHtml) = get(storyUrl, withCookies = false)
        chosen = bestFromHtml(storyHtml, id)
        // vc85: one line per album photo, so an empty viewer_image on
        // every story is visible instead of guessed at.
        runCatching {
            Diagnostics.trace(
                "media",
                "fb-story id=" + id.takeLast(10) +
                    " status=" + storyCode +
                    " bytes=" + storyHtml.length +
                    " hasViewerImg=" + (if (storyHtml.contains("viewer_image")) 1 else 0) +
                    " hasPI=" + (if (storyHtml.contains("photo_image")) 1 else 0) +
                    " chosen=" + (if (chosen != null) 1 else 0)
            )
        }
        if (chosen == null || !facebookPhotoIsOriginal(chosen)) {
            val (_, photoHtml) = get(
                "https://www.facebook.com/photo/?fbid=" + id,
                withCookies = false
            )
            val unauthPhoto = bestFromHtml(photoHtml, id)
            if (unauthPhoto != null &&
                (chosen == null ||
                    (facebookPhotoIsOriginal(unauthPhoto) && !facebookPhotoIsOriginal(chosen)) ||
                    unauthPhoto.width.toLong() * unauthPhoto.height.toLong() >
                    chosen.width.toLong() * chosen.height.toLong())
            ) {
                chosen = unauthPhoto
            }
        }
        // Unauthenticated original (known size, not p526/~1MP) is kept.
        // Otherwise the logged-in cookie session is tried.
        if ((chosen == null || !facebookPhotoIsOriginal(chosen)) && cookies.isNotBlank()) {
            val (_, authedPhotoHtml) = get(
                "https://www.facebook.com/photo/?fbid=" + id + "&set=pcb." + postId,
                withCookies = true
            )
            val authed = bestFromHtml(authedPhotoHtml, id)
            if (authed != null &&
                (chosen == null ||
                    (facebookPhotoIsOriginal(authed) && !facebookPhotoIsOriginal(chosen)) ||
                    authed.width.toLong() * authed.height.toLong() >
                    (chosen?.width?.toLong() ?: 0L) * (chosen?.height?.toLong() ?: 0L))
            ) {
                chosen = authed
            }
            if (chosen == null || !facebookPhotoIsOriginal(chosen)) {
                val (_, authedStoryHtml) = get(storyUrl, withCookies = true)
                val alt = bestFromHtml(authedStoryHtml, id)
                if (alt != null &&
                    (chosen == null ||
                        (facebookPhotoIsOriginal(alt) && !facebookPhotoIsOriginal(chosen)))
                ) {
                    chosen = alt
                }
            }
        }
        if (chosen != null && chosen.url.startsWith("http")) {
            out[id] = chosen
            if (facebookPhotoIsOriginal(chosen)) fullResCount++ else reducedCount++
        }
    }
    Diagnostics.trace(
        "media",
        "fb-album post=" + postId + " status=" + albumCode +
            " bytes=" + albumHtml.length + " stories=" + stories.size +
            " photos=" + out.size + " fullRes=" + fullResCount +
            " reduced=" + reducedCount +
            " cookies=" + (if (cookies.isBlank()) 0 else 1)
    )
    return out.values.toList()
}

// vc79: the desktop page carries the story JSON the mobile page hides.
private const val FACEBOOK_DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

// vc87: the identity Facebook answers when the desktop one is refused.
private const val FACEBOOK_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

/** Facebook's "update your browser" page: no post, no JSON, nothing. */
internal fun facebookUnsupportedBrowser(html: String): Boolean {
    if (html.isBlank()) return false
    val lower = html.lowercase(Locale.US)
    return lower.contains("unsupportedbrowser") ||
        lower.contains("تحديث متصفحك") ||
        lower.contains("update your browser")
}

private fun facebookPostVideoScript(postId: String): String {
    val id = facebookScopeToken(postId)
    return """(function(){try{
  var postId='$id';
  var arts=document.querySelectorAll('[role=article]');
  var roots=[];
  for(var a=0;a<arts.length;a++){
    if(postId&&(arts[a].innerHTML||'').indexOf(postId)>=0)roots.push(arts[a]);
  }
  if(!roots.length&&postId){
    var anch=document.querySelectorAll('a[href*="'+postId+'"],a[href*="/permalink/"]');
    for(var q=0;q<anch.length&&!roots.length;q++){
      var node=anch[q];
      for(var up=0;up<9&&node;up++){
        node=node.parentElement;
        if(!node)break;
        if((node.querySelectorAll('a[href*="/videos/"],video,img')||[]).length>=2){
          roots.push(node);break;
        }
      }
    }
  }
  var scopeKind='article';
  if(!roots.length&&postId){
    var mcs=document.querySelectorAll('[data-mcomponent]');
    for(var mc0=0;mc0<mcs.length;mc0++){
      var el0=mcs[mc0];
      var h0=el0.innerHTML||'';
      if(h0.indexOf(postId)>=0&&el0.querySelectorAll('video,img').length>=1){
        roots.push(el0);
      }
    }
    if(roots.length)scopeKind='mcomponent';
  }
  if(!roots.length){
    var dl=document.querySelectorAll('[role=dialog]');
    for(var d=0;d<dl.length;d++)roots.push(dl[d]);
  }
  var ids={},out=[],prog=[],seen={};
  // vc77: diagnostics for the audio hunt: what the page actually ships.
  var stats={og:0,scripts:0,json:0,hd:0,sd:0,play:0,dash:0,videos:0,loggedIn:0,
    articles:0,pagelets:0,permalinks:0,fbid:0,dataft:0,posinset:0,mcomp:0};
  var inv=[];
  function addId(v){
    if(!v)return;
    var m=/(\d{6,})/.exec(String(v));
    if(m)ids[m[1]]=1;
  }
  function addProg(u,q,vid,dom,src,aud){
    if(!u)return;
    var s=String(u).replace(/\\u0025/g,'%').replace(/\\u0026/g,'&').replace(/&amp;/g,'&')
      .replace(/\\u003D/gi,'=').replace(/\\u002F/gi,'/');
    if(s.indexOf('http')!==0)return;
    if(s.indexOf('fbcdn')<0&&s.indexOf('cdninstagram')<0)return;
    if(seen[s])return;
    seen[s]=1;
    prog.push({url:s,quality:q||'',id:String(vid||''),dom:dom?1:0,
      src:src||'',aud:String(aud||'')});
  }
  // vc84: read the player data as objects, so every URL keeps the
  // video_id of the node it belongs to instead of a page-wide guess.
  function scanNode(o){
    if(!o||typeof o!=='object')return;
    if(Object.prototype.toString.call(o)==='[object Array]'){
      for(var i=0;i<o.length;i++)scanNode(o[i]);
      return;
    }
    var vid=o.video_id||o.videoId||'';
    // vc87: Facebook ships two families. browser_native_*/hd_src/sd_src
    // are progressive MP4 with sound already in the file; playable_url*
    // is DASH video only. The progressive ones are read first.
    // vc92: the 720p link is DASH video only; the same node carries a
    // plain playable_url (SD progressive) with the sound inside, so it
    // travels with the row as its companion audio.
    var sd=o.playable_url||o.playable_url_sd||'';
    if(typeof sd!=='string'||sd.length<=20)sd='';
    var vk=['browser_native_hd_url','hd_src','browser_native_sd_url','sd_src',
      'playable_url_quality_hd','playable_url','playable_url_dash'];
    for(var vi=0;vi<vk.length;vi++){
      var vu=o[vk[vi]];
      if(typeof vu==='string'&&vu.length>20){
        addProg(vu,'',vid,0,vk[vi],(vk[vi]==='playable_url')?'':sd);
      }
    }
    for(var kk in o){
      var vv=o[kk];
      if(vv&&typeof vv==='object')scanNode(vv);
    }
  }
  // vc85: a URL taken from page text carries the video_id that
  // precedes it, so it is still tied to one video.
  function nearestId(txt,pos){
    var head=txt.slice(Math.max(0,pos-3000),pos);
    var r=/video_id[\\"']*\s*[:=]\s*[\\"']?(\d{6,})/g, mm=null, x;
    while((x=r.exec(head)))mm=x[1];
    return mm||'';
  }
  function scanText(txt){
    if(!txt)return;
    stats.scripts++;
    if(txt.indexOf('browser_native_hd_url')>=0)stats.hd++;
    if(txt.indexOf('browser_native_sd_url')>=0)stats.sd++;
    if(txt.indexOf('playable_url')>=0)stats.play++;
    if(txt.indexOf('dash_manifest')>=0)stats.dash++;
    var re=/(?:playable_url|browser_native_sd_url|browser_native_hd_url|sd_src|hd_src)[\\"']*\s*[:=]\s*[\\"']([^\\"']{20,})/g;
    var m;
    while((m=re.exec(txt))){
      var u=m[1].replace(/\\\//g,'/').replace(/\\u0026/g,'&');
      addProg(u, '', nearestId(txt, m.index));
    }
    var re2=/\/videos\/(\d{6,})/g, m2;
    while((m2=re2.exec(txt)))addId(m2[1]);
    var re3=/video_id[\\"']*\s*[:=]\s*[\\"']?(\d{6,})/g, m3;
    while((m3=re3.exec(txt)))addId(m3[1]);
  }
  // vc98: a reel's page carries its finished MP4 in og:video — one file
  // with picture and sound, nothing to mux. It is read first.
  try{
    var og=document.querySelector('meta[property="og:video:secure_url"]')||
      document.querySelector('meta[property="og:video"]')||
      document.querySelector('meta[property="og:video:url"]');
    if(og){
      var ogu=og.getAttribute('content')||'';
      if(ogu.indexOf('http')===0){
        addProg(ogu,'',postId,0,'og_video','');
        stats.og=1;
      }
    }
  }catch(e){}
  var scope=roots.length?scopeKind:'none';
  for(var r=0;r<roots.length;r++){
    var root=roots[r];
    var vids=root.querySelectorAll('video');
    for(var v=0;v<vids.length;v++){
      var src=vids[v].currentSrc||vids[v].src||'';
      if(src&&src.indexOf('blob:')!==0)addProg(src,'','',1);
    }
    var links=root.querySelectorAll('a[href*="/videos/"],a[href*="watch?v="]');
    for(var l=0;l<links.length;l++){
      var h=links[l].getAttribute('href')||'';
      var mv=/\/videos\/(\d{6,})/.exec(h)||/[?&]v=(\d{6,})/.exec(h);
      if(mv)addId(mv[1]);
    }
    scanText(root.innerHTML||'');
  }
  // vc75: modern Facebook ships the player data in JSON script tags
  // (browser_native_hd_url / playable_url). They are not part of the
  // post container's DOM, so they are read separately; the post id
  // filter above still decides which ids belong to this post.
  var js=document.querySelectorAll('script[type="application/json"],script[type="application/ld+json"]');
  stats.json=js.length;
  for(var jsx=0;jsx<js.length;jsx++){
    var raw=js[jsx].textContent||'';
    var parsed=null;
    try{parsed=JSON.parse(raw);}catch(e){parsed=null;}
    if(parsed)scanNode(parsed); else scanText(raw);
  }
  try{stats.loggedIn=/(^|;\s*)c_user=/.test(document.cookie||'')?1:0;}catch(e){}
  try{stats.videos=document.querySelectorAll('video').length;}catch(e){}
  try{
    stats.articles=document.querySelectorAll('[role=article]').length;
    stats.pagelets=document.querySelectorAll('[data-pagelet]').length;
    stats.permalinks=document.querySelectorAll('a[href*="/permalink/"],a[href*="story_fbid="]').length;
    stats.fbid=document.querySelectorAll('a[href*="fbid="]').length;
    stats.dataft=document.querySelectorAll('[data-ft]').length;
    stats.posinset=document.querySelectorAll('[aria-posinset]').length;
    var mcAll=document.querySelectorAll('[data-mcomponent]');
    stats.mcomp=mcAll.length;
    for(var mi=0;mi<mcAll.length&&inv.length<10;mi++){
      var e2=mcAll[mi];
      inv.push((e2.getAttribute('data-mcomponent')||'-')+
        ':'+(e2.getAttribute('data-comp-id')||'-')+
        ':'+(e2.getAttribute('data-screen-id')||'-')+
        ':i'+e2.querySelectorAll('img').length+
        ':v'+e2.querySelectorAll('video').length);
    }
  }catch(e){}
  var inl=document.querySelectorAll('script:not([type])');
  for(var ix=0;ix<inl.length;ix++){
    var tx=inl[ix].textContent||'';
    if(tx.indexOf('browser_native')>=0||tx.indexOf('playable_url')>=0||tx.indexOf('dash_manifest')>=0){
      scanText(tx);
    }
  }
  if(!roots.length)scanText(document.documentElement.innerHTML||'');
  var idList=[];
  for(var k in ids)idList.push(k);
  return JSON.stringify({ids:idList,prog:prog,scope:scope,id:postId,stats:stats,
    inv:inv.join('~')});
}catch(e){return JSON.stringify({ids:[],prog:[],scope:'error',id:''});}})()"""
}

private const val FACEBOOK_JSON_PHOTOS_SCRIPT = """(function(){try{
  window.__trismFbJson={status:'running',uris:[],count:0};
  fetch(location.href,{credentials:'include'}).then(function(r){return r.text();}).then(function(t){
    try{
      var uris=[],seen={};
      function push(u){
        u=String(u).replace(/\\u002F/gi,'/').replace(/\\\//g,'/');
        if(!/^https?:/i.test(u))return;
        if(seen[u])return;
        seen[u]=1;uris.push(u);
      }
      var m,c=0;
      var cnt=/all_subattachments\?"\s*:\s*\{[^{}]*?count\?"\s*:\s*(\d+)/.exec(t);
      if(cnt)c=parseInt(cnt[1],10)||0;
      var start=t.indexOf('all_subattachments');
      var region=(start>=0)?t.substring(start,start+400000):t;
      var re=/"uri"\s*:\s*"(https:[^"]+scontent[^"]+)"/g;
      while((m=re.exec(region)))push(m[1]);
      window.__trismFbJson={status:'done',uris:uris,count:c};
    }catch(e){window.__trismFbJson={status:'error',uris:[],count:0};}
  }).catch(function(){window.__trismFbJson={status:'error',uris:[],count:0};});
  return 'started';
}catch(e){return 'err';}})()"""

private const val FACEBOOK_JSON_POLL_SCRIPT = """(function(){try{
  return JSON.stringify(window.__trismFbJson||{status:'none',uris:[],count:0});
}catch(e){return '{"status":"error","uris":[],"count":0}';}})()"""

/**
 * Facebook renders only the first tiles of an album and hides the rest
 * behind a "+N" tile. Click it (or the first tile) to open the photo
 * viewer, which is where every photo of the post actually lives.
 */
private const val FACEBOOK_VIEWER_OPEN_SCRIPT = """(function(){try{
  function clickable(el){
    var c=el;
    for(var k=0;k<5&&c;k++){
      if(c.tagName==='A'||c.getAttribute&&c.getAttribute('role')==='button')return c;
      c=c.parentElement;
    }
    return el;
  }
  var nodes=document.querySelectorAll('div[role="button"],a,span,div');
  var more=null,count=0;
  for(var i=0;i<nodes.length;i++){
    var t=(nodes[i].innerText||'').trim();
    var m=/^\+\s*(\d{1,3})$/.exec(t);
    if(m&&t.length<=6){more=nodes[i];count=parseInt(m[1],10)||0;break;}
  }
  if(more){clickable(more).click();return 'opened:'+count;}
  var tile=document.querySelector('a[href*="/photo/"],a[href*="fbid="]');
  if(tile){tile.click();return 'opened:0';}
  var img=document.querySelector('div[role="button"] img');
  if(img){clickable(img).click();return 'opened:0';}
  return 'no-more';
}catch(e){return 'err';}})()"""

/**
 * One viewer step: report the biggest image currently on screen, the
 * "3 / 14" counter if the viewer shows one, then advance to the next
 * photo. The URL comes from the viewer, not the grid thumbnail.
 */
private const val FACEBOOK_VIEWER_STEP_SCRIPT = """(function(){try{
  var dlgs=document.querySelectorAll('[role="dialog"]');
  var scope=dlgs.length?dlgs:[document.body];
  var out=[],seen={},label='',bw=0,bh=0;
  for(var d=0;d<scope.length;d++){
    var imgs=scope[d].querySelectorAll('img');
    for(var i=0;i<imgs.length;i++){
      var im=imgs[i];
      var src=im.currentSrc||im.src||'';
      if(!/^https?:/i.test(src))continue;
      var low=src.toLowerCase();
      if(low.indexOf('t39.30808-6')<0)continue;
      if(low.indexOf('rsrc.php')>=0||low.indexOf('static.')>=0)continue;
      var m=/(\d{5,}_\d{5,})/.exec(low);
      var key=m?m[1]:low.substring(0,120);
      if(seen[key])continue;
      seen[key]=1;out.push(src);
      var area=(im.naturalWidth||0)*(im.naturalHeight||0);
      if(area>=(bw*bh)){bw=im.naturalWidth||0;bh=im.naturalHeight||0;}
    }
    if(!label){
      var texts=scope[d].querySelectorAll('div,span');
      for(var j=0;j<texts.length;j++){
        var t=(texts[j].innerText||'').trim();
        if(t.length<=12&&/^\d{1,3}\s*(?:\/|of|من)\s*\d{1,3}$/i.test(t)){label=t;break;}
      }
    }
  }
  // Advance: a real mouse sequence on the next control, plus the arrow
  // key the viewer itself listens to. A bare .click() does nothing on
  // Facebook's React handlers, which is why the album never moved.
  var next=null;
  for(var d2=0;d2<scope.length&&!next;d2++){
    var cands=scope[d2].querySelectorAll('div[role="button"],a,button,[aria-label]');
    for(var k=0;k<cands.length;k++){
      var al=(cands[k].getAttribute('aria-label')||'').toLowerCase();
      if(al.indexOf('next')>=0||al.indexOf('التالي')>=0||al.indexOf('suivant')>=0||al.indexOf('siguiente')>=0){next=cands[k];break;}
    }
  }
  function fire(el){
    if(!el)return false;
    try{
      ['pointerdown','mousedown','pointerup','mouseup','click'].forEach(function(t){
        var C=(t.indexOf('pointer')===0&&window.PointerEvent)?PointerEvent:MouseEvent;
        el.dispatchEvent(new C(t,{bubbles:true,cancelable:true,view:window}));
      });
      return true;
    }catch(e){return false;}
  }
  var clicked=fire(next);
  try{
    ['keydown','keyup'].forEach(function(t){
      document.dispatchEvent(new KeyboardEvent(t,{key:'ArrowRight',code:'ArrowRight',keyCode:39,which:39,bubbles:true}));
    });
  }catch(e){}
  return JSON.stringify({urls:out,label:label,done:next?0:1,w:bw,h:bh,clicked:clicked?1:0});
}catch(e){return '{"urls":[],"label":"","done":1,"w":0,"h":0,"clicked":0}';}})()"""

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
    // vc107: the canonical page the shared link resolved to (TikTok
    // vt./vm. short links land on /@user/video/<id>). Rows are bound to
    // the id in it, so a re-extraction can never adopt another video.
    var resolvedPage by remember { mutableStateOf("") }
    var notices by remember { mutableStateOf<List<String>>(emptyList()) }
    // vc84: the photo a tap on a thumbnail enlarges.
    var previewMedia by remember { mutableStateOf<DetectedMedia?>(null) }
    var sizes by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var failed by remember { mutableStateOf(pageUrl.isNullOrBlank()) }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var downloadSubmitted by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    var retryKey by remember { mutableStateOf(0) }
    // Once real formats are on screen they are frozen: a later login-wall
    // page in the hidden WebView (Facebook/Instagram/TikTok/YouTube all
    // redirect there) must never clear them or restart the spinner.
    // Only the explicit retry button unlocks extraction again.
    var formatsLocked by remember { mutableStateOf(false) }
    var lockScheduled by remember { mutableStateOf(false) }
    var lockAttempts by remember { mutableStateOf(0) }
    var facebookPhotoSweepStarted by remember(pageUrl) { mutableStateOf(false) }
    // The URL the sweep state belongs to: Facebook fires onPageFinished
    // several times and the composable can be recreated, so a bare
    // boolean left every later pass skipped as "already-started".
    var facebookSweepUrl by remember(pageUrl) { mutableStateOf("") }
    // True once the finished page proved to be a real post, not the
    // /share/ redirect shell: the viewer only runs on a real post.
    var facebookRealPost by remember(pageUrl) { mutableStateOf(false) }
    // How many photos the post actually has, read from the "+N" tile or
    // the viewer's "3 / 14" counter: shown next to the button so a short
    // extraction is visible instead of silently accepted.
    var facebookPhotoExpected by remember(pageUrl) { mutableStateOf(0) }
    var facebookPhotoSweepInProgress by remember(pageUrl) { mutableStateOf(false) }
    var extractionGeneration by remember { mutableStateOf(0) }
    val sizeRequested = remember { mutableSetOf<String>() }
    // The post's photos are read once and then frozen, so the count
    // stays put instead of following every DOM change.
    var photoFrozen by remember { mutableStateOf(false) }
    // True while the photo viewer sweep is running: it collects the
    // photos hidden behind the "+N" tile, which arrive after the grid
    // freeze and must still be accepted.
    var facebookViewerSweep by remember { mutableStateOf(false) }
    // The post JSON is tried once per share sheet, before the DOM.
    var facebookJsonPhotosTried by remember { mutableStateOf(false) }
    // Set once the post JSON supplied the photos: from then on the DOM
    // scan may not add photo entries, so the count cannot drift.
    var facebookJsonAuthoritative by remember { mutableStateOf(false) }
    // vc68: the photo ids the post container itself shows. A group feed
    // renders other posts' photos with the same /v/t39.30808-6/ path, so
    // once the size floor was lifted those arrived as "post photos"; a
    // link whose id is not in this set is not this post's photo.
    var facebookPostPhotoIds by remember(pageUrl) { mutableStateOf(setOf<String>()) }
    // vc72: the videos the post container itself names. A group page
    // renders other posts' videos, so a video row is only offered when
    // its id is one of these.
    var facebookPostVideoIds by remember(pageUrl) { mutableStateOf(setOf<String>()) }
    var facebookPostVideoScope by remember(pageUrl) { mutableStateOf("") }
    // vc78: said once when the page never resolves the post container.
    var facebookScopeNotice by remember(pageUrl) { mutableStateOf(false) }
    // vc79: one desktop-HTML attempt per page.
    var desktopJsonTried by remember(pageUrl) { mutableStateOf(false) }
    // Where facebookPhotoExpected came from: the post JSON count or the
    // viewer's own "N / M" label. Traced so a wrong total is visible.
    var facebookExpectedSource by remember(pageUrl) { mutableStateOf("") }
    // Viewer counter tracking: the album is finished when the "N / M"
    // label stops moving or reaches M.
    var facebookViewerLastCount by remember { mutableStateOf(0) }
    var facebookViewerStagnant by remember { mutableStateOf(0) }
    // Last viewer URL seen: the walk stops when the same photo comes back
    // twice, not after one unreadable counter.
    var facebookViewerLastUrl by remember { mutableStateOf("") }
    // Photos the viewer actually produced, and whether the filtered DOM
    // path had to take over because the viewer gave nothing.
    var facebookViewerAdded by remember { mutableStateOf(0) }
    var facebookViewerFallback by remember { mutableStateOf(false) }
    // Post-page responses already mirrored for capture (bounded set).
    val facebookNetSeen = remember { mutableSetOf<String>() }
    var photoFreezeScheduled by remember { mutableStateOf(false) }
    var lastPhotoLog by remember { mutableStateOf("") }
    val htmlFetchInFlight = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val expandedManifests = remember { mutableSetOf<String>() }
    val directFile = pageUrl != null && isDirectFileUrl(pageUrl)
    val facebookPhotoPage = isFacebookPhotoPostUrl(pageUrl)
    // Instagram: the hidden WebView loads the public /embed/ page, not
    // the main page — logged out, the main page bounces to a login
    // wall with no player and no stream to capture, while the embed
    // page is served for other sites to iframe and plays the reel.
    val extractionPageUrl = pageUrl?.let { instagramEmbedUrl(it) ?: it }

    fun startPhotoStabilityWatch() {
        var lastCount = -1
        var stableTicks = 0
        fun tick() {
            if (photoFrozen || formatsLocked) {
                photoFrozen = true
                return
            }
            if (facebookPhotoSweepInProgress) {
                // Still loading the post's photos: never freeze mid-sweep.
                stableTicks = 0
                lastCount = -1
                mainHandler.postDelayed({ tick() }, 3000)
                return
            }
            val count = items.count { it.kind == "صورة" }
            if (count == lastCount && count > 0) stableTicks++ else stableTicks = 0
            lastCount = count
            // Three scans (~9 s) with no change: the set has settled.
            if (stableTicks >= 3) {
                photoFrozen = true
                return
            }
            mainHandler.postDelayed({ tick() }, 3000)
        }
        mainHandler.postDelayed({ tick() }, 3000)
    }

    fun acceptTitle(title: String?) {
        if (formatsLocked) return
        val clean = decodeHtmlEntities(title?.trim().orEmpty())
        if (clean.isBlank() || isLoginPageTitle(clean)) return
        pageTitle = clean
    }

    fun scheduleFormatsLock() {
        if (formatsLocked || lockScheduled) return
        if (items.none { it.downloadable }) return
        lockScheduled = true
        val generation = extractionGeneration
        // Short settle window so formats arriving in the same batch
        // (720p + 360p from one HTML parse, player + network capture)
        // all land before the list freezes.
        mainHandler.postDelayed({
            lockScheduled = false
            if (generation != extractionGeneration) return@postDelayed
            if (items.none { it.downloadable }) return@postDelayed
            // A lone HLS/DASH manifest still expanding into qualities:
            // give its expansion a little longer before freezing.
            val downloadableNow = items.filter { it.downloadable }
            val onlyManifests = downloadableNow.size == 1 &&
                downloadableNow.all { it.streamType.isNotEmpty() }
            // Facebook/Instagram batch: never freeze while HTML
            // candidates are still collecting post photos/carousel
            // items (a lone first image must not lock the sheet
            // before the rest of the carousel lands).
            // Instagram reel/video: poster images land first and
            // must not freeze the sheet before the video ladder
            // (embed/API/dash) has had its rounds. The images stay
            // usable meanwhile; only the freeze waits.
            val instagramNoVideoYet =
                ((pageUrl ?: "").contains("instagram") ||
                    (pageUrl ?: "").contains("instagr.am")) &&
                    items.none {
                        it.downloadable && it.kind != "صورة" && it.kind != "ملف"
                    }
            val socialHtmlStillRunning =
                ((pageUrl ?: "").contains("facebook") ||
                    (pageUrl ?: "").contains("instagram") ||
                    (pageUrl ?: "").contains("instagr.am")) &&
                    (htmlFetchInFlight.get() || instagramNoVideoYet)
            val facebookPhotoSweepPending =
                facebookPhotoPage && facebookPhotoSweepInProgress
            if ((socialHtmlStillRunning || facebookPhotoSweepPending) &&
                lockAttempts < 12
            ) {
                lockAttempts++
                scheduleFormatsLock()
                return@postDelayed
            }
            if (onlyManifests && expandedManifests.isNotEmpty() &&
                lockAttempts < 4
            ) {
                lockAttempts++
                scheduleFormatsLock()
                return@postDelayed
            }
            formatsLocked = true
            photoFrozen = true
            failed = false
            notices = notices.filterNot {
                it.contains("DRM") || it.contains("blob")
            }
            // Stop extraction outright: no more page loads, scans or
            // login-wall redirects touching the frozen list.
            webView?.stopLoading()
        }, when {
            // A Facebook photo post needs the whole HTML ladder — the
            // page itself, the mobile view, the crawler view and the
            // embed view — before the list freezes; a video is already
            // in hand by then and keeps the short window.
            (pageUrl ?: "").contains("facebook.com") &&
                items.none { it.kind == "فيديو" || it.kind == "صوت" } -> 12000
            (pageUrl ?: "").contains("facebook.com") ||
                (pageUrl ?: "").contains("instagram") ||
                (pageUrl ?: "").contains("instagr.am") -> 3500
            else -> 1200
        })
    }

    fun retryExtraction() {
        // The ONLY way extraction (and its spinner) starts again.
        formatsLocked = false
        lockScheduled = false
        lockAttempts = 0
        facebookPhotoSweepStarted = false
        facebookPhotoSweepInProgress = false
        facebookPhotoExpected = 0
        facebookJsonPhotosTried = false
        facebookJsonAuthoritative = false
        facebookPostPhotoIds = emptySet()
        facebookPostVideoIds = emptySet()
        facebookPostVideoScope = ""
        facebookExpectedSource = ""
        facebookViewerSweep = false
        facebookViewerFallback = false
        facebookViewerLastCount = 0
        facebookViewerStagnant = 0
        facebookViewerAdded = 0
        facebookNetSeen.clear()
        photoFrozen = false
        photoFreezeScheduled = false
        extractionGeneration++
        failed = false
        notices = emptyList()
        retryKey++
        val target = extractionPageUrl
        if (target != null) webView?.loadUrl(target) else webView?.reload()
    }

    fun headersFor(mediaUrl: String): String {
        // vc104: a stream handed out by the extraction service carries
        // its own headers and must send them back verbatim (User-Agent
        // above all). Nothing is added on top of them.
        val service = YouTubeServiceHeaders.get(mediaUrl)
        if (service.isNotBlank()) return service
        val lines = mutableListOf<String>()
        // Innertube VR URLs are bound to that client (VR UA, no
        // cookies). Captured player URLs (MWEB/WEB) are bound to
        // this WebView session: exact session UA + googlevideo-host
        // cookies below, as the player sent them (working
        // 2026-12-19 behaviour); a synthetic UA without cookies
        // 403s at 0% on the phone.
        val ua = if (isInnertubeGoogleVideoUrl(mediaUrl)) youTubeUaForClient(googleVideoClient(mediaUrl))
            else webView?.settings?.userAgentString
                ?: WebSettings.getDefaultUserAgent(context)
        lines += "User-Agent: $ua"
        val mediaHost = runCatching { URL(mediaUrl).host ?: "" }
            .getOrDefault("").lowercase(Locale.US)
        val referer = when {
            // TikTok/Instagram CDNs reject a foreign page referer; the
            // network's own origin is what their player sends.
            mediaHost.contains("tiktok") ->
                if (!pageUrl.isNullOrBlank() && isTikTokPageUrl(pageUrl)) pageUrl
                else "https://www.tiktok.com/"
            mediaHost.contains("cdninstagram") -> "https://www.instagram.com/"
            !pageUrl.isNullOrBlank() && pageUrl.startsWith("http") -> pageUrl
            else -> null
        }
        if (referer != null) lines += "Referer: $referer"
        if (isInnertubeGoogleVideoUrl(mediaUrl)) {
            return lines.joinToString("\n")
        }
        // 1.0.22 proxy stream: UA + watch-page Referer only. Browser
        // cookies (YouTube session or any yt.jaafarai.cv cookie) must
        // never ride to the proxy.
        if (isYouTubeProxyUrl(mediaUrl)) {
            return lines.joinToString("\n")
        }
        // Cookies for the final media URL only; page cookies never
        // leak to the media host or a redirect target. TikTok is the
        // one exception, and only within its own registrable domain:
        // its CDN answers an HTML 403 page unless the watch page's
        // session cookies (ttwid / tt_chain_token, set on
        // www.tiktok.com) ride along, and a lookup for the CDN host
        // alone does not return them.
        val cookieManager = CookieManager.getInstance()
        val mediaCookies = runCatching { cookieManager.getCookie(mediaUrl) }
            .getOrNull()
        val cookies = if (isTikTokCdnUrl(mediaUrl)) {
            mergeCookieValues(
                mediaCookies,
                pageUrl?.takeIf { isTikTokPageUrl(it) }?.let {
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
        // HEAD/Range probes on a fresh signed URL can burn it (403 or
        // an HTML page on the real download): googlevideo size rides
        // in `clen`, and TikTok CDN links are single-use sensitive.
        if (isGoogleVideoUrl(media.url) || isTikTokCdnUrl(media.url) ||
            isYouTubeProxyUrl(media.url)) return
        if (media.sizeBytes > 0 || media.streamType.isNotEmpty()) return
        if (media.key in sizes || !sizeRequested.add(media.key)) return
        val headers = headersFor(media.url)
        Thread {
            var size = -1L
            try {
                var conn = SafeHttp.open(
                    media.url, headerPairs(headers), method = "HEAD",
                    connectTimeoutMs = 6000, readTimeoutMs = 6000
                )
                size = conn.contentLengthLong
                val headType = conn.contentType.orEmpty()
                conn.disconnect()
                // A 17-byte "MP4" is an error page, not a format: tiny
                // or HTML/JSON answers carry no real size, so fall
                // through to the Range check instead of storing them.
                if (size in 1..1023 || headType.contains("text/html") ||
                    headType.contains("application/json")
                ) size = -1L
                if (size <= 0) {
                    conn = SafeHttp.open(
                        media.url,
                        headerPairs(headers) + ("Range" to "bytes=0-0"),
                        connectTimeoutMs = 6000, readTimeoutMs = 6000
                    )
                    val range = conn.getHeaderField("Content-Range")
                    val rangeType = conn.contentType.orEmpty()
                    size = range?.substringAfterLast('/')?.toLongOrNull()
                        ?: conn.contentLengthLong
                    conn.disconnect()
                    if (size in 1..1023 || rangeType.contains("text/html") ||
                        rangeType.contains("application/json")
                    ) size = -1L
                }
            } catch (_: Exception) {
                size = -1L
            }
            if (size > 0) mainHandler.post { sizes = sizes + (media.key to size) }
        }.start()
    }

    fun addMedia(media: DetectedMedia) {
        if (formatsLocked) return
        // vc94: every Facebook video row says where its audio would come
        // from, whichever path produced it.
        if (media.kind == "فيديو" &&
            media.url.contains("fbcdn", true)
        ) {
            runCatching {
                Diagnostics.trace(
                    "media",
                    "fb-audio found=" + (if (media.companionAudioUrl.isNotBlank()) 1 else 0) +
                        " src=" + (if (media.companionAudioUrl.isNotBlank())
                            "playable_url" else "-") +
                        " q=" + media.quality.ifBlank { "-" } +
                        " src2=" + media.source.ifBlank { "-" } +
                        " fb-src=" + media.source.ifBlank { "-" }
                )
            }
        }
        // One post, one photo set: once the set stops growing it is
        // frozen, so the live DOM can never make the count jump again.
        // The viewer sweep runs after the grid freeze: those photos are
        // the ones hidden behind "+N", so they must still be accepted.
        // vc84: the album/JSON set arrives after the grid freezes, so it
        // is exempt; otherwise every facebook-json photo is dropped.
        if (photoFrozen && media.kind == "صورة" && !facebookViewerSweep &&
            media.source != "facebook-json"
        ) return
        // On a Facebook photo post the viewer is the only trusted
        // source: the grid carries page chrome, avatars and suggested
        // posts, so nothing outside the viewer may become a photo.
        if (facebookPhotoPage && media.kind == "صورة" &&
            !facebookViewerFallback &&
            media.source != "facebook-viewer" &&
            media.source != "facebook-post" && media.source != "facebook-preload" &&
            media.source != "facebook-json"
        ) {
            Diagnostics.trace(
                "media",
                "photo rejected reason=source src=" + media.source +
                    " url=" + shortUrlHash(media.url)
            )
            return
        }
        // The CDN path is the proof: post photos live under
        // /v/t39.30808-6/, profile pictures under -1, chrome under
        // rsrc.php/static. Anything else is not a post photo.
        if (facebookPhotoPage && media.kind == "صورة" &&
            !isFacebookPostPhoto(media.url)
        ) {
            Diagnostics.trace(
                "media",
                "photo rejected reason=not-post-photo src=" + media.source +
                    " url=" + shortUrlHash(media.url)
            )
            return
        }
        // vc68: a photo link found in the page is only this post's photo
        // when its id is one the post container itself shows. The post
        // JSON and the viewer are exempt: they are scoped by definition.
        // vc78: the viewer and the post JSON are no longer exempt. A
        // group page can open the viewer on another post's album, and
        // "12 photos, none from the post" came exactly from that gap.
        // With no id set at all nothing is accepted: an honest empty
        // list beats twelve foreign photos.
        if (facebookPhotoPage && media.kind == "صورة" &&
            media.source != "facebook-json"
        ) {
            val id = runCatching { postPhotoId(media.url) }.getOrNull().orEmpty()
            // vc69: with no post container resolved there is no trusted
            // id set, and the honest answer is no photo from the DOM
            // rather than the group cover and neighbouring posts.
            if (id.isBlank() || id !in facebookPostPhotoIds) {
                Diagnostics.trace(
                    "media",
                    "photo rejected reason=not-in-post src=" + media.source +
                        " url=" + shortUrlHash(media.url)
                )
                return
            }
        }
        // vc72: the same scoping for videos. A group page carries other
        // posts' videos; a row is offered only when its id is one the
        // post container names, or when the page gave no ids at all and
        // the row is a progressive URL read from the post's own JSON.
        if (facebookPhotoPage && media.kind != "صورة" &&
            media.kind != "ملف" && media.kind != "صوت" &&
            media.source != "facebook-json-video"
        ) {
            val ids = Regex("""\d{6,}""").findAll(media.url.substringBefore('?'))
                .map { it.value }.toList()
            val mine = ids.any { it in facebookPostVideoIds }
            // vc131 (Jaafar, 2026-12-29): a shell page names no ids, and
            // rejecting every row then hid a video the page itself
            // declared (og_video with a real size and audio). Same rule as
            // vc97 below: a real fbcdn/cdninstagram link, or a row from
            // the post's own metadata, is this post's video even when the
            // container gave no ids.
            val fromPostMeta = media.source == "og_video" ||
                media.source == "facebook-json-video"
            val realCdn = media.url.contains("fbcdn", true) ||
                media.url.contains("cdninstagram", true)
            val unboundButTrusted = facebookPostVideoIds.isEmpty() &&
                (fromPostMeta || realCdn)
            if (!mine && !unboundButTrusted) {
                Diagnostics.trace(
                    "media",
                    "video rejected reason=not-in-post src=" + media.source +
                        " vid=" + (ids.firstOrNull() ?: "-") +
                        " known=" + facebookPostVideoIds.size +
                        " url=" + shortUrlHash(media.url)
                )
                return
            }
        }
        if (media.kind == "صورة" && isFacebookUiAsset(media.url)) return
        if (media.kind == "صورة") {
            val isJson = media.source == "facebook-post" || media.source == "html-img"
            val jsonPhotos = items.count {
                it.kind == "صورة" &&
                    (it.source == "facebook-post" || it.source == "html-img")
            }
            // The page's own JSON/HTML is the post's real photo set:
            // from its second photo on, the DOM scan stops adding any.
            if (!isJson && jsonPhotos >= 2) return
            if (isJson && jsonPhotos < 2 && jsonPhotos + 1 >= 2) {
                items = items.filterNot {
                    it.kind == "صورة" && it.source == "photo"
                }
            }
        }
        val merged = linkedMapOf<String, DetectedMedia>()
        items.forEach { merged[it.key] = it }
        val isNew = media.key !in merged
        merged[media.key] = merged[media.key]?.mergedWith(media) ?: media
        items = merged.values.sortedWith(
            compareByDescending<DetectedMedia> { it.downloadable }
                .thenByDescending { if (it.source == "og_video") 1 else 0 }
                .thenBy { it.note.contains("بعلامة مائية") }
                .thenByDescending { it.qualityRank() }
                .thenByDescending { it.sizeBytes }
        )
        if (items.any { it.downloadable }) {
            notices = notices.filterNot { it.contains("DRM") || it.contains("blob") }
            failed = false
            scheduleFormatsLock()
        }
        if (isNew) {
            fetchSize(media)
            // Give the page a short settle window to hand over every
            // photo of the post, then stop taking new ones.
            if (!photoFreezeScheduled && media.kind == "صورة") {
                photoFreezeScheduled = true
                startPhotoStabilityWatch()
            }
            // Expand an HLS master / DASH manifest into its qualities.
            if (media.streamType.isNotEmpty() && expandedManifests.add(media.key)) {
                val headers = headersFor(media.url)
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
                    if (text.isNotBlank()) {
                        val expanded = if (media.streamType == "hls") {
                            parseHlsVariants(media.url, text, media.title)
                        } else {
                            dashEntries(media.url, text, media.title)
                        }
                        if (expanded.isNotEmpty()) {
                            mainHandler.post {
                                if (formatsLocked) return@post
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

    // Staged fallback extraction straight from served HTML/JSON.
    // TikTok and Instagram bounce logged-out WebViews to a login wall,
    // but other routes still carry the stream: redirect-resolved short
    // links, the crawler (facebookexternalhit) view with og:video,
    // Instagram's public /embed/ page, TikTok's embed page, the
    // __UNIVERSAL_DATA_FOR_REHYDRATION__/SIGI_STATE JSON, and oEmbed.
    // Candidates run in order and stop at the first hit; the sheet's
    // timer re-runs this a couple of times before declaring failure.
    fun fetchHtmlFormats() {
        val base = pageUrl ?: return
        if (directFile || formatsLocked) return
        // YouTube: only reached as fallback when Innertube failed;
        // the normal share path never takes watch-page formats.
        if (!htmlFetchInFlight.compareAndSet(false, true)) return
        val browserUa = mobileChromeUa(context)
        Thread {
            try {
                // Cookies for the exact URL being fetched only, never
                // merged with the shared page's cookies.
                fun cookiesFor(url: String): String? =
                    runCatching { CookieManager.getInstance().getCookie(url) }
                        .getOrNull()
                        ?.split(';')?.map { it.trim() }
                        ?.filter { it.isNotBlank() }?.distinct()
                        ?.takeIf { it.isNotEmpty() }?.joinToString("; ")

                // vc99: the last HTTP status the ladder saw, so the
                // fb-fetch line can say what Facebook answered.
                var lastFetchStatus = 0

                fun open(
                    url: String, ua: String, referer: String?,
                    extraHeaders: List<Pair<String, String>> = emptyList()
                ): HttpURLConnection {
                    val conn = URL(url).openConnection() as HttpURLConnection
                    conn.instanceFollowRedirects = false
                    conn.connectTimeout = 8000
                    conn.readTimeout = 10000
                    extraHeaders.forEach { (name, value) ->
                        conn.setRequestProperty(name, value)
                    }
                    conn.setRequestProperty("User-Agent", ua)
                    conn.setRequestProperty("Accept-Language", "ar,en;q=0.8")
                    conn.setRequestProperty(
                        "Accept",
                        "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8"
                    )
                    if (referer != null) conn.setRequestProperty("Referer", referer)
                    cookiesFor(url)?.let { conn.setRequestProperty("Cookie", it) }
                    return conn
                }

                // Follow redirects by hand so short links (vm/vt.tiktok,
                // fb.watch, /share/) resolve to the canonical page and
                // cookies/referer stay correct on every hop.
                fun fetch(
                    url: String, ua: String, referer: String?,
                    extraHeaders: List<Pair<String, String>> = emptyList()
                ): Pair<String, String>? {
                    var current = url
                    repeat(6) {
                        // Extra headers (e.g. X-IG-App-ID) only ever go
                        // to the host they were meant for, never along
                        // a redirect to a different host.
                        val sameHost = runCatching {
                            URL(current).host.equals(URL(url).host, true)
                        }.getOrDefault(false)
                        val conn = open(
                            current, ua, referer,
                            if (sameHost) extraHeaders else emptyList()
                        )
                        val code = conn.responseCode
                        lastFetchStatus = code
                        // vc104: a legal/regional block must not vanish
                        // as "no formats" — say what TikTok answered.
                        if (code == 451) {
                            runCatching {
                                Diagnostics.trace(
                                    "media",
                                    "tt-blocked=451 url=" + shortUrlHash(current)
                                )
                            }
                        }
                        // Keep the session the page just set (TikTok's
                        // ttwid / tt_chain_token): the CDN rendition
                        // extracted below is only served with those
                        // cookies, and headersFor reads them back from
                        // the CookieManager when the download starts.
                        runCatching {
                            conn.headerFields["Set-Cookie"].orEmpty()
                                .forEach { setCookie ->
                                    CookieManager.getInstance()
                                        .setCookie(current, setCookie)
                                }
                            CookieManager.getInstance().flush()
                        }
                        if (code in 300..399) {
                            val location = conn.getHeaderField("Location")
                            conn.disconnect()
                            if (location.isNullOrBlank()) return null
                            val next = runCatching {
                                java.net.URI(current).resolve(location).toString()
                            }.getOrDefault(location)
                            // Never follow https -> http.
                            if (SecurityPolicy.isHttpsDowngrade(current, next)) {
                                return null
                            }
                            current = next
                        } else if (code in 200..299) {
                            val body = conn.inputStream.use { input ->
                                val buffer = ByteArray(64 * 1024)
                                val out = java.io.ByteArrayOutputStream()
                                while (out.size() < 4 * 1024 * 1024) {
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    out.write(buffer, 0, read)
                                }
                                String(out.toByteArray(), Charsets.UTF_8)
                            }
                            conn.disconnect()
                            return current to body
                        } else {
                            conn.disconnect()
                            return null
                        }
                    }
                    return null
                }

                val crawlerUa = "facebookexternalhit/1.1 " +
                    "(+http://www.facebook.com/externalhit_uatext.php)"
                val host = runCatching { URL(base).host ?: "" }
                    .getOrDefault("").lowercase(Locale.US)
                val isTikTok = host.endsWith("tiktok.com")
                val isInstagram = isInstagramHost(host)
                val isFacebook = host.endsWith("facebook.com") || host == "fb.watch"
                val isX = host == "x.com" || host.endsWith(".x.com") ||
                    host == "twitter.com" || host.endsWith(".twitter.com")
                val originReferer = when {
                    isTikTok -> "https://www.tiktok.com/"
                    isInstagram -> "https://www.instagram.com/"
                    isFacebook -> "https://www.facebook.com/"
                    isX -> "https://x.com/"
                    else -> null
                }

                // 1) Resolve short links first; everything else keys off
                //    the canonical page (TikTok video id, IG shortcode).
                var resolved = instagramCanonicalUrl(base) ?: base
                if (isShortShareLink(base)) {
                    fetch(base, browserUa, originReferer)?.let { (finalUrl, body) ->
                        // A /share/<token> resolves to the canonical
                        // post — or bounces to /accounts/login/?next=…
                        // with the shortcode inside next=. Either way
                        // the canonical page is what candidates key
                        // off; the login page itself extracts nothing.
                        resolved = instagramCanonicalUrl(finalUrl)
                            ?: normalizeSharedPageUrl(finalUrl)
                                .takeUnless {
                                    it.contains("/accounts/login")
                                }
                            ?: resolved
                        val found = parseEmbeddedMedia(body, pageTitle, finalUrl)
                        if (found.isNotEmpty()) {
                            mainHandler.post { found.forEach { addMedia(it) } }
                            // Facebook short link: first body may hold
                            // one og:image; keep candidates for album.
                            if (!base.contains("facebook") &&
                                !base.contains("fb.watch") &&
                                // Instagram: keep going unless a real
                                // video landed (carousel may follow).
                                found.any { it.kind != "صورة" }
                            ) return@Thread
                        }
                    }
                }
                if (formatsLocked) return@Thread

                // vc102: a reel's page carries a finished MP4 — picture
                // and sound in one file — in og:video. That meta is
                // served to a plain client, not to the logged-in
                // WebView, so it is fetched here without cookies and
                // added as the first row: nothing to mux.
                // vc103: name the branch this page takes, so a wrong
                // route is visible in the log instead of guessed at.
                runCatching {
                    Diagnostics.trace(
                        "media",
                        "route=" + when {
                            isFacebook -> "fb-og"
                            youTubeVideoId(base) != null || isGoogleVideoUrl(base) -> "yt"
                            else -> "generic"
                        } + " host=" + host
                    )
                }
                // vc103: not only reels — a normal Facebook video post
                // carries the same finished MP4 in og:video, and that is
                // the row he keeps hitting ("Facebook - 720p-13…").
                // Strictly Facebook hosts: YouTube and everything else
                // never enters this branch.
                if (isFacebook && !isGoogleVideoUrl(resolved) &&
                    !resolved.contains("youtube.com", true) &&
                    !resolved.contains("youtu.be", true)
                ) {
                    runCatching {
                        val conn = (URL(resolved).openConnection() as HttpURLConnection)
                        conn.instanceFollowRedirects = true
                        conn.connectTimeout = 8000
                        conn.readTimeout = 12000
                        conn.setRequestProperty("User-Agent", "TRISM/1.0 (Android)")
                        conn.setRequestProperty("Accept", "text/html")
                        val reelCode = conn.responseCode
                        val reelHtml = if (reelCode in 200..299) {
                            conn.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
                        } else ""
                        conn.disconnect()
                        val ogRegex = listOf(
                            Regex(
                                "<meta[^>]+(?:property|name)=[\"'](?:og:video(?::secure_url|:url)?)[\"'][^>]+content=[\"']([^\"']+)[\"']",
                                RegexOption.IGNORE_CASE
                            ),
                            Regex(
                                "<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:property|name)=[\"'](?:og:video(?::secure_url|:url)?)[\"']",
                                RegexOption.IGNORE_CASE
                            )
                        )
                        val ogUrl = ogRegex.firstNotNullOfOrNull { re ->
                            re.find(reelHtml)?.groupValues?.get(1)
                        }.orEmpty()
                        Diagnostics.trace(
                            "media",
                            "fb-og format=og_video status=" + reelCode +
                                " bytes=" + reelHtml.length +
                                " og=" + (if (ogUrl.isNotBlank()) 1 else 0) +
                                " reel=" + (if (isFacebookSingleVideoUrl(resolved)) 1 else 0) +
                                " has_audio=yes"
                        )
                        if (ogUrl.startsWith("http")) {
                            mainHandler.post {
                                addMedia(
                                    DetectedMedia(
                                        url = ogUrl,
                                        title = pageTitle.orEmpty(),
                                        quality = "فيديو + صوت (جاهز)",
                                        format = "MP4",
                                        kind = "فيديو",
                                        source = "og_video"
                                    )
                                )
                            }
                        }
                    }
                }

                fun encoded(url: String): String =
                    java.net.URLEncoder.encode(url, "UTF-8")

                // 2) Staged candidates: embed pages (served without a
                //    login), crawler view (og:video), browser view,
                //    oEmbed JSON last.
                val candidates = mutableListOf<HtmlCandidate>()
                if (isInstagram) {
                    // Instagram ladder, cheapest/most-public first.
                    // Every rung is a page/endpoint Instagram serves
                    // logged-out; any rung may answer with a login
                    // wall or 401 and the next one still gets its
                    // turn. The sheet only fails after all of them.
                    val desktopUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
                        "AppleWebKit/537.36 (KHTML, like Gecko) " +
                        "Chrome/131.0.0.0 Safari/537.36"
                    // vc123: Instagram ships the media JSON (video_url,
                    // width/height, duration) in its embed page only to a
                    // crawler identity. Measured 28/12 on a public reel:
                    // crawler 157 KB with video_url, the same page as a
                    // browser 474 KB with none. The captioned embed goes
                    // first, then the plain embed, both as crawler.
                    instagramEmbedCaptionedUrl(resolved)?.let {
                        candidates += HtmlCandidate(it, crawlerUa, originReferer)
                    }
                    instagramEmbedUrl(resolved)?.let {
                        candidates += HtmlCandidate(it, crawlerUa, originReferer)
                    }
                    // Crawler view carries og:video / og:image.
                    candidates += HtmlCandidate(resolved, crawlerUa, null)
                    candidates += HtmlCandidate(resolved, desktopUa, null)
                    candidates += HtmlCandidate(resolved, browserUa, originReferer)
                    // Media-info API keyed by the numeric media id
                    // derived from the shortcode; X-IG-App-ID is the
                    // public web app id the instagram.com pages
                    // themselves send, not an account secret.
                    instagramMediaId(resolved)?.let { mediaId ->
                        val appId = listOf(
                            "X-IG-App-ID" to "936619743392459",
                            "X-Requested-With" to "XMLHttpRequest"
                        )
                        candidates += HtmlCandidate(
                            "https://i.instagram.com/api/v1/media/" +
                                "$mediaId/info/",
                            browserUa, originReferer, appId
                        )
                        candidates += HtmlCandidate(
                            "https://www.instagram.com/api/v1/media/" +
                                "$mediaId/info/",
                            browserUa, originReferer, appId
                        )
                    }
                    // Legacy JSON view of the post page.
                    if (instagramShortcode(resolved) != null) {
                        candidates += HtmlCandidate(
                            resolved.trimEnd('/') + "/?__a=1&__d=dis",
                            browserUa, originReferer
                        )
                    }
                    candidates += HtmlCandidate(
                        "https://www.instagram.com/api/v1/oembed/?url=" +
                            encoded(resolved),
                        browserUa, originReferer
                    )
                } else if (isTikTok) {
                    candidates += HtmlCandidate(resolved, crawlerUa, null)
                    candidates += HtmlCandidate(resolved, browserUa, originReferer)
                    tiktokVideoId(resolved)?.let { id ->
                        candidates += HtmlCandidate(
                            "https://www.tiktok.com/embed/v2/$id",
                            browserUa, originReferer
                        )
                    }
                    candidates += HtmlCandidate(
                        "https://www.tiktok.com/oembed?url=" + encoded(resolved),
                        browserUa, originReferer
                    )
                } else if (isX) {
                    // X serves og:video (and the variants JSON) to
                    // crawlers while logged-out browsers get a wall.
                    candidates += HtmlCandidate(resolved, "Twitterbot/1.0", null)
                    candidates += HtmlCandidate(resolved, crawlerUa, null)
                    candidates += HtmlCandidate(resolved, browserUa, originReferer)
                } else {
                    // vc123: a reel's own page answers a logged-out client
                    // with a login wall and no media (measured 28/12: 200,
                    // ~450 KB, playable_url=0, og:video=0). The plugin view
                    // of the same URL is served to a crawler and carries the
                    // real fbcdn mp4s (3 URLs, Range 206, h264+aac, 74 s).
                    if (isFacebook) {
                        candidates += HtmlCandidate(
                            "https://www.facebook.com/plugins/video.php?href=" +
                                encoded(resolved),
                            crawlerUa, originReferer
                        )
                    }
                    // vc102: one identity for every Facebook request —
                    // the desktop UA the album path already answers
                    // with 200. A different UA per path was the source
                    // of the unsupportedbrowser pages.
                    candidates += HtmlCandidate(
                        resolved,
                        if (isFacebook) FACEBOOK_DESKTOP_UA else browserUa,
                        originReferer
                    )
                    if (isFacebook) {
                        candidates += HtmlCandidate(
                            resolved.replace("www.facebook.com", "m.facebook.com"),
                            FACEBOOK_DESKTOP_UA, originReferer
                        )
                        candidates += HtmlCandidate(resolved, crawlerUa, null)
                        // Embed view: a public Page post server-renders
                        // its photos here (the post page itself keeps
                        // them behind GraphQL).
                        candidates += HtmlCandidate(
                            "https://www.facebook.com/plugins/post.php?href=" +
                                encoded(resolved),
                            crawlerUa, originReferer
                        )
                    }
                }

                // Index loop: a redirect may reveal the shortcode
                // mid-ladder and append embed/API rungs below.
                mainHandler.post { if (resolved.isNotBlank()) resolvedPage = resolved }
                var candidateIndex = 0
                while (candidateIndex < candidates.size) {
                    val candidate = candidates[candidateIndex++]
                    if (formatsLocked) return@Thread
                    try {
                        val result = fetch(
                            candidate.url, candidate.ua, candidate.referer,
                            candidate.extraHeaders
                        ) ?: continue
                        // A redirect that landed on the login wall
                        // still carries the shortcode in next=. If
                        // the ladder was built without one (bare
                        // /share/<token> whose resolution fetch
                        // failed), append the embed/API rungs now
                        // that the canonical page is known.
                        if (isInstagram &&
                            instagramShortcode(resolved) == null
                        ) {
                            instagramCanonicalUrl(result.first)?.let {
                                resolved = it
                                instagramEmbedCaptionedUrl(it)?.let { embed ->
                                    candidates += HtmlCandidate(
                                        embed, crawlerUa, originReferer
                                    )
                                }
                                instagramEmbedUrl(it)?.let { embed ->
                                    candidates += HtmlCandidate(
                                        embed, crawlerUa, originReferer
                                    )
                                }
                                instagramMediaId(it)?.let { mediaId ->
                                    candidates += HtmlCandidate(
                                        "https://i.instagram.com/api/v1/" +
                                            "media/$mediaId/info/",
                                        browserUa, originReferer,
                                        listOf(
                                            "X-IG-App-ID" to
                                                "936619743392459",
                                            "X-Requested-With" to
                                                "XMLHttpRequest"
                                        )
                                    )
                                }
                            }
                        }
                        var found = parseEmbeddedMedia(result.second, pageTitle, result.first)
                        // vc123: stage 1+2 of the Meta path in one line —
                        // which rung, which identity, what came back, and how
                        // many items were read out of it.
                        if (isInstagram || isFacebook) {
                            runCatching {
                                Diagnostics.trace(
                                    (if (isInstagram) "ig" else "fb") + "-parse",
                                    "rung=" + rungName(candidate.url) +
                                        " ua=" + (
                                            if (candidate.ua == crawlerUa) "crawler"
                                            else "browser"
                                            ) +
                                        " status=" + lastFetchStatus +
                                        " len=" + result.second.length +
                                        " items=" + found.size +
                                        " video=" + found.count { it.kind != "صورة" } +
                                        " photo=" + found.count { it.kind == "صورة" } +
                                        " login=" + (
                                            if (result.second.contains("accounts/login") ||
                                                result.second.contains("loginForm") ||
                                                result.second.contains("/login/")) 1 else 0
                                            )
                                )
                            }
                        }
                        // vc107: a TikTok page can carry other items'
                        // renditions (region page, feed, "video
                        // unavailable" page). Keep only files that
                        // belong to the requested video; a page that
                        // names no item at all keeps today's behaviour.
                        if (isTikTok) {
                            // vc107: promo creatives and static objects
                            // ride on the same CDN and look "clean", so
                            // they are dropped before anything is offered.
                            val adFree = found.filterNot {
                                isTikTokAdAssetUrl(it.url)
                            }
                            val ads = found.size - adFree.size
                            found = adFree
                            val wantedId = tiktokVideoId(resolved).orEmpty()
                            if (wantedId.isNotBlank()) {
                                val ids = found.map { it.pageItemId }
                                    .filter { it.isNotBlank() }
                                    .distinct()
                                val kept = when {
                                    ids.isEmpty() -> found
                                    wantedId in ids -> found.filter {
                                        it.pageItemId.isBlank() ||
                                            it.pageItemId == wantedId
                                    }
                                    else -> emptyList()
                                }
                                runCatching {
                                    Diagnostics.trace(
                                        "tt-sheet",
                                        "reqid=" + wantedId +
                                            " pageid=" +
                                            (ids.joinToString(",").take(60)
                                                .ifBlank { "-" }) +
                                            " rows=" + found.size +
                                            " ads=" + ads +
                                            " kept=" + kept.size
                                    )
                                }
                                found = kept
                            } else if (ads > 0) {
                                runCatching {
                                    Diagnostics.trace(
                                        "tt-sheet",
                                        "reqid=- rows=" + found.size +
                                            " ads=" + ads +
                                            " kept=" + found.size
                                    )
                                }
                            }
                        }
                        if (isFacebook) {
                            runCatching {
                                val ck = cookiesFor(candidate.url).orEmpty()
                                val ckCount = if (ck.isBlank()) 0 else
                                    ck.split(';').count { it.isNotBlank() }
                                val body = result.second
                                Diagnostics.trace(
                                    "fb-fetch",
                                    "cookies=" + ckCount +
                                        " len=" + body.length +
                                        " status=" + lastFetchStatus +
                                        " playable=" +
                                        (if (body.contains("playable_url")) 1 else 0) +
                                        " audio=" +
                                        (if (body.contains("audio_playable_url") ||
                                            body.contains("playable_url")) 1 else 0) +
                                        " hd=" +
                                        (if (body.contains("browser_native_hd_url")) 1 else 0) +
                                        " found=" + found.size +
                                        " ua=" +
                                        (if (candidate.ua == crawlerUa) "crawler"
                                        else "browser")
                                )
                            }
                        }
                        if (found.isNotEmpty()) {
                            if (isInstagram || isFacebook) {
                                val top = found.first()
                                runCatching {
                                    Diagnostics.trace(
                                        (if (isInstagram) "ig" else "fb") + "-format",
                                        "rung=" + rungName(candidate.url) +
                                            " pick=" + top.kind +
                                            " q=" + top.quality +
                                            " fmt=" + top.format +
                                            " bytes=" + top.sizeBytes +
                                            " rows=" + found.size
                                    )
                                }
                            }
                            val ogTitle = Regex(
                                """<meta[^>]+(?:property|name)=["']og:title["'][^>]+content=["']([^"']+)["']""",
                                RegexOption.IGNORE_CASE
                            ).find(result.second)?.groupValues?.get(1)
                            mainHandler.post {
                                acceptTitle(ogTitle)
                                found.forEach { addMedia(it) }
                            }
                            // Facebook: a later candidate (mobile /
                            // crawler view) may carry the post photos
                            // the first view lacked — keep collecting.
                            // Instagram: stop once a real video landed;
                            // images alone keep the ladder going (a
                            // later rung may hold the video or the
                            // rest of the carousel).
                            if (isFacebook) {
                                // keep collecting
                            } else if (isInstagram &&
                                found.none { it.kind != "صورة" }
                            ) {
                                // keep collecting
                            } else {
                                return@Thread
                            }
                        }
                    } catch (_: Exception) {
                        // Next candidate / WebView extraction in parallel.
                    }
                }
            } catch (_: Exception) {
                // WebView extraction is still running in parallel.
            } finally {
                htmlFetchInFlight.set(false)
            }
        }.start()
    }

    fun scan() {
        if (formatsLocked) return
        val view = webView ?: return
        val perfStart = Perf.now()
        view.evaluateJavascript(MEDIA_SCAN_SCRIPT) { raw ->
            if (formatsLocked) return@evaluateJavascript
            val result = parseMediaScan(parseJsString(raw)) ?: return@evaluateJavascript
            acceptTitle(result.pageTitle)
            result.items.forEach { addMedia(it) }
            Perf.line("extract", perfStart, "items=" + result.items.size)
            if (result.notices.isNotEmpty() &&
                items.none { it.downloadable }
            ) {
                notices = (notices + result.notices).distinct()
            }
        }
    }

    /**
     * A Facebook photo post loads its photos as the page scrolls, and
     * the hidden WebView used to keep images off entirely, so only the
     * first few rows were ever seen. Bounded sweep: one scroll step at
     * a time, a scan after each, stop when the page stops growing (or
     * after 20 steps), then put the page back at the top.
     */
    fun continueFacebookPhotoSweep(step: Int) {
        if (formatsLocked || !facebookPhotoPage || step >= 20) {
            facebookPhotoSweepInProgress = false
            return
        }
        val view = webView
        if (view == null) {
            Diagnostics.trace("media", "fb-sweep skip reason=no-webview")
            facebookPhotoSweepInProgress = false
            return
        }
        view.evaluateJavascript(FACEBOOK_PHOTO_SWEEP_STEP_SCRIPT) { raw ->
            mainHandler.postDelayed({
                if (formatsLocked) {
                    facebookPhotoSweepInProgress = false
                    return@postDelayed
                }
                // Capture each newly revealed lazy-loaded row before the
                // next bounded scroll step; stop after the end stabilizes.
                scan()
                if (raw?.contains("done") == true || step >= 19) {
                    // The JSON/viewer passes are driven from
                    // startFacebookPhotoSweep, which runs first.
                    facebookPhotoSweepInProgress = false
                } else {
                    continueFacebookPhotoSweep(step + 1)
                }
            }, 900L)
        }
    }

    /**
     * Photos hidden behind the "+N" tile are only reachable through the
     * post's photo viewer: open it, then step through every photo and
     * collect the viewer's own image URL (the grid only ever carries the
     * first few thumbnails).
     */
    /**
     * Mirror a Facebook post/graphql response with the WebView's own
     * cookies, read it, and save what it really contains. The page keeps
     * loading itself: we never replace its response, so a capture can
     * never break the sheet.
     */
    fun captureFacebookNetwork(rawUrl: String) {
        if (!facebookPhotoPage || formatsLocked) return
        val key = shortUrlHash(rawUrl)
        if (facebookNetSeen.size >= 6 || !facebookNetSeen.add(key)) return
        Thread {
            val ua = runCatching { webView?.settings?.userAgentString }.getOrNull().orEmpty()
            val cookies = runCatching {
                CookieManager.getInstance().getCookie(rawUrl)
            }.getOrNull().orEmpty()
            var status = 0
            var ctype = ""
            var body = ""
            runCatching {
                val conn = (URL(rawUrl).openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 12000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", ua)
                    if (cookies.isNotBlank()) setRequestProperty("Cookie", cookies)
                }
                status = conn.responseCode
                ctype = conn.contentType.orEmpty()
                body = conn.inputStream.use { it.readBytes() }
                    .toString(Charsets.UTF_8)
            }
            val hasSub = body.contains("all_subattachments")
            val hasPhoto = body.contains("\"__typename\":\"Photo\"")
            var count = 0
            if (hasSub) {
                count = Regex("""all_subattachments\?"\s*:\s*\{[^{}]*?count\?"\s*:\s*(\d+)""")
                    .find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            }
            var photos = 0
            val uris = mutableListOf<String>()
            if (hasSub) {
                Regex("""\"uri\"\s*:\s*\"(https:[^\"]+scontent[^\"]+)\"""")
                    .findAll(body).forEach { m ->
                        val u = m.groupValues[1]
                            .replace("\\u002F", "/").replace("\\/", "/")
                        if (uris.size < 60 && u !in uris) uris.add(u)
                    }
                photos = uris.size
            }
            Diagnostics.trace(
                "media",
                "fb-net url=" + key + " bytes=" + body.length +
                    " hasSub=" + (if (hasSub) 1 else 0) +
                    " count=" + count + " photos=" + photos +
                    " hasPhoto=" + (if (hasPhoto) 1 else 0) +
                    " status=" + status + " type=" + ctype.take(40)
            )
            runCatching {
                Diagnostics.capture(
                    "fb-json-response.txt",
                    "url=" + rawUrl + "\nstatus=" + status +
                        "\ncontent-type=" + ctype +
                        "\nlength=" + body.length +
                        "\nhas_all_subattachments=" + hasSub +
                        "\nhas_typename_Photo=" + hasPhoto +
                        "\ncount=" + count +
                        "\n--- first 3000 chars ---\n" +
                        body.take(3000)
                )
            }
            if (uris.isNotEmpty()) {
                mainHandler.post {
                    uris.forEach { u ->
                        runCatching {
                            inferMedia(u, "facebook-post", decodeHtmlEntities(pageTitle))
                                ?.let { addMedia(it) }
                        }
                    }
                    Diagnostics.trace(
                        "media",
                        "fb-net added=" + uris.size
                    )
                }
            }
        }.start()
    }

    /** Dump the post container and its images, so the DOM can be read. */
    fun captureFacebookPostDom() {
        if (!facebookPhotoPage) return
        val view = webView ?: run {
            Diagnostics.trace("media", "fb-dom skip reason=no-webview")
            return
        }
        view.evaluateJavascript(FACEBOOK_DOM_CAPTURE_SCRIPT) { raw ->
            val text = runCatching {
                org.json.JSONTokener(raw.orEmpty()).nextValue() as? String
            }.getOrNull().orEmpty()
            if (text.isBlank()) {
                Diagnostics.trace("media", "fb-dom skip reason=empty")
                return@evaluateJavascript
            }
            val obj = runCatching { org.json.JSONObject(text) }.getOrNull()
            val html = obj?.optString("html", "").orEmpty()
            val imgs = obj?.optJSONArray("imgs")
            Diagnostics.trace(
                "media",
                "fb-dom html=" + html.length +
                    " imgs=" + (imgs?.length() ?: 0)
            )
            val tag = shortUrlHash(facebookSweepUrl.ifBlank { pageUrl.orEmpty() })
            runCatching { Diagnostics.capture("fb-post-" + tag + ".html", html) }
            runCatching {
                Diagnostics.capture(
                    "fb-post-images-" + tag + ".json",
                    imgs?.toString() ?: "[]"
                )
            }
        }
    }

    /** Dump the viewer dialog right after it opens. */
    fun captureFacebookViewerDom() {
        val view = webView ?: run {
            Diagnostics.trace("media", "fb-viewer skip reason=no-webview")
            return
        }
        view.evaluateJavascript(FACEBOOK_VIEWER_CAPTURE_SCRIPT) { raw ->
            val text = runCatching {
                org.json.JSONTokener(raw.orEmpty()).nextValue() as? String
            }.getOrNull().orEmpty()
            val obj = runCatching { org.json.JSONObject(text) }.getOrNull()
            val html = obj?.optString("html", "").orEmpty()
            val counter = obj?.optString("counter", "").orEmpty()
            Diagnostics.trace(
                "media",
                "fb-viewer capture dialog=" + (if (html.isNotBlank()) 1 else 0) +
                    " counter=" + counter
            )
            runCatching { Diagnostics.capture("fb-viewer.html", html) }
        }
    }

    /**
     * The viewer is a bonus, never a requirement: when it yields no
     * photo at all, the filtered DOM path comes back (same junk rules,
     * same 300px floor, same post-download colour check).
     */
    fun enableDomPhotoFallback() {
        if (facebookViewerFallback) return
        facebookViewerFallback = true
        Diagnostics.trace("media", "viewer fallback=dom")
        mainHandler.postDelayed({
            if (formatsLocked) return@postDelayed
            runCatching { scan() }
            mainHandler.postDelayed({
                Diagnostics.trace(
                    "media",
                    "fallback dom-photos=" + items.count { it.kind == "صورة" }
                )
            }, 1500L)
        }, 700L)
    }

    fun stepFacebookPhotoViewer(step: Int) {
        if (step >= 40 || formatsLocked) {
            facebookViewerSweep = false
            return
        }
        if (facebookViewerLastCount > 0 &&
            facebookViewerStagnant >= 2
        ) {
            // The counter stopped moving twice: the album is done.
            Diagnostics.trace(
                "media",
                "fb-viewer stop stagnant at " + facebookViewerLastCount
            )
            facebookViewerSweep = false
            return
        }
        val view = webView
        if (view == null) {
            facebookViewerSweep = false
            return
        }
        view.evaluateJavascript(FACEBOOK_VIEWER_STEP_SCRIPT) { raw ->
            var url = ""
            var label = ""
            var done = true
            var width = 0
            var height = 0
            runCatching {
                // evaluateJavascript hands back a JSON-encoded string.
                val outer = raw.orEmpty()
                val unquoted = if (outer.startsWith("\"") && outer.endsWith("\"")) {
                    org.json.JSONTokener(outer).nextValue() as? String ?: outer
                } else outer
                val obj = org.json.JSONObject(unquoted)
                label = obj.optString("label", "")
                done = obj.optInt("done", 1) == 1
                width = obj.optInt("w", 0)
                height = obj.optInt("h", 0)
                val list = obj.optJSONArray("urls")
                if (list != null) {
                    for (i in 0 until list.length()) {
                        val u = list.optString(i, "")
                        if (u.isBlank()) continue
                        if (url.isBlank()) url = u
                        runCatching {
                            inferMedia(u, "facebook-viewer", decodeHtmlEntities(pageTitle))
                                ?.let { addMedia(it) }
                        }
                    }
                } else {
                    url = obj.optString("url", "")
                }
            }
            runCatching {
                val parts = Regex("""(\d{1,3})\s*(?:/|of|من)\s*(\d{1,3})""")
                    .find(label)
                if (parts != null) {
                    val current = parts.groupValues[1].toIntOrNull() ?: 0
                    val total = parts.groupValues[2].toIntOrNull() ?: 0
                    // The viewer's own counter is the real album size.
                    if (total > 0) {
                        facebookPhotoExpected = total
                        facebookExpectedSource = "counter"
                    }
                    if (current == facebookViewerLastCount) {
                        facebookViewerStagnant++
                    } else {
                        facebookViewerStagnant = 0
                        facebookViewerLastCount = current
                    }
                }
            }
            Diagnostics.trace(
                "media",
                "viewer step=" + step +
                    " counter=" + facebookViewerLastCount + "/" + facebookPhotoExpected +
                    " url=" + shortUrlHash(url) +
                    " size=" + width + "x" + height
            )
            facebookViewerAdded = items.count { it.kind == "صورة" }
            if (url.isNotBlank()) {
                if (url == facebookViewerLastUrl) {
                    facebookViewerStagnant++
                } else {
                    facebookViewerLastUrl = url
                    facebookViewerStagnant = 0
                }
            }
            if (facebookExpectedSource.isBlank() && facebookPhotoExpected > 0) {
                facebookExpectedSource = "counter"
            }
            val reachedEnd = facebookPhotoExpected > 0 &&
                facebookViewerLastCount >= facebookPhotoExpected
            // No readable counter: keep walking until the same photo
            // repeats or the step budget runs out.
            val stuck = facebookViewerStagnant >= 2
            mainHandler.postDelayed({
                if (formatsLocked || reachedEnd || stuck || step >= 39 ||
                    (done && facebookViewerLastCount > 0)
                ) {
                    Diagnostics.trace(
                        "media",
                        "viewer end counter=" + facebookViewerLastCount +
                            "/" + facebookPhotoExpected +
                            " got=" + facebookViewerAdded
                    )
                    facebookViewerSweep = false
                    if (facebookViewerAdded == 0) enableDomPhotoFallback()
                } else {
                    stepFacebookPhotoViewer(step + 1)
                }
            }, 800L)
        }
    }

    fun startFacebookPhotoViewerSweep() {
        if (!facebookPhotoPage) return
        if (!facebookRealPost) {
            Diagnostics.trace("media", "fb-viewer skip reason=shell")
            return
        }
        if (facebookViewerSweep) {
            Diagnostics.trace("media", "fb-viewer skip reason=running")
            return
        }
        val view = webView ?: run {
            Diagnostics.trace("media", "fb-viewer skip reason=no-webview")
            return
        }
        facebookViewerLastCount = 0
        facebookViewerStagnant = 0
        facebookViewerLastUrl = ""
        facebookViewerAdded = 0
        Diagnostics.trace("media", "viewer start")
        // Never leave the guard stuck: if the page navigates and the
        // callback never lands, this clears it and says so.
        mainHandler.postDelayed({
            if (facebookViewerSweep) {
                Diagnostics.trace("media", "fb-viewer timeout")
                facebookViewerSweep = false
                enableDomPhotoFallback()
            }
        }, 45_000L)
        view.evaluateJavascript(FACEBOOK_VIEWER_OPEN_SCRIPT) { raw ->
            facebookViewerSweep = true
            val opened = raw?.contains("opened") == true
            val count = Regex("""opened:(\d+)""").find(raw.orEmpty())
                ?.groupValues?.get(1)?.toIntOrNull() ?: 0
            // The "+N" tile means N more beyond the visible grid.
            if (count > 0 && facebookPhotoExpected <= 0) {
                facebookPhotoExpected = count + 4
            }
            Diagnostics.trace(
                "media",
                "viewer open " + (if (opened) "ok" else "fail") +
                    " reason=" + (if (opened) "plus=" + count else raw.orEmpty().take(40))
            )
            if (!opened) {
                // No viewer on this page: the filtered DOM path takes over.
                mainHandler.postDelayed({ enableDomPhotoFallback() }, 300L)
            } else {
                mainHandler.postDelayed({ captureFacebookViewerDom() }, 1200L)
            }
            mainHandler.postDelayed({
                if (!opened || formatsLocked) {
                    facebookViewerSweep = false
                    return@postDelayed
                }
                stepFacebookPhotoViewer(0)
            }, 1400L)
        }
    }

    /**
     * The post's own JSON first: all_subattachments.count is the real
     * number of photos and its nodes carry the original image URIs in
     * order. The DOM grid is only a fallback after this.
     */
    fun pollFacebookJsonPhotos(attempt: Int) {
        // The post JSON is the only source of full-size URIs, so give it
        // a real window (8 polls ~= 6.4s) before falling back.
        if (attempt >= 8 || formatsLocked) {
            Diagnostics.trace("media", "fb-json status=fail reason=quick-give-up")
            startFacebookPhotoViewerSweep()
            return
        }
        val view = webView ?: run {
            startFacebookPhotoViewerSweep()
            return
        }
        view.evaluateJavascript(FACEBOOK_JSON_POLL_SCRIPT) { raw ->
            val text = runCatching {
                org.json.JSONTokener(raw.orEmpty()).nextValue() as? String
            }.getOrNull().orEmpty()
            val obj = runCatching { org.json.JSONObject(text) }.getOrNull()
            val status = obj?.optString("status", "") ?: ""
            if (attempt == 0 || status != "running") {
                Diagnostics.trace(
                    "media",
                    "fb-json poll=" + attempt + " status=" +
                        status.ifBlank { "unparsed" } +
                        " raw=" + raw.orEmpty().take(60)
                )
            }
            if (status == "running" || status == "none") {
                mainHandler.postDelayed({ pollFacebookJsonPhotos(attempt + 1) }, 800L)
                return@evaluateJavascript
            }
            var added = 0
            var rejected = 0
            val total = obj?.optInt("count", 0) ?: 0
            // all_subattachments.count is the only real total.
            if (total > 0) {
                facebookPhotoExpected = total
                facebookExpectedSource = "json"
            }
            val uris = obj?.optJSONArray("uris")
            val seenIds = mutableSetOf<String>()
            if (uris != null) {
                for (i in 0 until uris.length()) {
                    val rawUrl = uris.optString(i, "")
                    val idx = i + 1
                    if (rawUrl.isBlank()) {
                        rejected++
                        Diagnostics.trace("media", "fb-json idx=" + idx + " accepted=0 reason=bad-url")
                        continue
                    }
                    // These URIs come from the post's own JSON, so the
                    // page-chrome filters do not apply: only the scheme
                    // and the CDN host are checked.
                    val url = rawUrl.replace("&amp;", "&").trim()
                    if (!url.startsWith("https://", true) ||
                        !(url.contains("fbcdn.net") || url.contains("cdninstagram.com"))
                    ) {
                        rejected++
                        Diagnostics.trace(
                            "media",
                            "fb-json idx=" + idx + " url=" + shortUrlHash(url) +
                                " accepted=0 reason=filter"
                        )
                        continue
                    }
                    val id = runCatching { postPhotoId(url) }.getOrNull().orEmpty()
                    if (id.isNotBlank() && !seenIds.add(id)) {
                        rejected++
                        Diagnostics.trace(
                            "media",
                            "fb-json idx=" + idx + " url=" + shortUrlHash(url) +
                                " accepted=0 reason=dedupe"
                        )
                        continue
                    }
                    val ext = url.substringBefore('?').substringAfterLast('.', "jpg")
                        .lowercase(Locale.US).take(4)
                    val media = DetectedMedia(
                        url = url,
                        title = decodeHtmlEntities(pageTitle),
                        quality = "أصلي",
                        format = ext.uppercase(Locale.US),
                        kind = "صورة",
                        source = "facebook-post",
                        dedupeKey = "photo:" + id
                    )
                    addMedia(media)
                    added++
                    Diagnostics.trace(
                        "media",
                        "fb-json idx=" + idx + " url=" + shortUrlHash(url) +
                            " accepted=1 reason=ok"
                    )
                    if (total > 0 && added >= total) break
                }
            }
            Diagnostics.trace(
                "media",
                "fb-json status=" + status + " count=" + total +
                    " added=" + added + " rejected=" + rejected
            )
            if (added > 0) {
                // The post JSON won: DOM images (comments, suggestions,
                // page chrome) must not add a single extra photo.
                facebookJsonAuthoritative = true
                photoFrozen = true
            }
            // Anything the JSON did not cover still gets the viewer sweep.
            if (added < total || added == 0) startFacebookPhotoViewerSweep()
        }
    }

    fun startFacebookJsonPhotoFetch() {
        if (!facebookPhotoPage || facebookJsonPhotosTried) return
        val view = webView ?: return
        facebookJsonPhotosTried = true
        Diagnostics.trace("media", "fb-json start url=" + shortUrlHash(pageUrl.orEmpty()))
        view.evaluateJavascript(FACEBOOK_JSON_PHOTOS_SCRIPT) { raw ->
            Diagnostics.trace("media", "fb-json bridge=" + raw.orEmpty().take(40))
            if (raw?.contains("started") != true) {
                Diagnostics.trace("media", "fb-json status=fail reason=bridge")
                startFacebookPhotoViewerSweep()
                return@evaluateJavascript
            }
            pollFacebookJsonPhotos(0)
        }
    }

    /** Starts the grid sweep, the viewer and the filtered DOM path. */
    /**
     * Walks the post one scroll step at a time and re-reads the preload
     * links and images after each step: Facebook lazy-loads the rest of
     * the album, so one read only ever sees the first few.
     */
    /**
     * vc72: read the post container for its video ids and for a
     * progressive MP4 (audio inside the file). Runs once per sweep.
     */
    // vc82: four probes, then the album page when the post page only
    // ships the first few nodes (count=14 but nodes=5).
    fun tryDesktopPostJson() {
        if (desktopJsonTried) return
        desktopJsonTried = true
        val share = facebookSweepUrl.ifBlank { pageUrl.orEmpty() }
        if (share.isBlank()) return
        Thread {
            val live = runCatching { webView?.url }.getOrNull().orEmpty()
            val targets = linkedSetOf(share)
            if (live.isNotBlank() && live != share) targets.add(live)
            val urlId = facebookPostIdFromUrl(share)
            var best: FbJsonResult? = null
            var previewed = false
            targets.forEach { target ->
                listOf(false, true).forEach { withCookies ->
                    if (best != null) return@forEach
                    val cookies = if (withCookies) runCatching {
                        android.webkit.CookieManager.getInstance()
                            .getCookie(target).orEmpty()
                    }.getOrNull().orEmpty() else ""
                    val r = fbFetchJson(target, cookies, urlId)
                    val matches = r.postId.isNotBlank() &&
                        (urlId.isBlank() || r.postId == urlId)
                    Diagnostics.trace(
                        "media",
                        "fb-probe case=" + (if (target == share) "share" else "permalink") +
                            (if (withCookies) "+cookies" else "-nocookies") +
                            " status=" + r.code +
                            " bytes=" + r.bytes +
                            " scripts=" + r.scripts +
                            " post=" + r.postId.ifBlank { "-" } +
                            " urlid=" + urlId.ifBlank { "-" } +
                            " match=" + (if (matches) 1 else 0) +
                            " count=" + r.total +
                            " nodes=" + r.photos.size +
                            " vids=" + r.videos.size +
                            " path=" + r.path.ifBlank { "-" } +
                            " keys=" + r.keys
                    )
                    if (matches && (r.photos.isNotEmpty() || r.videos.isNotEmpty())) {
                        best = r
                    } else if (!previewed && r.code == 200 && r.bytes > 0) {
                        previewed = true
                    }
                }
            }
            var chosen = best
            // vc82: the album page is the primary source for the whole
            // set: the post page truncates all_subattachments.
            val albumPostId = (chosen?.postId.orEmpty()).ifBlank { urlId }
            if (albumPostId.isNotBlank()) {
                val album = fbFetchAlbum(albumPostId)
                if (album.isNotEmpty()) {
                    val base = chosen
                    chosen = FbJsonResult(
                        albumPostId,
                        maxOf(base?.total ?: 0, album.size),
                        mergeFacebookPhotoEntries(base?.photos ?: emptyList(), album),
                        base?.path.orEmpty(),
                        base?.keys.orEmpty(),
                        base?.code ?: 0,
                        base?.bytes ?: 0,
                        base?.scripts ?: 0,
                        base?.videos ?: emptyList(),
                        base?.videoIds ?: emptyList()
                    )
                }
            }
            val result = chosen
            if (result == null) {
                Diagnostics.trace("media", "fb-probe fail none-matched")
                return@Thread
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (result.postId.isNotBlank()) {
                    facebookPostPhotoIds = facebookPostPhotoIds + result.postId
                }
                var added = 0
                var reducedPhotos = 0
                result.photos.forEach { entry ->
                    val media = runCatching {
                        inferMedia(entry.url, "facebook-json", decodeHtmlEntities(pageTitle))
                    }.getOrNull() ?: return@forEach
                    if (media.kind != "صورة") return@forEach
                    val original = facebookPhotoIsOriginal(entry)
                    val qualityLabel = when {
                        original && entry.width > 0 && entry.height > 0 ->
                            "${entry.width}×${entry.height}"
                        original && entry.declaredWidth > 0 && entry.declaredHeight > 0 ->
                            "${entry.declaredWidth}×${entry.declaredHeight}"
                        !original -> "526px"
                        else -> media.quality
                    }
                    val noteLabel = if (!original) {
                        reducedPhotos++
                        tr("نسخة مصغّرة (مو الأصلية) — سجّل دخولك بفيسبوك للنسخة الأصلية")
                    } else {
                        tr("الدقة الأصلية")
                    }
                    addMedia(media.copy(quality = qualityLabel, note = noteLabel))
                    added++
                }
                if (reducedPhotos > 0) {
                    val msg = "فيسبوك رجّع $reducedPhotos صورة بدقة مصغّرة (~526px) مو الأصلية. سجّل دخولك بحساب فيسبوك داخل متصفح التطبيق حتى نجيب الدقة الأصلية."
                    if (notices.none { it.contains("بدقة مصغّرة") }) {
                        notices = notices + msg
                    }
                }
                var videosAdded = 0
                if (result.videoIds.isNotEmpty()) {
                    facebookPostVideoIds = facebookPostVideoIds + result.videoIds
                }
                result.videos.forEach { track ->
                    val media = runCatching {
                        inferMedia(track.url, "facebook-json-video", decodeHtmlEntities(pageTitle))
                    }.getOrNull() ?: return@forEach
                    if (media.kind == "صورة") return@forEach
                    val noteLabel = if (track.audioUrl.isNotBlank()) {
                        tr("فيديو + صوت") + " — دمج تلقائي"
                    } else ""
                    addMedia(
                        media.copy(
                            kind = "فيديو",
                            format = if (media.format.isBlank()) "MP4" else media.format,
                            quality = track.quality.ifBlank { media.quality },
                            note = noteLabel,
                            companionAudioUrl = track.audioUrl
                        )
                    )
                    videosAdded++
                }
                // vc84: the JSON path found the post, so the earlier
                // "could not identify the post" line is no longer true.
                if (added > 0 || videosAdded > 0) {
                    notices = notices.filterNot { it.contains("ما قدرت أحدد المنشور") }
                    facebookScopeNotice = false
                }
                Diagnostics.trace(
                    "media",
                    "fb-json added=" + added +
                        " total=" + items.count { it.kind == "صورة" } +
                        " expected=" + result.total +
                        " videos=" + videosAdded +
                        " vids=" + result.videoIds.size
                )
            }
        }.start()
    }

    fun collectFacebookPostVideos() {
        if (!facebookPhotoPage) return
        val view = webView ?: return
        val liveUrl = runCatching { webView?.url }.getOrNull().orEmpty()
        val postId = facebookPostIdFromUrl(
            liveUrl.ifBlank { facebookSweepUrl.ifBlank { pageUrl.orEmpty() } }
        )
        view.evaluateJavascript(facebookPostVideoScript(postId)) { raw ->
            val text = runCatching {
                org.json.JSONTokener(raw.orEmpty()).nextValue() as? String
            }.getOrNull().orEmpty()
            val obj = runCatching { org.json.JSONObject(text) }.getOrNull() ?: return@evaluateJavascript
            val ids = obj.optJSONArray("ids")
            val found = mutableSetOf<String>()
            if (ids != null) {
                for (i in 0 until ids.length()) {
                    val v = ids.optString(i, "")
                    if (v.isNotBlank()) found.add(v)
                }
            }
            facebookPostVideoIds = facebookPostVideoIds + found
            facebookPostVideoScope = obj.optString("scope", "").orEmpty()
            var added = 0
            var unbound = 0
            val prog = obj.optJSONArray("prog")
            if (prog != null) {
                for (i in 0 until prog.length()) {
                    val row = prog.optJSONObject(i) ?: continue
                    val url = row.optString("url", "")
                    if (url.isBlank()) continue
                    val rowId = row.optString("id", "").orEmpty()
                    // vc84: a URL with no video id, or one the post does
                    // not name, is not this post's video.
                    // vc85: a <video> element inside the scoped
                    // container is that post's player by construction;
                    // the id rule stays for URLs taken from page text.
                    val isDomRow = row.optInt("dom", 0) == 1
                    // vc97: Facebook no longer always gives a video id.
                    // A real fbcdn media link is the post's video whether
                    // or not the node names one; rejecting it is what made
                    // the sheet find nothing at all.
                    val isCdn = url.contains("fbcdn", true) ||
                        url.contains("cdninstagram", true)
                    val mine = isDomRow || isCdn || (rowId.isNotBlank() &&
                        (facebookPostVideoIds.isEmpty() ||
                            rowId in facebookPostVideoIds))
                    if (!mine) {
                        unbound++
                        runCatching {
                            Diagnostics.trace(
                                "media",
                                "fb-reject url=" + shortUrlHash(url) +
                                    " reason=not-post vid=" + rowId.ifBlank { "-" }
                            )
                        }
                        Diagnostics.trace(
                            "media",
                            "fb-video rejected reason=no-video-id vid=" +
                                rowId.ifBlank { "-" } +
                                " known=" + facebookPostVideoIds.size +
                                " url=" + shortUrlHash(url)
                        )
                        continue
                    }
                    val media = runCatching {
                        inferMedia(url, "facebook-progressive", decodeHtmlEntities(pageTitle))
                    }.getOrNull() ?: continue
                    // vc92: 720p is DASH video only; the SD progressive
                    // link of the same node carries the audio.
                    val companion = row.optString("aud", "").orEmpty()
                    runCatching {
                        Diagnostics.trace(
                            "media",
                            "fb-audio found=" + (if (companion.isNotBlank()) 1 else 0) +
                                " src=" + (if (companion.isNotBlank()) "playable_url" else "-") +
                                " vid=" + rowId.ifBlank { "-" }
                        )
                    }
                    if (media.kind == "صورة") continue
                    addMedia(
                        // vc84: a progressive MP4 is not labelled as
                        // carrying audio until the file itself says so.
                        media.copy(
                            kind = "فيديو",
                            format = if (media.format.isBlank()) "MP4" else media.format,
                            companionAudioUrl = companion
                        )
                    )
                    added++
                }
            }
            val stats = obj.optJSONObject("stats")
            Diagnostics.trace(
                "media",
                "fb-video-scan scope=" + facebookPostVideoScope.ifBlank { "-" } +
                    " id=" + postId.ifBlank { "-" } +
                    " ids=" + facebookPostVideoIds.size +
                    " prog=" + added +
                    " unbound=" + unbound +
                    " scripts=" + (stats?.optInt("scripts", 0) ?: 0) +
                    " json=" + (stats?.optInt("json", 0) ?: 0) +
                    " og=" + (stats?.optInt("og", 0) ?: 0) +
                    " hd=" + (stats?.optInt("hd", 0) ?: 0) +
                    " sd=" + (stats?.optInt("sd", 0) ?: 0) +
                    " play=" + (stats?.optInt("play", 0) ?: 0) +
                    " dash=" + (stats?.optInt("dash", 0) ?: 0) +
                    " videos=" + (stats?.optInt("videos", 0) ?: 0) +
                    " loggedIn=" + (stats?.optInt("loggedIn", 0) ?: 0) +
                    " articles=" + (stats?.optInt("articles", 0) ?: 0) +
                    " pagelets=" + (stats?.optInt("pagelets", 0) ?: 0) +
                    " permalinks=" + (stats?.optInt("permalinks", 0) ?: 0) +
                    " fbid=" + (stats?.optInt("fbid", 0) ?: 0) +
                    " dataft=" + (stats?.optInt("dataft", 0) ?: 0) +
                    " posinset=" + (stats?.optInt("posinset", 0) ?: 0) +
                    " mcomp=" + (stats?.optInt("mcomp", 0) ?: 0) +
                    " inv=" + obj.optString("inv", "").take(400) +
                    " url=" + shortUrlHash(liveUrl)
            )
            // vc78: no container means no scoped media at all. Say it
            // instead of showing whatever the page happened to carry.
            // vc82: the post JSON is the photo source whether or not the
            // DOM resolved a container, so it always gets one attempt.
            if (facebookPhotoPage) tryDesktopPostJson()
            if (found.isEmpty() && facebookPostPhotoIds.isEmpty() &&
                facebookPostVideoScope != "article" &&
                facebookPostVideoScope != "mcomponent" &&
                !isFacebookSingleVideoUrl(liveUrl) &&
                !facebookScopeNotice
            ) {
                facebookScopeNotice = true
                notices = notices + "ما قدرت أحدد المنشور على هالصفحة، فما عرضت صور أو فيديو من غير منشورك."
            }
        }
    }

    fun collectFacebookPreloadPhotos(step: Int, lastFound: Int, stable: Int) {
        if (formatsLocked) return
        val view = webView ?: run {
            Diagnostics.trace("media", "fb-preload skip reason=no-webview")
            return
        }
        // vc69: the address that matters is the one the WebView is on
        // after the /share/ redirect; the shell URL has no post id.
        val liveUrl = runCatching { webView?.url }.getOrNull().orEmpty()
        val postId = facebookPostIdFromUrl(
            liveUrl.ifBlank { facebookSweepUrl.ifBlank { pageUrl.orEmpty() } }
        )
        view.evaluateJavascript(facebookPreloadPhotosScript(postId)) { raw ->
            val text = runCatching {
                org.json.JSONTokener(raw.orEmpty()).nextValue() as? String
            }.getOrNull().orEmpty()
            val obj = runCatching { org.json.JSONObject(text) }.getOrNull()
            val urls = obj?.optJSONArray("urls")
            val scope = obj?.optString("scope", "").orEmpty()
            val roots = obj?.optInt("roots", 0) ?: 0
            val resolvedId = obj?.optString("id", "").orEmpty()
            var added = 0
            val idsHere = mutableSetOf<String>()
            if (urls != null) {
                for (i in 0 until urls.length()) {
                    val u = urls.optString(i, "")
                    if (u.isBlank()) continue
                    val media = runCatching {
                        inferMedia(u, "facebook-preload", decodeHtmlEntities(pageTitle))
                    }.getOrNull() ?: continue
                    if (media.kind != "صورة") continue
                    runCatching { postPhotoId(u) }
                        .getOrNull()?.takeIf { it.isNotBlank() }
                        ?.let { idsHere.add(it) }
                    addMedia(media)
                    added++
                }
            }
            val linkedIds = obj?.optJSONArray("ids")
            if (linkedIds != null) {
                for (i in 0 until linkedIds.length()) {
                    val v = linkedIds.optString(i, "")
                    if (v.isNotBlank()) idsHere.add(v)
                }
            }
            if (idsHere.isNotEmpty()) {
                facebookPostPhotoIds = facebookPostPhotoIds + idsHere
            }
            val found = items.count { it.kind == "صورة" }
            Diagnostics.trace(
                "media",
                "fb-preload step=" + step + " found=" + found + " new=" + added +
                    " scope=" + scope.ifBlank { "-" } + " roots=" + roots +
                    " id=" + resolvedId.ifBlank { "-" } +
                    " ids=" + facebookPostPhotoIds.size
            )
            val reached = facebookPhotoExpected > 0 && found >= facebookPhotoExpected
            val nextStable = if (found == lastFound) stable + 1 else 0
            if (reached || nextStable >= 3 || step >= 10) {
                Diagnostics.trace(
                    "media",
                    "fb-preload end found=" + found +
                        " expected=" + facebookPhotoExpected
                )
                if (found > 0) photoFrozen = true
                return@evaluateJavascript
            }
            mainHandler.postDelayed({
                collectFacebookPreloadPhotos(step + 1, found, nextStable)
            }, 900L)
        }
    }

    fun beginFacebookSweep(finishedUrl: String?) {
        facebookRealPost = true
        val finished = finishedUrl.orEmpty().lowercase(Locale.US)
        if (finished.contains("/login") || finished.contains("/checkpoint/")) {
            Diagnostics.trace("media", "fb-sweep skip reason=login-wall")
            return
        }
        val host = runCatching {
            URL(finishedUrl ?: "").host.orEmpty().lowercase(Locale.US)
        }.getOrDefault("")
        if (host != "facebook.com" && !host.endsWith(".facebook.com")) {
            Diagnostics.trace("media", "fb-sweep skip reason=host " + host.take(40))
            return
        }
        facebookPhotoSweepStarted = true
        facebookPhotoSweepInProgress = true
        // Order: GraphQL bridge -> viewer -> filtered DOM as the last
        // resort (see enableDomPhotoFallback).
        val gen = extractionGeneration
        // 1) Hook in-page fetch/XHR and scan live <script> tags for all_subattachments.
        webView?.evaluateJavascript(FACEBOOK_NET_HOOK_SCRIPT) { raw ->
            Diagnostics.trace("media", "fb-hook=" + raw.orEmpty().take(40))
        }
        // 1b) vc72: the post's own video ids and any progressive MP4.
        collectFacebookPostVideos()
        // 2) Diagnostic DOM dump + bounded scroll sweep (also triggers lazy GraphQL loads).
        captureFacebookPostDom()
        captureFacebookNetwork(pageUrl.orEmpty())
        collectFacebookPreloadPhotos(0, -1, 0)
        continueFacebookPhotoSweep(0)
        // 3) Re-wired fallback chain: if the live hook/scripts have not
        //    supplied the full album after 2.2s, run JSON fetch -> photo
        //    viewer sweep -> filtered DOM fallback so the count never dies at 0.
        mainHandler.postDelayed({
            if (formatsLocked || gen != extractionGeneration) return@postDelayed
            val currentPhotos = items.count { it.kind == "صورة" }
            if (!facebookJsonAuthoritative) {
                startFacebookJsonPhotoFetch()
            } else if (facebookPhotoExpected > 0 && currentPhotos < facebookPhotoExpected) {
                startFacebookPhotoViewerSweep()
            }
        }, 2200L)
    }

    fun startFacebookPhotoSweep(finishedUrl: String?) {
        if (!facebookPhotoPage) return
        // A different finished URL means a fresh post: clear every lock
        // left by the previous one before deciding to skip.
        val key = finishedUrl.orEmpty().substringBefore('?')
        if (key.isNotBlank() && key != facebookSweepUrl) {
            facebookSweepUrl = key
            facebookPhotoSweepStarted = false
            facebookPhotoSweepInProgress = false
            photoFrozen = false
            facebookViewerSweep = false
            facebookViewerFallback = false
            facebookViewerAdded = 0
            facebookViewerLastCount = 0
            facebookViewerStagnant = 0
            facebookPhotoExpected = 0
            facebookJsonAuthoritative = false
            facebookPostPhotoIds = emptySet()
            facebookPostVideoIds = emptySet()
            facebookPostVideoScope = ""
            facebookExpectedSource = ""
            facebookRealPost = false
            Diagnostics.trace("media", "fb-sweep reset url=" + shortUrlHash(key))
        }
        if (facebookPhotoSweepStarted) {
            Diagnostics.trace("media", "fb-sweep skip reason=already-started")
            return
        }
        val finished = finishedUrl.orEmpty().lowercase(Locale.US)
        // A permalink is a post page outright; anything else (a
        // /share/ redirect shell) must prove itself with its DOM first.
        val permalink = finished.contains("/posts/") ||
            finished.contains("story_fbid=") || finished.contains("fbid=") ||
            finished.contains("/permalink/") || finished.contains("/photo/")
        if (!permalink) {
            val probeView = webView
            if (probeView == null) {
                Diagnostics.trace("media", "fb-sweep skip reason=shell no-webview")
                return
            }
            probeView.evaluateJavascript(FACEBOOK_POST_PROBE_SCRIPT) { raw ->
                val probe = runCatching {
                    val t = org.json.JSONTokener(raw.orEmpty()).nextValue() as? String
                    org.json.JSONObject(t.orEmpty())
                }.getOrNull()
                val real = probe?.optInt("real", 0) ?: 0
                Diagnostics.trace(
                    "media",
                    "fb-sweep probe real=" + real +
                        " chrome=" + (probe?.optInt("chrome", 0) ?: 0) +
                        " article=" + (if (probe?.optBoolean("article", false) == true) 1 else 0)
                )
                if (real < 6) {
                    Diagnostics.trace("media", "fb-sweep skip reason=shell")
                    return@evaluateJavascript
                }
                mainHandler.post { beginFacebookSweep(finishedUrl) }
            }
            return
        }
        beginFacebookSweep(finishedUrl)
    }

    fun handleFacebookGraphqlPayload(raw: String) {
        if (!facebookPhotoPage || formatsLocked) return
        val parsed = extractFacebookSubattachments(raw)
        Diagnostics.trace(
            "media",
            "fb-bridge bytes=" + raw.length +
                " count=" + parsed.count +
                " uris=" + parsed.uris.size
        )
        if (parsed.uris.isEmpty()) return
        if (parsed.count > facebookPhotoExpected) {
            facebookPhotoExpected = parsed.count
        }
        var added = 0
        var skipped = 0
        val seen = mutableSetOf<String>()
        parsed.uris.forEach { url ->
            // Only a /v/t39.30808-6/ path is a post photo; profile
            // pictures and page chrome never are.
            if (!isFacebookPostPhoto(url)) {
                skipped++
                return@forEach
            }
            val id = runCatching { facebookPhotoKey(url) }.getOrDefault("")
            if (id.isNotBlank() && !seen.add(id)) {
                skipped++
                return@forEach
            }
            val ext = url.substringBefore('?').substringAfterLast('.', "jpg")
                .lowercase(Locale.US).take(4)
            val media = DetectedMedia(
                url = url,
                title = decodeHtmlEntities(pageTitle),
                quality = "أصلي",
                format = ext.uppercase(Locale.US),
                kind = "صورة",
                source = "facebook-post",
                dedupeKey = if (id.isNotBlank()) "photo:$id" else ""
            )
            addMedia(media)
            added++
        }
        // Lock the DOM out only when the bridge has the whole album; a
        // partial answer keeps the viewer and the filtered DOM open, so
        // we collect more and filter rather than come up short.
        val complete = facebookPhotoExpected > 0 &&
            added >= facebookPhotoExpected
        if (complete) {
            facebookJsonAuthoritative = true
        }
        Diagnostics.trace(
            "media",
            "fb-bridge lock=" + (if (complete) 1 else 0) +
                " added=" + added + " of=" + facebookPhotoExpected +
                " skipped=" + skipped
        )
        if (added > 0) {
            val totalPhotos = items.count { it.kind == "صورة" }
            Diagnostics.trace(
                "media",
                "fb-bridge added=" + added +
                    " total=" + totalPhotos +
                    " expected=" + facebookPhotoExpected
            )
            if (facebookPhotoExpected > 0 && totalPhotos >= facebookPhotoExpected) {
                facebookPhotoSweepInProgress = false
                photoFrozen = true
            }
        }
    }

    // YouTube share (1.0.22): Jaafar's proxy formats FIRST, then the
    // on-device Innertube ladder; no hidden-WebView or watch-page
    // formats unless both fail (PO-token bound, HTTP 403 in the
    // downloader while the in-app browser plays fine). Returns via
    // callback so the caller falls back only on real failure — the
    // old 6s race let watch-page formats lock the sheet before a
    // slow proxy/Innertube answer landed.
    /**
     * vc106: read what the player itself knows — the playerResponse, the
     * visitorData and the per-video poToken — and hand it to the service.
     * The player is already signed in and already playing, so this is the
     * one view that is guaranteed to carry usable data.
     */
    fun captureYouTubePlayer(videoId: String) {
        val view = webView ?: return
        val js = "(function(){try{" +
            "var pr=window.ytInitialPlayerResponse||null;" +
            "if(!pr&&window.ytplayer&&ytplayer.config)pr=ytplayer.config.args.raw_player_response||null;" +
            "var vd='';try{vd=ytcfg.get('VISITOR_DATA')||''}catch(e){}" +
            "if(!vd&&pr&&pr.responseContext)vd=pr.responseContext.visitorData||'';" +
            "var pt='';try{var af=(pr&&pr.streamingData&&pr.streamingData.adaptiveFormats)||[];" +
            "for(var i=0;i<af.length;i++){if(af[i]&&af[i].poToken){pt=af[i].poToken;break}}}catch(e){}" +
            "try{if(!pt){var pc=ytcfg.get('WEB_PLAYER_CONTEXT_CONFIGS')||{};" +
            "for(var k in pc){var w=pc[k]&&pc[k].webPlayerConfig;if(w&&w.webPoToken){pt=w.webPoToken;break}}}}catch(e){}" +
            "try{if(!pt&&pr&&pr.serviceIntegrityDimensions)pt=pr.serviceIntegrityDimensions.poToken||''}catch(e){}" +
            "return JSON.stringify({pr:pr?JSON.stringify(pr):'',vd:vd,pt:pt});" +
            "}catch(e){return ''}})()"
        runCatching {
            view.evaluateJavascript(js) { raw ->
                runCatching {
                    val text = parseJsString(raw).orEmpty()
                    if (text.isBlank()) return@evaluateJavascript
                    val obj = org.json.JSONObject(text)
                    putYouTubePlayerCapture(
                        videoId,
                        obj.optString("pr", ""),
                        obj.optString("vd", ""),
                        obj.optString("pt", "")
                    )
                }
            }
        }
    }

    fun fetchYouTubeShareFormats(onDone: (Boolean) -> Unit) {
        val videoId = pageUrl?.let { youTubeVideoId(it) }
        if (videoId == null) { onDone(false); return }
        captureYouTubePlayer(videoId)
        Thread {
            val result = runCatching { fetchYouTubeFormats(videoId) }
                .getOrNull()
            mainHandler.post {
                if (result == null) {
                    // vc105: YouTube asked for a session; say it plainly
                    // instead of leaving the sheet on a vague message.
                    if (youTubeNeedsSignIn(videoId)) {
                        val msg = tr("يوتيوب طلب تسجيل دخول لهالفيديو — ما قدرنا نجيبو")
                        notices = (notices + msg).distinct()
                    } else {
                        val reason = youTubeBlockedReason(videoId)
                        if (reason.isNotBlank()) {
                            val msg = if (reason == "decipher") {
                                tr("يوتيوب رجّع روابط مشفّرة لهالفيديو — ما قدرنا نجيبو")
                            } else {
                                tr("يوتيوب ما عرض روابط لهالفيديو — ما قدرنا نجيبو")
                            }
                            notices = (notices + msg).distinct()
                        }
                    }
                    onDone(false)
                    return@post
                }
                if (formatsLocked) {
                    onDone(true)
                    return@post
                }
                acceptTitle(result.first)
                result.second.forEach { addMedia(it) }
                onDone(items.any { it.downloadable })
            }
        }.start()
    }

    // A direct file link needs no extraction at all.
    LaunchedEffect(pageUrl) {
        if (directFile && pageUrl != null) {
            inferMedia(pageUrl, "share")?.let { addMedia(it) }
        }
    }
    // Keep rescanning while the sheet is up: players expose the real
    // stream only after playback starts, and TikTok/Instagram HTML
    // routes answer slowly on a weak connection. Staged HTML rounds
    // at start, ~12s and ~27s; give up after ~48s with the
    // «افتح بالمتصفح» fallback instead of spinning forever.
    LaunchedEffect(pageUrl, retryKey) {
        if (directFile || pageUrl.isNullOrBlank()) return@LaunchedEffect
        if (formatsLocked) return@LaunchedEffect
        failed = false
        var youTubeFailed = false
        if (youTubeVideoId(pageUrl) != null) {
            // Proxy first, Innertube fallback inside the same call;
            // HTML/watch-page extraction starts only if both failed.
            fetchYouTubeShareFormats { ok ->
                if (!ok) {
                    youTubeFailed = true
                    if (!formatsLocked &&
                        items.none { it.downloadable }) fetchHtmlFormats()
                }
            }
        } else {
            // vc131: the ladder waits for the page now (onPageFinished
            // starts it). This only covers a sheet opened on a page that
            // is already loaded, e.g. after «إعادة محاولة الاستخراج».
            mainHandler.postDelayed({
                if (!formatsLocked && items.none { it.downloadable }) fetchHtmlFormats()
            }, 1500L)
        }
        repeat(16) { round ->
            kotlinx.coroutines.delay(3000)
            if (formatsLocked) return@LaunchedEffect
            // YouTube: never let the timed HTML rounds race a slow
            // proxy/Innertube answer and lock watch-page formats.
            if ((round == 3 || round == 8) &&
                (youTubeVideoId(pageUrl) == null || youTubeFailed)
            ) fetchHtmlFormats()
            scan()
        }
        if (!formatsLocked && items.none { it.downloadable }) {
            // vc131 (Jaafar, 2026-12-29): one last automatic attempt now
            // that the page and its cookies exist, instead of asking the
            // user to tap «إعادة محاولة الاستخراج» for a second try that
            // would have worked.
            fetchHtmlFormats()
            kotlinx.coroutines.delay(4000)
        }
        if (!formatsLocked && items.none { it.downloadable }) failed = true
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
    }

    val downloadable = cleanShareFormats(
        items.filter { it.downloadable && it.kind != "صورة" }, sizes,
        dedupeMetaVideoByQuality = pageUrl?.let { url ->
            instagramShortcode(url)?.first?.let { it != "p" } == true
        } == true
    ) + items.filter { it.downloadable && it.kind == "صورة" }
    val audioFiles = downloadable.filter { it.kind == "صوت" }
        .sortedByDescending { sizes[it.key] ?: it.sizeBytes }
    val isYouTubeShare = pageUrl?.let { youTubeVideoId(it) } != null
    val videoFiles = downloadable.filter {
            it.kind != "صوت" && it.kind != "ملف" && it.kind != "صورة" &&
            // v8: never offer a silent YouTube video row.
            !(isYouTubeShare && it.isVideoOnlyFormat())
        }
        .sortedWith(
            // YouTube: muxed audio+video always before silent
            // video-only, whatever the quality; other platforms keep
            // clean-before-watermarked then quality.
            compareBy<DetectedMedia> {
                if (isYouTubeShare && it.isVideoOnlyFormat()) 1 else 0
            }
                .thenBy { it.note.contains("بعلامة مائية") }
                .thenByDescending { it.qualityRank() }
                .thenByDescending { sizes[it.key] ?: it.sizeBytes }
        )
    // vc67: if one rendition of this post's video lands a few hundred
    // bytes (a CDN byte window, an error stub), the engine retries the
    // next row listed here instead of failing the tap. YouTube has its
    // own refresh ladder, so its formats are never swapped this way.
    pageUrl?.let { page ->
        if (videoFiles.size > 1 && youTubeVideoId(page) == null) {
            Engine.registerVideoAlternates(page, videoFiles.map { it.url })
        }
    }
    val otherFiles = downloadable.filter { it.kind == "ملف" }
    val rawImageFiles = downloadable.filter { it.kind == "صورة" }
    // A photo batch that also lists the page's own chrome (1-2 KB PNG
    // logo, badges, icons) must not offer those as post photos. Apply
    // the same hard 20KB floor to every known image, including a
    // single-image post; unknown sizes remain eligible until probed.
    fun knownImageSize(media: DetectedMedia): Long =
        sizes[media.key] ?: media.sizeBytes
    // A HEAD probe that answers 1..1023 bytes is an error page or a
    // stub, not a real photo size: treat it as unknown so the photo
    // stays eligible and is decided after the real download starts.
    fun effectiveImageSize(media: DetectedMedia): Long {
        val raw = knownImageSize(media)
        return if (raw in 1L..1023L) -1L else raw
    }
    // Unknown size is never a rejection reason: only a KNOWN size
    // under the 20KB floor drops a photo.
    // A Facebook post photo is decided by its CDN path, not by the
    // preview size Facebook serves: the renditions are 3-16KB and the
    // real image is only known after the download. The 20KB floor stays
    // for everything else (icons, chrome, other sites).
    val imageFiles = rawImageFiles.filter {
        if (isFacebookPostPhoto(it.url) || it.source == "facebook-json") {
            return@filter true
        }
        val known = effectiveImageSize(it)
        known <= 0L || known >= 20_000L
    }
    // Probe every still-unknown post photo so the floor can judge it
    // on a real number instead of guessing.
    rawImageFiles.filter { effectiveImageSize(it) <= 0L }
        .forEach { runCatching { fetchSize(it) } }
    // One line per batch so a bad set is visible in the log: which
    // photos made it, and how many the size floor rejected.
    val photoLogKey = imageFiles.size.toString() + "/" + rawImageFiles.size
    if (photoLogKey != lastPhotoLog) {
        lastPhotoLog = photoLogKey
        imageFiles.forEachIndexed { index, media ->
            Diagnostics.trace(
                "media",
                "post-photo idx=" + (index + 1) +
                    " size=" + (effectiveImageSize(media) / 1024) + "KB" +
                    " unknown=" + (if (effectiveImageSize(media) <= 0L) 1 else 0) +
                    " url=" + shortUrlHash(media.url)
            )
        }
        val dropped = rawImageFiles.filterNot { it in imageFiles }
        Diagnostics.trace(
            "media",
            "rejected=" + dropped.size + " reason=size"
        )
        dropped.forEachIndexed { index, media ->
            Diagnostics.trace(
                "media",
                "rejected-photo idx=" + (index + 1) +
                    " size=" + (effectiveImageSize(media) / 1024) + "KB" +
                    " url=" + shortUrlHash(media.url)
            )
        }
    }
    val defaultMedia = videoFiles.firstOrNull {
        it.qualityRank() in 1..720 &&
            (!isYouTubeShare || !it.isVideoOnlyFormat())
    } ?: videoFiles.firstOrNull { it.qualityRank() in 1..720 }
        ?: videoFiles.firstOrNull()
        ?: audioFiles.firstOrNull()
        ?: imageFiles.firstOrNull()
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
        // vc84: state the real dimensions; a rendition is named as one.
        if (media.kind == "صورة") {
            val dims = fbRenditionSize(media.url)
            val label = if (dims != null) {
                tr("صورة (نسخة مصغّرة)") + " · " + dims.first + "×" + dims.second
            } else if (media.note.contains("نسخة مصغّرة") ||
                media.url.contains("stp=") || media.url.contains("p132x132")
            ) {
                tr("صورة (نسخة مصغّرة)")
            } else {
                ""
            }
            if (label.isNotBlank()) return label
        }
        val quality = media.quality.ifBlank {
            media.format.takeIf { it.isNotBlank() && !it.contains('/') && it.length <= 12 }
                ?: if (media.kind == "صوت") "M4A" else "MP4"
        }
        return when {
            media.kind == "صورة" -> tr("صورة (${media.format.ifBlank { "JPG" }})")
            media.kind == "صوت" ->
                if (quality.isBlank()) tr("صوت") else tr("صوت ($quality)")
            media.qualityRank() >= 720 -> tr("جودة عالية ($quality)")
            media.qualityRank() in 1..480 -> tr("سريع ($quality)")
            quality.isNotBlank() -> tr("فيديو ($quality)")
            else -> tr("فيديو (MP4)")
        }
    }

    @Composable
    fun FormatRow(media: DetectedMedia) {
        val size = sizes[media.key] ?: media.sizeBytes.takeIf { it > 0 }
        val isChosen = media.key == chosenKey
        // vc84: show what the row actually is: a photo gets its own
        // thumbnail (tap to enlarge), everything else keeps its icon.
        val isPhoto = media.kind == "صورة"
        var thumb by remember(media.key) { mutableStateOf<Bitmap?>(null) }
        if (isPhoto && thumb == null) {
            LaunchedEffect(media.key) {
                thumb = withContext(Dispatchers.IO) {
                    loadThumbBitmap(media.url, 96)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { selectedKey = media.key }
                .padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val bmp = thumb
            if (isPhoto && bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { previewMedia = media }
                )
            } else {
                Icon(
                    when {
                        media.kind == "صوت" -> Icons.Default.MusicNote
                        isPhoto -> Icons.Default.Movie
                        else -> Icons.Default.Movie
                    },
                    contentDescription = null,
                    tint = P.Text2,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    formatLabel(media),
                    color = P.Text1, fontSize = 15.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (media.note.isNotBlank()) {
                    Text(
                        tr(media.note), color = P.Text2, fontSize = 11.sp, maxLines = 1,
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
                    tr("تحويل صوت حقيقي بعد التنزيل"),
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
        if (!directFile && !pageUrl.isNullOrBlank() &&
            youTubeVideoId(pageUrl) == null
        ) {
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
                            WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        @Suppress("DEPRECATION")
                        settings.allowFileAccessFromFileURLs = false
                        @Suppress("DEPRECATION")
                        settings.allowUniversalAccessFromFileURLs = false
                        settings.safeBrowsingEnabled = true
                        settings.setSupportMultipleWindows(false)
                        settings.loadsImagesAutomatically = facebookPhotoPage
                        // Let the player start (muted below) so the real
                        // stream is captured without any visible browser.
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.userAgentString = mobileChromeUa(ctx)
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        if (facebookPhotoPage) {
                            addJavascriptInterface(
                                FacebookPhotoBridge { payload ->
                                    mainHandler.post { handleFacebookGraphqlPayload(payload) }
                                },
                                "__trismFbBridge"
                            )
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                // Login-wall titles never replace the
                                // real video title (or anything else).
                                acceptTitle(title)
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
                                if (scheme == "file" || scheme == "content") {
                                    return true
                                }
                                if (scheme.isNotEmpty() && scheme !in setOf(
                                        "http", "https", "data", "blob",
                                        "about", "javascript"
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
                                val scheme = request.url.scheme?.lowercase() ?: ""
                                if (scheme == "file" || scheme == "content") {
                                    return WebResourceResponse(
                                        "text/plain", "utf-8",
                                        java.io.ByteArrayInputStream(ByteArray(0))
                                    )
                                }
                                if (!formatsLocked && isMediaStreamUrl(url)) {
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
                                if (facebookPhotoPage && !formatsLocked) {
                                    view?.evaluateJavascript(FACEBOOK_NET_HOOK_SCRIPT, null)
                                }
                                // Redirect chain BEFORE any format was
                                // found: drop stale state and keep
                                // extracting. Once formats exist (locked
                                // or not) a later page — typically the
                                // login wall — must never clear them.
                                if (!formatsLocked &&
                                    items.none { it.downloadable } &&
                                    url != null && url != extractionPageUrl &&
                                    url.substringBefore('?') !=
                                    (extractionPageUrl ?: "").substringBefore('?')
                                ) {
                                    items = emptyList()
                                    notices = emptyList()
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                runCatching { CookieManager.getInstance().flush() }
                                if (formatsLocked) return
                                // Mute + play so capture sees the stream;
                                // nothing is visible or audible.
                                view?.evaluateJavascript(
                                    "(function(){document.querySelectorAll('video,audio')" +
                                        ".forEach(function(el){el.muted=true;el.volume=0;" +
                                        "var p=el.play&&el.play();if(p&&p.catch)p.catch(function(){});});})()",
                                    null
                                )
                                if (facebookPhotoPage && !formatsLocked) {
                                    view?.evaluateJavascript(FACEBOOK_NET_HOOK_SCRIPT, null)
                                }
                                scan()
                                startFacebookPhotoSweep(url)
                                // vc131 (Jaafar, 2026-12-29): the HTML ladder
                                // starts here, once the page and its cookies
                                // exist, and once more after the page settles.
                                // Starting it at composition made the first
                                // attempt fetch the logged-out shell page,
                                // which is why a second try used to work.
                                if (!formatsLocked && items.none { it.downloadable }) {
                                    fetchHtmlFormats()
                                    mainHandler.postDelayed({
                                        if (!formatsLocked &&
                                            items.none { it.downloadable }
                                        ) fetchHtmlFormats()
                                    }, 2000L)
                                }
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
                                    !formatsLocked &&
                                    items.none { it.downloadable }
                                ) {
                                    failed = true
                                }
                            }
                        }
                        loadUrl(extractionPageUrl ?: pageUrl)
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
                .background(P.Overlay)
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
                        tr("تنزيل"), color = P.Text1, fontSize = 19.sp,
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
                    contentDescription = tr("إغلاق"),
                    tint = P.Text2,
                    modifier = Modifier.size(26.dp)
                        .clip(CircleShape)
                        .clickable { onClose() }
                        .padding(2.dp)
                )
            }
            notices.forEach { notice ->
                Spacer(Modifier.height(4.dp))
                Text(tr(notice), color = P.Warning, fontSize = 11.sp, maxLines = 2)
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
                        tr("عم جيب صيغات التحميل…"),
                        color = P.Text1, fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { retryExtraction() }) {
                        Text(tr("إعادة محاولة"), color = P.Accent, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            if (failed && downloadable.isEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(
                    if (pageUrl.isNullOrBlank()) {
                        tr("ما وصلني رابط من الشير — جرّب الشير مرة تانية، أو انسخ الرابط وافتح التطبيق.")
                    } else if (youTubeVideoId(pageUrl) != null) {
                        youTubeExtractionFailureMessage()
                    } else {
                        tr("ما قدرت استخرج صيغات قابلة للتنزيل من هالرابط مباشرة.")
                    },
                    color = P.Text2, fontSize = 13.sp
                )
                Spacer(Modifier.height(12.dp))
                if (!pageUrl.isNullOrBlank()) {
                    Button(
                        onClick = { retryExtraction() },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = P.Warning)
                    ) {
                        Text(
                            tr("إعادة محاولة الاستخراج"), color = Color.Black,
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
                        tr("افتح بالمتصفح"), color = Color.White, fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                if (convertOptions.isNotEmpty() || visibleAudio.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(14.dp))
                        Text(tr("الموسيقى"), color = P.Text2, fontSize = 13.sp)
                    }
                    items(convertOptions, key = { "convert:" + it.id }) { option ->
                        ConvertRow(option)
                    }
                    items(visibleAudio, key = { it.key }) { media -> FormatRow(media) }
                }
                if (visibleVideo.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(10.dp))
                        Text(tr("فيديو"), color = P.Text2, fontSize = 13.sp)
                    }
                    items(visibleVideo, key = { it.key }) { media -> FormatRow(media) }
                }
                if (imageFiles.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            tr(
                                if (facebookExpectedSource == "json" &&
                                    facebookPhotoExpected > imageFiles.size
                                ) {
                                    "صور المنشور (${imageFiles.size} من $facebookPhotoExpected)"
                                } else {
                                    "صور المنشور (${imageFiles.size})"
                                }
                            ),
                            color = P.Text2, fontSize = 13.sp
                        )
                    }
                    items(imageFiles, key = { it.key }) { media -> FormatRow(media) }
                }
                if (showAll && otherFiles.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(10.dp))
                        Text(tr("ملفات"), color = P.Text2, fontSize = 13.sp)
                    }
                    items(otherFiles, key = { it.key }) { media -> FormatRow(media) }
                }
            }
            val preview = previewMedia
            if (preview != null) {
                Dialog(onDismissRequest = { previewMedia = null }) {
                    var big by remember(preview.key) { mutableStateOf<Bitmap?>(null) }
                    LaunchedEffect(preview.key) {
                        big = withContext(Dispatchers.IO) {
                            loadThumbBitmap(preview.url, 1080)
                        }
                    }
                    Box(
                        Modifier.fillMaxWidth()
                            .background(Color.Black)
                            .padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val b = big
                        if (b != null) {
                            Image(
                                bitmap = b.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text(
                                tr("جارٍ التحميل…"), color = Color.White,
                                fontSize = 14.sp, modifier = Modifier.padding(24.dp)
                            )
                        }
                    }
                }
            }
            if (hiddenCount > 0) {
                Row(
                    Modifier.fillMaxWidth()
                        .clickable {
                            showAll = true
                            Diagnostics.trace(
                                "media",
                                "sheet showAll=1 hidden=" + hiddenCount +
                                    " photos=" + imageFiles.size +
                                    " files=" + otherFiles.size
                            )
                        }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        tr("المزيد من التنسيقات ($hiddenCount)"),
                        color = P.Text1, fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(tr("الكل ‹"), color = P.Text2, fontSize = 13.sp)
                }
            }
            // 1.0.23: batch-images only for image posts (Facebook
            // photos / Instagram carousel), never on a video/reel
            // whose poster frames masquerade as an album.
            if (showBatchImagesButton(
                    resolvedPage.ifBlank { pageUrl }, videoFiles.isNotEmpty(), imageFiles.size
                )
            ) {
                Spacer(Modifier.height(8.dp))
                Button(
                    enabled = !downloadSubmitted,
                    onClick = {
                        if (downloadSubmitted) return@Button
                        downloadSubmitted = true
                        var started = 0
                        // One folder per post inside الصور; a second
                        // batch of the same post gets its own folder.
                        // A 14-photo batch used to be added and started on
                        // the main thread, which froze the UI. The whole
                        // loop now runs off the main thread, still 200 ms
                        // apart, and reports how many were new.
                        val batch = imageFiles.toList()
                        // headersFor() reads the WebView (UA + cookies),
                        // which only answers on the UI thread. Build every
                        // header string here, before the worker starts.
                        val batchHeaders = batch.associate {
                            it.url to runCatching { headersFor(it.url) }.getOrDefault("")
                        }
                        // Count by URL: a photo already queued from an
                        // earlier "download all" must read as skipped,
                        // and a genuinely new one as unique.
                        val knownUrls = Engine.items.value.map { it.url }.toHashSet()
                        val sourcePage = pageUrl ?: ""
                        // vc68: the sheet closes the moment the button is
                        // tapped. The batch is queued in the background and
                        // the downloads show up in the download list; the
                        // sheet used to stay on screen until every photo had
                        // been queued, which read as a freeze.
                        onDownloadStarted(tr("كل الصور (${batch.size})"))
                        Thread {
                            val batchFolder = runCatching {
                                uniquePostFolder(pageTitle)
                            }.getOrDefault("")
                            var unique = 0
                            var index = 0
                            var failures = 0
                            var lastFailure = ""
                            batch.forEach { media ->
                                if (index > 0) runCatching { Thread.sleep(200) }
                                val base = runCatching {
                                    media.suggestedFileName(pageTitle)
                                }.getOrDefault("photo.jpg")
                                val numbered = base.substringBeforeLast('.') +
                                    " - " + (index + 1) + "." +
                                    base.substringAfterLast('.', "jpg")
                                index++
                                val attempt = runCatching {
                                    Engine.add(
                                        media.url,
                                        fileName = numbered,
                                        headers = batchHeaders[media.url].orEmpty(),
                                        startNow = false,
                                        sourceUrl = sourcePage,
                                        sourceQuality = media.quality,
                                        subFolder = batchFolder
                                    )
                                }
                                val item = attempt.getOrNull()
                                if (item == null) {
                                    // A silent null here is what made
                                    // "download all" claim success while
                                    // queueing nothing: name the reason.
                                    val reason = attempt.exceptionOrNull()?.let {
                                        it.javaClass.simpleName + ": " +
                                            (it.message ?: "").take(80)
                                    } ?: "returned-null"
                                    failures++
                                    if (lastFailure.isBlank()) lastFailure = reason
                                    Diagnostics.trace(
                                        "dl-all",
                                        "batch add-failed idx=" + index +
                                            " url=" + shortUrlHash(media.url) +
                                            " reason=" + reason
                                    )
                                } else {
                                    if (knownUrls.add(media.url)) unique++
                                    runCatching { Engine.start(item.id) }
                                    started++
                                }
                            }
                            Diagnostics.trace(
                                "dl-all",
                                "batch add total=" + batch.size +
                                    " unique=" + unique +
                                    " skipped=" + (batch.size - unique) +
                                    " failed=" + failures
                            )
                            mainHandler.post {
                                if (started == 0) {
                                    Engine.showMessage(
                                        tr(
                                            "أضفت 0 من " + batch.size +
                                                " — السبب: " +
                                                lastFailure.ifBlank { "غير معروف" }
                                        )
                                    )
                                } else {
                                    Engine.showMessage(
                                        tr("أُضيفت $started من ${batch.size} إلى قائمة التحميل")
                                    )
                                }
                            }
                        }.start()
                    },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = P.AccentSolid)
                ) {
                    Text(
                        tr(
                            if (facebookExpectedSource == "json" &&
                                facebookPhotoExpected > imageFiles.size
                            ) {
                                "تنزيل كل الصور (${imageFiles.size} من $facebookPhotoExpected)"
                            } else {
                                "تنزيل كل الصور (${imageFiles.size})"
                            }
                        ),
                        color = Color.White, fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            if (downloadable.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Button(
                    enabled = !downloadSubmitted &&
                        (chosenMedia != null || chosenConvert != null),
                    onClick = {
                        if (downloadSubmitted) return@Button
                        downloadSubmitted = true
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
                            convertToAudio = convert?.id ?: "",
                            // vc103: a row that already carries its own
                            // sound is downloaded as-is — no companion, no
                            // muxer, whatever the row is labelled.
                            muxAudioUrl = if (convert == null &&
                                !media.isPreMergedFormat()
                            ) media.companionAudioUrl else "",
                            muxAudioItag = if (convert == null &&
                                !media.isPreMergedFormat()
                            ) media.companionAudioItag else "",
                            muxAudioBytes = if (convert == null &&
                                !media.isPreMergedFormat()
                            ) media.companionAudioBytes else -1L,
                            sourceUrl = resolvedPage.ifBlank { pageUrl.orEmpty() }
                                .let { shared ->
                                    youTubeVideoId(shared)?.let { vid ->
                                        "https://www.youtube.com/watch?v=" + vid
                                    } ?: shared
                                },
                            sourceQuality = media.quality,
                            totalBytes = media.sizeBytes
                        )
                        if (item != null) Engine.start(item.id)
                        onDownloadStarted(
                            if (convert != null) {
                                tr("${convert.extension.uppercase()} — تحويل بعد التنزيل")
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
                        tr("تنزيل"), color = Color.Black, fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onOpenInBrowser) {
                        Text(tr("افتح بالمتصفح"), color = P.Accent, fontSize = 12.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onClose) {
                        Text(tr("إغلاق"), color = P.Accent, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

/** One staged HTML/JSON extraction candidate for the share sheet. */
private data class HtmlCandidate(
    val url: String,
    val ua: String,
    val referer: String?,
    val extraHeaders: List<Pair<String, String>> = emptyList()
)

/** vc123: the ladder rung a fetched page came from, for the traces. */
private fun rungName(url: String): String = when {
    url.contains("plugins/video.php") -> "plugins-video"
    url.contains("plugins/post.php") -> "plugins-post"
    url.contains("/embed/captioned") -> "embed-captioned"
    url.contains("/embed/") -> "embed"
    url.contains("api/v1/media") -> "api-media"
    url.contains("oembed") -> "oembed"
    url.contains("m.facebook.com") -> "m-page"
    else -> "page"
}

/**
 * Pull stream URLs out of served page HTML: OpenGraph/Twitter meta and
 * the JSON keys Facebook/Instagram/TikTok embed (playable_url,
 * browser_native_sd/hd_url, video_url, playAddr, downloadAddr), plus
 * any direct .mp4/.m3u8 URL. Original parsing of what the page serves.
 */
internal fun parseEmbeddedMedia(
    rawHtml: String,
    pageTitle: String,
    pageUrl: String? = null
): List<DetectedMedia> {
    // TikTok now escapes every slash in its universal-data URLs as
    // \u002F (https:\u002F\u002Fv16-webapp-prime...), which none of
    // the URL regexes below match — extraction silently found no
    // rendition at all, in the share sheet and in the engine's
    // stale-link refresh alike. Normalise the escape up front; the
    // per-URL unescape() still handles the remaining \uXXXX forms.
    val html = rawHtml
        .replace("\\u002F", "/")
        .replace("\\u002f", "/")
        // Instagram's embed page ships its media JSON double-escaped
        // inside a contextJSON string (\"video_versions\":[{\"url\":
        // \"https:\\/\\/scontent...\"}]): none of the key regexes
        // below match escaped quotes, so a reel extracted nothing at
        // all. Unescape one level up front; the per-URL unescape()
        // still handles the remaining forms.
        .replace("\\\\/", "/")
        .replace("\\\\u0026", "&")
        .replace("\\\"", "\"")
    fun unescape(value: String): String {
        var out = value
            .replace("\\/", "/")
            .replace("&amp;", "&")
        // JSON unicode escapes TikTok/Instagram sprinkle through URLs
        // (\u0026 &, \u002F /, \u003D =, \u0025 % ...).
        out = Regex("""\\u([0-9a-fA-F]{4})""").replace(out) { match ->
            match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: match.value
        }
        return out.trim()
    }
    val found = linkedMapOf<String, DetectedMedia>()
    // vc107: attribute every URL to the item whose JSON block it sits in.
    // A TikTok watch page, a region page and a feed can all carry several
    // items in one HTML; a rendition with no owner must never be adopted
    // as the requested video's file.
    val itemIdHits = Regex(""""id"\s*:\s*"(\d{15,25})"""")
        .findAll(html)
        .map { it.range.first to it.groupValues[1] }
        .toList()
    fun itemIdAt(offset: Int): String {
        if (offset < 0 || itemIdHits.isEmpty()) return ""
        val hit = itemIdHits.lastOrNull { it.first < offset } ?: return ""
        // Too far back to be this file's owner: say unknown instead of
        // guessing.
        if (offset - hit.first > 150_000) return ""
        return hit.second
    }
    fun add(
        rawUrl: String, quality: String = "", note: String = "",
        // True only for URLs the page itself declares as video
        // (video_versions, dash BaseURL): modern Meta CDN paths can
        // be extension-less with no t50 code. Image paths are still
        // refused, so a poster is never mislabelled as video.
        declaredVideo: Boolean = false,
        companionAudioUrl: String = "",
        // Where this URL was found in the page, so it can be tied to
        // the item that owns it.
        offset: Int = -1
    ) {
        var url = unescape(rawUrl)
        if (url.startsWith("//")) url = "https:$url"
        if (!url.startsWith("http")) return
        val inferred = inferMedia(url, "html", pageTitle) ?: return
        val media = if (declaredVideo) {
            val path = url.substringBefore('?').lowercase(Locale.US)
            if (inferred.kind == "صورة" || path.contains("/t51.") ||
                listOf(".jpg", ".jpeg", ".png", ".webp", ".gif")
                    .any { path.endsWith(it) }
            ) return
            if (inferred.kind == "فيديو" || inferred.streamType.isNotEmpty()) {
                inferred
            } else {
                inferred.copy(kind = "فيديو", format = "MP4")
            }
        } else {
            if (!isMediaStreamUrl(url)) return
            inferred
        }
        var labelled = if (quality.isNotBlank() && media.quality.isBlank()) {
            media.copy(quality = quality)
        } else media
        if (note.isNotBlank()) {
            labelled = labelled.copy(note = note)
        }
        if (companionAudioUrl.isNotBlank()) {
            labelled = labelled.copy(companionAudioUrl = unescape(companionAudioUrl))
        }
        val owner = itemIdAt(offset)
        if (owner.isNotBlank()) labelled = labelled.copy(pageItemId = owner)
        // Keep explicit source labels when a later generic URL scan sees
        // the same file, and prefer clean over watermarked renditions.
        val existing = found[labelled.key]
        fun notePriority(value: String): Int = when {
            value == tr("بدون علامة مائية") -> 3
            value == tr("بعلامة مائية") -> 2
            value.isNotBlank() -> 1
            else -> 0
        }
        if (existing == null || notePriority(labelled.note) > notePriority(existing.note)) {
            found[labelled.key] = labelled
        }
    }
    // og:video / twitter stream meta, either attribute order.
    Regex(
        """<meta[^>]+(?:property|name)=["'](?:og:video(?::secure_url|:url)?|twitter:player:stream)["'][^>]+content=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    ).findAll(html).forEach { add(it.groupValues[1], offset = it.range.first) }
    Regex(
        """<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["'](?:og:video(?::secure_url|:url)?|twitter:player:stream)["']""",
        RegexOption.IGNORE_CASE
    ).findAll(html).forEach { add(it.groupValues[1], offset = it.range.first) }
    // Embedded JSON keys, HD first so the better rendition wins the key.
    // TikTok: playAddr/bitrateInfo are the clean (no-watermark)
    // renditions; downloadAddr carries the watermark and is only a
    // labelled fallback. Instagram serves the original file, which
    // normally has no watermark.
    val jsonKeys = listOf(
        Triple("playable_url_quality_hd", "HD", ""),
        Triple("browser_native_hd_url", "HD", ""),
        Triple("playable_url", "SD", ""),
        Triple("browser_native_sd_url", "SD", ""),
        Triple("video_url", "", ""),
        Triple("videoUrl", "", ""),
        Triple("playback_url", "", ""),
        Triple("playAddr", "", tr("بدون علامة مائية")),
        Triple("contentUrl", "", ""),
        Triple("downloadAddr", "", tr("بعلامة مائية"))
    )
    for ((key, quality, note) in jsonKeys) {
        Regex(""""$key"\s*:\s*"((?:https?:)?(?:\\?/){2}[^"]+)"""")
            .findAll(html)
            .forEach { match ->
                var value = match.groupValues[1]
                if (value.startsWith("//")) value = "https:$value"
                add(value, quality, note, offset = match.range.first)
            }
    }
    // TikTok bitrateInfo renditions: each entry carries Width/Height
    // and a UrlList of equivalent CDN URLs — take the first per entry.
    // (No closing-bracket match: UrlList arrays nest inside the outer
    // array, so scan a bounded window after the key instead.)
    var bitrateSearchFrom = 0
    while (true) {
        val marker = html.indexOf("bitrateInfo", bitrateSearchFrom, ignoreCase = true)
        if (marker < 0) break
        bitrateSearchFrom = marker + 11
        val window = html.substring(marker, minOf(html.length, marker + 30000))
        val entries = window.split(
            Regex("""(?=\{\s*"(?:GearName|Bitrate|Width|Height|UrlList|url_list)")""")
        )
        for (entry in entries.take(12)) {
            val height = Regex(""""[Hh]eight"\s*:\s*"?(\d+)"?""")
                .find(entry)?.groupValues?.get(1)?.toIntOrNull()
            val width = Regex(""""[Ww]idth"\s*:\s*"?(\d+)"?""")
                .find(entry)?.groupValues?.get(1)?.toIntOrNull()
            // Portrait video: the smaller side is the quality class
            // (720x1280 is "720p", not "1280p").
            val shortSide = listOfNotNull(width, height).filter { it > 0 }.minOrNull()
            val gear = Regex(""""GearName"\s*:\s*"([^"]+)"""")
                .find(entry)?.groupValues?.get(1).orEmpty()
            val quality = when {
                shortSide != null -> "${shortSide}p"
                gear.contains("1080") -> "1080p"
                gear.contains("720") -> "720p"
                gear.contains("540") -> "540p"
                gear.contains("480") -> "480p"
                gear.contains("360") -> "360p"
                else -> ""
            }
            Regex(""""(?:UrlList|url_list|urlList)"\s*:\s*\[\s*"((?:https?:)?(?:\\?/){2}[^"]+)"""")
                .find(entry)?.let { match ->
                    var value = match.groupValues[1]
                    if (value.startsWith("//")) value = "https:$value"
                    add(value, quality, tr("بدون علامة مائية"), offset = marker)
                }
        }
    }
    // Instagram video_versions: [{width,height,url}, ...] in any order.
    // Bracket-matched scan, not a non-greedy regex: carousel items and
    // nested arrays (dash data next to the renditions) ended the old
    // \[(.*?)\] match early and dropped every rendition after it.
    run {
        var from = 0
        while (true) {
            val marker = html.indexOf("\"video_versions\"", from)
            if (marker < 0) break
            from = marker + 16
            val open = html.indexOf('[', marker)
            if (open < 0 || open - marker > 40) continue
            var depth = 0; var inString = false; var escaped = false
            var close = -1
            for (i in open until minOf(html.length, open + 60000)) {
                val c = html[i]
                if (inString) {
                    if (escaped) escaped = false
                    else if (c == '\\') escaped = true
                    else if (c == '"') inString = false
                } else when (c) {
                    '"' -> inString = true
                    '[' -> depth++
                    ']' -> { depth--; if (depth == 0) { close = i; break } }
                }
            }
            if (close < 0) continue
            val block = html.substring(open, close + 1)
            // Split top-level entry objects by brace depth: an entry
            // carrying a nested object ended the old flat \{[^{}]*\}
            // match and its rendition was dropped.
            val entries = mutableListOf<String>()
            var entryDepth = 0; var entryStart = -1
            var entryInString = false; var entryEscaped = false
            for (i in block.indices) {
                val c = block[i]
                if (entryInString) {
                    if (entryEscaped) entryEscaped = false
                    else if (c == '\\') entryEscaped = true
                    else if (c == '"') entryInString = false
                } else when (c) {
                    '"' -> entryInString = true
                    '{' -> {
                        if (entryDepth == 0) entryStart = i
                        entryDepth++
                    }
                    '}' -> {
                        entryDepth--
                        if (entryDepth == 0 && entryStart >= 0) {
                            entries += block.substring(entryStart, i + 1)
                            entryStart = -1
                        }
                    }
                }
            }
            entries.forEach { entry ->
                val url = Regex("\"url\"\\s*:\\s*\"((?:https?:)?(?:\\\\?/){2}[^\"]+)\"")
                    .find(entry)?.groupValues?.get(1) ?: return@forEach
                val height = Regex("\"height\"\\s*:\\s*(\\d+)")
                    .find(entry)?.groupValues?.get(1)?.toIntOrNull()
                val width = Regex("\"width\"\\s*:\\s*(\\d+)")
                    .find(entry)?.groupValues?.get(1)?.toIntOrNull()
                val shortSide = listOfNotNull(width, height).filter { it > 0 }.minOrNull()
                var value = url
                if (value.startsWith("//")) value = "https:$value"
                add(
                    value,
                    if (shortSide != null) "${shortSide}p" else "",
                    declaredVideo = true,
                    offset = open
                )
            }
        }
    }
    // Instagram dash_manifest / video_dash_manifest: an escaped MPD
    // whose <BaseURL> entries are the same progressive MP4
    // renditions (sometimes the only video URL the embed JSON
    // carries). The MPD arrives raw, &lt;-escaped, or
    // \u003C-escaped depending on the rung; normalise all three.
    // Quality rides on the enclosing <Representation width/height>.
    run {
        val dash = parseFacebookDashManifest(html)
        dash.videos.forEach { track ->
            val note = if (track.audioUrl.isNotBlank()) {
                tr("فيديو + صوت") + " — دمج تلقائي"
            } else ""
            add(
                track.url,
                track.quality,
                note = note,
                declaredVideo = true,
                companionAudioUrl = track.audioUrl
            )
        }
    }
    // A plain <video src> element (embed page server-rendered player).
    Regex("""<video[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        .findAll(html).forEach { add(it.groupValues[1], offset = it.range.first) }
    // X/Twitter video_info variants:
    // {"variants":[{"content_type":"video/mp4","bit_rate":2176000,
    //   "url":"https://video.twimg.com/.../vid/720x1280/x.mp4?tag=12"}]}
    // The served mp4 is the original file — no watermark.
    Regex("""\{[^{}]*"content_type"\s*:\s*"video/[^"]*"[^{}]*\}""")
        .findAll(html).forEach { entry ->
            val url = Regex(""""url"\s*:\s*"((?:https?:)?(?:\\?/){2}[^"]+)"""")
                .find(entry.value)?.groupValues?.get(1) ?: return@forEach
            var value = url
            if (value.startsWith("//")) value = "https:$value"
            add(value, offset = entry.range.first)
        }
    // Any direct media URL left in the markup/scripts.
    Regex("""https?:(?:\\?/){2}(?:[^\s"'<>\\]|\\/|\\u[0-9a-fA-F]{4})+""").findAll(html).forEach { match ->
        val candidate = unescape(match.value).trimEnd(')', ',', ';')
        if (isMediaStreamUrl(candidate)) add(candidate, offset = match.range.first)
    }
    // Facebook post photos ride along with any video formats, so a
    // photo post (or a mixed post) offers every image as a batch.
    parseFacebookPostImages(html, pageTitle).forEach { image ->
        if (image.key !in found) found[image.key] = image
    }
    // Instagram photos/carousel: og:image, image_versions2 candidates,
    // display_url. A lone image next to a video is just the reel's
    // poster frame and is dropped; several images are a real carousel
    // (or a photo post when no video was found) and all are offered.
    val existingCanonical = found.values.mapTo(hashSetOf()) { canonicalMediaKey(it.url) }
    val instagramImages = parseInstagramPostImages(html, pageTitle, pageUrl.orEmpty())
        .filter { it.key !in found && canonicalMediaKey(it.url) !in existingCanonical }
    val hasVideo = found.values.any { it.kind != "صورة" && it.kind != "ملف" }
    // A reel ships several poster renditions (different photo ids),
    // so "more than one image" no longer proves a carousel. Keep
    // post images next to a video only when the page actually
    // declares carousel_media; a lone reel's posters are dropped.
    // Image-only and carousel posts keep every image as a batch.
    val declaresCarousel = Regex("\"carousel_media\"\\s*:").containsMatchIn(html)
    // Only an Instagram page gets the reel treatment: a Facebook post
    // that happens to embed Instagram media must keep its photos.
    val isInstagramContent = if (pageUrl != null) {
        val host = runCatching { URL(pageUrl).host.orEmpty() }.getOrDefault("")
            .lowercase(Locale.US)
        isInstagramHost(host)
    } else {
        found.values.any { it.url.contains("cdninstagram.com", ignoreCase = true) }
    }
    if (hasVideo && isInstagramContent && !declaresCarousel) {
        // Some Instagram pages expose poster candidates through an
        // earlier generic URL scan; remove those as well as the parsed
        // image candidates, so a reel never looks like a photo batch.
        found.entries.removeAll { it.value.kind == "صورة" }
    } else if (!hasVideo || declaresCarousel) {
        instagramImages.forEach { found[it.key] = it }
    }
    // Real video first, then audio, then images/files: the sheet's
    // default selection must never land on a poster.
    return found.values.sortedWith(
        compareBy<DetectedMedia> {
            when {
                it.kind == "فيديو" || it.streamType.isNotEmpty() -> 0
                it.kind == "صوت" -> 1
                it.kind == "صورة" -> 2
                else -> 3
            }
        }.thenByDescending { it.qualityRank() }
    )
}

/**
 * Titles of login walls the hidden WebView gets redirected to after the
 * real formats were already extracted (Facebook / Instagram / TikTok /
 * YouTube). They must never replace the video title in the sheet.
 */
internal fun isLoginPageTitle(title: String): Boolean {
    val t = title.trim().lowercase(Locale.US)
    if (t.isBlank()) return true
    return listOf(
        "log in", "login", "sign up", "sign in",
        tr("تسجيل الدخول"), tr("إنشاء حساب"), tr("انشاء حساب")
    ).any { t.contains(it) }
}
