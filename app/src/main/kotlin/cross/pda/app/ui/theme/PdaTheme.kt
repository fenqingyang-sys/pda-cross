package cross.pda.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

/**
 * App-wide theme. Wraps Material3 (so existing M3 widgets still work) and
 * exposes [PdaTokens] via [LocalPdaTokens] so PDA components can read raw
 * design-system values without going through M3.
 */
@Composable
fun PdaTheme(
    tokens: PdaTokens = DefaultPdaTokens,
    content: @Composable () -> Unit,
) {
    val cs = lightColorScheme(
        primary = tokens.colors.accent,
        onPrimary = tokens.colors.accentFg,
        primaryContainer = tokens.colors.accentSoft,
        onPrimaryContainer = tokens.colors.accentText,
        background = tokens.colors.bg,
        onBackground = tokens.colors.ink,
        surface = tokens.colors.surface,
        onSurface = tokens.colors.ink,
        surfaceVariant = tokens.colors.surface2,
        onSurfaceVariant = tokens.colors.ink3,
        error = tokens.colors.red,
        outline = tokens.colors.hairlineStrong,
        outlineVariant = tokens.colors.hairline,
    )
    val baseStyle = TextStyle(
        fontFamily = tokens.fonts.sans,
        fontSize = 13.sp,
        color = tokens.colors.ink,
    )
    val typography = Typography(
        bodyLarge = baseStyle.copy(fontSize = 14.sp),
        bodyMedium = baseStyle,
        bodySmall = baseStyle.copy(fontSize = 12.sp, color = tokens.colors.ink2),
        labelSmall = baseStyle.copy(fontSize = 11.sp, color = tokens.colors.ink3),
        labelMedium = baseStyle.copy(fontSize = 12.sp, color = tokens.colors.ink3),
        titleSmall = baseStyle.copy(fontSize = 12.sp, color = tokens.colors.ink2),
        titleMedium = baseStyle.copy(fontSize = 13.sp),
        titleLarge = baseStyle.copy(fontSize = 14.sp),
    )

    CompositionLocalProvider(LocalPdaTokens provides tokens) {
        MaterialTheme(
            colorScheme = cs,
            typography = typography,
        ) {
            content()
        }
    }
}

@Composable
fun pdaColors() = LocalPdaTokens.current.colors

@Composable
fun pdaDims() = LocalPdaTokens.current.dims

@Composable
fun pdaShapes() = LocalPdaTokens.current.shapes

@Composable
fun pdaFonts() = LocalPdaTokens.current.fonts

@Composable
fun pdaText() = LocalPdaTokens.current.text

@Suppress("UnusedReceiverParameter")
private fun unusedDarkPlaceholder() = darkColorScheme()
