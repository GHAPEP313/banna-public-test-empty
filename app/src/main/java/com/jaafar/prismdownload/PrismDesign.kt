package com.jaafar.prismdownload

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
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

    // Themes (2026-12-29): current selection; colours only.
    var themeDef by mutableStateOf(Themes.byId("original"))
        private set
    var themeStyle by mutableStateOf("board")
        private set

    fun applyThemeSelection(id: String?, mode: String?, style: String?, hour: Int,
                            originalMode: String? = null, systemDark: Boolean = true): Boolean {
        themeDef = Themes.byId(id)
        themeStyle = Themes.normalizeStyle(style)
        // Base theme = EXACTLY the original 1.0.95 UI: original light/dark/system
        // setting governs, theme mode/style/hour never touch it.
        if (themeDef.original) return applyTheme(originalMode, systemDark)
        dark = when (Themes.normalizeMode(mode)) {
            "day" -> false // fixed day
            "night" -> true // fixed night
            "system" -> systemDark // follow device
            else -> hour < 6 || hour >= 18 // auto by user's clock: day 6-18, night otherwise
        }
        return dark
    }

    // Surfaces (elevation order)
    val Canvas: Color get() = if (themeDef.original) (if (dark) Color(0xFF050B16) else Color(0xFFEEF7FF)) else if (dark) themeDef.nightBg else themeDef.dayBg
    val Sunken: Color get() = if (dark) Color(0xFF071222) else Color(0xFFDCEEFF)
    val Base: Color get() = when { themeDef.original -> if (dark) Color(0xE60A1626) else Color(0xE6F7FCFF); else -> (if (dark) themeDef.nightBg else themeDef.dayBg).copy(alpha = if (themeDef.glass) 0.94f else 1f) }
    // 60/30/10 (2026-12-30): added themes' card surfaces are the 30%
    // secondary tint (surfaceDay/surfaceNight), never plain white/navy.
    // Original branch below is byte-identical to the pre-themes UI.
    val Raised: Color get() = when { themeDef.original -> if (dark) Color(0xCC10233B) else Color(0xD9FFFFFF); themeDef.glass -> (if (dark) Color(0xFF3A1E28) else Color(0xFFFFF6E8)).copy(alpha = 0.86f); themeStyle == "stamp" -> (if (dark) themeDef.nightBg else themeDef.dayBg).copy(alpha = 0.92f); dark -> themeDef.surfaceNight.copy(alpha = if (themeDef.bgRes != 0) 0.92f else 1f); else -> themeDef.surfaceDay.copy(alpha = if (themeDef.bgRes != 0) 0.92f else 1f) }
    val Overlay: Color get() = if (themeDef.original) (if (dark) Color(0xE6122A47) else Color(0xF2FFFFFF)) else if (themeDef.glass) (if (dark) Color(0xFF2E1620) else Color(0xFFFFFBF2)).copy(alpha = 0.97f) else if (dark) themeDef.surfaceNight.copy(alpha = 0.97f) else themeDef.surfaceDay.copy(alpha = 0.97f)
    // Text
    // Original theme: exact original text colours. Added themes sit over real
    // photos, so text is much darker by day / brighter by night (Jaafar
    // 2026-12-30: washed-out text swallowed by the photo background).
    val Text1: Color get() = when { themeDef.original -> if (dark) Color(0xFFECEEF4) else Color(0xFF102A43); dark -> Color(0xFFFFFFFF); else -> Color(0xFF07182B) }
    val Text2: Color get() = when { themeDef.original -> if (dark) Color(0xFFB8D4EA) else Color(0xFF335B7D); dark -> Color(0xFFE3F0FC); else -> Color(0xFF16334F) }
    val Text3: Color get() = when { themeDef.original -> if (dark) Color(0xFF8FB3CC) else Color(0xFF5B7E9E); dark -> Color(0xFFC7DDF2); else -> Color(0xFF24455F) }
    val TextDisabled: Color get() = if (dark) Color(0xFF555A68) else Color(0xFF9DB4C7)
    // Accent (prism violet-blue / crystal cyan)
    val Accent: Color get() = if (themeDef.original) (if (dark) Color(0xFF7DE3FF) else Color(0xFF0077B6)) else themeDef.accent
    val AccentSolid: Color get() = if (themeDef.original) (if (dark) Color(0xFF2E7CF6) else Color(0xFF2563EB)) else themeDef.top3
    val AccentSolidHover: Color get() = if (dark) Color(0xFF38BDF8) else Color(0xFF0284C7)
    val Accent2: Color get() = if (themeDef.original) (if (dark) Color(0xFF2EE6C8) else Color(0xFF0F766E)) else themeDef.accent2
    val AccentSoft: Color get() = if (themeDef.original) (if (dark) Color(0x332EC5E6) else Color(0x3328B8E6)) else themeDef.accent.copy(alpha = if (themeDef.glass) 0.28f else 0.20f)
    val AccentSofter: Color get() = if (themeDef.original) (if (dark) Color(0x1F7C5CFF) else Color(0x267C5CFF)) else themeDef.accent2.copy(alpha = 0.16f)
    val AccentBorder: Color get() = when { themeDef.original -> if (dark) Color(0x667DE3FF) else Color(0x660077B6); themeDef.glass -> Color.White.copy(alpha = 0.75f); else -> themeDef.accent.copy(alpha = 0.45f) }
    // Lines / controls
    val BorderSubtle: Color get() = when { themeDef.original -> if (dark) Color(0x2E7DE3FF) else Color(0x2E0077B6); themeDef.glass -> Color.White.copy(alpha = 0.45f); themeDef.bgRes != 0 -> themeDef.accent.copy(alpha = 0.55f); else -> themeDef.accent.copy(alpha = 0.18f) }
    val BorderDefault: Color get() = when { themeDef.original -> if (dark) Color(0x407DE3FF) else Color(0x400077B6); themeDef.glass -> Color.White.copy(alpha = 0.60f); else -> themeDef.accent.copy(alpha = 0.28f) }
    val BorderStrong: Color get() = when { themeDef.original -> if (dark) Color(0x667DE3FF) else Color(0x660077B6); themeDef.glass -> Color.White.copy(alpha = 0.85f); else -> themeDef.accent.copy(alpha = 0.45f) }
    val Divider: Color get() = if (dark) Color(0x1F7DE3FF) else Color(0x1F0077B6)
    val ControlBg: Color get() = when { themeDef.original -> if (dark) Color(0x1F2EC5E6) else Color(0x1F0284C7); themeDef.glass -> Color.White.copy(alpha = 0.22f); else -> themeDef.accent.copy(alpha = 0.14f) }
    val ControlBgHover: Color get() = if (dark) Color(0x332EE6C8) else Color(0x330F766E)
    val InputBg: Color get() = if (dark) Color(0x66071A2E) else Color(0xB3FFFFFF)
    val TrackBg: Color get() = when { themeDef.original -> if (dark) Color(0x267DE3FF) else Color(0x260077B6); themeDef.glass -> Color.White.copy(alpha = 0.35f); else -> themeDef.accent.copy(alpha = 0.16f) }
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
    val Crystal: Brush get() = if (themeDef.original) Brush.linearGradient(listOf(Color(0xFF38BDF8), Color(0xFF2EE6C8), Color(0xFF7C5CFF))) else Brush.linearGradient(listOf(themeDef.top3, themeDef.accent, themeDef.accent2))
    val CrystalBar: Brush get() = Brush.horizontalGradient(
        when {
            themeDef.original && dark -> listOf(Color(0xE62E7CF6), Color(0xE61FB6D4), Color(0xE67C5CFF))
            themeDef.original -> listOf(Color(0xF22563EB), Color(0xF20E9BC7), Color(0xF27C5CFF))
            themeDef.glass -> if (dark) listOf(Color(0xF23A1E28), Color(0xF22E1620), Color(0xF2472432)) else listOf(Color(0xF2FFF4DC), Color(0xF2EAFBF7), Color(0xF2F6DFC4))
            else -> listOf(themeDef.top3.copy(alpha = 0.92f), themeDef.accent.copy(alpha = 0.92f), themeDef.accent2.copy(alpha = 0.92f))
        }
    )
    // Liquid Glass ONLY gets translucent sheen. Every other theme: solid matte
    // material colour (its own soul), no glass overlay.
    val CrystalGlass: Brush get() = Brush.verticalGradient(
        when {
            themeDef.original && dark -> listOf(Color(0x6638BDF8), Color(0x332EE6C8), Color(0x407C5CFF))
            themeDef.original -> listOf(Color(0x4038BDF8), Color(0x262EE6C8), Color(0x337C5CFF))
            themeDef.glass -> listOf(Color(0x66FFFFFF), Color(0x14FFFFFF), Color(0x38FFFFFF))
            else -> listOf(themeDef.accent.copy(alpha = 0.10f), themeDef.accent.copy(alpha = 0.10f))
        }
    )
    val CrystalRim: Brush get() = Brush.linearGradient(
        when {
            themeDef.original && dark -> listOf(Color(0xB3BFF3FF), Color(0x4D2EE6C8), Color(0x1AFFFFFF), Color(0x807C5CFF))
            themeDef.original -> listOf(Color(0xB30077B6), Color(0x660F766E), Color(0x66FFFFFF), Color(0x997C5CFF))
            themeDef.glass -> listOf(Color(0xFFFFFFFF), Color(0x99FF9DE2), Color(0x99FFE29D), Color(0x998BE9C8), Color(0x996BB8FF), Color(0x99B18CFF))
            else -> listOf(themeDef.accent.copy(alpha = if (themeDef.bgRes != 0) 0.95f else 0.65f), themeDef.accent2.copy(alpha = if (themeDef.bgRes != 0) 0.75f else 0.65f))
        }
    )
    val ProgressFill: Brush get() = if (themeDef.original) Brush.horizontalGradient(listOf(Color(0xFF38BDF8), Color(0xFF2EE6C8), Color(0xFF7C5CFF))) else Brush.horizontalGradient(listOf(themeDef.accent, themeDef.accent2, themeDef.top3))

    // Prism soul preserved in every theme: same Prism radii/geometry,
    // tinted by the theme's colours/photo. Liquid Glass alone is pill-shaped.
    val CardRadius: Dp get() = if (themeDef.glass) 28.dp else 14.dp
    val PillRadius: Dp get() = if (themeDef.glass) 999.dp else 14.dp
    val RimWidth: Dp get() = if (!themeDef.original && (themeDef.glass || themeDef.bgRes != 0)) 1.5.dp else 1.dp
    // Prism soul in every theme: same Prism icon/button geometry, tinted by
    // the theme (glass = clear refractive pill/circle + rainbow rim only).
    val IconShape: RoundedCornerShape get() = if (themeDef.glass) RoundedCornerShape(999.dp) else RoundedCornerShape(9.dp)
    val ButtonShape: RoundedCornerShape get() = if (themeDef.glass) RoundedCornerShape(999.dp) else RoundedCornerShape(8.dp)
    val IconTileBrush: Brush get() = when {
        themeDef.original -> Brush.verticalGradient(listOf(AccentSoft, AccentSoft))
        themeDef.glass -> Brush.verticalGradient(listOf(Color(0x99FFFFFF), Color(0x4DFFFFFF), Color(0x73FFFFFF)))
        themeDef.group == "syria" -> Brush.verticalGradient(listOf(themeDef.top3.copy(alpha = 0.88f), themeDef.secondary.copy(alpha = 0.95f)))
        themeDef.id == "dark" || themeDef.id == "light" -> Brush.verticalGradient(listOf(ControlBg, ControlBg))
        else -> Brush.linearGradient(listOf(themeDef.top3, themeDef.accent))
    }
    val IconRim: Brush get() = if (themeDef.original || themeDef.glass) CrystalRim else Brush.linearGradient(listOf(themeDef.accent.copy(alpha = if (themeDef.bgRes != 0) 1f else 0.70f), themeDef.accent2.copy(alpha = if (themeDef.bgRes != 0) 0.85f else 0.40f)))
    val IconTint: Color get() = if (themeDef.glass) Color.White else if (themeDef.original) Accent else themeDef.accent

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
                    colors = listOf(if (P.themeDef.original) (if (P.dark) Color(0x6638BDF8) else Color(0x5938BDF8)) else P.themeDef.accent.copy(alpha = if (P.themeDef.glass) 0.75f else 0.12f), Color.Transparent),
                    center = Offset(0f, 0f), radius = 900f
                )
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    colors = listOf(if (P.themeDef.original) (if (P.dark) Color(0x4D2EE6C8) else Color(0x402EE6C8)) else P.themeDef.accent2.copy(alpha = if (P.themeDef.glass) 0.70f else 0.08f), Color.Transparent),
                    center = Offset(0f, 1600f), radius = 800f
                )
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    colors = listOf(if (P.themeDef.original) (if (P.dark) Color(0x407C5CFF) else Color(0x337C5CFF)) else P.themeDef.top3.copy(alpha = if (P.themeDef.glass) 0.65f else 0.06f), Color.Transparent),
                    center = Offset(700f, 1800f), radius = 700f
                )
            )
        )
        // Governorate theme: REAL photo of what it is famous for, full background.
        // Classic/glass themes keep the drawn scene. Scrim keeps text readable.
        if (P.themeDef.bgRes != 0) {
            Image(
                painterResource(P.themeDef.bgRes), null,
                Modifier.fillMaxSize(), contentScale = ContentScale.Crop
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(
                            P.Canvas.copy(alpha = if (P.dark) 0.72f else 0.66f),
                            P.Canvas.copy(alpha = if (P.dark) 0.58f else 0.52f),
                            P.Canvas.copy(alpha = if (P.dark) 0.78f else 0.72f)
                        )
                    )
                )
            )
        } else if (!P.themeDef.original) {
            LandmarkArt(
                P.themeDef.landmark, P.Accent,
                Modifier.fillMaxSize()
            )
        }
    }
}

/** Glass material: translucent tint + top sheen + specular rim + highlight (base.css .glass). */
fun Modifier.glass(shape: RoundedCornerShape = RoundedCornerShape(14.dp), strong: Boolean = false): Modifier {
    if (P.themeDef.original) return this.shadow(if (strong) 18.dp else 10.dp, shape, clip = false)
        .clip(shape)
        .background(if (strong) P.Overlay else P.Raised)
        .background(P.CrystalGlass)
        .background(Brush.verticalGradient(
            listOf(Color(0x59FFFFFF), if (P.dark) Color(0x1A7DE3FF) else Color(0x1A0077B6), Color.Transparent)))
        .border(1.dp, P.CrystalRim, shape)
    val s = if (P.themeDef.glass) RoundedCornerShape(P.CardRadius) else shape
    return this.shadow(if (strong) 18.dp else 10.dp, s, clip = false,
            ambientColor = P.Accent.copy(alpha = if (P.themeDef.bgRes != 0) 0.65f else 0.25f),
            spotColor = P.Accent.copy(alpha = if (P.themeDef.bgRes != 0) 0.65f else 0.25f))
        .clip(s)
        .background(if (strong) P.Overlay else P.Raised)
        .background(P.CrystalGlass)
        .background(
            if (P.themeDef.glass) Brush.verticalGradient(
                listOf(Color(0x59FFFFFF), if (P.dark) Color(0x1A7DE3FF) else Color(0x1A0077B6), Color.Transparent)
            ) else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
        )
        .border(P.RimWidth, P.CrystalRim, s)
}

/** Solid raised panel: surface-raised + subtle border + top highlight (shadow-sheet). */
fun Modifier.panel(shape: RoundedCornerShape = RoundedCornerShape(12.dp)): Modifier {
    if (P.themeDef.original) return this.clip(shape)
        .background(P.Raised)
        .background(P.CrystalGlass)
        .background(Brush.verticalGradient(listOf(if (P.dark) Color(0x33FFFFFF) else Color(0x66FFFFFF), Color.Transparent)))
        .border(1.dp, P.BorderSubtle, shape)
    val s = RoundedCornerShape(P.CardRadius)
    return this.shadow(if (P.themeDef.bgRes != 0) 14.dp else 0.dp, s, clip = false,
            ambientColor = P.Accent.copy(alpha = 0.60f), spotColor = P.Accent.copy(alpha = 0.60f))
        .clip(s)
        .background(P.Raised)
        .background(P.CrystalGlass)
        .background(if (P.themeDef.original || P.themeDef.glass) Brush.verticalGradient(listOf(if (P.dark) Color(0x33FFFFFF) else Color(0x66FFFFFF), Color.Transparent)) else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)))
        .border(P.RimWidth, P.BorderSubtle, s)
}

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
        if (P.themeDef.original) Modifier.size(size)
            .clip(RoundedCornerShape(size * 0.29f))
            .background(tint.copy(alpha = 0.20f))
            .background(Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color.Transparent)))
            .border(1.dp, tint.copy(alpha = 0.45f), RoundedCornerShape(size * 0.29f))
        else Modifier.size(size)
            .clip(P.IconShape)
            .background(P.IconTileBrush)
            .background(if (P.themeDef.glass) Brush.verticalGradient(listOf(Color(0x59FFFFFF), Color.Transparent)) else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)))
            .border(P.RimWidth, P.IconRim, P.IconShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = category, tint = if (!P.themeDef.original && P.themeDef.glass) Color.White else tint, modifier = Modifier.size(size * 0.58f))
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
            .shadow(8.dp, P.ButtonShape, clip = false,
                ambientColor = P.AccentSolid.copy(alpha = 0.55f), spotColor = P.AccentSolid.copy(alpha = 0.55f))
            .clip(P.ButtonShape)
            .background(if (enabled) P.Crystal else Brush.horizontalGradient(listOf(P.AccentSolid.copy(alpha = 0.4f), P.AccentSolid.copy(alpha = 0.4f))))
            .background(if (P.themeDef.original || P.themeDef.glass) Brush.verticalGradient(listOf(Color(0x38FFFFFF), Color.Transparent)) else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)))
            .border(P.RimWidth, P.CrystalRim, P.ButtonShape)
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
            .clip(P.ButtonShape)
            .background(P.ControlBg)
            .background(P.CrystalGlass)
            .background(if (P.themeDef.original || P.themeDef.glass) Brush.verticalGradient(listOf(if (P.dark) Color(0x33FFFFFF) else Color(0x66FFFFFF), Color.Transparent)) else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)))
            .border(P.RimWidth, P.CrystalRim, P.ButtonShape)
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
            .then(if (P.themeDef.original) Modifier.clip(RoundedCornerShape(9.dp))
                .background(if (pressed) P.AccentSoft else Color.Transparent)
              else Modifier.clip(P.IconShape)
                .then(if (pressed) Modifier.background(P.AccentSoft) else Modifier.background(P.IconTileBrush))
                .border(P.RimWidth, P.IconRim, P.IconShape))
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
            .clip(if (P.themeDef.original) RoundedCornerShape(6.dp) else P.ButtonShape)
            .background(if (selected) P.Overlay else Color.Transparent)
            .then(
                if (selected) Modifier.border(if (P.themeDef.original) 1.dp else P.RimWidth, if (P.themeDef.original) Brush.verticalGradient(listOf(P.BorderSubtle, P.BorderSubtle)) else P.IconRim, if (P.themeDef.original) RoundedCornerShape(6.dp) else P.ButtonShape)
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
            if (P.themeDef.original) Modifier.size(56.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(P.AccentSofter)
                .border(1.dp, P.Accent.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
            else Modifier.size(56.dp)
                .clip(P.IconShape)
                .background(P.IconTileBrush)
                .border(P.RimWidth, P.IconRim, P.IconShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = P.IconTint, modifier = Modifier.size(26.dp))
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
        modifier.clip(if (P.themeDef.original) RoundedCornerShape(9.dp) else P.ButtonShape)
            .background(P.ControlBg)
            .background(P.CrystalGlass)
            .border(if (P.themeDef.original) 1.dp else P.RimWidth, P.CrystalRim,
                if (P.themeDef.original) RoundedCornerShape(9.dp) else P.ButtonShape)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(label, color = P.Text3, fontSize = 10.5.sp, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(value, color = valueColor, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
