package cross.pda.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaDims

/** Sub-toolbar shown directly under the tab bar, per page. */
@Composable
fun PdaToolbar(
    title: String,
    sub: String? = null,
    modifier: Modifier = Modifier,
    leading: (@Composable RowScope.() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = pdaColors()
    val d = pdaDims()
    Row(
        modifier
            .fillMaxWidth()
            .height(d.toolbarHeight)
            .background(c.surface)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.ink,
            )
            if (sub != null) {
                Text("· $sub", fontSize = 12.sp, color = c.ink3)
            }
        }
        if (leading != null) {
            Box(Modifier.width(1.dp).height(20.dp).background(c.hairline))
            leading()
        }
        Box(Modifier.weight(1f))
        if (trailing != null) trailing()
    }
    HorizontalDivider(color = c.hairline, thickness = 1.dp)
}

/** A vertical hair-line separator for inside toolbars. */
@Composable
fun PdaToolbarSep(modifier: Modifier = Modifier) {
    val c = pdaColors()
    Box(modifier.width(1.dp).height(20.dp).background(c.hairline))
}
