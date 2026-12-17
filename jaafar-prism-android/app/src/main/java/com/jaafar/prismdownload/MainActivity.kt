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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Prism design tokens (MIT-licensed Prism, app/src/design/tokens.css — "Obsidian" dark theme)
private val Bg = Color(0xFF07080B)          // --bg-canvas
private val Panel = Color(0xFF14151C)       // --surface-raised
private val Panel2 = Color(0xFF0D0E13)      // --surface-base
private val Accent = Color(0xFF8E8CFF)      // --accent (prism violet-blue)
private val AccentSolid = Color(0xFF6461F2) // --accent-solid
private val Cyan = Color(0xFF2FCBE6)        // --spectrum-4
private val Pink = Color(0xFFFF7F8F)        // --spectrum-8
private val Gold = Color(0xFFF2C14E)        // --spectrum-7
private val Muted = Color(0xFFA3A7B5)       // --text-secondary
private val Tertiary = Color(0xFF888DA1)    // --text-tertiary
private val BorderSubtle = Color(0x14FFFFFF)
private val Spectrum = listOf(
    Color(0xFF8B7BFF), Color(0xFF6A8CFF), Color(0xFF46A8FF), Color(0xFF2FCBE6),
    Color(0xFF2ED3A9), Color(0xFF7AD66A), Color(0xFFF2C14E)
)

enum class Screen(val label: String) {
    Downloads("التنزيلات"), Browser("المتصفح"), Queues("الطوابير"),
    Stats("إحصائيات"), Settings("الإعدادات")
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
        primary = Accent, secondary = Cyan, tertiary = Gold,
        background = Bg, surface = Panel2, onBackground = Color.White, onSurface = Color.White
    )
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = scheme) {
            Surface(Modifier.fillMaxSize(), color = Bg) {
                Scaffold(
                    containerColor = Color.Transparent,
                    snackbarHost = { SnackbarHost(snackbar) },
                    topBar = {
                        TopAppBar(
                            title = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
                                            .background(Brush.linearGradient(listOf(AccentSolid, Color(0xFF4F4BE0)))),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.FileDownload, contentDescription = null,
                                            tint = Color.White, modifier = Modifier.size(19.dp))
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text("TRISM+", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                        Text("DOWNLOAD MANAGER", color = Tertiary, fontSize = 10.sp)
                                    }
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg)
                        )
                    },
                    bottomBar = {
                        NavigationBar(containerColor = Color(0xFF0D0E13)) {
                            NavigationBarItem(
                                selected = screen == Screen.Downloads,
                                onClick = { screen = Screen.Downloads },
                                icon = { Icon(Icons.Default.Download, contentDescription = null) },
                                label = { Text(Screen.Downloads.label) }
                            )
                            NavigationBarItem(
                                selected = screen == Screen.Browser,
                                onClick = { screen = Screen.Browser },
                                icon = { Icon(Icons.Default.Language, contentDescription = null) },
                                label = { Text(Screen.Browser.label) }
                            )
                            NavigationBarItem(
                                selected = screen == Screen.Queues,
                                onClick = { screen = Screen.Queues },
                                icon = { Icon(Icons.Default.QueueMusic, contentDescription = null) },
                                label = { Text(Screen.Queues.label) }
                            )
                            NavigationBarItem(
                                selected = screen == Screen.Stats,
                                onClick = { screen = Screen.Stats },
                                icon = { Icon(Icons.Default.BarChart, contentDescription = null) },
                                label = { Text(Screen.Stats.label) }
                            )
                            NavigationBarItem(
                                selected = screen == Screen.Settings,
                                onClick = { screen = Screen.Settings },
                                icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                label = { Text(Screen.Settings.label) }
                            )
                        }
                    },
                    floatingActionButton = {
                        if (screen == Screen.Downloads || screen == Screen.Queues) {
                            FloatingActionButton(onClick = { showAdd = true }, containerColor = AccentSolid) {
                                Icon(Icons.Default.Add, contentDescription = "إضافة تنزيل", tint = Color.White)
                            }
                        }
                    }
                ) { padding ->
                    Box(
                        Modifier.fillMaxSize().padding(padding)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF10101A), Bg, Bg)
                                )
                            )
                    ) {
                        when (screen) {
                            Screen.Downloads -> DownloadsScreen(
                                items = items,
                                onDetails = { detailsId = it },
                                onAdd = { showAdd = true }
                            )
                            Screen.Browser -> BrowserScreen()
                            Screen.Queues -> QueuesScreen(items)
                            Screen.Stats -> StatsScreen(items)
                            Screen.Settings -> SettingsScreen(settings, items)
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

@Composable
private fun BeamHeader(items: List<DownloadItem>) {
    val active = items.filter { it.isActive }
    val totalSpeed = active.sumOf { it.speedBytesPerSec }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
            .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp)),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(Format.speed(totalSpeed), fontWeight = FontWeight.Bold,
                        fontSize = 22.sp, color = Color(0xFFECEEF4))
                    Text("السرعة الحالية", color = Tertiary, fontSize = 11.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${active.size}", fontWeight = FontWeight.Bold, fontSize = 22.sp, color = Accent)
                    Text("جارٍ الآن", color = Tertiary, fontSize = 11.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${items.count { it.status == DownloadStatus.COMPLETED }}",
                        fontWeight = FontWeight.Bold, fontSize = 22.sp, color = Color(0xFF3DD68C))
                    Text("مكتمل", color = Tertiary, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(99.dp))
                    .background(Brush.horizontalGradient(Spectrum))
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadsScreen(items: List<DownloadItem>, onDetails: (String) -> Unit, onAdd: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("الكل") }
    var status by remember { mutableStateOf("الكل") }
    var sort by remember { mutableStateOf("الأحدث") }
    val categories = listOf("الكل", "فيديو", "صوت", "صور", "مستندات", "أرشيف", "تطبيقات", "أخرى")
    val statuses = listOf("الكل", "جارٍ", "متوقف", "مكتمل", "فشل", "مجدول")
    val sorts = listOf("الأحدث", "الأقدم", "الاسم", "الحجم", "التقدم")

    val visible = items.filter { item ->
        (category == "الكل" || item.category == category) &&
            (status == "الكل" || statusLabel(item.status) == status) &&
            (query.isBlank() || item.fileName.contains(query, true) || item.url.contains(query, true) || item.queue.contains(query, true))
    }.let { filtered ->
        when (sort) {
            "الأقدم" -> filtered.sortedBy { it.createdAt }
            "الاسم" -> filtered.sortedBy { it.fileName.lowercase() }
            "الحجم" -> filtered.sortedByDescending { it.totalBytes }
            "التقدم" -> filtered.sortedByDescending { it.progress }
            else -> filtered.sortedByDescending { it.createdAt }
        }
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item { BeamHeader(items) }
        item {
            Column(Modifier.padding(horizontal = 12.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    placeholder = { Text("بحث بالاسم أو الرابط أو الطابور", color = Tertiary) }
                )
                Spacer(Modifier.height(6.dp))
                ChipRow(statuses, status) { status = it }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterMenu("التصنيف", categories, category, Modifier.weight(1f)) { category = it }
                    FilterMenu("الترتيب", sorts, sort, Modifier.weight(1f)) { sort = it }
                    IconButton(onClick = { Engine.startAll() }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "بدء الكل", tint = Accent)
                    }
                    IconButton(onClick = { Engine.pauseAll() }) {
                        Icon(Icons.Default.Pause, contentDescription = "إيقاف الكل", tint = Muted)
                    }
                    IconButton(onClick = { Engine.removeAll(deleteFiles = false) }) {
                        Icon(Icons.Default.Delete, contentDescription = "حذف القائمة", tint = Muted)
                    }
                }
            }
        }
        if (visible.isEmpty()) {
            item {
                Card(
                    Modifier.fillMaxWidth().padding(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Panel),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(44.dp), tint = Cyan)
                        Spacer(Modifier.height(10.dp))
                        Text("لا توجد تنزيلات مطابقة", fontWeight = FontWeight.Bold)
                        Text("أضف رابط HTTP/HTTPS أو HLS لبدء تنزيل فعلي.", color = Muted)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onAdd) { Text("إضافة تنزيل") }
                    }
                }
            }
        }
        items(visible, key = { it.id }) { item ->
            DownloadCard(item = item, onClick = { onDetails(item.id) })
        }
        item { Spacer(Modifier.height(90.dp)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChipRow(values: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        values.forEach { value ->
            FilterChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                label = { Text(value) }
            )
        }
    }
}

@Composable
private fun FilterMenu(
    label: String, values: List<String>, selected: String,
    modifier: Modifier = Modifier, onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label: $selected", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            values.forEach { value ->
                DropdownMenuItem(
                    text = { Text(value) },
                    onClick = { onSelect(value); expanded = false }
                )
            }
        }
    }
}

@Composable
private fun DownloadCard(item: DownloadItem, onClick: () -> Unit) {
    val context = LocalContext.current
    val statusColor = when (item.status) {
        DownloadStatus.DOWNLOADING -> Accent
        DownloadStatus.COMPLETED -> Color(0xFF3DD68C)
        DownloadStatus.PAUSED -> Color(0xFFF5B544)
        DownloadStatus.FAILED, DownloadStatus.CANCELLED -> Color(0xFFFF6B6B)
        DownloadStatus.SCHEDULED -> Color(0xFF5CC8F0)
        DownloadStatus.QUEUED -> Color(0xFF8A8FA0)
    }
    val typeColor = when (item.category) {
        "فيديو" -> Color(0xFF8B7BFF)
        "صوت" -> Color(0xFFFF7F8F)
        "صور" -> Color(0xFF2ED3A9)
        "أرشيف" -> Color(0xFFF2C14E)
        "مستندات" -> Color(0xFF46A8FF)
        "تطبيقات" -> Color(0xFFA3A7B5)
        else -> Color(0xFF80859A)
    }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)
            .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(42.dp).clip(RoundedCornerShape(10.dp))
                        .background(typeColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(item.category.take(1), fontWeight = FontWeight.Bold,
                        color = typeColor, fontSize = 16.sp)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.fileName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            statusLabel(item.status) + " • " + item.category +
                                if (item.hiddenInVault) " • في الخزنة" else "",
                            color = Tertiary, fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(Format.percent(item.progress), color = statusColor,
                    fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { item.progress },
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp)),
                color = statusColor,
                trackColor = Color(0x14FFFFFF)
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    Format.bytes(item.downloadedBytes) + " / " + Format.bytes(item.totalBytes),
                    color = Muted, fontSize = 12.sp
                )
                if (item.isActive) {
                    Text(
                        Format.speed(item.speedBytesPerSec) + "  •  " + Format.eta(item),
                        color = Muted, fontSize = 12.sp
                    )
                }
            }
            if (item.isHls && item.hlsTotalSegments > 0) {
                Spacer(Modifier.height(4.dp))
                Text("HLS: مقطع ${item.hlsNextSegment} من ${item.hlsTotalSegments}",
                    color = Gold, fontSize = 11.sp)
            }
            if (item.error.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(item.error, color = Color(0xFFFF6B6B), fontSize = 11.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(4.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${item.connections} اتصال • ${item.queue}",
                    color = Tertiary, fontSize = 11.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (item.isActive) {
                    IconButton(onClick = { Engine.pause(item.id) }) {
                        Icon(Icons.Default.Pause, contentDescription = "إيقاف مؤقت", tint = Accent)
                    }
                    IconButton(onClick = { Engine.cancel(item.id) }) {
                        Icon(Icons.Default.Stop, contentDescription = "إلغاء", tint = Muted)
                    }
                } else if (item.status != DownloadStatus.COMPLETED) {
                    IconButton(onClick = { Engine.start(item.id) }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "بدء أو استئناف", tint = Accent)
                    }
                    IconButton(onClick = { Engine.retry(item.id) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "إعادة المحاولة", tint = Muted)
                    }
                }
                if (item.status == DownloadStatus.COMPLETED) {
                    IconButton(onClick = { openFile(context, item) }) {
                        Icon(Icons.Default.Folder, contentDescription = "فتح الملف", tint = Accent)
                    }
                    IconButton(onClick = { shareFile(context, item) }) {
                        Icon(Icons.Default.Share, contentDescription = "مشاركة الملف", tint = Muted)
                    }
                }
                IconButton(onClick = { Engine.remove(item.id, deleteFile = false) }) {
                    Icon(Icons.Default.Delete, contentDescription = "حذف من القائمة", tint = Tertiary)
                }
            }
        }
    }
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

@OptIn(ExperimentalMaterial3Api::class)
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
        title = { Text("إضافة تنزيل فعلي") },
        text = {
            Column(Modifier.height(560.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = url, onValueChange = { url = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("رابط HTTP / HTTPS / HLS") },
                    singleLine = false, minLines = 2
                )
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    url = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                }) {
                    Icon(Icons.Default.ContentPaste, contentDescription = null)
                    Spacer(Modifier.width(5.dp)); Text("لصق من الحافظة")
                }
                OutlinedTextField(fileName, { fileName = it }, Modifier.fillMaxWidth(), label = { Text("اسم الملف (اختياري)") }, singleLine = true)
                OutlinedTextField(queue, { queue = it }, Modifier.fillMaxWidth(), label = { Text("الطابور") }, singleLine = true)
                Spacer(Modifier.height(10.dp))
                Text("الاتصالات: ${connections.toInt()} (الحد الأقصى 32)")
                Slider(connections, { connections = it }, valueRange = 1f..32f, steps = 30)
                OutlinedTextField(
                    speedKb, { speedKb = it.filter { ch -> ch.isDigit() } }, Modifier.fillMaxWidth(),
                    label = { Text("حد السرعة KB/s لهذا التنزيل (0 = بلا حد)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true
                )
                OutlinedTextField(
                    delayMinutes, { delayMinutes = it.filter { ch -> ch.isDigit() } }, Modifier.fillMaxWidth(),
                    label = { Text("تأجيل البدء بالدقائق (اختياري)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(advanced, { advanced = it })
                    Text("خيارات متقدمة: Headers / Auth / Proxy / Checksum")
                }
                if (advanced) {
                    OutlinedTextField(headers, { headers = it }, Modifier.fillMaxWidth(),
                        label = { Text("Headers، كل سطر: Name: Value") }, minLines = 2)
                    OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth(),
                        label = { Text("اسم مستخدم Basic Auth") }, singleLine = true)
                    OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(),
                        label = { Text("كلمة مرور Basic Auth") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(proxy, { proxy = it }, Modifier.fillMaxWidth(),
                        label = { Text("Proxy HTTP بصيغة host:port") }, singleLine = true)
                    OutlinedTextField(proxyUsername, { proxyUsername = it }, Modifier.fillMaxWidth(),
                        label = { Text("مستخدم Proxy") }, singleLine = true)
                    OutlinedTextField(proxyPassword, { proxyPassword = it }, Modifier.fillMaxWidth(),
                        label = { Text("كلمة مرور Proxy") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation())
                    Row {
                        FilterChip(algorithm == "SHA-256", { algorithm = "SHA-256" }, label = { Text("SHA-256") })
                        Spacer(Modifier.width(8.dp))
                        FilterChip(algorithm == "MD5", { algorithm = "MD5" }, label = { Text("MD5") })
                    }
                    OutlinedTextField(checksum, { checksum = it }, Modifier.fillMaxWidth(),
                        label = { Text("البصمة المتوقعة (اختياري)") }, singleLine = true)
                }
                Text(
                    "Torrent/magnet واستخراج فيديو/MP3 غير مفعّلة في هذه النسخة؛ لن تُضاف كتنزيل وهمي.",
                    color = Gold, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp)
                )
            }
        },
        confirmButton = {
            Button(
                enabled = url.isNotBlank(),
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
            ) { Text("إضافة") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun DetailsDialog(item: DownloadItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var newUrl by remember(item.id) { mutableStateOf(item.url) }
    var delayMinutes by remember { mutableStateOf("60") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.fileName, maxLines = 2) },
        text = {
            Column(Modifier.height(560.dp).verticalScroll(rememberScrollState())) {
                Text("الحالة: ${statusLabel(item.status)}")
                Text("الحجم: " + Format.bytes(item.downloadedBytes) + " / " + Format.bytes(item.totalBytes))
                Text("السرعة: " + Format.speed(item.speedBytesPerSec) + " • متبقي: " + Format.eta(item))
                Text("الاتصالات: ${item.connections} • Range: ${if (item.supportsRange) "مدعوم" else "غير مؤكد"}")
                Text("الطابور: ${item.queue} • التصنيف: ${item.category}")
                Text("أُنشئ: ${dateText(item.createdAt)}")
                if (item.scheduledAt > 0) Text("مجدول: ${dateText(item.scheduledAt)}")
                if (item.localPath.isNotBlank()) Text("المسار: ${item.localPath}", color = Muted, fontSize = 12.sp)
                if (item.error.isNotBlank()) Text("الخطأ: ${item.error}", color = Color(0xFFFCA5A5))
                if (item.segmentProgress.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("أجزاء التنزيل", fontWeight = FontWeight.Bold)
                    item.segmentProgress.forEachIndexed { index, bytes ->
                        Text("جزء ${index + 1}: ${Format.bytes(bytes)}", color = Muted, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("تحديث رابط منتهي", fontWeight = FontWeight.Bold)
                OutlinedTextField(newUrl, { newUrl = it }, Modifier.fillMaxWidth(), minLines = 2)
                Button(onClick = { Engine.updateUrl(item.id, newUrl) }, Modifier.fillMaxWidth()) {
                    Text("حفظ الرابط الجديد")
                }
                Spacer(Modifier.height(12.dp))
                Text("جدولة", fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    delayMinutes, { delayMinutes = it.filter { ch -> ch.isDigit() } },
                    Modifier.fillMaxWidth(), label = { Text("بعد كم دقيقة؟") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true
                )
                OutlinedButton(
                    onClick = {
                        val minutes = delayMinutes.toLongOrNull() ?: 0L
                        if (minutes > 0) Engine.schedule(item.id, System.currentTimeMillis() + minutes * 60_000L)
                    },
                    Modifier.fillMaxWidth()
                ) { Text("جدولة عبر WorkManager") }
                Spacer(Modifier.height(12.dp))
                Text("البصمة ${item.checksumAlgorithm}", fontWeight = FontWeight.Bold)
                if (item.expectedChecksum.isNotBlank()) Text("المتوقعة: ${item.expectedChecksum}", fontSize = 11.sp, color = Muted)
                if (item.actualChecksum.isNotBlank()) Text("الفعلية: ${item.actualChecksum}", fontSize = 11.sp, color = Cyan)
                OutlinedButton(onClick = { Engine.verifyChecksum(item.id) }, Modifier.fillMaxWidth()) {
                    Text("حساب / التحقق من البصمة")
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = { openFile(context, item) }) { Text("فتح") }
                    TextButton(onClick = { shareFile(context, item) }) { Text("مشاركة") }
                    TextButton(onClick = {
                        if (item.hiddenInVault) Engine.moveFromVault(item.id) else Engine.moveToVault(item.id)
                    }) { Text(if (item.hiddenInVault) "إخراج من الخزنة" else "إخفاء بالخزنة") }
                }
                OutlinedButton(
                    onClick = { Engine.remove(item.id, deleteFile = true); onDismiss() },
                    Modifier.fillMaxWidth()
                ) { Text("حذف التنزيل والملف") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}

@Composable
private fun QueuesScreen(items: List<DownloadItem>) {
    val queues = items.groupBy { it.queue }.toSortedMap()
    LazyColumn(Modifier.fillMaxSize().padding(12.dp)) {
        item {
            Text("الطوابير والجدولة", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Text("كل طابور يمكن بدؤه أو إيقافه أو حذف عناصره. الجدولة الفردية من تفاصيل التنزيل.", color = Muted)
            Spacer(Modifier.height(14.dp))
        }
        if (queues.isEmpty()) {
            item { Text("لا توجد طوابير بعد. أضف تنزيلاً واختر اسم طابور.", color = Muted) }
        }
        items(queues.entries.toList(), key = { it.key }) { (queue, queueItems) ->
            Card(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Panel)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(queue, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(
                        "${queueItems.size} عنصر • ${queueItems.count { it.isActive }} جارٍ • " +
                            "${queueItems.count { it.status == DownloadStatus.SCHEDULED }} مجدول • " +
                            Format.bytes(queueItems.sumOf { it.downloadedBytes.coerceAtLeast(0) }),
                        color = Muted
                    )
                    Spacer(Modifier.height(8.dp))
                    queueItems.take(5).forEach { item ->
                        Text("• ${item.fileName} — ${statusLabel(item.status)} ${(item.progress * 100).toInt()}%", maxLines = 1)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { Engine.startAll(queue) }) { Text("بدء الطابور") }
                        TextButton(onClick = { Engine.pauseAll(queue) }) { Text("إيقافه") }
                        TextButton(onClick = { Engine.removeAll(queue, deleteFiles = false) }) { Text("حذف عناصره") }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(80.dp)) }
    }
}

@Composable
private fun StatsScreen(items: List<DownloadItem>) {
    val completed = items.filter { it.status == DownloadStatus.COMPLETED }
    val byCategory = items.groupBy { it.category }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
        Text("الإحصائيات", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard("كل التنزيلات", items.size.toString(), Modifier.weight(1f))
            StatCard("مكتمل", completed.size.toString(), Modifier.weight(1f))
            StatCard("جارٍ", items.count { it.isActive }.toString(), Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard("نُزّل فعلياً", Format.bytes(items.sumOf { it.downloadedBytes.coerceAtLeast(0) }), Modifier.weight(1f))
            StatCard("سرعة حالية", Format.speed(items.filter { it.isActive }.sumOf { it.speedBytesPerSec }), Modifier.weight(1f))
        }
        Spacer(Modifier.height(18.dp))
        Text("حسب التصنيف", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        if (byCategory.isEmpty()) Text("لا توجد بيانات بعد", color = Muted)
        byCategory.entries.sortedByDescending { it.value.size }.forEach { (category, list) ->
            Card(
                Modifier.fillMaxWidth().padding(vertical = 5.dp),
                colors = CardDefaults.cardColors(containerColor = Panel),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(category, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    Text("${list.size} • ${Format.bytes(list.sumOf { it.downloadedBytes.coerceAtLeast(0) })}", color = Muted)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("حسب الحالة", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        DownloadStatus.values().forEach { status ->
            val count = items.count { it.status == status }
            if (count > 0) Text("${statusLabel(status)}: $count", color = Muted)
        }
        Spacer(Modifier.height(80.dp))
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(14.dp)) {
            Text(value, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = Cyan)
            Text(label, color = Muted, fontSize = 12.sp)
        }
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

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
        Text("الإعدادات", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(14.dp))

        SettingsCard("المحرك") {
            Text("تنزيلات متزامنة: ${local.maxConcurrent} (حتى 30)")
            Slider(
                local.maxConcurrent.toFloat(),
                { save(local.copy(maxConcurrent = it.toInt().coerceIn(1, 30))) },
                valueRange = 1f..30f, steps = 28
            )
            Text("اتصالات افتراضية لكل ملف: ${local.defaultConnections} (حتى 32)")
            Slider(
                local.defaultConnections.toFloat(),
                { save(local.copy(defaultConnections = it.toInt().coerceIn(1, 32))) },
                valueRange = 1f..32f, steps = 30
            )
            OutlinedTextField(
                globalSpeedKb,
                { value ->
                    globalSpeedKb = value.filter { it.isDigit() }
                    save(local.copy(globalSpeedLimitBps = (globalSpeedKb.toLongOrNull() ?: 0L) * 1024L))
                },
                Modifier.fillMaxWidth(),
                label = { Text("حد السرعة العام KB/s (فارغ/0 = بلا حد)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true
            )
            SettingSwitch("Wi-Fi فقط", local.wifiOnly) { save(local.copy(wifiOnly = it)) }
            SettingSwitch("إعادة محاولة تلقائية", local.autoRetry) { save(local.copy(autoRetry = it)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    local.maxRetries.toString(),
                    { save(local.copy(maxRetries = it.filter { ch -> ch.isDigit() }.toIntOrNull()?.coerceIn(0, 100) ?: 0)) },
                    Modifier.weight(1f), label = { Text("أقصى محاولات") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true
                )
                OutlinedTextField(
                    local.retryDelaySeconds.toString(),
                    { save(local.copy(retryDelaySeconds = it.filter { ch -> ch.isDigit() }.toIntOrNull()?.coerceIn(1, 3600) ?: 1)) },
                    Modifier.weight(1f), label = { Text("تأخير المحاولة/ث") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true
                )
            }
            OutlinedTextField(
                local.downloadFolderName,
                { save(local.copy(downloadFolderName = it)) },
                Modifier.fillMaxWidth(),
                label = { Text("اسم مجلد التنزيل داخل Downloads الخاص بالتطبيق") },
                singleLine = true
            )
            Text(
                "المسار الحالي: ${Engine.downloadDirectory().absolutePath}",
                color = Muted, fontSize = 11.sp
            )
        }

        SettingsCard("التنبيهات والحافظة") {
            SettingSwitch("صوت عند الاكتمال", local.notifySound) { save(local.copy(notifySound = it)) }
            SettingSwitch("اهتزاز عند الاكتمال", local.notifyVibration) { save(local.copy(notifyVibration = it)) }
            SettingSwitch("مراقبة الحافظة عند فتح التطبيق", local.clipboardMonitor) {
                save(local.copy(clipboardMonitor = it))
            }
            Text(
                "أندرويد يقيّد قراءة الحافظة بالخلفية، لذلك الفحص يحدث عند عودة التطبيق للمقدمة فقط.",
                color = Muted, fontSize = 12.sp
            )
        }

        SettingsCard("استيراد وتصدير الروابط") {
            OutlinedTextField(
                importText, { importText = it }, Modifier.fillMaxWidth(),
                label = { Text("الصق روابط، كل رابط بسطر أو ضمن نص") }, minLines = 3
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Button(onClick = {
                    val count = Engine.importLinks(importText)
                    Engine.showMessage("استُورد $count رابط")
                    importText = ""
                }) { Text("استيراد وبدء") }
                OutlinedButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("download links", Engine.exportLinks()))
                    Engine.showMessage("نُسخت روابط التنزيلات إلى الحافظة")
                }) { Text("تصدير للحافظة") }
            }
        }

        SettingsCard("الخزنة المخفية") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = Gold)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (store.hasVaultPin()) "الخزنة محمية بـ PIN. الملفات المخفية: ${items.count { it.hiddenInVault }}"
                    else "عيّن PIN أولاً، ثم اخفِ ملفاً مكتملاً من تفاصيله."
                )
            }
            OutlinedTextField(
                vaultPin, { vaultPin = it.filter { ch -> ch.isDigit() }.take(12) },
                Modifier.fillMaxWidth(), label = { Text("PIN الخزنة") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                visualTransformation = PasswordVisualTransformation(), singleLine = true
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Button(onClick = {
                    if (vaultPin.length < 4) Engine.showMessage("اختر PIN من 4 أرقام على الأقل")
                    else {
                        store.setVaultPin(vaultPin)
                        vaultUnlocked = true
                        Engine.showMessage("حُفظ PIN الخزنة")
                    }
                }) { Text(if (store.hasVaultPin()) "تغيير PIN" else "تعيين PIN") }
                OutlinedButton(onClick = {
                    vaultUnlocked = store.verifyVaultPin(vaultPin)
                    Engine.showMessage(if (vaultUnlocked) "فُتحت الخزنة" else "PIN غير صحيح")
                }) { Text("فتح الخزنة") }
            }
            if (vaultUnlocked) {
                val hidden = items.filter { it.hiddenInVault }
                if (hidden.isEmpty()) Text("لا توجد ملفات مخفية", color = Muted)
                hidden.forEach { item ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(item.fileName, Modifier.weight(1f), maxLines = 1)
                        TextButton(onClick = { openFile(context, item) }) { Text("فتح") }
                        TextButton(onClick = { Engine.moveFromVault(item.id) }) { Text("إخراج") }
                    }
                }
            }
        }

        SettingsCard("غير مفعّل في هذه النسخة") {
            Text("• Torrent / magnet: واجهة تكامل جاهزة، بلا محرك فعلي بعد.", color = Gold)
            Text("• استخراج فيديو/MP3 من المواقع: غير مفعّل؛ تنزيل رابط ملف أو HLS مباشر يعمل.", color = Gold)
            Text("• FTP/FTPS وDASH وHLS المشفر AES/DRM: غير مدعومة في v1.", color = Gold)
            Text("• التكامل مع متصفحات خارجية كإضافة: غير موجود؛ المتصفح الداخلي ومشاركة الروابط يعملان.", color = Gold)
        }

        SettingsCard("حول") {
            Text("TRISM+ DOWNLOAD MANAGER 1.0.0 — تنفيذ أصلي بواجهة مستوحاة من Prism.")
            Text(
                "Prism مفتوح المصدر برخصة MIT، وحقوقه لأصحابه. لم يُنسخ كود أو أصول 1DM+.",
                color = Muted, fontSize = 12.sp
            )
            Text("نزّل فقط المحتوى الذي تملك حق تنزيله.", color = Gold, fontSize = 12.sp)
        }
        Spacer(Modifier.height(90.dp))
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 7.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = Cyan)
            content()
        }
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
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
