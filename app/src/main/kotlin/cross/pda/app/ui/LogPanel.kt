package cross.pda.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import cross.pda.app.logs.LogEntry
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault())

@Composable
fun LogPanel(
    entries: List<LogEntry>,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().height(200.dp)) {
        HorizontalDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Log (${entries.size})")
            OutlinedButton(onClick = onClear) { Text("Clear") }
        }
        val state = rememberLazyListState()
        val lastSeq = entries.lastOrNull()?.seq
        LaunchedEffect(lastSeq) {
            if (entries.isNotEmpty()) state.scrollToItem(entries.lastIndex)
        }
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        ) {
            items(entries, key = { it.seq }) { entry ->
                Text(
                    text = "${timeFormatter.format(entry.timestamp)} [${entry.level}] ${entry.message}",
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}
