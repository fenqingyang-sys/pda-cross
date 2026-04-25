package cross.pda.app.ui.dialogs

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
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
import androidx.compose.ui.draw.shadow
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
import cross.pda.iso8583.DataType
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
    onAdd: () -> Unit,
    onUpdate: (index: Int, row: FieldRow) -> Unit,
    onDelete: (index: Int) -> Unit,
    onLoadDefault: () -> Unit,
    onLoadBasic: (variant: String) -> Unit,
    onSave: (List<FieldRow>) -> Unit,
) {
    val c = pdaColors()
    // Right-click confirmation flows — match the original Windows PDA's
    // context menu Add/Delete/Reset behaviour (reports/17 §6, §9). Hoisted
    // here so each menu item just flips the flag and the corresponding
    // ConfirmModal renders on top.
    var askDeleteFor by remember { mutableStateOf<Int?>(null) }
    var askLoadDefault by remember { mutableStateOf(false) }
    var askLoadBasic by remember { mutableStateOf<String?>(null) } // "CUP" | "EDC" | null
    PdaModal(
        // TODO: cancel-without-save confirm — reports/17 §9
        onDismiss = onDismiss,
        title = "Iso8583 Bits Setting",
        sub = "${rows.size} bits configured",
        icon = Icons.Outlined.GridView,
        width = 920.dp,
        headerExtra = {
            PdaBtn(
                label = "Add Bit",
                onClick = onAdd,
                size = PdaBtnSize.Small,
                leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(12.dp)) },
            )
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
                Text("Edit cells inline · right-click for menu · ⌘S to save preset", fontSize = 11.5f.sp, color = c.ink3)
            }
            Box(Modifier.weight(1f))
            PdaBtn(label = "Cancel", onClick = onDismiss, size = PdaBtnSize.Small)
            PdaBtn(
                label = "Accept",
                // The caller passes a live list; row mutations propagate through
                // onAdd/onUpdate/onDelete so [rows] already reflects the user's edits.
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
                // Empty state still exposes the right-click menu so the user
                // can `New` / `Load Default` into a fresh table. `Delete` is
                // omitted — there is no row to delete.
                ContextMenuArea(
                    items = {
                        listOf(
                            ContextMenuItem("New") { onAdd() },
                            ContextMenuItem("Load Default") { askLoadDefault = true },
                            ContextMenuItem("Load Basic — CUP") { askLoadBasic = "CUP" },
                            ContextMenuItem("Load Basic — EDC") { askLoadBasic = "EDC" },
                        )
                    },
                ) {
                    Box(
                        Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "No fields defined for the active profile.",
                            color = c.ink4, fontSize = 12.sp,
                        )
                    }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(rows) { i, row ->
                        ContextMenuArea(
                            items = {
                                listOf(
                                    ContextMenuItem("New") { onAdd() },
                                    ContextMenuItem("Delete") { askDeleteFor = i },
                                    ContextMenuItem("Load Default") { askLoadDefault = true },
                                    ContextMenuItem("Load Basic — CUP") { askLoadBasic = "CUP" },
                                    ContextMenuItem("Load Basic — EDC") { askLoadBasic = "EDC" },
                                )
                            },
                        ) {
                            BitTableRow(
                                row = row,
                                even = i % 2 == 0,
                                onUpdate = { updated -> onUpdate(i, updated) },
                                onDelete = { onDelete(i) },
                            )
                        }
                    }
                }
            }
        }
    }
    // Stack confirm modals on top of the main shell. Each is a thin
    // Yes/No wrapper around PdaModal — see [ConfirmModal] below.
    askDeleteFor?.let { idx ->
        ConfirmModal(
            title = "Delete Bit",
            message = "Are you sure to delete current row ?",
            onConfirm = {
                onDelete(idx)
                askDeleteFor = null
            },
            onDismiss = { askDeleteFor = null },
        )
    }
    if (askLoadDefault) {
        ConfirmModal(
            title = "Load Default",
            message = "Are you sure to load default setting ?",
            onConfirm = {
                onLoadDefault()
                askLoadDefault = false
            },
            onDismiss = { askLoadDefault = false },
        )
    }
    askLoadBasic?.let { variant ->
        ConfirmModal(
            title = "Load Basic — $variant",
            message = "Are you sure to load $variant default setting ?",
            onConfirm = {
                onLoadBasic(variant)
                askLoadBasic = null
            },
            onDismiss = { askLoadBasic = null },
        )
    }
}

/**
 * Small Yes/No confirmation modal modelled on [PdaModal].
 *
 * Used for the right-click flows in [Iso8583BitsModal] (Delete row, Load
 * Default, Load Basic — CUP/EDC) so the prompts mirror the original
 * Windows PDA's verbatim strings (reports/17 §9). ESC / scrim click
 * routes through [onDismiss] like every other PdaModal.
 */
@Composable
fun ConfirmModal(
    title: String,
    message: String,
    confirmLabel: String = "Yes",
    cancelLabel: String = "No",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    PdaModal(
        onDismiss = onDismiss,
        title = title,
        width = 360.dp,
        footer = {
            Box(Modifier.weight(1f))
            PdaBtn(label = cancelLabel, onClick = onDismiss, size = PdaBtnSize.Small)
            PdaBtn(
                label = confirmLabel,
                onClick = onConfirm,
                size = PdaBtnSize.Small,
                variant = PdaBtnVariant.Primary,
            )
        },
    ) {
        Box(Modifier.padding(18.dp)) {
            Text(message, fontSize = 12.sp, color = pdaColors().ink2)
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
        // Trailing slot for the per-row delete affordance.
        Box(Modifier.width(28.dp))
    }
    androidx.compose.material3.HorizontalDivider(color = c.hairline, thickness = 1.dp)
}

@Composable
private fun BitTableRow(
    row: FieldRow,
    even: Boolean,
    onUpdate: (FieldRow) -> Unit,
    onDelete: () -> Unit,
) {
    val c = pdaColors()
    val bg = if (even) c.surface else c.surface2
    Row(
        Modifier
            .fillMaxWidth()
            .background(bg)
            .height(34.dp)
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Bit number — numeric textfield. We accept any text the user types
        // and only commit to the row when it parses as Int; this matches the
        // existing FieldEditorState behaviour where validation is deferred
        // until save.
        BitNumberCell(
            value = row.bit,
            modifier = Modifier.width(50.dp),
            onChange = { newBit -> onUpdate(row.copy(bit = newBit)) },
        )
        // Date Type — original PDA exposes ONLY 4 dropdown options:
        // `a/an/ans` (stored as code 1), `b` (2), `n` (3), `z` (4). The Kotlin
        // enum keeps A/AN/ANS distinct for parser nuance, but EnumMappers
        // collapses the trio into code 1 on save — so we expose just the 4
        // legacy options here to keep round-trip with BMI.dmp clean.
        EnumDropdownCell(
            current = legacyDataTypeLabel(row.dataType),
            options = LEGACY_DATATYPE_OPTIONS,
            modifier = Modifier.width(110.dp),
            onSelect = { picked -> onUpdate(row.copy(dataType = picked)) },
        )
        // Length Attr — dropdown using the existing `lengthTypeLabel` helper.
        EnumDropdownCell(
            current = lengthTypeLabel(row.lengthType),
            options = LengthType.entries.map { lengthTypeLabel(it) to it },
            modifier = Modifier.width(110.dp),
            onSelect = { picked -> onUpdate(row.copy(lengthType = picked)) },
        )
        // Max Length — numeric textfield wrapped in a TooltipArea matching the
        // legacy "Max. length count by bytes" floating tip.
        MaxLengthCell(
            value = row.maxLength,
            modifier = Modifier.width(110.dp),
            onChange = { newMax -> onUpdate(row.copy(maxLength = newMax)) },
        )
        // Alignment — dropdown with the existing `alignmentLabel` helper.
        EnumDropdownCell(
            current = alignmentLabel(row.alignment),
            options = IsoAlignment.entries.map { alignmentLabel(it) to it },
            modifier = Modifier.width(110.dp),
            onSelect = { picked -> onUpdate(row.copy(alignment = picked)) },
        )
        // Padding — short text field.
        BitTextCell(
            value = row.padding,
            modifier = Modifier.width(90.dp),
            mono = true,
            onChange = { newPad -> onUpdate(row.copy(padding = newPad)) },
        )
        // Name (Optional) — free-form text field, sans-serif.
        BitTextCell(
            value = row.name,
            modifier = Modifier.weight(1f),
            mono = false,
            onChange = { newName -> onUpdate(row.copy(name = newName)) },
        )
        // Per-row delete affordance.
        Box(
            Modifier
                .width(28.dp)
                .fillMaxHeight()
                .clickable { onDelete() },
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

/**
 * Numeric cell for the `Bit` column. Uses a buffered string so that the user
 * can clear the field while typing without us snapping back to a stale value;
 * empty / non-numeric input is rejected on commit (we keep the previous value
 * — full validation happens at save time via [Iso8583FieldProfile]).
 */
@Composable
private fun BitNumberCell(
    value: Int,
    modifier: Modifier = Modifier,
    onChange: (Int) -> Unit,
) {
    var draft by remember(value) { mutableStateOf(value.toString()) }
    Box(
        modifier
            .fillMaxHeight()
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        PdaTextField(
            value = draft,
            onValueChange = { txt ->
                draft = txt
                txt.toIntOrNull()?.let { if (it != value) onChange(it) }
            },
            mono = true,
            height = 24.dp,
        )
    }
}

/**
 * Numeric cell for `Max Length`, wrapped in a [TooltipArea] so hovering over
 * the cell surfaces the legacy "Max. length count by bytes" hint.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MaxLengthCell(
    value: Int,
    modifier: Modifier = Modifier,
    onChange: (Int) -> Unit,
) {
    val c = pdaColors()
    var draft by remember(value) { mutableStateOf(value.toString()) }
    TooltipArea(
        modifier = modifier,
        tooltip = {
            Box(
                Modifier
                    .shadow(4.dp, RoundedCornerShape(6.dp))
                    .clip(RoundedCornerShape(6.dp))
                    .background(c.surface)
                    .border(1.dp, c.hairlineStrong, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    "Max. length count by bytes",
                    fontSize = 11.sp,
                    color = c.ink2,
                )
            }
        },
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            PdaTextField(
                value = draft,
                onValueChange = { txt ->
                    draft = txt
                    txt.toIntOrNull()?.let { if (it != value) onChange(it) }
                },
                mono = true,
                height = 24.dp,
            )
        }
    }
}

/** Plain inline-editable text cell — used for Padding and Name (Optional). */
@Composable
private fun BitTextCell(
    value: String,
    modifier: Modifier = Modifier,
    mono: Boolean,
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
            height = 24.dp,
        )
    }
}

/**
 * Generic enum dropdown cell that mirrors [BitDropdownCell]'s aesthetic so
 * the inline table feels coherent across [Iso8583BitsModal] and
 * [SetRuleModal]. [options] is a list of `display label → enum value`
 * pairs; the cell renders the current label and emits the picked enum.
 */
@Composable
private fun <T> EnumDropdownCell(
    current: String,
    options: List<Pair<String, T>>,
    modifier: Modifier = Modifier,
    onSelect: (T) -> Unit,
) {
    val c = pdaColors()
    var expanded by remember { mutableStateOf(false) }
    Box(
        modifier
            .fillMaxHeight()
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(24.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(c.surface)
                .border(1.dp, c.hairlineStrong, RoundedCornerShape(6.dp))
                .clickable { expanded = true }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = current,
                color = c.ink,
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
            options.forEach { (label, value) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    },
                )
            }
        }
    }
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

/**
 * Legacy 4-option Date Type dropdown — matches the original Windows PDA's
 * `a/an/ans / b / n / z` combo. Picking `a/an/ans` always lands on
 * [DataType.ANS] (the canonical superset returned by
 * [cross.pda.storage.EnumMappers.codeToDataType] for code 1).
 *
 * Reference: `reports/17_iso8583_bits_modal_findings.md` §2.
 */
private val LEGACY_DATATYPE_OPTIONS: List<Pair<String, DataType>> = listOf(
    "a/an/ans" to DataType.ANS,
    "b" to DataType.B,
    "n" to DataType.N,
    "z" to DataType.Z,
)

private fun legacyDataTypeLabel(t: DataType): String = when (t) {
    DataType.A, DataType.AN, DataType.ANS -> "a/an/ans"
    DataType.B -> "b"
    DataType.N -> "n"
    DataType.Z -> "z"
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
