package cross.pda.app.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.AppServices
import cross.pda.app.logs.LogLevel
import cross.pda.storage.SerMonPageParam
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnSize
import cross.pda.app.ui.components.PdaField
import cross.pda.app.ui.components.PdaPill
import cross.pda.app.ui.components.PdaPillKind
import cross.pda.app.ui.components.PdaSectionTitle
import cross.pda.app.ui.components.PdaSeg
import cross.pda.app.ui.components.PdaSegOption
import cross.pda.app.ui.components.PdaSwitch
import cross.pda.app.ui.components.PdaToolbar
import cross.pda.app.ui.components.segOptions
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts

/**
 * Serial monitor tab — translation of `screens-b.jsx :: SerMonScreen`.
 *
 * Layout:
 *  * Toolbar with title + Open status pill + Disconnect button + display seg.
 *  * 280dp port settings sidebar (Port dropdown, Baud/Data/Parity/Stop, Flow,
 *    Triggers section with switches).
 *  * Main hex stream column rendering offset / bytes / ascii rows.
 */
@Composable
fun SerMonPage(services: AppServices, onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()

    // Active profile drives per-profile persistence in t_paramitem (page=13).
    // SerMon has no profile picker on this tab, so we just snapshot the
    // active id at composition.
    val profileId = remember { services.activeProfileId() }

    var display by remember { mutableStateOf("hex") }
    var port by remember { mutableStateOf("") }
    var baud by remember { mutableStateOf("115200") }
    var data by remember { mutableStateOf("8") }
    var parity by remember { mutableStateOf("N") }
    var stop by remember { mutableStateOf("1") }
    var flow by remember { mutableStateOf("none") }
    var trgFrame by remember { mutableStateOf(true) }
    var trgLrc by remember { mutableStateOf(true) }
    var trgLog by remember { mutableStateOf(false) }
    // Opaque PDA SermonOptions value. Loaded from t_paramitem and
    // round-tripped on save; UI does not edit it because the bit layout
    // isn't documented (BMI.dmp ships "127" which looks like 0x7F but no
    // formal mapping exists). Held in state so the next save preserves
    // whatever the EXE wrote.
    var sermonOptions by remember { mutableStateOf("") }

    // Per-control persistence helper. Failures degrade to a WARN log so a
    // transient DB hiccup doesn't drop the in-memory state — the next
    // save overwrites whatever stale row remains. Mirrors NacPage's
    // persistSingle pattern.
    fun persistSingle(name: String, value: String) {
        profileId?.let { pid ->
            runCatching { services.serMonPageParamDao.setSingle(pid, name, value) }
                .onFailure { onLog(LogLevel.WARN, "SerMon persist $name failed: ${it.message}") }
        }
    }

    // On profile change, hydrate the UI from t_paramitem (page=13). New
    // profiles (no rows yet) get the Snapshot defaults so the initial UI
    // matches the previous hard-coded baseline. Display segment maps
    // AsciiMode (true) -> "ascii"; falsy values keep "hex" — "mixed" has
    // no PDA equivalent, so it never round-trips.
    LaunchedEffect(profileId) {
        profileId?.let { pid ->
            runCatching { services.serMonPageParamDao.load(pid) }
                .onSuccess { snap ->
                    display = if (snap.asciiMode) "ascii" else "hex"
                    port = if (snap.rs232Port >= 0) snap.rs232Port.toString() else ""
                    sermonOptions = snap.sermonOptions
                }
                .onFailure {
                    onLog(LogLevel.WARN, "SerMon load page state failed: ${it.message}")
                }
        }
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        PdaToolbar(
            title = "Serial Monitor",
            leading = {
                PdaSeg(
                    selected = display,
                    options = segOptions("hex", "ascii", "mixed"),
                    onSelect = {
                        display = it
                        // Only "ascii" maps to PDA's AsciiMode=1; "hex" /
                        // "mixed" both persist as 0 (PDA has no "mixed"
                        // concept; the cross-port shows it but does not
                        // round-trip).
                        persistSingle(SerMonPageParam.Key.ASCII_MODE, if (it == "ascii") "1" else "0")
                    },
                )
            },
            trailing = {
                PdaPill("Closed", kind = PdaPillKind.Red, showDot = true)
                PdaBtn(
                    label = "Disconnect",
                    onClick = { onLog(LogLevel.INFO, "SerMon: Disconnect") },
                    size = PdaBtnSize.Small,
                    leadingIcon = { Icon(Icons.Outlined.Stop, null, Modifier.size(12.dp)) },
                )
            },
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            // ─── Port settings sidebar ────────────────────────────
            val sideScroll = rememberScrollState()
            Column(
                Modifier
                    .width(280.dp)
                    .fillMaxHeight()
                    .background(c.surface)
                    .verticalScroll(sideScroll)
                    .padding(16.dp),
            ) {
                PdaField(label = "Port") {
                    SelectButton(value = port, onClick = {})
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PdaField(label = "Baud", modifier = Modifier.weight(1f)) {
                        SelectButton(value = baud, onClick = {})
                    }
                    PdaField(label = "Data", modifier = Modifier.weight(1f)) {
                        PdaSeg(
                            selected = data,
                            options = segOptions("7", "8"),
                            onSelect = { data = it },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PdaField(label = "Parity", modifier = Modifier.weight(1f)) {
                        PdaSeg(
                            selected = parity,
                            options = segOptions("N", "E", "O"),
                            onSelect = { parity = it },
                        )
                    }
                    PdaField(label = "Stop", modifier = Modifier.weight(1f)) {
                        PdaSeg(
                            selected = stop,
                            options = segOptions("1", "2"),
                            onSelect = { stop = it },
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                PdaField(label = "Flow") {
                    PdaSeg(
                        selected = flow,
                        options = listOf(
                            PdaSegOption.of("none", "None"),
                            PdaSegOption.of("rts", "RTS/CTS"),
                            PdaSegOption.of("xon", "XON/XOFF"),
                        ),
                        onSelect = { flow = it },
                    )
                }
                Spacer(Modifier.height(18.dp))
                PdaSectionTitle("Triggers")
                TriggerRow(label = "Highlight 02 ... 03 frames", checked = trgFrame, onChange = { trgFrame = it })
                Spacer(Modifier.height(6.dp))
                TriggerRow(label = "Auto-LRC check", checked = trgLrc, onChange = { trgLrc = it })
                Spacer(Modifier.height(6.dp))
                TriggerRow(label = "Log to file", checked = trgLog, onChange = { trgLog = it })
            }
            // 1px divider
            Box(Modifier.fillMaxHeight().width(1.dp).background(c.hairline))
            // ─── Hex stream ───────────────────────────────────────
            Column(Modifier.weight(1f).fillMaxHeight().background(c.surface)) {
                LazyColumn(
                    Modifier.fillMaxWidth().fillMaxHeight(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
                ) {
                    items(SERMON_LINES) { row ->
                        SerMonHexLine(
                            offset = row.offset,
                            bytes = row.bytes,
                            ascii = row.ascii,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectButton(value: String, onClick: () -> Unit) {
    val c = pdaColors()
    Row(
        Modifier
            .fillMaxWidth()
            .height(30.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(c.surface)
            .border(1.dp, c.hairlineStrong, RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            value,
            modifier = Modifier.weight(1f),
            fontSize = 12.sp,
            fontFamily = pdaFonts().mono,
            color = c.ink,
        )
        Icon(
            Icons.Outlined.ArrowDropDown,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = c.ink3,
        )
    }
}

@Composable
private fun TriggerRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = pdaColors()
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PdaSwitch(checked = checked, onCheckedChange = onChange)
        Text(label, fontSize = 12.sp, color = c.ink2)
    }
}

@Composable
private fun SerMonHexLine(offset: String, bytes: String, ascii: String) {
    val c = pdaColors()
    val mono = pdaFonts().mono
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            offset,
            modifier = Modifier.width(90.dp).padding(start = 16.dp),
            color = c.ink4,
            fontSize = 12.sp,
            fontFamily = mono,
            lineHeight = (12 * 1.75f).sp,
        )
        Text(
            bytes,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            color = c.ink,
            fontSize = 12.sp,
            fontFamily = mono,
            lineHeight = (12 * 1.75f).sp,
        )
        Text(
            ascii,
            modifier = Modifier
                .width(180.dp)
                .padding(start = 12.dp, end = 16.dp),
            color = c.ink3,
            fontSize = 12.sp,
            fontFamily = mono,
            lineHeight = (12 * 1.75f).sp,
        )
    }
}

private data class SerMonRow(val offset: String, val bytes: String, val ascii: String)

private val SERMON_LINES = emptyList<SerMonRow>()
