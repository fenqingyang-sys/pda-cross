package cross.pda.app.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import cross.pda.app.ui.pages.EnumDropdown
import cross.pda.iso8583.Alignment as IsoAlignment
import cross.pda.iso8583.DataType
import cross.pda.iso8583.LengthType
import cross.pda.storage.Database
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

/**
 * Modal "ISO 8583 Field Editor" dialog.
 *
 * Renders a row-per-field table backed by [FieldEditorState]. Toolbar:
 * Add Row / Delete Selected / Import .dmp / Export .dmp / Save / Close.
 *
 * State lifetime: a fresh [FieldEditorState] is built each time the
 * dialog is composed and `load()` runs in a [LaunchedEffect]. Closing
 * the dialog drops the state — callers that want to preserve unsaved
 * edits between opens must hold the state object themselves.
 */
@Composable
fun FieldEditorDialog(
    database: Database,
    paramId: Int,
    onClose: () -> Unit,
) {
    val state = remember(database, paramId) { FieldEditorState(database, paramId) }
    LaunchedEffect(state) { state.load() }

    var selectedIndex by remember { mutableIntStateOf(-1) }

    val dialogState = rememberDialogState(size = DpSize(900.dp, 600.dp))
    DialogWindow(
        onCloseRequest = onClose,
        state = dialogState,
        title = "ISO 8583 Field Editor",
    ) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Profile #${state.paramId}", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(16.dp))
                Button(onClick = {
                    state.addRow()
                    selectedIndex = state.rows.lastIndex
                }) { Text("Add Row") }

                OutlinedButton(
                    onClick = {
                        if (selectedIndex in state.rows.indices) {
                            state.deleteRow(selectedIndex)
                            // Clamp selection to a valid range after deletion.
                            selectedIndex = (selectedIndex - 1).coerceAtLeast(-1)
                        }
                    },
                    enabled = selectedIndex in state.rows.indices,
                ) { Text("Delete Selected") }

                OutlinedButton(onClick = {
                    val picked = pickOpenFile(window, title = "Import .dmp")
                    if (picked != null) {
                        state.importDmp(picked)
                        selectedIndex = -1
                    }
                }) { Text("Import .dmp") }

                OutlinedButton(onClick = {
                    val target = pickSaveFile(window, title = "Export .dmp", defaultName = "profile-${state.paramId}.dmp")
                    if (target != null) state.exportDmp(target)
                }) { Text("Export .dmp") }

                Button(onClick = { state.save() }) { Text("Save") }

                OutlinedButton(onClick = onClose) { Text("Close") }
            }

            HorizontalDivider()

            // Header
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ColumnHeader("Bit", BIT_WIDTH)
                ColumnHeader("Name", NAME_WIDTH)
                ColumnHeader("Type", TYPE_WIDTH)
                ColumnHeader("Length", LENGTH_TYPE_WIDTH)
                ColumnHeader("Max", MAX_WIDTH)
                ColumnHeader("Align", ALIGN_WIDTH)
                ColumnHeader("Pad", PAD_WIDTH)
            }

            HorizontalDivider()

            // Body
            LazyColumn(Modifier.fillMaxWidth().fillMaxSize().padding(vertical = 4.dp)) {
                itemsIndexed(state.rows) { index, row ->
                    val isSelected = index == selectedIndex
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surface,
                            )
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = row.bit.toString(),
                            onValueChange = { txt ->
                                val newBit = txt.trim().toIntOrNull() ?: row.bit
                                state.updateRow(index, row.copy(bit = newBit))
                            },
                            modifier = Modifier.width(BIT_WIDTH).clickable { selectedIndex = index },
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = row.name,
                            onValueChange = { state.updateRow(index, row.copy(name = it)) },
                            modifier = Modifier.width(NAME_WIDTH).clickable { selectedIndex = index },
                            singleLine = true,
                        )
                        Box(Modifier.width(TYPE_WIDTH)) {
                            EnumDropdown(
                                label = "Type",
                                current = row.dataType,
                                values = DataType.entries.toList(),
                                onSelect = { state.updateRow(index, row.copy(dataType = it)) },
                            )
                        }
                        Box(Modifier.width(LENGTH_TYPE_WIDTH)) {
                            EnumDropdown(
                                label = "Length",
                                current = row.lengthType,
                                values = LengthType.entries.toList(),
                                onSelect = { state.updateRow(index, row.copy(lengthType = it)) },
                            )
                        }
                        OutlinedTextField(
                            value = row.maxLength.toString(),
                            onValueChange = { txt ->
                                val v = txt.trim().toIntOrNull() ?: row.maxLength
                                state.updateRow(index, row.copy(maxLength = v))
                            },
                            modifier = Modifier.width(MAX_WIDTH).clickable { selectedIndex = index },
                            singleLine = true,
                        )
                        Box(Modifier.width(ALIGN_WIDTH)) {
                            EnumDropdown(
                                label = "Align",
                                current = row.alignment,
                                values = IsoAlignment.entries.toList(),
                                onSelect = { state.updateRow(index, row.copy(alignment = it)) },
                            )
                        }
                        OutlinedTextField(
                            value = row.padding,
                            onValueChange = { state.updateRow(index, row.copy(padding = it)) },
                            modifier = Modifier.width(PAD_WIDTH).clickable { selectedIndex = index },
                            singleLine = true,
                        )
                    }
                    HorizontalDivider()
                }
            }

            state.error?.let { msg ->
                Text(
                    msg,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun ColumnHeader(text: String, w: androidx.compose.ui.unit.Dp) {
    Text(text, modifier = Modifier.width(w), style = MaterialTheme.typography.labelMedium)
}

// --- Column widths (kept here so header + body stay in lockstep) -------

private val BIT_WIDTH = 56.dp
private val NAME_WIDTH = 140.dp
private val TYPE_WIDTH = 110.dp
private val LENGTH_TYPE_WIDTH = 130.dp
private val MAX_WIDTH = 80.dp
private val ALIGN_WIDTH = 110.dp
private val PAD_WIDTH = 60.dp

// --- AWT file dialogs --------------------------------------------------

private fun pickOpenFile(parent: java.awt.Window?, title: String): File? {
    val frame = parent as? Frame
    val fd = FileDialog(frame, title, FileDialog.LOAD).apply {
        setFilenameFilter { _, name -> name.endsWith(".dmp", ignoreCase = true) }
        isVisible = true
    }
    val dir = fd.directory ?: return null
    val name = fd.file ?: return null
    return File(dir, name)
}

private fun pickSaveFile(parent: java.awt.Window?, title: String, defaultName: String): File? {
    val frame = parent as? Frame
    val fd = FileDialog(frame, title, FileDialog.SAVE).apply {
        file = defaultName
        isVisible = true
    }
    val dir = fd.directory ?: return null
    val name = fd.file ?: return null
    return File(dir, name)
}
