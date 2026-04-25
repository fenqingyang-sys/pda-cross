package cross.pda.app.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cross.pda.app.logs.LogLevel
import cross.pda.app.ui.dialogs.FieldEditorDialog
import cross.pda.storage.Database

/**
 * Nac tab (Dialog 134 reimagined for macOS), offline subset.
 *
 * Recv pane accepts a hex wire dump and renders it as the structured
 * "Message / Bitmap / Bit N = ..." form in the Send pane. Pack flows
 * in the reverse direction. Network controls (RS232 / TCP/IP) render
 * but are disabled until Phase 7 wires real transports.
 *
 * Spec dictionary is the hardcoded Phase 4b seed
 * ([DefaultIso8583Specs]); Phase 4c/4d will swap this for the
 * Field Definition Editor driven by `t_iso8583`.
 */
@Composable
fun NacPage(onLog: (LogLevel, String) -> Unit) {
    var recvHex by remember { mutableStateOf(DefaultIso8583Specs.SAMPLE_RECV_HEX) }
    var sendStructured by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    // Field Editor state. The editor uses a tab-scoped in-memory SQLite
    // database; .dmp Import/Export inside the dialog is the persistence
    // story until Phase 5 wires a global on-disk profile store.
    val editorDb = remember { Database.inMemory() }
    DisposableEffect(editorDb) {
        onDispose { editorDb.close() }
    }
    var fieldEditorOpen by remember { mutableStateOf(false) }
    val editorParamId = 1

    // Offline mode — controls are rendered only to preserve the feature map
    // of the original Dialog 134. They are all disabled, so no user input
    // reaches these values; Phase 7 will promote them to real state.
    val useTcp = true
    val port = "3000"
    val oneTxn = false
    val useSsl = false
    val clientAuth = false

    val scroll = rememberScrollState()

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("NAC Host Simulator", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.width(16.dp))
            OutlinedButton(onClick = { fieldEditorOpen = true }) { Text("Field Editor") }
        }

        // -------------- Recv pane --------------
        Text("Recv (hex)", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = recvHex,
            onValueChange = { recvHex = it },
            label = { Text("Hex wire bytes") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                NacPageState.parseRecv(recvHex, DefaultIso8583Specs.specs).fold(
                    onSuccess = {
                        sendStructured = it
                        error = null
                        onLog(LogLevel.INFO, "Nac UnPack: ${it.lines().size} lines")
                    },
                    onFailure = {
                        val msg = errorMessageOf(it)
                        error = msg
                        onLog(LogLevel.ERROR, "Nac UnPack: $msg")
                    },
                )
            }) { Text("UnPack →") }

            OutlinedButton(onClick = {
                recvHex = DefaultIso8583Specs.SAMPLE_RECV_HEX
                error = null
            }) { Text("Load Sample") }

            OutlinedButton(onClick = {
                recvHex = ""
                error = null
            }) { Text("Clear") }
        }

        HorizontalDivider()

        // -------------- Send pane --------------
        Text("Send (structured)", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = sendStructured,
            onValueChange = { sendStructured = it },
            label = { Text("Message = <MTI>  /  Bit N = <value>") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                NacPageState.packSend(sendStructured, DefaultIso8583Specs.specs).fold(
                    onSuccess = {
                        recvHex = it
                        error = null
                        onLog(LogLevel.INFO, "Nac Pack: ${it.length / 2} bytes")
                    },
                    onFailure = {
                        val msg = errorMessageOf(it)
                        error = msg
                        onLog(LogLevel.ERROR, "Nac Pack: $msg")
                    },
                )
            }) { Text("← Pack") }

            OutlinedButton(onClick = {
                sendStructured = ""
                error = null
            }) { Text("Clear") }
        }

        error?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider()

        // -------------- Offline network controls (disabled) --------------
        Text(
            "Offline mode — Phase 7 will wire RS232 / TCP/IP transports",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = !useTcp, enabled = false, onClick = {})
                Text("RS232")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = useTcp, enabled = false, onClick = {})
                Text("TCP/IP")
            }
            OutlinedTextField(
                value = port,
                onValueChange = {},
                enabled = false,
                label = { Text("Port") },
                modifier = Modifier.width(120.dp),
            )
            OutlinedButton(onClick = {}, enabled = false) { Text("Listen") }
            OutlinedButton(onClick = {}, enabled = false) { Text("Start") }
            OutlinedButton(onClick = {}, enabled = false) { Text("Close") }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = oneTxn, enabled = false, onCheckedChange = {})
                Spacer(Modifier.width(4.dp))
                Text("One Txn")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = useSsl, enabled = false, onCheckedChange = {})
                Spacer(Modifier.width(4.dp))
                Text("SSL")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = clientAuth, enabled = false, onCheckedChange = {})
                Spacer(Modifier.width(4.dp))
                Text("ClientAuth")
            }
        }
    }

    if (fieldEditorOpen) {
        FieldEditorDialog(
            database = editorDb,
            paramId = editorParamId,
            onClose = { fieldEditorOpen = false },
        )
    }
}

private fun errorMessageOf(t: Throwable): String = t.message ?: t.javaClass.simpleName
