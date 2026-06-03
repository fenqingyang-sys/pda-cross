package cross.pda.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Design tokens lifted from `pda/project/styles.css` (Linear-inspired light theme).
 * Exposed via [LocalPdaTokens] so any composable can read `PdaTokens.current`.
 */
@Immutable
data class PdaColors(
    val bg: Color,
    val bg2: Color,
    val bg3: Color,
    val surface: Color,
    val surface2: Color,
    val hairline: Color,
    val hairline2: Color,
    val hairlineStrong: Color,

    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    val ink4: Color,
    val ink5: Color,

    val accent: Color,
    val accent2: Color,
    val accentSoft: Color,
    val accentStrong: Color,
    val accentFg: Color,
    val accentText: Color,

    val green: Color,
    val greenSoft: Color,
    val amber: Color,
    val amberSoft: Color,
    val red: Color,
    val redSoft: Color,
    val blue: Color,
    val blueSoft: Color,

    val tagEmv: Color,
    val tagEmvBg: Color,
    val tagApp: Color,
    val tagAppBg: Color,
    val tagIssuer: Color,
    val tagIssuerBg: Color,
    val tagPrivate: Color,
    val tagPrivateBg: Color,
    val tagTemplate: Color,
    val tagTemplateBg: Color,

    val bfSet: Color,
    val bfSetBg: Color,
)

@Immutable
data class PdaDims(
    val rowHeight: Dp = 34.dp,
    val tabHeight: Dp = 38.dp,
    val titleBarHeight: Dp = 36.dp,
    val tabBarHeight: Dp = 44.dp,
    val toolbarHeight: Dp = 46.dp,
    val statusBarHeight: Dp = 26.dp,
    val panelHeaderHeight: Dp = 38.dp,
    val radiusSm: Dp = 4.dp,
    val radius: Dp = 8.dp,
    val radiusLg: Dp = 12.dp,
    val radiusXl: Dp = 16.dp,
    val buttonHeight: Dp = 36.dp,
    val buttonHeightLg: Dp = 40.dp,
    val buttonHeightSm: Dp = 32.dp,
)

@Immutable
data class PdaShapes(
    val small: RoundedCornerShape = RoundedCornerShape(4.dp),
    val medium: RoundedCornerShape = RoundedCornerShape(8.dp),
    val large: RoundedCornerShape = RoundedCornerShape(12.dp),
    val xlarge: RoundedCornerShape = RoundedCornerShape(16.dp),
    val pill: RoundedCornerShape = RoundedCornerShape(999.dp),
    val window: RoundedCornerShape = RoundedCornerShape(16.dp),
)

@Immutable
data class PdaFonts(
    val sans: FontFamily = FontFamily.Default,
    val mono: FontFamily = FontFamily.Monospace,
)

@Immutable
data class PdaTextSizes(
    val s10: androidx.compose.ui.unit.TextUnit = 10.sp,
    val s11: androidx.compose.ui.unit.TextUnit = 11.sp,
    val s115: androidx.compose.ui.unit.TextUnit = 11.5f.sp,
    val s12: androidx.compose.ui.unit.TextUnit = 12.sp,
    val s125: androidx.compose.ui.unit.TextUnit = 12.5f.sp,
    val s13: androidx.compose.ui.unit.TextUnit = 13.sp,
    val s14: androidx.compose.ui.unit.TextUnit = 14.sp,
    val s16: androidx.compose.ui.unit.TextUnit = 16.sp,
    val s22: androidx.compose.ui.unit.TextUnit = 22.sp,
)

@Immutable
data class PdaTokens(
    val colors: PdaColors,
    val dims: PdaDims = PdaDims(),
    val shapes: PdaShapes = PdaShapes(),
    val fonts: PdaFonts = PdaFonts(),
    val text: PdaTextSizes = PdaTextSizes(),
)

private val LightColors = PdaColors(
    bg = Color(0xFFFBFBFD),
    bg2 = Color(0xFFF4F5F8),
    bg3 = Color(0xFFECEEF2),
    surface = Color(0xFFFFFFFF),
    surface2 = Color(0xFFF7F8FA),
    hairline = Color(0xFFE6E8EE),
    hairline2 = Color(0xFFEEF0F4),
    hairlineStrong = Color(0xFFD6DAE2),

    ink = Color(0xFF0C0E14),
    ink2 = Color(0xFF3A3F4A),
    ink3 = Color(0xFF696E78),
    ink4 = Color(0xFF9AA0AA),
    ink5 = Color(0xFFC1C5CC),

    accent = Color(0xFF5957D6),
    accent2 = Color(0xFF706EE8),
    accentSoft = Color(0xFFEEEDFF),
    accentStrong = Color(0xFF4B49B8),
    accentFg = Color(0xFFFFFFFF),
    accentText = Color(0xFF4543C3),

    green = Color(0xFF047857),
    greenSoft = Color(0xFFE3F5EC),
    amber = Color(0xFFA15C07),
    amberSoft = Color(0xFFFBF1D9),
    red = Color(0xFFB42318),
    redSoft = Color(0xFFFCE4E7),
    blue = Color(0xFF1D4ED8),
    blueSoft = Color(0xFFE3EDFF),

    tagEmv = Color(0xFF5957D6),
    tagEmvBg = Color(0xFFEEEDFF),
    tagApp = Color(0xFF2F6DF3),
    tagAppBg = Color(0xFFE3EDFF),
    tagIssuer = Color(0xFF047857),
    tagIssuerBg = Color(0xFFE3F5EC),
    tagPrivate = Color(0xFFA15C07),
    tagPrivateBg = Color(0xFFFBF1D9),
    tagTemplate = Color(0xFF7A4CC9),
    tagTemplateBg = Color(0xFFECE2FA),

    bfSet = Color(0xFF5957D6),
    bfSetBg = Color(0xFFEEEDFF),
)

val DefaultPdaTokens = PdaTokens(colors = LightColors)

val LocalPdaTokens = staticCompositionLocalOf { DefaultPdaTokens }
