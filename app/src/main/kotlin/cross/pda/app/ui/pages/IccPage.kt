package cross.pda.app.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.AppServices
import cross.pda.app.logs.LogLevel
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnSize
import cross.pda.app.ui.components.PdaBtnVariant
import cross.pda.app.ui.components.PdaCheckbox
import cross.pda.app.ui.components.PdaPill
import cross.pda.app.ui.components.PdaPillKind
import cross.pda.app.ui.components.PdaTextArea
import cross.pda.app.ui.components.PdaTextField
import cross.pda.app.ui.components.PdaToolbar
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts
import cross.pda.storage.IccPageParam
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Icc tab — 按老 PDA `Dialog 151` 重构。
 *
 *  Layout (top to bottom):
 *   1. `Command:` edit | template combo | ☑ PBOC | ··· | `Le:` edit
 *   2. `In Data:` multi-line text area
 *   3. `SW1 SW2:` edit | `Out Length:` edit | ☑ Auto get response | `Setup` | `Load Reader`
 *   4. `Out Data:` multi-line response / log area
 *   5. `Reset` | `Close` | `Execute` | ··· | `Port:` combo | `Reader:` edit
 *
 * Business logic (catalogue from `t_iccinfo`, PdaHelper frame, SW1SW2 dictionary,
 * simulators) lives in [IccPageState] so this file stays presentational. The
 * APDU frame builder mirrors `IccIsoCommand @ PDA.exe 0x0043c550`; see
 * `tmp/PDA_V10_outputs/reports/22_icc_tab_function_reverse.md`.
 */
@Composable
fun IccPage(services: AppServices, onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()

    // Active profile — Icc state in t_paramitem (page=8) is keyed by paramId.
    // Mirrors the NacPage hydration pattern so a profile import / switch
    // re-hydrates the user-visible chips/fields.
    val profileId = remember { services.activeProfileId() }

    var pboc by remember { mutableStateOf(true) }
    var autoGet by remember { mutableStateOf(true) }
    var command by remember { mutableStateOf("8054") }
    var le by remember { mutableStateOf("00") }
    var inData by remember { mutableStateOf("") }
    var sw by remember { mutableStateOf("") }
    var outLen by remember { mutableStateOf("") }
    var outData by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("-1") }
    var reader by remember { mutableStateOf("00") }
    var setupOpen by remember { mutableStateOf(false) }

    // Single-key persistence helper. Called from each chip / TextField
    // onChange so a single edit writes only one row. Failures degrade to
    // a WARN log so a transient DB hiccup doesn't drop the in-memory
    // state — the next save overwrites whatever stale row remains.
    fun persistSingle(name: String, value: String) {
        profileId?.let { pid ->
            runCatching { services.iccPageParamDao.setSingle(pid, name, value) }
                .onFailure { onLog(LogLevel.WARN, "Icc persist $name failed: ${it.message}") }
        }
    }

    // On profile change, pull the persisted snapshot for that paramId
    // from t_paramitem (page=8) and inject it into the UI state. New
    // profiles (no rows yet) get the Snapshot defaults so the initial
    // chip layout matches the previous hard-coded baseline.
    LaunchedEffect(profileId) {
        profileId?.let { pid ->
            runCatching { services.iccPageParamDao.load(pid) }
                .onSuccess { snap ->
                    port = snap.commPort
                    reader = "%02X".format(snap.slot and 0xFF)
                    pboc = snap.enablePboc
                    autoGet = snap.autoGetResponse
                }
                .onFailure {
                    onLog(LogLevel.WARN, "Icc load page state failed: ${it.message}")
                }
        }
    }

    val type = if (pboc) IccPageState.CatalogueType.Pboc else IccPageState.CatalogueType.Emv
    val filteredCommands = remember(pboc) { IccPageState.commandsFor(type) }
    val slotInt = (reader.ifBlank { "0" }.toIntOrNull(16) ?: 0) and 0xFF
    val isPicc = slotInt == IccPageState.PICC_SLOT

    fun appendLog(label: String, log: String) {
        val now = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        val header = "─── $label @ $now ───"
        outData = if (outData.isBlank()) "$header\n$log" else "$outData\n\n$header\n$log"
    }

    Column(Modifier.fillMaxSize().background(c.surface)) {
        PdaToolbar(
            title = "Smart Card · APDU",
            sub = "Pos Development Assistant — Icc tab",
            trailing = {
                if (port.isNotBlank() && port != "-1") {
                    PdaPill("$port · 115200 8N1", kind = PdaPillKind.Green, showDot = true)
                } else {
                    PdaPill("Port not set", kind = PdaPillKind.Amber, showDot = true)
                }
                PdaPill(
                    if (isPicc) "PICC" else "Slot ${reader.padStart(2, '0').uppercase()}",
                    kind = if (isPicc) PdaPillKind.Blue else PdaPillKind.Violet,
                )
                PdaPill(if (pboc) "PBOC" else "EMV", kind = if (pboc) PdaPillKind.Violet else PdaPillKind.Default)
            },
        )

        // ─── Form (5 rows mirroring DIALOG 151) ────────────────────────────
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Row 1 — Command / template combo / PBOC / Le ────────────────────
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IccLabel("Command:", minWidth = 56.dp)
                Box(Modifier.width(96.dp)) {
                    PdaTextField(value = command, onValueChange = { command = it.uppercase() }, mono = true)
                }
                Box(Modifier.weight(1f).widthIn(max = 360.dp)) {
                    CommandDropdown(
                        current = command,
                        type = type,
                        items = filteredCommands,
                        onPick = { picked -> command = picked.command },
                    )
                }
                IccCheckRow(
                    label = "PBOC",
                    checked = pboc,
                    onCheckedChange = {
                        pboc = it
                        persistSingle(IccPageParam.Key.ENABLE_PBOC, if (it) "1" else "0")
                    },
                )
                Spacer(Modifier.weight(1f))
                IccLabel("Le:", minWidth = 0.dp)
                Box(Modifier.width(48.dp)) {
                    PdaTextField(value = le, onValueChange = { le = it.uppercase() }, mono = true)
                }
            }

            // Row 2 — In Data ─────────────────────────────────────────────────
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                IccLabel("In Data:", minWidth = 0.dp)
                PdaTextArea(
                    value = inData,
                    onValueChange = { inData = it.uppercase() },
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    code = true,
                    placeholder = "Please input in data of ICC command (Lc is generated automatically)",
                )
            }

            // Row 3 — SW / OutLen / AutoGet / Setup / Load Reader ────────────
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IccLabel("SW1 SW2:", minWidth = 56.dp)
                Box(Modifier.width(84.dp)) {
                    PdaTextField(value = sw, onValueChange = {}, mono = true, readOnly = true)
                }
                if (sw.isNotBlank()) {
                    val kind = when {
                        sw.equals("9000", true) -> PdaPillKind.Green
                        sw.startsWith("61", true) -> PdaPillKind.Blue
                        sw.startsWith("6", true) -> PdaPillKind.Amber
                        else -> PdaPillKind.Violet
                    }
                    PdaPill(sw, kind = kind)
                }
                Spacer(Modifier.width(6.dp))
                IccLabel("Out Length:", minWidth = 0.dp)
                Box(Modifier.width(64.dp)) {
                    PdaTextField(value = outLen, onValueChange = {}, mono = true, readOnly = true)
                }
                IccCheckRow(
                    label = "Auto get response",
                    checked = autoGet,
                    onCheckedChange = {
                        autoGet = it
                        persistSingle(IccPageParam.Key.AUTO_GET_RESPONSE, if (it) "1" else "0")
                    },
                )
                Spacer(Modifier.weight(1f))
                PdaBtn(
                    label = "Setup",
                    onClick = { setupOpen = true },
                    leadingIcon = { Icon(Icons.Outlined.Settings, null, Modifier.size(12.dp)) },
                )
                PdaBtn(
                    label = "Load Reader",
                    onClick = {
                        val r = IccPageState.simulateLoadReader()
                        appendLog("Load Reader", r.log)
                        onLog(LogLevel.INFO, "Icc: Load Reader → 4 files exported")
                    },
                    leadingIcon = { Icon(Icons.Outlined.Save, null, Modifier.size(12.dp)) },
                )
            }

            // Row 4 — Out Data ────────────────────────────────────────────────
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IccLabel("Out Data:", minWidth = 0.dp)
                PdaTextArea(
                    value = outData,
                    onValueChange = { outData = it },
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                    code = true,
                    placeholder = "Response data of ICC command",
                )
            }

            // Row 5 — Actions / Port / Reader ─────────────────────────────────
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PdaBtn(
                    label = "Reset",
                    onClick = {
                        val r = IccPageState.simulateReset(reader, port, autoGet)
                        appendLog(if (r.ok) "Reset OK" else "Reset FAILED", r.log)
                        onLog(if (r.ok) LogLevel.INFO else LogLevel.ERROR, "Icc Reset: ${r.atrHex.take(40)}")
                    },
                    leadingIcon = { Icon(Icons.Outlined.Refresh, null, Modifier.size(12.dp)) },
                )
                PdaBtn(
                    label = "Close",
                    onClick = {
                        val r = IccPageState.simulateClose(reader)
                        appendLog("Close", r.log)
                        onLog(LogLevel.INFO, "Icc Close slot=${reader.padStart(2, '0')}")
                    },
                    leadingIcon = { Icon(Icons.Outlined.PowerSettingsNew, null, Modifier.size(12.dp)) },
                )
                PdaBtn(
                    label = "Execute",
                    onClick = {
                        val r = IccPageState.simulateExecute(command, le, inData, reader, autoGet)
                        if (r.ok) {
                            sw = r.sw
                            outLen = r.outLen.toString()
                        }
                        appendLog(if (r.ok) "Execute OK · SW=${r.sw}" else "Execute FAILED", r.log)
                        onLog(
                            if (r.ok) LogLevel.INFO else LogLevel.ERROR,
                            "Icc Execute $command Le=$le → SW=${r.sw}",
                        )
                    },
                    variant = PdaBtnVariant.Primary,
                    leadingIcon = { Icon(Icons.Outlined.Send, null, Modifier.size(12.dp)) },
                )
                Spacer(Modifier.weight(1f))
                IccLabel("Port:", minWidth = 0.dp)
                Box(Modifier.width(200.dp)) {
                    PortDropdown(
                        value = port,
                        onChange = {
                            port = it
                            persistSingle(IccPageParam.Key.COMM_PORT, it)
                        },
                    )
                }
                Spacer(Modifier.width(6.dp))
                IccLabel("Reader:", minWidth = 0.dp)
                Box(Modifier.width(56.dp)) {
                    PdaTextField(
                        value = reader,
                        onValueChange = {
                            val next = it.uppercase().take(2)
                            reader = next
                            // Slot is stored as an int; persist the parsed
                            // hex value (default 0 on blank/invalid input).
                            val slot = next.ifBlank { "0" }.toIntOrNull(16) ?: 0
                            persistSingle(IccPageParam.Key.SLOT, (slot and 0xFF).toString())
                        },
                        mono = true,
                    )
                }
            }

            // Footer status — t_paramitem persisted parameters preview
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ParamHint("t_paramitem · IccCommPort = " + if (port == "-1") "-1" else "\"$port\"", dot = c.green)
                ParamHint("IccSlot = 0x" + "%02X".format(slotInt))
                ParamHint("IccEnablePBOC = " + if (pboc) 1 else 0)
                ParamHint("IccAutoGetResponse = " + if (autoGet) 1 else 0)
                ParamHint("${filteredCommands.size} commands · type=${type.raw}")
            }
        }
    }

    if (setupOpen) {
        IccSetupModal(onClose = { setupOpen = false })
    }
}

// ─── Layout helpers ─────────────────────────────────────────────────────────

@Composable
private fun IccLabel(text: String, minWidth: androidx.compose.ui.unit.Dp) {
    val c = pdaColors()
    Text(
        text = text,
        modifier = if (minWidth > 0.dp) Modifier.defaultMinSize(minWidth = minWidth) else Modifier,
        fontSize = 11.5f.sp,
        color = c.ink3,
        fontWeight = FontWeight.Medium,
    )
}

@Composable
private fun IccCheckRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val c = pdaColors()
    Row(
        Modifier
            .clip(RoundedCornerShape(5.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PdaCheckbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(label, fontSize = 12.sp, color = c.ink2)
    }
}

@Composable
private fun ParamHint(text: String, dot: Color? = null) {
    val c = pdaColors()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (dot != null) {
            Box(Modifier.size(6.dp).clip(RoundedCornerShape(999.dp)).background(dot))
        }
        Text(text, fontSize = 11.sp, color = c.ink3, fontFamily = pdaFonts().mono)
    }
}

// ─── Command dropdown (combobox showing t_iccinfo entries) ─────────────────

@Composable
private fun CommandDropdown(
    current: String,
    type: IccPageState.CatalogueType,
    items: List<IccPageState.IccCommand>,
    onPick: (IccPageState.IccCommand) -> Unit,
) {
    val c = pdaColors()
    var expanded by remember { mutableStateOf(false) }
    // Reverse-lookup the current Command edit value against the catalogue. If
    // the user typed a custom command (or the input is empty), fall back to
    // the placeholder label.
    val selected = remember(current, type) { IccPageState.lookupCommand(current, type) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(c.surface)
                .border(1.dp, c.hairlineStrong, RoundedCornerShape(6.dp))
                .clickable { expanded = !expanded }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = selected?.label ?: "— select template —",
                fontSize = 12.sp,
                color = if (selected != null) c.ink else c.ink3,
                fontFamily = if (selected != null) pdaFonts().mono else pdaFonts().sans,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            Icon(Icons.Filled.ArrowDropDown, null, tint = c.ink3, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(c.surface),
        ) {
            items.forEach { cmd ->
                DropdownMenuItem(
                    text = {
                        Text(
                            cmd.label,
                            fontSize = 12.sp,
                            fontFamily = pdaFonts().mono,
                            color = c.ink2,
                        )
                    },
                    onClick = {
                        onPick(cmd)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun PortDropdown(value: String, onChange: (String) -> Unit) {
    val c = pdaColors()
    var expanded by remember { mutableStateOf(false) }
    val options = listOf(
        "-1" to "— none —",
        "COM1" to "COM1",
        "COM2" to "COM2",
        "COM3" to "COM3",
        "COM4" to "COM4",
        "USB" to "USB (P_USB_DEV)",
        "/dev/tty.usbserial" to "/dev/tty.usbserial",
    )
    val displayLabel = options.firstOrNull { it.first == value }?.second ?: value
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(c.surface)
                .border(1.dp, c.hairlineStrong, RoundedCornerShape(6.dp))
                .clickable { expanded = !expanded }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = displayLabel,
                fontSize = 12.sp,
                color = if (value == "-1") c.ink3 else c.ink,
                fontFamily = pdaFonts().mono,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Filled.ArrowDropDown, null, tint = c.ink3, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (raw, lbl) ->
                DropdownMenuItem(
                    text = { Text(lbl, fontSize = 12.sp, fontFamily = pdaFonts().mono) },
                    onClick = {
                        onChange(raw)
                        expanded = false
                    },
                )
            }
        }
    }
}

// ─── Setup modal — t_iccloginfo / t_iccstatus 占位 ──────────────────────────

@Composable
private fun IccSetupModal(onClose: () -> Unit) {
    val c = pdaColors()
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xB3141624))
            .clickable(onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth(0.7f)
                .clip(RoundedCornerShape(10.dp))
                .background(c.surface)
                .border(1.dp, c.hairline, RoundedCornerShape(10.dp))
                .clickable(enabled = false) {},
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Setup ICC status Information",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.ink,
                    modifier = Modifier.weight(1f),
                )
                PdaBtn(label = "Close", onClick = onClose, size = PdaBtnSize.Small)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
            val scroll = rememberScrollState()
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(360.dp)
                    .verticalScroll(scroll)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SetupSection(
                    title = "t_iccloginfo · log parser patterns",
                    rows = listOf(
                        "IccIsoCommand(0)<-" to "tx · command send to icc",
                        "IccIsoCommand(0)->" to "rx · response of icc",
                        "IccIsoCommand(ff)<-" to "tx · PICC tx",
                        "IccIsoCommand(ff)->" to "rx · PICC rx",
                        "APDU SEND:" to "tx",
                        "APDU RESP:" to "rx",
                        "IccInit" to "reset · icc reset",
                        "IccClose" to "close · icc close",
                    ),
                )
                SetupSection(
                    title = "t_iccstatus · SW1 SW2 dictionary (subset)",
                    rows = listOf(
                        "9000" to "Process completed (success)",
                        "6700" to "Wrong length",
                        "6982" to "Security status not satisfied",
                        "6983" to "Authentication method blocked",
                        "6985" to "Conditions of use not satisfied",
                        "6A82" to "File not found",
                        "6A83" to "Record not found",
                        "6A86" to "Incorrect parameters P1-P2",
                        "6D00" to "Class not supported",
                        "6E00" to "Instruction code not supported",
                        "61xx" to "(wildcard) more bytes available",
                        "6Cxx" to "(wildcard) wrong Le, exact length=xx",
                        "63Cx" to "(wildcard) auth failed, counter=x",
                    ),
                )
            }
        }
    }
}

@Composable
private fun SetupSection(title: String, rows: List<Pair<String, String>>) {
    val c = pdaColors()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            title,
            fontSize = 11.sp,
            color = c.ink3,
            fontWeight = FontWeight.SemiBold,
        )
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .border(1.dp, c.hairline, RoundedCornerShape(6.dp)),
        ) {
            rows.forEachIndexed { i, (k, v) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (i % 2 == 0) c.surface else c.surface2)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        k,
                        fontSize = 11.5f.sp,
                        fontFamily = pdaFonts().mono,
                        color = c.ink,
                        modifier = Modifier.width(180.dp),
                    )
                    Text(v, fontSize = 11.5f.sp, color = c.ink3, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
