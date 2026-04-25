package cross.pda.app.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cross.pda.app.logs.LogLevel
import cross.pda.app.navigation.Tab

/**
 * Routes a tab to its page. Real pages land incrementally — Phase 3 wires
 * Des and Mac to the `:core:crypto` primitives; the remaining tabs keep
 * their Phase 1 placeholders until their own phases land.
 */
@Composable
fun TabContent(tab: Tab, onLog: (LogLevel, String) -> Unit) {
    when (tab) {
        Tab.Des -> DesPage(onLog)
        Tab.Mac -> MacPage(onLog)
        Tab.Nac -> NacPage(onLog)
        Tab.EmvTLV -> EmvTlvPage(onLog)
        else -> Placeholder(tab)
    }
}

@Composable
private fun Placeholder(tab: Tab) {
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.TopStart) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = tab.label,
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = "Placeholder page. Coming in later phases.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
