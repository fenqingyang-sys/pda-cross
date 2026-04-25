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
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import cross.pda.app.ui.components.PdaTextField
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts
import cross.pda.iso8583.Alignment as IsoAlignment
import cross.pda.iso8583.LengthType

// ─────────────────────────────────────────────────────────────────────────
// Public row models — callers (NacPage / DAOs) construct these.
// Default rendering on a fresh DB is empty: hardcoded seed lists were
// removed per the user's "数据只是 ui 示例不应该写死在应用里面" feedback.
// ─────────────────────────────────────────────────────────────────────────

@Immutable
data class ResponseRule(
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

@Immutable
data class RuleData(val id: Int, val name: String)

@Immutable
data class BitDataRow(
    val bit: String,
    val rule: String,
    val a: String = "",
    val b: String = "",
)

// ─────────────────────────────────────────────────────────────────────────
// Modal #1 — ISO 8583 bits configuration table (read-only first pass)
// ─────────────────────────────────────────────────────────────────────────

@Composable
fun Iso8583BitsModal(
    onDismiss: () -> Unit,
    rows: List<FieldRow>,
    canEdit: Boolean,
    onSave: (List<FieldRow>) -> Unit,
) {
    val c = pdaColors()
    PdaModal(
        onDismiss = onDismiss,
        title = "Iso8583 Bits Setting",
        sub = "${rows.size} bits configured",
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
                // TODO: full inline editing — for now Accept persists the unchanged
                // rows so the round-trip path through Iso8583FieldDao is exercised.
                onClick = { onSave(rows) },
                size = PdaBtnSize.Small,
                variant = PdaBtnVariant.Primary,
                enabled = canEdit,
                leadingIcon = { Icon(Icons.Outlined.Check, null, Modifier.size(12.dp)) },
            )
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            BitTableHeader()
            if (rows.isEmpty()) {
                Box(
                    Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "No fields defined for the active profile.",
                        color = c.ink4, fontSize = 12.sp,
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(rows) { i, row ->
                        BitTableRow(row, even = i % 2 == 0)
                    }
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
private fun BitTableRow(row: FieldRow, even: Boolean) {
    val c = pdaColors()
    val bg = if (even) c.surface else c.surface2
    Row(
        Modifier
            .fillMaxWidth()
            .background(bg)
            .height(28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TableTd(row.bit.toString(), Modifier.width(50.dp), mono = true, accent = true)
        TableTd(row.dataType.name.lowercase(), Modifier.width(110.dp), mono = true)
        TableTd(lengthTypeLabel(row.lengthType), Modifier.width(110.dp), mono = true)
        TableTd(row.maxLength.toString(), Modifier.width(110.dp), mono = true, alignment = Alignment.CenterEnd)
        TableTd(alignmentLabel(row.alignment), Modifier.width(110.dp), mono = true)
        TableTd(row.padding.ifEmpty { "—" }, Modifier.width(90.dp), mono = true, dim = row.padding.isEmpty())
        TableTd(row.name, Modifier.weight(1f), mono = false, bold = true)
    }
    androidx.compose.material3.HorizontalDivider(color = c.hairline2, thickness = 1.dp)
}

/** Mirrors the legacy PDA labels `Fixed`/`LL`/`LLL`/`LLLL`/`LLLLL`. */
private fun lengthTypeLabel(t: LengthType): String = when (t) {
    LengthType.FIXED -> "Fixed"
    LengthType.LLVAR -> "LL"
    LengthType.LLLVAR -> "LLL"
    LengthType.LLLLVAR -> "LLLL"
    LengthType.LLLLLVAR -> "LLLLL"
}

private fun alignmentLabel(a: IsoAlignment): String = when (a) {
    IsoAlignment.AUTO -> "Auto"
    IsoAlignment.LEFT -> "Left"
    IsoAlignment.RIGHT -> "Right"
}

// ─────────────────────────────────────────────────────────────────────────
// Modal #2 — Response Rule Setting (data-driven editable table)
// ─────────────────────────────────────────────────────────────────────────

@Composable
fun SetRuleModal(
    onDismiss: () -> Unit,
    rules: List<ResponseRule>,
    availableBits: List<Int>,
    onAdd: () -> Unit,
    onUpdate: (index: Int, rule: ResponseRule) -> Unit,
    onDelete: (index: Int) -> Unit,
    onPick: (rule: ResponseRule) -> Unit,
) {
    val c = pdaColors()
    PdaModal(
        onDismiss = onDismiss,
        title = "Response Rule Setting",
        sub = "${rules.size} rules",
        width = 960.dp,
        headerExtra = {
            PdaBtn(
                label = "Add Rule",
                onClick = onAdd,
                size = PdaBtnSize.Small,
                leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(12.dp)) },
            )
        },
        footer = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Outlined.Info, null, tint = c.ink3, modifier = Modifier.size(11.dp))
                Text("Rules match top-down · click ··· to apply", fontSize = 11.5f.sp, color = c.ink3)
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
            // Header row
            Row(
                Modifier.fillMaxWidth().background(c.surface2).height(34.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TableTh("Message", Modifier.width(70.dp), color = c.accentText)
                TableTh("ProCode", Modifier.width(80.dp), color = c.accentText)
                TableTh("Bit", Modifier.width(70.dp), color = c.tagTemplate)
                TableTh("Offset", Modifier.width(58.dp), color = c.tagTemplate)
                TableTh("Len", Modifier.width(46.dp), color = c.tagTemplate)
                TableTh("Criteria", Modifier.width(78.dp), color = c.tagTemplate)
                TableTh("Matched Value", Modifier.width(150.dp), color = c.tagTemplate)
                TableTh("Response Data", Modifier.weight(1f), color = c.accentText)
                Box(Modifier.width(64.dp))
            }
            androidx.compose.material3.HorizontalDivider(color = c.hairline, thickness = 1.dp)
            if (rules.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "No rules yet — click Add Rule to create one",
                        fontSize = 12.sp,
                        color = c.ink4,
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(rules) { i, rule ->
                        EditableRuleRow(
                            rule = rule,
                            even = i % 2 == 0,
                            availableBits = availableBits,
                            onUpdate = { updated -> onUpdate(i, updated) },
                            onDelete = { onDelete(i) },
                            onPick = { onPick(rule) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditableRuleRow(
    rule: ResponseRule,
    even: Boolean,
    availableBits: List<Int>,
    onUpdate: (ResponseRule) -> Unit,
    onDelete: () -> Unit,
    onPick: () -> Unit,
) {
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
            .height(34.dp)
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EditableCell(rule.msg, Modifier.width(70.dp)) { onUpdate(rule.copy(msg = it)) }
        EditableCell(rule.proc, Modifier.width(80.dp)) { onUpdate(rule.copy(proc = it)) }
        BitDropdownCell(
            current = rule.bit,
            availableBits = availableBits,
            modifier = Modifier.width(70.dp),
            onSelect = { onUpdate(rule.copy(bit = it)) },
        )
        EditableCell(rule.off, Modifier.width(58.dp)) { onUpdate(rule.copy(off = it)) }
        EditableCell(rule.len, Modifier.width(46.dp)) { onUpdate(rule.copy(len = it)) }
        EditableCell(rule.crit, Modifier.width(78.dp)) { onUpdate(rule.copy(crit = it)) }
        EditableCell(rule.value, Modifier.width(150.dp)) { onUpdate(rule.copy(value = it)) }
        EditableCell(rule.rsp, Modifier.weight(1f)) { onUpdate(rule.copy(rsp = it)) }
        Box(
            Modifier.width(36.dp).fillMaxHeight().clickable { onPick() },
            contentAlignment = Alignment.Center,
        ) {
            Text("···", color = c.ink4, fontSize = 12.sp)
        }
        Box(
            Modifier.width(28.dp).fillMaxHeight().clickable { onDelete() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.Delete,
                contentDescription = "Delete rule",
                tint = c.ink4,
                modifier = Modifier.size(14.dp),
            )
        }
    }
    androidx.compose.material3.HorizontalDivider(color = c.hairline2, thickness = 1.dp)
}

// ─────────────────────────────────────────────────────────────────────────
// Modal #3 — Rule Data list (data-driven editable name list)
// ─────────────────────────────────────────────────────────────────────────

@Composable
fun SetDataModal(
    onDismiss: () -> Unit,
    rules: List<RuleData>,
    onNew: () -> Unit,
    onSelect: (id: Int) -> Unit,
    onOpen: (id: Int) -> Unit,
    onDelete: (id: Int) -> Unit,
    onRename: (id: Int, newName: String) -> Unit,
) {
    val c = pdaColors()
    var selected by remember { mutableStateOf<Int?>(null) }
    PdaModal(
        onDismiss = onDismiss,
        title = "Rule Data Setting",
        sub = "${rules.size} entries",
        width = 620.dp,
        headerExtra = {
            PdaBtn(
                label = "New",
                onClick = onNew,
                size = PdaBtnSize.Small,
                leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(12.dp)) },
            )
        },
        footer = {
            Text("Click a row to highlight, ··· to configure fields", fontSize = 11.5f.sp, color = c.ink3)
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
                Box(Modifier.width(24.dp))
                Box(Modifier.width(36.dp))
            }
            androidx.compose.material3.HorizontalDivider(color = c.hairline, thickness = 1.dp)
            if (rules.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "No entries yet — click New to create one",
                        fontSize = 12.sp,
                        color = c.ink4,
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(rules) { i, item ->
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
                                .height(30.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .width(70.dp)
                                    .fillMaxHeight()
                                    .clickable {
                                        selected = item.id
                                        onSelect(item.id)
                                    }
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                Text(
                                    text = item.id.toString(),
                                    color = if (isSelected) c.accentText else c.ink2,
                                    fontSize = 11.5f.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = pdaFonts().mono,
                                )
                            }
                            EditableCell(
                                value = item.name,
                                modifier = Modifier.weight(1f),
                                mono = false,
                            ) { newName -> onRename(item.id, newName) }
                            Box(
                                Modifier
                                    .width(24.dp)
                                    .fillMaxHeight()
                                    .clickable { onDelete(item.id) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Outlined.Delete,
                                    contentDescription = "Delete entry",
                                    tint = c.ink4,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Box(
                                Modifier
                                    .width(36.dp)
                                    .fillMaxHeight()
                                    .clickable { onOpen(item.id) },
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
}

// ─────────────────────────────────────────────────────────────────────────
// Modal #4 — Bit Data Setting (data-driven per-bit rule editor)
// ─────────────────────────────────────────────────────────────────────────

@Composable
fun BitDataModal(
    onDismiss: () -> Unit,
    name: String,
    rows: List<BitDataRow>,
    availableBits: List<Int>,
    onAdd: () -> Unit,
    onUpdate: (index: Int, row: BitDataRow) -> Unit,
    onDelete: (index: Int) -> Unit,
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
                onClick = onAdd,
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
                TableTh("Bit", Modifier.width(110.dp))
                TableTh("Rule", Modifier.width(140.dp))
                TableTh("Data / Parameters", Modifier.weight(1f), color = c.accentText)
                Box(Modifier.width(24.dp))
            }
            androidx.compose.material3.HorizontalDivider(color = c.hairline, thickness = 1.dp)
            if (rows.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "No bits configured — click Add Bit to start",
                        fontSize = 12.sp,
                        color = c.ink4,
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(rows) { i, row ->
                        val bg = if (i % 2 == 0) c.surface else c.surface2
                        Row(
                            Modifier.fillMaxWidth().background(bg).height(34.dp).padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BitDropdownCell(
                                current = row.bit,
                                availableBits = availableBits,
                                modifier = Modifier.width(110.dp),
                                onSelect = { onUpdate(i, row.copy(bit = it)) },
                                allowMessage = true,
                            )
                            EditableCell(row.rule, Modifier.width(140.dp)) {
                                onUpdate(i, row.copy(rule = it))
                            }
                            EditableCell(row.a, Modifier.weight(1f), mono = true) {
                                onUpdate(i, row.copy(a = it))
                            }
                            Box(
                                Modifier
                                    .width(24.dp)
                                    .fillMaxHeight()
                                    .clickable { onDelete(i) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Outlined.Delete,
                                    contentDescription = "Delete row",
                                    tint = c.ink4,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        androidx.compose.material3.HorizontalDivider(color = c.hairline2, thickness = 1.dp)
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────
// Inline editor cells — small wrappers around PdaTextField / DropdownMenu.
// ─────────────────────────────────────────────────────────────────────────

@Composable
private fun EditableCell(
    value: String,
    modifier: Modifier = Modifier,
    mono: Boolean = true,
    onChange: (String) -> Unit,
) {
    Box(
        modifier
            .fillMaxHeight()
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        PdaTextField(
            value = value,
            onValueChange = onChange,
            mono = mono,
            height = 26.dp,
        )
    }
}

@Composable
private fun BitDropdownCell(
    current: String,
    availableBits: List<Int>,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit,
    allowMessage: Boolean = false,
) {
    val c = pdaColors()
    var expanded by remember { mutableStateOf(false) }
    val displayText = current.ifEmpty { "(none)" }
    Box(
        modifier
            .fillMaxHeight()
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(26.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(c.surface)
                .border(1.dp, c.hairlineStrong, RoundedCornerShape(6.dp))
                .clickable { expanded = true }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = displayText,
                color = if (current.isEmpty()) c.ink4 else c.ink,
                fontSize = 11.5f.sp,
                fontFamily = pdaFonts().mono,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            Icon(
                Icons.Outlined.ArrowDropDown,
                contentDescription = null,
                tint = c.ink3,
                modifier = Modifier.size(14.dp),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text("(none)") },
                onClick = {
                    onSelect("")
                    expanded = false
                },
            )
            if (allowMessage) {
                DropdownMenuItem(
                    text = { Text("Message") },
                    onClick = {
                        onSelect("Message")
                        expanded = false
                    },
                )
            }
            availableBits.forEach { bit ->
                val label = "Bit$bit"
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        onSelect(label)
                        expanded = false
                    },
                )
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
