package cross.pda.app.ui.pages

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import cross.pda.app.logs.LogLevel
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnSize
import cross.pda.app.ui.components.PdaCheckChip
import cross.pda.app.ui.components.PdaPill
import cross.pda.app.ui.components.PdaPillKind
import cross.pda.app.ui.components.PdaSeg
import cross.pda.app.ui.components.PdaSegOption
import cross.pda.app.ui.components.PdaTextArea
import cross.pda.app.ui.components.PdaTextField
import cross.pda.app.ui.components.PdaToolbar
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts
import cross.pda.crypto.MacCipher

/**
 * Mac tab — `mac.jsx :: MacScreen` translated to Compose.
 *
 * Layout:
 *  * `PdaToolbar` showing the active mode/type and a Hex/ASCII view selector.
 *  * "Data:" header strip (length pill + Paste/Clear), then a tall hex
 *    `PdaTextArea` filling remaining vertical space.
 *  * Bottom 5-column param panel: Key+Type | Mode | Options | Go | IV+Result.
 *
 * Wires through [MacPageState.compute]; see the mapping helpers at the bottom
 * for how the radio labels translate into engine enums.
 */
@Composable
fun MacPage(onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()

    var dataView by remember { mutableStateOf("hex") }
    var data by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var iv by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("des") } // des | sm4 | 3des
    var mode by remember { mutableStateOf("x919") } // none | xor | x919 | cup | cbc
    var iccMac by remember { mutableStateOf(false) }
    var x952 by remember { mutableStateOf(false) }
    var bcd2asc by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var resultOk by remember { mutableStateOf(true) }

    val dataLen = data.replace(Regex("\\s+"), "").length / 2
    val keyLen = key.replace(Regex("\\s+"), "").length / 2

    val subtitle = buildString {
        append(type.uppercase())
        append(" · ")
        append(mode.uppercase())
        if (iccMac) append(" · ICC")
        if (x952) append(" · X9.52")
        if (bcd2asc) append(" · BCD→ASC")
    }

    val onCompute = {
        val r = MacPageState.computeLegacyPda(
            macMode = mapMacMode(mode),
            cipher = mapMacCipher(type),
            keyHex = key,
            ivHex = iv,
            dataHex = data,
            iccMacPadding = iccMac,
            bcd2Asc = bcd2asc,
            x952 = x952,
        )
        r.fold(
            onSuccess = { hex ->
                result = formatHex(hex)
                resultOk = true
                onLog(LogLevel.INFO, "Mac $mode/$type: $hex")
            },
            onFailure = { err ->
                result = ""
                resultOk = false
                onLog(LogLevel.ERROR, "Mac $mode/$type: ${err.message ?: err.javaClass.simpleName}")
            },
        )
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        PdaToolbar(
            title = "MAC calculation",
            sub = subtitle,
            leading = {
                PdaSeg(
                    selected = dataView,
                    options = listOf(
                        PdaSegOption.of("hex", "Hex"),
                        PdaSegOption.of("ascii", "ASCII"),
                    ),
                    onSelect = { dataView = it },
                )
            },
        )

        // ── Data header row ──────────────────────────────────────────────
        Row(
            Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Data:",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.ink2,
                modifier = Modifier.width(50.dp),
            )
            PdaPill("Length $dataLen", kind = PdaPillKind.Violet)
            Text("Hex bytes, whitespace ignored", fontSize = 11.sp, color = c.ink4)
            Box(Modifier.weight(1f))
            PdaBtn(
                label = "Clear",
                onClick = { data = "" },
                size = PdaBtnSize.Small,
                leadingIcon = {
                    Icon(
                        Icons.Outlined.Delete,
                        null,
                        tint = c.ink3,
                        modifier = Modifier.size(12.dp),
                    )
                },
            )
        }

        // ── Data textarea (fills remaining height) ───────────────────────
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = 22.dp, end = 22.dp, top = 8.dp),
        ) {
            PdaTextArea(
                value = data,
                onValueChange = { data = it },
                modifier = Modifier.fillMaxSize(),
                mono = true,
                placeholder = if (data.isBlank()) "Please input source data" else null,
            )
        }

        Spacer(Modifier.height(14.dp))

        // ── Bottom 5-column params panel ─────────────────────────────────
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(c.surface)
                .border(1.dp, c.hairline, RoundedCornerShape(10.dp)),
        ) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                // Col 1 — Key + Type
                MacParamCol(modifier = Modifier.weight(1.1f), borderRight = true) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Key", fontSize = 11.5f.sp, fontWeight = FontWeight.SemiBold, color = c.ink2)
                        Text(
                            "Length: $keyLen",
                            fontSize = 10.5f.sp,
                            color = c.ink4,
                            fontFamily = pdaFonts().mono,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    PdaTextField(value = key, onValueChange = { key = it.uppercase() }, mono = true)
                    Spacer(Modifier.height(12.dp))
                    SectionLabel("Type")
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                            RadioRow("DES", selected = type == "des") { type = "des" }
                            RadioRow("3DES", selected = type == "3des") { type = "3des" }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                            RadioRow("SM4", selected = type == "sm4") { type = "sm4" }
                        }
                    }
                }

                // Col 2 — Mode
                MacParamCol(modifier = Modifier.weight(0.9f), borderRight = true) {
                    SectionLabel("Mode")
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                            RadioRow("None", selected = mode == "none") { mode = "none" }
                            RadioRow("X9.19", selected = mode == "x919") { mode = "x919" }
                            RadioRow("CBC", selected = mode == "cbc") { mode = "cbc" }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                            RadioRow("Xor", selected = mode == "xor") { mode = "xor" }
                            RadioRow("CUP", selected = mode == "cup") { mode = "cup" }
                        }
                    }
                }

                // Col 3 — Options
                MacParamCol(modifier = Modifier.weight(0.9f), borderRight = true) {
                    SectionLabel("Options")
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        TooltipCheckChip(
                            label = "ICC Mac",
                            checked = iccMac,
                            tooltip = MacPageState.ICC_MAC_TOOLTIP,
                            onClick = { iccMac = !iccMac },
                        )
                        TooltipCheckChip(
                            label = "X9.52",
                            checked = x952,
                            tooltip = MacPageState.X952_TOOLTIP,
                            onClick = { x952 = !x952 },
                        )
                        TooltipCheckChip(
                            label = "Bcd2Asc",
                            checked = bcd2asc,
                            tooltip = MacPageState.BCD2ASC_TOOLTIP,
                            onClick = { bcd2asc = !bcd2asc },
                        )
                    }
                }

                // Col 4 — Go
                Box(
                    Modifier
                        .width(60.dp)
                        .fillMaxHeight()
                        .padding(horizontal = 8.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    GoButton(onClick = onCompute)
                }

                Box(Modifier.fillMaxHeight().width(1.dp).background(c.hairline))

                // Col 5 — IV + Result
                MacParamCol(modifier = Modifier.weight(1.2f), borderRight = false) {
                    SectionLabel("Initial Vector")
                    PdaTextField(
                        value = iv,
                        onValueChange = { iv = it.uppercase() },
                        mono = true,
                        height = 28.dp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        SectionLabelInline("Result")
                        if (result.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (resultOk) c.green else c.red),
                                )
                                Text(
                                    if (resultOk) "OK" else "ERR",
                                    fontSize = 10.5f.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (resultOk) c.green else c.red,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(c.surface2)
                            .border(1.dp, c.hairline, RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = result,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.ink,
                            fontFamily = pdaFonts().mono,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TooltipCheckChip(
    label: String,
    checked: Boolean,
    tooltip: String,
    onClick: () -> Unit,
) {
    val c = pdaColors()
    TooltipArea(
        tooltip = {
            Box(
                Modifier
                    .width(270.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(c.surface)
                    .border(1.dp, c.hairlineStrong, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                Text(
                    tooltip,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = c.ink2,
                )
            }
        },
    ) {
        PdaCheckChip(label = label, checked = checked, onClick = onClick)
    }
}

@Composable
private fun MacParamCol(
    modifier: Modifier,
    borderRight: Boolean,
    content: @Composable () -> Unit,
) {
    val c = pdaColors()
    Row(modifier.fillMaxHeight()) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            content()
        }
        if (borderRight) Box(Modifier.fillMaxHeight().width(1.dp).background(c.hairline))
    }
}

@Composable
private fun SectionLabel(text: String) {
    val c = pdaColors()
    Text(
        text.uppercase(),
        fontSize = 10.5f.sp,
        fontWeight = FontWeight.SemiBold,
        color = c.ink3,
        letterSpacing = 0.5f.sp,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}

@Composable
private fun SectionLabelInline(text: String) {
    val c = pdaColors()
    Text(
        text.uppercase(),
        fontSize = 10.5f.sp,
        fontWeight = FontWeight.SemiBold,
        color = c.ink3,
        letterSpacing = 0.5f.sp,
    )
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = pdaColors()
    Row(
        Modifier
            .clickable { onClick() }
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(13.dp)
                .clip(CircleShape)
                .background(c.surface)
                .border(1.5.dp, if (selected) c.accent else c.hairlineStrong, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(c.accent),
                )
            }
        }
        Text(label, fontSize = 12.sp, color = c.ink2)
    }
}

@Composable
private fun GoButton(onClick: () -> Unit) {
    val c = pdaColors()
    Column(
        Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(c.accent)
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Outlined.Bolt,
            null,
            tint = Color.White,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text("Go", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
    }
}

// ─── Mapping helpers ──────────────────────────────────────────────────────

private fun mapMacMode(mode: String): MacPageState.Mode = when (mode) {
    "cbc" -> MacPageState.Mode.CBC
    "x919" -> MacPageState.Mode.X9_19_RETAIL
    "cup" -> MacPageState.Mode.CUP
    "xor" -> MacPageState.Mode.XOR
    "none" -> MacPageState.Mode.FAST // closest no-IV, single-pass option
    else -> MacPageState.Mode.CBC
}

private fun mapMacCipher(type: String): MacCipher = when (type) {
    "des" -> MacCipher.DES
    "3des" -> MacCipher.TDES
    "sm4" -> MacCipher.SM4
    else -> MacCipher.TDES
}

/** Group the engine's contiguous hex output into space-separated bytes. */
private fun formatHex(hex: String): String {
    val clean = hex.replace(Regex("\\s+"), "").uppercase()
    if (clean.isEmpty()) return ""
    return clean.chunked(2).joinToString(" ")
}
