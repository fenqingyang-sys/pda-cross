package cross.pda.app.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState

/**
 * "Set TLV Info" DIY editor dialog.
 *
 * Renders the current [SetTlvInfoState] as a searchable, inline-editable
 * table backed by `t_emvtlv`. Mirrors the original PDA "Setup TLV
 * Information" dialog (reports/13 §7) reimagined for macOS:
 *
 *  - top: search field (filters by tag prefix or name substring)
 *  - middle: LazyColumn of editable rows; system-seeded rows show a
 *    "system" badge that turns into "system override" when edited.
 *  - bottom: [Add Row] [Delete Selected] [Save] [Close]
 *
 * The state object lives outside Compose so it can be unit-tested
 * with an in-memory DB (see SetTlvInfoStateTest). This Composable is
 * a thin reactive shell: it forces recomposition by remembering a
 * `version` counter that bumps after every state mutation.
 */
@Composable
fun SetTlvInfoDialog(
    state: SetTlvInfoState,
    onClose: () -> Unit,
) {
    val dialogState = rememberDialogState(size = DpSize(900.dp, 600.dp))
    DialogWindow(
        onCloseRequest = onClose,
        state = dialogState,
        title = "Set TLV Info",
    ) {
        SetTlvInfoDialogBody(state = state, onClose = onClose)
    }
}

/**
 * Pure-content composable factored out of [SetTlvInfoDialog] so the
 * body can be hosted in any window-shaped container — useful for
 * snapshot/integration testing once Compose UI tests come online.
 */
@Composable
fun SetTlvInfoDialogBody(
    state: SetTlvInfoState,
    onClose: () -> Unit,
) {
    // Recompose key. Each mutator bumps it; reading triggers re-eval of
    // `state.rows` / `state.filteredRows` / `state.searchQuery`.
    var version by remember { mutableStateOf(0) }
    fun mutate(block: () -> Unit) {
        block()
        version++
    }

    var searchInput by remember { mutableStateOf(state.searchQuery) }
    val selected = remember { mutableStateListOf<Int>() }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Force the read of `version` so Compose tracks it in this scope.
    @Suppress("UNUSED_EXPRESSION") version

    val visible = state.filteredRows
    val listState = rememberLazyListState()

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Set TLV Info", style = MaterialTheme.typography.headlineSmall)

        // -------- Search --------
        OutlinedTextField(
            value = searchInput,
            onValueChange = {
                searchInput = it
                mutate { state.setSearch(it) }
            },
            label = { Text("Filter by tag prefix or name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(
            "${visible.size} of ${state.rows.size} rows",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider()

        // -------- Header row --------
        TableHeaderRow()

        // -------- Rows --------
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(visible, key = { _, row -> System.identityHashCode(row) }) { _, row ->
                    val absoluteIndex = state.rows.indexOf(row)
                    EditableRow(
                        row = row,
                        isSelected = absoluteIndex in selected,
                        onToggleSelect = {
                            if (absoluteIndex in selected) selected.remove(absoluteIndex)
                            else selected.add(absoluteIndex)
                        },
                        onChange = { updated ->
                            if (absoluteIndex >= 0) {
                                mutate { state.updateRow(absoluteIndex, updated) }
                            }
                        },
                    )
                }
            }
        }

        errorMessage?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        HorizontalDivider()

        // -------- Action buttons --------
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = {
                mutate { state.addRow() }
                errorMessage = null
            }) { Text("Add Row") }

            OutlinedButton(
                onClick = {
                    if (selected.isEmpty()) {
                        errorMessage = "Select at least one row to delete."
                        return@OutlinedButton
                    }
                    // Delete in descending order so earlier indices stay valid.
                    val toRemove = selected.toList().sortedDescending()
                    mutate {
                        toRemove.forEach { idx ->
                            if (idx in state.rows.indices) state.deleteRow(idx)
                        }
                    }
                    selected.clear()
                    errorMessage = null
                },
                enabled = selected.isNotEmpty(),
            ) { Text("Delete Selected (${selected.size})") }

            Spacer(Modifier.weight(1f))

            Button(onClick = {
                try {
                    state.save()
                    selected.clear()
                    // Reload reclassifies user rows as system — load() refreshes
                    // the snapshot so the UI matches what's on disk.
                    mutate { state.load() }
                    errorMessage = null
                } catch (t: Throwable) {
                    errorMessage = "Save failed: ${t.message ?: t.javaClass.simpleName}"
                }
            }) { Text("Save") }

            OutlinedButton(onClick = onClose) { Text("Close") }
        }
    }
}

@Composable
private fun TableHeaderRow() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("", modifier = Modifier.width(28.dp))
        HeaderCell("Tag", weightUnit = 1.2f)
        HeaderCell("Name", weightUnit = 3f)
        HeaderCell("Source", weightUnit = 1.5f)
        HeaderCell("Status", weightUnit = 1.5f)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.HeaderCell(label: String, weightUnit: Float) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.weight(weightUnit),
    )
}

@Composable
private fun EditableRow(
    row: EmvTlvRow,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onChange: (EmvTlvRow) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = when {
            isSelected -> MaterialTheme.colorScheme.secondaryContainer
            row.isSystem -> MaterialTheme.colorScheme.surfaceVariant
            else -> Color.Transparent
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Selection toggle (cheap fake checkbox to avoid extra deps).
            Box(
                modifier = Modifier
                    .width(24.dp).height(24.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surface,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                OutlinedButton(
                    onClick = onToggleSelect,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Text(if (isSelected) "x" else "", style = MaterialTheme.typography.labelSmall)
                }
            }

            OutlinedTextField(
                value = row.tag,
                onValueChange = { onChange(row.copy(tag = it.uppercase())) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.weight(1.2f),
            )
            OutlinedTextField(
                value = row.name,
                onValueChange = { onChange(row.copy(name = it)) },
                singleLine = true,
                modifier = Modifier.weight(3f),
            )
            // Source as text (read-only here — the dialog stays minimal;
            // a future revision can swap in EnumDropdown).
            Text(
                text = row.source.displayName,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1.5f),
            )

            // Status badges.
            Row(modifier = Modifier.weight(1.5f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (row.isSystem) {
                    SystemBadge()
                } else {
                    UserBadge()
                }
            }
        }
    }
}

@Composable
private fun SystemBadge() {
    AssistChip(
        onClick = {},
        enabled = false,
        label = { Text("system", style = MaterialTheme.typography.labelSmall) },
        colors = AssistChipDefaults.assistChipColors(
            disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
}

@Composable
private fun UserBadge() {
    AssistChip(
        onClick = {},
        enabled = false,
        label = { Text("user", style = MaterialTheme.typography.labelSmall) },
        colors = AssistChipDefaults.assistChipColors(
            disabledLabelColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

