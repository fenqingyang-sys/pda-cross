package cross.pda.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.ui.theme.pdaColors

@Immutable
data class PdaSegOption(val value: String, val label: String) {
    companion object {
        fun of(label: String) = PdaSegOption(label, label)
        fun of(value: String, label: String) = PdaSegOption(value, label)
    }
}

@Composable
fun PdaSeg(
    selected: String,
    options: List<PdaSegOption>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 28.dp,
) {
    val c = pdaColors()
    Row(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(7.dp))
            .background(c.bg2)
            .border(1.dp, c.hairline, RoundedCornerShape(7.dp))
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            val isActive = option.value == selected
            Box(
                modifier = Modifier
                    .height(height - 4.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .let { if (isActive) it.shadow(1.dp, RoundedCornerShape(5.dp)) else it }
                    .background(if (isActive) c.surface else Color.Transparent)
                    .clickable(enabled = !isActive) { onSelect(option.value) }
                    .padding(horizontal = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option.label,
                    fontSize = 11.5f.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isActive) c.ink else c.ink3,
                )
            }
        }
    }
}

fun segOptions(vararg labels: String): List<PdaSegOption> =
    labels.map { PdaSegOption.of(it) }
