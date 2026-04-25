package cross.pda.app.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.ui.components.StatusDot
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaDims

/**
 * macOS-style title bar with traffic-light dots, centered title, and a
 * right-side environment indicator.
 *
 * Buttons are decorative (the real window controls come from the OS); the
 * row exists to match the legacy layout and to give space for status info.
 */
@Composable
fun PdaTitleBar(
    title: String,
    env: String,
    modifier: Modifier = Modifier,
) {
    val c = pdaColors()
    val d = pdaDims()
    Row(
        modifier
            .fillMaxWidth()
            .height(d.titleBarHeight)
            .background(c.surface)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TrafficLight(Color(0xFFFF5F57))
            TrafficLight(Color(0xFFFEBC2E))
            TrafficLight(Color(0xFF28C840))
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Text(
                text = title,
                fontSize = 12.sp,
                color = c.ink3,
                fontWeight = FontWeight.Medium,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusDot(c.green)
            Text(env, fontSize = 11.sp, color = c.ink3)
        }
    }
    HorizontalDivider(color = c.hairline, thickness = 1.dp)
}

@Composable
private fun TrafficLight(color: Color) {
    Box(
        Modifier
            .size(12.dp)
            .clip(CircleShape)
            .background(color)
            .border(0.5.dp, Color(0x1A000000), CircleShape),
    )
}
