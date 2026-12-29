package com.jaafar.prismdownload

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Image as ImageIcon
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Screen(val label: String, val icon: ImageVector) {
    Downloads(tr("التنزيلات"), Icons.Default.Download),
    Browser(tr("المتصفح"), Icons.Default.Language),
    Queues(tr("الطوابير"), Icons.Default.QueueMusic),
    Stats(tr("إحصائيات"), Icons.Default.BarChart),
    Settings(tr("الإعدادات"), Icons.Default.Settings),
    About(tr("حول"), Icons.Default.Info)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Same edge-to-edge window on every Android version/device.
        // Insets are then applied exactly once below: the custom
        // TopBar owns the status-bar inset, Scaffold owns the
        // navigation-bar inset for content/FAB/snackbar.
        enableEdgeToEdge()
        Engine.init(this)
        handleIntent(intent)
        setContent { JaafarPrismApp() }
        // Measured after the first frame is drawn, not at onCreate.
        window.decorView.post { runCatching { Diagnostics.logColdStart() } }
        // vc84: one size line per launch, identical in both builds.
        window.decorView.post { Perf.appSize(this) }
        // vc105: while a YouTube session is alive in the WebView, hand it
        // to the extraction service in the background — these cookies
        // expire, so every launch re-sends them. Never blocks the UI.
        window.decorView.post {
            Thread {
                runCatching {
                    if (YouTubeCookies.sessionPresent(this)) {
                        YouTubeCookies.upload(this)
                    }
                }
            }.apply { isDaemon = true; name = "trism-yt-cookies" }.start()
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        // The stall watchdog only reports while the user is actually
        // waiting on the app; this is what tells it so.
        Diagnostics.noteInteraction()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        Engine.init(this)
        // The clipboard is deliberately never read on open/resume.
        // It is read only when the user taps a paste button.
    }

    private fun handleIntent(intent: Intent?) {
        // Update notification tap: re-check and show the update dialog.
        if (intent?.getBooleanExtra(AppUpdate.EXTRA_CHECK_UPDATE, false) == true) {
            intent.removeExtra(AppUpdate.EXTRA_CHECK_UPDATE)
            UpdateManager.manualCheck(this)
            return
        }
        // Only the intent data and EXTRA_TEXT are trusted as link
        // carriers. Other extras / ClipData are ignored, so another
        // app cannot smuggle a link in an unexpected field.
        val candidate = extractSharedUrl(
            listOf(
                intent?.dataString,
                intent?.getStringExtra(Intent.EXTRA_TEXT)
            )
        )
        val dataUri = intent?.data
        val isTorrentFile = dataUri != null &&
            dataUri.scheme == "content" &&
            (intent.type?.contains("bittorrent", true) == true ||
                dataUri.toString().endsWith(".torrent", true))
        if (candidate.isNullOrBlank() && !isTorrentFile) return
        // Exported-activity flood guard.
        if (!ExternalIntents.allow("main")) {
            Engine.showMessage(tr("طلبات خارجية كثيرة، حاول بعد قليل"))
            return
        }
        // A .torrent file opened from a file manager: read it (capped)
        // but start nothing until the user confirms in our dialog.
        if (isTorrentFile && dataUri != null) {
            runCatching {
                val bytes = contentResolver.openInputStream(dataUri)?.use {
                    SecurityPolicy.readLimited(it, 32 * 1024 * 1024)
                }
                if (bytes != null && bytes.isNotEmpty()) {
                    PendingConfirmations.post(
                        PendingConfirmation(
                            torrentBytes = bytes,
                            displayName = dataUri.lastPathSegment
                                ?.substringAfterLast('/')
                                ?: "download.torrent",
                            isTorrent = true
                        )
                    )
                } else {
                    Engine.showMessage(tr("تعذّرت قراءة ملف التورنت"))
                }
            }.onFailure { Engine.showMessage(tr("تعذّرت قراءة ملف التورنت")) }
            return
        }
        if (!candidate.isNullOrBlank()) {
            when {
                candidate.startsWith("magnet:", true) ||
                    candidate.substringBefore('?').endsWith(".torrent", true) -> {
                    // External torrent: confirmation first, always.
                    PendingConfirmations.post(
                        PendingConfirmation(
                            url = candidate,
                            displayName = if (
                                candidate.startsWith("magnet:", true)
                            ) {
                                TorrentManager.magnetName(candidate)
                            } else {
                                FileTypes.fileNameFromUrl(candidate)
                            },
                            isTorrent = true
                        )
                    )
                }
                // External app / browser / direct file link (MediaFire
                // etc.): normal 1DM+-style dialog — file name, link,
                // size, save location, connections, start/cancel.
                // Never the SnapTube music/video list.
                isDirectFileUrl(candidate) ||
                    candidate.startsWith("ftp://", true) ||
                    candidate.startsWith("ftps://", true) -> {
                    IncomingLinks.post(candidate, IncomingSource.EXTERNAL)
                }
                // A video page shared from Facebook/Instagram/etc: open it
                // in the browser and pop the download sheet automatically.
                // The sheet itself is the confirmation before any download.
                else -> IncomingLinks.post(
                    candidate,
                    if (intent?.action == Intent.ACTION_SEND) IncomingSource.SHARE
                    else IncomingSource.VIEW
                )
            }
        }
    }

}

/**
 * Shell layout mirrors the reference arrangement exactly (top bar, text tabs,
 * compact rows, drawer, speed-dial FAB); only shape/colours/edges are Prism.
 * Layout positions are forced LTR to match the reference; labels stay Arabic.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JaafarPrismApp() {
    val context = LocalContext.current
    val items by Engine.items.collectAsState()
    val libraryItems = items.visibleLibrary()
    val settings by Engine.settings.collectAsState()
    val message by Engine.message.collectAsState()
    val incoming by IncomingLinks.pending.collectAsState()
    val pendingConfirmation by PendingConfirmations.pending.collectAsState()
    val updateState by UpdateManager.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var screen by remember { mutableStateOf(Screen.Downloads) }
    var showAdd by remember { mutableStateOf(false) }
    var showTorrent by remember { mutableStateOf(false) }
    var detailsId by remember { mutableStateOf<String?>(null) }
    var category by remember { mutableStateOf("الكل") }
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var themesOpen by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf("الأحدث") }
    var fabOpen by remember { mutableStateOf(false) }
    val drawerState = androidx.compose.material3.rememberDrawerState(androidx.compose.material3.DrawerValue.Closed)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    // Haptics (spec §1): the helper drives the real window view, so any
    // screen can fire the light/success/warning patterns.
    val hapticRootView = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(hapticRootView) {
        Haptics.attach(hapticRootView)
        onDispose { Haptics.attach(null) }
    }
    // A download that finishes anywhere in the app shows «اكتمل التنزيل»
    // with the success haptic on whatever screen is open (spec §2). The
    // first snapshot only seeds the map, so old completed rows are quiet.
    LaunchedEffect(Unit) {
        val known = mutableMapOf<String, DownloadStatus>()
        Engine.items.collect { list ->
            list.forEach { item ->
                val before = known[item.id]
                if (before != null && before != item.status) {
                    when (item.status) {
                        DownloadStatus.COMPLETED -> UiFeedback.completed()
                        DownloadStatus.FAILED -> UiFeedback.failed()
                        else -> {}
                    }
                }
                known[item.id] = item.status
            }
            if (known.size > list.size) {
                val ids = list.map { it.id }.toHashSet()
                known.keys.retainAll(ids)
            }
        }
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val legacyStoragePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) Diagnostics.retryPublicLogs()
    }
    val importFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val bytes = context.contentResolver.openInputStream(uri)?.use {
                            SecurityPolicy.readLimited(it, 2 * 1024 * 1024)
                        } ?: throw IllegalArgumentException("Missing or oversized import file")
                        Engine.importLinks(String(bytes, Charsets.UTF_8))
                    }
                }.onSuccess { count ->
                    Engine.showMessage(tr("استُورد $count رابط من الملف"))
                }.onFailure {
                    Engine.showMessage(tr("تعذّرت قراءة الملف"))
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // Android 10+ publishes through MediaStore with no storage
        // permission. Only Android 8/9 need WRITE_EXTERNAL_STORAGE
        // to write the public Download/TRISM+ folder directly.
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            legacyStoragePermission.launch(
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
        }
    }
    // Quiet update check on open (throttled inside UpdateManager);
    // a newer version raises the dialog + one system notification.
    LaunchedEffect(Unit) { UpdateManager.autoCheck(context) }
    LaunchedEffect(message) {
        if (message.isNotBlank()) {
            snackbar.showSnackbar(message)
            Engine.clearMessage()
        }
    }
    // A shared/copied video link lands straight in the browser, which
    // opens the page and pops the download sheet on its own.
    LaunchedEffect(screen) {
        if (screen != Screen.Downloads && searchOpen) {
            searchOpen = false
            query = ""
            focusManager.clearFocus()
        }
    }
    LaunchedEffect(incoming) {
        val pending = incoming
        if (pending != null && pending.source != IncomingSource.EXTERNAL) {
            screen = Screen.Browser
        }
    }
    androidx.activity.compose.BackHandler(screen != Screen.Downloads || searchOpen) {
        if (searchOpen) {
            searchOpen = false
            query = ""
            focusManager.clearFocus()
        } else {
            screen = if (screen == Screen.About) Screen.Settings else Screen.Downloads
        }
    }

    val systemDark = isSystemInDarkTheme()
    // Auto mode follows each user's clock; re-check every minute so
    // day/night flips at 06:00/18:00 even while the app stays open.
    var themeHour by remember { mutableStateOf(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) }
    LaunchedEffect(settings.themeMode) {
        while (settings.themeMode == "auto") {
            themeHour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            delay(60_000)
        }
    }
    val darkTheme = P.applyThemeSelection(settings.themeId, settings.themeMode, settings.themeStyle, themeHour, settings.theme, systemDark)
    val scheme = if (darkTheme) darkColorScheme(
        primary = P.Accent, onPrimary = Color.White,
        secondary = Color(0xFF2FCBE6), tertiary = Color(0xFFF2C14E),
        background = P.Canvas, surface = P.Base, surfaceVariant = P.Raised,
        onBackground = P.Text1, onSurface = P.Text1, onSurfaceVariant = P.Text2,
        outline = P.BorderDefault, outlineVariant = P.BorderSubtle,
        error = P.Danger
    ) else lightColorScheme(
        primary = P.Accent, onPrimary = Color.White,
        secondary = P.Accent2, tertiary = P.Warning,
        background = P.Canvas, surface = P.Base, surfaceVariant = P.Raised,
        onBackground = P.Text1, onSurface = P.Text1, onSurfaceVariant = P.Text2,
        outline = P.BorderDefault, outlineVariant = P.BorderSubtle,
        error = P.Danger
    )
    CompositionLocalProvider(LocalLayoutDirection provides L10n.direction()) {
        MaterialTheme(colorScheme = scheme) {
            CompositionLocalProvider(LocalLayoutDirection provides L10n.direction()) {
                androidx.compose.material3.ModalNavigationDrawer(
                    drawerState = drawerState,
                    // Jaafar: the drawer must never open from an edge swipe
                    // (it kept popping open while scrolling). It opens only
                    // from its top-bar button; once open, swipe-to-close
                    // stays available because gestures re-enable then.
                    gesturesEnabled = drawerState.isOpen ||
                        drawerState.targetValue == androidx.compose.material3.DrawerValue.Open,
                    drawerContent = {
                        AppDrawer(
                            items = libraryItems, settings = settings, category = category,
                            onCategory = { category = it; screen = Screen.Downloads
                                scope.launch { drawerState.close() } },
                            onNavigate = { screen = it; scope.launch { drawerState.close() } },
                            onSettingsChange = { Engine.updateSettings(it) }
                        )
                    }
                ) {
                    Box(Modifier.fillMaxSize().background(P.Canvas)) {
                        AmbientBackground(Modifier.fillMaxSize())
                        Scaffold(
                            containerColor = Color.Transparent,
                            snackbarHost = {
                                SnackbarHost(snackbar) { data ->
                                    Snackbar(snackbarData = data, containerColor = P.Overlay,
                                        contentColor = P.Text1, shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.padding(horizontal = 14.dp)
                                            .border(1.dp, P.BorderSubtle, RoundedCornerShape(12.dp)))
                                }
                            },
                            topBar = {
                                if (screen != Screen.Browser) TopBar(
                                    screen = screen, sort = sort,
                                    onMenu = { scope.launch { drawerState.open() } },
                                    onSearch = { screen = Screen.Downloads; searchOpen = true },
                                    searchOpen = screen == Screen.Downloads && searchOpen,
                                    query = query,
                                    onQueryChange = { query = it },
                                    onCloseSearch = {
                                        query = ""
                                        searchOpen = false
                                        focusManager.clearFocus()
                                    },
                                    onSort = { sort = it },
                                    onBrowser = { screen = Screen.Browser },
                                    onThemes = { screen = Screen.Settings; themesOpen = true },
                                    onTorrent = { showTorrent = true },
                                    onNavigate = { screen = it },
                                    onAbout = { screen = Screen.About }
                                )
                            },
                            floatingActionButton = {
                                if (screen == Screen.Downloads) SpeedDial(
                                    open = fabOpen,
                                    onToggle = { fabOpen = !fabOpen },
                                    onAddLink = { fabOpen = false; showAdd = true },
                                    onClipboard = {
                                        fabOpen = false
                                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        val text = cb.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                        val count = Engine.importLinks(text)
                                        Engine.showMessage(if (count > 0) tr("استُورد $count رابط من الحافظة") else tr("لا رابط في الحافظة"))
                                    },
                                    onImportFile = { fabOpen = false; importFileLauncher.launch(arrayOf("text/plain", "*/*")) }
                                )
                            }
                        ) { padding ->
                            Column(
                                Modifier.fillMaxSize().padding(padding)
                                    .consumeWindowInsets(padding)
                                    // Keyboard only: content (and the toast)
                                    // stay clear of it. The top inset is NOT
                                    // added here. The top bar paints the status
                                    // area itself (statusBarsPadding), and the
                                    // Scaffold's padding already starts the
                                    // content under it; adding the cutout
                                    // padding here doubled the top inset and
                                    // left a strip of app background under the
                                    // bar after leaving the browser
                                    // (Jaafar, 2026-12-29).
                                    .imePadding()
                            ) {
                                Box(Modifier.weight(1f)) {
                                    when (screen) {
                                        Screen.Downloads -> DownloadsScreen(libraryItems, category, query, sort,
                                            onDetails = { detailsId = it }, onAdd = { showAdd = true })
                                        Screen.Browser -> CompositionLocalProvider(
                                            LocalLayoutDirection provides L10n.direction()) {
                                            BrowserScreen(
                                                incoming = incoming,
                                                onIncomingConsumed = { IncomingLinks.consume(it) },
                                                onBackToDownloads = { screen = Screen.Downloads }
                                            )
                                        }
                                        Screen.Queues -> CompositionLocalProvider(
                                            LocalLayoutDirection provides L10n.direction()) {
                                            QueuesScreen(libraryItems, onAdd = { showAdd = true }) }
                                        Screen.Stats -> CompositionLocalProvider(
                                            LocalLayoutDirection provides L10n.direction()) { StatsScreen(libraryItems) }
                                        Screen.Settings -> CompositionLocalProvider(
                                            LocalLayoutDirection provides L10n.direction()) {
                                            SettingsScreen(
                                                settings, items,
                                                onNavigate = { screen = it },
                                                onAbout = { screen = Screen.About },
                                                themesOpen = themesOpen,
                                                onThemesOpenChange = { themesOpen = it }
                                            ) }
                                        Screen.About -> CompositionLocalProvider(
                                            LocalLayoutDirection provides L10n.direction()) {
                                            AboutScreen(onBack = { screen = Screen.Settings }) }
                                    }
                                    // Search (Jaafar, 2026-12-29): the whole
                                    // top bar turns into the field. While
                                    // nothing is typed, a tap anywhere on the
                                    // screen closes it again and the bar
                                    // returns as it was.
                                    if (screen == Screen.Downloads && searchOpen && query.isBlank()) {
                                        Box(
                                            Modifier.matchParentSize().pointerInput(searchOpen) {
                                                detectTapGestures {
                                                    searchOpen = false
                                                    focusManager.clearFocus()
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        // Bottom task messages (spec §2): one pill, over
                        // every screen, above the navigation bar.
                        TrismToastHost()
                    }
                }
            }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides L10n.direction()) {
    // External direct download: normal 1DM+-style dialog over the app.
    incoming?.takeIf { it.source == IncomingSource.EXTERNAL }?.let { link ->
        DownloadFileDialogScreen(
            pageUrl = link.url,
            onClose = { IncomingLinks.consume(link) },
            onOpenInBrowser = { target ->
                IncomingLinks.consume(link)
                screen = Screen.Browser
                IncomingLinks.post(target.ifBlank { link.url }, IncomingSource.VIEW)
            },
            onDownloadStarted = { label ->
                IncomingLinks.consume(link)
                Engine.showMessage(tr("بدأ التنزيل: $label"))
            }
        )
    }
    if (updateState.showDialog && updateState.available != null) {
        UpdateDialog(updateState)
    }
    pendingConfirmation?.let { confirmation ->
        AlertDialog(
            onDismissRequest = { PendingConfirmations.consume(confirmation) },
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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr("وصل هذا التورنت من خارج التطبيق. لن يبدأ أي تنزيل إلا بموافقتك."),
                        color = P.Text2, fontSize = 13.sp, lineHeight = 18.sp
                    )
                    Text(
                        confirmation.displayName,
                        color = P.Text1, fontSize = 13.sp, lineHeight = 18.sp
                    )
                    confirmation.url?.let { url ->
                        CompositionLocalProvider(
                            LocalLayoutDirection provides LayoutDirection.Ltr
                        ) {
                            Text(
                                url, color = P.Text3, fontSize = 11.sp,
                                lineHeight = 15.sp, maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    PendingConfirmations.consume(confirmation)
                    val bytes = confirmation.torrentBytes
                    if (bytes != null) {
                        // Verifying a .torrent runs off the main thread
                        // now; it reports its own result when done.
                        Engine.addTorrentBytes(bytes, confirmation.displayName)
                    } else if (!confirmation.url.isNullOrBlank()) {
                        Engine.add(confirmation.url)
                        Engine.showMessage(tr("أُضيف التورنت إلى التنزيلات"))
                    }
                }) {
                    Text(tr("بدء التنزيل"), color = P.Accent, fontSize = 14.sp)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { PendingConfirmations.consume(confirmation) }
                ) {
                    Text(tr("إلغاء"), color = P.Accent, fontSize = 14.sp)
                }
            }
        )
    }
    if (showAdd) {
        // Internal add-download: the exact same 1DM+-arrangement dialog
        // as external downloads (one shared dialog, never two).
        DownloadFileDialogScreen(
            pageUrl = null,
            onClose = { showAdd = false },
            onOpenInBrowser = { target ->
                showAdd = false
                screen = Screen.Browser
                if (target.isNotBlank()) {
                    IncomingLinks.post(target, IncomingSource.VIEW)
                }
            },
            onDownloadStarted = { label ->
                showAdd = false
                Engine.showMessage(tr("بدأ التنزيل: $label"))
            }
        )
    }
    if (showTorrent) TorrentDialog(onDismiss = { showTorrent = false })
    detailsId?.let { id ->
        items.firstOrNull {
            it.id == id && (!it.hiddenInVault || Engine.vaultSessionUnlocked)
        }?.let { item ->
            DetailsDialog(item = item, onDismiss = { detailsId = null })
        }
    }
    }
}

@Composable
private fun MagnetIcon() {
    Canvas(Modifier.size(21.dp)) {
        val w = size.width; val h = size.height
        val stroke = w * 0.20f
        drawArc(color = Color.White, startAngle = 0f, sweepAngle = 180f, useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, h * 0.28f),
            size = androidx.compose.ui.geometry.Size(w - stroke, h * 0.72f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
        drawLine(Color.White, androidx.compose.ui.geometry.Offset(stroke / 2, h * 0.05f),
            androidx.compose.ui.geometry.Offset(stroke / 2, h * 0.42f), strokeWidth = stroke)
        drawLine(Color.White, androidx.compose.ui.geometry.Offset(w - stroke / 2, h * 0.05f),
            androidx.compose.ui.geometry.Offset(w - stroke / 2, h * 0.42f), strokeWidth = stroke)
    }
}

@Composable
private fun TopBar(
    screen: Screen, sort: String, onMenu: () -> Unit, onSearch: () -> Unit,
    onSort: (String) -> Unit, onBrowser: () -> Unit, onTorrent: () -> Unit,
    onThemes: () -> Unit = {},
    onNavigate: (Screen) -> Unit, onAbout: () -> Unit,
    searchOpen: Boolean = false, query: String = "",
    onQueryChange: (String) -> Unit = {}, onCloseSearch: () -> Unit = {}
) {
    // Custom bar (not Material TopAppBar): pad by the real
    // status-bar/display-cutout inset of THIS device, after the
    // backgrounds so the gradient still fills behind the status
    // bar. statusBarsPadding consumes the inset, and Scaffold
    // measures this taller bar, so content is not padded twice.
    //
    // Search (Jaafar, 2026-12-29): the field is pulled out of the search
    // icon and slides to the far end of the bar, covering it completely,
    // while the logo and every icon fade out with it. Closing plays the
    // same motion backwards.
    val searchProgress by animateFloatAsState(
        targetValue = if (searchOpen) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "search-expand"
    )
    Column(Modifier.fillMaxWidth().background(P.CrystalBar)
        .background(Brush.verticalGradient(listOf(Color(0x59FFFFFF), Color(0x1A2EE6C8), Color.Transparent)))
        .statusBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(56.dp)) {
            if (searchProgress < 0.99f) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 6.dp)
                        .alpha(1f - searchProgress),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TbButton(Icons.Default.Menu, tr("القائمة"), onClick = onMenu, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Image(painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = null, modifier = Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)))
                    Spacer(Modifier.width(8.dp))
                    Text(if (screen == Screen.Downloads) "TRISM+" else tr(screen.label),
                        color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Spacer(Modifier.weight(1f))
                    TbButton(Icons.Default.Search, tr("بحث"), onClick = onSearch, tint = Color.White)
                    ToolbarMenu(icon = { Icon(Icons.Default.Sort, contentDescription = tr("فرز"),
                        tint = Color.White, modifier = Modifier.size(if (P.themeDef.original) 20.dp else 18.dp)) }) { close ->
                        MenuLabel(tr("الترتيب"))
                        listOf("الأحدث", "الأقدم", "الاسم", "الحجم", "التقدم").forEach { value ->
                            PrismMenuItem(tr(value), checked = value == sort) { onSort(value); close() }
                        }
                    }
                    TbButton(Icons.Default.Language, tr("المتصفح"), onClick = onBrowser, tint = Color.White)
                    TbButton(Icons.Default.Palette, tr("السمات"), onClick = onThemes, tint = Color.White)
                    Box((if (P.themeDef.original) Modifier.size(40.dp).clip(CircleShape)
                        else Modifier.size(36.dp).clip(P.IconShape)
                            .background(P.IconTileBrush)
                            .border(P.RimWidth, P.IconRim, P.IconShape))
                        .clickable {
                            UiFeedback.light(); onTorrent()
                        },
                        contentAlignment = Alignment.Center) { MagnetIcon() }
                    OverflowMenu(onNavigate, onAbout)
                }
            }
            if (searchProgress > 0.01f) {
                val searchFocus = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    delay(80)
                    runCatching { searchFocus.requestFocus() }
                }
                // The X is fixed in the menu button's place (the layout
                // START corner) and never moves. The field is anchored at
                // the layout END, the side the toolbar icons live on, and
                // grows from there towards the X until it reaches it. The
                // magnifier itself travels from its toolbar slot to the END
                // corner, then the field unrolls from it towards the X
                // (Jaafar, 2026-12-29). Nothing is hardcoded to a physical
                // side: Arabic (RTL) and English (LTR) mirror each other.
                Box(
                    Modifier.align(Alignment.CenterStart)
                        .padding(start = 6.dp)
                        .alpha(searchProgress)
                ) {
                    TbButton(Icons.Default.Close, tr("إغلاق البحث"),
                        onClick = onCloseSearch, tint = Color.White)
                }
                Box(
                    Modifier.fillMaxSize().padding(start = 46.dp, end = 6.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    PrismTextField(
                        query, onQueryChange, tr("بحث بالاسم أو الرابط"),
                        Modifier.fillMaxWidth(searchProgress).alpha(searchProgress)
                            .focusRequester(searchFocus),
                        labelInside = true
                    )
                }
                // The magnifier slides from its slot among the toolbar icons
                // to the END corner: 156dp is the width of the buttons that
                // sit between it and that corner (sort 40 + globe 36 +
                // magnet 40 + overflow 40). offset() follows the layout
                // direction, so it slides right in English and left in
                // Arabic without a hardcoded side.
                Box(
                    Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)
                        .offset(x = 192.dp * -(1f - searchProgress))
                        .alpha(searchProgress),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Search, contentDescription = tr("بحث"),
                        tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(P.GradientPrism))
    }
}

@Composable
private fun OverflowMenu(onNavigate: (Screen) -> Unit, onAbout: () -> Unit) {
    val context = LocalContext.current
    var level by remember { mutableStateOf(0) } // 0 root, 1 action, 2 other
    ToolbarMenu(icon = { Icon(Icons.Default.MoreVert, contentDescription = tr("المزيد"),
        tint = Color.White, modifier = Modifier.size(if (P.themeDef.original) 20.dp else 18.dp)) },
        onExpandedChange = { if (!it) level = 0 }) { close ->
        when (level) {
            1 -> {
                PrismMenuItem(tr("رجوع"), Icons.AutoMirrored.Filled.ArrowBack) { level = 0 }
                MenuLabel(tr("إجراء"))
                PrismMenuItem(tr("بدء الكل"), Icons.Default.PlayArrow) { Engine.startAll(); level = 0; close() }
                PrismMenuItem(tr("إيقاف الكل"), Icons.Default.Pause) { Engine.pauseAll(); level = 0; close() }
                PrismMenuItem(tr("حذف الكل"), Icons.Default.Delete, danger = true) {
                    Engine.removeAll(deleteFiles = false); level = 0; close() }
                PrismMenuItem(tr("حذف المكتمل"), Icons.Default.Delete) {
                    Engine.items.value.visibleLibrary()
                        .filter { it.status == DownloadStatus.COMPLETED }
                        .forEach { Engine.remove(it.id, deleteFile = false) }
                    level = 0; close() }
                PrismMenuItem(tr("حذف ملفات الأجزاء المتبقية"), Icons.Default.Delete) {
                    Engine.deleteOrphanParts(); level = 0; close() }
                PrismMenuItem(tr("استيراد تنزيلات"), Icons.Default.FolderOpen) {
                    onNavigate(Screen.Settings); level = 0; close() }
            }
            2 -> {
                PrismMenuItem(tr("رجوع"), Icons.AutoMirrored.Filled.ArrowBack) { level = 0 }
                MenuLabel(tr("أشياء أخرى"))
                PrismMenuItem(tr("معاينة فيديو"), Icons.Default.Movie) {
                    val video = Engine.items.value.visibleLibrary().firstOrNull {
                        it.status == DownloadStatus.COMPLETED && it.category == "فيديو"
                    }
                    if (video != null) openFile(context, video)
                    else Engine.showMessage(tr("لا يوجد فيديو مكتمل لمعاينته"))
                    level = 0; close()
                }
                PrismMenuItem(tr("تنزيل دفعة"), Icons.Default.Download) { onNavigate(Screen.Settings); level = 0; close() }
                PrismMenuItem(tr("تصدير روابط التنزيل"), Icons.Default.Share) {
                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("links", Engine.exportLinks()))
                    Engine.showMessage(tr("نُسخت الروابط إلى الحافظة")); level = 0; close() }
                PrismMenuItem(tr("مدير كلمات المرور"), Icons.Default.Lock) { onNavigate(Screen.Settings); level = 0; close() }
                PrismMenuItem(tr("معلومات التخزين"), Icons.Default.BarChart) { onNavigate(Screen.Stats); level = 0; close() }
                PrismMenuItem(tr("مسح بيانات TRISM+ والكاش"), Icons.Default.Delete, danger = true) {
                    runCatching { android.webkit.CookieManager.getInstance().removeAllCookies(null) }
                    runCatching { android.webkit.WebStorage.getInstance().deleteAllData() }
                    Engine.clearBrowserData()
                    Engine.showMessage(tr("مُسح الكاش وبيانات التصفح"))
                    level = 0; close()
                }
            }
            else -> {
                PrismMenuItem(tr("إجراء  ›"), Icons.Default.PlayArrow) { level = 1 }
                PrismMenuItem(tr("أشياء أخرى  ›"), Icons.Default.MoreVert) { level = 2 }
                PrismMenuItem(tr("مكان التنزيل"), Icons.Default.Folder) { onNavigate(Screen.Settings); close() }
                PrismMenuItem(tr("إدارة فلاتر حجب الإعلانات"), Icons.Default.FilterList) { onNavigate(Screen.Browser); close() }
                PrismMenuItem("Grabber", Icons.Default.Download) { onNavigate(Screen.Browser); close() }
                PrismMenuItem(tr("حد استخدام البيانات"), Icons.Default.BarChart) { onNavigate(Screen.Settings); close() }
                PrismMenuItem(tr("بحث في الإعدادات"), Icons.Default.Search) { onNavigate(Screen.Settings); close() }
                PrismMenuItem(tr("مساعدة"), Icons.Default.Info) { onAbout(); close() }
                PrismMenuItem(tr("تصدير البيانات"), Icons.Default.Share) {
                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("links", Engine.exportLinks()))
                    Engine.showMessage(tr("نُسخت الروابط إلى الحافظة")); close() }
                PrismMenuItem(tr("استيراد البيانات"), Icons.Default.FolderOpen) { onNavigate(Screen.Settings); close() }
                PrismMenuItem(tr("إدارة التبويبات المفتوحة"), Icons.Default.Language) { onNavigate(Screen.Browser); close() }
                PrismMenuItem(tr("الطوابير"), Icons.Default.QueueMusic) { onNavigate(Screen.Queues); close() }
                PrismMenuItem(tr("الإحصائيات"), Icons.Default.BarChart) { onNavigate(Screen.Stats); close() }
                PrismMenuItem(tr("حول"), Icons.Default.Info) { onAbout(); close() }
            }
        }
    }
}

private data class DrawerType(val label: String, val category: String, val icon: ImageVector)
private val drawerTypes get() = listOf(
    DrawerType(tr("الكل"), "الكل", Icons.Default.GridView),
    DrawerType(tr("تورنت"), "تورنت", Icons.Default.Download),
    DrawerType(tr("مضغوط"), "أرشيف", Icons.Default.Archive),
    DrawerType(tr("مستندات"), "مستندات", Icons.Default.Description),
    DrawerType(tr("موسيقى"), "صوت", Icons.Default.MusicNote),
    DrawerType(tr("فيديو"), "فيديو", Icons.Default.Movie),
    DrawerType(tr("ترجمة"), "ترجمة", Icons.Default.Subtitles),
    DrawerType(tr("صور"), "صور", Icons.Default.ImageIcon),
    DrawerType(tr("برامج"), "تطبيقات", Icons.Default.Smartphone),
    DrawerType(tr("أخرى"), "أخرى", Icons.Default.Description)
)

@Composable
private fun AppDrawer(
    items: List<DownloadItem>, settings: AppSettings, category: String,
    onCategory: (String) -> Unit, onNavigate: (Screen) -> Unit,
    onSettingsChange: (AppSettings) -> Unit
) {
    var typesExpanded by remember { mutableStateOf(true) }
    var downloadExpanded by remember { mutableStateOf(true) }
    val concurrentHaptics = remember { SliderHaptics() }
    val connectionsHaptics = remember { SliderHaptics() }
    androidx.compose.material3.ModalDrawerSheet(
        modifier = Modifier.width(300.dp),
        drawerContainerColor = P.Overlay,
        drawerShape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().hapticClickable { onNavigate(Screen.Settings) }
                .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Settings, contentDescription = null, tint = P.Text2,
                    modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(16.dp))
                Text(tr("الإعدادات"), color = P.Text1, fontSize = 16.sp, modifier = Modifier.weight(1f))
                Icon(Icons.Default.QueueMusic, contentDescription = tr("الطوابير"), tint = P.Text2,
                    modifier = Modifier.size(20.dp).hapticClickable { onNavigate(Screen.Queues) })
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(P.Divider))
            Row(Modifier.fillMaxWidth().clickable { UiFeedback.light(); typesExpanded = !typesExpanded }
                .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(tr("الأنواع"), color = P.Text3, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                Icon(
                    if (typesExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (typesExpanded) tr("طي القائمة") else tr("فتح القائمة"),
                    tint = P.Text3, modifier = Modifier.size(18.dp)
                )
            }
            AnimatedVisibility(visible = typesExpanded) {
            Column {
            drawerTypes.forEach { type ->
                val count = if (type.category == "الكل") items.size
                    else items.count { it.category == type.category }
                val selected = category == type.category
                Row(Modifier.fillMaxWidth()
                    .background(if (selected) P.AccentSoft else Color.Transparent)
                    .hapticClickable { onCategory(type.category) }
                    .padding(horizontal = 18.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(type.icon, contentDescription = null,
                        tint = if (selected) P.Accent else P.Text2, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(tr(type.label), color = if (selected) P.Text1 else P.Text2, fontSize = 15.sp)
                    Spacer(Modifier.width(10.dp))
                    Text("($count)", color = P.Text3, fontSize = 14.sp)
                }
            }
            }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(P.Divider))
            Row(Modifier.fillMaxWidth().clickable { UiFeedback.light(); downloadExpanded = !downloadExpanded }
                .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(tr("التنزيل"), color = P.Text3, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                Icon(
                    if (downloadExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (downloadExpanded) tr("طي القائمة") else tr("فتح القائمة"),
                    tint = P.Text3, modifier = Modifier.size(18.dp)
                )
            }
            AnimatedVisibility(visible = downloadExpanded) {
            Column(Modifier.padding(horizontal = 18.dp)) {
                Text(tr("مكان التنزيل"), color = P.Text2, fontSize = 14.sp)
                Text(Engine.currentDownloadRootLabel() + "/<النوع>", color = P.Text3, fontSize = 12.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(14.dp))
                Text(tr("عدد التنزيلات: ${settings.maxConcurrent}"), color = P.Text2, fontSize = 14.sp)
                Slider(
                    value = settings.maxConcurrent.toFloat(),
                    onValueChange = { v ->
                        concurrentHaptics.step(settings.maxConcurrent.toFloat())
                        onSettingsChange(settings.copy(maxConcurrent = v.toInt().coerceIn(1, 30)))
                    },
                    onValueChangeFinished = {
                        concurrentHaptics.finish(settings.maxConcurrent.toFloat())
                    },
                    valueRange = 1f..30f, steps = 28,
                    colors = SliderDefaults.colors(thumbColor = P.Accent, activeTrackColor = P.AccentSolid,
                        inactiveTrackColor = P.TrackBg))
                Text(tr("عدد الأجزاء: ${settings.defaultConnections}"), color = P.Text2, fontSize = 14.sp)
                Slider(
                    value = settings.defaultConnections.toFloat(),
                    onValueChange = { v ->
                        connectionsHaptics.step(settings.defaultConnections.toFloat())
                        onSettingsChange(settings.copy(defaultConnections = v.toInt().coerceIn(1, 32)))
                    },
                    onValueChangeFinished = {
                        connectionsHaptics.finish(settings.defaultConnections.toFloat())
                    },
                    valueRange = 1f..32f, steps = 30,
                    colors = SliderDefaults.colors(thumbColor = P.Accent, activeTrackColor = P.AccentSolid,
                        inactiveTrackColor = P.TrackBg))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("تفعيل حد السرعة"), color = P.Text2, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(checked = settings.globalSpeedLimitBps > 0,
                        onCheckedChange = { on ->
                            UiFeedback.light()
                            onSettingsChange(settings.copy(
                                globalSpeedLimitBps = if (on) 512L * 1024 else 0L)) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White,
                            checkedTrackColor = P.AccentSolid, uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = P.TrackBg, uncheckedBorderColor = P.BorderSubtle))
                }
                Text(tr("حد سرعة التنزيل: ") +
                    if (settings.globalSpeedLimitBps > 0) Format.speed(settings.globalSpeedLimitBps) else "MAX",
                    color = P.Text3, fontSize = 13.sp)
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth().hapticClickable { onNavigate(Screen.Browser) }
                    .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Language, contentDescription = null, tint = P.Text2,
                        modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(tr("المتصفح"), color = P.Text2, fontSize = 15.sp)
                }
                Row(Modifier.fillMaxWidth().hapticClickable { onNavigate(Screen.Stats) }
                    .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.BarChart, contentDescription = null, tint = P.Text2,
                        modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(tr("الإحصائيات"), color = P.Text2, fontSize = 15.sp)
                }
                Spacer(Modifier.height(24.dp))
            }
            }
        }
    }
}

@Composable
private fun SpeedDial(open: Boolean, onToggle: () -> Unit, onAddLink: () -> Unit,
                      onClipboard: () -> Unit, onImportFile: () -> Unit) {
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (open) {
            SpeedDialItem(tr("استيراد من ملف نصي"), Icons.Default.Description, Color(0xFF2EE6C8), onImportFile)
            SpeedDialItem(tr("من الحافظة"), Icons.Default.ContentPaste, Color(0xFF38BDF8), onClipboard)
            SpeedDialItem(tr("إضافة رابط"), Icons.Default.Add, Color(0xFF7C5CFF), onAddLink)
        }
        Box(Modifier.size(60.dp)
            .shadow(12.dp, CircleShape, clip = false,
                ambientColor = P.AccentSolid.copy(alpha = 0.6f), spotColor = P.AccentSolid.copy(alpha = 0.6f))
            .clip(CircleShape).background(P.Crystal)
            .background(Brush.verticalGradient(listOf(Color(0x66FFFFFF), Color.Transparent)))
            .border(1.dp, P.CrystalRim, CircleShape)
            .clickable { UiFeedback.light(); onToggle() }, contentAlignment = Alignment.Center) {
            Icon(if (open) Icons.Default.Close else Icons.Default.Add,
                contentDescription = tr("إضافة"), tint = Color.White, modifier = Modifier.size(28.dp))
        }
    }
}

@Composable
private fun SpeedDialItem(label: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.clip(RoundedCornerShape(6.dp)).background(color)
            .clickable { UiFeedback.light(); onClick() }.padding(horizontal = 14.dp, vertical = 9.dp)) {
            Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
        Spacer(Modifier.width(14.dp))
        Box(Modifier.size(52.dp).shadow(8.dp, CircleShape, clip = false)
            .clip(CircleShape).background(color).clickable { UiFeedback.light(); onClick() },
            contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun TorrentDialog(onDismiss: () -> Unit) {
    var link by remember { mutableStateOf("") }
    var fileBytes by remember { mutableStateOf<ByteArray?>(null) }
    var fileName by remember { mutableStateOf("") }
    val context = LocalContext.current
    val browse = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use {
                    SecurityPolicy.readLimited(it, 32 * 1024 * 1024)
                }
                if (bytes == null || bytes.isEmpty() || bytes.size > 32 * 1024 * 1024) {
                    Engine.showMessage(tr("ملف التورنت غير صالح أو كبير جداً"))
                } else {
                    fileBytes = bytes
                    fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "download.torrent"
                    link = ""
                }
            }.onFailure { Engine.showMessage(tr("تعذّرت قراءة ملف التورنت")) }
        }
    }
    AlertDialog(onDismissRequest = onDismiss, containerColor = P.Overlay,
        shape = RoundedCornerShape(16.dp),
        title = { Text(tr("إضافة تورنت"), color = P.Text1, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    PrismTextField(link, { link = it; fileBytes = null; fileName = "" },
                        tr("رابط Magnet أو رابط ملف .torrent"),
                        Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
                }
                if (fileBytes != null) {
                    Text(tr("الملف المختار: $fileName"), color = P.Accent,
                        fontSize = 12.5.sp, lineHeight = 17.sp)
                }
                Text(tr("يبدأ التنزيل فوراً، ويمكنك اختيار الملفات من تفاصيل التورنت بعد وصول بياناته."),
                    color = P.Text3, fontSize = 12.sp, lineHeight = 17.sp)
            }
        },
        confirmButton = {
            TextButton(
                enabled = link.isNotBlank() || fileBytes != null,
                onClick = {
                    val bytes = fileBytes
                    if (bytes != null) {
                        // Verification is async; it reports its own result.
                        Engine.addTorrentBytes(bytes, fileName.ifBlank { "download.torrent" })
                    } else {
                        Engine.add(link.trim())
                        Engine.showMessage(tr("أُضيف التورنت إلى التنزيلات"))
                    }
                    onDismiss()
                }
            ) {
                Text(tr("بدء التنزيل"),
                    color = if (link.isBlank() && fileBytes == null) P.TextDisabled else P.Accent,
                    fontSize = 14.sp)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { browse.launch(arrayOf("*/*")) }) {
                    Text(tr("تصفح ملف .torrent"), color = P.Accent, fontSize = 14.sp) }
                TextButton(onClick = onDismiss) { Text(tr("إلغاء"), color = P.Accent, fontSize = 14.sp) }
            }
        })
}

/**
 * Update sheet (Jaafar, 2026-12-29): the update message now rises from
 * the bottom of the screen in the app's own colours and glass instead of
 * sitting in the middle of it. Same behaviour as the old dialog: «لاحقاً»
 * snoozes this version for a day, «تحديث الآن» starts the resumable,
 * hash-verified download, and it cannot be dismissed mid-download.
 * Dismissed by swiping down, tapping the scrim, or the back button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpdateDialog(state: UpdateUiState) {
    val context = LocalContext.current
    val info = state.available ?: return
    val currentName = remember { UpdateManager.currentVersion(context).second }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var notesOpen by remember(info.versionCode) { mutableStateOf(false) }
    // A sheet settling into place is a touch confirmation (spec §1).
    LaunchedEffect(info.versionCode) { UiFeedback.light() }
    ModalBottomSheet(
        // Swipe / scrim / back close the sheet without postponing;
        // only «لاحقاً» snoozes this version (Jaafar, 2026-12-29).
        onDismissRequest = { if (!state.downloading) UpdateManager.hideSheet() },
        sheetState = sheetState,
        containerColor = P.Overlay,
        contentColor = P.Text1,
        scrimColor = Color(0xB3000000),
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = P.Text3) }
    ) {
        Column(
            Modifier.fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(16.dp))
                        .background(P.ControlBg)
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        tr("تحديث متوفر"), color = P.Text1,
                        fontSize = 18.sp, fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "TRISM+ ${info.versionName}", color = P.Text2, fontSize = 13.sp
                    )
                }
            }
            Text(
                tr("إصدارك الحالي $currentName. التحديث يثبّت فوق الحالي وبياناتك وتنزيلاتك تبقى كما هي."),
                color = P.Text2, fontSize = 13.sp, lineHeight = 18.sp
            )
            if (info.notes.isNotBlank()) {
                // «ما الجديد» (Jaafar, 2026-12-21): small expandable
                // section so the user sees in 1-2 sentences what
                // was fixed/added and decides whether to update.
                Row(
                    Modifier.fillMaxWidth()
                        .clickable { UiFeedback.light(); notesOpen = !notesOpen }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        tr("ما الجديد"), color = P.Accent,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        if (notesOpen) Icons.Filled.KeyboardArrowUp
                        else Icons.Filled.KeyboardArrowDown,
                        contentDescription = tr("ما الجديد"),
                        tint = P.Accent, modifier = Modifier.size(20.dp)
                    )
                }
                AnimatedVisibility(visible = notesOpen) {
                    Text(
                        info.notes.take(300), color = P.Text1,
                        fontSize = 13.sp, lineHeight = 18.sp
                    )
                }
            }
            if (info.sizeBytes > 0) {
                Text(
                    tr("حجم التحديث: ${Format.bytes(info.sizeBytes)}"),
                    color = P.Text3, fontSize = 12.sp
                )
            }
            if (state.needsInstallPermission) {
                Text(
                    tr("أندرويد يطلب مرة واحدة السماح لـ TRISM+ بتثبيت التحديثات. افتح الإعدادات وفعّل السماح، ثم ارجع واضغط تحديث الآن."),
                    color = P.Warning, fontSize = 12.5.sp, lineHeight = 17.sp
                )
            }
            if (state.downloading) {
                if (state.progressPercent >= 0) {
                    LinearProgressIndicator(
                        progress = { state.progressPercent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = P.Accent, trackColor = P.BorderSubtle
                    )
                    Text(
                        tr("جارٍ تنزيل التحديث… ${state.progressPercent}%"),
                        color = P.Text2, fontSize = 12.5.sp
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = P.Accent, trackColor = P.BorderSubtle
                    )
                    Text(tr("جارٍ تنزيل التحديث…"), color = P.Text2, fontSize = 12.5.sp)
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state.needsInstallPermission) {
                    PrismPrimaryButton(
                        tr("فتح الإعدادات"),
                        { UpdateManager.openInstallPermissionSettings(context) },
                        enabled = !state.downloading
                    )
                } else {
                    PrismPrimaryButton(
                        tr("تحديث الآن"),
                        { UpdateManager.startUpdate(context) },
                        enabled = !state.downloading
                    )
                }
                if (!state.downloading) {
                    PrismGhostButton(tr("لاحقاً"), { UpdateManager.snooze(context) })
                }
            }
        }
    }
}

/** Separate About page: app, owner and website (opened from Settings > App). */
@Composable
private fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TbButton(Icons.AutoMirrored.Filled.ArrowBack, tr("رجوع"), onClick = onBack)
            Spacer(Modifier.width(8.dp))
            Text(tr("حول"), color = P.Text1, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(
            Modifier.fillMaxWidth().panel(RoundedCornerShape(16.dp)).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(84.dp).clip(RoundedCornerShape(20.dp))
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text("TRISM+ DOWNLOAD MANAGER", color = P.Text1, fontSize = 17.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Text(
                tr("الإصدار ${UpdateManager.currentVersion(context).second}"),
                color = P.Text3, fontSize = 13.sp
            )
            Box(Modifier.fillMaxWidth().height(2.dp).clip(CircleShape).background(P.GradientPrism))
        }
        Column(
            Modifier.fillMaxWidth().panel(RoundedCornerShape(16.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Overline(tr("المالك"))
            Text("Jaafar ai", color = P.Text1,
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Overline(tr("الموقع"))
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    "jaafarai.cv",
                    color = P.Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://jaafarai.cv"))
                            )
                        }.onFailure { Engine.showMessage(tr("تعذر فتح الموقع")) }
                    }.padding(vertical = 6.dp)
                )
            }
        }
        Column(
            Modifier.fillMaxWidth().panel(RoundedCornerShape(16.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                tr("محرك التورنت: FrostWire jlibtorrent برخصة MIT."),
                color = P.Text3, fontSize = 12.5.sp, lineHeight = 18.sp
            )
            Text(tr("نزّل فقط المحتوى الذي تملك حق تنزيله."), color = P.Warning, fontSize = 12.5.sp)
        }
        Spacer(Modifier.height(40.dp))
    }
}

/** Toggle one id in the selection set (long-press enters, taps toggle). */
internal fun toggleSelection(selected: Set<String>, id: String): Set<String> =
    if (id in selected) selected - id else selected + id

private data class DownloadTab(val label: String, val count: Int, val matches: (DownloadItem) -> Boolean)

/**
 * Skeleton placeholders (Jaafar, 2026-12-29): the first frame shows the
 * shape of the screen in the app's own colours instead of an empty page,
 * and it is replaced by the real list as soon as the saved items land.
 */
@Composable
private fun SkeletonBlock(modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(P.Raised))
}

@Composable
private fun SkeletonRows() {
    Column(Modifier.fillMaxSize()) {
        repeat(7) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SkeletonBlock(Modifier.size(38.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SkeletonBlock(Modifier.fillMaxWidth(0.72f).height(11.dp))
                    SkeletonBlock(Modifier.fillMaxWidth(0.42f).height(9.dp))
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(P.Divider))
        }
    }
}

@Composable
private fun SkeletonStats() {
    Column(
        Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SkeletonBlock(Modifier.fillMaxWidth().height(96.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SkeletonBlock(Modifier.weight(1f).height(64.dp))
            SkeletonBlock(Modifier.weight(1f).height(64.dp))
            SkeletonBlock(Modifier.weight(1f).height(64.dp))
        }
        SkeletonBlock(Modifier.fillMaxWidth().height(56.dp))
        SkeletonBlock(Modifier.fillMaxWidth().height(56.dp))
        SkeletonBlock(Modifier.fillMaxWidth().height(56.dp))
    }
}

@Composable
private fun DownloadsScreen(
    items: List<DownloadItem>, category: String, query: String, sort: String,
    onDetails: (String) -> Unit, onAdd: () -> Unit
) {
    val context = LocalContext.current
    val loading by Engine.loading.collectAsState()
    var tab by remember { mutableStateOf("الكل") }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var deleteSelectedOpen by remember { mutableStateOf(false) }
    fun exitSelection() { selectionMode = false; selectedIds = emptySet() }
    androidx.activity.compose.BackHandler(selectionMode) { exitSelection() }
    LaunchedEffect(items) {
        val alive = items.map { it.id }.toSet()
        if (!alive.containsAll(selectedIds)) selectedIds = selectedIds intersect alive
    }
    val tabs = listOf(
        DownloadTab("الكل", items.size) { true },
        DownloadTab("جارٍ", items.count {
            it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.SCHEDULED || it.status == DownloadStatus.PAUSED
        }) {
            it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.SCHEDULED || it.status == DownloadStatus.PAUSED
        },
        DownloadTab("مكتمل", items.count { it.status == DownloadStatus.COMPLETED }) {
            it.status == DownloadStatus.COMPLETED
        },
        DownloadTab("خطأ", items.count {
            it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
        }) {
            it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
        }
    )
    val activeTab = tabs.firstOrNull { it.label == tab } ?: tabs.first()
    val visible = items.filter { item ->
        activeTab.matches(item) &&
            (category == "الكل" || item.category == category) &&
            (query.isBlank() || item.fileName.contains(query, true) || item.url.contains(query, true))
    }.let { filtered ->
        when (sort) {
            "الأقدم" -> filtered.sortedBy { it.createdAt }
            "الاسم" -> filtered.sortedBy { it.fileName.lowercase() }
            "الحجم" -> filtered.sortedByDescending { it.totalBytes }
            "التقدم" -> filtered.sortedByDescending { it.progress }
            else -> filtered.sortedByDescending { it.createdAt }
        }
    }
    val selectedItems = items.filter { it.id in selectedIds }
    Column(Modifier.fillMaxSize().background(P.Base)) {
        if (selectionMode) {
            // Selection action bar replaces the tabs: select-all box + count
            // on one side, actions + delete + close on the other.
            val allVisibleSelected = visible.isNotEmpty() &&
                visible.all { it.id in selectedIds }
            val canPause = selectedItems.any { rowActionFor(it.status) == RowAction.PAUSE }
            val canStart = selectedItems.any { rowActionFor(it.status) == RowAction.RESUME }
            val shareable = selectedItems.filter {
                it.mediaUri.isNotBlank() ||
                    (it.localPath.isNotBlank() && File(it.localPath).isFile) ||
                    (it.stagingPath.isNotBlank() &&
                        File(it.stagingPath).isFile)
            }
            val vaultable = selectedItems.filter {
                (it.mediaUri.isNotBlank() ||
                    (it.localPath.isNotBlank() &&
                        File(it.localPath).exists()) ||
                    (it.stagingPath.isNotBlank() &&
                        File(it.stagingPath).exists())) &&
                    it.status != DownloadStatus.DOWNLOADING &&
                    it.status != DownloadStatus.CONVERTING }
            Row(Modifier.fillMaxWidth().background(P.CrystalBar)
                .background(Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color.Transparent)))
                .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = allVisibleSelected, onCheckedChange = { checked ->
                    UiFeedback.light()
                    selectedIds = if (checked) selectedIds + visible.map { it.id }
                        else selectedIds - visible.map { it.id }.toSet()
                }, colors = CheckboxDefaults.colors(checkedColor = P.Accent,
                    uncheckedColor = Color.White, checkmarkColor = Color.White))
                Text("${selectedIds.size} " + tr("محدد"), color = Color.White,
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Spacer(Modifier.weight(1f))
                @Composable
                fun action(icon: ImageVector, label: String, enabled: Boolean,
                           danger: Boolean = false, onClick: () -> Unit) {
                    Box(Modifier.size(40.dp).clip(CircleShape)
                        .clickable(enabled = enabled) { onClick() },
                        contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = label,
                            tint = when { !enabled -> Color(0x55FFFFFF)
                                danger -> Color(0xFFFF8A80); else -> Color.White },
                            modifier = Modifier.size(21.dp))
                    }
                }
                action(Icons.Default.Pause, tr("إيقاف مؤقت"), canPause) {
                    selectedItems.filter { rowActionFor(it.status) == RowAction.PAUSE }
                        .forEach { Engine.pause(it.id) }
                }
                action(Icons.Default.PlayArrow, tr("بدء / استئناف"), canStart) {
                    selectedItems.filter { rowActionFor(it.status) == RowAction.RESUME }
                        .forEach { Engine.start(it.id) }
                }
                action(Icons.Default.Share, tr("مشاركة"), shareable.isNotEmpty()) {
                    shareFiles(context, shareable)
                }
                action(Icons.Default.Lock, tr("إخفاء بالخزنة"), vaultable.isNotEmpty()) {
                    if (vaultable.all { it.hiddenInVault })
                        vaultable.forEach { Engine.moveFromVault(it.id) }
                    else vaultable.filter { !it.hiddenInVault }
                        .forEach { Engine.moveToVault(it.id) }
                    exitSelection()
                }
                action(Icons.Default.Delete, tr("حذف"), selectedIds.isNotEmpty(),
                    danger = true) { deleteSelectedOpen = true }
                action(Icons.Default.Close, tr("إلغاء التحديد"), true) { exitSelection() }
            }
        } else {
        // Text tabs with gold underline, exactly like the reference.
        Row(Modifier.fillMaxWidth().background(P.CrystalBar)
            .background(Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color.Transparent)))
            .horizontalScroll(rememberScrollState())) {
            tabs.forEach { entry ->
                val selected = entry.label == tab
                Column(Modifier.clickable { UiFeedback.light(); tab = entry.label }
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${tr(entry.label)} (${entry.count})",
                        color = if (selected) Color.White else Color(0x99FFFFFF),
                        fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1)
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.width(64.dp).height(3.dp).clip(CircleShape)
                        .background(if (selected) Color(0xFFF2C14E) else Color.Transparent))
                }
            }
        }
        }
        if (loading && items.isEmpty()) {
            SkeletonRows()
        } else if (visible.isEmpty()) {
            PrismEmptyState(icon = Icons.Default.Download,
                title = tr("لا توجد تنزيلات مطابقة"),
                body = tr("أضف رابط HTTP أو FTP أو magnet أو ملف .torrent لبدء تنزيل فعلي."),
                action = { PrismPrimaryButton(tr("إضافة تنزيل"), onClick = onAdd, icon = Icons.Default.Add) })
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(visible, key = { it.id }) { item ->
                    Box(Modifier.animateItem()) {
                    DownloadRow(item = item,
                        selectionMode = selectionMode,
                        selected = item.id in selectedIds,
                        onLongClick = {
                            selectionMode = true
                            selectedIds = selectedIds + item.id
                        },
                        onClick = {
                            if (selectionMode) {
                                selectedIds = toggleSelection(selectedIds, item.id)
                            }
                            // Completed file: tap opens it directly.
                            // Paused/failed/running: tap shows details + error.
                            else if (item.status == DownloadStatus.COMPLETED &&
                                !File(item.localPath).isDirectory) openFile(context, item)
                            else onDetails(item.id)
                        },
                        onDetails = { onDetails(item.id) })
                    }
                }
                item { Spacer(Modifier.height(110.dp)) }
            }
        }
    }
    if (deleteSelectedOpen) {
        AlertDialog(
            onDismissRequest = { deleteSelectedOpen = false },
            containerColor = P.Overlay, shape = RoundedCornerShape(16.dp),
            title = { Text(tr("حذف المحدد") + " (${selectedIds.size})", color = P.Text1,
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("احذف المحدد من القائمة فقط، أو احذف ملفاته من الجهاز أيضاً نهائياً."),
                        color = P.Text3, fontSize = 12.sp)
                    TextButton(onClick = {
                        deleteSelectedOpen = false
                        selectedIds.forEach { Engine.remove(it, deleteFile = false) }
                        exitSelection()
                    }) { Text(tr("حذف من القائمة"), color = P.Accent, fontSize = 13.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteSelectedOpen = false
                    UiFeedback.deleteWarning()
                    selectedIds.forEach { Engine.remove(it, deleteFile = true) }
                    exitSelection()
                }) { Text(tr("حذف الملفات أيضاً"), color = P.Danger, fontSize = 13.sp) }
            },
            dismissButton = {
                TextButton(onClick = { deleteSelectedOpen = false }) {
                    Text(tr("إلغاء"), color = P.Text2, fontSize = 13.sp) }
            }
        )
    }
}

@Composable
private fun MenuLabel(text: String) {
    Text(text, color = P.Text3, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
}

@Composable
private fun PrismMenuItem(
    label: String, icon: ImageVector? = null, checked: Boolean = false,
    danger: Boolean = false, onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(label, fontSize = 14.sp, maxLines = 1,
            color = when { danger -> P.Danger; checked -> P.Accent; else -> P.Text1 },
            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal) },
        leadingIcon = icon?.let {
            { Icon(it, contentDescription = null, tint = if (danger) P.Danger else P.Text2,
                modifier = Modifier.size(18.dp)) } },
        trailingIcon = if (checked) {
            { Icon(Icons.Default.CheckCircle, contentDescription = null, tint = P.Accent,
                modifier = Modifier.size(16.dp)) } } else null,
        colors = MenuDefaults.itemColors(textColor = P.Text1,
            leadingIconColor = P.Text2, trailingIconColor = P.Accent),
        onClick = { UiFeedback.light(); onClick() }
    )
}

@Composable
private fun ToolbarMenu(
    icon: @Composable () -> Unit,
    onExpandedChange: (Boolean) -> Unit = {},
    content: @Composable (close: () -> Unit) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    fun setExpanded(value: Boolean) {
        expanded = value
        onExpandedChange(value)
    }
    Box {
        Box((if (P.themeDef.original) Modifier.size(40.dp).clip(CircleShape)
                .background(if (expanded) P.AccentSoft else Color.Transparent)
            else Modifier.size(36.dp).clip(P.IconShape)
                .then(if (expanded) Modifier.background(P.AccentSoft) else Modifier.background(P.IconTileBrush))
                .border(P.RimWidth, P.IconRim, P.IconShape))
            .clickable { if (!P.themeDef.original) UiFeedback.light(); setExpanded(true) },
            contentAlignment = Alignment.Center) { icon() }
        DropdownMenu(expanded = expanded, onDismissRequest = { setExpanded(false) },
            modifier = Modifier.background(P.Overlay).background(P.CrystalGlass)
                .border(1.dp, P.CrystalRim, RoundedCornerShape(10.dp))) {
            content { setExpanded(false) }
        }
    }
}

private fun durationText(millis: Long): String {
    if (millis <= 0) return "—"
    val seconds = millis / 1000
    val h = seconds / 3600; val m = (seconds % 3600) / 60; val s = seconds % 60
    val clock = when {
        h > 0 -> String.format(Locale.US, "%dh%02dm%02ds", h, m, s)
        m > 0 -> String.format(Locale.US, "%dm%02ds", m, s)
        else -> String.format(Locale.US, "%ds", s)
    }
    return "\u202A$clock\u202C"
}

private fun typeIcon(category: String): ImageVector = when (category) {
    "فيديو" -> Icons.Default.Movie
    "صوت" -> Icons.Default.MusicNote
    "صور" -> Icons.Default.ImageIcon
    "أرشيف" -> Icons.Default.Archive
    "مستندات" -> Icons.Default.Description
    "تطبيقات" -> Icons.Default.Smartphone
    "ترجمة" -> Icons.Default.Subtitles
    "تورنت" -> Icons.Default.Download
    else -> Icons.Default.Download
}

private fun statusIcon(status: DownloadStatus): ImageVector = when (status) {
    DownloadStatus.DOWNLOADING -> Icons.Default.Download
    DownloadStatus.CONVERTING -> Icons.Default.MusicNote
    DownloadStatus.COMPLETED -> Icons.Default.CheckCircle
    DownloadStatus.PAUSED -> Icons.Default.PauseCircleOutline
    DownloadStatus.FAILED, DownloadStatus.CANCELLED -> Icons.Default.ErrorOutline
    DownloadStatus.SCHEDULED -> Icons.Default.Schedule
    DownloadStatus.QUEUED -> Icons.Default.HourglassEmpty
}

/** Trailing row action: pause lines while running/queued, play triangle to resume. */
internal enum class RowAction { PAUSE, RESUME, NONE }

internal fun rowActionFor(status: DownloadStatus): RowAction = when (status) {
    DownloadStatus.DOWNLOADING, DownloadStatus.CONVERTING, DownloadStatus.QUEUED -> RowAction.PAUSE
    DownloadStatus.PAUSED, DownloadStatus.FAILED, DownloadStatus.CANCELLED,
    DownloadStatus.SCHEDULED -> RowAction.RESUME
    DownloadStatus.COMPLETED -> RowAction.NONE
}

/** Every option the row three-dots menu can offer. */
internal enum class RowMenuOption {
    OPEN, SHARE, PAUSE, CANCEL, START, RETRY, RESTART_TORRENT, UPDATE_LINK,
    RENAME, COPY_LINK, DETAILS, VAULT, DELETE_FROM_LIST, DELETE_FILE
}

/**
 * Three-dots options for a row, by state. The dots themselves are always
 * shown in every state (failed included); this only decides which options
 * the menu carries. Failed rows always get update-link, retry, details,
 * copy-link and both deletes.
 */
internal fun rowMenuOptions(
    status: DownloadStatus, isTorrent: Boolean, hasFile: Boolean
): List<RowMenuOption> {
    val options = mutableListOf<RowMenuOption>()
    if (hasFile) { options += RowMenuOption.OPEN; options += RowMenuOption.SHARE }
    when (status) {
        DownloadStatus.DOWNLOADING, DownloadStatus.CONVERTING -> {
            options += RowMenuOption.PAUSE; options += RowMenuOption.CANCEL
        }
        DownloadStatus.QUEUED -> {
            options += RowMenuOption.PAUSE; options += RowMenuOption.CANCEL
        }
        DownloadStatus.PAUSED, DownloadStatus.FAILED,
        DownloadStatus.CANCELLED, DownloadStatus.SCHEDULED -> {
            options += RowMenuOption.START; options += RowMenuOption.RETRY
        }
        DownloadStatus.COMPLETED -> {}
    }
    // A torrent that keeps dying while checking its leftovers gets a
    // clean start: wipe its partial data and add it again.
    if (isTorrent && status != DownloadStatus.COMPLETED) {
        options += RowMenuOption.RESTART_TORRENT
    }
    if (status != DownloadStatus.COMPLETED && !isTorrent) options += RowMenuOption.UPDATE_LINK
    options += RowMenuOption.RENAME
    options += RowMenuOption.COPY_LINK
    options += RowMenuOption.DETAILS
    if (hasFile && status != DownloadStatus.DOWNLOADING &&
        status != DownloadStatus.CONVERTING) options += RowMenuOption.VAULT
    options += RowMenuOption.DELETE_FROM_LIST
    options += RowMenuOption.DELETE_FILE
    return options
}

/**
 * Compact row, reference arrangement: type icon left, name + (Resume: Yes/No),
 * second line percent | size ... status ... duration, three dots / round play
 * at the right edge, and the row background fills with progress.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadRow(
    item: DownloadItem, onClick: () -> Unit, onDetails: () -> Unit = onClick,
    selectionMode: Boolean = false, selected: Boolean = false,
    onLongClick: () -> Unit = {}
) {
    val context = LocalContext.current
    var menuOpen by remember(item.id) { mutableStateOf(false) }
    var updateLinkOpen by remember(item.id) { mutableStateOf(false) }
    var renameOpen by remember(item.id) { mutableStateOf(false) }
    var deleteFileOpen by remember(item.id) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()
        .background(if (selected) P.Accent.copy(alpha = 0.16f) else Color.Transparent)
        .combinedClickable(onClick = { UiFeedback.light(); onClick() },
            onLongClick = { UiFeedback.light(); onLongClick() })) {
        // Progress fill behind the whole row.
        if (item.progress > 0f && item.status != DownloadStatus.COMPLETED) {
            Box(Modifier.matchParentSize()) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(item.progress.coerceIn(0f, 1f))
                    .background(P.Accent.copy(alpha = 0.20f)))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (selectionMode) {
                Box(Modifier.size(26.dp).clip(CircleShape)
                    .background(if (selected) P.Accent else Color.Transparent)
                    .border(2.dp, if (selected) P.Accent else P.Text3, CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (selected) Icon(Icons.Default.Check,
                        contentDescription = tr("محدد"), tint = Color.White,
                        modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(10.dp))
            }
            Icon(typeIcon(item.category), contentDescription = item.category,
                tint = P.typeColor(item.category), modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.fileName, color = P.Text1, fontSize = 15.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text(tr(" (استئناف: "), color = P.Text2, fontSize = 14.sp, maxLines = 1)
                    Text(if (item.supportsRange) tr("نعم") else tr("لا"),
                        color = if (item.supportsRange) P.Success else P.Danger,
                        fontSize = 14.sp, maxLines = 1)
                    Text(")", color = P.Text2, fontSize = 14.sp, maxLines = 1)
                }
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(Format.percent(item.progress) + " | " +
                        Format.bytes(if (item.totalBytes > 0) item.totalBytes else item.downloadedBytes),
                        color = P.Text2, fontSize = 13.sp, maxLines = 1)
                    Spacer(Modifier.weight(1f))
                    Text(when {
                            item.isTorrent && item.isActive ->
                                statusLabel(item.status) + " " + Format.speed(item.speedBytesPerSec) +
                                    " • " + tr("${item.torrentPeers} نظير / ${item.torrentSeeds} بذرة")
                            item.isActive -> statusLabel(item.status) + " " + Format.speed(item.speedBytesPerSec)
                            else -> statusLabel(item.status)
                        }, color = P.Text2, fontSize = 13.sp, maxLines = 1)
                    Spacer(Modifier.width(18.dp))
                    Text(when {
                            item.isActive -> Format.eta(item)
                            // Frozen active-download time: failed,
                            // paused and cancelled rows stop counting.
                            else -> durationText(item.elapsedActiveMillis())
                        }, color = P.Text2, fontSize = 13.sp, maxLines = 1)
                }
                if (item.error.isNotBlank()) {
                    Text(item.error, color = P.Danger, fontSize = 11.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(6.dp))
            // Round action before the three dots: pause lines while the
            // download runs, circle + play triangle to resume it.
            when (rowActionFor(item.status)) {
                RowAction.PAUSE -> Box(Modifier.size(38.dp).clip(CircleShape)
                    .border(2.dp, P.Text2, CircleShape)
                    .clickable { Engine.pause(item.id) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Pause, contentDescription = tr("إيقاف مؤقت"),
                        tint = P.Text1, modifier = Modifier.size(20.dp))
                }
                RowAction.RESUME -> Box(Modifier.size(38.dp).clip(CircleShape)
                    .border(2.dp, P.Text2, CircleShape)
                    .clickable { Engine.start(item.id) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.PlayArrow, contentDescription = tr("بدء / استئناف"),
                        tint = P.Text1, modifier = Modifier.size(20.dp))
                }
                RowAction.NONE -> {}
            }
            Box {
                    Box(Modifier.size(36.dp).clip(CircleShape).clickable { menuOpen = true },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.MoreVert, contentDescription = tr("خيارات"),
                            tint = P.Text2, modifier = Modifier.size(20.dp))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false },
                        modifier = Modifier.background(P.Overlay).background(P.CrystalGlass)
                            .border(1.dp, P.CrystalRim, RoundedCornerShape(10.dp))) {
                        // The three dots stay in every state; options follow
                        // the state (failed rows keep update-link/delete).
                        val hasFile = item.mediaUri.isNotBlank() ||
                            (item.localPath.isNotBlank() &&
                                java.io.File(item.localPath).exists()) ||
                            (item.stagingPath.isNotBlank() &&
                                java.io.File(item.stagingPath).exists())
                        rowMenuOptions(item.status, item.isTorrent, hasFile).forEach { option ->
                            when (option) {
                                RowMenuOption.OPEN -> PrismMenuItem(tr("فتح"), Icons.Default.FolderOpen) {
                                    menuOpen = false; openFile(context, item) }
                                RowMenuOption.SHARE -> PrismMenuItem(tr("مشاركة"), Icons.Default.Share) {
                                    menuOpen = false; shareFile(context, item) }
                                RowMenuOption.PAUSE -> PrismMenuItem(tr("إيقاف مؤقت"), Icons.Default.Pause) {
                                    menuOpen = false; Engine.pause(item.id) }
                                RowMenuOption.CANCEL -> PrismMenuItem(tr("إلغاء"), Icons.Default.Stop) {
                                    menuOpen = false; Engine.cancel(item.id) }
                                RowMenuOption.START -> PrismMenuItem(tr("بدء / استئناف"), Icons.Default.PlayArrow) {
                                    menuOpen = false; Engine.start(item.id) }
                                RowMenuOption.RETRY -> PrismMenuItem(tr("إعادة المحاولة"), Icons.Default.Refresh) {
                                    menuOpen = false; Engine.retry(item.id) }
                                RowMenuOption.RESTART_TORRENT -> PrismMenuItem(
                                    tr("ابدأ من جديد"), Icons.Default.Refresh, danger = true) {
                                    menuOpen = false; Engine.restartTorrent(item.id) }
                                RowMenuOption.UPDATE_LINK -> PrismMenuItem(tr("تحديث الرابط"), Icons.Default.Link) {
                                    menuOpen = false; updateLinkOpen = true }
                                RowMenuOption.RENAME -> PrismMenuItem(tr("إعادة تسمية"), Icons.Default.Edit) {
                                    menuOpen = false; renameOpen = true }
                                RowMenuOption.COPY_LINK -> PrismMenuItem(tr("نسخ الرابط"), Icons.Default.ContentCopy) {
                                    menuOpen = false
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cb.setPrimaryClip(ClipData.newPlainText("download", item.url))
                                    Engine.showMessage(tr("نُسخ الرابط"))
                                }
                                RowMenuOption.DETAILS -> PrismMenuItem(tr("التفاصيل"), Icons.Default.Description) {
                                    menuOpen = false; onDetails() }
                                RowMenuOption.VAULT -> PrismMenuItem(
                                    if (item.hiddenInVault) tr("إخراج من الخزنة") else tr("إخفاء بالخزنة"),
                                    Icons.Default.Lock) {
                                    menuOpen = false
                                    if (item.hiddenInVault) {
                                        if (!vaultAccessBlocked(item)) Engine.moveFromVault(item.id)
                                    } else Engine.moveToVault(item.id)
                                }
                                RowMenuOption.DELETE_FROM_LIST -> PrismMenuItem(
                                    tr("حذف من القائمة"), Icons.Default.Delete, danger = true) {
                                    menuOpen = false; Engine.remove(item.id, deleteFile = false) }
                                RowMenuOption.DELETE_FILE -> PrismMenuItem(
                                    tr("حذف التنزيل والملف"), Icons.Default.Delete, danger = true) {
                                    menuOpen = false; deleteFileOpen = true }
                            }
                        }
                    }
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(P.Divider))
    if (updateLinkOpen) {
        var newUrl by remember(item.id) { mutableStateOf(item.url) }
        AlertDialog(
            onDismissRequest = { updateLinkOpen = false },
            containerColor = P.Overlay, shape = RoundedCornerShape(16.dp),
            title = { Text(tr("تحديث رابط منتهي"), color = P.Text1, fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("الصق رابطاً جديداً لنفس الملف، وسيكمل التنزيل من نفس الموضع بدون إعادة من الصفر."),
                        color = P.Text3, fontSize = 12.sp)
                    PrismTextField(newUrl, { newUrl = it }, tr("الرابط الجديد"),
                        Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    updateLinkOpen = false; Engine.updateUrlAndResume(item.id, newUrl)
                }) { Text(tr("تحديث الرابط والاستئناف"), color = P.Accent, fontSize = 13.sp) }
            },
            dismissButton = {
                TextButton(onClick = { updateLinkOpen = false }) {
                    Text(tr("إلغاء"), color = P.Text2, fontSize = 13.sp) }
            }
        )
    }
    if (renameOpen) {
        var newName by remember(item.id) { mutableStateOf(item.fileName) }
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            containerColor = P.Overlay, shape = RoundedCornerShape(16.dp),
            title = { Text(tr("إعادة تسمية"), color = P.Text1, fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold) },
            text = {
                PrismTextField(newName, { newName = it }, tr("اسم الملف"),
                    Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(onClick = {
                    renameOpen = false; Engine.rename(item.id, newName)
                }) { Text(tr("حفظ"), color = P.Accent, fontSize = 13.sp) }
            },
            dismissButton = {
                TextButton(onClick = { renameOpen = false }) {
                    Text(tr("إلغاء"), color = P.Text2, fontSize = 13.sp) }
            }
        )
    }
    if (deleteFileOpen) {
        AlertDialog(
            onDismissRequest = { deleteFileOpen = false },
            containerColor = P.Overlay, shape = RoundedCornerShape(16.dp),
            title = { Text(tr("حذف التنزيل والملف"), color = P.Text1, fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold) },
            text = {
                Text(tr("سيُحذف التنزيل وملفه من الجهاز نهائياً."),
                    color = P.Text3, fontSize = 12.sp)
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteFileOpen = false
                    UiFeedback.deleteWarning()
                    Engine.remove(item.id, deleteFile = true)
                }) { Text(tr("حذف"), color = P.Danger, fontSize = 13.sp) }
            },
            dismissButton = {
                TextButton(onClick = { deleteFileOpen = false }) {
                    Text(tr("إلغاء"), color = P.Text2, fontSize = 13.sp) }
            }
        )
    }
}

/** Prism input: sunken bg, 8dp radius, subtle border, accent focus ring. */
@Composable
private fun PrismTextField(
    value: String, onValueChange: (String) -> Unit, label: String,
    modifier: Modifier = Modifier, singleLine: Boolean = true, minLines: Int = 1,
    leadingIcon: ImageVector? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    // Inside the field instead of floating on the border: a floating label
    // needs room above the field's top edge, which a 56dp bar does not
    // have, so it spilled out and got clipped (Jaafar, 2026-12-29).
    labelInside: Boolean = false
) {
    val labelContent: @Composable () -> Unit = { Text(label, fontSize = 12.sp) }
    val hintContent: @Composable () -> Unit = {
        Text(label, fontSize = 13.sp, color = P.Text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier,
        label = if (labelInside) null else labelContent,
        placeholder = if (labelInside) hintContent else null,
        singleLine = singleLine, minLines = minLines,
        leadingIcon = leadingIcon?.let {
            { Icon(it, contentDescription = null, tint = P.Text3, modifier = Modifier.size(17.dp)) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (password) PasswordVisualTransformation()
            else androidx.compose.ui.text.input.VisualTransformation.None,
        shape = RoundedCornerShape(8.dp),
        textStyle = TextStyle(color = P.Text1, fontSize = 13.sp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = P.InputBg, unfocusedContainerColor = P.InputBg,
            focusedBorderColor = P.Accent, unfocusedBorderColor = P.BorderDefault,
            focusedLabelColor = P.Accent, unfocusedLabelColor = P.Text3, cursorColor = P.Accent)
    )
}


/** Key/value row with divider (Prism .kv__row). */
@Composable
private fun KvRow(label: String, value: String, valueColor: Color = P.Text2) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = P.Text3, fontSize = 12.5.sp, modifier = Modifier.width(110.dp), maxLines = 1)
        Text(value, color = valueColor, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(P.Divider))
}

@Composable
private fun DetailsDialog(item: DownloadItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var newUrl by remember(item.id) { mutableStateOf(item.url) }
    var delayMinutes by remember { mutableStateOf("60") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = P.Overlay,
        shape = RoundedCornerShape(16.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FileTile(typeIcon(item.category), item.category, size = 34.dp)
                Spacer(Modifier.width(10.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        item.fileName, color = P.Text1, fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        text = {
            Column(
                Modifier.height(540.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PrismProgress(item.progress, item.status, height = 6.dp)
                Spacer(Modifier.height(8.dp))
                KvRow(tr("الحالة"), statusLabel(item.status), P.statusColor(item.status))
                KvRow(tr("التقدم"), Format.percent(item.progress) + " • " +
                    Format.bytes(item.downloadedBytes) + " / " + Format.bytes(item.totalBytes))
                KvRow(tr("السرعة"), Format.speed(item.speedBytesPerSec) + tr(" • متبقي ") + Format.eta(item))
                KvRow(tr("الاتصالات"), "${item.connections} • Range: ${if (item.supportsRange) "مدعوم" else "غير مؤكد"}")
                KvRow(tr("الطابور"), "${tr(item.queue)} • ${tr(item.category)}")
                if (item.isTorrent) {
                    KvRow(tr("الأقران / البذور"), "${item.torrentPeers} / ${item.torrentSeeds}")
                    KvRow(tr("سرعة الرفع"), Format.speed(item.torrentUploadSpeedBps))
                    if (item.torrentInfoHash.isNotBlank()) {
                        KvRow("Info Hash", item.torrentInfoHash)
                    }
                }
                KvRow(tr("أُنشئ"), dateText(item.createdAt))
                KvRow(tr("مدة التنزيل"), durationText(item.elapsedActiveMillis()))
                if (item.scheduledAt > 0) KvRow(tr("مجدول"), dateText(item.scheduledAt))
                if (item.localPath.isNotBlank()) KvRow(tr("المسار"), item.localPath)
                if (item.error.isNotBlank()) KvRow(tr("الخطأ"), item.error, P.Danger)
                if (item.segmentProgress.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Overline(tr("أجزاء التنزيل — خريطة الاتصالات"))
                    Spacer(Modifier.height(8.dp))
                    // Connection lanes: spectrum colour per segment (Prism .lane)
                    val maxSeg = item.segmentProgress.maxOrNull()?.coerceAtLeast(1L) ?: 1L
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            item.segmentProgress.forEachIndexed { index, bytes ->
                                val color = P.Spectrum[index % P.Spectrum.size]
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        String.format(Locale.US, "%02d", index + 1),
                                        color = P.Text3, fontSize = 10.5.sp,
                                        modifier = Modifier.width(22.dp), maxLines = 1
                                    )
                                    Box(
                                        Modifier.weight(1f).height(7.dp)
                                            .clip(RoundedCornerShape(4.dp)).background(P.TrackBg)
                                    ) {
                                        Box(
                                            Modifier.fillMaxHeight()
                                                .fillMaxWidth((bytes.toFloat() / maxSeg).coerceIn(0f, 1f))
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(color)
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        Format.bytes(bytes), color = P.Text2, fontSize = 10.5.sp,
                                        modifier = Modifier.width(74.dp), maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
                if (item.isTorrent) {
                    Spacer(Modifier.height(14.dp))
                    Overline(tr("ملفات التورنت"))
                    Spacer(Modifier.height(6.dp))
                    if (item.torrentFiles.isEmpty()) {
                        Text(tr("جارٍ جلب بيانات التورنت وقائمة ملفاته…"),
                            color = P.Text3, fontSize = 12.sp)
                    } else {
                        item.torrentFiles.forEachIndexed { index, path ->
                            val selected = item.torrentSelectedFiles.isEmpty() ||
                                index in item.torrentSelectedFiles
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = selected,
                                    onCheckedChange = {
                                        UiFeedback.light()
                                        Engine.setTorrentFileSelected(item.id, index, it)
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = P.AccentSolid,
                                        uncheckedColor = P.BorderStrong,
                                        checkmarkColor = Color.White
                                    )
                                )
                                Column(Modifier.weight(1f)) {
                                    CompositionLocalProvider(
                                        LocalLayoutDirection provides LayoutDirection.Ltr
                                    ) {
                                        Text(path, color = P.Text1, fontSize = 12.5.sp,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text(
                                        Format.bytes(item.torrentFileSizes.getOrNull(index) ?: 0L),
                                        color = P.Text3, fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
                if (!item.isTorrent && item.status != DownloadStatus.COMPLETED) {
                    Spacer(Modifier.height(14.dp))
                    Overline(tr("تحديث رابط منتهي"))
                    Spacer(Modifier.height(6.dp))
                    Text(tr("الصق رابطاً جديداً لنفس الملف، وسيكمل التنزيل من نفس الموضع بدون إعادة من الصفر."),
                        color = P.Text3, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    PrismTextField(newUrl, { newUrl = it }, tr("الرابط الجديد"),
                        Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
                    Spacer(Modifier.height(8.dp))
                    PrismGhostButton(tr("تحديث الرابط والاستئناف"),
                        onClick = { Engine.updateUrlAndResume(item.id, newUrl); onDismiss() },
                        modifier = Modifier.fillMaxWidth())
                }
                if (!item.isTorrent) {
                Spacer(Modifier.height(14.dp))
                Overline(tr("جدولة"))
                Spacer(Modifier.height(6.dp))
                PrismTextField(
                    delayMinutes, { delayMinutes = it.filter { ch -> ch.isDigit() } },
                    tr("بعد كم دقيقة؟"), Modifier.fillMaxWidth(), keyboardType = KeyboardType.Number
                )
                Spacer(Modifier.height(8.dp))
                PrismGhostButton(tr("جدولة عبر WorkManager"), onClick = {
                    val minutes = delayMinutes.toLongOrNull() ?: 0L
                    if (minutes > 0) Engine.schedule(item.id, System.currentTimeMillis() + minutes * 60_000L)
                }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(14.dp))
                Overline(tr("البصمة ${item.checksumAlgorithm}"))
                if (item.expectedChecksum.isNotBlank())
                    Text(tr("المتوقعة: ${item.expectedChecksum}"), fontSize = 11.sp, color = P.Text3)
                if (item.actualChecksum.isNotBlank())
                    Text(tr("الفعلية: ${item.actualChecksum}"), fontSize = 11.sp, color = P.Info)
                Spacer(Modifier.height(6.dp))
                PrismGhostButton(tr("حساب / التحقق من البصمة"),
                    onClick = { Engine.verifyChecksum(item.id) }, modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrismGhostButton(tr("فتح"), onClick = { openFile(context, item) },
                        icon = Icons.Default.FolderOpen, modifier = Modifier.weight(1f))
                    PrismGhostButton(tr("مشاركة"), onClick = { shareFile(context, item) },
                        icon = Icons.Default.Share, modifier = Modifier.weight(1f))
                    PrismGhostButton(
                        if (item.hiddenInVault) tr("إخراج من الخزنة") else tr("إخفاء بالخزنة"),
                        onClick = {
                            if (item.hiddenInVault) {
                                if (!vaultAccessBlocked(item)) Engine.moveFromVault(item.id)
                            } else {
                                Engine.moveToVault(item.id)
                                onDismiss()
                            }
                        },
                        icon = Icons.Default.Lock, modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                PrismGhostButton(tr("حذف التنزيل والملف"),
                    onClick = { Engine.remove(item.id, deleteFile = true); onDismiss() },
                    icon = Icons.Default.Delete, danger = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(tr("إغلاق"), color = P.Accent, fontSize = 13.sp) }
        }
    )
}

@Composable
private fun TitleRow(title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, color = P.Text1, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, color = P.Text3, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun SpeedCard(items: List<DownloadItem>) {
    val samples = remember { mutableStateListOf<Float>() }
    var peak by remember { mutableStateOf(0L) }
    val totalSpeed = items.filter { it.isActive }.sumOf { it.speedBytesPerSec }
    LaunchedEffect(Unit) {
        while (true) {
            val now = Engine.items.value.filter { it.isActive }.sumOf { it.speedBytesPerSec }
            samples.add(now.toFloat())
            if (samples.size > 60) samples.removeAt(0)
            if (now > peak) peak = now
            delay(1000)
        }
    }
    val speedText = Format.speed(totalSpeed).trim('‪', '‬')
    val num = speedText.substringBefore(' ').ifBlank { "0" }
    val unit = speedText.substringAfter(' ', "B/s")
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
        .clip(RoundedCornerShape(11.dp)).background(P.ControlBg)
        .border(1.dp, P.BorderSubtle, RoundedCornerShape(11.dp))
        .padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Overline(tr("السرعة الكلية"))
            Spacer(Modifier.weight(1f))
            StatusDot(if (totalSpeed > 0) P.Accent else P.Neutral, live = totalSpeed > 0)
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(if (totalSpeed > 0) num else "0", color = P.Text1, fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                Spacer(Modifier.width(4.dp))
                Text(unit, color = P.Text2, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(bottom = 3.dp), maxLines = 1)
            }
            Sparkline(if (samples.size > 1) samples.toList() else listOf(0f, 0f))
        }
        Row(Modifier.fillMaxWidth()) {
            Text(tr("جارٍ ${items.count { it.isActive }}"), color = P.Text3, fontSize = 11.sp, maxLines = 1)
            Spacer(Modifier.weight(1f))
            Text(tr("الأقصى ") + Format.speed(peak), color = P.Text3, fontSize = 11.sp, maxLines = 1)
        }
    }
}

@Composable
private fun QueuesScreen(items: List<DownloadItem>, onAdd: () -> Unit) {
    val queues = items.groupBy { it.queue }.toSortedMap()
    Column(Modifier.fillMaxSize()) {
        TitleRow(tr("الطوابير"), tr("بدء وإيقاف وحذف كل طابور • الجدولة الفردية من التفاصيل"))
        if (queues.isEmpty()) {
            PrismEmptyState(
                icon = Icons.Default.QueueMusic,
                title = tr("لا توجد طوابير بعد"),
                body = tr("أضف تنزيلاً واختر اسم طابور له."),
                action = { PrismPrimaryButton(tr("إضافة تنزيل"), onClick = onAdd, icon = Icons.Default.Add) }
            )
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(queues.entries.toList(), key = { it.key }) { (queue, queueItems) ->
                    val activeCount = queueItems.count { it.isActive }
                    val totalBytes = queueItems.sumOf { it.totalBytes.coerceAtLeast(0) }
                    val doneBytes = queueItems.sumOf { it.downloadedBytes.coerceAtLeast(0) }
                    Column(Modifier.fillMaxWidth().panel().padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.QueueMusic, contentDescription = null,
                                tint = if (activeCount > 0) P.Accent else P.Text3,
                                modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(queue, color = P.Text1, fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
                            if (activeCount > 0) {
                                StatusDot(P.Accent, live = true)
                                Spacer(Modifier.width(6.dp))
                                Text(tr("$activeCount جارٍ"), color = P.Accent, fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                            } else {
                                CountPill(queueItems.size)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            tr("${queueItems.size} عنصر • ") +
                                tr("${queueItems.count { it.status == DownloadStatus.SCHEDULED }} مجدول • ") +
                                tr("${queueItems.count { it.status == DownloadStatus.COMPLETED }} مكتمل • ") +
                                Format.bytes(doneBytes),
                            color = P.Text3, fontSize = 11.5.sp, maxLines = 1
                        )
                        if (totalBytes > 0) {
                            Spacer(Modifier.height(10.dp))
                            PrismProgress(
                                (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f),
                                if (activeCount > 0) DownloadStatus.DOWNLOADING else DownloadStatus.PAUSED
                            )
                        }
                        if (queueItems.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            queueItems.take(5).forEach { item ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StatusDot(P.statusColor(item.status), live = item.isActive, size = 5.dp)
                                    Spacer(Modifier.width(8.dp))
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Text(
                                            item.fileName, color = P.Text2, fontSize = 12.sp,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        Format.percent(item.progress), color = P.Text3,
                                        fontSize = 11.5.sp, maxLines = 1
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(P.Divider))
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrismGhostButton(tr("بدء الطابور"), onClick = { Engine.startAll(queue) },
                                icon = Icons.Default.PlayArrow, modifier = Modifier.weight(1f))
                            PrismGhostButton(tr("إيقافه"), onClick = { Engine.pauseAll(queue) },
                                icon = Icons.Default.Pause, modifier = Modifier.weight(1f))
                            PrismGhostButton(tr("حذف عناصره"),
                                onClick = { Engine.removeAll(queue, deleteFiles = false) },
                                icon = Icons.Default.Delete, danger = true, modifier = Modifier.weight(1f))
                        }
                    }
                }
                item { Spacer(Modifier.height(90.dp)) }
            }
        }
    }
}

@Composable
private fun StatsScreen(items: List<DownloadItem>) {
    val loading by Engine.loading.collectAsState()
    if (loading && items.isEmpty()) {
        SkeletonStats()
        return
    }
    val completed = items.filter { it.status == DownloadStatus.COMPLETED }
    val byCategory = items.groupBy { it.category }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TitleRow(tr("الإحصائيات"), tr("نظرة عامة على التنزيلات والسرعة"))
        SpeedCard(items)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StatTile(tr("كل التنزيلات"), items.size.toString(), Modifier.weight(1f))
            StatTile(tr("مكتمل"), completed.size.toString(), Modifier.weight(1f), P.Success)
            StatTile(tr("جارٍ"), items.count { it.isActive }.toString(), Modifier.weight(1f), P.Accent)
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StatTile(tr("نُزّل فعلياً"),
                Format.bytes(items.sumOf { it.downloadedBytes.coerceAtLeast(0) }), Modifier.weight(1f))
            StatTile(tr("سرعة حالية"),
                Format.speed(items.filter { it.isActive }.sumOf { it.speedBytesPerSec }),
                Modifier.weight(1f), P.Accent)
            StatTile(tr("فشل / ملغي"),
                items.count {
                    it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
                }.toString(), Modifier.weight(1f), P.Danger)
        }
        Spacer(Modifier.height(18.dp))
        Overline(tr("حسب التصنيف"), Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(8.dp))
        if (byCategory.isEmpty()) {
            Text(tr("لا توجد بيانات بعد"), color = P.Text3, fontSize = 12.5.sp,
                modifier = Modifier.padding(horizontal = 16.dp))
        }
        val maxCat = byCategory.values.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
        Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            byCategory.entries.sortedByDescending { it.value.size }.forEach { (category, list) ->
                Row(
                    Modifier.fillMaxWidth().panel(RoundedCornerShape(10.dp)).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FileTile(typeIcon(category), category, size = 30.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tr(category), color = P.Text1, fontSize = 13.sp,
                                fontWeight = FontWeight.Medium, maxLines = 1)
                            Spacer(Modifier.weight(1f))
                            Text(
                                "${list.size} • " +
                                    Format.bytes(list.sumOf { it.downloadedBytes.coerceAtLeast(0) }),
                                color = P.Text3, fontSize = 11.5.sp, maxLines = 1
                            )
                        }
                        Spacer(Modifier.height(7.dp))
                        Box(
                            Modifier.fillMaxWidth().height(4.dp)
                                .clip(CircleShape).background(P.TrackBg)
                        ) {
                            Box(
                                Modifier.fillMaxHeight()
                                    .fillMaxWidth(list.size.toFloat() / maxCat)
                                    .clip(CircleShape)
                                    .background(P.typeColor(category).copy(alpha = 0.85f))
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Overline(tr("حسب الحالة"), Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(6.dp))
        Column(Modifier.padding(horizontal = 16.dp)) {
            DownloadStatus.values().forEach { status ->
                val count = items.count { it.status == status }
                if (count > 0) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(statusIcon(status), contentDescription = null,
                            tint = P.statusColor(status), modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(9.dp))
                        Text(statusLabel(status), color = P.Text2, fontSize = 12.5.sp,
                            modifier = Modifier.weight(1f), maxLines = 1)
                        CountPill(count, selected = true)
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(P.Divider))
                }
            }
        }
        Spacer(Modifier.height(90.dp))
    }
}

@Composable
private fun SettingsScreen(
    settings: AppSettings,
    items: List<DownloadItem>,
    onNavigate: (Screen) -> Unit,
    onAbout: () -> Unit,
    themesOpen: Boolean = false,
    onThemesOpenChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    var showSendLogsConfirm by remember { mutableStateOf(false) }
    var local by remember(settings) { mutableStateOf(settings) }
    var globalSpeedKb by remember(settings.globalSpeedLimitBps) {
        mutableStateOf(if (settings.globalSpeedLimitBps > 0) (settings.globalSpeedLimitBps / 1024).toString() else "")
    }
    var importText by remember { mutableStateOf("") }
    var vaultPin by remember { mutableStateOf("") }
    var vaultCurrentPin by remember { mutableStateOf("") }
    var vaultUnlocked by remember { mutableStateOf(false) }
    var expandedSections by remember { mutableStateOf(setOf("engine")) }
    val store = remember { Engine.store() }
    DisposableEffect(Unit) {
        onDispose {
            vaultUnlocked = false
            Engine.vaultSessionUnlocked = false
        }
    }
    // vc76: leaving the app while Settings is open used to keep the
    // vault unlocked (onDispose only runs when the screen changes).
    // ON_STOP re-locks it every time the app goes to the background.
    val vaultLifecycle = LocalLifecycleOwner.current
    DisposableEffect(vaultLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                vaultUnlocked = false
                Engine.vaultSessionUnlocked = false
            }
        }
        vaultLifecycle.lifecycle.addObserver(observer)
        onDispose { vaultLifecycle.lifecycle.removeObserver(observer) }
    }
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val granted = runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }.isSuccess
            if (granted) {
                val label = PublicDownloads.treeLabel(uri.toString())
                local = local.copy(
                    customDownloadTreeUri = uri.toString(),
                    customDownloadTreeLabel = label
                )
                Engine.setCustomDownloadPath(uri.toString(), label)
            } else {
                Engine.showMessage(tr("تعذر أخذ إذن دائم للمجلد المختار"))
            }
        }
    }

    fun save(updated: AppSettings) {
        local = updated
        Engine.updateSettings(updated)
    }
    fun toggleSection(key: String) {
        expandedSections = if (key in expandedSections) expandedSections - key
        else expandedSections + key
    }

    // Themes live on their own page (open/close), not stacked in settings.
    androidx.activity.compose.BackHandler(themesOpen) { onThemesOpenChange(false) }
    if (themesOpen) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TbButton(Icons.AutoMirrored.Filled.ArrowBack, tr("رجوع"),
                    onClick = { onThemesOpenChange(false) })
                Spacer(Modifier.width(10.dp))
                Text(tr("السمات"), color = P.Text1, fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                        .background(P.Canvas.copy(alpha = 0.82f))
                        .padding(horizontal = 12.dp, vertical = 8.dp))
                TbButton(Icons.Default.Close, tr("إغلاق"),
                    onClick = { onThemesOpenChange(false) })
            }
            ThemesPicker(
                selectedId = local.themeId, mode = local.themeMode, style = local.themeStyle,
                onSelect = { save(local.copy(themeId = it)) },
                onMode = { save(local.copy(themeMode = it)) },
                onStyle = { save(local.copy(themeStyle = it)) }
            )
            Spacer(Modifier.height(90.dp))
        }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // Title only, no subtitle: the collapsible sections follow.
        Text(
            tr("الإعدادات"), color = P.Text1, fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
        )

        SettingsSection(tr("المحرك"), "engine" in expandedSections, { toggleSection("engine") }) {
            SettingSliderRow(tr("تنزيلات متزامنة"), "${local.maxConcurrent} / 30",
                local.maxConcurrent.toFloat(), 1f..30f, 28) {
                save(local.copy(maxConcurrent = it.toInt().coerceIn(1, 30)))
            }
            SettingSliderRow(tr("اتصالات افتراضية لكل ملف"), "${local.defaultConnections} / 32",
                local.defaultConnections.toFloat(), 1f..32f, 30) {
                save(local.copy(defaultConnections = it.toInt().coerceIn(1, 32)))
            }
            PrismTextField(
                globalSpeedKb,
                { value ->
                    globalSpeedKb = value.filter { it.isDigit() }
                    save(local.copy(globalSpeedLimitBps = (globalSpeedKb.toLongOrNull() ?: 0L) * 1024L))
                },
                tr("حد السرعة العام KB/s (فارغ/0 = بلا حد)"), Modifier.fillMaxWidth(),
                keyboardType = KeyboardType.Number
            )
            SettingSwitch(tr("Wi-Fi فقط"), local.wifiOnly) { save(local.copy(wifiOnly = it)) }
            SettingSwitch(tr("إعادة محاولة تلقائية"), local.autoRetry) { save(local.copy(autoRetry = it)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismTextField(
                    local.maxRetries.toString(),
                    { save(local.copy(maxRetries = it.filter { ch -> ch.isDigit() }.toIntOrNull()?.coerceIn(0, 100) ?: 0)) },
                    tr("أقصى محاولات"), Modifier.weight(1f), keyboardType = KeyboardType.Number
                )
                PrismTextField(
                    local.retryDelaySeconds.toString(),
                    { save(local.copy(retryDelaySeconds = it.filter { ch -> ch.isDigit() }.toIntOrNull()?.coerceIn(1, 3600) ?: 1)) },
                    tr("تأخير المحاولة/ث"), Modifier.weight(1f), keyboardType = KeyboardType.Number
                )
            }
            PrismTextField(
                local.downloadFolderName,
                { save(local.copy(downloadFolderName = it)) },
                tr("اسم مجلد التطبيق داخل Download العام"), Modifier.fillMaxWidth()
            )
            Text(
                tr("المسار الحالي: ${Engine.currentDownloadRootLabel()}/<النوع>"),
                color = P.Text3, fontSize = 11.sp, lineHeight = 15.sp
            )
            PrismGhostButton(
                if (local.customDownloadTreeUri.isBlank())
                    tr("اختيار مسار تنزيل من عندي")
                else tr("تغيير مسار التنزيل"),
                onClick = { folderPicker.launch(null) },
                icon = Icons.Default.FolderOpen, modifier = Modifier.fillMaxWidth()
            )
            if (local.customDownloadTreeUri.isNotBlank()) {
                PrismGhostButton(
                    tr("رجوع للمسار الافتراضي Download/TRISM+"),
                    onClick = {
                        local = local.copy(
                            customDownloadTreeUri = "",
                            customDownloadTreeLabel = ""
                        )
                        Engine.clearCustomDownloadPath()
                    },
                    icon = Icons.Default.Folder, modifier = Modifier.fillMaxWidth()
                )
            }
            Text(
                tr("تغيير المسار يرحّل المحتوى المكتمل الموجود للمسار الجديد: نسخ وتحقق حجم أولاً، والقديم بينحذف بس بعد النجاح."),
                color = P.Text3, fontSize = 11.sp, lineHeight = 15.sp
            )
        }

        SettingsSection(tr("طريقة التنزيل والتورنت"), "method" in expandedSections, { toggleSection("method") }) {
            SettingSwitch(tr("تعطيل التصنيف التلقائي"), !local.autoCategorize) {
                save(local.copy(autoCategorize = !it))
            }
            SettingSwitch(tr("دعم التورنت"), local.torrentEnabled) { save(local.copy(torrentEnabled = it)) }
            SettingSwitch(tr("تنزيل متسلسل"), local.sequentialDownload) { save(local.copy(sequentialDownload = it)) }
            SettingSwitch(tr("Wake Lock (منع النوم)"), local.wakeLock) { save(local.copy(wakeLock = it)) }
            SettingSwitch("Wi-Fi Lock", local.wifiLock) { save(local.copy(wifiLock = it)) }
            SettingSwitch(tr("إعادة تشغيل الروابط غير القابلة للاستئناف تلقائياً"), local.restartNonResumable) {
                save(local.copy(restartNonResumable = it))
            }
            PrismTextField(
                if (local.dataLimitMb > 0) local.dataLimitMb.toString() else "",
                { save(local.copy(dataLimitMb = it.filter { ch -> ch.isDigit() }.toLongOrNull() ?: 0L)) },
                tr("حد استخدام البيانات MB (فارغ/0 = بلا حد)"), Modifier.fillMaxWidth(),
                keyboardType = KeyboardType.Number
            )
        }

        SettingsSection(tr("التنبيهات والحافظة"), "alerts" in expandedSections, { toggleSection("alerts") }) {
            SettingSwitch(tr("الإشعارات"), local.notificationsEnabled) { save(local.copy(notificationsEnabled = it)) }
            SettingSwitch(tr("صوت عند الاكتمال"), local.notifySound) { save(local.copy(notifySound = it)) }
            SettingSwitch(tr("اهتزاز عند الاكتمال"), local.notifyVibration) { save(local.copy(notifyVibration = it)) }
            SettingSwitch(tr("الاهتزاز"), local.hapticsEnabled) { save(local.copy(hapticsEnabled = it)) }
            Text(
                tr("الحافظة لا تُقرأ عند فتح التطبيق أبداً؛ تُقرأ فقط عندما تضغط زر اللصق بنفسك."),
                color = P.Text3, fontSize = 12.sp, lineHeight = 17.sp
            )
        }

        SettingsSection(tr("اللغة"), "language" in expandedSections, { toggleSection("language") }) {
            L10n.languages.forEach { (code, name) ->
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .hapticClickable { save(local.copy(language = code)) }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(name, color = P.Text1, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    if (L10n.normalize(local.language) == code) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null,
                            tint = P.Accent, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        SettingsSection(tr("استيراد وتصدير الروابط"), "import" in expandedSections, { toggleSection("import") }) {
            PrismTextField(
                importText, { importText = it }, tr("الصق روابط، كل رابط بسطر أو ضمن نص"),
                Modifier.fillMaxWidth(), singleLine = false, minLines = 3
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismPrimaryButton(tr("استيراد وبدء"), onClick = {
                    val count = Engine.importLinks(importText)
                    Engine.showMessage(tr("استُورد $count رابط"))
                    importText = ""
                }, modifier = Modifier.weight(1f))
                PrismGhostButton(tr("تصدير للحافظة"), onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("download links", Engine.exportLinks()))
                    Engine.showMessage(tr("نُسخت روابط التنزيلات إلى الحافظة"))
                }, modifier = Modifier.weight(1f))
            }
        }

        SettingsSection(tr("الخزنة المخفية"), "vault" in expandedSections, { toggleSection("vault") }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, contentDescription = null,
                    tint = P.Warning, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(9.dp))
                Text(
                    when {
                        vaultUnlocked -> tr("الخزنة محمية بـ PIN. الملفات المخفية: ${items.count { it.hiddenInVault }}")
                        store.hasVaultPin() -> tr("الخزنة محمية بـ PIN. افتحها لعرض الملفات المخفية.")
                        else -> tr("عيّن PIN أولاً، ثم اخفِ ملفاً مكتملاً من تفاصيله.")
                    },
                    color = P.Text2, fontSize = 12.5.sp, lineHeight = 17.sp
                )
            }
            if (store.hasVaultPin()) {
                PrismTextField(
                    vaultCurrentPin, { vaultCurrentPin = it.filter { ch -> ch.isDigit() }.take(12) },
                    tr("PIN الحالي"), Modifier.fillMaxWidth(),
                    keyboardType = KeyboardType.NumberPassword, password = true
                )
            }
            PrismTextField(
                vaultPin, { vaultPin = it.filter { ch -> ch.isDigit() }.take(12) },
                if (store.hasVaultPin()) tr("PIN الجديد") else tr("PIN الخزنة"),
                Modifier.fillMaxWidth(),
                keyboardType = KeyboardType.NumberPassword, password = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismPrimaryButton(
                    if (store.hasVaultPin()) tr("تغيير PIN") else tr("تعيين PIN"),
                    onClick = {
                        if (store.isVaultLocked()) {
                            Engine.showMessage(tr("الخزنة مقفلة مؤقتاً، حاول بعد قليل"))
                        } else if (store.hasVaultPin() && !store.verifyVaultPin(vaultCurrentPin)) {
                            Engine.showMessage(
                                if (store.isVaultLocked()) tr("الخزنة مقفلة مؤقتاً، حاول بعد قليل")
                                else tr("PIN غير صحيح")
                            )
                        } else if (vaultPin.length < 4) {
                            Engine.showMessage(tr("اختر PIN من 4 أرقام على الأقل"))
                        } else {
                            store.setVaultPin(vaultPin)
                            vaultUnlocked = true
                            Engine.vaultSessionUnlocked = true
                            vaultPin = ""
                            vaultCurrentPin = ""
                            Engine.showMessage(tr("حُفظ PIN الخزنة"))
                        }
                    }, modifier = Modifier.weight(1f)
                )
                PrismGhostButton(tr("فتح الخزنة"), onClick = {
                    if (store.isVaultLocked()) {
                        vaultUnlocked = false
                        Engine.vaultSessionUnlocked = false
                        Engine.showMessage(tr("الخزنة مقفلة مؤقتاً، حاول بعد قليل"))
                    } else {
                        vaultUnlocked = store.verifyVaultPin(
                            if (store.hasVaultPin()) vaultCurrentPin else vaultPin
                        )
                        Engine.vaultSessionUnlocked = vaultUnlocked
                        Engine.showMessage(
                            when {
                                vaultUnlocked -> tr("فُتحت الخزنة")
                                store.isVaultLocked() -> tr("الخزنة مقفلة مؤقتاً، حاول بعد قليل")
                                else -> tr("PIN غير صحيح")
                            }
                        )
                    }
                }, modifier = Modifier.weight(1f))
            }
            if (vaultUnlocked) {
                val hidden = items.filter { it.hiddenInVault }
                if (hidden.isEmpty()) Text(tr("لا توجد ملفات مخفية"), color = P.Text3, fontSize = 12.5.sp)
                hidden.forEach { item ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FileTile(typeIcon(item.category), item.category, size = 28.dp)
                        Spacer(Modifier.width(10.dp))
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(item.fileName, color = P.Text2, fontSize = 12.5.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f))
                        }
                        TextButton(onClick = { openFile(context, item) }) {
                            Text(tr("فتح"), color = P.Accent, fontSize = 12.5.sp)
                        }
                        TextButton(onClick = { Engine.moveFromVault(item.id) }) {
                            Text(tr("إخراج"), color = P.Text2, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }

        // App is the LAST section; inside it About comes before Exit,
        // and Exit is the very last item on the page.
        SettingsSection(tr("التطبيق"), "app" in expandedSections, { toggleSection("app") }) {
            // Original base-theme control, unchanged; themes are an addition below it.
            Overline(tr("ثيم التطبيق"))
            listOf(
                "system" to tr("حسب الجهاز"),
                "light" to tr("فاتح Prism"),
                "dark" to tr("داكن Prism")
            ).forEach { (mode, label) ->
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .hapticClickable { save(local.copy(theme = mode)) }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, color = P.Text1, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    if (P.normalizeTheme(local.theme) == mode) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null,
                            tint = P.Accent, modifier = Modifier.size(20.dp))
                    }
                }
            }
            PrismGhostButton(
                tr("السمات") + " · " + Themes.byId(local.themeId).name,
                onClick = { onThemesOpenChange(true) },
                icon = Icons.Default.Language, modifier = Modifier.fillMaxWidth())
            PrismGhostButton(tr("إرسال سجل للمطور"), onClick = {
                showSendLogsConfirm = true
            }, icon = Icons.Default.Description, modifier = Modifier.fillMaxWidth())
            PrismGhostButton(tr("مشاركة التطبيق"), onClick = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "TRISM+ DOWNLOAD MANAGER") }
                runCatching { context.startActivity(Intent.createChooser(send, tr("مشاركة التطبيق"))) }
            }, icon = Icons.Default.Share, modifier = Modifier.fillMaxWidth())
            PrismGhostButton(tr("Grabber — التقاط ملفات المتصفح"), onClick = {
                onNavigate(Screen.Browser)
            }, icon = Icons.Default.Download, modifier = Modifier.fillMaxWidth())
            PrismGhostButton(tr("الصفحات المحفوظة والمتصفح"), onClick = {
                onNavigate(Screen.Browser)
            }, icon = Icons.Default.Language, modifier = Modifier.fillMaxWidth())
            // Manual in-app update check (auto-check runs on open).
            val updateState by UpdateManager.state.collectAsState()
            Text(
                tr("إصدارك الحالي ${UpdateManager.currentVersion(context).second}"),
                color = P.Text3, fontSize = 12.sp
            )
            PrismGhostButton(
                if (updateState.checking) tr("جارٍ فحص التحديثات…")
                else tr("فحص التحديثات"),
                onClick = { UpdateManager.manualCheck(context) },
                icon = Icons.Default.Refresh, modifier = Modifier.fillMaxWidth()
            )
            PrismGhostButton(tr("حول"), onClick = onAbout,
                icon = Icons.Default.Info, modifier = Modifier.fillMaxWidth())
            PrismGhostButton(tr("خروج"), onClick = {
                (context as? android.app.Activity)?.finish() },
                icon = Icons.Default.PowerSettingsNew, danger = true, modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(90.dp))
    }
    if (showSendLogsConfirm) {
        AlertDialog(
            onDismissRequest = { showSendLogsConfirm = false },
            containerColor = P.Overlay,
            shape = RoundedCornerShape(16.dp),
            title = {
                Text(
                    tr("إرسال سجل للمطور"), color = P.Text1,
                    fontSize = 17.sp, fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    tr("قد تحتوي السجلات على روابط وأسماء ملفات ومعلومات عن الجهاز. سيُرفق ملف مضغوط برسالة إلى ghapep@gmail.com. لن تُرسل الرسالة إلا بعد الضغط على إرسال في تطبيق البريد."),
                    color = P.Text2, fontSize = 13.sp, lineHeight = 18.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showSendLogsConfirm = false
                    if (!Diagnostics.shareLogsToDeveloper(context)) {
                        Engine.showMessage(tr("تعذر تجهيز السجلات أو فتح تطبيق البريد"))
                    }
                }) {
                    Text(tr("فتح تطبيق البريد"), color = P.Accent, fontSize = 14.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSendLogsConfirm = false }) {
                    Text(tr("إلغاء"), color = P.Text2, fontSize = 14.sp)
                }
            }
        )
    }
}

/** Collapsible settings list: tap the header to fold/unfold its settings. */
@Composable
private fun SettingsSection(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .hapticClickable { onToggle() }
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Overline(title, Modifier.weight(1f))
            Icon(
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = if (expanded) tr("طي القائمة") else tr("فتح القائمة"),
                tint = P.Text3, modifier = Modifier.size(20.dp)
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                Modifier.fillMaxWidth().panel().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) { content() }
        }
    }
}

@Composable
private fun SettingSliderRow(
    label: String, valueText: String, value: Float,
    range: ClosedFloatingPointRange<Float>, steps: Int,
    onChange: (Float) -> Unit
) {
    val sliderHaptics = remember { SliderHaptics() }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = P.Text2, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f), maxLines = 1)
            Text(valueText, color = P.Accent, fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Slider(
            value = value,
            onValueChange = { v ->
                sliderHaptics.step(value)
                onChange(v)
            },
            onValueChangeFinished = { sliderHaptics.finish(value) },
            valueRange = range, steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = Color.White, activeTrackColor = P.AccentSolid,
                inactiveTrackColor = P.TrackBg
            )
        )
    }
}

/** Settings row: label + Prism switch (accent-solid on, white thumb). */
@Composable
private fun SettingSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(40.dp).clickable {
            UiFeedback.light(); onCheckedChange(!checked)
        },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = P.Text1, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1)
        Switch(
            checked = checked,
            onCheckedChange = { UiFeedback.light(); onCheckedChange(it) },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White, checkedTrackColor = P.AccentSolid,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = Color.White, uncheckedTrackColor = P.TrackBg,
                uncheckedBorderColor = P.BorderSubtle
            )
        )
    }
}

fun statusLabel(status: DownloadStatus): String = when (status) {
    DownloadStatus.QUEUED -> tr("بالانتظار")
    DownloadStatus.SCHEDULED -> tr("مجدول")
    DownloadStatus.DOWNLOADING -> tr("جارٍ")
    DownloadStatus.CONVERTING -> tr("جارٍ تحويل الصوت")
    DownloadStatus.PAUSED -> tr("متوقف")
    DownloadStatus.COMPLETED -> tr("مكتمل")
    DownloadStatus.FAILED -> tr("فشل")
    DownloadStatus.CANCELLED -> tr("ملغي")
}

private fun dateText(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(millis))

private fun fileUri(context: Context, item: DownloadItem): Uri? {
    // Completed public downloads open/share through their MediaStore
    // URI directly: no copy, and the gallery entry is the same file.
    if (!item.hiddenInVault && item.mediaUri.isNotBlank()) {
        return runCatching { Uri.parse(item.mediaUri) }.getOrNull()
    }
    // Vault files are decrypted/copied to cacheDir/shared first; the
    // FileProvider never exposes the vault directory itself.
    val file = Engine.materializeForOpen(item)
    if (file == null) {
        Engine.showMessage(tr("الملف غير موجود في المسار المحفوظ"))
        return null
    }
    val authority = context.packageName + ".fileprovider"
    return runCatching {
        FileProvider.getUriForFile(context, authority, file)
    }.getOrElse {
        // File lives outside the narrow provider roots (legacy path):
        // copy it into cache/shared and serve that copy instead of
        // widening the provider.
        runCatching {
            val safeId = item.id.filter {
                it.isLetterOrDigit() || it == '-' || it == '_'
            }.ifBlank { "item" }
            val dir = File(
                File(context.cacheDir, "shared"),
                safeId + "-" + java.util.UUID.randomUUID()
            ).apply { mkdirs() }
            val copy = File(dir, FileTypes.sanitize(item.fileName))
            if (file.absolutePath != copy.absolutePath) {
                file.copyTo(copy, overwrite = true)
            }
            Engine.scheduleSharedCleanup(dir)
            FileProvider.getUriForFile(context, authority, copy)
        }.getOrElse {
            Engine.showMessage(tr("تعذر تجهيز الملف للفتح أو المشاركة"))
            null
        }
    }
}

private fun mimeType(item: DownloadItem): String {
    val known = DownloadPaths.mimeType(item.fileName)
    if (known != "application/octet-stream") return known
    val ext = item.fileName.substringAfterLast('.', "").lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
}

/** Materialize (vault decrypt can be slow) off the main thread. */
private fun withFileUris(
    context: Context,
    items: List<DownloadItem>,
    block: (List<Uri>) -> Unit
) {
    Thread {
        val uris = items.mapNotNull { fileUri(context, it) }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            block(uris)
        }
    }.start()
}

private fun vaultAccessBlocked(item: DownloadItem): Boolean {

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Image as ImageIcon
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Screen(val label: String, val icon: ImageVector) {
    Downloads(tr("التنزيلات"), Icons.Default.Download),
    Browser(tr("المتصفح"), Icons.Default.Language),
    Queues(tr("الطوابير"), Icons.Default.QueueMusic),
    Stats(tr("إحصائيات"), Icons.Default.BarChart),
    Settings(tr("الإعدادات"), Icons.Default.Settings),
    About(tr("حول"), Icons.Default.Info)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Same edge-to-edge window on every Android version/device.
        // Insets are then applied exactly once below: the custom
        // TopBar owns the status-bar inset, Scaffold owns the
        // navigation-bar inset for content/FAB/snackbar.
        enableEdgeToEdge()
        Engine.init(this)
        handleIntent(intent)
        setContent { JaafarPrismApp() }
        // Measured after the first frame is drawn, not at onCreate.
        window.decorView.post { runCatching { Diagnostics.logColdStart() } }
        // vc84: one size line per launch, identical in both builds.
        window.decorView.post { Perf.appSize(this) }
        // vc105: while a YouTube session is alive in the WebView, hand it
        // to the extraction service in the background — these cookies
        // expire, so every launch re-sends them. Never blocks the UI.
        window.decorView.post {
            Thread {
                runCatching {
                    if (YouTubeCookies.sessionPresent(this)) {
                        YouTubeCookies.upload(this)
                    }
                }
            }.apply { isDaemon = true; name = "trism-yt-cookies" }.start()
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        // The stall watchdog only reports while the user is actually
        // waiting on the app; this is what tells it so.
        Diagnostics.noteInteraction()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        Engine.init(this)
        // The clipboard is deliberately never read on open/resume.
        // It is read only when the user taps a paste button.
    }

    private fun handleIntent(intent: Intent?) {
        // Update notification tap: re-check and show the update dialog.
        if (intent?.getBooleanExtra(AppUpdate.EXTRA_CHECK_UPDATE, false) == true) {
            intent.removeExtra(AppUpdate.EXTRA_CHECK_UPDATE)
            UpdateManager.manualCheck(this)
            return
        }
        // Only the intent data and EXTRA_TEXT are trusted as link
        // carriers. Other extras / ClipData are ignored, so another
        // app cannot smuggle a link in an unexpected field.
        val candidate = extractSharedUrl(
            listOf(
                intent?.dataString,
                intent?.getStringExtra(Intent.EXTRA_TEXT)
            )
        )
        val dataUri = intent?.data
        val isTorrentFile = dataUri != null &&
            dataUri.scheme == "content" &&
            (intent.type?.contains("bittorrent", true) == true ||
                dataUri.toString().endsWith(".torrent", true))
        if (candidate.isNullOrBlank() && !isTorrentFile) return
        // Exported-activity flood guard.
        if (!ExternalIntents.allow("main")) {
            Engine.showMessage(tr("طلبات خارجية كثيرة، حاول بعد قليل"))
            return
        }
        // A .torrent file opened from a file manager: read it (capped)
        // but start nothing until the user confirms in our dialog.
        if (isTorrentFile && dataUri != null) {
            runCatching {
                val bytes = contentResolver.openInputStream(dataUri)?.use {
                    SecurityPolicy.readLimited(it, 32 * 1024 * 1024)
                }
                if (bytes != null && bytes.isNotEmpty()) {
                    PendingConfirmations.post(
                        PendingConfirmation(
                            torrentBytes = bytes,
                            displayName = dataUri.lastPathSegment
                                ?.substringAfterLast('/')
                                ?: "download.torrent",
                            isTorrent = true
                        )
                    )
                } else {
                    Engine.showMessage(tr("تعذّرت قراءة ملف التورنت"))
                }
            }.onFailure { Engine.showMessage(tr("تعذّرت قراءة ملف التورنت")) }
            return
        }
        if (!candidate.isNullOrBlank()) {
            when {
                candidate.startsWith("magnet:", true) ||
                    candidate.substringBefore('?').endsWith(".torrent", true) -> {
                    // External torrent: confirmation first, always.
                    PendingConfirmations.post(
                        PendingConfirmation(
                            url = candidate,
                            displayName = if (
                                candidate.startsWith("magnet:", true)
                            ) {
                                TorrentManager.magnetName(candidate)
                            } else {
                                FileTypes.fileNameFromUrl(candidate)
                            },
                            isTorrent = true
                        )
                    )
                }
                // External app / browser / direct file link (MediaFire
                // etc.): normal 1DM+-style dialog — file name, link,
                // size, save location, connections, start/cancel.
                // Never the SnapTube music/video list.
                isDirectFileUrl(candidate) ||
                    candidate.startsWith("ftp://", true) ||
                    candidate.startsWith("ftps://", true) -> {
                    IncomingLinks.post(candidate, IncomingSource.EXTERNAL)
                }
                // A video page shared from Facebook/Instagram/etc: open it
                // in the browser and pop the download sheet automatically.
                // The sheet itself is the confirmation before any download.
                else -> IncomingLinks.post(
                    candidate,
                    if (intent?.action == Intent.ACTION_SEND) IncomingSource.SHARE
                    else IncomingSource.VIEW
                )
            }
        }
    }

}

/**
 * Shell layout mirrors the reference arrangement exactly (top bar, text tabs,
 * compact rows, drawer, speed-dial FAB); only shape/colours/edges are Prism.
 * Layout positions are forced LTR to match the reference; labels stay Arabic.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JaafarPrismApp() {
    val context = LocalContext.current
    val items by Engine.items.collectAsState()
    val libraryItems = items.visibleLibrary()
    val settings by Engine.settings.collectAsState()
    val message by Engine.message.collectAsState()
    val incoming by IncomingLinks.pending.collectAsState()
    val pendingConfirmation by PendingConfirmations.pending.collectAsState()
    val updateState by UpdateManager.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var screen by remember { mutableStateOf(Screen.Downloads) }
    var showAdd by remember { mutableStateOf(false) }
    var showTorrent by remember { mutableStateOf(false) }
    var detailsId by remember { mutableStateOf<String?>(null) }
    var category by remember { mutableStateOf("الكل") }
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var themesOpen by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf("الأحدث") }
    var fabOpen by remember { mutableStateOf(false) }
    val drawerState = androidx.compose.material3.rememberDrawerState(androidx.compose.material3.DrawerValue.Closed)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    // Haptics (spec §1): the helper drives the real window view, so any
    // screen can fire the light/success/warning patterns.
    val hapticRootView = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(hapticRootView) {
        Haptics.attach(hapticRootView)
        onDispose { Haptics.attach(null) }
    }
    // A download that finishes anywhere in the app shows «اكتمل التنزيل»
    // with the success haptic on whatever screen is open (spec §2). The
    // first snapshot only seeds the map, so old completed rows are quiet.
    LaunchedEffect(Unit) {
        val known = mutableMapOf<String, DownloadStatus>()
        Engine.items.collect { list ->
            list.forEach { item ->
                val before = known[item.id]
                if (before != null && before != item.status) {
                    when (item.status) {
                        DownloadStatus.COMPLETED -> UiFeedback.completed()
                        DownloadStatus.FAILED -> UiFeedback.failed()
                        else -> {}
                    }
                }
                known[item.id] = item.status
            }
            if (known.size > list.size) {
                val ids = list.map { it.id }.toHashSet()
                known.keys.retainAll(ids)
            }
        }
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val legacyStoragePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) Diagnostics.retryPublicLogs()
    }
    val importFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val bytes = context.contentResolver.openInputStream(uri)?.use {
                            SecurityPolicy.readLimited(it, 2 * 1024 * 1024)
                        } ?: throw IllegalArgumentException("Missing or oversized import file")
                        Engine.importLinks(String(bytes, Charsets.UTF_8))
                    }
                }.onSuccess { count ->
                    Engine.showMessage(tr("استُورد $count رابط من الملف"))
                }.onFailure {
                    Engine.showMessage(tr("تعذّرت قراءة الملف"))
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // Android 10+ publishes through MediaStore with no storage
        // permission. Only Android 8/9 need WRITE_EXTERNAL_STORAGE
        // to write the public Download/TRISM+ folder directly.
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            legacyStoragePermission.launch(
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
        }
    }
    // Quiet update check on open (throttled inside UpdateManager);
    // a newer version raises the dialog + one system notification.
    LaunchedEffect(Unit) { UpdateManager.autoCheck(context) }
    LaunchedEffect(message) {
        if (message.isNotBlank()) {
            snackbar.showSnackbar(message)
            Engine.clearMessage()
        }
    }
    // A shared/copied video link lands straight in the browser, which
    // opens the page and pops the download sheet on its own.
    LaunchedEffect(screen) {
        if (screen != Screen.Downloads && searchOpen) {
            searchOpen = false
            query = ""
            focusManager.clearFocus()
        }
    }
    LaunchedEffect(incoming) {
        val pending = incoming
        if (pending != null && pending.source != IncomingSource.EXTERNAL) {
            screen = Screen.Browser
        }
    }
    androidx.activity.compose.BackHandler(screen != Screen.Downloads || searchOpen) {
        if (searchOpen) {
            searchOpen = false
            query = ""
            focusManager.clearFocus()
        } else {
            screen = if (screen == Screen.About) Screen.Settings else Screen.Downloads
        }
    }

    val systemDark = isSystemInDarkTheme()
    // Auto mode follows each user's clock; re-check every minute so
    // day/night flips at 06:00/18:00 even while the app stays open.
    var themeHour by remember { mutableStateOf(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) }
    LaunchedEffect(settings.themeMode) {
        while (settings.themeMode == "auto") {
            themeHour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            delay(60_000)
        }
    }
    val darkTheme = P.applyThemeSelection(settings.themeId, settings.themeMode, settings.themeStyle, themeHour, settings.theme, systemDark)
    val scheme = if (darkTheme) darkColorScheme(
        primary = P.Accent, onPrimary = Color.White,
        secondary = Color(0xFF2FCBE6), tertiary = Color(0xFFF2C14E),
        background = P.Canvas, surface = P.Base, surfaceVariant = P.Raised,
        onBackground = P.Text1, onSurface = P.Text1, onSurfaceVariant = P.Text2,
        outline = P.BorderDefault, outlineVariant = P.BorderSubtle,
        error = P.Danger
    ) else lightColorScheme(
        primary = P.Accent, onPrimary = Color.White,
        secondary = P.Accent2, tertiary = P.Warning,
        background = P.Canvas, surface = P.Base, surfaceVariant = P.Raised,
        onBackground = P.Text1, onSurface = P.Text1, onSurfaceVariant = P.Text2,
        outline = P.BorderDefault, outlineVariant = P.BorderSubtle,
        error = P.Danger
    )
    CompositionLocalProvider(LocalLayoutDirection provides L10n.direction()) {
        MaterialTheme(colorScheme = scheme) {
            CompositionLocalProvider(LocalLayoutDirection provides L10n.direction()) {
                androidx.compose.material3.ModalNavigationDrawer(
                    drawerState = drawerState,
                    // Jaafar: the drawer must never open from an edge swipe
                    // (it kept popping open while scrolling). It opens only
                    // from its top-bar button; once open, swipe-to-close
                    // stays available because gestures re-enable then.
                    gesturesEnabled = drawerState.isOpen ||
                        drawerState.targetValue == androidx.compose.material3.DrawerValue.Open,
                    drawerContent = {
                        AppDrawer(
                            items = libraryItems, settings = settings, category = category,
                            onCategory = { category = it; screen = Screen.Downloads
                                scope.launch { drawerState.close() } },
                            onNavigate = { screen = it; scope.launch { drawerState.close() } },
                            onSettingsChange = { Engine.updateSettings(it) }
                        )
                    }
                ) {
                    Box(Modifier.fillMaxSize().background(P.Canvas)) {
                        AmbientBackground(Modifier.fillMaxSize())
                        Scaffold(
                            containerColor = Color.Transparent,
                            snackbarHost = {
                                SnackbarHost(snackbar) { data ->
                                    Snackbar(snackbarData = data, containerColor = P.Overlay,
                                        contentColor = P.Text1, shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.padding(horizontal = 14.dp)
                                            .border(1.dp, P.BorderSubtle, RoundedCornerShape(12.dp)))
                                }
                            },
                            topBar = {
                                if (screen != Screen.Browser) TopBar(
                                    screen = screen, sort = sort,
                                    onMenu = { scope.launch { drawerState.open() } },
                                    onSearch = { screen = Screen.Downloads; searchOpen = true },
                                    searchOpen = screen == Screen.Downloads && searchOpen,
                                    query = query,
                                    onQueryChange = { query = it },
                                    onCloseSearch = {
                                        query = ""
                                        searchOpen = false
                                        focusManager.clearFocus()
                                    },
                                    onSort = { sort = it },
                                    onBrowser = { screen = Screen.Browser },
                                    onThemes = { screen = Screen.Settings; themesOpen = true },
                                    onTorrent = { showTorrent = true },
                                    onNavigate = { screen = it },
                                    onAbout = { screen = Screen.About }
                                )
                            },
                            floatingActionButton = {
                                if (screen == Screen.Downloads) SpeedDial(
                                    open = fabOpen,
                                    onToggle = { fabOpen = !fabOpen },
                                    onAddLink = { fabOpen = false; showAdd = true },
                                    onClipboard = {
                                        fabOpen = false
                                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        val text = cb.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                        val count = Engine.importLinks(text)
                                        Engine.showMessage(if (count > 0) tr("استُورد $count رابط من الحافظة") else tr("لا رابط في الحافظة"))
                                    },
                                    onImportFile = { fabOpen = false; importFileLauncher.launch(arrayOf("text/plain", "*/*")) }
                                )
                            }
                        ) { padding ->
                            Column(
                                Modifier.fillMaxSize().padding(padding)
                                    .consumeWindowInsets(padding)
                                    // Keyboard only: content (and the toast)
                                    // stay clear of it. The top inset is NOT
                                    // added here. The top bar paints the status
                                    // area itself (statusBarsPadding), and the
                                    // Scaffold's padding already starts the
                                    // content under it; adding the cutout
                                    // padding here doubled the top inset and
                                    // left a strip of app background under the
                                    // bar after leaving the browser
                                    // (Jaafar, 2026-12-29).
                                    .imePadding()
                            ) {
                                Box(Modifier.weight(1f)) {
                                    when (screen) {
                                        Screen.Downloads -> DownloadsScreen(libraryItems, category, query, sort,
                                            onDetails = { detailsId = it }, onAdd = { showAdd = true })
                                        Screen.Browser -> CompositionLocalProvider(
                                            LocalLayoutDirection provides L10n.direction()) {
                                            BrowserScreen(
                                                incoming = incoming,
                                                onIncomingConsumed = { IncomingLinks.consume(it) },
                                                onBackToDownloads = { screen = Screen.Downloads }
                                            )
                                        }
                                        Screen.Queues -> CompositionLocalProvider(
                                            LocalLayoutDirection provides L10n.direction()) {
                                            QueuesScreen(libraryItems, onAdd = { showAdd = true }) }
                                        Screen.Stats -> CompositionLocalProvider(
                                            LocalLayoutDirection provides L10n.direction()) { StatsScreen(libraryItems) }
                                        Screen.Settings -> CompositionLocalProvider(
                                            LocalLayoutDirection provides L10n.direction()) {
                                            SettingsScreen(
                                                settings, items,
                                                onNavigate = { screen = it },
                                                onAbout = { screen = Screen.About },
                                                themesOpen = themesOpen,
                                                onThemesOpenChange = { themesOpen = it }
                                            ) }
                                        Screen.About -> CompositionLocalProvider(
                                            LocalLayoutDirection provides L10n.direction()) {
                                            AboutScreen(onBack = { screen = Screen.Settings }) }
                                    }
                                    // Search (Jaafar, 2026-12-29): the whole
                                    // top bar turns into the field. While
                                    // nothing is typed, a tap anywhere on the
                                    // screen closes it again and the bar
                                    // returns as it was.
                                    if (screen == Screen.Downloads && searchOpen && query.isBlank()) {
                                        Box(
                                            Modifier.matchParentSize().pointerInput(searchOpen) {
                                                detectTapGestures {
                                                    searchOpen = false
                                                    focusManager.clearFocus()
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        // Bottom task messages (spec §2): one pill, over
                        // every screen, above the navigation bar.
                        TrismToastHost()
                    }
                }
            }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides L10n.direction()) {
    // External direct download: normal 1DM+-style dialog over the app.
    incoming?.takeIf { it.source == IncomingSource.EXTERNAL }?.let { link ->
        DownloadFileDialogScreen(
            pageUrl = link.url,
            onClose = { IncomingLinks.consume(link) },
            onOpenInBrowser = { target ->
                IncomingLinks.consume(link)
                screen = Screen.Browser
                IncomingLinks.post(target.ifBlank { link.url }, IncomingSource.VIEW)
            },
            onDownloadStarted = { label ->
                IncomingLinks.consume(link)
                Engine.showMessage(tr("بدأ التنزيل: $label"))
            }
        )
    }
    if (updateState.showDialog && updateState.available != null) {
        UpdateDialog(updateState)
    }
    pendingConfirmation?.let { confirmation ->
        AlertDialog(
            onDismissRequest = { PendingConfirmations.consume(confirmation) },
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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr("وصل هذا التورنت من خارج التطبيق. لن يبدأ أي تنزيل إلا بموافقتك."),
                        color = P.Text2, fontSize = 13.sp, lineHeight = 18.sp
                    )
                    Text(
                        confirmation.displayName,
                        color = P.Text1, fontSize = 13.sp, lineHeight = 18.sp
                    )
                    confirmation.url?.let { url ->
                        CompositionLocalProvider(
                            LocalLayoutDirection provides LayoutDirection.Ltr
                        ) {
                            Text(
                                url, color = P.Text3, fontSize = 11.sp,
                                lineHeight = 15.sp, maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    PendingConfirmations.consume(confirmation)
                    val bytes = confirmation.torrentBytes
                    if (bytes != null) {
                        // Verifying a .torrent runs off the main thread
                        // now; it reports its own result when done.
                        Engine.addTorrentBytes(bytes, confirmation.displayName)
                    } else if (!confirmation.url.isNullOrBlank()) {
                        Engine.add(confirmation.url)
                        Engine.showMessage(tr("أُضيف التورنت إلى التنزيلات"))
                    }
                }) {
                    Text(tr("بدء التنزيل"), color = P.Accent, fontSize = 14.sp)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { PendingConfirmations.consume(confirmation) }
                ) {
                    Text(tr("إلغاء"), color = P.Accent, fontSize = 14.sp)
                }
            }
        )
    }
    if (showAdd) {
        // Internal add-download: the exact same 1DM+-arrangement dialog
        // as external downloads (one shared dialog, never two).
        DownloadFileDialogScreen(
            pageUrl = null,
            onClose = { showAdd = false },
            onOpenInBrowser = { target ->
                showAdd = false
                screen = Screen.Browser
                if (target.isNotBlank()) {
                    IncomingLinks.post(target, IncomingSource.VIEW)
                }
            },
            onDownloadStarted = { label ->
                showAdd = false
                Engine.showMessage(tr("بدأ التنزيل: $label"))
            }
        )
    }
    if (showTorrent) TorrentDialog(onDismiss = { showTorrent = false })
    detailsId?.let { id ->
        items.firstOrNull {
            it.id == id && (!it.hiddenInVault || Engine.vaultSessionUnlocked)
        }?.let { item ->
            DetailsDialog(item = item, onDismiss = { detailsId = null })
        }
    }
    }
}

@Composable
private fun MagnetIcon() {
    Canvas(Modifier.size(21.dp)) {
        val w = size.width; val h = size.height
        val stroke = w * 0.20f
        drawArc(color = Color.White, startAngle = 0f, sweepAngle = 180f, useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, h * 0.28f),
            size = androidx.compose.ui.geometry.Size(w - stroke, h * 0.72f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
        drawLine(Color.White, androidx.compose.ui.geometry.Offset(stroke / 2, h * 0.05f),
            androidx.compose.ui.geometry.Offset(stroke / 2, h * 0.42f), strokeWidth = stroke)
        drawLine(Color.White, androidx.compose.ui.geometry.Offset(w - stroke / 2, h * 0.05f),
            androidx.compose.ui.geometry.Offset(w - stroke / 2, h * 0.42f), strokeWidth = stroke)
    }
}

@Composable
private fun TopBar(
    screen: Screen, sort: String, onMenu: () -> Unit, onSearch: () -> Unit,
    onSort: (String) -> Unit, onBrowser: () -> Unit, onTorrent: () -> Unit,
    onThemes: () -> Unit = {},
    onNavigate: (Screen) -> Unit, onAbout: () -> Unit,
    searchOpen: Boolean = false, query: String = "",
    onQueryChange: (String) -> Unit = {}, onCloseSearch: () -> Unit = {}
) {
    // Custom bar (not Material TopAppBar): pad by the real
    // status-bar/display-cutout inset of THIS device, after the
    // backgrounds so the gradient still fills behind the status
    // bar. statusBarsPadding consumes the inset, and Scaffold
    // measures this taller bar, so content is not padded twice.
    //
    // Search (Jaafar, 2026-12-29): the field is pulled out of the search
    // icon and slides to the far end of the bar, covering it completely,
    // while the logo and every icon fade out with it. Closing plays the
    // same motion backwards.
    val searchProgress by animateFloatAsState(
        targetValue = if (searchOpen) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "search-expand"
    )
    Column(Modifier.fillMaxWidth().background(P.CrystalBar)
        .background(Brush.verticalGradient(listOf(Color(0x59FFFFFF), Color(0x1A2EE6C8), Color.Transparent)))
        .statusBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(56.dp)) {
            if (searchProgress < 0.99f) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 6.dp)
                        .alpha(1f - searchProgress),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TbButton(Icons.Default.Menu, tr("القائمة"), onClick = onMenu, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Image(painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = null, modifier = Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)))
                    Spacer(Modifier.width(8.dp))
                    Text(if (screen == Screen.Downloads) "TRISM+" else tr(screen.label),
                        color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Spacer(Modifier.weight(1f))
                    TbButton(Icons.Default.Search, tr("بحث"), onClick = onSearch, tint = Color.White)
                    ToolbarMenu(icon = { Icon(Icons.Default.Sort, contentDescription = tr("فرز"),
                        tint = Color.White, modifier = Modifier.size(if (P.themeDef.original) 20.dp else 18.dp)) }) { close ->
                        MenuLabel(tr("الترتيب"))
                        listOf("الأحدث", "الأقدم", "الاسم", "الحجم", "التقدم").forEach { value ->
                            PrismMenuItem(tr(value), checked = value == sort) { onSort(value); close() }
                        }
                    }
                    TbButton(Icons.Default.Language, tr("المتصفح"), onClick = onBrowser, tint = Color.White)
                    TbButton(Icons.Default.Palette, tr("السمات"), onClick = onThemes, tint = Color.White)
                    Box((if (P.themeDef.original) Modifier.size(40.dp).clip(CircleShape)
                        else Modifier.size(36.dp).clip(P.IconShape)
                            .background(P.IconTileBrush)
                            .border(P.RimWidth, P.IconRim, P.IconShape))
                        .clickable {
                            UiFeedback.light(); onTorrent()
                        },
                        contentAlignment = Alignment.Center) { MagnetIcon() }
                    OverflowMenu(onNavigate, onAbout)
                }
            }
            if (searchProgress > 0.01f) {
                val searchFocus = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    delay(80)
                    runCatching { searchFocus.requestFocus() }
                }
                // The X is fixed in the menu button's place (the layout
                // START corner) and never moves. The field is anchored at
                // the layout END, the side the toolbar icons live on, and
                // grows from there towards the X until it reaches it. The
                // magnifier itself travels from its toolbar slot to the END
                // corner, then the field unrolls from it towards the X
                // (Jaafar, 2026-12-29). Nothing is hardcoded to a physical
                // side: Arabic (RTL) and English (LTR) mirror each other.
                Box(
                    Modifier.align(Alignment.CenterStart)
                        .padding(start = 6.dp)
                        .alpha(searchProgress)
                ) {
                    TbButton(Icons.Default.Close, tr("إغلاق البحث"),
                        onClick = onCloseSearch, tint = Color.White)
                }
                Box(
                    Modifier.fillMaxSize().padding(start = 46.dp, end = 6.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    PrismTextField(
                        query, onQueryChange, tr("بحث بالاسم أو الرابط"),
                        Modifier.fillMaxWidth(searchProgress).alpha(searchProgress)
                            .focusRequester(searchFocus),
                        labelInside = true
                    )
                }
                // The magnifier slides from its slot among the toolbar icons
                // to the END corner: 156dp is the width of the buttons that
                // sit between it and that corner (sort 40 + globe 36 +
                // magnet 40 + overflow 40). offset() follows the layout
                // direction, so it slides right in English and left in
                // Arabic without a hardcoded side.
                Box(
                    Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)
                        .offset(x = 192.dp * -(1f - searchProgress))
                        .alpha(searchProgress),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Search, contentDescription = tr("بحث"),
                        tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(P.GradientPrism))
    }
}

@Composable
private fun OverflowMenu(onNavigate: (Screen) -> Unit, onAbout: () -> Unit) {
    val context = LocalContext.current
    var level by remember { mutableStateOf(0) } // 0 root, 1 action, 2 other
    ToolbarMenu(icon = { Icon(Icons.Default.MoreVert, contentDescription = tr("المزيد"),
        tint = Color.White, modifier = Modifier.size(if (P.themeDef.original) 20.dp else 18.dp)) },
        onExpandedChange = { if (!it) level = 0 }) { close ->
        when (level) {
            1 -> {
                PrismMenuItem(tr("رجوع"), Icons.AutoMirrored.Filled.ArrowBack) { level = 0 }
                MenuLabel(tr("إجراء"))
                PrismMenuItem(tr("بدء الكل"), Icons.Default.PlayArrow) { Engine.startAll(); level = 0; close() }
                PrismMenuItem(tr("إيقاف الكل"), Icons.Default.Pause) { Engine.pauseAll(); level = 0; close() }
                PrismMenuItem(tr("حذف الكل"), Icons.Default.Delete, danger = true) {
                    Engine.removeAll(deleteFiles = false); level = 0; close() }
                PrismMenuItem(tr("حذف المكتمل"), Icons.Default.Delete) {
                    Engine.items.value.visibleLibrary()
                        .filter { it.status == DownloadStatus.COMPLETED }
                        .forEach { Engine.remove(it.id, deleteFile = false) }
                    level = 0; close() }
                PrismMenuItem(tr("حذف ملفات الأجزاء المتبقية"), Icons.Default.Delete) {
                    Engine.deleteOrphanParts(); level = 0; close() }
                PrismMenuItem(tr("استيراد تنزيلات"), Icons.Default.FolderOpen) {
                    onNavigate(Screen.Settings); level = 0; close() }
            }
            2 -> {
                PrismMenuItem(tr("رجوع"), Icons.AutoMirrored.Filled.ArrowBack) { level = 0 }
                MenuLabel(tr("أشياء أخرى"))
                PrismMenuItem(tr("معاينة فيديو"), Icons.Default.Movie) {
                    val video = Engine.items.value.visibleLibrary().firstOrNull {
                        it.status == DownloadStatus.COMPLETED && it.category == "فيديو"
                    }
                    if (video != null) openFile(context, video)
                    else Engine.showMessage(tr("لا يوجد فيديو مكتمل لمعاينته"))
                    level = 0; close()
                }
                PrismMenuItem(tr("تنزيل دفعة"), Icons.Default.Download) { onNavigate(Screen.Settings); level = 0; close() }
                PrismMenuItem(tr("تصدير روابط التنزيل"), Icons.Default.Share) {
                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("links", Engine.exportLinks()))
                    Engine.showMessage(tr("نُسخت الروابط إلى الحافظة")); level = 0; close() }
                PrismMenuItem(tr("مدير كلمات المرور"), Icons.Default.Lock) { onNavigate(Screen.Settings); level = 0; close() }
                PrismMenuItem(tr("معلومات التخزين"), Icons.Default.BarChart) { onNavigate(Screen.Stats); level = 0; close() }
                PrismMenuItem(tr("مسح بيانات TRISM+ والكاش"), Icons.Default.Delete, danger = true) {
                    runCatching { android.webkit.CookieManager.getInstance().removeAllCookies(null) }
                    runCatching { android.webkit.WebStorage.getInstance().deleteAllData() }
                    Engine.clearBrowserData()
                    Engine.showMessage(tr("مُسح الكاش وبيانات التصفح"))
                    level = 0; close()
                }
            }
            else -> {
                PrismMenuItem(tr("إجراء  ›"), Icons.Default.PlayArrow) { level = 1 }
                PrismMenuItem(tr("أشياء أخرى  ›"), Icons.Default.MoreVert) { level = 2 }
                PrismMenuItem(tr("مكان التنزيل"), Icons.Default.Folder) { onNavigate(Screen.Settings); close() }
                PrismMenuItem(tr("إدارة فلاتر حجب الإعلانات"), Icons.Default.FilterList) { onNavigate(Screen.Browser); close() }
                PrismMenuItem("Grabber", Icons.Default.Download) { onNavigate(Screen.Browser); close() }
                PrismMenuItem(tr("حد استخدام البيانات"), Icons.Default.BarChart) { onNavigate(Screen.Settings); close() }
                PrismMenuItem(tr("بحث في الإعدادات"), Icons.Default.Search) { onNavigate(Screen.Settings); close() }
                PrismMenuItem(tr("مساعدة"), Icons.Default.Info) { onAbout(); close() }
                PrismMenuItem(tr("تصدير البيانات"), Icons.Default.Share) {
                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("links", Engine.exportLinks()))
                    Engine.showMessage(tr("نُسخت الروابط إلى الحافظة")); close() }
                PrismMenuItem(tr("استيراد البيانات"), Icons.Default.FolderOpen) { onNavigate(Screen.Settings); close() }
                PrismMenuItem(tr("إدارة التبويبات المفتوحة"), Icons.Default.Language) { onNavigate(Screen.Browser); close() }
                PrismMenuItem(tr("الطوابير"), Icons.Default.QueueMusic) { onNavigate(Screen.Queues); close() }
                PrismMenuItem(tr("الإحصائيات"), Icons.Default.BarChart) { onNavigate(Screen.Stats); close() }
                PrismMenuItem(tr("حول"), Icons.Default.Info) { onAbout(); close() }
            }
        }
    }
}

private data class DrawerType(val label: String, val category: String, val icon: ImageVector)
private val drawerTypes get() = listOf(
    DrawerType(tr("الكل"), "الكل", Icons.Default.GridView),
    DrawerType(tr("تورنت"), "تورنت", Icons.Default.Download),
    DrawerType(tr("مضغوط"), "أرشيف", Icons.Default.Archive),
    DrawerType(tr("مستندات"), "مستندات", Icons.Default.Description),
    DrawerType(tr("موسيقى"), "صوت", Icons.Default.MusicNote),
    DrawerType(tr("فيديو"), "فيديو", Icons.Default.Movie),
    DrawerType(tr("ترجمة"), "ترجمة", Icons.Default.Subtitles),
    DrawerType(tr("صور"), "صور", Icons.Default.ImageIcon),
    DrawerType(tr("برامج"), "تطبيقات", Icons.Default.Smartphone),
    DrawerType(tr("أخرى"), "أخرى", Icons.Default.Description)
)

@Composable
private fun AppDrawer(
    items: List<DownloadItem>, settings: AppSettings, category: String,
    onCategory: (String) -> Unit, onNavigate: (Screen) -> Unit,
    onSettingsChange: (AppSettings) -> Unit
) {
    var typesExpanded by remember { mutableStateOf(true) }
    var downloadExpanded by remember { mutableStateOf(true) }
    val concurrentHaptics = remember { SliderHaptics() }
    val connectionsHaptics = remember { SliderHaptics() }
    androidx.compose.material3.ModalDrawerSheet(
        modifier = Modifier.width(300.dp),
        drawerContainerColor = P.Overlay,
        drawerShape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().hapticClickable { onNavigate(Screen.Settings) }
                .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Settings, contentDescription = null, tint = P.Text2,
                    modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(16.dp))
                Text(tr("الإعدادات"), color = P.Text1, fontSize = 16.sp, modifier = Modifier.weight(1f))
                Icon(Icons.Default.QueueMusic, contentDescription = tr("الطوابير"), tint = P.Text2,
                    modifier = Modifier.size(20.dp).hapticClickable { onNavigate(Screen.Queues) })
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(P.Divider))
            Row(Modifier.fillMaxWidth().clickable { UiFeedback.light(); typesExpanded = !typesExpanded }
                .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(tr("الأنواع"), color = P.Text3, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                Icon(
                    if (typesExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (typesExpanded) tr("طي القائمة") else tr("فتح القائمة"),
                    tint = P.Text3, modifier = Modifier.size(18.dp)
                )
            }
            AnimatedVisibility(visible = typesExpanded) {
            Column {
            drawerTypes.forEach { type ->
                val count = if (type.category == "الكل") items.size
                    else items.count { it.category == type.category }
                val selected = category == type.category
                Row(Modifier.fillMaxWidth()
                    .background(if (selected) P.AccentSoft else Color.Transparent)
                    .hapticClickable { onCategory(type.category) }
                    .padding(horizontal = 18.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(type.icon, contentDescription = null,
                        tint = if (selected) P.Accent else P.Text2, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(tr(type.label), color = if (selected) P.Text1 else P.Text2, fontSize = 15.sp)
                    Spacer(Modifier.width(10.dp))
                    Text("($count)", color = P.Text3, fontSize = 14.sp)
                }
            }
            }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(P.Divider))
            Row(Modifier.fillMaxWidth().clickable { UiFeedback.light(); downloadExpanded = !downloadExpanded }
                .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(tr("التنزيل"), color = P.Text3, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                Icon(
                    if (downloadExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (downloadExpanded) tr("طي القائمة") else tr("فتح القائمة"),
                    tint = P.Text3, modifier = Modifier.size(18.dp)
                )
            }
            AnimatedVisibility(visible = downloadExpanded) {
            Column(Modifier.padding(horizontal = 18.dp)) {
                Text(tr("مكان التنزيل"), color = P.Text2, fontSize = 14.sp)
                Text(Engine.currentDownloadRootLabel() + "/<النوع>", color = P.Text3, fontSize = 12.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(14.dp))
                Text(tr("عدد التنزيلات: ${settings.maxConcurrent}"), color = P.Text2, fontSize = 14.sp)
                Slider(
                    value = settings.maxConcurrent.toFloat(),
                    onValueChange = { v ->
                        concurrentHaptics.step(settings.maxConcurrent.toFloat())
                        onSettingsChange(settings.copy(maxConcurrent = v.toInt().coerceIn(1, 30)))
                    },
                    onValueChangeFinished = {
                        concurrentHaptics.finish(settings.maxConcurrent.toFloat())
                    },
                    valueRange = 1f..30f, steps = 28,
                    colors = SliderDefaults.colors(thumbColor = P.Accent, activeTrackColor = P.AccentSolid,
                        inactiveTrackColor = P.TrackBg))
                Text(tr("عدد الأجزاء: ${settings.defaultConnections}"), color = P.Text2, fontSize = 14.sp)
                Slider(
                    value = settings.defaultConnections.toFloat(),
                    onValueChange = { v ->
                        connectionsHaptics.step(settings.defaultConnections.toFloat())
                        onSettingsChange(settings.copy(defaultConnections = v.toInt().coerceIn(1, 32)))
                    },
                    onValueChangeFinished = {
                        connectionsHaptics.finish(settings.defaultConnections.toFloat())
                    },
                    valueRange = 1f..32f, steps = 30,
                    colors = SliderDefaults.colors(thumbColor = P.Accent, activeTrackColor = P.AccentSolid,
                        inactiveTrackColor = P.TrackBg))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("تفعيل حد السرعة"), color = P.Text2, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(checked = settings.globalSpeedLimitBps > 0,
                        onCheckedChange = { on ->
                            UiFeedback.light()
                            onSettingsChange(settings.copy(
                                globalSpeedLimitBps = if (on) 512L * 1024 else 0L)) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White,
                            checkedTrackColor = P.AccentSolid, uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = P.TrackBg, uncheckedBorderColor = P.BorderSubtle))
                }
                Text(tr("حد سرعة التنزيل: ") +
                    if (settings.globalSpeedLimitBps > 0) Format.speed(settings.globalSpeedLimitBps) else "MAX",
                    color = P.Text3, fontSize = 13.sp)
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth().hapticClickable { onNavigate(Screen.Browser) }
                    .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Language, contentDescription = null, tint = P.Text2,
                        modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(tr("المتصفح"), color = P.Text2, fontSize = 15.sp)
                }
                Row(Modifier.fillMaxWidth().hapticClickable { onNavigate(Screen.Stats) }
                    .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.BarChart, contentDescription = null, tint = P.Text2,
                        modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(tr("الإحصائيات"), color = P.Text2, fontSize = 15.sp)
                }
                Spacer(Modifier.height(24.dp))
            }
            }
        }
    }
}

@Composable
private fun SpeedDial(open: Boolean, onToggle: () -> Unit, onAddLink: () -> Unit,
                      onClipboard: () -> Unit, onImportFile: () -> Unit) {
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (open) {
            SpeedDialItem(tr("استيراد من ملف نصي"), Icons.Default.Description, Color(0xFF2EE6C8), onImportFile)
            SpeedDialItem(tr("من الحافظة"), Icons.Default.ContentPaste, Color(0xFF38BDF8), onClipboard)
            SpeedDialItem(tr("إضافة رابط"), Icons.Default.Add, Color(0xFF7C5CFF), onAddLink)
        }
        Box(Modifier.size(60.dp)
            .shadow(12.dp, CircleShape, clip = false,
                ambientColor = P.AccentSolid.copy(alpha = 0.6f), spotColor = P.AccentSolid.copy(alpha = 0.6f))
            .clip(CircleShape).background(P.Crystal)
            .background(Brush.verticalGradient(listOf(Color(0x66FFFFFF), Color.Transparent)))
            .border(1.dp, P.CrystalRim, CircleShape)
            .clickable { UiFeedback.light(); onToggle() }, contentAlignment = Alignment.Center) {
            Icon(if (open) Icons.Default.Close else Icons.Default.Add,
                contentDescription = tr("إضافة"), tint = Color.White, modifier = Modifier.size(28.dp))
        }
    }
}

@Composable
private fun SpeedDialItem(label: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.clip(RoundedCornerShape(6.dp)).background(color)
            .clickable { UiFeedback.light(); onClick() }.padding(horizontal = 14.dp, vertical = 9.dp)) {
            Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
        Spacer(Modifier.width(14.dp))
        Box(Modifier.size(52.dp).shadow(8.dp, CircleShape, clip = false)
            .clip(CircleShape).background(color).clickable { UiFeedback.light(); onClick() },
            contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun TorrentDialog(onDismiss: () -> Unit) {
    var link by remember { mutableStateOf("") }
    var fileBytes by remember { mutableStateOf<ByteArray?>(null) }
    var fileName by remember { mutableStateOf("") }
    val context = LocalContext.current
    val browse = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use {
                    SecurityPolicy.readLimited(it, 32 * 1024 * 1024)
                }
                if (bytes == null || bytes.isEmpty() || bytes.size > 32 * 1024 * 1024) {
                    Engine.showMessage(tr("ملف التورنت غير صالح أو كبير جداً"))
                } else {
                    fileBytes = bytes
                    fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "download.torrent"
                    link = ""
                }
            }.onFailure { Engine.showMessage(tr("تعذّرت قراءة ملف التورنت")) }
        }
    }
    AlertDialog(onDismissRequest = onDismiss, containerColor = P.Overlay,
        shape = RoundedCornerShape(16.dp),
        title = { Text(tr("إضافة تورنت"), color = P.Text1, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    PrismTextField(link, { link = it; fileBytes = null; fileName = "" },
                        tr("رابط Magnet أو رابط ملف .torrent"),
                        Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
                }
                if (fileBytes != null) {
                    Text(tr("الملف المختار: $fileName"), color = P.Accent,
                        fontSize = 12.5.sp, lineHeight = 17.sp)
                }
                Text(tr("يبدأ التنزيل فوراً، ويمكنك اختيار الملفات من تفاصيل التورنت بعد وصول بياناته."),
                    color = P.Text3, fontSize = 12.sp, lineHeight = 17.sp)
            }
        },
        confirmButton = {
            TextButton(
                enabled = link.isNotBlank() || fileBytes != null,
                onClick = {
                    val bytes = fileBytes
                    if (bytes != null) {
                        // Verification is async; it reports its own result.
                        Engine.addTorrentBytes(bytes, fileName.ifBlank { "download.torrent" })
                    } else {
                        Engine.add(link.trim())
                        Engine.showMessage(tr("أُضيف التورنت إلى التنزيلات"))
                    }
                    onDismiss()
                }
            ) {
                Text(tr("بدء التنزيل"),
                    color = if (link.isBlank() && fileBytes == null) P.TextDisabled else P.Accent,
                    fontSize = 14.sp)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { browse.launch(arrayOf("*/*")) }) {
                    Text(tr("تصفح ملف .torrent"), color = P.Accent, fontSize = 14.sp) }
                TextButton(onClick = onDismiss) { Text(tr("إلغاء"), color = P.Accent, fontSize = 14.sp) }
            }
        })
}

/**
 * Update sheet (Jaafar, 2026-12-29): the update message now rises from
 * the bottom of the screen in the app's own colours and glass instead of
 * sitting in the middle of it. Same behaviour as the old dialog: «لاحقاً»
 * snoozes this version for a day, «تحديث الآن» starts the resumable,
 * hash-verified download, and it cannot be dismissed mid-download.
 * Dismissed by swiping down, tapping the scrim, or the back button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpdateDialog(state: UpdateUiState) {
    val context = LocalContext.current
    val info = state.available ?: return
    val currentName = remember { UpdateManager.currentVersion(context).second }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var notesOpen by remember(info.versionCode) { mutableStateOf(false) }
    // A sheet settling into place is a touch confirmation (spec §1).
    LaunchedEffect(info.versionCode) { UiFeedback.light() }
    ModalBottomSheet(
        // Swipe / scrim / back close the sheet without postponing;
        // only «لاحقاً» snoozes this version (Jaafar, 2026-12-29).
        onDismissRequest = { if (!state.downloading) UpdateManager.hideSheet() },
        sheetState = sheetState,
        containerColor = P.Overlay,
        contentColor = P.Text1,
        scrimColor = Color(0xB3000000),
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = P.Text3) }
    ) {
        Column(
            Modifier.fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(16.dp))
                        .background(P.ControlBg)
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        tr("تحديث متوفر"), color = P.Text1,
                        fontSize = 18.sp, fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "TRISM+ ${info.versionName}", color = P.Text2, fontSize = 13.sp
                    )
                }
            }
            Text(
                tr("إصدارك الحالي $currentName. التحديث يثبّت فوق الحالي وبياناتك وتنزيلاتك تبقى كما هي."),
                color = P.Text2, fontSize = 13.sp, lineHeight = 18.sp
            )
            if (info.notes.isNotBlank()) {
                // «ما الجديد» (Jaafar, 2026-12-21): small expandable
                // section so the user sees in 1-2 sentences what
                // was fixed/added and decides whether to update.
                Row(
                    Modifier.fillMaxWidth()
                        .clickable { UiFeedback.light(); notesOpen = !notesOpen }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        tr("ما الجديد"), color = P.Accent,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        if (notesOpen) Icons.Filled.KeyboardArrowUp
                        else Icons.Filled.KeyboardArrowDown,
                        contentDescription = tr("ما الجديد"),
                        tint = P.Accent, modifier = Modifier.size(20.dp)
                    )
                }
                AnimatedVisibility(visible = notesOpen) {
                    Text(
                        info.notes.take(300), color = P.Text1,
                        fontSize = 13.sp, lineHeight = 18.sp
                    )
                }
            }
            if (info.sizeBytes > 0) {
                Text(
                    tr("حجم التحديث: ${Format.bytes(info.sizeBytes)}"),
                    color = P.Text3, fontSize = 12.sp
                )
            }
            if (state.needsInstallPermission) {
                Text(
                    tr("أندرويد يطلب مرة واحدة السماح لـ TRISM+ بتثبيت التحديثات. افتح الإعدادات وفعّل السماح، ثم ارجع واضغط تحديث الآن."),
                    color = P.Warning, fontSize = 12.5.sp, lineHeight = 17.sp
                )
            }
            if (state.downloading) {
                if (state.progressPercent >= 0) {
                    LinearProgressIndicator(
                        progress = { state.progressPercent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = P.Accent, trackColor = P.BorderSubtle
                    )
                    Text(
                        tr("جارٍ تنزيل التحديث… ${state.progressPercent}%"),
                        color = P.Text2, fontSize = 12.5.sp
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = P.Accent, trackColor = P.BorderSubtle
                    )
                    Text(tr("جارٍ تنزيل التحديث…"), color = P.Text2, fontSize = 12.5.sp)
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state.needsInstallPermission) {
                    PrismPrimaryButton(
                        tr("فتح الإعدادات"),
                        { UpdateManager.openInstallPermissionSettings(context) },
                        enabled = !state.downloading
                    )
                } else {
                    PrismPrimaryButton(
                        tr("تحديث الآن"),
                        { UpdateManager.startUpdate(context) },
                        enabled = !state.downloading
                    )
                }
                if (!state.downloading) {
                    PrismGhostButton(tr("لاحقاً"), { UpdateManager.snooze(context) })
                }
            }
        }
    }
}

/** Separate About page: app, owner and website (opened from Settings > App). */
@Composable
private fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TbButton(Icons.AutoMirrored.Filled.ArrowBack, tr("رجوع"), onClick = onBack)
            Spacer(Modifier.width(8.dp))
            Text(tr("حول"), color = P.Text1, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(
            Modifier.fillMaxWidth().panel(RoundedCornerShape(16.dp)).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(84.dp).clip(RoundedCornerShape(20.dp))
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text("TRISM+ DOWNLOAD MANAGER", color = P.Text1, fontSize = 17.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Text(
                tr("الإصدار ${UpdateManager.currentVersion(context).second}"),
                color = P.Text3, fontSize = 13.sp
            )
            Box(Modifier.fillMaxWidth().height(2.dp).clip(CircleShape).background(P.GradientPrism))
        }
        Column(
            Modifier.fillMaxWidth().panel(RoundedCornerShape(16.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Overline(tr("المالك"))
            Text("Jaafar ai", color = P.Text1,
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Overline(tr("الموقع"))
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    "jaafarai.cv",
                    color = P.Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://jaafarai.cv"))
                            )
                        }.onFailure { Engine.showMessage(tr("تعذر فتح الموقع")) }
                    }.padding(vertical = 6.dp)
                )
            }
        }
        Column(
            Modifier.fillMaxWidth().panel(RoundedCornerShape(16.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                tr("محرك التورنت: FrostWire jlibtorrent برخصة MIT."),
                color = P.Text3, fontSize = 12.5.sp, lineHeight = 18.sp
            )
            Text(tr("نزّل فقط المحتوى الذي تملك حق تنزيله."), color = P.Warning, fontSize = 12.5.sp)
        }
        Spacer(Modifier.height(40.dp))
    }
}

/** Toggle one id in the selection set (long-press enters, taps toggle). */
internal fun toggleSelection(selected: Set<String>, id: String): Set<String> =
    if (id in selected) selected - id else selected + id

private data class DownloadTab(val label: String, val count: Int, val matches: (DownloadItem) -> Boolean)

/**
 * Skeleton placeholders (Jaafar, 2026-12-29): the first frame shows the
 * shape of the screen in the app's own colours instead of an empty page,
 * and it is replaced by the real list as soon as the saved items land.
 */
@Composable
private fun SkeletonBlock(modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(P.Raised))
}

@Composable
private fun SkeletonRows() {
    Column(Modifier.fillMaxSize()) {
        repeat(7) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SkeletonBlock(Modifier.size(38.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SkeletonBlock(Modifier.fillMaxWidth(0.72f).height(11.dp))
                    SkeletonBlock(Modifier.fillMaxWidth(0.42f).height(9.dp))
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(P.Divider))
        }
    }
}

@Composable
private fun SkeletonStats() {
    Column(
        Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SkeletonBlock(Modifier.fillMaxWidth().height(96.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SkeletonBlock(Modifier.weight(1f).height(64.dp))
            SkeletonBlock(Modifier.weight(1f).height(64.dp))
            SkeletonBlock(Modifier.weight(1f).height(64.dp))
        }
        SkeletonBlock(Modifier.fillMaxWidth().height(56.dp))
        SkeletonBlock(Modifier.fillMaxWidth().height(56.dp))
        SkeletonBlock(Modifier.fillMaxWidth().height(56.dp))
    }
}

@Composable
private fun DownloadsScreen(
    items: List<DownloadItem>, category: String, query: String, sort: String,
    onDetails: (String) -> Unit, onAdd: () -> Unit
) {
    val context = LocalContext.current
    val loading by Engine.loading.collectAsState()
    var tab by remember { mutableStateOf("الكل") }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var deleteSelectedOpen by remember { mutableStateOf(false) }
    fun exitSelection() { selectionMode = false; selectedIds = emptySet() }
    androidx.activity.compose.BackHandler(selectionMode) { exitSelection() }
    LaunchedEffect(items) {
        val alive = items.map { it.id }.toSet()
        if (!alive.containsAll(selectedIds)) selectedIds = selectedIds intersect alive
    }
    val tabs = listOf(
        DownloadTab("الكل", items.size) { true },
        DownloadTab("جارٍ", items.count {
            it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.SCHEDULED || it.status == DownloadStatus.PAUSED
        }) {
            it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.SCHEDULED || it.status == DownloadStatus.PAUSED
        },
        DownloadTab("مكتمل", items.count { it.status == DownloadStatus.COMPLETED }) {
            it.status == DownloadStatus.COMPLETED
        },
        DownloadTab("خطأ", items.count {
            it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
        }) {
            it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
        }
    )
    val activeTab = tabs.firstOrNull { it.label == tab } ?: tabs.first()
    val visible = items.filter { item ->
        activeTab.matches(item) &&
            (category == "الكل" || item.category == category) &&
            (query.isBlank() || item.fileName.contains(query, true) || item.url.contains(query, true))
    }.let { filtered ->
        when (sort) {
            "الأقدم" -> filtered.sortedBy { it.createdAt }
            "الاسم" -> filtered.sortedBy { it.fileName.lowercase() }
            "الحجم" -> filtered.sortedByDescending { it.totalBytes }
            "التقدم" -> filtered.sortedByDescending { it.progress }
            else -> filtered.sortedByDescending { it.createdAt }
        }
    }
    val selectedItems = items.filter { it.id in selectedIds }
    Column(Modifier.fillMaxSize().background(P.Base)) {
        if (selectionMode) {
            // Selection action bar replaces the tabs: select-all box + count
            // on one side, actions + delete + close on the other.
            val allVisibleSelected = visible.isNotEmpty() &&
                visible.all { it.id in selectedIds }
            val canPause = selectedItems.any { rowActionFor(it.status) == RowAction.PAUSE }
            val canStart = selectedItems.any { rowActionFor(it.status) == RowAction.RESUME }
            val shareable = selectedItems.filter {
                it.mediaUri.isNotBlank() ||
                    (it.localPath.isNotBlank() && File(it.localPath).isFile) ||
                    (it.stagingPath.isNotBlank() &&
                        File(it.stagingPath).isFile)
            }
            val vaultable = selectedItems.filter {
                (it.mediaUri.isNotBlank() ||
                    (it.localPath.isNotBlank() &&
                        File(it.localPath).exists()) ||
                    (it.stagingPath.isNotBlank() &&
                        File(it.stagingPath).exists())) &&
                    it.status != DownloadStatus.DOWNLOADING &&
                    it.status != DownloadStatus.CONVERTING }
            Row(Modifier.fillMaxWidth().background(P.CrystalBar)
                .background(Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color.Transparent)))
                .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = allVisibleSelected, onCheckedChange = { checked ->
                    UiFeedback.light()
                    selectedIds = if (checked) selectedIds + visible.map { it.id }
                        else selectedIds - visible.map { it.id }.toSet()
                }, colors = CheckboxDefaults.colors(checkedColor = P.Accent,
                    uncheckedColor = Color.White, checkmarkColor = Color.White))
                Text("${selectedIds.size} " + tr("محدد"), color = Color.White,
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Spacer(Modifier.weight(1f))
                @Composable
                fun action(icon: ImageVector, label: String, enabled: Boolean,
                           danger: Boolean = false, onClick: () -> Unit) {
                    Box(Modifier.size(40.dp).clip(CircleShape)
                        .clickable(enabled = enabled) { onClick() },
                        contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = label,
                            tint = when { !enabled -> Color(0x55FFFFFF)
                                danger -> Color(0xFFFF8A80); else -> Color.White },
                            modifier = Modifier.size(21.dp))
                    }
                }
                action(Icons.Default.Pause, tr("إيقاف مؤقت"), canPause) {
                    selectedItems.filter { rowActionFor(it.status) == RowAction.PAUSE }
                        .forEach { Engine.pause(it.id) }
                }
                action(Icons.Default.PlayArrow, tr("بدء / استئناف"), canStart) {
                    selectedItems.filter { rowActionFor(it.status) == RowAction.RESUME }
                        .forEach { Engine.start(it.id) }
                }
                action(Icons.Default.Share, tr("مشاركة"), shareable.isNotEmpty()) {
                    shareFiles(context, shareable)
                }
                action(Icons.Default.Lock, tr("إخفاء بالخزنة"), vaultable.isNotEmpty()) {
                    if (vaultable.all { it.hiddenInVault })
                        vaultable.forEach { Engine.moveFromVault(it.id) }
                    else vaultable.filter { !it.hiddenInVault }
                        .forEach { Engine.moveToVault(it.id) }
                    exitSelection()
                }
                action(Icons.Default.Delete, tr("حذف"), selectedIds.isNotEmpty(),
                    danger = true) { deleteSelectedOpen = true }
                action(Icons.Default.Close, tr("إلغاء التحديد"), true) { exitSelection() }
            }
        } else {
        // Text tabs with gold underline, exactly like the reference.
        Row(Modifier.fillMaxWidth().background(P.CrystalBar)
            .background(Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color.Transparent)))
            .horizontalScroll(rememberScrollState())) {
            tabs.forEach { entry ->
                val selected = entry.label == tab
                Column(Modifier.clickable { UiFeedback.light(); tab = entry.label }
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${tr(entry.label)} (${entry.count})",
                        color = if (selected) Color.White else Color(0x99FFFFFF),
                        fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1)
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.width(64.dp).height(3.dp).clip(CircleShape)
                        .background(if (selected) Color(0xFFF2C14E) else Color.Transparent))
                }
            }
        }
        }
        if (loading && items.isEmpty()) {
            SkeletonRows()
        } else if (visible.isEmpty()) {
            PrismEmptyState(icon = Icons.Default.Download,
                title = tr("لا توجد تنزيلات مطابقة"),
                body = tr("أضف رابط HTTP أو FTP أو magnet أو ملف .torrent لبدء تنزيل فعلي."),
                action = { PrismPrimaryButton(tr("إضافة تنزيل"), onClick = onAdd, icon = Icons.Default.Add) })
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(visible, key = { it.id }) { item ->
                    Box(Modifier.animateItem()) {
                    DownloadRow(item = item,
                        selectionMode = selectionMode,
                        selected = item.id in selectedIds,
                        onLongClick = {
                            selectionMode = true
                            selectedIds = selectedIds + item.id
                        },
                        onClick = {
                            if (selectionMode) {
                                selectedIds = toggleSelection(selectedIds, item.id)
                            }
                            // Completed file: tap opens it directly.
                            // Paused/failed/running: tap shows details + error.
                            else if (item.status == DownloadStatus.COMPLETED &&
                                !File(item.localPath).isDirectory) openFile(context, item)
                            else onDetails(item.id)
                        },
                        onDetails = { onDetails(item.id) })
                    }
                }
                item { Spacer(Modifier.height(110.dp)) }
            }
        }
    }
    if (deleteSelectedOpen) {
        AlertDialog(
            onDismissRequest = { deleteSelectedOpen = false },
            containerColor = P.Overlay, shape = RoundedCornerShape(16.dp),
            title = { Text(tr("حذف المحدد") + " (${selectedIds.size})", color = P.Text1,
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("احذف المحدد من القائمة فقط، أو احذف ملفاته من الجهاز أيضاً نهائياً."),
                        color = P.Text3, fontSize = 12.sp)
                    TextButton(onClick = {
                        deleteSelectedOpen = false
                        selectedIds.forEach { Engine.remove(it, deleteFile = false) }
                        exitSelection()
                    }) { Text(tr("حذف من القائمة"), color = P.Accent, fontSize = 13.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteSelectedOpen = false
                    UiFeedback.deleteWarning()
                    selectedIds.forEach { Engine.remove(it, deleteFile = true) }
                    exitSelection()
                }) { Text(tr("حذف الملفات أيضاً"), color = P.Danger, fontSize = 13.sp) }
            },
            dismissButton = {
                TextButton(onClick = { deleteSelectedOpen = false }) {
                    Text(tr("إلغاء"), color = P.Text2, fontSize = 13.sp) }
            }
        )
    }
}

@Composable
private fun MenuLabel(text: String) {
    Text(text, color = P.Text3, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
}

@Composable
private fun PrismMenuItem(
    label: String, icon: ImageVector? = null, checked: Boolean = false,
    danger: Boolean = false, onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(label, fontSize = 14.sp, maxLines = 1,
            color = when { danger -> P.Danger; checked -> P.Accent; else -> P.Text1 },
            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal) },
        leadingIcon = icon?.let {
            { Icon(it, contentDescription = null, tint = if (danger) P.Danger else P.Text2,
                modifier = Modifier.size(18.dp)) } },
        trailingIcon = if (checked) {
            { Icon(Icons.Default.CheckCircle, contentDescription = null, tint = P.Accent,
                modifier = Modifier.size(16.dp)) } } else null,
        colors = MenuDefaults.itemColors(textColor = P.Text1,
            leadingIconColor = P.Text2, trailingIconColor = P.Accent),
        onClick = { UiFeedback.light(); onClick() }
    )
}

@Composable
private fun ToolbarMenu(
    icon: @Composable () -> Unit,
    onExpandedChange: (Boolean) -> Unit = {},
    content: @Composable (close: () -> Unit) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    fun setExpanded(value: Boolean) {
        expanded = value
        onExpandedChange(value)
    }
    Box {
        Box((if (P.themeDef.original) Modifier.size(40.dp).clip(CircleShape)
                .background(if (expanded) P.AccentSoft else Color.Transparent)
            else Modifier.size(36.dp).clip(P.IconShape)
                .then(if (expanded) Modifier.background(P.AccentSoft) else Modifier.background(P.IconTileBrush))
                .border(P.RimWidth, P.IconRim, P.IconShape))
            .clickable { if (!P.themeDef.original) UiFeedback.light(); setExpanded(true) },
            contentAlignment = Alignment.Center) { icon() }
        DropdownMenu(expanded = expanded, onDismissRequest = { setExpanded(false) },
            modifier = Modifier.background(P.Overlay).background(P.CrystalGlass)
                .border(1.dp, P.CrystalRim, RoundedCornerShape(10.dp))) {
            content { setExpanded(false) }
        }
    }
}

private fun durationText(millis: Long): String {
    if (millis <= 0) return "—"
    val seconds = millis / 1000
    val h = seconds / 3600; val m = (seconds % 3600) / 60; val s = seconds % 60
    val clock = when {
        h > 0 -> String.format(Locale.US, "%dh%02dm%02ds", h, m, s)
        m > 0 -> String.format(Locale.US, "%dm%02ds", m, s)
        else -> String.format(Locale.US, "%ds", s)
    }
    return "\u202A$clock\u202C"
}

private fun typeIcon(category: String): ImageVector = when (category) {
    "فيديو" -> Icons.Default.Movie
    "صوت" -> Icons.Default.MusicNote
    "صور" -> Icons.Default.ImageIcon
    "أرشيف" -> Icons.Default.Archive
    "مستندات" -> Icons.Default.Description
    "تطبيقات" -> Icons.Default.Smartphone
    "ترجمة" -> Icons.Default.Subtitles
    "تورنت" -> Icons.Default.Download
    else -> Icons.Default.Download
}

private fun statusIcon(status: DownloadStatus): ImageVector = when (status) {
    DownloadStatus.DOWNLOADING -> Icons.Default.Download
    DownloadStatus.CONVERTING -> Icons.Default.MusicNote
    DownloadStatus.COMPLETED -> Icons.Default.CheckCircle
    DownloadStatus.PAUSED -> Icons.Default.PauseCircleOutline
    DownloadStatus.FAILED, DownloadStatus.CANCELLED -> Icons.Default.ErrorOutline
    DownloadStatus.SCHEDULED -> Icons.Default.Schedule
    DownloadStatus.QUEUED -> Icons.Default.HourglassEmpty
}

/** Trailing row action: pause lines while running/queued, play triangle to resume. */
internal enum class RowAction { PAUSE, RESUME, NONE }

internal fun rowActionFor(status: DownloadStatus): RowAction = when (status) {
    DownloadStatus.DOWNLOADING, DownloadStatus.CONVERTING, DownloadStatus.QUEUED -> RowAction.PAUSE
    DownloadStatus.PAUSED, DownloadStatus.FAILED, DownloadStatus.CANCELLED,
    DownloadStatus.SCHEDULED -> RowAction.RESUME
    DownloadStatus.COMPLETED -> RowAction.NONE
}

/** Every option the row three-dots menu can offer. */
internal enum class RowMenuOption {
    OPEN, SHARE, PAUSE, CANCEL, START, RETRY, RESTART_TORRENT, UPDATE_LINK,
    RENAME, COPY_LINK, DETAILS, VAULT, DELETE_FROM_LIST, DELETE_FILE
}

/**
 * Three-dots options for a row, by state. The dots themselves are always
 * shown in every state (failed included); this only decides which options
 * the menu carries. Failed rows always get update-link, retry, details,
 * copy-link and both deletes.
 */
internal fun rowMenuOptions(
    status: DownloadStatus, isTorrent: Boolean, hasFile: Boolean
): List<RowMenuOption> {
    val options = mutableListOf<RowMenuOption>()
    if (hasFile) { options += RowMenuOption.OPEN; options += RowMenuOption.SHARE }
    when (status) {
        DownloadStatus.DOWNLOADING, DownloadStatus.CONVERTING -> {
            options += RowMenuOption.PAUSE; options += RowMenuOption.CANCEL
        }
        DownloadStatus.QUEUED -> {
            options += RowMenuOption.PAUSE; options += RowMenuOption.CANCEL
        }
        DownloadStatus.PAUSED, DownloadStatus.FAILED,
        DownloadStatus.CANCELLED, DownloadStatus.SCHEDULED -> {
            options += RowMenuOption.START; options += RowMenuOption.RETRY
        }
        DownloadStatus.COMPLETED -> {}
    }
    // A torrent that keeps dying while checking its leftovers gets a
    // clean start: wipe its partial data and add it again.
    if (isTorrent && status != DownloadStatus.COMPLETED) {
        options += RowMenuOption.RESTART_TORRENT
    }
    if (status != DownloadStatus.COMPLETED && !isTorrent) options += RowMenuOption.UPDATE_LINK
    options += RowMenuOption.RENAME
    options += RowMenuOption.COPY_LINK
    options += RowMenuOption.DETAILS
    if (hasFile && status != DownloadStatus.DOWNLOADING &&
        status != DownloadStatus.CONVERTING) options += RowMenuOption.VAULT
    options += RowMenuOption.DELETE_FROM_LIST
    options += RowMenuOption.DELETE_FILE
    return options
}

/**
 * Compact row, reference arrangement: type icon left, name + (Resume: Yes/No),
 * second line percent | size ... status ... duration, three dots / round play
 * at the right edge, and the row background fills with progress.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadRow(
    item: DownloadItem, onClick: () -> Unit, onDetails: () -> Unit = onClick,
    selectionMode: Boolean = false, selected: Boolean = false,
    onLongClick: () -> Unit = {}
) {
    val context = LocalContext.current
    var menuOpen by remember(item.id) { mutableStateOf(false) }
    var updateLinkOpen by remember(item.id) { mutableStateOf(false) }
    var renameOpen by remember(item.id) { mutableStateOf(false) }
    var deleteFileOpen by remember(item.id) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()
        .background(if (selected) P.Accent.copy(alpha = 0.16f) else Color.Transparent)
        .combinedClickable(onClick = { UiFeedback.light(); onClick() },
            onLongClick = { UiFeedback.light(); onLongClick() })) {
        // Progress fill behind the whole row.
        if (item.progress > 0f && item.status != DownloadStatus.COMPLETED) {
            Box(Modifier.matchParentSize()) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(item.progress.coerceIn(0f, 1f))
                    .background(P.Accent.copy(alpha = 0.20f)))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (selectionMode) {
                Box(Modifier.size(26.dp).clip(CircleShape)
                    .background(if (selected) P.Accent else Color.Transparent)
                    .border(2.dp, if (selected) P.Accent else P.Text3, CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (selected) Icon(Icons.Default.Check,
                        contentDescription = tr("محدد"), tint = Color.White,
                        modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(10.dp))
            }
            Icon(typeIcon(item.category), contentDescription = item.category,
                tint = P.typeColor(item.category), modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.fileName, color = P.Text1, fontSize = 15.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text(tr(" (استئناف: "), color = P.Text2, fontSize = 14.sp, maxLines = 1)
                    Text(if (item.supportsRange) tr("نعم") else tr("لا"),
                        color = if (item.supportsRange) P.Success else P.Danger,
                        fontSize = 14.sp, maxLines = 1)
                    Text(")", color = P.Text2, fontSize = 14.sp, maxLines = 1)
                }
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(Format.percent(item.progress) + " | " +
                        Format.bytes(if (item.totalBytes > 0) item.totalBytes else item.downloadedBytes),
                        color = P.Text2, fontSize = 13.sp, maxLines = 1)
                    Spacer(Modifier.weight(1f))
                    Text(when {
                            item.isTorrent && item.isActive ->
                                statusLabel(item.status) + " " + Format.speed(item.speedBytesPerSec) +
                                    " • " + tr("${item.torrentPeers} نظير / ${item.torrentSeeds} بذرة")
                            item.isActive -> statusLabel(item.status) + " " + Format.speed(item.speedBytesPerSec)
                            else -> statusLabel(item.status)
                        }, color = P.Text2, fontSize = 13.sp, maxLines = 1)
                    Spacer(Modifier.width(18.dp))
                    Text(when {
                            item.isActive -> Format.eta(item)
                            // Frozen active-download time: failed,
                            // paused and cancelled rows stop counting.
                            else -> durationText(item.elapsedActiveMillis())
                        }, color = P.Text2, fontSize = 13.sp, maxLines = 1)
                }
                if (item.error.isNotBlank()) {
                    Text(item.error, color = P.Danger, fontSize = 11.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(6.dp))
            // Round action before the three dots: pause lines while the
            // download runs, circle + play triangle to resume it.
            when (rowActionFor(item.status)) {
                RowAction.PAUSE -> Box(Modifier.size(38.dp).clip(CircleShape)
                    .border(2.dp, P.Text2, CircleShape)
                    .clickable { Engine.pause(item.id) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Pause, contentDescription = tr("إيقاف مؤقت"),
                        tint = P.Text1, modifier = Modifier.size(20.dp))
                }
                RowAction.RESUME -> Box(Modifier.size(38.dp).clip(CircleShape)
                    .border(2.dp, P.Text2, CircleShape)
                    .clickable { Engine.start(item.id) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.PlayArrow, contentDescription = tr("بدء / استئناف"),
                        tint = P.Text1, modifier = Modifier.size(20.dp))
                }
                RowAction.NONE -> {}
            }
            Box {
                    Box(Modifier.size(36.dp).clip(CircleShape).clickable { menuOpen = true },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.MoreVert, contentDescription = tr("خيارات"),
                            tint = P.Text2, modifier = Modifier.size(20.dp))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false },
                        modifier = Modifier.background(P.Overlay).background(P.CrystalGlass)
                            .border(1.dp, P.CrystalRim, RoundedCornerShape(10.dp))) {
                        // The three dots stay in every state; options follow
                        // the state (failed rows keep update-link/delete).
                        val hasFile = item.mediaUri.isNotBlank() ||
                            (item.localPath.isNotBlank() &&
                                java.io.File(item.localPath).exists()) ||
                            (item.stagingPath.isNotBlank() &&
                                java.io.File(item.stagingPath).exists())
                        rowMenuOptions(item.status, item.isTorrent, hasFile).forEach { option ->
                            when (option) {
                                RowMenuOption.OPEN -> PrismMenuItem(tr("فتح"), Icons.Default.FolderOpen) {
                                    menuOpen = false; openFile(context, item) }
                                RowMenuOption.SHARE -> PrismMenuItem(tr("مشاركة"), Icons.Default.Share) {
                                    menuOpen = false; shareFile(context, item) }
                                RowMenuOption.PAUSE -> PrismMenuItem(tr("إيقاف مؤقت"), Icons.Default.Pause) {
                                    menuOpen = false; Engine.pause(item.id) }
                                RowMenuOption.CANCEL -> PrismMenuItem(tr("إلغاء"), Icons.Default.Stop) {
                                    menuOpen = false; Engine.cancel(item.id) }
                                RowMenuOption.START -> PrismMenuItem(tr("بدء / استئناف"), Icons.Default.PlayArrow) {
                                    menuOpen = false; Engine.start(item.id) }
                                RowMenuOption.RETRY -> PrismMenuItem(tr("إعادة المحاولة"), Icons.Default.Refresh) {
                                    menuOpen = false; Engine.retry(item.id) }
                                RowMenuOption.RESTART_TORRENT -> PrismMenuItem(
                                    tr("ابدأ من جديد"), Icons.Default.Refresh, danger = true) {
                                    menuOpen = false; Engine.restartTorrent(item.id) }
                                RowMenuOption.UPDATE_LINK -> PrismMenuItem(tr("تحديث الرابط"), Icons.Default.Link) {
                                    menuOpen = false; updateLinkOpen = true }
                                RowMenuOption.RENAME -> PrismMenuItem(tr("إعادة تسمية"), Icons.Default.Edit) {
                                    menuOpen = false; renameOpen = true }
                                RowMenuOption.COPY_LINK -> PrismMenuItem(tr("نسخ الرابط"), Icons.Default.ContentCopy) {
                                    menuOpen = false
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cb.setPrimaryClip(ClipData.newPlainText("download", item.url))
                                    Engine.showMessage(tr("نُسخ الرابط"))
                                }
                                RowMenuOption.DETAILS -> PrismMenuItem(tr("التفاصيل"), Icons.Default.Description) {
                                    menuOpen = false; onDetails() }
                                RowMenuOption.VAULT -> PrismMenuItem(
                                    if (item.hiddenInVault) tr("إخراج من الخزنة") else tr("إخفاء بالخزنة"),
                                    Icons.Default.Lock) {
                                    menuOpen = false
                                    if (item.hiddenInVault) {
                                        if (!vaultAccessBlocked(item)) Engine.moveFromVault(item.id)
                                    } else Engine.moveToVault(item.id)
                                }
                                RowMenuOption.DELETE_FROM_LIST -> PrismMenuItem(
                                    tr("حذف من القائمة"), Icons.Default.Delete, danger = true) {
                                    menuOpen = false; Engine.remove(item.id, deleteFile = false) }
                                RowMenuOption.DELETE_FILE -> PrismMenuItem(
                                    tr("حذف التنزيل والملف"), Icons.Default.Delete, danger = true) {
                                    menuOpen = false; deleteFileOpen = true }
                            }
                        }
                    }
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(P.Divider))
    if (updateLinkOpen) {
        var newUrl by remember(item.id) { mutableStateOf(item.url) }
        AlertDialog(
            onDismissRequest = { updateLinkOpen = false },
            containerColor = P.Overlay, shape = RoundedCornerShape(16.dp),
            title = { Text(tr("تحديث رابط منتهي"), color = P.Text1, fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("الصق رابطاً جديداً لنفس الملف، وسيكمل التنزيل من نفس الموضع بدون إعادة من الصفر."),
                        color = P.Text3, fontSize = 12.sp)
                    PrismTextField(newUrl, { newUrl = it }, tr("الرابط الجديد"),
                        Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    updateLinkOpen = false; Engine.updateUrlAndResume(item.id, newUrl)
                }) { Text(tr("تحديث الرابط والاستئناف"), color = P.Accent, fontSize = 13.sp) }
            },
            dismissButton = {
                TextButton(onClick = { updateLinkOpen = false }) {
                    Text(tr("إلغاء"), color = P.Text2, fontSize = 13.sp) }
            }
        )
    }
    if (renameOpen) {
        var newName by remember(item.id) { mutableStateOf(item.fileName) }
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            containerColor = P.Overlay, shape = RoundedCornerShape(16.dp),
            title = { Text(tr("إعادة تسمية"), color = P.Text1, fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold) },
            text = {
                PrismTextField(newName, { newName = it }, tr("اسم الملف"),
                    Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(onClick = {
                    renameOpen = false; Engine.rename(item.id, newName)
                }) { Text(tr("حفظ"), color = P.Accent, fontSize = 13.sp) }
            },
            dismissButton = {
                TextButton(onClick = { renameOpen = false }) {
                    Text(tr("إلغاء"), color = P.Text2, fontSize = 13.sp) }
            }
        )
    }
    if (deleteFileOpen) {
        AlertDialog(
            onDismissRequest = { deleteFileOpen = false },
            containerColor = P.Overlay, shape = RoundedCornerShape(16.dp),
            title = { Text(tr("حذف التنزيل والملف"), color = P.Text1, fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold) },
            text = {
                Text(tr("سيُحذف التنزيل وملفه من الجهاز نهائياً."),
                    color = P.Text3, fontSize = 12.sp)
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteFileOpen = false
                    UiFeedback.deleteWarning()
                    Engine.remove(item.id, deleteFile = true)
                }) { Text(tr("حذف"), color = P.Danger, fontSize = 13.sp) }
            },
            dismissButton = {
                TextButton(onClick = { deleteFileOpen = false }) {
                    Text(tr("إلغاء"), color = P.Text2, fontSize = 13.sp) }
            }
        )
    }
}

/** Prism input: sunken bg, 8dp radius, subtle border, accent focus ring. */
@Composable
private fun PrismTextField(
    value: String, onValueChange: (String) -> Unit, label: String,
    modifier: Modifier = Modifier, singleLine: Boolean = true, minLines: Int = 1,
    leadingIcon: ImageVector? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    // Inside the field instead of floating on the border: a floating label
    // needs room above the field's top edge, which a 56dp bar does not
    // have, so it spilled out and got clipped (Jaafar, 2026-12-29).
    labelInside: Boolean = false
) {
    val labelContent: @Composable () -> Unit = { Text(label, fontSize = 12.sp) }
    val hintContent: @Composable () -> Unit = {
        Text(label, fontSize = 13.sp, color = P.Text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier,
        label = if (labelInside) null else labelContent,
        placeholder = if (labelInside) hintContent else null,
        singleLine = singleLine, minLines = minLines,
        leadingIcon = leadingIcon?.let {
            { Icon(it, contentDescription = null, tint = P.Text3, modifier = Modifier.size(17.dp)) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (password) PasswordVisualTransformation()
            else androidx.compose.ui.text.input.VisualTransformation.None,
        shape = RoundedCornerShape(8.dp),
        textStyle = TextStyle(color = P.Text1, fontSize = 13.sp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = P.InputBg, unfocusedContainerColor = P.InputBg,
            focusedBorderColor = P.Accent, unfocusedBorderColor = P.BorderDefault,
            focusedLabelColor = P.Accent, unfocusedLabelColor = P.Text3, cursorColor = P.Accent)
    )
}


/** Key/value row with divider (Prism .kv__row). */
@Composable
private fun KvRow(label: String, value: String, valueColor: Color = P.Text2) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = P.Text3, fontSize = 12.5.sp, modifier = Modifier.width(110.dp), maxLines = 1)
        Text(value, color = valueColor, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(P.Divider))
}

@Composable
private fun DetailsDialog(item: DownloadItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var newUrl by remember(item.id) { mutableStateOf(item.url) }
    var delayMinutes by remember { mutableStateOf("60") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = P.Overlay,
        shape = RoundedCornerShape(16.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FileTile(typeIcon(item.category), item.category, size = 34.dp)
                Spacer(Modifier.width(10.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        item.fileName, color = P.Text1, fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        text = {
            Column(
                Modifier.height(540.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PrismProgress(item.progress, item.status, height = 6.dp)
                Spacer(Modifier.height(8.dp))
                KvRow(tr("الحالة"), statusLabel(item.status), P.statusColor(item.status))
                KvRow(tr("التقدم"), Format.percent(item.progress) + " • " +
                    Format.bytes(item.downloadedBytes) + " / " + Format.bytes(item.totalBytes))
                KvRow(tr("السرعة"), Format.speed(item.speedBytesPerSec) + tr(" • متبقي ") + Format.eta(item))
                KvRow(tr("الاتصالات"), "${item.connections} • Range: ${if (item.supportsRange) "مدعوم" else "غير مؤكد"}")
                KvRow(tr("الطابور"), "${tr(item.queue)} • ${tr(item.category)}")
                if (item.isTorrent) {
                    KvRow(tr("الأقران / البذور"), "${item.torrentPeers} / ${item.torrentSeeds}")
                    KvRow(tr("سرعة الرفع"), Format.speed(item.torrentUploadSpeedBps))
                    if (item.torrentInfoHash.isNotBlank()) {
                        KvRow("Info Hash", item.torrentInfoHash)
                    }
                }
                KvRow(tr("أُنشئ"), dateText(item.createdAt))
                KvRow(tr("مدة التنزيل"), durationText(item.elapsedActiveMillis()))
                if (item.scheduledAt > 0) KvRow(tr("مجدول"), dateText(item.scheduledAt))
                if (item.localPath.isNotBlank()) KvRow(tr("المسار"), item.localPath)
                if (item.error.isNotBlank()) KvRow(tr("الخطأ"), item.error, P.Danger)
                if (item.segmentProgress.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Overline(tr("أجزاء التنزيل — خريطة الاتصالات"))
                    Spacer(Modifier.height(8.dp))
                    // Connection lanes: spectrum colour per segment (Prism .lane)
                    val maxSeg = item.segmentProgress.maxOrNull()?.coerceAtLeast(1L) ?: 1L
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            item.segmentProgress.forEachIndexed { index, bytes ->
                                val color = P.Spectrum[index % P.Spectrum.size]
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        String.format(Locale.US, "%02d", index + 1),
                                        color = P.Text3, fontSize = 10.5.sp,
                                        modifier = Modifier.width(22.dp), maxLines = 1
                                    )
                                    Box(
                                        Modifier.weight(1f).height(7.dp)
                                            .clip(RoundedCornerShape(4.dp)).background(P.TrackBg)
                                    ) {
                                        Box(
                                            Modifier.fillMaxHeight()
                                                .fillMaxWidth((bytes.toFloat() / maxSeg).coerceIn(0f, 1f))
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(color)
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        Format.bytes(bytes), color = P.Text2, fontSize = 10.5.sp,
                                        modifier = Modifier.width(74.dp), maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
                if (item.isTorrent) {
                    Spacer(Modifier.height(14.dp))
                    Overline(tr("ملفات التورنت"))
                    Spacer(Modifier.height(6.dp))
                    if (item.torrentFiles.isEmpty()) {
                        Text(tr("جارٍ جلب بيانات التورنت وقائمة ملفاته…"),
                            color = P.Text3, fontSize = 12.sp)
                    } else {
                        item.torrentFiles.forEachIndexed { index, path ->
                            val selected = item.torrentSelectedFiles.isEmpty() ||
                                index in item.torrentSelectedFiles
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = selected,
                                    onCheckedChange = {
                                        UiFeedback.light()
                                        Engine.setTorrentFileSelected(item.id, index, it)
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = P.AccentSolid,
                                        uncheckedColor = P.BorderStrong,
                                        checkmarkColor = Color.White
                                    )
                                )
                                Column(Modifier.weight(1f)) {
                                    CompositionLocalProvider(
                                        LocalLayoutDirection provides LayoutDirection.Ltr
                                    ) {
                                        Text(path, color = P.Text1, fontSize = 12.5.sp,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text(
                                        Format.bytes(item.torrentFileSizes.getOrNull(index) ?: 0L),
                                        color = P.Text3, fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
                if (!item.isTorrent && item.status != DownloadStatus.COMPLETED) {
                    Spacer(Modifier.height(14.dp))
                    Overline(tr("تحديث رابط منتهي"))
                    Spacer(Modifier.height(6.dp))
                    Text(tr("الصق رابطاً جديداً لنفس الملف، وسيكمل التنزيل من نفس الموضع بدون إعادة من الصفر."),
                        color = P.Text3, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    PrismTextField(newUrl, { newUrl = it }, tr("الرابط الجديد"),
                        Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
                    Spacer(Modifier.height(8.dp))
                    PrismGhostButton(tr("تحديث الرابط والاستئناف"),
                        onClick = { Engine.updateUrlAndResume(item.id, newUrl); onDismiss() },
                        modifier = Modifier.fillMaxWidth())
                }
                if (!item.isTorrent) {
                Spacer(Modifier.height(14.dp))
                Overline(tr("جدولة"))
                Spacer(Modifier.height(6.dp))
                PrismTextField(
                    delayMinutes, { delayMinutes = it.filter { ch -> ch.isDigit() } },
                    tr("بعد كم دقيقة؟"), Modifier.fillMaxWidth(), keyboardType = KeyboardType.Number
                )
                Spacer(Modifier.height(8.dp))
                PrismGhostButton(tr("جدولة عبر WorkManager"), onClick = {
                    val minutes = delayMinutes.toLongOrNull() ?: 0L
                    if (minutes > 0) Engine.schedule(item.id, System.currentTimeMillis() + minutes * 60_000L)
                }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(14.dp))
                Overline(tr("البصمة ${item.checksumAlgorithm}"))
                if (item.expectedChecksum.isNotBlank())
                    Text(tr("المتوقعة: ${item.expectedChecksum}"), fontSize = 11.sp, color = P.Text3)
                if (item.actualChecksum.isNotBlank())
                    Text(tr("الفعلية: ${item.actualChecksum}"), fontSize = 11.sp, color = P.Info)
                Spacer(Modifier.height(6.dp))
                PrismGhostButton(tr("حساب / التحقق من البصمة"),
                    onClick = { Engine.verifyChecksum(item.id) }, modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrismGhostButton(tr("فتح"), onClick = { openFile(context, item) },
                        icon = Icons.Default.FolderOpen, modifier = Modifier.weight(1f))
                    PrismGhostButton(tr("مشاركة"), onClick = { shareFile(context, item) },
                        icon = Icons.Default.Share, modifier = Modifier.weight(1f))
                    PrismGhostButton(
                        if (item.hiddenInVault) tr("إخراج من الخزنة") else tr("إخفاء بالخزنة"),
                        onClick = {
                            if (item.hiddenInVault) {
                                if (!vaultAccessBlocked(item)) Engine.moveFromVault(item.id)
                            } else {
                                Engine.moveToVault(item.id)
                                onDismiss()
                            }
                        },
                        icon = Icons.Default.Lock, modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                PrismGhostButton(tr("حذف التنزيل والملف"),
                    onClick = { Engine.remove(item.id, deleteFile = true); onDismiss() },
                    icon = Icons.Default.Delete, danger = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(tr("إغلاق"), color = P.Accent, fontSize = 13.sp) }
        }
    )
}

@Composable
private fun TitleRow(title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, color = P.Text1, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, color = P.Text3, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun SpeedCard(items: List<DownloadItem>) {
    val samples = remember { mutableStateListOf<Float>() }
    var peak by remember { mutableStateOf(0L) }
    val totalSpeed = items.filter { it.isActive }.sumOf { it.speedBytesPerSec }
    LaunchedEffect(Unit) {
        while (true) {
            val now = Engine.items.value.filter { it.isActive }.sumOf { it.speedBytesPerSec }
            samples.add(now.toFloat())
            if (samples.size > 60) samples.removeAt(0)
            if (now > peak) peak = now
            delay(1000)
        }
    }
    val speedText = Format.speed(totalSpeed).trim('‪', '‬')
    val num = speedText.substringBefore(' ').ifBlank { "0" }
    val unit = speedText.substringAfter(' ', "B/s")
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
        .clip(RoundedCornerShape(11.dp)).background(P.ControlBg)
        .border(1.dp, P.BorderSubtle, RoundedCornerShape(11.dp))
        .padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Overline(tr("السرعة الكلية"))
            Spacer(Modifier.weight(1f))
            StatusDot(if (totalSpeed > 0) P.Accent else P.Neutral, live = totalSpeed > 0)
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(if (totalSpeed > 0) num else "0", color = P.Text1, fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                Spacer(Modifier.width(4.dp))
                Text(unit, color = P.Text2, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(bottom = 3.dp), maxLines = 1)
            }
            Sparkline(if (samples.size > 1) samples.toList() else listOf(0f, 0f))
        }
        Row(Modifier.fillMaxWidth()) {
            Text(tr("جارٍ ${items.count { it.isActive }}"), color = P.Text3, fontSize = 11.sp, maxLines = 1)
            Spacer(Modifier.weight(1f))
            Text(tr("الأقصى ") + Format.speed(peak), color = P.Text3, fontSize = 11.sp, maxLines = 1)
        }
    }
}

@Composable
private fun QueuesScreen(items: List<DownloadItem>, onAdd: () -> Unit) {
    val queues = items.groupBy { it.queue }.toSortedMap()
    Column(Modifier.fillMaxSize()) {
        TitleRow(tr("الطوابير"), tr("بدء وإيقاف وحذف كل طابور • الجدولة الفردية من التفاصيل"))
        if (queues.isEmpty()) {
            PrismEmptyState(
                icon = Icons.Default.QueueMusic,
                title = tr("لا توجد طوابير بعد"),
                body = tr("أضف تنزيلاً واختر اسم طابور له."),
                action = { PrismPrimaryButton(tr("إضافة تنزيل"), onClick = onAdd, icon = Icons.Default.Add) }
            )
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(queues.entries.toList(), key = { it.key }) { (queue, queueItems) ->
                    val activeCount = queueItems.count { it.isActive }
                    val totalBytes = queueItems.sumOf { it.totalBytes.coerceAtLeast(0) }
                    val doneBytes = queueItems.sumOf { it.downloadedBytes.coerceAtLeast(0) }
                    Column(Modifier.fillMaxWidth().panel().padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.QueueMusic, contentDescription = null,
                                tint = if (activeCount > 0) P.Accent else P.Text3,
                                modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(queue, color = P.Text1, fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
                            if (activeCount > 0) {
                                StatusDot(P.Accent, live = true)
                                Spacer(Modifier.width(6.dp))
                                Text(tr("$activeCount جارٍ"), color = P.Accent, fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                            } else {
                                CountPill(queueItems.size)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            tr("${queueItems.size} عنصر • ") +
                                tr("${queueItems.count { it.status == DownloadStatus.SCHEDULED }} مجدول • ") +
                                tr("${queueItems.count { it.status == DownloadStatus.COMPLETED }} مكتمل • ") +
                                Format.bytes(doneBytes),
                            color = P.Text3, fontSize = 11.5.sp, maxLines = 1
                        )
                        if (totalBytes > 0) {
                            Spacer(Modifier.height(10.dp))
                            PrismProgress(
                                (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f),
                                if (activeCount > 0) DownloadStatus.DOWNLOADING else DownloadStatus.PAUSED
                            )
                        }
                        if (queueItems.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            queueItems.take(5).forEach { item ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StatusDot(P.statusColor(item.status), live = item.isActive, size = 5.dp)
                                    Spacer(Modifier.width(8.dp))
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Text(
                                            item.fileName, color = P.Text2, fontSize = 12.sp,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        Format.percent(item.progress), color = P.Text3,
                                        fontSize = 11.5.sp, maxLines = 1
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(P.Divider))
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrismGhostButton(tr("بدء الطابور"), onClick = { Engine.startAll(queue) },
                                icon = Icons.Default.PlayArrow, modifier = Modifier.weight(1f))
                            PrismGhostButton(tr("إيقافه"), onClick = { Engine.pauseAll(queue) },
                                icon = Icons.Default.Pause, modifier = Modifier.weight(1f))
                            PrismGhostButton(tr("حذف عناصره"),
                                onClick = { Engine.removeAll(queue, deleteFiles = false) },
                                icon = Icons.Default.Delete, danger = true, modifier = Modifier.weight(1f))
                        }
                    }
                }
                item { Spacer(Modifier.height(90.dp)) }
            }
        }
    }
}

@Composable
private fun StatsScreen(items: List<DownloadItem>) {
    val loading by Engine.loading.collectAsState()
    if (loading && items.isEmpty()) {
        SkeletonStats()
        return
    }
    val completed = items.filter { it.status == DownloadStatus.COMPLETED }
    val byCategory = items.groupBy { it.category }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TitleRow(tr("الإحصائيات"), tr("نظرة عامة على التنزيلات والسرعة"))
        SpeedCard(items)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StatTile(tr("كل التنزيلات"), items.size.toString(), Modifier.weight(1f))
            StatTile(tr("مكتمل"), completed.size.toString(), Modifier.weight(1f), P.Success)
            StatTile(tr("جارٍ"), items.count { it.isActive }.toString(), Modifier.weight(1f), P.Accent)
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StatTile(tr("نُزّل فعلياً"),
                Format.bytes(items.sumOf { it.downloadedBytes.coerceAtLeast(0) }), Modifier.weight(1f))
            StatTile(tr("سرعة حالية"),
                Format.speed(items.filter { it.isActive }.sumOf { it.speedBytesPerSec }),
                Modifier.weight(1f), P.Accent)
            StatTile(tr("فشل / ملغي"),
                items.count {
                    it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
                }.toString(), Modifier.weight(1f), P.Danger)
        }
        Spacer(Modifier.height(18.dp))
        Overline(tr("حسب التصنيف"), Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(8.dp))
        if (byCategory.isEmpty()) {
            Text(tr("لا توجد بيانات بعد"), color = P.Text3, fontSize = 12.5.sp,
                modifier = Modifier.padding(horizontal = 16.dp))
        }
        val maxCat = byCategory.values.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
        Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            byCategory.entries.sortedByDescending { it.value.size }.forEach { (category, list) ->
                Row(
                    Modifier.fillMaxWidth().panel(RoundedCornerShape(10.dp)).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FileTile(typeIcon(category), category, size = 30.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tr(category), color = P.Text1, fontSize = 13.sp,
                                fontWeight = FontWeight.Medium, maxLines = 1)
                            Spacer(Modifier.weight(1f))
                            Text(
                                "${list.size} • " +
                                    Format.bytes(list.sumOf { it.downloadedBytes.coerceAtLeast(0) }),
                                color = P.Text3, fontSize = 11.5.sp, maxLines = 1
                            )
                        }
                        Spacer(Modifier.height(7.dp))
                        Box(
                            Modifier.fillMaxWidth().height(4.dp)
                                .clip(CircleShape).background(P.TrackBg)
                        ) {
                            Box(
                                Modifier.fillMaxHeight()
                                    .fillMaxWidth(list.size.toFloat() / maxCat)
                                    .clip(CircleShape)
                                    .background(P.typeColor(category).copy(alpha = 0.85f))
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Overline(tr("حسب الحالة"), Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(6.dp))
        Column(Modifier.padding(horizontal = 16.dp)) {
            DownloadStatus.values().forEach { status ->
                val count = items.count { it.status == status }
                if (count > 0) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(statusIcon(status), contentDescription = null,
                            tint = P.statusColor(status), modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(9.dp))
                        Text(statusLabel(status), color = P.Text2, fontSize = 12.5.sp,
                            modifier = Modifier.weight(1f), maxLines = 1)
                        CountPill(count, selected = true)
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(P.Divider))
                }
            }
        }
        Spacer(Modifier.height(90.dp))
    }
}

@Composable
private fun SettingsScreen(
    settings: AppSettings,
    items: List<DownloadItem>,
    onNavigate: (Screen) -> Unit,
    onAbout: () -> Unit,
    themesOpen: Boolean = false,
    onThemesOpenChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    var showSendLogsConfirm by remember { mutableStateOf(false) }
    var local by remember(settings) { mutableStateOf(settings) }
    var globalSpeedKb by remember(settings.globalSpeedLimitBps) {
        mutableStateOf(if (settings.globalSpeedLimitBps > 0) (settings.globalSpeedLimitBps / 1024).toString() else "")
    }
    var importText by remember { mutableStateOf("") }
    var vaultPin by remember { mutableStateOf("") }
    var vaultCurrentPin by remember { mutableStateOf("") }
    var vaultUnlocked by remember { mutableStateOf(false) }
    var expandedSections by remember { mutableStateOf(setOf("engine")) }
    val store = remember { Engine.store() }
    DisposableEffect(Unit) {
        onDispose {
            vaultUnlocked = false
            Engine.vaultSessionUnlocked = false
        }
    }
    // vc76: leaving the app while Settings is open used to keep the
    // vault unlocked (onDispose only runs when the screen changes).
    // ON_STOP re-locks it every time the app goes to the background.
    val vaultLifecycle = LocalLifecycleOwner.current
    DisposableEffect(vaultLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                vaultUnlocked = false
                Engine.vaultSessionUnlocked = false
            }
        }
        vaultLifecycle.lifecycle.addObserver(observer)
        onDispose { vaultLifecycle.lifecycle.removeObserver(observer) }
    }
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val granted = runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }.isSuccess
            if (granted) {
                val label = PublicDownloads.treeLabel(uri.toString())
                local = local.copy(
                    customDownloadTreeUri = uri.toString(),
                    customDownloadTreeLabel = label
                )
                Engine.setCustomDownloadPath(uri.toString(), label)
            } else {
                Engine.showMessage(tr("تعذر أخذ إذن دائم للمجلد المختار"))
            }
        }
    }

    fun save(updated: AppSettings) {
        local = updated
        Engine.updateSettings(updated)
    }
    fun toggleSection(key: String) {
        expandedSections = if (key in expandedSections) expandedSections - key
        else expandedSections + key
    }

    // Themes live on their own page (open/close), not stacked in settings.
    androidx.activity.compose.BackHandler(themesOpen) { onThemesOpenChange(false) }
    if (themesOpen) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TbButton(Icons.AutoMirrored.Filled.ArrowBack, tr("رجوع"),
                    onClick = { onThemesOpenChange(false) })
                Spacer(Modifier.width(10.dp))
                Text(tr("السمات"), color = P.Text1, fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                        .background(P.Canvas.copy(alpha = 0.82f))
                        .padding(horizontal = 12.dp, vertical = 8.dp))
                TbButton(Icons.Default.Close, tr("إغلاق"),
                    onClick = { onThemesOpenChange(false) })
            }
            ThemesPicker(
                selectedId = local.themeId, mode = local.themeMode, style = local.themeStyle,
                onSelect = { save(local.copy(themeId = it)) },
                onMode = { save(local.copy(themeMode = it)) },
                onStyle = { save(local.copy(themeStyle = it)) }
            )
            Spacer(Modifier.height(90.dp))
        }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // Title only, no subtitle: the collapsible sections follow.
        Text(
            tr("الإعدادات"), color = P.Text1, fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
        )

        SettingsSection(tr("المحرك"), "engine" in expandedSections, { toggleSection("engine") }) {
            SettingSliderRow(tr("تنزيلات متزامنة"), "${local.maxConcurrent} / 30",
                local.maxConcurrent.toFloat(), 1f..30f, 28) {
                save(local.copy(maxConcurrent = it.toInt().coerceIn(1, 30)))
            }
            SettingSliderRow(tr("اتصالات افتراضية لكل ملف"), "${local.defaultConnections} / 32",
                local.defaultConnections.toFloat(), 1f..32f, 30) {
                save(local.copy(defaultConnections = it.toInt().coerceIn(1, 32)))
            }
            PrismTextField(
                globalSpeedKb,
                { value ->
                    globalSpeedKb = value.filter { it.isDigit() }
                    save(local.copy(globalSpeedLimitBps = (globalSpeedKb.toLongOrNull() ?: 0L) * 1024L))
                },
                tr("حد السرعة العام KB/s (فارغ/0 = بلا حد)"), Modifier.fillMaxWidth(),
                keyboardType = KeyboardType.Number
            )
            SettingSwitch(tr("Wi-Fi فقط"), local.wifiOnly) { save(local.copy(wifiOnly = it)) }
            SettingSwitch(tr("إعادة محاولة تلقائية"), local.autoRetry) { save(local.copy(autoRetry = it)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismTextField(
                    local.maxRetries.toString(),
                    { save(local.copy(maxRetries = it.filter { ch -> ch.isDigit() }.toIntOrNull()?.coerceIn(0, 100) ?: 0)) },
                    tr("أقصى محاولات"), Modifier.weight(1f), keyboardType = KeyboardType.Number
                )
                PrismTextField(
                    local.retryDelaySeconds.toString(),
                    { save(local.copy(retryDelaySeconds = it.filter { ch -> ch.isDigit() }.toIntOrNull()?.coerceIn(1, 3600) ?: 1)) },
                    tr("تأخير المحاولة/ث"), Modifier.weight(1f), keyboardType = KeyboardType.Number
                )
            }
            PrismTextField(
                local.downloadFolderName,
                { save(local.copy(downloadFolderName = it)) },
                tr("اسم مجلد التطبيق داخل Download العام"), Modifier.fillMaxWidth()
            )
            Text(
                tr("المسار الحالي: ${Engine.currentDownloadRootLabel()}/<النوع>"),
                color = P.Text3, fontSize = 11.sp, lineHeight = 15.sp
            )
            PrismGhostButton(
                if (local.customDownloadTreeUri.isBlank())
                    tr("اختيار مسار تنزيل من عندي")
                else tr("تغيير مسار التنزيل"),
                onClick = { folderPicker.launch(null) },
                icon = Icons.Default.FolderOpen, modifier = Modifier.fillMaxWidth()
            )
            if (local.customDownloadTreeUri.isNotBlank()) {
                PrismGhostButton(
                    tr("رجوع للمسار الافتراضي Download/TRISM+"),
                    onClick = {
                        local = local.copy(
                            customDownloadTreeUri = "",
                            customDownloadTreeLabel = ""
                        )
                        Engine.clearCustomDownloadPath()
                    },
                    icon = Icons.Default.Folder, modifier = Modifier.fillMaxWidth()
                )
            }
            Text(
                tr("تغيير المسار يرحّل المحتوى المكتمل الموجود للمسار الجديد: نسخ وتحقق حجم أولاً، والقديم بينحذف بس بعد النجاح."),
                color = P.Text3, fontSize = 11.sp, lineHeight = 15.sp
            )
        }

        SettingsSection(tr("طريقة التنزيل والتورنت"), "method" in expandedSections, { toggleSection("method") }) {
            SettingSwitch(tr("تعطيل التصنيف التلقائي"), !local.autoCategorize) {
                save(local.copy(autoCategorize = !it))
            }
            SettingSwitch(tr("دعم التورنت"), local.torrentEnabled) { save(local.copy(torrentEnabled = it)) }
            SettingSwitch(tr("تنزيل متسلسل"), local.sequentialDownload) { save(local.copy(sequentialDownload = it)) }
            SettingSwitch(tr("Wake Lock (منع النوم)"), local.wakeLock) { save(local.copy(wakeLock = it)) }
            SettingSwitch("Wi-Fi Lock", local.wifiLock) { save(local.copy(wifiLock = it)) }
            SettingSwitch(tr("إعادة تشغيل الروابط غير القابلة للاستئناف تلقائياً"), local.restartNonResumable) {
                save(local.copy(restartNonResumable = it))
            }
            PrismTextField(
                if (local.dataLimitMb > 0) local.dataLimitMb.toString() else "",
                { save(local.copy(dataLimitMb = it.filter { ch -> ch.isDigit() }.toLongOrNull() ?: 0L)) },
                tr("حد استخدام البيانات MB (فارغ/0 = بلا حد)"), Modifier.fillMaxWidth(),
                keyboardType = KeyboardType.Number
            )
        }

        SettingsSection(tr("التنبيهات والحافظة"), "alerts" in expandedSections, { toggleSection("alerts") }) {
            SettingSwitch(tr("الإشعارات"), local.notificationsEnabled) { save(local.copy(notificationsEnabled = it)) }
            SettingSwitch(tr("صوت عند الاكتمال"), local.notifySound) { save(local.copy(notifySound = it)) }
            SettingSwitch(tr("اهتزاز عند الاكتمال"), local.notifyVibration) { save(local.copy(notifyVibration = it)) }
            SettingSwitch(tr("الاهتزاز"), local.hapticsEnabled) { save(local.copy(hapticsEnabled = it)) }
            Text(
                tr("الحافظة لا تُقرأ عند فتح التطبيق أبداً؛ تُقرأ فقط عندما تضغط زر اللصق بنفسك."),
                color = P.Text3, fontSize = 12.sp, lineHeight = 17.sp
            )
        }

        SettingsSection(tr("اللغة"), "language" in expandedSections, { toggleSection("language") }) {
            L10n.languages.forEach { (code, name) ->
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .hapticClickable { save(local.copy(language = code)) }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(name, color = P.Text1, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    if (L10n.normalize(local.language) == code) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null,
                            tint = P.Accent, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        SettingsSection(tr("استيراد وتصدير الروابط"), "import" in expandedSections, { toggleSection("import") }) {
            PrismTextField(
                importText, { importText = it }, tr("الصق روابط، كل رابط بسطر أو ضمن نص"),
                Modifier.fillMaxWidth(), singleLine = false, minLines = 3
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismPrimaryButton(tr("استيراد وبدء"), onClick = {
                    val count = Engine.importLinks(importText)
                    Engine.showMessage(tr("استُورد $count رابط"))
                    importText = ""
                }, modifier = Modifier.weight(1f))
                PrismGhostButton(tr("تصدير للحافظة"), onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("download links", Engine.exportLinks()))
                    Engine.showMessage(tr("نُسخت روابط التنزيلات إلى الحافظة"))
                }, modifier = Modifier.weight(1f))
            }
        }

        SettingsSection(tr("الخزنة المخفية"), "vault" in expandedSections, { toggleSection("vault") }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, contentDescription = null,
                    tint = P.Warning, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(9.dp))
                Text(
                    when {
                        vaultUnlocked -> tr("الخزنة محمية بـ PIN. الملفات المخفية: ${items.count { it.hiddenInVault }}")
                        store.hasVaultPin() -> tr("الخزنة محمية بـ PIN. افتحها لعرض الملفات المخفية.")
                        else -> tr("عيّن PIN أولاً، ثم اخفِ ملفاً مكتملاً من تفاصيله.")
                    },
                    color = P.Text2, fontSize = 12.5.sp, lineHeight = 17.sp
                )
            }
            if (store.hasVaultPin()) {
                PrismTextField(
                    vaultCurrentPin, { vaultCurrentPin = it.filter { ch -> ch.isDigit() }.take(12) },
                    tr("PIN الحالي"), Modifier.fillMaxWidth(),
                    keyboardType = KeyboardType.NumberPassword, password = true
                )
            }
            PrismTextField(
                vaultPin, { vaultPin = it.filter { ch -> ch.isDigit() }.take(12) },
                if (store.hasVaultPin()) tr("PIN الجديد") else tr("PIN الخزنة"),
                Modifier.fillMaxWidth(),
                keyboardType = KeyboardType.NumberPassword, password = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismPrimaryButton(
                    if (store.hasVaultPin()) tr("تغيير PIN") else tr("تعيين PIN"),
                    onClick = {
                        if (store.isVaultLocked()) {
                            Engine.showMessage(tr("الخزنة مقفلة مؤقتاً، حاول بعد قليل"))
                        } else if (store.hasVaultPin() && !store.verifyVaultPin(vaultCurrentPin)) {
                            Engine.showMessage(
                                if (store.isVaultLocked()) tr("الخزنة مقفلة مؤقتاً، حاول بعد قليل")
                                else tr("PIN غير صحيح")
                            )
                        } else if (vaultPin.length < 4) {
                            Engine.showMessage(tr("اختر PIN من 4 أرقام على الأقل"))
                        } else {
                            store.setVaultPin(vaultPin)
                            vaultUnlocked = true
                            Engine.vaultSessionUnlocked = true
                            vaultPin = ""
                            vaultCurrentPin = ""
                            Engine.showMessage(tr("حُفظ PIN الخزنة"))
                        }
                    }, modifier = Modifier.weight(1f)
                )
                PrismGhostButton(tr("فتح الخزنة"), onClick = {
                    if (store.isVaultLocked()) {
                        vaultUnlocked = false
                        Engine.vaultSessionUnlocked = false
                        Engine.showMessage(tr("الخزنة مقفلة مؤقتاً، حاول بعد قليل"))
                    } else {
                        vaultUnlocked = store.verifyVaultPin(
                            if (store.hasVaultPin()) vaultCurrentPin else vaultPin
                        )
                        Engine.vaultSessionUnlocked = vaultUnlocked
                        Engine.showMessage(
                            when {
                                vaultUnlocked -> tr("فُتحت الخزنة")
                                store.isVaultLocked() -> tr("الخزنة مقفلة مؤقتاً، حاول بعد قليل")
                                else -> tr("PIN غير صحيح")
                            }
                        )
                    }
                }, modifier = Modifier.weight(1f))
            }
            if (vaultUnlocked) {
                val hidden = items.filter { it.hiddenInVault }
                if (hidden.isEmpty()) Text(tr("لا توجد ملفات مخفية"), color = P.Text3, fontSize = 12.5.sp)
                hidden.forEach { item ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FileTile(typeIcon(item.category), item.category, size = 28.dp)
                        Spacer(Modifier.width(10.dp))
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(item.fileName, color = P.Text2, fontSize = 12.5.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f))
                        }
                        TextButton(onClick = { openFile(context, item) }) {
                            Text(tr("فتح"), color = P.Accent, fontSize = 12.5.sp)
                        }
                        TextButton(onClick = { Engine.moveFromVault(item.id) }) {
                            Text(tr("إخراج"), color = P.Text2, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }

        // App is the LAST section; inside it About comes before Exit,
        // and Exit is the very last item on the page.
        SettingsSection(tr("التطبيق"), "app" in expandedSections, { toggleSection("app") }) {
            // Original base-theme control, unchanged; themes are an addition below it.
            Overline(tr("ثيم التطبيق"))
            listOf(
                "system" to tr("حسب الجهاز"),
                "light" to tr("فاتح Prism"),
                "dark" to tr("داكن Prism")
            ).forEach { (mode, label) ->
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .hapticClickable { save(local.copy(theme = mode)) }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, color = P.Text1, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    if (P.normalizeTheme(local.theme) == mode) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null,
                            tint = P.Accent, modifier = Modifier.size(20.dp))
                    }
                }
            }
            PrismGhostButton(
                tr("السمات") + " · " + Themes.byId(local.themeId).name,
                onClick = { onThemesOpenChange(true) },
                icon = Icons.Default.Language, modifier = Modifier.fillMaxWidth())
            PrismGhostButton(tr("إرسال سجل للمطور"), onClick = {
                showSendLogsConfirm = true
            }, icon = Icons.Default.Description, modifier = Modifier.fillMaxWidth())
            PrismGhostButton(tr("مشاركة التطبيق"), onClick = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "TRISM+ DOWNLOAD MANAGER") }
                runCatching { context.startActivity(Intent.createChooser(send, tr("مشاركة التطبيق"))) }
            }, icon = Icons.Default.Share, modifier = Modifier.fillMaxWidth())
            PrismGhostButton(tr("Grabber — التقاط ملفات المتصفح"), onClick = {
                onNavigate(Screen.Browser)
            }, icon = Icons.Default.Download, modifier = Modifier.fillMaxWidth())
            PrismGhostButton(tr("الصفحات المحفوظة والمتصفح"), onClick = {
                onNavigate(Screen.Browser)
            }, icon = Icons.Default.Language, modifier = Modifier.fillMaxWidth())
            // Manual in-app update check (auto-check runs on open).
            val updateState by UpdateManager.state.collectAsState()
            Text(
                tr("إصدارك الحالي ${UpdateManager.currentVersion(context).second}"),
                color = P.Text3, fontSize = 12.sp
            )
            PrismGhostButton(
                if (updateState.checking) tr("جارٍ فحص التحديثات…")
                else tr("فحص التحديثات"),
                onClick = { UpdateManager.manualCheck(context) },
                icon = Icons.Default.Refresh, modifier = Modifier.fillMaxWidth()
            )
            PrismGhostButton(tr("حول"), onClick = onAbout,
                icon = Icons.Default.Info, modifier = Modifier.fillMaxWidth())
            PrismGhostButton(tr("خروج"), onClick = {
                (context as? android.app.Activity)?.finish() },
                icon = Icons.Default.PowerSettingsNew, danger = true, modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(90.dp))
    }
    if (showSendLogsConfirm) {
        AlertDialog(
            onDismissRequest = { showSendLogsConfirm = false },
            containerColor = P.Overlay,
            shape = RoundedCornerShape(16.dp),
            title = {
                Text(
                    tr("إرسال سجل للمطور"), color = P.Text1,
                    fontSize = 17.sp, fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    tr("قد تحتوي السجلات على روابط وأسماء ملفات ومعلومات عن الجهاز. سيُرفق ملف مضغوط برسالة إلى ghapep@gmail.com. لن تُرسل الرسالة إلا بعد الضغط على إرسال في تطبيق البريد."),
                    color = P.Text2, fontSize = 13.sp, lineHeight = 18.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showSendLogsConfirm = false
                    if (!Diagnostics.shareLogsToDeveloper(context)) {
                        Engine.showMessage(tr("تعذر تجهيز السجلات أو فتح تطبيق البريد"))
                    }
                }) {
                    Text(tr("فتح تطبيق البريد"), color = P.Accent, fontSize = 14.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSendLogsConfirm = false }) {
                    Text(tr("إلغاء"), color = P.Text2, fontSize = 14.sp)
                }
            }
        )
    }
}

/** Collapsible settings list: tap the header to fold/unfold its settings. */
@Composable
private fun SettingsSection(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .hapticClickable { onToggle() }
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Overline(title, Modifier.weight(1f))
            Icon(
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = if (expanded) tr("طي القائمة") else tr("فتح القائمة"),
                tint = P.Text3, modifier = Modifier.size(20.dp)
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                Modifier.fillMaxWidth().panel().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) { content() }
        }
    }
}

@Composable
private fun SettingSliderRow(
    label: String, valueText: String, value: Float,
    range: ClosedFloatingPointRange<Float>, steps: Int,
    onChange: (Float) -> Unit
) {
    val sliderHaptics = remember { SliderHaptics() }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = P.Text2, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f), maxLines = 1)
            Text(valueText, color = P.Accent, fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Slider(
            value = value,
            onValueChange = { v ->
                sliderHaptics.step(value)
                onChange(v)
            },
            onValueChangeFinished = { sliderHaptics.finish(value) },
            valueRange = range, steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = Color.White, activeTrackColor = P.AccentSolid,
                inactiveTrackColor = P.TrackBg
            )
        )
    }
}

/** Settings row: label + Prism switch (accent-solid on, white thumb). */
@Composable
private fun SettingSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(40.dp).clickable {
            UiFeedback.light(); onCheckedChange(!checked)
        },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = P.Text1, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1)
        Switch(
            checked = checked,
            onCheckedChange = { UiFeedback.light(); onCheckedChange(it) },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White, checkedTrackColor = P.AccentSolid,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = Color.White, uncheckedTrackColor = P.TrackBg,
                uncheckedBorderColor = P.BorderSubtle
            )
        )
    }
}

fun statusLabel(status: DownloadStatus): String = when (status) {
    DownloadStatus.QUEUED -> tr("بالانتظار")
    DownloadStatus.SCHEDULED -> tr("مجدول")
    DownloadStatus.DOWNLOADING -> tr("جارٍ")
    DownloadStatus.CONVERTING -> tr("جارٍ تحويل الصوت")
    DownloadStatus.PAUSED -> tr("متوقف")
    DownloadStatus.COMPLETED -> tr("مكتمل")
    DownloadStatus.FAILED -> tr("فشل")
    DownloadStatus.CANCELLED -> tr("ملغي")
}

private fun dateText(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(millis))

private fun fileUri(context: Context, item: DownloadItem): Uri? {
    // Completed public downloads open/share through their MediaStore
    // URI directly: no copy, and the gallery entry is the same file.
    if (!item.hiddenInVault && item.mediaUri.isNotBlank()) {
        return runCatching { Uri.parse(item.mediaUri) }.getOrNull()
    }
    // Vault files are decrypted/copied to cacheDir/shared first; the
    // FileProvider never exposes the vault directory itself.
    val file = Engine.materializeForOpen(item)
    if (file == null) {
        Engine.showMessage(tr("الملف غير موجود في المسار المحفوظ"))
        return null
    }
    val authority = context.packageName + ".fileprovider"
    return runCatching {
        FileProvider.getUriForFile(context, authority, file)
    }.getOrElse {
        // File lives outside the narrow provider roots (legacy path):
        // copy it into cache/shared and serve that copy instead of
        // widening the provider.
        runCatching {
            val safeId = item.id.filter {
                it.isLetterOrDigit() || it == '-' || it == '_'
            }.ifBlank { "item" }
            val dir = File(
                File(context.cacheDir, "shared"),
                safeId + "-" + java.util.UUID.randomUUID()
            ).apply { mkdirs() }
            val copy = File(dir, FileTypes.sanitize(item.fileName))
            if (file.absolutePath != copy.absolutePath) {
                file.copyTo(copy, overwrite = true)
            }
            Engine.scheduleSharedCleanup(dir)
            FileProvider.getUriForFile(context, authority, copy)
        }.getOrElse {
            Engine.showMessage(tr("تعذر تجهيز الملف للفتح أو المشاركة"))
            null
        }
    }
}

private fun mimeType(item: DownloadItem): String {
    val known = DownloadPaths.mimeType(item.fileName)
    if (known != "application/octet-stream") return known
    val ext = item.fileName.substringAfterLast('.', "").lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
}

/** Materialize (vault decrypt can be slow) off the main thread. */
private fun withFileUris(
    context: Context,
    items: List<DownloadItem>,
    block: (List<Uri>) -> Unit
) {
    Thread {
        val uris = items.mapNotNull { fileUri(context, it) }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            block(uris)
        }
    }.start()
}

private fun vaultAccessBlocked(item: DownloadItem): Boolean {
    if (!item.hiddenInVault) return false
    if (Engine.vaultSessionUnlocked) return false
    Engine.showMessage(tr("افتح الخزنة أولاً"))
    return true
}

private fun openFile(context: Context, item: DownloadItem) {
    if (vaultAccessBlocked(item)) return
    withFileUris(context, listOf(item)) { uris ->
        val uri = uris.firstOrNull() ?: return@withFileUris
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType(item))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(Intent.createChooser(intent, tr("فتح الملف"))) }
            .onFailure { Engine.showMessage(tr("لا يوجد تطبيق مناسب لفتح هذا الملف")) }
    }
}

private fun shareFiles(context: Context, items: List<DownloadItem>) {
    if (items.any { vaultAccessBlocked(it) }) return
    if (items.size == 1) { shareFile(context, items.first()); return }
    withFileUris(context, items) { uris ->
        if (uris.isEmpty()) {
            Engine.showMessage(tr("تعذرت مشاركة الملف"))
            return@withFileUris
        }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(Intent.createChooser(intent, tr("مشاركة الملف"))) }
            .onFailure { Engine.showMessage(tr("تعذرت مشاركة الملف")) }
    }
}

private fun shareFile(context: Context, item: DownloadItem) {
    if (vaultAccessBlocked(item)) return
    withFileUris(context, listOf(item)) { uris ->
        val uri = uris.firstOrNull() ?: return@withFileUris
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType(item)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(Intent.createChooser(intent, tr("مشاركة الملف"))) }
            .onFailure { Engine.showMessage(tr("تعذرت مشاركة الملف")) }
    }
}
