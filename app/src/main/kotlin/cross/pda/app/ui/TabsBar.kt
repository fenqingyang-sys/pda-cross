package cross.pda.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cross.pda.app.navigation.Tab
import androidx.compose.material3.Tab as M3Tab

@Composable
fun TabsBar(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    ScrollableTabRow(
        selectedTabIndex = selected.ordinal,
        modifier = modifier.fillMaxWidth(),
        edgePadding = 0.dp,
    ) {
        Tab.entries.forEach { tab ->
            M3Tab(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                text = { Text(tab.label) },
            )
        }
    }
}
