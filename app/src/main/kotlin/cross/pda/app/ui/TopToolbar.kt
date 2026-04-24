package cross.pda.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cross.pda.app.logs.LogLevel

/**
 * Top toolbar matching the original PDA bottom strip of buttons,
 * minus Key value / Profile / Help (deferred to later phases).
 */
@Composable
fun TopToolbar(
    onAppendLog: (LogLevel, String) -> Unit,
    onExit: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(onClick = { onAppendLog(LogLevel.INFO, "Top most toggled") }) {
            Text("Top most")
        }
        OutlinedButton(onClick = { onAppendLog(LogLevel.INFO, "Style selector opened") }) {
            Text("Style")
        }
        OutlinedButton(onClick = { onAppendLog(LogLevel.INFO, "Load Param clicked") }) {
            Text("Load Param")
        }
        OutlinedButton(onClick = { onAppendLog(LogLevel.INFO, "Help clicked") }) {
            Text("Help")
        }
        OutlinedButton(onClick = onExit) { Text("Exit") }
    }
}
