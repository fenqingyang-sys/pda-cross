package cross.pda.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.logs.LogBuffer
import cross.pda.app.logs.LogEntry
import cross.pda.app.logs.LogLevel
import cross.pda.app.navigation.Tab
import cross.pda.app.ui.pages.TabContent
import cross.pda.app.ui.shell.PdaStatusBar
import cross.pda.app.ui.shell.PdaTabBar
import cross.pda.app.ui.shell.StatusItem
import cross.pda.app.ui.theme.PdaTheme
import cross.pda.app.ui.theme.pdaColors
import kotlinx.coroutines.delay

private const val STATUS_BAR_MESSAGE_LIMIT = 120
private const val BANNER_DISPLAY_MILLIS = 5_000L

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
        val latestEntry: LogEntry? = logBuffer.entries.lastOrNull()

        // Banner is dismissed automatically; shown only for WARN/ERROR.
        var bannerEntry by remember { mutableStateOf<LogEntry?>(null) }
        LaunchedEffect(latestEntry?.seq) {
            val e = latestEntry
            if (e != null && (e.level == LogLevel.ERROR || e.level == LogLevel.WARN)) {
                bannerEntry = e
                delay(BANNER_DISPLAY_MILLIS)
                // Only clear if no newer banner replaced this one in the meantime.
                if (bannerEntry?.seq == e.seq) bannerEntry = null
            }
        }

        val statusItems = if (latestEntry == null) {
            emptyList()
        } else {
            val truncated = if (latestEntry.message.length > STATUS_BAR_MESSAGE_LIMIT) {
                latestEntry.message.take(STATUS_BAR_MESSAGE_LIMIT) + "..."
            } else {
                latestEntry.message
            }
            val dot = when (latestEntry.level) {
                LogLevel.ERROR -> c.red
                LogLevel.WARN -> c.amber
                LogLevel.INFO -> c.green
            }
            listOf(StatusItem(label = "[${latestEntry.level.name}] $truncated", dotColor = dot))
        }

        Column(Modifier.fillMaxSize().background(c.bg)) {
            PdaTabBar(selected = selected, onSelect = onSelectTab)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                TabContent(selected, services = services, onLog = onAppendLog)
                bannerEntry?.let { entry ->
                    val bg = if (entry.level == LogLevel.ERROR) c.red else c.amber
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(32.dp)
                            .background(bg)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        val bannerText = if (entry.message.length > STATUS_BAR_MESSAGE_LIMIT) {
                            entry.message.take(STATUS_BAR_MESSAGE_LIMIT) + "..."
                        } else {
                            entry.message
                        }
                        Text(
                            text = "[${entry.level.name}] $bannerText",
                            color = Color.White,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
            PdaStatusBar(items = statusItems)
        }
    }
    @Suppress("UNUSED_EXPRESSION") onExit
}
