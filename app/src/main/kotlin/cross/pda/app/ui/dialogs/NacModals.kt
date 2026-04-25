package cross.pda.app.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnSize
import cross.pda.app.ui.components.PdaBtnVariant
import cross.pda.app.ui.components.PdaModal
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts

// ─────────────────────────────────────────────────────────────────────────
// Static data (lifted from nac.jsx + nac-modals.jsx)
// ─────────────────────────────────────────────────────────────────────────

@Immutable
private data class IsoBitSpec(
    val bit: Int,
    val type: String,
    val len: String,
    val max: Int,
    val align: String,
    val pad: String,
    val name: String,
)

private val ISO_BITS = listOf(
    IsoBitSpec(0, "n", "Fixed", 4, "Auto", "", "MsgCode"),
    IsoBitSpec(2, "n", "LL", 19, "Auto", "", "Pan"),
    IsoBitSpec(3, "n", "Fixed", 6, "Auto", "", "ProcCode"),
    IsoBitSpec(4, "n", "Fixed", 12, "Auto", "", "Amount"),
    IsoBitSpec(6, "n", "Fixed", 12, "Auto", "", "ForeignAmt"),
    IsoBitSpec(10, "n", "Fixed", 8, "Auto", "", "DCCRate"),
    IsoBitSpec(11, "n", "Fixed", 6, "Auto", "", "STAN"),
    IsoBitSpec(12, "n", "Fixed", 6, "Auto", "", "LocalTime"),
    IsoBitSpec(13, "n", "Fixed", 4, "Auto", "", "LocalDate"),
    IsoBitSpec(14, "n", "Fixed", 4, "Auto", "", "ExpDate"),
    IsoBitSpec(22, "n", "Fixed", 3, "Auto", "", "EntryMode"),
    IsoBitSpec(23, "n", "Fixed", 3, "Auto", "", "PanSeqNo"),
    IsoBitSpec(24, "n", "Fixed", 3, "Auto", "", "NII"),
    IsoBitSpec(25, "n", "Fixed", 2, "Auto", "", "ConditionCode"),
    IsoBitSpec(35, "z", "LL", 37, "Auto", "", "Track 2"),
    IsoBitSpec(36, "z", "LLL", 120, "Auto", "", "Track 3"),
    IsoBitSpec(37, "a/an/ans", "Fixed", 12, "Auto", "", "SysRefNo"),
    IsoBitSpec(38, "a/an/ans", "Fixed", 6, "Auto", "", "AuthNo"),
    IsoBitSpec(39, "a/an/ans", "Fixed", 2, "Auto", "", "RspCode"),
    IsoBitSpec(41, "a/an/ans", "Fixed", 8, "Auto", "", "TermID"),
    IsoBitSpec(42, "a/an/ans", "Fixed", 15, "Auto", "", "MerID"),
    IsoBitSpec(44, "a/an/ans", "LL", 25, "Auto", "", "AddlRspData"),
    IsoBitSpec(45, "a/an/ans", "LL", 76, "Auto", "", "Track 1"),
    IsoBitSpec(48, "a/an/ans", "LLL", 999, "Auto", "", "AddReqData"),
    IsoBitSpec(49, "n", "Fixed", 3, "Auto", "", "Currency"),
    IsoBitSpec(52, "b", "Fixed", 16, "Auto", "", "PINBlock"),
    IsoBitSpec(53, "n", "Fixed", 16, "Auto", "", "SecCtrl"),
    IsoBitSpec(54, "a/an/ans", "LLL", 120, "Auto", "", "AddlAmounts"),
    IsoBitSpec(55, "b", "LLL", 999, "Auto", "", "ICCData"),
    IsoBitSpec(60, "a/an/ans", "LLL", 60, "Auto", "", "Reserved60"),
    IsoBitSpec(62, "a/an/ans", "LLL", 999, "Auto", "", "Reserved62"),
    IsoBitSpec(63, "a/an/ans", "LLL", 999, "Auto", "", "Reserved63"),
    IsoBitSpec(64, "b", "Fixed", 8, "Auto", "", "MAC"),
)

@Immutable
private data class ResponseRule(
    val msg: String,
    val proc: String,
    val bit: String = "",
    val off: String = "",
    val len: String = "",
    val crit: String = "Normal",
    val value: String = "",
    val rsp: String = "",
    val highlight: Boolean = false,
)

private val RESPONSE_RULES = listOf(
    ResponseRule("0100", "000000", rsp = "PreAuth OK"),
    ResponseRule("0100", "000000", "Bit63", "0", "7", "Normal", "TTDCCSD", "DCC PreAuth OK"),
    ResponseRule("0100", "001000", rsp = "PreAuth OK"),
    ResponseRule("0100", "002000", rsp = "DCC PreAuth OK"),
    ResponseRule("0100", "030000", rsp = "QR Sale OK"),
    ResponseRule("0100", "300000", "Bit4", value = "000000009100", rsp = "No Answer"),
    ResponseRule("0100", "300000", "Bit4", value = "000000009000", rsp = "Invalid Response"),
    ResponseRule("0100", "300000", "Bit4", value = "002345678190", rsp = "TXN DECLINED(51)"),
    ResponseRule("0100", "300000", "Bit4", value = "000000020000", rsp = "PreAuth Failed(12)"),
    ResponseRule("0100", "330000", rsp = "Bharat QR Inquiry"),
    ResponseRule("0100", "330001", rsp = "Bharat QR"),
    ResponseRule("0100", "417000", rsp = "Inquiry Rate"),
    ResponseRule("0200", "000000", rsp = "SALE OK", highlight = true),
    ResponseRule("0200", "000000", "Bit4", value = "000000001065", rsp = "No Answer"),
    ResponseRule("0200", "000000", "Bit4", value = "000000019900", rsp = "Invalid Response"),
    ResponseRule("0200", "000000", "Bit4", value = "000002000000", rsp = "TXN DECLINED(51)"),
    ResponseRule("0200", "000000", "Bit4", value = "000000019800", rsp = "Invalid Response"),
    ResponseRule("0200", "000000", "Bit63", "0", "5", "Normal", "TTDCC", "DCC Sale OK"),
    ResponseRule("0200", "000100", rsp = "QR Void Ok"),
    ResponseRule("0200", "001000", "Bit4", value = "000000025000", rsp = "Sale TAX"),
    ResponseRule("0200", "002000", rsp = "SALE OK"),
    ResponseRule("0200", "003000", rsp = "QR Verify Ok"),
    ResponseRule("0200", "020000", rsp = "Void Sale OK"),
    ResponseRule("0200", "020000", "Bit4", value = "000000120000", rsp = "INVALID TXN(12)"),
)

@Immutable
private data class RuleData(val id: Int, val name: String)

private val RULE_DATA_LIST = listOf(
    RuleData(31, "DCC Sale OK"),
    RuleData(32, "DCC Sale Advice OK"),
    RuleData(33, "DCC PreAuth OK"),
    RuleData(34, "DCC PreAuth Advice OK"),
    RuleData(35, "Transaction Inquiry"),
    RuleData(36, "(input)DCC PreAuth Complete Advice OK"),
    RuleData(37, "DCC PreAuth Cancel OK"),
    RuleData(38, "DCC Sale+Tip OK"),
    RuleData(39, "PreAuth OK"),
    RuleData(40, "DCC Sale+Tip Advice OK"),
    RuleData(41, "DCC Adjust OK"),
    RuleData(42, "DCD Sale/PreAuth Advice"),
    RuleData(43, "Settle OK"),
    RuleData(44, "Batch Upload OK"),
    RuleData(45, "Sale TAX"),
    RuleData(46, "Void Sale OK"),
    RuleData(47, "PreAuth Complete Advice"),
    RuleData(48, "Adjust OK"),
    RuleData(49, "DCC Dowload"),
    RuleData(50, "Cash OK"),
    RuleData(51, "Qsparc"),
    RuleData(52, "Echo OK"),
    RuleData(53, "QR Sale Ok"),
    RuleData(54, "QR Verify Ok"),
    RuleData(55, "QR Void Ok"),
)

@Immutable
private data class BitDataRow(
    val bit: String,
    val rule: String,
    val a: String = "",
    val b: String = "",
)

private val BIT_DATA_DCC_SALE = listOf(
    BitDataRow("Message", "Increase", "2", "1"),
    BitDataRow("Bit3", "Echo"),
    BitDataRow("Bit4", "Echo"),
    BitDataRow("Bit11", "Echo"),
    BitDataRow("Bit12", "Get Time", "hhmmss"),
    BitDataRow("Bit13", "Get Time", "MMDD"),
    BitDataRow("Bit37", "Random"),
    BitDataRow("Bit38", "Random"),
    BitDataRow("Bit39", "Fixed", "00"),
    BitDataRow("Bit41", "Echo"),
    BitDataRow("Bit53", "Echo"),
    BitDataRow("Bit63", "Fixed", "CCUSD8400000000012345828300000.0005.000"),
)

// ─────────────────────────────────────────────────────────────────────────
// Modal #1 — ISO 8583 bits configuration table (read-only first pass)
// ─────────────────────────────────────────────────────────────────────────

@Composable
fun Iso8583BitsModal(onDismiss: () -> Unit) {
    val c = pdaColors()
    PdaModal(
        onDismiss = onDismiss,
        title = "Iso8583 Bits Setting",
        sub = "UnionPay v1.0 dialect · 33 bits configured",
        icon = Icons.Outlined.GridView,
        width = 920.dp,
        headerExtra = {
            PdaBtn(
                label = "Load Param",
                onClick = {},
                size = PdaBtnSize.Small,
                leadingIcon = { Icon(Icons.Outlined.Save, null, Modifier.size(12.dp)) },
            )
        },
        footer = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Outlined.Info, null, tint = c.ink3, modifier = Modifier.size(11.dp))
                Text("Edit cells inline · ⌘S to save preset", fontSize = 11.5f.sp, color = c.ink3)
            }
            Box(Modifier.weight(1f))
            PdaBtn(label = "Cancel", onClick = onDismiss, size = PdaBtnSize.Small)
            PdaBtn(
                label = "Accept",
                onClick = onDismiss,
                size = PdaBtnSize.Small,
                variant = PdaBtnVariant.Primary,
                leadingIcon = { Icon(Icons.Outlined.Check, null, Modifier.size(12.dp)) },
            )
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            // Header rows
            BitTableHeader()
            // Body rows
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(ISO_BITS) { i, bit ->
                    BitTableRow(bit, even = i % 2 == 0)
                }
            }
        }
    }
}

@Composable
private fun BitTableHeader() {
    val c = pdaColors()
    val bg = c.surface2
    Row(
        Modifier
            .fillMaxWidth()
            .background(bg)
            .height(34.dp),
    ) {
        TableTh("Bit", Modifier.width(50.dp), alignment = Alignment.CenterStart)
        TableTh("Date Type", Modifier.width(110.dp))
        TableTh("Length Attr", Modifier.width(110.dp))
        TableTh("Max Length", Modifier.width(110.dp), alignment = Alignment.CenterEnd)
        TableTh("Alignment", Modifier.width(110.dp))
        TableTh("Padding", Modifier.width(90.dp))
        TableTh("Name (Optional)", Modifier.weight(1f))
    }
    androidx.compose.material3.HorizontalDivider(color = c.hairline, thickness = 1.dp)
}

@Composable
private fun BitTableRow(spec: IsoBitSpec, even: Boolean) {
    val c = pdaColors()
    val bg = if (even) c.surface else c.surface2
    Row(
        Modifier
            .fillMaxWidth()
            .background(bg)
            .height(28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TableTd(spec.bit.toString(), Modifier.width(50.dp), mono = true, accent = true)
        TableTd(spec.type, Modifier.width(110.dp), mono = true)
        TableTd(spec.len, Modifier.width(110.dp), mono = true)
        TableTd(spec.max.toString(), Modifier.width(110.dp), mono = true, alignment = Alignment.CenterEnd)
        TableTd(spec.align, Modifier.width(110.dp), mono = true)
        TableTd(spec.pad.ifEmpty { "—" }, Modifier.width(90.dp), mono = true, dim = spec.pad.isEmpty())
        TableTd(spec.name, Modifier.weight(1f), mono = false, bold = true)
    }
    androidx.compose.material3.HorizontalDivider(color = c.hairline2, thickness = 1.dp)
}

// ─────────────────────────────────────────────────────────────────────────
// Modal #2 — Response Rule Setting (table picker)
// ─────────────────────────────────────────────────────────────────────────

@Composable
fun SetRuleModal(
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val c = pdaColors()
    PdaModal(
        onDismiss = onDismiss,
        title = "Response Rule Setting",
        sub = "UnionPay v1.0 · ${RESPONSE_RULES.size} rules",
        width = 960.dp,
        headerExtra = {
            PdaBtn(
                label = "Add Rule",
                onClick = {},
                size = PdaBtnSize.Small,
                leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(12.dp)) },
            )
        },
        footer = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Outlined.Info, null, tint = c.ink3, modifier = Modifier.size(11.dp))
                Text("Rules match top-down · click row to select preset", fontSize = 11.5f.sp, color = c.ink3)
            }
            Box(Modifier.weight(1f))
            PdaBtn(label = "Cancel", onClick = onDismiss, size = PdaBtnSize.Small)
            PdaBtn(
                label = "Accept",
                onClick = onDismiss,
                size = PdaBtnSize.Small,
                variant = PdaBtnVariant.Primary,
                leadingIcon = { Icon(Icons.Outlined.Check, null, Modifier.size(12.dp)) },
            )
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            // Two-row header
            Row(
                Modifier.fillMaxWidth().background(c.surface2).height(34.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TableTh("Message", Modifier.width(70.dp), color = c.accentText)
                TableTh("ProCode", Modifier.width(80.dp), color = c.accentText)
                TableTh("Bit", Modifier.width(58.dp), color = c.tagTemplate)
                TableTh("Offset", Modifier.width(58.dp), color = c.tagTemplate)
                TableTh("Len", Modifier.width(46.dp), color = c.tagTemplate)
                TableTh("Criteria", Modifier.width(78.dp), color = c.tagTemplate)
                TableTh("Matched Value", Modifier.width(150.dp), color = c.tagTemplate)
                TableTh("Response Data", Modifier.weight(1f), color = c.accentText)
                Box(Modifier.width(36.dp))
            }
            androidx.compose.material3.HorizontalDivider(color = c.hairline, thickness = 1.dp)
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(RESPONSE_RULES) { i, rule ->
                    RuleRow(rule = rule, even = i % 2 == 0, onClick = { onPick(rule.rsp); onDismiss() })
                }
            }
        }
    }
}

@Composable
private fun RuleRow(rule: ResponseRule, even: Boolean, onClick: () -> Unit) {
    val c = pdaColors()
    val bg = when {
        rule.highlight -> c.accentSoft
        even -> c.surface
        else -> c.surface2
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(bg)
            .clickable { onClick() }
            .height(28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TableTd(rule.msg, Modifier.width(70.dp), mono = true)
        TableTd(rule.proc, Modifier.width(80.dp), mono = true)
        TableTd(rule.bit, Modifier.width(58.dp), mono = true)
        TableTd(rule.off, Modifier.width(58.dp), mono = true)
        TableTd(rule.len, Modifier.width(46.dp), mono = true)
        TableTd(rule.crit, Modifier.width(78.dp), mono = true)
        TableTd(rule.value, Modifier.width(150.dp), mono = true)
        TableTd(rule.rsp, Modifier.weight(1f), mono = false, bold = true, accent = true)
        Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) {
            Text("···", color = c.ink4, fontSize = 12.sp)
        }
    }
    androidx.compose.material3.HorizontalDivider(color = c.hairline2, thickness = 1.dp)
}

// ─────────────────────────────────────────────────────────────────────────
// Modal #3 — Rule Data list (pick a preset name)
// ─────────────────────────────────────────────────────────────────────────

@Composable
fun SetDataModal(
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val c = pdaColors()
    var selected by remember { mutableStateOf(31) }
    PdaModal(
        onDismiss = onDismiss,
        title = "Rule Data Setting",
        sub = "Click an entry to edit its bit-by-bit data",
        width = 620.dp,
        headerExtra = {
            PdaBtn(
                label = "New",
                onClick = {},
                size = PdaBtnSize.Small,
                leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(12.dp)) },
            )
        },
        footer = {
            Text("Click a row to highlight, double-click ··· to configure fields", fontSize = 11.5f.sp, color = c.ink3)
            Box(Modifier.weight(1f))
            PdaBtn(label = "Cancel", onClick = onDismiss, size = PdaBtnSize.Small)
            PdaBtn(
                label = "Accept",
                onClick = onDismiss,
                size = PdaBtnSize.Small,
                variant = PdaBtnVariant.Primary,
                leadingIcon = { Icon(Icons.Outlined.Check, null, Modifier.size(12.dp)) },
            )
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().background(c.surface2).height(34.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TableTh("ID", Modifier.width(70.dp), alignment = Alignment.CenterEnd)
                TableTh("Name", Modifier.weight(1f))
                Box(Modifier.width(36.dp))
            }
            androidx.compose.material3.HorizontalDivider(color = c.hairline, thickness = 1.dp)
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(RULE_DATA_LIST) { i, item ->
                    val isSelected = selected == item.id
                    val bg = when {
                        isSelected -> c.accentSoft
                        i % 2 == 0 -> c.surface
                        else -> c.surface2
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(bg)
                            .clickable { selected = item.id }
                            .height(30.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TableTd(
                            text = item.id.toString(),
                            modifier = Modifier.width(70.dp),
                            mono = true,
                            alignment = Alignment.CenterEnd,
                            accent = isSelected,
                        )
                        TableTd(
                            text = item.name,
                            modifier = Modifier.weight(1f),
                            mono = false,
                            bold = isSelected,
                            accent = isSelected,
                        )
                        Box(
                            Modifier
                                .width(36.dp)
                                .fillMaxHeight()
                                .clickable { onOpen(item.name) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("···", color = c.ink4, fontSize = 12.sp)
                        }
                    }
                    androidx.compose.material3.HorizontalDivider(color = c.hairline2, thickness = 1.dp)
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────
// Modal #4 — Bit Data Setting (per-bit rule editor)
// ─────────────────────────────────────────────────────────────────────────

@Composable
fun BitDataModal(
    onDismiss: () -> Unit,
    name: String,
) {
    val c = pdaColors()
    PdaModal(
        onDismiss = onDismiss,
        title = "Bit Data Setting",
        sub = name,
        width = 780.dp,
        headerExtra = {
            PdaBtn(
                label = "Add Bit",
                onClick = {},
                size = PdaBtnSize.Small,
                leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(12.dp)) },
            )
        },
        footer = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Outlined.Info, null, tint = c.ink3, modifier = Modifier.size(11.dp))
                Text(
                    "Echo = copy from request · Fixed = static value · Random / Increase / Get Time / Sub MAC",
                    fontSize = 11.5f.sp, color = c.ink3,
                )
            }
            Box(Modifier.weight(1f))
            PdaBtn(label = "Cancel", onClick = onDismiss, size = PdaBtnSize.Small)
            PdaBtn(
                label = "Accept",
                onClick = onDismiss,
                size = PdaBtnSize.Small,
                variant = PdaBtnVariant.Primary,
                leadingIcon = { Icon(Icons.Outlined.Check, null, Modifier.size(12.dp)) },
            )
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().background(c.surface2).height(34.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TableTh("Bit", Modifier.width(90.dp))
                TableTh("Rule", Modifier.width(120.dp))
                TableTh("Data / Parameters", Modifier.weight(1f), color = c.accentText)
            }
            androidx.compose.material3.HorizontalDivider(color = c.hairline, thickness = 1.dp)
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(BIT_DATA_DCC_SALE) { i, row ->
                    val bg = if (i % 2 == 0) c.surface else c.surface2
                    Row(
                        Modifier.fillMaxWidth().background(bg).height(30.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TableTd(row.bit, Modifier.width(90.dp), mono = true, bold = true, accent = true)
                        TableTd(row.rule, Modifier.width(120.dp))
                        TableTd(
                            text = listOf(row.a, row.b).filter { it.isNotEmpty() }.joinToString("  "),
                            modifier = Modifier.weight(1f),
                            mono = true,
                        )
                    }
                    androidx.compose.material3.HorizontalDivider(color = c.hairline2, thickness = 1.dp)
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────
// Shared table cell helpers (live in this file to avoid leaking to the
// general-purpose component package). Width/weight is set by the caller
// via [modifier] so we keep Row scope at the call site.
// ─────────────────────────────────────────────────────────────────────────

@Composable
private fun TableTh(
    label: String,
    modifier: Modifier = Modifier,
    color: Color? = null,
    alignment: Alignment = Alignment.CenterStart,
) {
    val c = pdaColors()
    Box(
        modifier
            .fillMaxHeight()
            .padding(horizontal = 10.dp),
        contentAlignment = alignment,
    ) {
        Text(
            text = label.uppercase(),
            color = color ?: c.ink2,
            fontSize = 10.5f.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (0.05f).sp,
        )
    }
}

@Composable
private fun TableTd(
    text: String,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    bold: Boolean = false,
    accent: Boolean = false,
    dim: Boolean = false,
    alignment: Alignment = Alignment.CenterStart,
) {
    val c = pdaColors()
    Box(
        modifier
            .fillMaxHeight()
            .padding(horizontal = 10.dp),
        contentAlignment = alignment,
    ) {
        Text(
            text = text,
            color = when {
                accent -> c.accentText
                dim -> c.ink4
                else -> c.ink2
            },
            fontSize = 11.5f.sp,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium,
            fontFamily = if (mono) pdaFonts().mono else pdaFonts().sans,
        )
    }
}
