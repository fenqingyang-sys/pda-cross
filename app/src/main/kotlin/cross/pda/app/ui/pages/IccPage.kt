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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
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
import cross.pda.app.ui.components.PdaPill
import cross.pda.app.ui.components.PdaPillKind
import cross.pda.app.ui.components.PdaToolbar
import cross.pda.app.ui.dialogs.IccLogInfoDialog
import cross.pda.app.ui.dialogs.IccLogInfoState
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts
import cross.pda.storage.IccLogInfoDao
import cross.pda.storage.IccPageParam

/**
 * Icc tab — V11 alignment.
 *
 * V11 strips the V10 APDU exchange surface (Command / In Data / SW1 SW2 /
 * Out Data / Reset / Close / Execute / Load Reader) down to a single
 * `commPort` selector plus a `Setup` button that opens the
 * [IccLogInfoDialog] (CRUD over `t_iccloginfo`).
 *
 * Persistence (page=8 in `t_paramitem`) still mirrors the legacy layout —
 * only the [IccPageParam.Key.COMM_PORT] field is currently surfaced;
 * `SLOT` / `ENABLE_PBOC` / `AUTO_GET_RESPONSE` keep their persisted
 * values untouched so a user that bounces between V10 and V11 builds
 * doesn't lose state.
 */
@Composable
fun IccPage(services: AppServices, onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()

    // Active profile — Icc state in t_paramitem (page=8) is keyed by paramId.
    val profileId = remember { services.activeProfileId() }

    var port by remember { mutableStateOf("-1") }
    var setupOpen by remember { mutableStateOf(false) }

    fun persistSingle(name: String, value: String) {
        profileId?.let { pid ->
            runCatching { services.iccPageParamDao.setSingle(pid, name, value) }
                .onFailure { onLog(LogLevel.WARN, "Icc persist $name failed: ${it.message}") }
        }
    }

    LaunchedEffect(profileId) {
        profileId?.let { pid ->
            runCatching { services.iccPageParamDao.load(pid) }
                .onSuccess { snap -> port = snap.commPort }
                .onFailure {
                    onLog(LogLevel.WARN, "Icc load page state failed: ${it.message}")
                }
        }
    }

    val iccLogDao = remember(services.database) { IccLogInfoDao(services.database) }

    Column(Modifier.fillMaxSize().background(c.surface)) {
        PdaToolbar(
            title = "Smart Card · ICC",
            sub = "Pos Development Assistant — Icc tab (V11)",
            trailing = {
                if (port.isNotBlank() && port != "-1") {
                    PdaPill("$port · 115200 8N1", kind = PdaPillKind.Green, showDot = true)
                } else {
                    PdaPill("Port not set", kind = PdaPillKind.Amber, showDot = true)
                }
            },
        )

        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // CommPort selector + Setup trigger ──────────────────────────────
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IccLabel("Port:", minWidth = 0.dp)
                Box(Modifier.width(220.dp)) {
                    PortDropdown(
                        value = port,
                        onChange = {
                            port = it
                            persistSingle(IccPageParam.Key.COMM_PORT, it)
                        },
                    )
                }
                Spacer(Modifier.weight(1f))
                PdaBtn(
                    label = "Setup",
                    onClick = { setupOpen = true },
                    leadingIcon = { Icon(Icons.Outlined.Settings, null, Modifier.size(12.dp)) },
                )
            }

            // Footer status — t_paramitem persisted parameters preview
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ParamHint(
                    "t_paramitem · IccCommPort = " + if (port == "-1") "-1" else "\"$port\"",
                    dot = c.green,
                )
            }
        }
    }

    if (setupOpen) {
        // Each open builds a fresh state so a Cancel/Close discards
        // un-saved edits without leaking into the next session.
        val logState = remember(iccLogDao) { IccLogInfoState(iccLogDao).also { it.load() } }
        IccLogInfoDialog(
            state = logState,
            onClose = { setupOpen = false },
        )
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
private fun ParamHint(text: String, dot: Color? = null) {
    val c = pdaColors()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (dot != null) {
            Box(Modifier.size(6.dp).clip(RoundedCornerShape(999.dp)).background(dot))
        }
        Text(text, fontSize = 11.sp, color = c.ink3, fontFamily = pdaFonts().mono)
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
