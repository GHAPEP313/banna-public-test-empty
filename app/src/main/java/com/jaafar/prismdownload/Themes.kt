package com.jaafar.prismdownload

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Themes (2026-12-29): 21 themes + Liquid Glass theme (22).
 * Recoloured 2026-12-30 in Jaafar's reel coordinations, 60/30/10 rule:
 * creamy+burgundy+neon turquoise, navy+sandy+coral,
 * pistachio+dark green+violet — rotated across every added theme
 * (60% base background, 30% secondary surfaces/buttons, 10% accent pop).
 * The original/base theme is EXACTLY unchanged.
 * 6 classic/simple + 15 Syria (14 governorates + Palmyra), each with a REAL photo background
 * (Wikimedia Commons, credits in THEME_PHOTOS_CREDITS.md) of of what the governorate is famous for.
 * Themes only: colours/surfaces/backgrounds. No download logic.
 * Liquid Glass is ONE theme only. Every other theme has its own soul/material
 * (damascus=ablaq stone, aleppo=sandstone, hama=wood+water, latakia=waves,
 * hasaka=wheat gold, suwayda=apple orchard, idlib=olive, daraa=basalt...),
 * solid matte surfaces, own icon/button geometry. No glass sheen outside glass.
 * (see P.CardRadius/PillRadius and per-theme tokens in PrismDesign). Liquid Glass:
 * clear refractive pills, specular rim, rainbow dispersion edge, floating nav look.
 */
data class ThemeDef(
    val id: String,
    val name: String,
    val sub: String,
    val group: String,
    val landmark: String,
    val nightBg: Color,
    val accent: Color,
    val accent2: Color,
    val top3: Color,
    val dayBg: Color,
    val glass: Boolean = false,
    /** Original TRISM+ base theme (pre-themes Prism tokens), kept as a choice. */
    val original: Boolean = false,
    val material: String = "",
    /** Real-photo background (Wikimedia Commons, see THEME_PHOTOS_CREDITS.md). 0 = drawn scene. */
    val bgRes: Int = 0,
    /**
     * 60/30/10 coordination (2026-12-30, from Jaafar's reel):
     * 60% base = dayBg/nightBg (dominant background), 30% secondary =
     * secondary/top3/accent2 + these card surfaces, 10% accent = accent
     * (icons, rims, progress pop only). Transparent = original theme.
     */
    val secondary: Color = Color.Transparent,
    val surfaceDay: Color = Color.Transparent,
    val surfaceNight: Color = Color.Transparent,
)

object Themes {
    val all: List<ThemeDef> =
        listOf(
            ThemeDef(
                "original",
                "الأساسي",
                "ثيم TRISM+ الأصلي",
                "classic",
                "prism",
                Color(0xFF050B16),
                Color(0xFF7DE3FF),
                Color(0xFF2EE6C8),
                Color(0xFF2E7CF6),
                Color(0xFFEEF7FF),
                original = true,
                material = "original-prism",
            ),
            ThemeDef(
                "purple-dark",
                "كريمي عنابي",
                "كريمي ٦٠٪ · عنابي ٣٠٪ · فيروزي نيون ١٠٪",
                "classic",
                "prism",
                Color(0xFF2B1116),
                Color(0xFF00DCC4),
                Color(0xFFA63A50),
                Color(0xFF70162B),
                Color(0xFFFFF4DC),
                material = "velvet-prism|creamy-burgundy-neon-60-30-10",
                secondary = Color(0xFF70162B),
                surfaceDay = Color(0xFFF6DFC4),
                surfaceNight = Color(0xFF40202A),
            ),
            ThemeDef(
                "indigo-night",
                "كحلي رملي",
                "كحلي ٦٠٪ · رملي ٣٠٪ · مرجاني ١٠٪",
                "classic",
                "prism",
                Color(0xFF0A1E42),
                Color(0xFFFF6F61),
                Color(0xFFD9BE8C),
                Color(0xFF16345F),
                Color(0xFFE3EAF6),
                material = "starfield|navy-sandy-coral-60-30-10",
                secondary = Color(0xFFE4CFA3),
                surfaceDay = Color(0xFFEFE3C8),
                surfaceNight = Color(0xFF1B3358),
            ),
            ThemeDef(
                "slate-night",
                "فستقي بنفسجي",
                "فستقي ٦٠٪ · أخضر داكن ٣٠٪ · بنفسجي ١٠٪",
                "classic",
                "plain",
                Color(0xFF16240F),
                Color(0xFF8B5CF6),
                Color(0xFF2E6B3E),
                Color(0xFF1E4D2B),
                Color(0xFFE2EBC0),
                material = "brushed-metal|pistachio-darkgreen-violet-60-30-10",
                secondary = Color(0xFF1E4D2B),
                surfaceDay = Color(0xFFD3E0AC),
                surfaceNight = Color(0xFF22381A),
            ),
            ThemeDef(
                "fog",
                "عنّاب فيروزي",
                "كريمي ٦٠٪ · عنابي ٣٠٪ · فيروزي نيون ١٠٪",
                "classic",
                "waves",
                Color(0xFF33141B),
                Color(0xFF00E5D4),
                Color(0xFFB44A5E),
                Color(0xFF7D1B31),
                Color(0xFFFFF1D2),
                material = "fog-bands|creamy-burgundy-neon-60-30-10",
                secondary = Color(0xFF7D1B31),
                surfaceDay = Color(0xFFF3D8BC),
                surfaceNight = Color(0xFF47242E),
            ),
            ThemeDef(
                "dark",
                "مرجان كحلي",
                "كحلي ٦٠٪ · رملي ٣٠٪ · مرجاني ١٠٪",
                "classic",
                "plain",
                Color(0xFF0D2650),
                Color(0xFFFF7A6B),
                Color(0xFFE2C896),
                Color(0xFF1B3C6B),
                Color(0xFFDCE7F5),
                material = "flat-black|navy-sandy-coral-60-30-10",
                secondary = Color(0xFFEAD7AC),
                surfaceDay = Color(0xFFF2E7CE),
                surfaceNight = Color(0xFF213C66),
            ),
            ThemeDef(
                "light",
                "أخضر فستقي",
                "فستقي ٦٠٪ · أخضر داكن ٣٠٪ · بنفسجي ١٠٪",
                "classic",
                "plain",
                Color(0xFF1B2B12),
                Color(0xFF9D6BFF),
                Color(0xFF35784A),
                Color(0xFF245C33),
                Color(0xFFDAE6B2),
                material = "paper|pistachio-darkgreen-violet-60-30-10",
                secondary = Color(0xFF245C33),
                surfaceDay = Color(0xFFC9D99C),
                surfaceNight = Color(0xFF294322),
            ),
            ThemeDef(
                "navy-red",
                "كحلي أحمر",
                "كحلي ٦٠٪ · أزرق داكن ٣٠٪ · أحمر ساطع ١٠٪",
                "classic",
                "prism",
                Color(0xFF0A1836),
                Color(0xFFFF2B2B),
                Color(0xFF2B4C8C),
                Color(0xFF14295E),
                Color(0xFFE8EEF9),
                material = "velvet-prism|navy-brightred-60-30-10",
                secondary = Color(0xFF1B3566),
                surfaceDay = Color(0xFFD6E0F2),
                surfaceNight = Color(0xFF16294F),
            ),
            ThemeDef(
                "violet-lemon",
                "بنفسجي ليموني",
                "أبيض ٦٠٪ · بنفسجي ٣٠٪ · أصفر ليموني ١٠٪",
                "classic",
                "prism",
                Color(0xFF2A1454),
                Color(0xFFFFE135),
                Color(0xFF7C3AED),
                Color(0xFF4C1D95),
                Color(0xFFFFFFFF),
                material = "paper|violet-white-lemon-60-30-10",
                secondary = Color(0xFF6D28D9),
                surfaceDay = Color(0xFFF3EFFF),
                surfaceNight = Color(0xFF3B2070),
            ),
            ThemeDef(
                "charcoal-gold",
                "فحمي ذهبي",
                "أسود فحمي ٦٠٪ · فيروزي ٣٠٪ · ذهبي ١٠٪",
                "classic",
                "plain",
                Color(0xFF17191C),
                Color(0xFFF5C542),
                Color(0xFF14B8A6),
                Color(0xFF0F766E),
                Color(0xFFE8EAED),
                material = "flat-black|charcoal-turquoise-gold-60-30-10",
                secondary = Color(0xFF0891B2),
                surfaceDay = Color(0xFFD9E8E6),
                surfaceNight = Color(0xFF22333A),
            ),
            ThemeDef(
                "damascus",
                "دمشق",
                "السيف الدمشقي · الجامع الأموي",
                "syria",
                "sword",
                Color(0xFF241016),
                Color(0xFF00CDB8),
                Color(0xFF93304A),
                Color(0xFF5E1124),
                Color(0xFFFFF7E6),
                material = "ablaq-stone|creamy-burgundy-neon-60-30-10",
                bgRes = R.drawable.theme_bg_damascus,
                secondary = Color(0xFF5E1124),
                surfaceDay = Color(0xFFF8E7CE),
                surfaceNight = Color(0xFF38202A),
            ),
            ThemeDef(
                "rif-dimashq",
                "ريف دمشق",
                "معلولا",
                "syria",
                "maaloula",
                Color(0xFF081A38),
                Color(0xFFFF6257),
                Color(0xFFCFB47E),
                Color(0xFF122E57),
                Color(0xFFE9EFF8),
                material = "rose-cliff|navy-sandy-coral-60-30-10",
                bgRes = R.drawable.theme_bg_rif_dimashq,
                secondary = Color(0xFFDEC69A),
                surfaceDay = Color(0xFFEBDDBE),
                surfaceNight = Color(0xFF182E4E),
            ),
            ThemeDef(
                "aleppo",
                "حلب",
                "القلعة",
                "syria",
                "citadel",
                Color(0xFF111E0C),
                Color(0xFF7C4DFF),
                Color(0xFF285E36),
                Color(0xFF173F22),
                Color(0xFFEAF0CC),
                material = "sandstone|pistachio-darkgreen-violet-60-30-10",
                bgRes = R.drawable.theme_bg_aleppo,
                secondary = Color(0xFF173F22),
                surfaceDay = Color(0xFFDCE8B8),
                surfaceNight = Color(0xFF1D3016),
            ),
            ThemeDef(
                "homs",
                "حمص",
                "الحلويات · حلاوة الجبن",
                "syria",
                "sweets",
                Color(0xFF2B1116),
                Color(0xFF00DCC4),
                Color(0xFFA63A50),
                Color(0xFF70162B),
                Color(0xFFFFF4DC),
                material = "fortress-stone|creamy-burgundy-neon-60-30-10",
                bgRes = R.drawable.theme_bg_homs,
                secondary = Color(0xFF70162B),
                surfaceDay = Color(0xFFF6DFC4),
                surfaceNight = Color(0xFF40202A),
            ),
            ThemeDef(
                "palmyra",
                "تدمر",
                "الآثار · أعمدة وقوس النصر",
                "syria",
                "palmyra",
                Color(0xFF0A1E42),
                Color(0xFFFF6F61),
                Color(0xFFD9BE8C),
                Color(0xFF16345F),
                Color(0xFFE3EAF6),
                material = "ruins-sandstone|navy-sandy-coral-60-30-10",
                bgRes = R.drawable.theme_bg_palmyra,
                secondary = Color(0xFFE4CFA3),
                surfaceDay = Color(0xFFEFE3C8),
                surfaceNight = Color(0xFF1B3358),
            ),
            ThemeDef(
                "hama",
                "حماة",
                "الناعورة",
                "syria",
                "noria",
                Color(0xFF16240F),
                Color(0xFF8B5CF6),
                Color(0xFF2E6B3E),
                Color(0xFF1E4D2B),
                Color(0xFFE2EBC0),
                material = "wood-water|pistachio-darkgreen-violet-60-30-10",
                bgRes = R.drawable.theme_bg_hama,
                secondary = Color(0xFF1E4D2B),
                surfaceDay = Color(0xFFD3E0AC),
                surfaceNight = Color(0xFF22381A),
            ),
            ThemeDef(
                "latakia",
                "اللاذقية",
                "البحر",
                "syria",
                "sea",
                Color(0xFF33141B),
                Color(0xFF00E5D4),
                Color(0xFFB44A5E),
                Color(0xFF7D1B31),
                Color(0xFFFFF1D2),
                material = "sea-waves|creamy-burgundy-neon-60-30-10",
                bgRes = R.drawable.theme_bg_latakia,
                secondary = Color(0xFF7D1B31),
                surfaceDay = Color(0xFFF3D8BC),
                surfaceNight = Color(0xFF47242E),
            ),
            ThemeDef(
                "tartus",
                "طرطوس",
                "البحر وأرواد",
                "syria",
                "arwad",
                Color(0xFF0D2650),
                Color(0xFFFF7A6B),
                Color(0xFFE2C896),
                Color(0xFF1B3C6B),
                Color(0xFFDCE7F5),
                material = "island-sail|navy-sandy-coral-60-30-10",
                bgRes = R.drawable.theme_bg_tartus,
                secondary = Color(0xFFEAD7AC),
                surfaceDay = Color(0xFFF2E7CE),
                surfaceNight = Color(0xFF213C66),
            ),
            ThemeDef(
                "idlib",
                "إدلب",
                "الزيتون",
                "syria",
                "olive",
                Color(0xFF1B2B12),
                Color(0xFF9D6BFF),
                Color(0xFF35784A),
                Color(0xFF245C33),
                Color(0xFFDAE6B2),
                material = "olive-leaf|pistachio-darkgreen-violet-60-30-10",
                bgRes = R.drawable.theme_bg_idlib,
                secondary = Color(0xFF245C33),
                surfaceDay = Color(0xFFC9D99C),
                surfaceNight = Color(0xFF294322),
            ),
            ThemeDef(
                "hasaka",
                "الحسكة",
                "القمح",
                "syria",
                "wheat",
                Color(0xFF241016),
                Color(0xFF00CDB8),
                Color(0xFF93304A),
                Color(0xFF5E1124),
                Color(0xFFFFF7E6),
                material = "wheat-gold|creamy-burgundy-neon-60-30-10",
                bgRes = R.drawable.theme_bg_hasaka,
                secondary = Color(0xFF5E1124),
                surfaceDay = Color(0xFFF8E7CE),
                surfaceNight = Color(0xFF38202A),
            ),
            ThemeDef(
                "deir",
                "دير الزور",
                "الفرات والجسر المعلق",
                "syria",
                "bridge",
                Color(0xFF081A38),
                Color(0xFFFF6257),
                Color(0xFFCFB47E),
                Color(0xFF122E57),
                Color(0xFFE9EFF8),
                material = "suspension-cables|navy-sandy-coral-60-30-10",
                bgRes = R.drawable.theme_bg_deir,
                secondary = Color(0xFFDEC69A),
                surfaceDay = Color(0xFFEBDDBE),
                surfaceNight = Color(0xFF182E4E),
            ),
            ThemeDef(
                "raqqa",
                "الرقة",
                "الفرات",
                "syria",
                "raqqa",
                Color(0xFF111E0C),
                Color(0xFF7C4DFF),
                Color(0xFF285E36),
                Color(0xFF173F22),
                Color(0xFFEAF0CC),
                material = "cotton-sand|pistachio-darkgreen-violet-60-30-10",
                bgRes = R.drawable.theme_bg_raqqa,
                secondary = Color(0xFF173F22),
                surfaceDay = Color(0xFFDCE8B8),
                surfaceNight = Color(0xFF1D3016),
            ),
            ThemeDef(
                "daraa",
                "درعا",
                "قلعة بصرى",
                "syria",
                "bosra",
                Color(0xFF2B1116),
                Color(0xFF00DCC4),
                Color(0xFFA63A50),
                Color(0xFF70162B),
                Color(0xFFFFF4DC),
                material = "basalt|creamy-burgundy-neon-60-30-10",
                bgRes = R.drawable.theme_bg_daraa,
                secondary = Color(0xFF70162B),
                surfaceDay = Color(0xFFF6DFC4),
                surfaceNight = Color(0xFF40202A),
            ),
            ThemeDef(
                "suwayda",
                "السويداء",
                "التفاح",
                "syria",
                "apple",
                Color(0xFF0A1E42),
                Color(0xFFFF6F61),
                Color(0xFFD9BE8C),
                Color(0xFF16345F),
                Color(0xFFE3EAF6),
                material = "apple-orchard|navy-sandy-coral-60-30-10",
                bgRes = R.drawable.theme_bg_suwayda,
                secondary = Color(0xFFE4CFA3),
                surfaceDay = Color(0xFFEFE3C8),
                surfaceNight = Color(0xFF1B3358),
            ),
            ThemeDef(
                "quneitra",
                "القنيطرة",
                "الجولان",
                "syria",
                "golan",
                Color(0xFF16240F),
                Color(0xFF8B5CF6),
                Color(0xFF2E6B3E),
                Color(0xFF1E4D2B),
                Color(0xFFE2EBC0),
                material = "golan-terraces|pistachio-darkgreen-violet-60-30-10",
                bgRes = R.drawable.theme_bg_quneitra,
                secondary = Color(0xFF1E4D2B),
                surfaceDay = Color(0xFFD3E0AC),
                surfaceNight = Color(0xFF22381A),
            ),
            ThemeDef(
                "glass",
                "Liquid Glass",
                "زجاج سائل · كريمي ٦٠٪ · عنابي ٣٠٪ · فيروزي نيون ١٠٪",
                "classic",
                "prism",
                Color(0xFF33141B),
                Color(0xFF00E5D4),
                Color(0xFFB44A5E),
                Color(0xFF7D1B31),
                Color(0xFFFFF1D2),
                glass = true,
                material = "liquid-glass|creamy-burgundy-neon-60-30-10",
                secondary = Color(0xFF7D1B31),
                surfaceDay = Color(0xFFF3D8BC),
                surfaceNight = Color(0xFF47242E),
            ),
        )

    fun byId(id: String?): ThemeDef = all.firstOrNull { it.id == id } ?: all[0]

    // 4 modes: auto (by each user's clock), fixed night, fixed day, device.
    fun normalizeMode(v: String?): String =
        when (v) {
            "day", "night", "system" -> v
            else -> "auto"
        }

    fun normalizeStyle(v: String?): String =
        when (v) {
            "paper", "stamp" -> v
            else -> "board"
        }
}

/**
 * Detailed original illustrated scene of what each governorate is famous for,
 * drawn full-background (damascus=Damascene sword + Umayyad mosque,
 * aleppo=citadel, palmyra=ruins columns, hama=noria, deir=suspension bridge,
 * homs=sweets, latakia=sea+lighthouse...). Multi-colour, not silhouette lines.
 * Coordinates are fractions of width/height so it scales to any screen.
 */
@Composable
fun LandmarkArt(
    kind: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height

        fun rect(
            x: Float,
            y: Float,
            rw: Float,
            rh: Float,
            c: Color,
        ) = drawRect(c, Offset(w * x, h * y), androidx.compose.ui.geometry.Size(w * rw, h * rh))

        fun circ(
            x: Float,
            y: Float,
            r: Float,
            c: Color,
        ) = drawCircle(c, w * r, Offset(w * x, h * y))

        fun poly(
            pts: List<Pair<Float, Float>>,
            c: Color,
        ) {
            val p =
                Path().apply {
                    moveTo(w * pts[0].first, h * pts[0].second)
                    pts.drop(1).forEach { lineTo(w * it.first, h * it.second) }
                    close()
                }
            drawPath(p, c)
        }

        fun hill(
            y: Float,
            c: Color,
        ) {
            val p =
                Path().apply {
                    moveTo(0f, h)
                    quadraticTo(w * 0.3f, h * (y - 0.07f), w * 0.55f, h * y)
                    quadraticTo(w * 0.8f, h * (y + 0.05f), w, h * (y - 0.02f))
                    lineTo(w, h)
                    close()
                }
            drawPath(p, c)
        }

        fun tree(
            x: Float,
            y: Float,
            s: Float,
            leaf: Color,
            fruit: Color? = null,
        ) {
            rect(x - 0.008f * s, y, 0.016f * s, 0.045f * s, Color(0xFF5A3D22))
            circ(x, y - 0.025f * s, 0.062f * s, leaf)
            circ(x - 0.05f * s, y - 0.005f * s, 0.045f * s, leaf.copy(alpha = 0.88f))
            circ(x + 0.05f * s, y - 0.005f * s, 0.045f * s, leaf.copy(alpha = 0.92f))
            if (fruit != null) {
                listOf(-0.05f to -0.04f, 0f to -0.07f, 0.05f to -0.03f, -0.02f to 0f, 0.03f to 0.01f)
                    .forEach { circ(x + it.first * s, y + it.second * s, 0.016f * s, fruit) }
            }
        }

        fun waves(
            y: Float,
            c: Color,
            rows: Int = 5,
        ) {
            for (r in 0 until rows) {
                val yy = y + r * 0.045f
                val p =
                    Path().apply {
                        moveTo(0f, h * yy)
                        quadraticTo(w * 0.25f, h * (yy - 0.025f), w * 0.5f, h * yy)
                        quadraticTo(w * 0.75f, h * (yy + 0.025f), w, h * yy)
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                drawPath(p, c.copy(alpha = 0.4f + r * 0.13f))
            }
        }

        fun houses(
            y: Float,
            c1: Color,
            c2: Color,
        ) {
            for (i in 0 until 7) {
                val x = 0.02f + i * 0.14f
                val hh = 0.05f + (i % 3) * 0.018f
                rect(x, y - hh, 0.115f, hh, if (i % 2 == 0) c1 else c2)
                rect(x + 0.02f, y - hh + 0.014f, 0.022f, 0.014f, Color(0xFFFFE9A8))
                rect(x + 0.068f, y - hh + 0.014f, 0.022f, 0.014f, Color(0xFFFFE9A8).copy(alpha = 0.65f))
            }
        }

        when (kind) {
            "sword" -> { // Damascus: Damascene sword over Umayyad mosque
                hill(0.78f, Color(0xFF3E2C18))
                houses(0.85f, Color(0xFF8A6A42), Color(0xFF75572F))
                rect(0.13f, 0.62f, 0.58f, 0.17f, Color(0xFFE9DCC0))
                rect(0.13f, 0.62f, 0.58f, 0.025f, Color(0xFF3E3428))
                drawArc(
                    Color(0xFF7FA8A0),
                    180f,
                    180f,
                    true,
                    Offset(w * 0.22f, h * 0.53f),
                    androidx.compose.ui.geometry.Size(w * 0.39f, h * 0.18f),
                )
                rect(0.76f, 0.43f, 0.063f, 0.36f, Color(0xFFE9DCC0))
                rect(0.76f, 0.50f, 0.063f, 0.018f, Color(0xFF3E3428))
                poly(listOf(0.745f to 0.43f, 0.79f to 0.365f, 0.84f to 0.43f), Color(0xFF4E7A72))
                // curved sword, diagonal
                val blade =
                    Path().apply {
                        moveTo(w * 0.86f, h * 0.10f)
                        quadraticTo(w * 0.55f, h * 0.34f, w * 0.30f, h * 0.56f)
                        quadraticTo(w * 0.52f, h * 0.40f, w * 0.82f, h * 0.16f)
                        close()
                    }
                drawPath(blade, Color(0xFFE8EDF2))
                drawLine(Color(0xFF9FB2C4), Offset(w * 0.84f, h * 0.13f), Offset(w * 0.34f, h * 0.54f), 3f)
                drawLine(Color(0xFFD9B45B), Offset(w * 0.20f, h * 0.50f), Offset(w * 0.38f, h * 0.64f), 16f)
                drawLine(Color(0xFF5A2E1E), Offset(w * 0.29f, h * 0.57f), Offset(w * 0.16f, h * 0.70f), 22f)
                circ(0.14f, 0.725f, 0.038f, Color(0xFFD9B45B))
                circ(0.14f, 0.725f, 0.017f, Color(0xFFB03A2E))
            }
            "maaloula" -> {
                poly(
                    listOf(0f to 1f, 0f to 0.47f, 0.29f to 0.36f, 0.61f to 0.44f, 1f to 0.33f, 1f to 1f),
                    Color(0xFF8C4A3A),
                )
                poly(
                    listOf(0f to 1f, 0f to 0.62f, 0.36f to 0.51f, 0.73f to 0.59f, 1f to 0.52f, 1f to 1f),
                    Color(0xFF6E362A),
                )
                listOf(0.15f to 0.57f, 0.32f to 0.53f, 0.51f to 0.57f, 0.70f to 0.52f, 0.22f to 0.70f, 0.46f to 0.68f, 0.73f to 0.70f)
                    .forEach { (x, y) ->
                        rect(x, y, 0.125f, 0.046f, Color(0xFFF2DFC8))
                        poly(listOf(x - 0.01f to y, x + 0.062f to y - 0.022f, x + 0.135f to y), Color(0xFF7A3B2C))
                        rect(x + 0.046f, y + 0.018f, 0.032f, 0.028f, Color(0xFF4A2A1C))
                    }
                rect(0.73f, 0.36f, 0.155f, 0.08f, Color(0xFFF7EBD2))
                poly(listOf(0.72f to 0.36f, 0.805f to 0.32f, 0.89f to 0.36f), Color(0xFF8C4A3A))
                drawLine(Color(0xFFFFE9A8), Offset(w * 0.805f, h * 0.245f), Offset(w * 0.805f, h * 0.30f), 6f)
                drawLine(Color(0xFFFFE9A8), Offset(w * 0.78f, h * 0.262f), Offset(w * 0.83f, h * 0.262f), 6f)
            }
            "citadel" -> { // Aleppo citadel
                hill(0.84f, Color(0xFF6E4E1D))
                poly(listOf(0.10f to 0.79f, 0.36f to 0.52f, 0.73f to 0.52f, 0.92f to 0.79f), Color(0xFF8A6432))
                rect(0.335f, 0.39f, 0.39f, 0.13f, Color(0xFFD9B878))
                for (i in 0 until 7) rect(0.34f + i * 0.058f, 0.363f, 0.036f, 0.03f, Color(0xFFD9B878))
                rect(0.285f, 0.43f, 0.10f, 0.095f, Color(0xFFC9A45C))
                rect(0.675f, 0.43f, 0.10f, 0.095f, Color(0xFFC9A45C))
                poly(listOf(0.275f to 0.43f, 0.335f to 0.39f, 0.395f to 0.43f), Color(0xFF8A6432))
                poly(listOf(0.665f to 0.43f, 0.725f to 0.39f, 0.785f to 0.43f), Color(0xFF8A6432))
                drawArc(
                    Color(0xFF4A3312),
                    180f,
                    180f,
                    true,
                    Offset(w * 0.475f, h * 0.455f),
                    androidx.compose.ui.geometry.Size(w * 0.11f, h * 0.065f),
                )
                rect(0.475f, 0.488f, 0.11f, 0.032f, Color(0xFF4A3312))
                rect(0.52f, 0.325f, 0.012f, 0.045f, Color(0xFF4A3312))
                poly(listOf(0.532f to 0.325f, 0.61f to 0.335f, 0.532f to 0.348f), Color(0xFFC0392B))
                houses(0.94f, Color(0xFFA97F45), Color(0xFF8F6A33))
            }
            "sweets" -> { // Homs sweets plate
                hill(0.80f, Color(0xFF33502A))
                houses(0.87f, Color(0xFF7A8A5A), Color(0xFF67784C))
                drawOval(
                    Color(0xFFE4C87E),
                    Offset(w * 0.09f, h * 0.74f),
                    androidx.compose.ui.geometry.Size(w * 0.82f, h * 0.09f),
                )
                for (i in 0 until 5) {
                    val y = 0.615f + i * 0.028f
                    val x = 0.30f + (i % 2) * 0.06f
                    drawRoundRect(
                        Color(0xFFF7EBC8),
                        Offset(w * x, h * y),
                        androidx.compose.ui.geometry.Size(w * 0.42f, h * 0.038f),
                        androidx.compose.ui.geometry.CornerRadius(40f, 40f),
                    )
                    circ(x + 0.10f, y + 0.019f, 0.016f, Color(0xFF7FB069))
                    circ(x + 0.24f, y + 0.019f, 0.016f, Color(0xFF5E9150))
                }
                circ(0.50f, 0.585f, 0.11f, Color(0xFF8FC97A))
                circ(0.455f, 0.565f, 0.037f, Color(0xFFA9DB94))
            }
            "palmyra" -> { // ruins columns + arch
                hill(0.84f, Color(0xFFA9742F))
                rect(0.10f, 0.44f, 0.72f, 0.022f, Color(0xFFE8DCC0))
                rect(0.10f, 0.765f, 0.72f, 0.018f, Color(0xFFE8DCC0))
                for (i in 0 until 7) {
                    val x = 0.13f + i * 0.105f
                    rect(x, 0.475f, 0.042f, 0.29f, Color(0xFFE8DCC0))
                    rect(x - 0.008f, 0.462f, 0.058f, 0.014f, Color(0xFFE8DCC0))
                    rect(x + 0.03f, 0.475f, 0.012f, 0.29f, Color(0xFFC9B58A))
                }
                rect(0.80f, 0.52f, 0.05f, 0.25f, Color(0xFFE8DCC0))
                rect(0.79f, 0.50f, 0.07f, 0.02f, Color(0xFFE8DCC0))
                tree(0.10f, 0.84f, 1.1f, Color(0xFF6E8A3A))
                tree(0.90f, 0.85f, 0.95f, Color(0xFF6E8A3A))
            }
            "noria" -> { // Hama water wheel
                hill(0.70f, Color(0xFF1E4A3A))
                houses(0.76f, Color(0xFF3E6E52), Color(0xFF2F5A42))
                rect(0.70f, 0.52f, 0.08f, 0.25f, Color(0xFF8A7A5C))
                rect(0.22f, 0.52f, 0.08f, 0.25f, Color(0xFF7A6A4E))
                val cx = w * 0.50f
                val cy = h * 0.57f
                val r = w * 0.36f
                drawCircle(Color(0xFFA9743F), r, Offset(cx, cy), style = Stroke(15f))
                drawCircle(Color(0xFFA9743F), r * 0.7f, Offset(cx, cy), style = Stroke(10f))
                for (i in 0 until 12) {
                    val a = i * Math.PI / 6
                    val x1 = cx + (r * 0.7f * kotlin.math.cos(a)).toFloat()
                    val y1 = cy + (r * 0.7f * kotlin.math.sin(a)).toFloat()
                    val x2 = cx + (r * kotlin.math.cos(a)).toFloat()
                    val y2 = cy + (r * kotlin.math.sin(a)).toFloat()
                    drawLine(Color(0xFF8A5A2E), Offset(x1, y1), Offset(x2, y2), 11f)
                    drawLine(Color(0xFFA9743F), Offset(cx, cy), Offset(x1, y1), 9f)
                    drawRect(Color(0xFFC98F4E), Offset(x2 - 15f, y2 - 10f), androidx.compose.ui.geometry.Size(30f, 20f))
                }
                circ(0.50f, 0.57f, 0.058f, Color(0xFF6E4A24))
                waves(0.79f, Color(0xFF155E63), 5)
            }
            "sea" -> { // Latakia sea, lighthouse, boats
                circ(0.50f, 0.52f, 0.10f, Color(0xFFFFD9A0))
                waves(0.57f, Color(0xFF0B5A7A), 9)
                poly(listOf(0.70f to 0.57f, 0.73f to 0.40f, 0.80f to 0.40f, 0.83f to 0.57f), Color(0xFFF2EDE2))
                rect(0.715f, 0.49f, 0.10f, 0.055f, Color(0xFFC0392B))
                rect(0.725f, 0.43f, 0.08f, 0.035f, Color(0xFFC0392B))
                rect(0.72f, 0.365f, 0.09f, 0.035f, Color(0xFF333333))
                circ(0.765f, 0.382f, 0.025f, Color(0xFFFFE9A8))
                poly(listOf(0.71f to 0.365f, 0.765f to 0.335f, 0.82f to 0.365f), Color(0xFFC0392B))
                poly(listOf(0.14f to 0.70f, 0.36f to 0.70f, 0.32f to 0.74f, 0.19f to 0.74f), Color(0xFF7A4A2A))
                rect(0.245f, 0.60f, 0.014f, 0.10f, Color(0xFF5A3A20))
                poly(listOf(0.26f to 0.605f, 0.365f to 0.695f, 0.26f to 0.695f), Color(0xFFFFF6E2))
                poly(listOf(0.245f to 0.615f, 0.16f to 0.695f, 0.245f to 0.695f), Color(0xFFF2DFC0))
            }
            "arwad" -> {
                waves(0.70f, Color(0xFF0E5A66), 7)
                poly(listOf(0.07f to 0.72f, 0.50f to 0.64f, 0.93f to 0.72f, 0.93f to 0.77f, 0.07f to 0.77f), Color(0xFFC9B58A))
                rect(0.29f, 0.52f, 0.42f, 0.14f, Color(0xFFD9C49A))
                for (i in 0 until 7) rect(0.30f + i * 0.062f, 0.492f, 0.038f, 0.03f, Color(0xFFD9C49A))
                rect(0.22f, 0.555f, 0.105f, 0.105f, Color(0xFFC9B58A))
                rect(0.675f, 0.555f, 0.105f, 0.105f, Color(0xFFC9B58A))
                poly(listOf(0.215f to 0.555f, 0.275f to 0.515f, 0.335f to 0.555f), Color(0xFF8A6A42))
                poly(listOf(0.67f to 0.555f, 0.73f to 0.515f, 0.79f to 0.555f), Color(0xFF8A6A42))
                drawArc(
                    Color(0xFF5A4630),
                    180f,
                    180f,
                    true,
                    Offset(w * 0.455f, h * 0.59f),
                    androidx.compose.ui.geometry.Size(w * 0.09f, h * 0.07f),
                )
                rect(0.455f, 0.625f, 0.09f, 0.035f, Color(0xFF5A4630))
                poly(listOf(0.12f to 0.84f, 0.31f to 0.84f, 0.27f to 0.875f, 0.16f to 0.875f), Color(0xFF7A4A2A))
                poly(listOf(0.225f to 0.765f, 0.305f to 0.835f, 0.225f to 0.835f), Color(0xFFFFF6E2))
            }
            "olive" -> {
                hill(0.68f, Color(0xFF4A6E34))
                hill(0.80f, Color(0xFF3A5C2A))
                tree(0.17f, 0.70f, 1.3f, Color(0xFF5E8A42), Color(0xFF2E4A22))
                tree(0.44f, 0.66f, 1.5f, Color(0xFF5E8A42), Color(0xFF2E4A22))
                tree(0.73f, 0.70f, 1.35f, Color(0xFF5E8A42), Color(0xFF2E4A22))
                tree(0.29f, 0.84f, 1.6f, Color(0xFF527C3A), Color(0xFF2E4A22))
                tree(0.63f, 0.86f, 1.7f, Color(0xFF527C3A), Color(0xFF2E4A22))
                tree(0.88f, 0.82f, 1.3f, Color(0xFF527C3A), Color(0xFF2E4A22))
            }
            "wheat" -> {
                hill(0.75f, Color(0xFFB8860B))
                for (i in 0 until 16) {
                    val x = 0.04f + i * 0.06f
                    val top = 0.80f - (0.16f + (i % 4) * 0.028f)
                    drawLine(Color(0xFFD9A441), Offset(w * x, h * 0.97f), Offset(w * (x - 0.01f), h * top), 5f)
                    for (k in 0 until 5) {
                        val gy = top + k * 0.019f
                        circ(x - 0.032f, gy, 0.017f, Color(0xFFEFC65C))
                        circ(x + 0.014f, gy, 0.017f, Color(0xFFE3B23E))
                    }
                }
            }
            "bridge" -> { // Deir ez-Zor suspension bridge
                hill(0.66f, Color(0xFF2E5A52))
                waves(0.77f, Color(0xFF14666E), 5)
                rect(0.235f, 0.36f, 0.048f, 0.36f, Color(0xFFD9CDB2))
                rect(0.72f, 0.36f, 0.048f, 0.36f, Color(0xFFD9CDB2))
                val cable =
                    Path().apply {
                        moveTo(0f, h * 0.52f)
                        quadraticTo(w * 0.26f, h * 0.39f, w * 0.50f, h * 0.50f)
                        quadraticTo(w * 0.74f, h * 0.39f, w, h * 0.52f)
                    }
                drawPath(cable, Color(0xFFE9DCC0), style = Stroke(6f))
                for (i in 0 until 13) {
                    val x = 0.04f + i * 0.077f
                    val top = 0.50f - 0.075f * kotlin.math.sin(Math.PI * ((x % 0.5f) / 0.5f)).toFloat()
                    drawLine(Color(0xFFE9DCC0).copy(alpha = 0.85f), Offset(w * x, h * top), Offset(w * x, h * 0.67f), 3f)
                }
                rect(0f, 0.67f, 1f, 0.022f, Color(0xFF8A7A5C))
                drawRoundRect(
                    Color(0xFFC0392B),
                    Offset(w * 0.36f, h * 0.632f),
                    androidx.compose.ui.geometry.Size(w * 0.13f, h * 0.03f),
                    androidx.compose.ui.geometry.CornerRadius(14f, 14f),
                )
                circ(0.395f, 0.665f, 0.02f, Color(0xFF222222))
                circ(0.46f, 0.665f, 0.02f, Color(0xFF222222))
            }
            "raqqa" -> { // cotton + Euphrates
                hill(0.70f, Color(0xFFC9A45C))
                waves(0.89f, Color(0xFF2E7A8A), 3)
                listOf(0.17f to 0.77f, 0.41f to 0.72f, 0.68f to 0.77f, 0.29f to 0.87f, 0.58f to 0.88f, 0.85f to 0.86f)
                    .forEach { (x, y) ->
                        drawLine(Color(0xFF6E7A3A), Offset(w * x, h * y), Offset(w * x, h * (y - 0.09f)), 5f)
                        circ(x - 0.05f, y - 0.07f, 0.035f, Color(0xFFFFFDF4))
                        circ(x + 0.05f, y - 0.065f, 0.035f, Color(0xFFFFF6E2))
                        circ(x, y - 0.10f, 0.038f, Color(0xFFFFFDF4))
                    }
            }
            "bosra" -> { // basalt theatre
                hill(0.86f, Color(0xFF2E2A26))
                poly(listOf(0.06f to 0.86f, 0.21f to 0.52f, 0.79f to 0.52f, 0.94f to 0.86f), Color(0xFF3A3632))
                for (r in 0 until 5) {
                    val y = 0.59f + r * 0.048f
                    val inset = r * 0.05f
                    val p =
                        Path().apply {
                            moveTo(w * (0.13f + inset), h * y)
                            quadraticTo(w * 0.5f, h * (y + 0.037f), w * (0.87f - inset), h * y)
                            lineTo(w * (0.87f - inset), h * (y + 0.024f))
                            quadraticTo(w * 0.5f, h * (y + 0.061f), w * (0.13f + inset), h * (y + 0.024f))
                            close()
                        }
                    drawPath(p, if (r % 2 == 0) Color(0xFF57504A) else Color(0xFF4A4540))
                }
                rect(0.16f, 0.46f, 0.68f, 0.06f, Color(0xFF45403C))
                for (i in 0 until 5) {
                    val x = 0.20f + i * 0.135f
                    drawArc(
                        Color(0xFF17150F),
                        180f,
                        180f,
                        true,
                        Offset(w * x, h * 0.472f),
                        androidx.compose.ui.geometry.Size(w * 0.085f, h * 0.048f),
                    )
                }
            }
            "apple" -> {
                hill(0.67f, Color(0xFF4A2E3A))
                hill(0.80f, Color(0xFF3A2430))
                tree(0.18f, 0.71f, 1.35f, Color(0xFF4A7A42), Color(0xFFD92E44))
                tree(0.49f, 0.67f, 1.55f, Color(0xFF4A7A42), Color(0xFFD92E44))
                tree(0.78f, 0.71f, 1.35f, Color(0xFF4A7A42), Color(0xFFD92E44))
                tree(0.32f, 0.87f, 1.6f, Color(0xFF406E3A), Color(0xFFD92E44))
                tree(0.68f, 0.88f, 1.65f, Color(0xFF406E3A), Color(0xFFD92E44))
            }
            "golan" -> { // Mt Hermon snow + terraces
                poly(listOf(0.15f to 0.62f, 0.50f to 0.33f, 0.85f to 0.62f), Color(0xFF5A7A66))
                poly(
                    listOf(0.38f to 0.435f, 0.50f to 0.33f, 0.62f to 0.435f, 0.55f to 0.41f, 0.50f to 0.433f, 0.45f to 0.41f),
                    Color(0xFFF4FAF6),
                )
                for (r in 0 until 5) {
                    val y = 0.64f + r * 0.063f
                    val p =
                        Path().apply {
                            moveTo(0f, h * y)
                            quadraticTo(w * 0.34f, h * (y - 0.033f), w, h * (y - 0.007f))
                            lineTo(w, h * (y + 0.037f))
                            quadraticTo(w * 0.44f, h * (y + 0.007f), 0f, h * (y + 0.044f))
                            close()
                        }
                    drawPath(p, if (r % 2 == 0) Color(0xFF2F5A3C) else Color(0xFF3E6E4A))
                }
                tree(0.14f, 0.77f, 1.1f, Color(0xFF3E6E42))
                tree(0.86f, 0.80f, 1.15f, Color(0xFF3E6E42))
            }
            "prism" -> {
                poly(listOf(0.50f to 0.33f, 0.77f to 0.70f, 0.23f to 0.70f), color.copy(alpha = 0.75f))
                poly(listOf(0.50f to 0.33f, 0.77f to 0.70f, 0.50f to 0.70f), color.copy(alpha = 0.45f))
                hill(0.93f, color.copy(alpha = 0.35f))
            }
            "waves" -> waves(0.62f, color, 6)
            else -> hill(0.85f, color.copy(alpha = 0.35f))
        }
    }
}

/**
 * Theme picker — same shape as Jaafar's approved prototype presentation
 * (السمات / المحافظات, 2026-12-29): full-width pill segmented controls
 * (تلقائي/نهاراً/ليلاً, لوحة/ورق/طابع), big section titles, and a 3-column
 * GRID of tall phone-like cards — never a stacked list. Each card is split
 * diagonally night/day with the Prism skeleton (bars, dots, bottom pill)
 * over the theme's real photo / landmark, name + sub centred underneath,
 * check badge on the selected card. Prism soul is preserved: the same
 * Prism geometry, glass/panel material, crystal rim and type scale in
 * every theme; only the theme's colours/photo/soul tint it.
 */
@Composable
private fun ThemeSegmented(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(P.Raised)
            .background(P.CrystalGlass)
            .border(P.RimWidth, P.CrystalRim, CircleShape)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { (value, label) ->
            val isSel = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(CircleShape)
                    .then(
                        if (isSel) Modifier.background(P.Overlay)
                            .border(P.RimWidth, P.IconRim, CircleShape)
                        else Modifier,
                    ).hapticClickable { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (isSel) P.Text1 else P.Text2,
                    fontSize = 14.sp,
                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ThemeCard(
    t: ThemeDef,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
) {
    Column(modifier.hapticClickable { onSelect() }) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(20.dp))
                .background(t.nightBg)
                .border(
                    if (selected) 2.dp else 1.dp,
                    if (selected) t.accent else P.BorderSubtle,
                    RoundedCornerShape(20.dp),
                ),
        ) {
            // Real photo of what the governorate is famous for (classic/glass: drawn soul).
            if (t.bgRes != 0) {
                Image(
                    painterResource(t.bgRes),
                    null,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
                Box(Modifier.fillMaxSize().background(t.nightBg.copy(alpha = 0.28f)))
            } else {
                LandmarkArt(t.landmark, t.accent, Modifier.fillMaxSize())
            }
            // Diagonal day side, exactly like the prototype cards.
            Canvas(Modifier.fillMaxSize()) {
                val path =
                    Path().apply {
                        moveTo(size.width * 0.72f, 0f)
                        lineTo(size.width, 0f)
                        lineTo(size.width, size.height)
                        lineTo(size.width * 0.34f, size.height)
                        close()
                    }
                drawPath(path, t.dayBg.copy(alpha = if (t.bgRes != 0) 0.72f else 0.92f))
                if (t.bgRes == 0) {
                    // Prism triangle soul on the classic cards.
                    val tri =
                        Path().apply {
                            moveTo(size.width * 0.50f, size.height * 0.46f)
                            lineTo(size.width * 0.78f, size.height * 0.72f)
                            lineTo(size.width * 0.22f, size.height * 0.72f)
                            close()
                        }
                    drawPath(tri, t.accent.copy(alpha = 0.85f))
                }
            }
            // Prism skeleton: bars, dots, bottom pill — same in every theme.
            Column(
                Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.width(52.dp).height(9.dp).clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.55f)),
                )
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier.width(64.dp).height(13.dp).clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.45f)),
                )
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(4) { i ->
                        Box(
                            Modifier.size(13.dp).clip(CircleShape)
                                .background(
                                    if (i == 0) t.accent
                                    else Color.White.copy(alpha = 0.35f),
                                ),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.fillMaxWidth(0.82f).height(22.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.28f)),
                )
            }
            if (selected) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(t.accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.CheckCircle,
                        null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // Solid scrim behind the label: the photo must never swallow the text.
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(P.Canvas.copy(alpha = 0.82f))
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                t.name,
                color = P.Text1,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
                maxLines = 1,
            )
            Text(
                t.sub + " · يتغيّر مع ساعات اليوم",
                color = P.Text2,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 15.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun ThemesPicker(
    selectedId: String,
    mode: String,
    style: String,
    onSelect: (String) -> Unit,
    onMode: (String) -> Unit,
    onStyle: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        ThemeSegmented(
            listOf("auto" to "تلقائي", "night" to "ثابت ليلي", "day" to "ثابت نهاري", "system" to "حسب الجهاز"),
            mode,
            onMode,
        )
        Spacer(Modifier.height(12.dp))
        ThemeSegmented(
            listOf("board" to "لوحة", "paper" to "ورق", "stamp" to "طابع"),
            style,
            onStyle,
        )
        listOf(
            Triple("classic", "كلاسيكية وبسيطة", "الشفق القطبي ومتدرّج وبسيط"),
            Triple(
                "syria",
                "سوريا · سمة لكل محافظة",
                "كل محافظة بصورتها المشهورة، وبتتغيّر مع ساعات اليوم",
            ),
        ).forEach { (group, title, subtitle) ->
            Spacer(Modifier.height(26.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(P.Canvas.copy(alpha = 0.82f))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    title,
                    color = P.Text1,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Text(subtitle, color = P.Text2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(16.dp))
            // 3-column card grid like the prototype — not stacked under each other.
            Themes.all.filter { it.group == group }.chunked(3).forEach { row ->
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    row.forEach { t ->
                        ThemeCard(t, t.id == selectedId, Modifier.weight(1f)) {
                            onSelect(t.id)
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
