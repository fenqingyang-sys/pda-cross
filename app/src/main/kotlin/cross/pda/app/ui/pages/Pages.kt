package cross.pda.app.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.AppServices
import cross.pda.app.logs.LogLevel
import cross.pda.app.navigation.Tab
import cross.pda.app.ui.theme.pdaColors

/**
 * Routes a tab to its page composable. Pages are individual files in this
 * package; missing pages render the [Placeholder].
 */
@Composable
fun TabContent(
    tab: Tab,
    services: AppServices,
    onLog: (LogLevel, String) -> Unit,
) {
    when (tab) {
        Tab.Des -> DesPage(onLog)
        Tab.Mac -> MacPage(onLog)
        Tab.Xor -> XorPage(onLog)
        Tab.Nac -> NacPage(services, onLog)
        Tab.Proxy -> ProxyPage(services, onLog)
        Tab.Socket -> SocketPage(services, onLog)
        Tab.Bitmap -> BitmapPage(onLog)
        Tab.Icc -> IccPage(services, onLog)
        Tab.File -> FilePage(onLog)
        Tab.SerMon -> SerMonPage(services, onLog)
        Tab.EmvFlow -> EmvFlowPage(onLog)
        Tab.EmvTLV -> EmvTlvPage(onLog)
    }
}

@Composable
internal fun Placeholder(tab: Tab) {
    val c = pdaColors()
    Box(Modifier.fillMaxSize().background(c.bg).padding(32.dp), contentAlignment = Alignment.Center) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tab.label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
            Text("Coming soon — design ready, wiring in progress.", fontSize = 12.sp, color = c.ink3)
        }
    }
}
