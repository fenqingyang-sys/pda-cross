package cross.pda.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaDims

enum class PdaBtnSize { Default, Small, Large }
enum class PdaBtnVariant { Default, Primary, Ghost }

@Composable
fun PdaBtn(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: PdaBtnSize = PdaBtnSize.Default,
    variant: PdaBtnVariant = PdaBtnVariant.Default,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val c = pdaColors()
    val d = pdaDims()
    val height = when (size) {
        PdaBtnSize.Default -> d.buttonHeight
        PdaBtnSize.Small -> d.buttonHeightSm
        PdaBtnSize.Large -> d.buttonHeightLg
    }
    val hPad = when (size) {
        PdaBtnSize.Default -> 11.dp
        PdaBtnSize.Small -> 8.dp
        PdaBtnSize.Large -> 14.dp
    }
    val fontSize = when (size) {
        PdaBtnSize.Default -> 12.sp
        PdaBtnSize.Small -> 11.5f.sp
        PdaBtnSize.Large -> 12.5f.sp
    }
    val gap = if (size == PdaBtnSize.Small) 4.dp else 6.dp

    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()

    val (bg, fg, border) = when (variant) {
        PdaBtnVariant.Primary -> Triple(
            if (hovered && enabled) c.accentStrong else c.accent,
            c.accentFg,
            null as Color?,
        )
        PdaBtnVariant.Ghost -> Triple(
            if (hovered && enabled) c.surface2 else Color.Transparent,
            if (hovered && enabled) c.ink else c.ink3,
            null,
        )
        PdaBtnVariant.Default -> Triple(
            if (hovered && enabled) c.surface2 else c.surface,
            if (hovered && enabled) c.ink else c.ink2,
            (if (hovered && enabled) c.ink5 else c.hairlineStrong) as Color?,
        )
    }
    val alpha = if (enabled) 1f else 0.5f

    Row(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                val scale = if (pressed && enabled) 0.98f else 1f
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(8.dp))
            .background(bg.copy(alpha = bg.alpha * alpha))
            .let { m -> if (border != null) m.border(BorderStroke(1.dp, border.copy(alpha = alpha)), RoundedCornerShape(8.dp)) else m }
            .clickable(enabled = enabled, interactionSource = interaction, indication = LocalIndication.current) { onClick() }
            .padding(horizontal = hPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        if (leadingIcon != null) leadingIcon()
        Text(
            text = label,
            color = fg.copy(alpha = alpha),
            fontSize = fontSize,
            fontWeight = FontWeight.Medium,
        )
        if (trailingIcon != null) trailingIcon()
    }
}

@Composable
fun PdaIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val c = pdaColors()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                val scale = if (pressed && enabled) 0.96f else 1f
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(8.dp))
            .background(if (hovered && enabled) c.surface2 else Color.Transparent)
            .clickable(enabled = enabled, interactionSource = interaction, indication = LocalIndication.current) { onClick() }
            .defaultMinSize(size, size),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
