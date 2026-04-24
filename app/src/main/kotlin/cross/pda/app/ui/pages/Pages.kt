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
import cross.pda.app.navigation.Tab

/**
 * Routes a tab to its placeholder page for Phase 1.
 *
 * Real implementations land in later phases: codec/crypto tools (Phase 2-3),
 * ISO8583/Bitmap (Phase 4), EMV TLV (Phase 5), Socket/NAC (Phase 7), etc.
 */
@Composable
fun TabContent(tab: Tab) {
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
