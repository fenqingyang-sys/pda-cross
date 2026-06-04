package cross.pda.app.ui.dialogs

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import cross.pda.app.ui.components.PdaSeg
import cross.pda.app.ui.components.PdaSegOption
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnSize
import cross.pda.app.ui.components.PdaBtnVariant
import cross.pda.app.ui.components.PdaModal
import cross.pda.app.ui.components.PdaPill
import cross.pda.app.ui.components.PdaPillKind
import cross.pda.app.ui.components.PdaTextField
import cross.pda.app.ui.pages.BIT_DATA_RULE_LABELS
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts
import cross.pda.iso8583.Alignment as IsoAlignment
import cross.pda.iso8583.DataType
import cross.pda.iso8583.LengthType
import cross.pda.storage.SysParam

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
                    // Bit number is unique per profile (PK in t_iso8583), so
                    // it survives Add/Delete/Sort without recreating the
                    // EditableCell state for the rows that didn't move.
                    itemsIndexed(rows, key = { _, r -> r.bit }) { i, row ->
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
    ruleDataNameById: Map<Int, String>,
    onAdd: () -> Unit,
    onUpdate: (index: Int, rule: ResponseRule) -> Unit,
    onDelete: (index: Int) -> Unit,
    onPick: (ruleIndex: Int) -> Unit,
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
                Text("Rules match top-down · click response data or ··· to apply", fontSize = 11.5f.sp, color = c.ink3)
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
                // Header & cell widths must stay in lock-step with
                // [EditableRuleRow] below — the same dp values appear there.
                // MESSAGE (~7 chars bold) and OFFSET (~6 chars) need a few
                // extra dp over the input width so the uppercase header text
                // doesn't get clipped by the 10dp horizontal padding.
                TableTh("Message", Modifier.width(82.dp), color = c.accentText)
                TableTh("ProCode", Modifier.width(80.dp), color = c.accentText)
                TableTh("Bit", Modifier.width(70.dp), color = c.tagTemplate)
                TableTh("Offset", Modifier.width(72.dp), color = c.tagTemplate)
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
                    // Stable composite key: (index, content fingerprint).
                    // ResponseRule has no DB id, so we synthesise one from the
                    // user-visible columns. Editing a contributing field will
                    // legitimately rebuild that one row, which is preferable
                    // to the previous keyless behaviour where every onAdd /
                    // upstream version-bump rebuilt the whole list and stole
                    // the focused row's caret mid-typing.
                    itemsIndexed(
                        rules,
                        key = { i, r -> "$i:${r.msg}:${r.proc}:${r.bit}:${r.crit}:${r.off}" },
                    ) { i, rule ->
                        EditableRuleRow(
                            rule = rule,
                            even = i % 2 == 0,
                            availableBits = availableBits,
                            ruleDataNameById = ruleDataNameById,
                            onUpdate = { updated -> onUpdate(i, updated) },
                            onDelete = { onDelete(i) },
                            onPick = { onPick(i) },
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
    ruleDataNameById: Map<Int, String>,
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
        EditableCell(rule.msg, Modifier.width(82.dp)) { onUpdate(rule.copy(msg = it)) }
        EditableCell(rule.proc, Modifier.width(80.dp)) { onUpdate(rule.copy(proc = it)) }
        BitDropdownCell(
            current = rule.bit,
            availableBits = availableBits,
            modifier = Modifier.width(70.dp),
            onSelect = { onUpdate(rule.copy(bit = it)) },
        )
        EditableCell(rule.off, Modifier.width(72.dp)) { onUpdate(rule.copy(off = it)) }
        EditableCell(rule.len, Modifier.width(46.dp)) { onUpdate(rule.copy(len = it)) }
        EditableCell(rule.crit, Modifier.width(78.dp)) { onUpdate(rule.copy(crit = it)) }
        EditableCell(rule.value, Modifier.width(150.dp)) { onUpdate(rule.copy(value = it)) }
        ResponseDataCell(
            rsp = rule.rsp,
            ruleDataNameById = ruleDataNameById,
            modifier = Modifier.weight(1f),
            onClick = onPick,
        )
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

// Read-only display for ResponseRule.rsp. The raw column stores either a
// numeric RuleData id ("33") or, on legacy data, free-form text. We resolve
// numeric ids to their RuleData.name; missing ids surface in red so the
// operator can spot dangling references instead of silently showing a number.
@Composable
private fun ResponseDataCell(
    rsp: String,
    ruleDataNameById: Map<Int, String>,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val c = pdaColors()
    val trimmed = rsp.trim()
    val asId = trimmed.toIntOrNull()
    val (text, color) = when {
        trimmed.isEmpty() -> "(none)" to c.ink4
        asId != null -> ruleDataNameById[asId]?.let { it to c.ink }
            ?: ("#$asId (missing)" to c.red)
        else -> trimmed to c.ink
    }
    Box(
        modifier
            .fillMaxHeight()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 11.5f.sp,
            fontFamily = pdaFonts().mono,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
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
    onCopy: (id: Int) -> Unit,
    onDelete: (id: Int) -> Unit,
    onRename: (id: Int, newName: String) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    pickerMode: Boolean = false,
    onPickEntry: ((id: Int) -> Unit)? = null,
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
                enabled = !pickerMode,
                leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(12.dp)) },
            )
        },
        footer = {
            Text(
                text = if (pickerMode) {
                    "Click a row to select, then Accept to apply to the rule"
                } else {
                    "Click a row to highlight, ··· to configure fields"
                },
                fontSize = 11.5f.sp,
                color = c.ink3,
            )
            Box(Modifier.weight(1f))
            PdaBtn(label = "Cancel", onClick = onDismiss, size = PdaBtnSize.Small)
            PdaBtn(
                label = "Accept",
                onClick = {
                    if (pickerMode) {
                        selected?.let { onPickEntry?.invoke(it) }
                    } else {
                        onDismiss()
                    }
                },
                size = PdaBtnSize.Small,
                variant = PdaBtnVariant.Primary,
                enabled = !pickerMode || selected != null,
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
                if (!pickerMode) {
                    Box(Modifier.width(24.dp))
                    Box(Modifier.width(24.dp))
                    Box(Modifier.width(36.dp))
                }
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
                LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    // RuleData has a stable DB id — use it directly so rename
                    // / reorder / delete preserve the editing row's identity.
                    itemsIndexed(rules, key = { _, r -> r.id }) { i, item ->
                        val isSelected = selected == item.id
                        val bg = when {
                            isSelected -> c.accentSoft
                            i % 2 == 0 -> c.surface
                            else -> c.surface2
                        }
                        val selectItem = {
                            selected = item.id
                            onSelect(item.id)
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(bg)
                                .then(if (pickerMode) Modifier.clickable { selectItem() } else Modifier)
                                .height(30.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .width(70.dp)
                                    .fillMaxHeight()
                                    .clickable { selectItem() }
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
                            if (pickerMode) {
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clickable { selectItem() }
                                        .padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Text(
                                        text = item.name,
                                        color = if (isSelected) c.accentText else c.ink,
                                        fontSize = 11.5f.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            } else {
                                EditableCell(
                                    value = item.name,
                                    modifier = Modifier.weight(1f),
                                    mono = false,
                                ) { newName -> onRename(item.id, newName) }
                            }
                            if (!pickerMode) {
                                Box(
                                    Modifier
                                        .width(24.dp)
                                        .fillMaxHeight()
                                        .clickable { onCopy(item.id) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Outlined.ContentCopy,
                                        contentDescription = "Copy entry",
                                        tint = c.ink4,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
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
                    "Echo = copy from request · Fixed = static value · Random / Increase / Get Time / Gen Mac",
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
                    // BitDataRow has no stable id — composite (index, bit, rule)
                    // key keeps the focused row's identity stable across
                    // unrelated upstream rebuilds. Editing the bit / rule
                    // columns intentionally invalidates that row only.
                    itemsIndexed(
                        rows,
                        key = { i, r -> "$i:${r.bit}:${r.rule}" },
                    ) { i, row ->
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
                            // Rule column mirrors the legacy PDA's 8-option
                            // combo (reports/12 + the original "Bit Data
                            // Setting" screenshot). Falling back to "Fixed"
                            // for blank/unknown values keeps the dropdown
                            // anchored on a valid selection — e.g. when a
                            // freshly-added row has not been edited yet.
                            EnumDropdownCell(
                                current = row.rule.takeIf { it in BIT_DATA_RULE_LABELS } ?: "Fixed",
                                options = BIT_DATA_RULE_LABELS.map { it to it },
                                modifier = Modifier.width(140.dp),
                                onSelect = { picked -> onUpdate(i, row.copy(rule = picked)) },
                            )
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
// Modal #5 — Select Parameter (Load Param) profile picker
// Translates `pda/project/load-param.jsx` for Compose Desktop. Rows come
// from `t_sysparam`; the modal owns the per-row `selected` (checkbox)
// state but defers New / Delete / Import / Export to caller-provided
// hooks so persistence stays in NacPage's runCatching wrappers.
// ─────────────────────────────────────────────────────────────────────────

/** UI-only row — pairs a SysParam with a transient checkbox state. */
@Immutable
private data class SelectParamRow(val id: Int, val name: String, val checked: Boolean)

internal fun shouldOpenSelectParamContextMenu(
    isSecondaryPressed: Boolean,
    isPrimaryPressed: Boolean,
    isCtrlPressed: Boolean,
): Boolean = isSecondaryPressed || (isCtrlPressed && isPrimaryPressed)

internal fun selectOnlyParamId(currentSelectedId: Int?, clickedId: Int): Int =
    if (currentSelectedId == clickedId) currentSelectedId else clickedId

@Composable
fun SelectParamModal(
    onDismiss: () -> Unit,
    profiles: List<SysParam>,
    activeId: Int?,
    onAccept: (selectedIds: List<Int>) -> Unit,
    onNew: () -> Unit,
    onDelete: (id: Int) -> Unit,
    onImport: () -> Unit,
    onExport: (id: Int) -> Unit,
) {
    val c = pdaColors()

    // Local UI state. We re-key the items list on the incoming `profiles`
    // identity so a New/Delete/Import refresh upstream causes the modal's
    // checkbox map to reset cleanly. The initial `checked` flag mirrors
    // the active profile, matching the JSX `selected: true` on row 34.
    val items = remember(profiles, activeId) {
        mutableStateListOf<SelectParamRow>().apply {
            profiles.forEach { p ->
                add(SelectParamRow(p.id, p.name, checked = p.id == activeId))
            }
        }
    }
    var highlightedId by remember(profiles, activeId) {
        mutableStateOf<Int?>(activeId ?: profiles.firstOrNull()?.id)
    }
    var query by remember { mutableStateOf("") }
    var askDeleteFor by remember { mutableStateOf<SelectParamRow?>(null) }

    val q = query.trim()
    val filtered = items.filter {
        q.isEmpty() ||
            it.id.toString().contains(q) ||
            it.name.contains(q, ignoreCase = true)
    }
    val checkedCount = items.count { it.checked }

    PdaModal(
        onDismiss = onDismiss,
        title = "Select Parameter",
        icon = Icons.Outlined.Folder,
        width = 540.dp,
        headerExtra = {
            PdaPill(
                text = "$checkedCount selected",
                kind = PdaPillKind.Violet,
            )
        },
        footer = {
            // The hint Row carries `weight(1f)` so a long string ellipsizes
            // instead of pushing Cancel/Accept past the modal's right edge.
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Outlined.Info, null, tint = c.ink3, modifier = Modifier.size(11.dp))
                Text(
                    "Right-click / Ctrl-click a row, or click ⋮, to Import .dmp · Export · New · Delete",
                    fontSize = 11.5f.sp,
                    color = c.ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PdaBtn(label = "Cancel", onClick = onDismiss, size = PdaBtnSize.Small)
            PdaBtn(
                label = "Accept",
                onClick = {
                    onAccept(items.filter { it.checked }.map { it.id })
                    onDismiss()
                },
                size = PdaBtnSize.Small,
                variant = PdaBtnVariant.Primary,
                leadingIcon = { Icon(Icons.Outlined.Check, null, Modifier.size(12.dp)) },
            )
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            // ── Filter row ──────────────────────────────────────────
            // Design (load-param.jsx L69-73): borderless input on the modal's
            // own background, padding 10/14, gap 8, height 28, font-size 12.
            // PdaTextField is intentionally NOT used here because it always
            // draws an accent border on focus — that frame is what the user
            // identified as the "extra filters" frame in the running app.
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Outlined.Search,
                    null,
                    tint = c.ink3,
                    modifier = Modifier.size(13.dp),
                )
                androidx.compose.foundation.text.BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = androidx.compose.material3.LocalTextStyle.current.copy(
                        fontFamily = pdaFonts().sans,
                        fontSize = 12.sp,
                        color = c.ink,
                    ),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(c.accent),
                    modifier = Modifier.weight(1f).height(28.dp),
                    decorationBox = { inner ->
                        Box(
                            Modifier.fillMaxSize().padding(horizontal = 4.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (query.isEmpty()) {
                                Text(
                                    "Filter by ID or name…",
                                    color = c.ink4,
                                    fontSize = 12.sp,
                                    fontFamily = pdaFonts().sans,
                                )
                            }
                            inner()
                        }
                    },
                )
                Text(
                    text = "${filtered.size} of ${items.size}",
                    fontSize = 11.sp,
                    color = c.ink4,
                )
            }
            androidx.compose.material3.HorizontalDivider(color = c.hairline2, thickness = 1.dp)
            // ── Table header ────────────────────────────────────────
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(c.surface2)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(60.dp))
                Box(Modifier.width(70.dp)) {
                    Text(
                        "ID",
                        color = c.ink2,
                        fontSize = 10.5f.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.05f.sp,
                    )
                }
                Box(Modifier.weight(1f)) {
                    Text(
                        "NAME",
                        color = c.ink2,
                        fontSize = 10.5f.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.05f.sp,
                    )
                }
            }
            androidx.compose.material3.HorizontalDivider(color = c.hairline, thickness = 1.dp)

            // ── Body ────────────────────────────────────────────────
            if (filtered.isEmpty()) {
                // Empty state still exposes a context menu so the user can
                // import or create the very first profile. `Delete` /
                // `Export` are omitted — there is no row to act upon.
                ContextMenuArea(
                    items = {
                        listOf(
                            ContextMenuItem("New") { onNew() },
                            ContextMenuItem("Import…") { onImport() },
                        )
                    },
                ) {
                    Box(
                        Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (items.isEmpty()) {
                                "No parameters yet — right-click to New / Import"
                            } else {
                                "No matches for \"$q\""
                            },
                            color = c.ink4,
                            fontSize = 12.sp,
                        )
                    }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(filtered, key = { _, row -> row.id }) { i, row ->
                        // Secondary-click handling lives in SelectParamRowView
                        // so it can open the same Material menu as the visible
                        // overflow button.
                        SelectParamRowView(
                            row = row,
                            even = i % 2 == 0,
                            highlighted = highlightedId == row.id,
                            onRowClick = { highlightedId = row.id },
                            onRowDoubleClick = {
                                onAccept(listOf(row.id))
                                onDismiss()
                            },
                            onCheckboxToggle = {
                                val selectedId = selectOnlyParamId(
                                    currentSelectedId = items.firstOrNull { it.checked }?.id,
                                    clickedId = row.id,
                                )
                                items.indices.forEach { idx ->
                                    val item = items[idx]
                                    items[idx] = item.copy(checked = item.id == selectedId)
                                }
                            },
                            onNew = { highlightedId = row.id; onNew() },
                            onDelete = { highlightedId = row.id; askDeleteFor = row },
                            onImport = { highlightedId = row.id; onImport() },
                            onExport = { highlightedId = row.id; onExport(row.id) },
                        )
                    }
                }
            }
        }
    }

    // Delete confirmation — verbatim string from the original PDA.
    askDeleteFor?.let { target ->
        ConfirmModal(
            title = "Delete Parameter",
            message = "Are you sure to delete parameter ${target.name} ?",
            onConfirm = {
                onDelete(target.id)
                askDeleteFor = null
            },
            onDismiss = { askDeleteFor = null },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun SelectParamRowView(
    row: SelectParamRow,
    even: Boolean,
    highlighted: Boolean,
    onRowClick: () -> Unit,
    onRowDoubleClick: () -> Unit,
    onCheckboxToggle: () -> Unit,
    onNew: () -> Unit,
    onDelete: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
) {
    val c = pdaColors()
    var showContextMenu by remember { mutableStateOf(false) }
    val bg = when {
        highlighted -> c.accentSoft
        even -> c.surface
        else -> c.surface2
    }
    // Outer Box is the DropdownMenu anchor — the menu appears anchored to this
    // composable so it stays near the right-clicked row.
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { event ->
                    if (shouldOpenSelectParamContextMenu(
                            isSecondaryPressed = event.buttons.isSecondaryPressed,
                            isPrimaryPressed = event.buttons.isPrimaryPressed,
                            isCtrlPressed = event.keyboardModifiers.isCtrlPressed,
                        )
                    ) {
                        onRowClick()
                        showContextMenu = true
                    }
                }
                .background(bg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // ── Checkbox cell (col 1, 60dp — matches design's 60px first column) ────
            Box(
                Modifier
                    .width(60.dp)
                    .fillMaxHeight()
                    .clickable { onCheckboxToggle() }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    Modifier
                        .size(14.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (row.checked) c.accent else Color.Transparent)
                        .border(
                            1.5f.dp,
                            if (row.checked) c.accent else c.hairlineStrong,
                            RoundedCornerShape(3.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (row.checked) {
                        Icon(
                            Icons.Outlined.Check,
                            null,
                            tint = c.accentFg,
                            modifier = Modifier.size(10.dp),
                        )
                    }
                }
            }
            // ── Row body (id + name) ─────────────────────────────────────
            // Secondary click is detected on the outer row at the Initial
            // pointer pass so macOS trackpad right-bottom click and Ctrl+click
            // both open the menu before child clickables handle primary taps.
            Row(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .combinedClickable(
                        onClick = onRowClick,
                        onDoubleClick = onRowDoubleClick,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.width(70.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = row.id.toString(),
                        color = if (highlighted) c.accentText else c.ink3,
                        fontSize = 12.sp,
                        fontFamily = pdaFonts().mono,
                        fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
                Box(
                    Modifier.weight(1f).padding(end = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = row.name,
                        color = if (highlighted || row.checked) c.accentText else c.ink2,
                        fontSize = 12.5f.sp,
                        fontWeight = if (row.checked) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
            Box(
                Modifier
                    .width(32.dp)
                    .fillMaxHeight()
                    .clickable {
                        onRowClick()
                        showContextMenu = true
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.MoreVert,
                    null,
                    tint = c.ink4,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        // ── Context menu (right-click) ───────────────────────────────────
        DropdownMenu(
            expanded = showContextMenu,
            onDismissRequest = { showContextMenu = false },
        ) {
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(14.dp)) },
                text = { Text("New", fontSize = 12.sp) },
                onClick = { showContextMenu = false; onNew() },
            )
            // Separator before Delete — matches design's `sep: true` on the Delete item
            androidx.compose.material3.HorizontalDivider(thickness = 0.5.dp)
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Outlined.Delete, null, Modifier.size(14.dp)) },
                text = { Text("Delete", fontSize = 12.sp) },
                onClick = { showContextMenu = false; onDelete() },
            )
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Outlined.Folder, null, Modifier.size(14.dp)) },
                text = { Text("Import…", fontSize = 12.sp) },
                trailingIcon = {
                    Text(".dmp", fontSize = 10.sp, color = c.ink4, fontFamily = pdaFonts().mono)
                },
                onClick = { showContextMenu = false; onImport() },
            )
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Outlined.Save, null, Modifier.size(14.dp)) },
                text = { Text("Export…", fontSize = 12.sp) },
                trailingIcon = {
                    Text(".dmp", fontSize = 10.sp, color = c.ink4, fontFamily = pdaFonts().mono)
                },
                onClick = { showContextMenu = false; onExport() },
            )
        }
    }
    androidx.compose.material3.HorizontalDivider(color = c.hairline2, thickness = 1.dp)
}

// ─────────────────────────────────────────────────────────────────────────
// Inline editor cells — small wrappers around PdaTextField / DropdownMenu.
// ─────────────────────────────────────────────────────────────────────────

/**
 * Inline-editable text cell that **defers commit** to focus-loss / Enter.
 *
 * Each keystroke only updates the local [draft]; we only fire [onChange]
 * once when the user tabs / clicks away or presses Enter. This avoids the
 * old per-keystroke DAO delete+upsert storm that was rebuilding the
 * SnapshotStateList and stealing focus mid-typing.
 *
 * The `remember(value)` keys reset [draft] / [lastCommitted] when the
 * external value changes (e.g. row reset from upstream), so the cell
 * stays in sync with the data layer.
 */
@Composable
private fun EditableCell(
    value: String,
    modifier: Modifier = Modifier,
    mono: Boolean = true,
    readOnly: Boolean = false,
    onChange: (String) -> Unit,
) {
    var draft by remember(value) { mutableStateOf(value) }
    var lastCommitted by remember(value) { mutableStateOf(value) }
    Box(
        modifier
            .fillMaxHeight()
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        PdaTextField(
            value = draft,
            onValueChange = { if (!readOnly) draft = it },
            mono = mono,
            readOnly = readOnly,
            height = 26.dp,
            modifier = Modifier
                .onFocusChanged { focusState ->
                    if (!focusState.isFocused && draft != lastCommitted) {
                        onChange(draft)
                        lastCommitted = draft
                    }
                }
                .onKeyEvent { event ->
                    if (event.key == Key.Enter && event.type == KeyEventType.KeyUp) {
                        if (draft != lastCommitted) {
                            onChange(draft)
                            lastCommitted = draft
                        }
                        true
                    } else {
                        false
                    }
                },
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
            // Headers must stay on a single line — narrow columns like
            // "MESSAGE" / "OFFSET" otherwise wrap to two rows and visually
            // collide with the row beneath. softWrap=false plus maxLines=1
            // hard-clips on overflow, which is what we want here (the column
            // is widened below where space allows).
            softWrap = false,
            maxLines = 1,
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

// ─────────────────────────────────────────────────────────────────────────
// Modal — Set PBOC/EMV Key for AC (right-click menu Set AcKey, ID 32823)
// ─────────────────────────────────────────────────────────────────────────

/**
 * Working copy of one `t_ackey` row used inside [SetAcKeyModal] so the
 * user can hold half-typed hex without violating [cross.pda.storage.AcKey]'s
 * 32-hex invariant. Saved values are validated and converted back to
 * [cross.pda.storage.AcKey] in the Save callback.
 */
data class AcKeyDraft(
    val pan: String = "",
    val type: cross.pda.storage.AcKeyType = cross.pda.storage.AcKeyType.PREFIX,
    val keyHex: String = "",
    val comment: String = "",
)

@Composable
fun SetAcKeyModal(
    profileName: String,
    initial: List<cross.pda.storage.AcKey>,
    onDismiss: () -> Unit,
    onSave: (List<cross.pda.storage.AcKey>) -> Unit,
) {
    val c = pdaColors()
    val rows = remember {
        initial.map {
            AcKeyDraft(it.pan, it.type, it.keyHex, it.comment)
        }.toMutableStateList()
    }
    PdaModal(
        onDismiss = onDismiss,
        title = "Set PBOC/EMV Key for AC - [$profileName]",
        sub = "${rows.size} keys",
        width = 920.dp,
        headerExtra = {
            PdaBtn(
                label = "Add Key",
                onClick = { rows.add(AcKeyDraft()) },
                size = PdaBtnSize.Small,
                leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(12.dp)) },
            )
        },
        footer = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Outlined.Info, null, tint = c.ink3, modifier = Modifier.size(11.dp))
                Text(
                    "Key must be 32 hex chars (16-byte 2-key 3DES); KCV is auto-computed",
                    fontSize = 11.5f.sp,
                    color = c.ink3,
                )
            }
            Box(Modifier.weight(1f))
            PdaBtn(label = "Cancel", onClick = onDismiss, size = PdaBtnSize.Small)
            PdaBtn(
                label = "Save",
                onClick = {
                    // Skip rows whose pan or keyHex is invalid; the AcKey
                    // ctor validates 32-hex strictly so we filter rather
                    // than throw and lose user edits in other rows.
                    val saved = rows.mapNotNull { d ->
                        runCatching {
                            cross.pda.storage.AcKey(
                                pan = d.pan.trim(),
                                type = d.type,
                                keyHex = d.keyHex.trim().uppercase(),
                                comment = d.comment,
                            )
                        }.getOrNull()
                    }
                    onSave(saved)
                },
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
                TableTh("PAN", Modifier.width(180.dp), color = c.accentText)
                TableTh("Type", Modifier.width(140.dp), color = c.tagTemplate)
                TableTh("Key (32 hex)", Modifier.width(280.dp), color = c.tagTemplate)
                TableTh("KCV", Modifier.width(70.dp), color = c.tagTemplate)
                TableTh("Comment", Modifier.weight(1f), color = c.accentText)
                Box(Modifier.width(28.dp))
            }
            androidx.compose.material3.HorizontalDivider(color = c.hairline, thickness = 1.dp)
            if (rows.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "No keys yet — click Add Key to create one",
                        fontSize = 12.sp,
                        color = c.ink4,
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    // Compose key on (index, pan): pan is the editable
                    // identifier; the index disambiguates two blank rows
                    // until each gets a unique pan.
                    itemsIndexed(
                        rows,
                        key = { i, r -> "$i:${r.pan}" },
                    ) { i, row ->
                        EditableAcKeyRow(
                            row = row,
                            even = i % 2 == 0,
                            onUpdate = { rows[i] = it },
                            onDelete = { rows.removeAt(i) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditableAcKeyRow(
    row: AcKeyDraft,
    even: Boolean,
    onUpdate: (AcKeyDraft) -> Unit,
    onDelete: () -> Unit,
) {
    val c = pdaColors()
    val bg = if (even) c.surface else c.surface2
    val kcv = remember(row.keyHex) {
        runCatching { cross.pda.storage.AcKeyDao.computeKcv(row.keyHex.trim()) }.getOrNull() ?: "—"
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(bg)
            .height(34.dp)
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EditableCell(row.pan, Modifier.width(180.dp)) { onUpdate(row.copy(pan = it)) }
        PdaSeg(
            selected = row.type.name,
            options = listOf(
                PdaSegOption.of("PREFIX", "Prefix"),
                PdaSegOption.of("EXACT", "Exact"),
            ),
            onSelect = { onUpdate(row.copy(type = cross.pda.storage.AcKeyType.valueOf(it))) },
            modifier = Modifier.width(140.dp),
            height = 24.dp,
        )
        EditableCell(row.keyHex, Modifier.width(280.dp)) { onUpdate(row.copy(keyHex = it)) }
        Box(
            Modifier.width(70.dp).fillMaxHeight().padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(kcv, fontSize = 11.5f.sp, color = c.ink3, fontFamily = pdaFonts().mono)
        }
        EditableCell(row.comment, Modifier.weight(1f)) { onUpdate(row.copy(comment = it)) }
        Box(
            Modifier.width(28.dp).fillMaxHeight().clickable { onDelete() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.Delete,
                contentDescription = "Delete key",
                tint = c.ink4,
                modifier = Modifier.size(14.dp),
            )
        }
    }
    androidx.compose.material3.HorizontalDivider(color = c.hairline2, thickness = 1.dp)
}

// ─────────────────────────────────────────────────────────────────────────
// Modal — Set ARQC Factor (right-click menu Set Factor)
// ─────────────────────────────────────────────────────────────────────────

/**
 * Working copy of one `t_arqc_factor` row used inside [SetFactorModal] so
 * the user can hold half-typed values without forcing a numeric `type`
 * conversion until Save. Mirrors [AcKeyDraft] — `paramId` is filled in by
 * the caller after [SetFactorModal]'s `onSave` returns, so the modal
 * itself never needs to know which profile it belongs to.
 */
data class ArqcFactorDraft(
    val item: String = "",
    val value: String = "",
    val type: String = "0",
)

@Composable
fun SetFactorModal(
    profileName: String,
    initial: List<cross.pda.storage.ArqcFactor>,
    onDismiss: () -> Unit,
    onSave: (List<cross.pda.storage.ArqcFactor>) -> Unit,
) {
    val c = pdaColors()
    val rows = remember {
        initial.map { ArqcFactorDraft(it.item, it.value, it.type.toString()) }
            .toMutableStateList()
    }
    PdaModal(
        onDismiss = onDismiss,
        title = "Set ARQC Factor - [$profileName]",
        sub = "${rows.size} factors",
        width = 820.dp,
        headerExtra = {
            PdaBtn(
                label = "Add Factor",
                onClick = { rows.add(ArqcFactorDraft()) },
                size = PdaBtnSize.Small,
                leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(12.dp)) },
            )
        },
        footer = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Outlined.Info, null, tint = c.ink3, modifier = Modifier.size(11.dp))
                Text(
                    "Item is the factor name (e.g. Amount, ATC); Type is the per-row formatting flag",
                    fontSize = 11.5f.sp,
                    color = c.ink3,
                )
            }
            Box(Modifier.weight(1f))
            PdaBtn(label = "Cancel", onClick = onDismiss, size = PdaBtnSize.Small)
            PdaBtn(
                label = "Save",
                onClick = {
                    // Drop blank-item rows (left empty after Add); non-numeric
                    // `type` falls back to 0 to match SetAcKeyModal's
                    // "skip bad rows, save the rest" convention.
                    val saved = rows
                        .filter { it.item.isNotBlank() }
                        .map { d ->
                            cross.pda.storage.ArqcFactor(
                                paramId = 0,
                                item = d.item.trim(),
                                value = d.value,
                                type = d.type.trim().toIntOrNull() ?: 0,
                            )
                        }
                    onSave(saved)
                },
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
                TableTh("Item", Modifier.width(220.dp), color = c.accentText)
                TableTh("Value", Modifier.weight(1f), color = c.accentText)
                TableTh("Type", Modifier.width(80.dp), color = c.tagTemplate)
                Box(Modifier.width(28.dp))
            }
            androidx.compose.material3.HorizontalDivider(color = c.hairline, thickness = 1.dp)
            if (rows.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "No factors yet — click Add Factor to create one",
                        fontSize = 12.sp,
                        color = c.ink4,
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    // Compose key on (index, item): item is the editable
                    // identifier; the index disambiguates two blank rows
                    // until each is renamed.
                    itemsIndexed(
                        rows,
                        key = { i, r -> "$i:${r.item}" },
                    ) { i, row ->
                        EditableArqcFactorRow(
                            row = row,
                            even = i % 2 == 0,
                            onUpdate = { rows[i] = it },
                            onDelete = { rows.removeAt(i) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditableArqcFactorRow(
    row: ArqcFactorDraft,
    even: Boolean,
    onUpdate: (ArqcFactorDraft) -> Unit,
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
        EditableCell(row.item, Modifier.width(220.dp)) { onUpdate(row.copy(item = it)) }
        EditableCell(row.value, Modifier.weight(1f)) { onUpdate(row.copy(value = it)) }
        EditableCell(row.type, Modifier.width(80.dp)) { onUpdate(row.copy(type = it)) }
        Box(
            Modifier.width(28.dp).fillMaxHeight().clickable { onDelete() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.Delete,
                contentDescription = "Delete factor",
                tint = c.ink4,
                modifier = Modifier.size(14.dp),
            )
        }
    }
    androidx.compose.material3.HorizontalDivider(color = c.hairline2, thickness = 1.dp)
}

// ─────────────────────────────────────────────────────────────────────────
// Set Plugin modal — handoff §2 ζ
//
// A read-only browser over `t_plugin` plus a "select one (or none)" radio
// column. The selection writes through the caller's onSave to
// `t_paramitem.PluginID`, which the Nac page hydrates back on profile
// load. CRUD on plugins is intentionally absent: the JVM-side plugin SPI
// (`κ`) is not yet wired, so adding a row that nothing can dispatch to
// is meaningless. When the SPI lands, this modal grows Add / Delete and
// gains a Plugin Param panel — for now it closes the placeholder menu
// item and persists the operator's intent.
// ─────────────────────────────────────────────────────────────────────────

@Composable
fun SetPluginModal(
    profileName: String,
    plugins: List<cross.pda.storage.PluginInfo>,
    initialSelectedName: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val c = pdaColors()
    var selectedName by remember { mutableStateOf(initialSelectedName) }
    PdaModal(
        onDismiss = onDismiss,
        title = "Set Plugin - [$profileName]",
        sub = "${plugins.size} registered",
        width = 720.dp,
        footer = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Outlined.Info, null, tint = c.ink3, modifier = Modifier.size(11.dp))
                Text(
                    "Plugin DLL dispatch is not wired in this build; selection persists for when the SPI lands",
                    fontSize = 11.5f.sp,
                    color = c.ink3,
                )
            }
            Box(Modifier.weight(1f))
            PdaBtn(label = "Cancel", onClick = onDismiss, size = PdaBtnSize.Small)
            PdaBtn(
                label = "Save",
                onClick = { onSave(selectedName) },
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
                TableTh("", Modifier.width(48.dp), color = c.tagTemplate)
                TableTh("Name", Modifier.weight(1.4f), color = c.accentText)
                TableTh("Version", Modifier.width(110.dp), color = c.tagTemplate)
                TableTh("Author", Modifier.weight(1f), color = c.tagTemplate)
                TableTh("Email", Modifier.weight(1.2f), color = c.tagTemplate)
            }
            androidx.compose.material3.HorizontalDivider(color = c.hairline, thickness = 1.dp)

            // "(none)" row — always present so the operator can clear the
            // current selection without deleting any t_plugin row.
            PluginPickRow(
                label = "(none)",
                version = "",
                author = "",
                email = "",
                even = true,
                selected = selectedName.isBlank(),
                onSelect = { selectedName = "" },
            )

            if (plugins.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "No plugins in t_plugin yet — import a BMI dump that contains plugin rows",
                        fontSize = 12.sp,
                        color = c.ink4,
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    // Plugin name is the unique key in t_plugin; the modal
                    // is read-only so name doesn't change after open.
                    itemsIndexed(plugins, key = { _, p -> p.name }) { i, p ->
                        PluginPickRow(
                            label = p.name,
                            version = p.version,
                            author = p.author,
                            email = p.email,
                            // Offset parity by 1 so this row alternates against
                            // the always-present "(none)" row above.
                            even = i % 2 == 1,
                            selected = selectedName == p.name,
                            onSelect = { selectedName = p.name },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginPickRow(
    label: String,
    version: String,
    author: String,
    email: String,
    even: Boolean,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val c = pdaColors()
    val bg = if (even) c.surface else c.surface2
    Row(
        Modifier
            .fillMaxWidth()
            .background(bg)
            .height(34.dp)
            .clickable { onSelect() }
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) {
            // Single-character radio indicator. Avoids pulling
            // androidx.compose.material3 RadioButton in just for one cell.
            Text(
                if (selected) "●" else "○",
                fontSize = 14.sp,
                color = if (selected) c.accentText else c.ink4,
            )
        }
        ReadOnlyCell(label, Modifier.weight(1.4f), bold = true)
        ReadOnlyCell(version, Modifier.width(110.dp))
        ReadOnlyCell(author, Modifier.weight(1f))
        ReadOnlyCell(email, Modifier.weight(1.2f))
    }
    androidx.compose.material3.HorizontalDivider(color = c.hairline2, thickness = 1.dp)
}

@Composable
private fun ReadOnlyCell(text: String, modifier: Modifier = Modifier, bold: Boolean = false) {
    val c = pdaColors()
    Box(
        modifier
            .fillMaxHeight()
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text,
            fontSize = 12.sp,
            color = if (bold) c.ink2 else c.ink3,
            fontWeight = if (bold) FontWeight.Medium else FontWeight.Normal,
            fontFamily = pdaFonts().mono,
        )
    }
}
