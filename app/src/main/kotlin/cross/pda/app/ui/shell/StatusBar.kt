package cross.pda.app.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.ui.components.StatusDot
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaDims

@Immutable
data class StatusItem(
    val label: String,
    val dotColor: Color? = null,
)

@Composable
fun PdaStatusBar(
    items: List<StatusItem>,
    modifier: Modifier = Modifier,
) {
    val c = pdaColors()
    val d = pdaDims()
    HorizontalDivider(color = c.hairline, thickness = 1.dp)
    Row(
        modifier
            .fillMaxWidth()
            .height(d.statusBarHeight)
            .background(c.surface)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items.forEach { item ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (item.dotColor != null) StatusDot(item.dotColor)
                Text(
                    text = item.label,
                    fontSize = 11.sp,
                    color = c.ink3,
                )
            }
        }
    }
}
