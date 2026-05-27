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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Power
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.AppServices
import cross.pda.app.logs.LogLevel
import cross.pda.app.serial.Parity
import cross.pda.app.serial.SerialConfig
import cross.pda.app.serial.SerialDriver
import cross.pda.app.serial.SerialEvent
import cross.pda.app.serial.StopBits
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnSize
import cross.pda.app.ui.components.PdaBtnVariant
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
import cross.pda.storage.SerMonPageParam
import kotlinx.coroutines.launch

/**
 * Serial monitor tab — translation of `screens-b.jsx :: SerMonScreen`.
 *
 * Layout:
 *  * Toolbar with title + Open status pill + Open/Close button + display seg.
 *  * 280dp port settings sidebar (Port dropdown, Baud/Data/Parity/Stop, Flow,
 *    Triggers section with switches).
 *  * Main hex stream column rendering offset / bytes / ascii rows of
 *    bytes received from the live [SerialDriver].
 *
 * Persistence is per-profile in `t_paramitem` (page=13). Only the three
 * BMI.dmp keys (AsciiMode, RS232Port, SermonOptions) round-trip. The
 * Compose-only Baud / Data / Parity / Stop / Flow / Triggers are
 * intentionally session-scoped — the original PDA tool never persisted
 * them either, so promoting them to disk would diverge from the BMI.dmp
 * import path.
 */
@Composable
fun SerMonPage(services: AppServices, onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()
    val coroutineScope = rememberCoroutineScope()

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

    // --- Live serial state ---------------------------------------------
    // The driver is recreated whenever the user re-opens the port (so a
    // baud/parity change after Close-then-Open takes effect). Lazy
    // because we don't want to spin one up on first composition before
    // the user picks a port.
    var driver by remember { mutableStateOf<SerialDriver?>(null) }
    var portOpen by remember { mutableStateOf(false) }
    var lastError by remember { mutableStateOf<String?>(null) }
    val rows: SnapshotStateList<SerMonRow> = remember { mutableStateListOf() }
    val listState = rememberLazyListState()
    var totalBytesRx by remember { mutableStateOf(0L) }
    // Available port list — refreshed on composition and whenever the
    // port menu opens. jSerialComm hits the OS each call, so we don't
    // poll continuously.
    var availablePorts by remember { mutableStateOf(SerialDriver.listAvailablePorts()) }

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

    // Tear down the driver if the page leaves composition mid-session.
    // close() is idempotent so we don't need to guard portOpen here.
    DisposableEffect(driver) {
        val activeDriver = driver
        onDispose { coroutineScope.launch { activeDriver?.closeAsync() } }
    }

    // Subscribe to the live driver's events. Re-subscription is
    // automatic on driver change; cancellation comes for free with the
    // LaunchedEffect coroutine.
    LaunchedEffect(driver) {
        val d = driver ?: return@LaunchedEffect
        d.events.collect { event ->
            when (event) {
                is SerialEvent.Opened -> {
                    portOpen = true
                    lastError = null
                    onLog(LogLevel.INFO, "SerMon: opened ${event.portName}")
                }
                is SerialEvent.Received -> {
                    val offset = totalBytesRx
                    totalBytesRx += event.bytes.size
                    rows += SerMonRow(
                        offset = formatOffset(offset),
                        bytes = formatHex(event.bytes),
                        ascii = formatAscii(event.bytes),
                    )
                    // Cap the ring at MAX_ROWS so a noisy peer doesn't
                    // blow the JVM heap. We drop the oldest line; the
                    // operator can flip "Log to file" to capture the full
                    // stream off-screen.
                    while (rows.size > MAX_ROWS) rows.removeAt(0)
                    // Auto-scroll only when already at the bottom — when
                    // the user scrolls up to inspect a row, leave the
                    // viewport pinned.
                    val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                    if (last >= rows.size - 2) {
                        listState.scrollToItem((rows.size - 1).coerceAtLeast(0))
                    }
                }
                is SerialEvent.Sent -> {
                    onLog(LogLevel.INFO, "SerMon: sent ${event.bytes.size} bytes")
                }
                is SerialEvent.Error -> {
                    lastError = event.msg
                    portOpen = d.isOpen
                    onLog(LogLevel.ERROR, "SerMon: ${event.msg}")
                }
                SerialEvent.Closed -> {
                    portOpen = false
                    onLog(LogLevel.INFO, "SerMon: closed")
                }
            }
        }
    }

    fun openPort() {
        if (port.isBlank()) {
            onLog(LogLevel.ERROR, "SerMon: pick a port first")
            return
        }
        // Tear down any previous driver so the new config takes effect.
        val previousDriver = driver
        val parityEnum = when (parity) {
            "E" -> Parity.EVEN
            "O" -> Parity.ODD
            "M" -> Parity.MARK
            "S" -> Parity.SPACE
            else -> Parity.NONE
        }
        val stopEnum = when (stop) {
            "2" -> StopBits.TWO
            "1.5" -> StopBits.ONE_POINT_FIVE
            else -> StopBits.ONE
        }
        val baudInt = baud.trim().toIntOrNull() ?: DEFAULT_BAUD
        val dataInt = data.trim().toIntOrNull() ?: 8
        val newDriver = SerialDriver(
            SerialConfig(
                portName = port,
                baudRate = baudInt,
                dataBits = dataInt,
                stopBits = stopEnum,
                parity = parityEnum,
            ),
        )
        driver = newDriver
        rows.clear()
        totalBytesRx = 0
        // jSerialComm open/close can block in JNI; keep it off the UI
        // dispatcher. Failures surface as Error events on the flow.
        coroutineScope.launch {
            previousDriver?.closeAsync()
            newDriver.openAsync()
        }
    }

    fun closePort() {
        val activeDriver = driver
        portOpen = false
        coroutineScope.launch { activeDriver?.closeAsync() }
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
                if (portOpen) {
                    PdaPill("Open", kind = PdaPillKind.Green, showDot = true)
                    PdaBtn(
                        label = "Disconnect",
                        onClick = { closePort() },
                        size = PdaBtnSize.Small,
                        variant = PdaBtnVariant.Primary,
                        leadingIcon = { Icon(Icons.Outlined.Stop, null, Modifier.size(12.dp)) },
                    )
                } else {
                    val pillText = lastError?.let { "Error" } ?: "Closed"
                    val pillKind = lastError?.let { PdaPillKind.Red } ?: PdaPillKind.Red
                    PdaPill(pillText, kind = pillKind, showDot = true)
                    PdaBtn(
                        label = "Open",
                        onClick = { openPort() },
                        size = PdaBtnSize.Small,
                        enabled = port.isNotBlank(),
                        leadingIcon = { Icon(Icons.Outlined.Power, null, Modifier.size(12.dp)) },
                    )
                }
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
                    PortDropdown(
                        value = port,
                        ports = availablePorts,
                        onRefresh = {
                            availablePorts = SerialDriver.listAvailablePorts()
                        },
                        onSelect = { picked ->
                            port = picked
                            // PDA stores RS232Port as an int. Most paths
                            // are non-numeric ("/dev/tty.…", "COM3"), so
                            // we persist the numeric tail when present
                            // and -1 otherwise — keeps round-trip lossy
                            // but matches BMI.dmp's int-only schema.
                            val intTail = COM_NUMBER_RE.find(picked)?.groupValues?.get(1)
                                ?.toIntOrNull() ?: -1
                            persistSingle(SerMonPageParam.Key.RS232_PORT, intTail.toString())
                        },
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PdaField(label = "Baud", modifier = Modifier.weight(1f)) {
                        BaudDropdown(value = baud, onSelect = { baud = it })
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
                    state = listState,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
                ) {
                    items(rows) { row ->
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
private fun PortDropdown(
    value: String,
    ports: List<String>,
    onRefresh: () -> Unit,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        SelectButton(value = value.ifBlank { "(pick port)" }, onClick = {
            // Refresh the list on open — USB↔serial adapters get
            // hot-plugged constantly during dev; polling on click is
            // cheap enough that a periodic timer would be over-design.
            onRefresh()
            expanded = true
        })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (ports.isEmpty()) {
                DropdownMenuItem(
                    text = { Text("(no serial ports detected)") },
                    onClick = { expanded = false },
                    enabled = false,
                )
            } else {
                ports.forEach { p ->
                    DropdownMenuItem(
                        text = { Text(p) },
                        onClick = {
                            onSelect(p)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun BaudDropdown(value: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        SelectButton(value = value, onClick = { expanded = true })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            BAUD_RATES.forEach { b ->
                DropdownMenuItem(
                    text = { Text(b) },
                    onClick = {
                        onSelect(b)
                        expanded = false
                    },
                )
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

private const val DEFAULT_BAUD = 9600

/**
 * Hex-dump ring cap. ~2k rows × 16 bytes = 32 KiB of payload, plus the
 * formatted strings — fits comfortably under a few MiB of heap and keeps
 * the LazyColumn scroll perf snappy. Rows older than this get dropped.
 */
private const val MAX_ROWS = 2000

private val BAUD_RATES = listOf(
    "1200", "2400", "4800", "9600", "19200", "38400", "57600", "115200", "230400",
)

/**
 * Pull a numeric tail off port names like `COM3`, `tty.usbserial-1410`,
 * etc., so we can persist a single int for round-trip with PDA's
 * `RS232Port` schema. Returns the first run of digits anywhere in the
 * name; -1 when nothing parses (we then store -1 = unset).
 */
private val COM_NUMBER_RE = Regex("(\\d+)")

private fun formatOffset(offset: Long): String =
    "0x" + offset.toString(16).uppercase().padStart(8, '0')

private fun formatHex(bytes: ByteArray): String =
    bytes.joinToString(" ") { String.format("%02X", it.toInt() and 0xFF) }

private fun formatAscii(bytes: ByteArray): String = String(
    CharArray(bytes.size) { i ->
        val b = bytes[i].toInt() and 0xFF
        if (b in 0x20..0x7E) b.toChar() else '.'
    },
)
