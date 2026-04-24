package cross.pda.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cross.pda.app.logs.LogBuffer
import cross.pda.app.logs.LogLevel
import cross.pda.app.navigation.Tab
import cross.pda.app.ui.LogPanel
import cross.pda.app.ui.TabsBar
import cross.pda.app.ui.TopToolbar
import cross.pda.app.ui.pages.TabContent

@Composable
fun AppRoot(onExit: () -> Unit = {}) {
    var selected by remember { mutableStateOf(Tab.Des) }
    val logBuffer = remember { LogBuffer() }

    val onAppendLog = remember(logBuffer) {
        { level: LogLevel, message: String -> logBuffer.append(level, message); Unit }
    }
    val onSelectTab = remember(logBuffer) {
        { tab: Tab ->
            selected = tab
            logBuffer.append(LogLevel.INFO, "Switched to ${tab.label}")
            Unit
        }
    }
    val onClearLog = remember(logBuffer) { { logBuffer.clear() } }

    MaterialTheme {
        Column(Modifier.fillMaxSize()) {
            TopToolbar(onAppendLog = onAppendLog, onExit = onExit)
            TabsBar(selected = selected, onSelect = onSelectTab)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                TabContent(selected, onLog = onAppendLog)
            }
            LogPanel(entries = logBuffer.entries, onClear = onClearLog)
        }
    }
}
