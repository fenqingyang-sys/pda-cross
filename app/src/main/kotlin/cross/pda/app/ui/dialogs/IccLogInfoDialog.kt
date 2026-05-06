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
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import cross.pda.storage.IccLogAction

/**
 * F26: ICC Log Info dialog. CRUD editor for `t_iccloginfo` (the
 * classifier rules that map log-line markers to IGNORE / COMMAND /
 * RESPONSE / STATUS actions).
 *
 * Mirrors [SetTlvInfoDialog] in shape:
 *  - top:    search field (filters by data substring)
 *  - middle: LazyColumn of editable rows
 *  - bottom: [Add Row] [Delete Selected] [Save] [Close]
 *
 * The state object lives outside Compose so it can be unit-tested
 * with an in-memory DB (see IccLogInfoDialogStateTest).
 */
@Composable
fun IccLogInfoDialog(
    state: IccLogInfoState,
    onClose: () -> Unit,
) {
    val dialogState = rememberDialogState(size = DpSize(900.dp, 600.dp))
    DialogWindow(
        onCloseRequest = onClose,
        state = dialogState,
        title = "Set Log",
    ) {
        IccLogInfoDialogBody(state = state, onClose = onClose)
    }
}

@Composable
fun IccLogInfoDialogBody(
    state: IccLogInfoState,
    onClose: () -> Unit,
) {
    var version by remember { mutableStateOf(0) }
    fun mutate(block: () -> Unit) {
        block()
        version++
    }

    var searchInput by remember { mutableStateOf(state.searchQuery) }
    val selected = remember { mutableStateListOf<Int>() }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    @Suppress("UNUSED_EXPRESSION") version

    val visible = state.filteredRows
    val listState = rememberLazyListState()

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Set Log", style = MaterialTheme.typography.headlineSmall)

        OutlinedTextField(
            value = searchInput,
            onValueChange = {
                searchInput = it
                mutate { state.setSearch(it) }
            },
            label = { Text("Filter by data substring") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(
            "${visible.size} of ${state.rows.size} rows",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider()
        TableHeader()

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
private fun TableHeader() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("", modifier = Modifier.width(28.dp))
        HeaderCell("Type", weightUnit = 0.7f)
        HeaderCell("Data", weightUnit = 2.5f)
        HeaderCell("Action", weightUnit = 1.4f)
        HeaderCell("Comment", weightUnit = 2.5f)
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
    row: IccLogInfoRow,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onChange: (IccLogInfoRow) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Selection toggle.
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

            // Type: 1=ASCII, 2=hex (free integer field for forward compat).
            OutlinedTextField(
                value = row.type.toString(),
                onValueChange = { txt ->
                    val parsed = txt.toIntOrNull() ?: row.type
                    onChange(row.copy(type = parsed))
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.weight(0.7f),
            )

            OutlinedTextField(
                value = row.data,
                onValueChange = { onChange(row.copy(data = it)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.weight(2.5f),
            )

            ActionDropdown(
                action = row.action,
                onSelect = { onChange(row.copy(action = it)) },
                modifier = Modifier.weight(1.4f),
            )

            OutlinedTextField(
                value = row.comment,
                onValueChange = { onChange(row.copy(comment = it)) },
                singleLine = true,
                modifier = Modifier.weight(2.5f),
            )
        }
    }
}

@Composable
private fun ActionDropdown(
    action: IccLogAction,
    onSelect: (IccLogAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(action.name, style = MaterialTheme.typography.bodySmall)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            IccLogAction.entries.forEach { opt ->
                DropdownMenuItem(
                    text = { Text(opt.name) },
                    onClick = {
                        onSelect(opt)
                        expanded = false
                    },
                )
            }
        }
    }
}
