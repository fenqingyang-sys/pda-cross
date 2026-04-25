package cross.pda.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.ui.theme.pdaColors

/**
 * Full-screen modal overlay matching `nac-modals.jsx :: ModalShell`.
 *
 * Renders a translucent scrim that dismisses on background click, plus a
 * centered card with sticky header (icon + title + sub + actions + close)
 * and an optional sticky footer. The body slot fills the remaining card
 * height and is the caller's responsibility to make scrollable.
 *
 * Desktop only — use this directly inside a page's outer `Box(fillMaxSize)`
 * so it stacks above the page content. To make it stack above the tab bar
 * too, hoist the modal state to AppRoot.
 */
@Composable
fun PdaModal(
    onDismiss: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
    icon: ImageVector? = Icons.Outlined.Layers,
    width: Dp = 920.dp,
    headerExtra: (@Composable RowScope.() -> Unit)? = null,
    footer: (@Composable RowScope.() -> Unit)? = null,
    body: @Composable () -> Unit,
) {
    val c = pdaColors()
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x73141624)) // ~45% opacity scrim
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier
                .widthIn(max = width)
                .width(width)
                .heightIn(max = 720.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(c.surface)
                .border(1.dp, c.hairline, RoundedCornerShape(12.dp))
                .shadow(24.dp, RoundedCornerShape(12.dp), clip = false)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            // Header
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(c.surface2)
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (icon != null) {
                    Icon(icon, null, tint = c.ink2, modifier = Modifier.size(14.dp))
                }
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
                if (sub != null) {
                    Text("· $sub", fontSize = 11.sp, color = c.ink4)
                }
                Box(Modifier.weight(1f))
                if (headerExtra != null) headerExtra()
                PdaIconButton(onClick = onDismiss, size = 26.dp) {
                    Icon(Icons.Outlined.Close, null, tint = c.ink3, modifier = Modifier.size(13.dp))
                }
            }
            HorizontalDivider(color = c.hairline, thickness = 1.dp)
            // Body — caller manages scroll
            Box(Modifier.weight(1f, fill = true).fillMaxWidth()) {
                body()
            }
            if (footer != null) {
                HorizontalDivider(color = c.hairline, thickness = 1.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .background(c.surface2)
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    footer()
                }
            }
        }
    }
}
