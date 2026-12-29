package com.jaafar.prismdownload

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Prism design language ported 1:1 from the MIT-licensed Prism source
 * (prism/app/src/design/tokens.css + components.css + base.css, "Obsidian" dark).
 * Desktop metrics are scaled gently for touch: 13px base text, 30px controls,
 * 44px rows become ~58dp two-line rows, radii/shadows/glass stay Prism's.
 */
object P {
    /** Reactive crystal theme: the same Prism model in dark and light. */
    var dark by mutableStateOf(true)
        private set

    fun normalizeTheme(value: String?): String = when (value?.trim()?.lowercase()) {
        "light", "فاتح prism", "فاتح" -> "light"
        "system", "حسب الجهاز", "النظام" -> "system"
        else -> "dark" // includes the legacy saved value "داكن Prism"
    }

    fun applyTheme(mode: String?, systemDark: Boolean): Boolean {
        dark = when (normalizeTheme(mode)) {
            "light" -> false
            "system" -> systemDark
            else -> true
        }
        return dark
    }

    // Surfaces (elevation order)
    val Canvas: Color get() = if (dark) Color(0xFF050B16) else Color(0xFFEEF7FF)
    val Sunken: Color get() = if (dark) Color(0xFF071222) else Color(0xFFDCEEFF)
    val Base: Color get() = if (dark) Color(0xE60A1626) else Color(0xE6F7FCFF)
    val Raised: Color get() = if (dark) Color(0xCC10233B) else Color(0xD9FFFFFF)
    val Overlay: Color get() = if (dark) Color(0xE6122A47) else Color(0xF2FFFFFF)
    // Text
    val Text1: Color get() = if (dark) Color(0xFFECEEF4) else Color(0xFF102A43)
    val Text2: Color get() = if (dark) Color(0xFFB8D4EA) else Color(0xFF335B7D)
    val Text3: Color get() = if (dark) Color(0xFF8FB3CC) else Color(0xFF5B7E9E)
    val TextDisabled: Color get() = if (dark) Color(0xFF555A68) else Color(0xFF9DB4C7)
    // Accent (prism violet-blue / crystal cyan)
    val Accent: Color get() = if (dark) Color(0xFF7DE3FF) else Color(0xFF0077B6)
    val AccentSolid: Color get() = if (dark) Color(0xFF2E7CF6) else Color(0xFF2563EB)
    val AccentSolidHover: Color get() = if (dark) Color(0xFF38BDF8) else Color(0xFF0284C7)
    val Accent2: Color get() = if (dark) Color(0xFF2EE6C8) else Color(0xFF0F766E)
    val AccentSoft: Color get() = if (dark) Color(0x332EC5E6) else Color(0x3328B8E6)
    val AccentSofter: Color get() = if (dark) Color(0x1F7C5CFF) else Color(0x267C5CFF)
    val AccentBorder: Color get() = if (dark) Color(0x667DE3FF) else Color(0x660077B6)
    // Lines / controls
    val BorderSubtle: Color get() = if (dark) Color(0x2E7DE3FF) else Color(0x2E0077B6)
    val BorderDefault: Color get() = if (dark) Color(0x407DE3FF) else Color(0x400077B6)
    val BorderStrong: Color get() = if (dark) Color(0x667DE3FF) else Color(0x660077B6)
    val Divider: Color get() = if (dark) Color(0x1F7DE3FF) else Color(0x1F0077B6)
    val ControlBg: Color get() = if (dark) Color(0x1F2EC5E6) else Color(0x1F0284C7)
    val ControlBgHover: Color get() = if (dark) Color(0x332EE6C8) else Color(0x330F766E)
    val InputBg: Color get() = if (dark) Color(0x66071A2E) else Color(0xB3FFFFFF)
    val TrackBg: Color get() = if (dark) Color(0x267DE3FF) else Color(0x260077B6)
    val Hover: Color get() = if (dark) Color(0x1A2EE6C8) else Color(0x1A0F766E)
    // Semantic
    val Success: Color get() = if (dark) Color(0xFF3DD68C) else Color(0xFF15803D)
    val Warning: Color get() = if (dark) Color(0xFFF5B544) else Color(0xFFB45309)
    val Danger: Color get() = if (dark) Color(0xFFFF6B6B) else Color(0xFFDC2626)
    val Info: Color get() = if (dark) Color(0xFF38E1FF) else Color(0xFF0284C7)
    val Neutral: Color get() = if (dark) Color(0xFF8A8FA0) else Color(0xFF64748B)
    // Spectrum (brand signature: connection lanes, logo moments — not chrome)
    val Spectrum: List<Color> get() = listOf(
        Color(0xFF8B7BFF), Color(0xFF6A8CFF), Color(0xFF46A8FF), Color(0xFF2FCBE6),
        Color(0xFF2ED3A9), Color(0xFF7AD66A), Color(0xFFF2C14E), Color(0xFFFF7F8F)
    )
    val GradientPrism: Brush get() = Brush.horizontalGradient(
        listOf(Color(0xFF8B7BFF), Color(0xFF5D93FF), Color(0xFF2FCBE6), Color(0xFF7AD66A), Color(0xFFF2C14E))
    )
    val GradientAccent: Brush get() = Brush.horizontalGradient(listOf(AccentSolid, Accent))
    // Crystal glass (icon jewel): sky -> turquoise -> violet, translucent sheen.
    // Light mode keeps the same crystal model and gradients on pale glass.
    val Crystal: Brush get() = Brush.linearGradient(listOf(Color(0xFF38BDF8), Color(0xFF2EE6C8), Color(0xFF7C5CFF)))
    val CrystalBar: Brush get() = Brush.horizontalGradient(
        if (dark) listOf(Color(0xE62E7CF6), Color(0xE61FB6D4), Color(0xE67C5CFF))
        else listOf(Color(0xF22563EB), Color(0xF20E9BC7), Color(0xF27C5CFF))
    )
    val CrystalGlass: Brush get() = Brush.verticalGradient(
        if (dark) listOf(Color(0x6638BDF8), Color(0x332EE6C8), Color(0x407C5CFF))
        else listOf(Color(0x4038BDF8), Color(0x262EE6C8), Color(0x337C5CFF))
    )
    val CrystalRim: Brush get() = Brush.linearGradient(
        if (dark) listOf(Color(0xB3BFF3FF), Color(0x4D2EE6C8), Color(0x1AFFFFFF), Color(0x807C5CFF))
        else listOf(Color(0xB30077B6), Color(0x660F766E), Color(0x66FFFFFF), Color(0x997C5CFF))
    )
    val ProgressFill: Brush get() = Brush.horizontalGradient(listOf(Color(0xFF38BDF8), Color(0xFF2EE6C8), Color(0xFF7C5CFF)))

    fun typeColor(category: String): Color = when (category) {
        "فيديو" -> if (dark) Color(0xFF8B7BFF) else Color(0xFF6D28D9)
        "صوت" -> if (dark) Color(0xFFFF7F8F) else Color(0xFFDB2777)
        "صور" -> if (dark) Color(0xFF2ED3A9) else Color(0xFF0F766E)
        "أرشيف" -> if (dark) Color(0xFFF2C14E) else Color(0xFFB45309)
        "مستندات" -> if (dark) Color(0xFF46A8FF) else Color(0xFF2563EB)
        "تطبيقات" -> if (dark) Color(0xFFA3A7B5) else Color(0xFF475569)
        "تورنت" -> if (dark) Color(0xFF2EE6C8) else Color(0xFF0F766E)
        else -> if (dark) Color(0xFF80859A) else Color(0xFF64748B)
    }

    fun statusColor(status: DownloadStatus): Color = when (status) {
        DownloadStatus.DOWNLOADING, DownloadStatus.CONVERTING -> Accent
        DownloadStatus.COMPLETED -> Success
        DownloadStatus.PAUSED -> Warning
        DownloadStatus.FAILED, DownloadStatus.CANCELLED -> Danger
        DownloadStatus.SCHEDULED -> Info
        DownloadStatus.QUEUED -> Neutral
    }
}

/** Ambient canvas: huge soft colour pools the glass refracts (tokens --bg-ambient). */
@Composable
fun AmbientBackground(modifier: Modifier = Modifier) {
    Box(modifier.background(P.Canvas)) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    colors = listOf(if (P.dark) Color(0x6638BDF8) else Color(0x5938BDF8), Color.Transparent),
                    center = Offset(0f, 0f), radius = 900f
                )
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    colors = listOf(if (P.dark) Color(0x4D2EE6C8) else Color(0x402EE6C8), Color.Transparent),
                    center = Offset(0f, 1600f), radius = 800f
                )
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    colors = listOf(if (P.dark) Color(0x407C5CFF) else Color(0x337C5CFF), Color.Transparent),
                    center = Offset(700f, 1800f), radius = 700f
                )
            )
        )
    }
}

/** Glass material: translucent tint + top sheen + specular rim + highlight (base.css .glass). */
fun Modifier.glass(shape: RoundedCornerShape = RoundedCornerShape(14.dp), strong: Boolean = false): Modifier =
    this.shadow(if (strong) 18.dp else 10.dp, shape, clip = false)
        .clip(shape)
        .background(if (strong) P.Overlay else P.Raised)
        .background(P.CrystalGlass)
        .background(
            Brush.verticalGradient(
                listOf(Color(0x59FFFFFF), if (P.dark) Color(0x1A7DE3FF) else Color(0x1A0077B6), Color.Transparent)
            )
        )
        .border(
            1.dp,
P.CrystalRim,
            shape
        )

/** Solid raised panel: surface-raised + subtle border + top highlight (shadow-sheet). */
fun Modifier.panel(shape: RoundedCornerShape = RoundedCornerShape(12.dp)): Modifier =
    this.clip(shape)
        .background(P.Raised)
        .background(P.CrystalGlass)
        .background(Brush.verticalGradient(listOf(if (P.dark) Color(0x33FFFFFF) else Color(0x66FFFFFF), Color.Transparent)))
        .border(1.dp, P.BorderSubtle, shape)

/** Section caption: 10px semibold caps, tertiary (.t-overline). */
@Composable
fun Overline(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier = modifier, color = P.Text3, fontSize = 10.5.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp, maxLines = 1
    )
}

/** Count pill (.count): tabular, tertiary, min-width. */
@Composable
fun CountPill(n: Int, selected: Boolean = false) {
    Text(
        "$n", color = if (selected) P.Text2 else P.Text3, fontSize = 11.sp,
        fontWeight = FontWeight.Medium, maxLines = 1,
        modifier = Modifier.padding(horizontal = 2.dp)
    )
}

/** Status dot; live = accent halo + 2.4s breathing pulse (.status-dot--live). */
@Composable
fun StatusDot(color: Color, live: Boolean = false, size: Dp = 6.dp) {
    val alpha = if (live) {
        val transition = rememberInfiniteTransition(label = "pulse")
        val a by transition.animateFloat(
            initialValue = 1f, targetValue = 0.45f,
            animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Reverse),
            label = "pulseAlpha"
        )
        a
    } else 1f
    Box(
        Modifier.size(size + if (live) 6.dp else 0.dp),
        contentAlignment = Alignment.Center
    ) {
        if (live) Box(Modifier.fillMaxSize().clip(CircleShape).background(P.Accent.copy(alpha = 0.18f * alpha)))
        Box(Modifier.size(size).clip(CircleShape).background(color.copy(alpha = alpha)))
    }
}

/** File tile: tinted 14% fill + 18% inset ring, radius = 29% of size (.file-tile). */
@Composable
fun FileTile(icon: ImageVector, category: String, size: Dp = 34.dp) {
    val tint = P.typeColor(category)
    Box(
        Modifier.size(size)
            .clip(RoundedCornerShape(size * 0.29f))
            .background(tint.copy(alpha = 0.20f))
            .background(Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color.Transparent)))
            .border(1.dp, tint.copy(alpha = 0.45f), RoundedCornerShape(size * 0.29f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = category, tint = tint, modifier = Modifier.size(size * 0.58f))
    }
}

/**
 * Progress primitive (base.css §5): 4px pill track, accent gradient fill,
 * active = glow + travelling shimmer, paused amber, completed calm green,
 * error red, queued neutral.
 */
@Composable
fun PrismProgress(progress: Float, status: DownloadStatus, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    val fraction = progress.coerceIn(0f, 1f)
    Box(
        modifier.fillMaxWidth().height(height).clip(CircleShape).background(P.TrackBg)
    ) {
        if (fraction > 0f) {
            val fillBrush: Brush = when (status) {
                DownloadStatus.DOWNLOADING, DownloadStatus.CONVERTING, DownloadStatus.SCHEDULED -> P.ProgressFill
                DownloadStatus.PAUSED -> Brush.horizontalGradient(listOf(P.Warning.copy(alpha = 0.85f), P.Warning.copy(alpha = 0.85f)))
                DownloadStatus.COMPLETED -> Brush.horizontalGradient(listOf(P.Success.copy(alpha = 0.55f), P.Success.copy(alpha = 0.55f)))
                DownloadStatus.FAILED, DownloadStatus.CANCELLED ->
                    Brush.horizontalGradient(listOf(P.Danger.copy(alpha = 0.9f), P.Danger.copy(alpha = 0.9f)))
                DownloadStatus.QUEUED -> Brush.horizontalGradient(listOf(P.Neutral.copy(alpha = 0.55f), P.Neutral.copy(alpha = 0.55f)))
            }
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(fraction).clip(CircleShape).background(fillBrush)
            ) {
                if (status == DownloadStatus.DOWNLOADING) {
                    val transition = rememberInfiniteTransition(label = "shimmer")
                    val x by transition.animateFloat(
                        initialValue = -1f, targetValue = 2.6f,
                        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
                        label = "shimmerX"
                    )
                    Box(
                        Modifier.fillMaxHeight().fillMaxWidth(0.4f)
                            .offset(x = (x * 120).dp)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color.Transparent, Color(0x6BFFFFFF), Color.Transparent)
                                )
                            )
                    )
                }
            }
        }
    }
}

/** Primary button (.btn--primary): accent-solid, top highlight, accent glow shadow. */
@Composable
fun PrismPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    Row(
        modifier.height(36.dp)
            .shadow(8.dp, RoundedCornerShape(8.dp), clip = false,
                ambientColor = P.AccentSolid.copy(alpha = 0.55f), spotColor = P.AccentSolid.copy(alpha = 0.55f))
            .clip(RoundedCornerShape(8.dp))
            .background(if (enabled) P.Crystal else Brush.horizontalGradient(listOf(P.AccentSolid.copy(alpha = 0.4f), P.AccentSolid.copy(alpha = 0.4f))))
            .background(Brush.verticalGradient(listOf(Color(0x38FFFFFF), Color.Transparent)))
            .border(1.dp, P.CrystalRim, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { UiFeedback.light(); onClick() }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Ghost/secondary button (.btn): control-bg + control border + top highlight. */
@Composable
fun PrismGhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    danger: Boolean = false
) {
    Row(
        modifier.height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(P.ControlBg)
            .background(P.CrystalGlass)
            .background(Brush.verticalGradient(listOf(if (P.dark) Color(0x33FFFFFF) else Color(0x66FFFFFF), Color.Transparent)))
            .border(1.dp, P.CrystalRim, RoundedCornerShape(8.dp))
            .clickable { UiFeedback.light(); onClick() }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null,
                tint = if (danger) P.Danger else P.Text2, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = if (danger) P.Danger else P.Text1, fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Toolbar icon button (.tb-btn): borderless, tertiary→primary, accent-soft when pressed. */
@Composable
fun TbButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    pressed: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null
) {
    Box(
        modifier.size(36.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (pressed) P.AccentSoft else Color.Transparent)
            .clickable(enabled = enabled) { UiFeedback.light(); onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon, contentDescription = label,
            tint = tint ?: if (pressed) P.Accent else if (enabled) P.Text2 else P.TextDisabled,
            modifier = Modifier.size(18.dp)
        )
    }
}

/** Vertical toolbar separator (.tb-sep). */
@Composable
fun TbSep() {
    Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(18.dp).background(P.BorderDefault))
}

/** Segmented control (.segmented): sunken track, raised thumb with shadow. */
@Composable
fun SegmentedItem(label: String, count: Int?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.height(30.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) P.Overlay else Color.Transparent)
            .then(
                if (selected) Modifier.border(1.dp, P.BorderSubtle, RoundedCornerShape(6.dp))
                else Modifier
            )
            .clickable { UiFeedback.light(); onClick() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label, color = if (selected) P.Text1 else P.Text2, fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium, maxLines = 1
        )
        if (count != null) {
            Spacer(Modifier.width(5.dp))
            Text("$count", color = P.Text3, fontSize = 11.sp, maxLines = 1)
        }
    }
}

/** Sparkline with accent area gradient (Sidebar SpeedCard). LTR always. */
@Composable
fun Sparkline(samples: List<Float>, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(38.dp)) {
        if (samples.size < 2) return@Canvas
        val max = (samples.maxOrNull() ?: 1f).coerceAtLeast(1f)
        val stepX = size.width / (samples.size - 1)
        val points = samples.mapIndexed { i, v ->
            Offset(i * stepX, size.height - 2f - (v / max) * (size.height - 6f))
        }
        val line = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 1 until points.size) {
                val prev = points[i - 1]; val cur = points[i]
                val midX = (prev.x + cur.x) / 2f
                cubicTo(midX, prev.y, midX, cur.y, cur.x, cur.y)
            }
        }
        val area = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(
            area,
            Brush.verticalGradient(listOf(P.Accent.copy(alpha = 0.35f), Color.Transparent))
        )
        drawPath(line, P.Accent, style = Stroke(width = 1.5f, cap = StrokeCap.Round))
        drawCircle(P.Accent, radius = 3f, center = points.last())
        drawCircle(Color(0xCC7C78FF), radius = 6f, center = points.last(), alpha = 0.35f)
    }
}

/** Empty state (.empty): accent-soft icon tile 56/16, title 16, tertiary body. */
@Composable
fun PrismEmptyState(icon: ImageVector, title: String, body: String, action: @Composable (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(56.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(P.AccentSofter)
                .border(1.dp, P.Accent.copy(alpha = 0.18f), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = P.Accent, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(title, color = P.Text1, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(body, color = P.Text3, fontSize = 13.sp, lineHeight = 19.sp)
        if (action != null) {
            Spacer(Modifier.height(14.dp))
            action()
        }
    }
}

/** Small stat tile (.sstat): control-bg, subtle ring, overline key + semibold value. */
@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = P.Text1) {
    Column(
        modifier.clip(RoundedCornerShape(9.dp))
            .background(P.ControlBg)
            .background(P.CrystalGlass)
            .border(1.dp, P.CrystalRim, RoundedCornerShape(9.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(label, color = P.Text3, fontSize = 10.5.sp, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(value, color = valueColor, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
