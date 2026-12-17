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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Image as ImageIcon
import androidx.compose.material.icons.filled.Language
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
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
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
import kotlinx.coroutines.delay

enum class Screen(val label: String, val icon: ImageVector) {
    Downloads("التنزيلات", Icons.Default.Download),
    Browser("المتصفح", Icons.Default.Language),
    Queues("الطوابير", Icons.Default.QueueMusic),
    Stats("إحصائيات", Icons.Default.BarChart),
    Settings("الإعدادات", Icons.Default.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Engine.init(this)
        handleIntent(intent)
        setContent { JaafarPrismApp() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        Engine.init(this)
        if (Engine.settings.value.clipboardMonitor) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            val url = Regex("https?://[^\\s\"'<>]+").find(text)?.value
            if (!url.isNullOrBlank() && Engine.items.value.none { it.url == url }) {
                Engine.showMessage("وجدت رابطاً في الحافظة: $url — اضغط + لإضافته")
            }
        }
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.dataString
        val shared = intent?.getStringExtra(Intent.EXTRA_TEXT)
        val candidate = data ?: shared?.let { Regex("https?://[^\\s\"'<>]+|magnet:\\?[^\\s\"'<>]+").find(it)?.value }
        if (!candidate.isNullOrBlank()) {
            if (candidate.startsWith("magnet:", true)) {
                Engine.showMessage("وصل رابط magnet، لكن محرك Torrent غير مفعّل في هذه النسخة")
            } else {
                Engine.add(candidate)
                Engine.showMessage("أُضيف الرابط إلى التنزيلات")
            }
        }
    }
}

/**
 * Shell = Prism MainWindow adapted to mobile: ambient canvas, glass chrome
 * (brand toolbar + bottom nav as the sidebar), solid content sheet inset 8dp
 * with 12dp radius, title row, table, glass status bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JaafarPrismApp() {
    val context = LocalContext.current
    val items by Engine.items.collectAsState()
    val settings by Engine.settings.collectAsState()
    val message by Engine.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var screen by remember { mutableStateOf(Screen.Downloads) }
    var showAdd by remember { mutableStateOf(false) }
    var detailsId by remember { mutableStateOf<String?>(null) }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(message) {
        if (message.isNotBlank()) {
            snackbar.showSnackbar(message)
            Engine.clearMessage()
        }
    }

    val scheme = darkColorScheme(
        primary = P.Accent, onPrimary = Color.White,
        secondary = Color(0xFF2FCBE6), tertiary = Color(0xFFF2C14E),
        background = P.Canvas, surface = P.Base, surfaceVariant = P.Raised,
        onBackground = P.Text1, onSurface = P.Text1, onSurfaceVariant = P.Text2,
        outline = P.BorderDefault, outlineVariant = P.BorderSubtle,
        error = P.Danger
    )
    val typography = Typography(
        bodyLarge = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
        bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 17.5.sp),
        bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
        titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleSmall = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
        labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
        labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
        labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium)
    )
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = scheme, typography = typography) {
            Box(Modifier.fillMaxSize()) {
                AmbientBackground(Modifier.fillMaxSize())
                Scaffold(
                    containerColor = Color.Transparent,
                    snackbarHost = {
                        SnackbarHost(snackbar) { data ->
                            Snackbar(
                                snackbarData = data,
                                containerColor = P.Overlay,
                                contentColor = P.Text1,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.padding(horizontal = 14.dp)
                                    .border(1.dp, P.BorderSubtle, RoundedCornerShape(12.dp))
                            )
                        }
                    },
                    topBar = { BrandToolbar(items, onAdd = { showAdd = true }) },
                    bottomBar = { BottomNav(screen) { screen = it } },
                    floatingActionButton = {
                        if (screen == Screen.Downloads || screen == Screen.Queues) {
                            Box(
                                Modifier.size(52.dp)
                                    .shadow(12.dp, RoundedCornerShape(16.dp), clip = false,
                                        ambientColor = P.AccentSolid.copy(alpha = 0.6f),
                                        spotColor = P.AccentSolid.copy(alpha = 0.6f))
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(P.AccentSolid)
                                    .background(Brush.verticalGradient(listOf(Color(0x38FFFFFF), Color.Transparent)))
                                    .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(16.dp))
                                    .clickable { showAdd = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "إضافة تنزيل",
                                    tint = Color.White, modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                ) { padding ->
                    // Content sheet: solid surface-base, 12dp radius, inset gutter.
                    Box(
                        Modifier.fillMaxSize().padding(padding)
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .shadow(10.dp, RoundedCornerShape(12.dp), clip = false)
                            .clip(RoundedCornerShape(12.dp))
                            .background(P.Base)
                            .border(1.dp, P.BorderSubtle, RoundedCornerShape(12.dp))
                    ) {
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f)) {
                                when (screen) {
                                    Screen.Downloads -> DownloadsScreen(
                                        items = items,
                                        onDetails = { detailsId = it },
                                        onAdd = { showAdd = true }
                                    )
                                    Screen.Browser -> BrowserScreen()
                                    Screen.Queues -> QueuesScreen(items, onAdd = { showAdd = true })
                                    Screen.Stats -> StatsScreen(items)
                                    Screen.Settings -> SettingsScreen(settings, items)
                                }
                            }
                            StatusBar(items)
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        AddDownloadDialog(
            settings = settings,
            onDismiss = { showAdd = false },
            onAdd = { request ->
                Engine.add(
                    url = request.url,
                    fileName = request.fileName,
                    connections = request.connections,
                    queue = request.queue,
                    scheduledAt = request.scheduledAt,
                    speedLimitBps = request.speedLimitBps,
                    headers = request.headers,
                    username = request.username,
                    password = request.password,
                    proxyHost = request.proxyHost,
                    proxyPort = request.proxyPort,
                    proxyUsername = request.proxyUsername,
                    proxyPassword = request.proxyPassword,
                    expectedChecksum = request.expectedChecksum,
                    checksumAlgorithm = request.checksumAlgorithm
                )
                showAdd = false
            }
        )
    }
    detailsId?.let { id ->
        items.firstOrNull { it.id == id }?.let { item ->
            DetailsDialog(item = item, onDismiss = { detailsId = null })
        }
    }
}

/** Brand + toolbar (Prism Sidebar brand row + Toolbar, merged for mobile). */
@Composable
private fun BrandToolbar(items: List<DownloadItem>, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Brand tile: dark gradient + inset highlight (shell.css .brand-tile)
                Box(
                    Modifier.size(30.dp)
                        .shadow(4.dp, RoundedCornerShape(9.dp), clip = false)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF2A2B3A), Color(0xFF0C0D14))))
                        .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(9.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = Modifier.size(26.dp).clip(RoundedCornerShape(7.dp))
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        "TRISM+", color = P.Text1, fontSize = 15.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, maxLines = 1
                    )
                    Text(
                        "DOWNLOAD MANAGER", color = P.Text3, fontSize = 8.sp,
                        fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp, maxLines = 1
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        val hasStartable = items.any {
            it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED ||
                it.status == DownloadStatus.QUEUED
        }
        val hasStoppable = items.any { it.isActive || it.status == DownloadStatus.QUEUED }
        TbButton(Icons.Default.PlayArrow, "تشغيل الكل", onClick = { Engine.startAll() }, enabled = hasStartable)
        TbButton(Icons.Default.Pause, "إيقاف الكل", onClick = { Engine.pauseAll() }, enabled = hasStoppable)
        TbSep()
        PrismPrimaryButton("إضافة رابط", onClick = onAdd, icon = Icons.Default.Add)
    }
}

/** Bottom nav = Prism sidebar nav items: icon + label, selected = accent-soft pill. */
@Composable
private fun BottomNav(current: Screen, onSelect: (Screen) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
            .glass(RoundedCornerShape(16.dp))
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Screen.values().forEach { entry ->
            val selected = entry == current
            Column(
                Modifier.weight(1f).height(50.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) P.AccentSoft else Color.Transparent)
                    .then(
                        if (selected) Modifier.border(1.dp, P.Accent.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                        else Modifier
                    )
                    .clickable { onSelect(entry) }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    entry.icon, contentDescription = entry.label,
                    tint = if (selected) P.Accent else P.Text3,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    entry.label, fontSize = 10.5.sp, maxLines = 1,
                    fontWeight = FontWeight.Medium,
                    color = if (selected) P.Text1 else P.Text2
                )
            }
        }
    }
}

/** Glass status bar (Prism StatusBar): 30px, 11px tertiary, tabular values. */
@Composable
private fun StatusBar(items: List<DownloadItem>) {
    val active = items.filter { it.isActive }
    val totalSpeed = active.sumOf { it.speedBytesPerSec }
    Row(
        Modifier.fillMaxWidth().height(32.dp)
            .background(Color(0x8F16171F))
            .background(Brush.verticalGradient(listOf(Color(0x0FFFFFFF), Color.Transparent)))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(if (active.isNotEmpty()) P.Accent else P.Neutral, live = active.isNotEmpty())
            Spacer(Modifier.width(7.dp))
            Text(
                Format.speed(totalSpeed),
                color = if (active.isNotEmpty()) P.Accent else P.Text3,
                fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1
            )
        }
        Text("جارٍ ${active.size}", color = P.Text3, fontSize = 11.5.sp, maxLines = 1)
        Text(
            "مكتمل ${items.count { it.status == DownloadStatus.COMPLETED }}",
            color = P.Text3, fontSize = 11.5.sp, maxLines = 1
        )
        Spacer(Modifier.weight(1f))
        Text(
            Format.bytes(items.sumOf { it.downloadedBytes.coerceAtLeast(0) }),
            color = P.Text2, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1
        )
    }
}

/** Title row (Prism TitleRow): 19px title + 12px tertiary subtitle. */
@Composable
private fun TitleRow(title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, color = P.Text1, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.4).sp, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, color = P.Text3, fontSize = 12.sp, maxLines = 1)
    }
}

private data class DownloadTab(val label: String, val count: Int, val matches: (DownloadItem) -> Boolean)

/** Sidebar SpeedCard: overline, hero number + small unit, sparkline, peak row. */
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
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(Color(0x38000000))
            .border(1.dp, P.BorderSubtle, RoundedCornerShape(11.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Overline("السرعة الكلية")
            Spacer(Modifier.weight(1f))
            StatusDot(if (totalSpeed > 0) P.Accent else P.Neutral, live = totalSpeed > 0)
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    if (totalSpeed > 0) num else "0", color = P.Text1, fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp, maxLines = 1
                )
                Spacer(Modifier.width(4.dp))
                Text(unit, color = P.Text2, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(bottom = 3.dp), maxLines = 1)
            }
            Sparkline(if (samples.size > 1) samples.toList() else listOf(0f, 0f))
        }
        Row(Modifier.fillMaxWidth()) {
            Text(
                "جارٍ ${items.count { it.isActive }}", color = P.Text3, fontSize = 11.sp, maxLines = 1
            )
            Spacer(Modifier.weight(1f))
            Text(
                "الأقصى " + Format.speed(peak), color = P.Text3, fontSize = 11.sp, maxLines = 1
            )
        }
    }
}

@Composable
private fun DownloadsScreen(items: List<DownloadItem>, onDetails: (String) -> Unit, onAdd: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf("الكل") }
    var tab by remember { mutableStateOf("الكل") }
    var sort by remember { mutableStateOf("الأحدث") }
    val categories = listOf("الكل", "فيديو", "صوت", "صور", "مستندات", "أرشيف", "تطبيقات", "أخرى")
    val sorts = listOf("الأحدث", "الأقدم", "الاسم", "الحجم", "التقدم")
    val tabs = listOf(
        DownloadTab("الكل", items.size) { true },
        DownloadTab("جارٍ", items.count {
            it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.SCHEDULED
        }) {
            it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.SCHEDULED
        },
        DownloadTab("متوقف", items.count { it.status == DownloadStatus.PAUSED }) {
            it.status == DownloadStatus.PAUSED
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
            (query.isBlank() || item.fileName.contains(query, true) ||
                item.url.contains(query, true) || item.queue.contains(query, true))
    }.let { filtered ->
        when (sort) {
            "الأقدم" -> filtered.sortedBy { it.createdAt }
            "الاسم" -> filtered.sortedBy { it.fileName.lowercase() }
            "الحجم" -> filtered.sortedByDescending { it.totalBytes }
            "التقدم" -> filtered.sortedByDescending { it.progress }
            else -> filtered.sortedByDescending { it.createdAt }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TitleRow(
            "التنزيلات",
            "${items.size} عنصر • ${items.count { it.isActive }} جارٍ • " +
                "${items.count { it.status == DownloadStatus.COMPLETED }} مكتمل"
        )
        SpeedCard(items)
        Spacer(Modifier.height(8.dp))
        // Segmented status filter + search/filter/actions (Prism segmented + toolbar)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier.weight(1f).height(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(P.ControlBg)
                    .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(8.dp))
                    .horizontalScroll(rememberScrollState())
                    .padding(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEach { entry ->
                    SegmentedItem(entry.label, entry.count, entry.label == tab) { tab = entry.label }
                }
            }
            Spacer(Modifier.width(4.dp))
            TbButton(
                if (searchOpen) Icons.Default.Close else Icons.Default.Search, "بحث",
                onClick = { searchOpen = !searchOpen; if (!searchOpen) query = "" },
                pressed = searchOpen
            )
            ToolbarMenu(
                icon = { Icon(Icons.Default.FilterList, contentDescription = "التصنيف والترتيب", tint = P.Text2, modifier = Modifier.size(18.dp)) }
            ) { close ->
                MenuLabel("التصنيف")
                categories.forEach { value ->
                    PrismMenuItem(value, checked = value == category) { category = value; close() }
                }
                MenuLabel("الترتيب")
                sorts.forEach { value ->
                    PrismMenuItem(value, checked = value == sort) { sort = value; close() }
                }
            }
            ToolbarMenu(
                icon = { Icon(Icons.Default.MoreVert, contentDescription = "إجراءات الكل", tint = P.Text2, modifier = Modifier.size(18.dp)) }
            ) { close ->
                PrismMenuItem("تشغيل الكل", Icons.Default.PlayArrow) { Engine.startAll(); close() }
                PrismMenuItem("إيقاف الكل", Icons.Default.Pause) { Engine.pauseAll(); close() }
                PrismMenuItem("حذف القائمة", Icons.Default.Delete, danger = true) {
                    Engine.removeAll(deleteFiles = false); close()
                }
            }
        }
        if (searchOpen) {
            PrismTextField(
                value = query, onValueChange = { query = it },
                label = "بحث بالاسم أو الرابط أو الطابور",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                leadingIcon = Icons.Default.Search
            )
        }
        Spacer(Modifier.height(6.dp))
        // Table header (Prism .thead): 11px semibold tertiary, divider below
        Row(
            Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("الاسم", color = P.Text3, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f), maxLines = 1)
            Text("التقدم", color = P.Text3, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.width(44.dp))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(P.Divider))
        if (visible.isEmpty()) {
            PrismEmptyState(
                icon = Icons.Default.Download,
                title = "لا توجد تنزيلات مطابقة",
                body = "أضف رابط HTTP/HTTPS أو HLS لبدء تنزيل فعلي.",
                action = { PrismPrimaryButton("إضافة تنزيل", onClick = onAdd, icon = Icons.Default.Add) }
            )
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
                items(visible, key = { it.id }) { item ->
                    DownloadRow(item = item, onClick = { onDetails(item.id) })
                }
                item { Spacer(Modifier.height(90.dp)) }
            }
        }
    }
}

@Composable
private fun MenuLabel(text: String) {
    Text(
        text, color = P.Text3, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
    )
}

@Composable
private fun PrismMenuItem(
    label: String,
    icon: ImageVector? = null,
    checked: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Text(
                label, fontSize = 13.sp, maxLines = 1,
                color = when {
                    danger -> P.Danger
                    checked -> P.Accent
                    else -> P.Text1
                },
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal
            )
        },
        leadingIcon = icon?.let {
            { Icon(it, contentDescription = null, tint = if (danger) P.Danger else P.Text2, modifier = Modifier.size(16.dp)) }
        },
        trailingIcon = if (checked) {
            { Icon(Icons.Default.CheckCircle, contentDescription = null, tint = P.Accent, modifier = Modifier.size(15.dp)) }
        } else null,
        colors = MenuDefaults.itemColors(
            textColor = P.Text1, leadingIconColor = P.Text2, trailingIconColor = P.Accent
        ),
        onClick = onClick
    )
}

@Composable
private fun ToolbarMenu(
    icon: @Composable () -> Unit,
    content: @Composable (close: () -> Unit) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(9.dp))
                .background(if (expanded) P.AccentSoft else Color.Transparent)
                .clickable { expanded = true },
            contentAlignment = Alignment.Center
        ) { icon() }
        DropdownMenu(
            expanded = expanded, onDismissRequest = { expanded = false },
            modifier = Modifier.background(P.Overlay)
                .border(1.dp, P.BorderSubtle, RoundedCornerShape(10.dp))
        ) {
            content { expanded = false }
        }
    }
}

private fun durationText(millis: Long): String {
    if (millis <= 0) return "—"
    val seconds = millis / 1000
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    val clock = when {
        h > 0 -> String.format(Locale.US, "%dh%02dm%02ds", h, m, s)
        m > 0 -> String.format(Locale.US, "%dm%02ds", m, s)
        else -> String.format(Locale.US, "%ds", s)
    }
    return "‪$clock‬"
}

private fun typeIcon(category: String): ImageVector = when (category) {
    "فيديو" -> Icons.Default.Movie
    "صوت" -> Icons.Default.MusicNote
    "صور" -> Icons.Default.ImageIcon
    "أرشيف" -> Icons.Default.Archive
    "مستندات" -> Icons.Default.Description
    "تطبيقات" -> Icons.Default.Smartphone
    else -> Icons.Default.Download
}

private fun statusIcon(status: DownloadStatus): ImageVector = when (status) {
    DownloadStatus.DOWNLOADING -> Icons.Default.Download
    DownloadStatus.COMPLETED -> Icons.Default.CheckCircle
    DownloadStatus.PAUSED -> Icons.Default.PauseCircleOutline
    DownloadStatus.FAILED, DownloadStatus.CANCELLED -> Icons.Default.ErrorOutline
    DownloadStatus.SCHEDULED -> Icons.Default.Schedule
    DownloadStatus.QUEUED -> Icons.Default.HourglassEmpty
}

/**
 * Download row = Prism table row adapted to mobile: file tile, name + meta,
 * progress column (percent + bytes over the bar), status line, divider inset
 * past the tile, accent-soft flash surface, 8dp row radius.
 */
@Composable
private fun DownloadRow(item: DownloadItem, onClick: () -> Unit) {
    val context = LocalContext.current
    var menuOpen by remember(item.id) { mutableStateOf(false) }
    val statusColor = P.statusColor(item.status)
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FileTile(typeIcon(item.category), item.category, size = 34.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        item.fileName, color = P.Text1, fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    buildString {
                        append(item.category)
                        append(" • ")
                        append(item.queue)
                        append(" • ")
                        append("${item.connections} اتصالات")
                        append(" • استئناف: ")
                        append(if (item.supportsRange) "نعم" else "لا")
                        if (item.hiddenInVault) append(" • في الخزنة")
                    },
                    color = P.Text3, fontSize = 11.5.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    Format.percent(item.progress),
                    color = if (item.isActive) P.Text1 else P.Text3,
                    fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1
                )
                Text(
                    if (item.totalBytes > 0) Format.bytes(item.totalBytes)
                    else Format.bytes(item.downloadedBytes),
                    color = P.Text3, fontSize = 11.sp, maxLines = 1
                )
            }
            Box {
                Box(
                    Modifier.size(32.dp).clip(RoundedCornerShape(7.dp))
                        .clickable { menuOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.MoreVert, contentDescription = "خيارات",
                        tint = P.Text3, modifier = Modifier.size(17.dp))
                }
                DropdownMenu(
                    expanded = menuOpen, onDismissRequest = { menuOpen = false },
                    modifier = Modifier.background(P.Overlay)
                        .border(1.dp, P.BorderSubtle, RoundedCornerShape(10.dp))
                ) {
                    if (item.status == DownloadStatus.COMPLETED) {
                        PrismMenuItem("فتح", Icons.Default.FolderOpen) { menuOpen = false; openFile(context, item) }
                        PrismMenuItem("مشاركة", Icons.Default.Share) { menuOpen = false; shareFile(context, item) }
                    }
                    if (item.isActive) {
                        PrismMenuItem("إيقاف مؤقت", Icons.Default.Pause) { menuOpen = false; Engine.pause(item.id) }
                        PrismMenuItem("إلغاء", Icons.Default.Stop) { menuOpen = false; Engine.cancel(item.id) }
                    } else if (item.status != DownloadStatus.COMPLETED) {
                        PrismMenuItem("بدء / استئناف", Icons.Default.PlayArrow) { menuOpen = false; Engine.start(item.id) }
                    }
                    PrismMenuItem("إعادة المحاولة", Icons.Default.Refresh) { menuOpen = false; Engine.retry(item.id) }
                    PrismMenuItem("نسخ الرابط", Icons.Default.ContentCopy) {
                        menuOpen = false
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("download", item.url))
                        Engine.showMessage("نُسخ الرابط")
                    }
                    PrismMenuItem("التفاصيل", Icons.Default.Description) { menuOpen = false; onClick() }
                    PrismMenuItem("حذف من القائمة", Icons.Default.Delete, danger = true) {
                        menuOpen = false; Engine.remove(item.id, deleteFile = false)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(46.dp))
            Column(Modifier.weight(1f)) {
                PrismProgress(item.progress, item.status)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(statusIcon(item.status), contentDescription = null,
                        tint = statusColor, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        when {
                            item.isActive -> statusLabel(item.status) + " • " +
                                Format.speed(item.speedBytesPerSec) + " • متبقي " + Format.eta(item)
                            item.status == DownloadStatus.COMPLETED ->
                                statusLabel(item.status) + " • " +
                                    durationText(item.completedAt - item.createdAt)
                            else -> statusLabel(item.status)
                        },
                        color = if (item.status == DownloadStatus.COMPLETED) P.Text3 else statusColor,
                        fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        Format.bytes(item.downloadedBytes) + " / " + Format.bytes(item.totalBytes),
                        color = P.Text3, fontSize = 11.5.sp, maxLines = 1
                    )
                }
                if (item.isHls && item.hlsTotalSegments > 0) {
                    Text(
                        "HLS: مقطع ${item.hlsNextSegment} من ${item.hlsTotalSegments}",
                        color = Color(0xFFF2C14E), fontSize = 11.sp, maxLines = 1,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
                if (item.error.isNotBlank()) {
                    Text(item.error, color = P.Danger, fontSize = 11.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                }
            }
        }
    }
    Box(
        Modifier.fillMaxWidth().padding(start = 54.dp, end = 8.dp)
            .height(1.dp).background(P.Divider)
    )
}

/** Prism input: sunken bg, 8dp radius, subtle border, accent focus ring. */
@Composable
private fun PrismTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    leadingIcon: ImageVector? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    password: Boolean = false
) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier,
        label = { Text(label, fontSize = 12.sp) },
        singleLine = singleLine, minLines = minLines,
        leadingIcon = leadingIcon?.let {
            { Icon(it, contentDescription = null, tint = P.Text3, modifier = Modifier.size(17.dp)) }
        },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (password) PasswordVisualTransformation()
            else androidx.compose.ui.text.input.VisualTransformation.None,
        shape = RoundedCornerShape(8.dp),
        textStyle = TextStyle(color = P.Text1, fontSize = 13.sp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = P.InputBg, unfocusedContainerColor = P.InputBg,
            focusedBorderColor = P.Accent, unfocusedBorderColor = P.BorderDefault,
            focusedLabelColor = P.Accent, unfocusedLabelColor = P.Text3,
            cursorColor = P.Accent
        )
    )
}

data class AddRequest(
    val url: String,
    val fileName: String,
    val connections: Int,
    val queue: String,
    val scheduledAt: Long,
    val speedLimitBps: Long,
    val headers: String,
    val username: String,
    val password: String,
    val proxyHost: String,
    val proxyPort: Int,
    val proxyUsername: String,
    val proxyPassword: String,
    val expectedChecksum: String,
    val checksumAlgorithm: String
)

@Composable
private fun AddDownloadDialog(settings: AppSettings, onDismiss: () -> Unit, onAdd: (AddRequest) -> Unit) {
    val context = LocalContext.current
    var url by remember { mutableStateOf("") }
    var fileName by remember { mutableStateOf("") }
    var queue by remember { mutableStateOf("الافتراضية") }
    var connections by remember { mutableStateOf(settings.defaultConnections.toFloat()) }
    var speedKb by remember { mutableStateOf("") }
    var delayMinutes by remember { mutableStateOf("") }
    var headers by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var proxy by remember { mutableStateOf("") }
    var proxyUsername by remember { mutableStateOf("") }
    var proxyPassword by remember { mutableStateOf("") }
    var checksum by remember { mutableStateOf("") }
    var algorithm by remember { mutableStateOf("SHA-256") }
    var advanced by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = P.Overlay,
        shape = RoundedCornerShape(16.dp),
        title = {
            Text("إضافة تنزيل", color = P.Text1, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column(
                Modifier.height(540.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PrismTextField(url, { url = it }, "رابط HTTP / HTTPS / HLS",
                    Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
                Row(
                    Modifier.clip(RoundedCornerShape(7.dp)).clickable {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        url = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    }.padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.ContentPaste, contentDescription = null,
                        tint = P.Accent, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("لصق من الحافظة", color = P.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }
                PrismTextField(fileName, { fileName = it }, "اسم الملف (اختياري)", Modifier.fillMaxWidth())
                PrismTextField(queue, { queue = it }, "الطابور", Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("الاتصالات", color = P.Text2, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    Text("${connections.toInt()} / 32", color = P.Accent, fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold)
                }
                Slider(
                    connections, { connections = it }, valueRange = 1f..32f, steps = 30,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White, activeTrackColor = P.AccentSolid,
                        inactiveTrackColor = P.TrackBg
                    )
                )
                PrismTextField(
                    speedKb, { speedKb = it.filter { ch -> ch.isDigit() } },
                    "حد السرعة KB/s لهذا التنزيل (0 = بلا حد)", Modifier.fillMaxWidth(),
                    keyboardType = KeyboardType.Number
                )
                PrismTextField(
                    delayMinutes, { delayMinutes = it.filter { ch -> ch.isDigit() } },
                    "تأجيل البدء بالدقائق (اختياري)", Modifier.fillMaxWidth(),
                    keyboardType = KeyboardType.Number
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        advanced, { advanced = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = P.AccentSolid, uncheckedColor = P.BorderStrong,
                            checkmarkColor = Color.White
                        )
                    )
                    Text("خيارات متقدمة: Headers / Auth / Proxy / Checksum",
                        color = P.Text2, fontSize = 12.5.sp)
                }
                if (advanced) {
                    PrismTextField(headers, { headers = it }, "Headers، كل سطر: Name: Value",
                        Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
                    PrismTextField(username, { username = it }, "اسم مستخدم Basic Auth", Modifier.fillMaxWidth())
                    PrismTextField(password, { password = it }, "كلمة مرور Basic Auth",
                        Modifier.fillMaxWidth(), password = true)
                    PrismTextField(proxy, { proxy = it }, "Proxy HTTP بصيغة host:port", Modifier.fillMaxWidth())
                    PrismTextField(proxyUsername, { proxyUsername = it }, "مستخدم Proxy", Modifier.fillMaxWidth())
                    PrismTextField(proxyPassword, { proxyPassword = it }, "كلمة مرور Proxy",
                        Modifier.fillMaxWidth(), password = true)
                    Row(
                        Modifier.height(34.dp).clip(RoundedCornerShape(8.dp))
                            .background(P.ControlBg)
                            .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(8.dp))
                            .padding(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SegmentedItem("SHA-256", null, algorithm == "SHA-256") { algorithm = "SHA-256" }
                        SegmentedItem("MD5", null, algorithm == "MD5") { algorithm = "MD5" }
                    }
                    PrismTextField(checksum, { checksum = it }, "البصمة المتوقعة (اختياري)", Modifier.fillMaxWidth())
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(P.Warning.copy(alpha = 0.10f))
                        .border(1.dp, P.Warning.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        "Torrent/magnet واستخراج فيديو/MP3 غير مفعّلة في هذه النسخة؛ لن تُضاف كتنزيل وهمي.",
                        color = P.Warning, fontSize = 12.sp, lineHeight = 17.sp
                    )
                }
            }
        },
        confirmButton = {
            PrismPrimaryButton(
                "إضافة", enabled = url.isNotBlank(),
                onClick = {
                    val proxyParts = proxy.substringBeforeLast(':', "")
                    val proxyPort = proxy.substringAfterLast(':', "").toIntOrNull() ?: 0
                    onAdd(
                        AddRequest(
                            url = url.trim(),
                            fileName = fileName.trim(),
                            connections = connections.toInt(),
                            queue = queue.trim().ifBlank { "الافتراضية" },
                            scheduledAt = delayMinutes.toLongOrNull()?.let {
                                if (it > 0) System.currentTimeMillis() + it * 60_000L else 0L
                            } ?: 0L,
                            speedLimitBps = (speedKb.toLongOrNull() ?: 0L) * 1024L,
                            headers = headers,
                            username = username,
                            password = password,
                            proxyHost = proxyParts,
                            proxyPort = proxyPort,
                            proxyUsername = proxyUsername,
                            proxyPassword = proxyPassword,
                            expectedChecksum = checksum,
                            checksumAlgorithm = algorithm
                        )
                    )
                }
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء", color = P.Text2, fontSize = 13.sp) }
        }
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
                KvRow("الحالة", statusLabel(item.status), P.statusColor(item.status))
                KvRow("التقدم", Format.percent(item.progress) + " • " +
                    Format.bytes(item.downloadedBytes) + " / " + Format.bytes(item.totalBytes))
                KvRow("السرعة", Format.speed(item.speedBytesPerSec) + " • متبقي " + Format.eta(item))
                KvRow("الاتصالات", "${item.connections} • Range: ${if (item.supportsRange) "مدعوم" else "غير مؤكد"}")
                KvRow("الطابور", "${item.queue} • ${item.category}")
                KvRow("أُنشئ", dateText(item.createdAt))
                if (item.scheduledAt > 0) KvRow("مجدول", dateText(item.scheduledAt))
                if (item.localPath.isNotBlank()) KvRow("المسار", item.localPath)
                if (item.error.isNotBlank()) KvRow("الخطأ", item.error, P.Danger)
                if (item.segmentProgress.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Overline("أجزاء التنزيل — خريطة الاتصالات")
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
                Spacer(Modifier.height(14.dp))
                Overline("تحديث رابط منتهي")
                Spacer(Modifier.height(6.dp))
                PrismTextField(newUrl, { newUrl = it }, "الرابط الجديد",
                    Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
                Spacer(Modifier.height(8.dp))
                PrismGhostButton("حفظ الرابط الجديد", onClick = { Engine.updateUrl(item.id, newUrl) },
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(14.dp))
                Overline("جدولة")
                Spacer(Modifier.height(6.dp))
                PrismTextField(
                    delayMinutes, { delayMinutes = it.filter { ch -> ch.isDigit() } },
                    "بعد كم دقيقة؟", Modifier.fillMaxWidth(), keyboardType = KeyboardType.Number
                )
                Spacer(Modifier.height(8.dp))
                PrismGhostButton("جدولة عبر WorkManager", onClick = {
                    val minutes = delayMinutes.toLongOrNull() ?: 0L
                    if (minutes > 0) Engine.schedule(item.id, System.currentTimeMillis() + minutes * 60_000L)
                }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(14.dp))
                Overline("البصمة ${item.checksumAlgorithm}")
                if (item.expectedChecksum.isNotBlank())
                    Text("المتوقعة: ${item.expectedChecksum}", fontSize = 11.sp, color = P.Text3)
                if (item.actualChecksum.isNotBlank())
                    Text("الفعلية: ${item.actualChecksum}", fontSize = 11.sp, color = Color(0xFF2FCBE6))
                Spacer(Modifier.height(6.dp))
                PrismGhostButton("حساب / التحقق من البصمة",
                    onClick = { Engine.verifyChecksum(item.id) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrismGhostButton("فتح", onClick = { openFile(context, item) },
                        icon = Icons.Default.FolderOpen, modifier = Modifier.weight(1f))
                    PrismGhostButton("مشاركة", onClick = { shareFile(context, item) },
                        icon = Icons.Default.Share, modifier = Modifier.weight(1f))
                    PrismGhostButton(
                        if (item.hiddenInVault) "إخراج من الخزنة" else "إخفاء بالخزنة",
                        onClick = {
                            if (item.hiddenInVault) Engine.moveFromVault(item.id)
                            else Engine.moveToVault(item.id)
                        },
                        icon = Icons.Default.Lock, modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                PrismGhostButton("حذف التنزيل والملف",
                    onClick = { Engine.remove(item.id, deleteFile = true); onDismiss() },
                    icon = Icons.Default.Delete, danger = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق", color = P.Accent, fontSize = 13.sp) }
        }
    )
}

@Composable
private fun QueuesScreen(items: List<DownloadItem>, onAdd: () -> Unit) {
    val queues = items.groupBy { it.queue }.toSortedMap()
    Column(Modifier.fillMaxSize()) {
        TitleRow("الطوابير", "بدء وإيقاف وحذف كل طابور • الجدولة الفردية من التفاصيل")
        if (queues.isEmpty()) {
            PrismEmptyState(
                icon = Icons.Default.QueueMusic,
                title = "لا توجد طوابير بعد",
                body = "أضف تنزيلاً واختر اسم طابور له.",
                action = { PrismPrimaryButton("إضافة تنزيل", onClick = onAdd, icon = Icons.Default.Add) }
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
                                Text("$activeCount جارٍ", color = P.Accent, fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                            } else {
                                CountPill(queueItems.size)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${queueItems.size} عنصر • " +
                                "${queueItems.count { it.status == DownloadStatus.SCHEDULED }} مجدول • " +
                                "${queueItems.count { it.status == DownloadStatus.COMPLETED }} مكتمل • " +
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
                            PrismGhostButton("بدء الطابور", onClick = { Engine.startAll(queue) },
                                icon = Icons.Default.PlayArrow, modifier = Modifier.weight(1f))
                            PrismGhostButton("إيقافه", onClick = { Engine.pauseAll(queue) },
                                icon = Icons.Default.Pause, modifier = Modifier.weight(1f))
                            PrismGhostButton("حذف عناصره",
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
    val completed = items.filter { it.status == DownloadStatus.COMPLETED }
    val byCategory = items.groupBy { it.category }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TitleRow("الإحصائيات", "نظرة عامة على التنزيلات والسرعة")
        SpeedCard(items)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StatTile("كل التنزيلات", items.size.toString(), Modifier.weight(1f))
            StatTile("مكتمل", completed.size.toString(), Modifier.weight(1f), P.Success)
            StatTile("جارٍ", items.count { it.isActive }.toString(), Modifier.weight(1f), P.Accent)
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StatTile("نُزّل فعلياً",
                Format.bytes(items.sumOf { it.downloadedBytes.coerceAtLeast(0) }), Modifier.weight(1f))
            StatTile("سرعة حالية",
                Format.speed(items.filter { it.isActive }.sumOf { it.speedBytesPerSec }),
                Modifier.weight(1f), P.Accent)
            StatTile("فشل / ملغي",
                items.count {
                    it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
                }.toString(), Modifier.weight(1f), P.Danger)
        }
        Spacer(Modifier.height(18.dp))
        Overline("حسب التصنيف", Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(8.dp))
        if (byCategory.isEmpty()) {
            Text("لا توجد بيانات بعد", color = P.Text3, fontSize = 12.5.sp,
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
                            Text(category, color = P.Text1, fontSize = 13.sp,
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
        Overline("حسب الحالة", Modifier.padding(horizontal = 16.dp))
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
private fun SettingsScreen(settings: AppSettings, items: List<DownloadItem>) {
    val context = LocalContext.current
    var local by remember(settings) { mutableStateOf(settings) }
    var globalSpeedKb by remember(settings.globalSpeedLimitBps) {
        mutableStateOf(if (settings.globalSpeedLimitBps > 0) (settings.globalSpeedLimitBps / 1024).toString() else "")
    }
    var importText by remember { mutableStateOf("") }
    var vaultPin by remember { mutableStateOf("") }
    var vaultUnlocked by remember { mutableStateOf(false) }
    val store = remember { Engine.store() }

    fun save(updated: AppSettings) {
        local = updated
        Engine.updateSettings(updated)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TitleRow("الإعدادات", "المحرك والتنبيهات والخزنة")

        SettingsSection("المحرك") {
            SettingSliderRow("تنزيلات متزامنة", "${local.maxConcurrent} / 30",
                local.maxConcurrent.toFloat(), 1f..30f, 28) {
                save(local.copy(maxConcurrent = it.toInt().coerceIn(1, 30)))
            }
            SettingSliderRow("اتصالات افتراضية لكل ملف", "${local.defaultConnections} / 32",
                local.defaultConnections.toFloat(), 1f..32f, 30) {
                save(local.copy(defaultConnections = it.toInt().coerceIn(1, 32)))
            }
            PrismTextField(
                globalSpeedKb,
                { value ->
                    globalSpeedKb = value.filter { it.isDigit() }
                    save(local.copy(globalSpeedLimitBps = (globalSpeedKb.toLongOrNull() ?: 0L) * 1024L))
                },
                "حد السرعة العام KB/s (فارغ/0 = بلا حد)", Modifier.fillMaxWidth(),
                keyboardType = KeyboardType.Number
            )
            SettingSwitch("Wi-Fi فقط", local.wifiOnly) { save(local.copy(wifiOnly = it)) }
            SettingSwitch("إعادة محاولة تلقائية", local.autoRetry) { save(local.copy(autoRetry = it)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismTextField(
                    local.maxRetries.toString(),
                    { save(local.copy(maxRetries = it.filter { ch -> ch.isDigit() }.toIntOrNull()?.coerceIn(0, 100) ?: 0)) },
                    "أقصى محاولات", Modifier.weight(1f), keyboardType = KeyboardType.Number
                )
                PrismTextField(
                    local.retryDelaySeconds.toString(),
                    { save(local.copy(retryDelaySeconds = it.filter { ch -> ch.isDigit() }.toIntOrNull()?.coerceIn(1, 3600) ?: 1)) },
                    "تأخير المحاولة/ث", Modifier.weight(1f), keyboardType = KeyboardType.Number
                )
            }
            PrismTextField(
                local.downloadFolderName,
                { save(local.copy(downloadFolderName = it)) },
                "اسم مجلد التنزيل داخل Downloads الخاص بالتطبيق", Modifier.fillMaxWidth()
            )
            Text(
                "المسار الحالي: ${Engine.downloadDirectory().absolutePath}",
                color = P.Text3, fontSize = 11.sp, lineHeight = 15.sp
            )
        }

        SettingsSection("التنبيهات والحافظة") {
            SettingSwitch("صوت عند الاكتمال", local.notifySound) { save(local.copy(notifySound = it)) }
            SettingSwitch("اهتزاز عند الاكتمال", local.notifyVibration) { save(local.copy(notifyVibration = it)) }
            SettingSwitch("مراقبة الحافظة عند فتح التطبيق", local.clipboardMonitor) {
                save(local.copy(clipboardMonitor = it))
            }
            Text(
                "أندرويد يقيّد قراءة الحافظة بالخلفية، لذلك الفحص يحدث عند عودة التطبيق للمقدمة فقط.",
                color = P.Text3, fontSize = 12.sp, lineHeight = 17.sp
            )
        }

        SettingsSection("استيراد وتصدير الروابط") {
            PrismTextField(
                importText, { importText = it }, "الصق روابط، كل رابط بسطر أو ضمن نص",
                Modifier.fillMaxWidth(), singleLine = false, minLines = 3
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismPrimaryButton("استيراد وبدء", onClick = {
                    val count = Engine.importLinks(importText)
                    Engine.showMessage("استُورد $count رابط")
                    importText = ""
                }, modifier = Modifier.weight(1f))
                PrismGhostButton("تصدير للحافظة", onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("download links", Engine.exportLinks()))
                    Engine.showMessage("نُسخت روابط التنزيلات إلى الحافظة")
                }, modifier = Modifier.weight(1f))
            }
        }

        SettingsSection("الخزنة المخفية") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, contentDescription = null,
                    tint = Color(0xFFF2C14E), modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(9.dp))
                Text(
                    if (store.hasVaultPin()) "الخزنة محمية بـ PIN. الملفات المخفية: ${items.count { it.hiddenInVault }}"
                    else "عيّن PIN أولاً، ثم اخفِ ملفاً مكتملاً من تفاصيله.",
                    color = P.Text2, fontSize = 12.5.sp, lineHeight = 17.sp
                )
            }
            PrismTextField(
                vaultPin, { vaultPin = it.filter { ch -> ch.isDigit() }.take(12) },
                "PIN الخزنة", Modifier.fillMaxWidth(),
                keyboardType = KeyboardType.NumberPassword, password = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismPrimaryButton(
                    if (store.hasVaultPin()) "تغيير PIN" else "تعيين PIN",
                    onClick = {
                        if (vaultPin.length < 4) Engine.showMessage("اختر PIN من 4 أرقام على الأقل")
                        else {
                            store.setVaultPin(vaultPin)
                            vaultUnlocked = true
                            Engine.showMessage("حُفظ PIN الخزنة")
                        }
                    }, modifier = Modifier.weight(1f)
                )
                PrismGhostButton("فتح الخزنة", onClick = {
                    vaultUnlocked = store.verifyVaultPin(vaultPin)
                    Engine.showMessage(if (vaultUnlocked) "فُتحت الخزنة" else "PIN غير صحيح")
                }, modifier = Modifier.weight(1f))
            }
            if (vaultUnlocked) {
                val hidden = items.filter { it.hiddenInVault }
                if (hidden.isEmpty()) Text("لا توجد ملفات مخفية", color = P.Text3, fontSize = 12.5.sp)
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
                            Text("فتح", color = P.Accent, fontSize = 12.5.sp)
                        }
                        TextButton(onClick = { Engine.moveFromVault(item.id) }) {
                            Text("إخراج", color = P.Text2, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }

        SettingsSection("غير مفعّل في هذه النسخة") {
            listOf(
                "Torrent / magnet: واجهة تكامل جاهزة، بلا محرك فعلي بعد.",
                "استخراج فيديو/MP3 من المواقع: غير مفعّل؛ تنزيل رابط ملف أو HLS مباشر يعمل.",
                "FTP/FTPS وDASH وHLS المشفر AES/DRM: غير مدعومة في v1.",
                "التكامل مع متصفحات خارجية كإضافة: غير موجود؛ المتصفح الداخلي ومشاركة الروابط يعملان."
            ).forEach { line ->
                Row(verticalAlignment = Alignment.Top) {
                    StatusDot(Color(0xFFF2C14E), size = 5.dp)
                    Spacer(Modifier.width(9.dp))
                    Text(line, color = P.Text2, fontSize = 12.5.sp, lineHeight = 17.sp)
                }
            }
        }

        SettingsSection("حول") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF2A2B3A), Color(0xFF0C0D14))))
                        .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp))
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text("TRISM+ DOWNLOAD MANAGER", color = P.Text1, fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    Text("الإصدار 1.0.0 — تنفيذ أصلي بواجهة Prism", color = P.Text3, fontSize = 11.5.sp)
                }
            }
            Box(Modifier.fillMaxWidth().height(2.dp).clip(CircleShape).background(P.GradientPrism))
            Text(
                "Prism مفتوح المصدر برخصة MIT، وحقوقه لأصحابه. لم يُنسخ كود أو أصول 1DM+.",
                color = P.Text3, fontSize = 12.sp, lineHeight = 17.sp
            )
            Text("نزّل فقط المحتوى الذي تملك حق تنزيله.", color = Color(0xFFF2C14E), fontSize = 12.sp)
        }
        Spacer(Modifier.height(90.dp))
    }
}

/** Settings panel: overline section title over a raised 12dp panel. */
@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Overline(title, Modifier.padding(horizontal = 4.dp, vertical = 6.dp))
        Column(
            Modifier.fillMaxWidth().panel().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) { content() }
    }
}

@Composable
private fun SettingSliderRow(
    label: String, valueText: String, value: Float,
    range: ClosedFloatingPointRange<Float>, steps: Int,
    onChange: (Float) -> Unit
) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = P.Text2, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f), maxLines = 1)
            Text(valueText, color = P.Accent, fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Slider(
            value, onChange, valueRange = range, steps = steps,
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
        Modifier.fillMaxWidth().height(40.dp).clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = P.Text1, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1)
        Switch(
            checked = checked, onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White, checkedTrackColor = P.AccentSolid,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = Color.White, uncheckedTrackColor = Color(0x29FFFFFF),
                uncheckedBorderColor = P.BorderSubtle
            )
        )
    }
}

fun statusLabel(status: DownloadStatus): String = when (status) {
    DownloadStatus.QUEUED -> "بالانتظار"
    DownloadStatus.SCHEDULED -> "مجدول"
    DownloadStatus.DOWNLOADING -> "جارٍ"
    DownloadStatus.PAUSED -> "متوقف"
    DownloadStatus.COMPLETED -> "مكتمل"
    DownloadStatus.FAILED -> "فشل"
    DownloadStatus.CANCELLED -> "ملغي"
}

private fun dateText(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(millis))

private fun fileUri(context: Context, item: DownloadItem): Uri? {
    val file = File(item.localPath)
    if (!file.exists()) {
        Engine.showMessage("الملف غير موجود في المسار المحفوظ")
        return null
    }
    return FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
}

private fun mimeType(item: DownloadItem): String {
    val ext = item.fileName.substringAfterLast('.', "").lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
}

private fun openFile(context: Context, item: DownloadItem) {
    val uri = fileUri(context, item) ?: return
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mimeType(item))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "فتح الملف")) }
        .onFailure { Engine.showMessage("لا يوجد تطبيق مناسب لفتح هذا الملف") }
}

private fun shareFile(context: Context, item: DownloadItem) {
    val uri = fileUri(context, item) ?: return
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType(item)
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "مشاركة الملف")) }
        .onFailure { Engine.showMessage("تعذرت مشاركة الملف") }
}
