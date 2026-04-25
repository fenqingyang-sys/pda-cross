package cross.pda.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cross.pda.app.logs.LogBuffer
import cross.pda.app.logs.LogLevel
import cross.pda.app.navigation.Tab
import cross.pda.app.ui.pages.TabContent
import cross.pda.app.ui.shell.PdaStatusBar
import cross.pda.app.ui.shell.PdaTabBar
import cross.pda.app.ui.theme.PdaTheme
import cross.pda.app.ui.theme.pdaColors

@Composable
fun AppRoot(services: AppServices, onExit: () -> Unit = {}) {
    var selected by remember { mutableStateOf(Tab.Nac) }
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

    PdaTheme {
        val c = pdaColors()
        Column(Modifier.fillMaxSize().background(c.bg)) {
            PdaTabBar(selected = selected, onSelect = onSelectTab)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                TabContent(selected, services = services, onLog = onAppendLog)
            }
            PdaStatusBar(items = emptyList())
        }
    }
    @Suppress("UNUSED_EXPRESSION") onExit
}
