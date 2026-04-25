package cross.pda.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaDims

/**
 * Linear-style panel: rounded surface with optional header/footer.
 *
 * Pass [bodyPadding] to add inner padding to the body slot. When
 * [bodyFillHeight] is true (default) the body fills any remaining
 * vertical space inside the panel — only safe when the panel itself has
 * a bounded height (e.g. via outer `weight()` / `height()` /
 * `fillMaxHeight()`). When the panel is wrap-height (no outer weight),
 * pass `bodyFillHeight = false` so the body wraps its content instead
 * of expanding to consume the parent's max constraint.
 */
@Composable
fun PdaPanel(
    modifier: Modifier = Modifier,
    title: String? = null,
    sub: String? = null,
    headerActions: (@Composable RowScope.() -> Unit)? = null,
    footer: (@Composable RowScope.() -> Unit)? = null,
    bodyPadding: PaddingValues = PaddingValues(0.dp),
    bodyFillHeight: Boolean = true,
    body: @Composable () -> Unit,
) {
    val c = pdaColors()
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(c.surface)
            .border(1.dp, c.hairline, RoundedCornerShape(10.dp)),
    ) {
        if (title != null || headerActions != null) {
            PdaPanelHeader(title = title, sub = sub, actions = headerActions)
        }
        val bodyMod = if (bodyFillHeight) {
            Modifier.weight(1f, fill = true).fillMaxWidth().padding(bodyPadding)
        } else {
            Modifier.fillMaxWidth().padding(bodyPadding)
        }
        Box(bodyMod) {
            body()
        }
        if (footer != null) {
            HorizontalDivider(color = c.hairline, thickness = 1.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(c.surface2)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                footer()
            }
        }
    }
}

@Composable
fun PdaPanelHeader(
    title: String?,
    sub: String? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = pdaColors()
    val d = pdaDims()
    Row(
        Modifier
            .fillMaxWidth()
            .height(d.panelHeaderHeight)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (title != null) {
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.ink2,
            )
        }
        if (sub != null) {
            Text(
                text = sub,
                fontSize = 12.sp,
                color = c.ink3,
                fontWeight = FontWeight.Medium,
            )
        }
        if (actions != null) {
            Box(Modifier.weight(1f))
            actions()
        }
    }
    HorizontalDivider(color = c.hairline, thickness = 1.dp)
}
