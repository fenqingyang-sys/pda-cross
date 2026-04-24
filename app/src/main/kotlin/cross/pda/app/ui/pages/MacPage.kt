package cross.pda.app.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cross.pda.app.logs.LogLevel
import cross.pda.crypto.MacCipher
import cross.pda.crypto.MacPadding

/**
 * Mac tab: compute CBC-MAC / XOR-MAC / ANSI X9.19 Retail MAC.
 *
 * The cipher and IV inputs are hidden when they do not apply to the
 * selected MAC mode: X9.19 is fixed to DES and takes no IV, XOR-MAC
 * has no IV notion.
 */
@Composable
fun MacPage(onLog: (LogLevel, String) -> Unit) {
    var macMode by remember { mutableStateOf(MacPageState.Mode.CBC) }
    var cipher by remember { mutableStateOf(MacCipher.AES) }
    var padding by remember { mutableStateOf(MacPadding.ISO9797_METHOD_1) }
    var keyHex by remember { mutableStateOf("") }
    var ivHex by remember { mutableStateOf("") }
    var dataHex by remember { mutableStateOf("") }
    var outputHex by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    val scroll = rememberScrollState()

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Message Authentication Code", style = MaterialTheme.typography.headlineSmall)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EnumDropdown("Mode", macMode, MacPageState.Mode.entries) { macMode = it }
            if (macMode != MacPageState.Mode.X9_19_RETAIL) {
                EnumDropdown("Cipher", cipher, MacCipher.entries.toList()) { cipher = it }
            }
            EnumDropdown("Padding", padding, MacPadding.entries.toList()) { padding = it }
        }

        OutlinedTextField(
            value = keyHex,
            onValueChange = { keyHex = it },
            label = { Text(keyLabel(macMode)) },
            modifier = Modifier.fillMaxWidth(),
        )

        if (macMode == MacPageState.Mode.CBC) {
            OutlinedTextField(
                value = ivHex,
                onValueChange = { ivHex = it },
                label = { Text("IV (hex, optional; defaults to zero)") },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        OutlinedTextField(
            value = dataHex,
            onValueChange = { dataHex = it },
            label = { Text("Data (hex)") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                MacPageState.compute(macMode, cipher, keyHex, ivHex, dataHex, padding).fold(
                    onSuccess = {
                        outputHex = it
                        error = null
                        // MAC output is always ≤ 32 hex chars, so full logging is safe.
                        onLog(LogLevel.INFO, "Mac ${macMode.name}: $it")
                    },
                    onFailure = {
                        outputHex = ""
                        error = errorMessageOf(it)
                        onLog(LogLevel.ERROR, "Mac ${macMode.name}: ${errorMessageOf(it)}")
                    },
                )
            }) { Text("Compute MAC") }

            OutlinedButton(onClick = {
                keyHex = ""; ivHex = ""; dataHex = ""; outputHex = ""; error = null
            }) { Text("Clear") }
        }

        OutlinedTextField(
            value = outputHex,
            onValueChange = {},
            label = { Text("MAC (hex)") },
            readOnly = true,
            modifier = Modifier.fillMaxWidth(),
        )

        error?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun keyLabel(mode: MacPageState.Mode): String = when (mode) {
    MacPageState.Mode.X9_19_RETAIL -> "Key (hex, 16 bytes = K1||K2)"
    else -> "Key (hex)"
}

/** Falls back to the exception class name when `message` happens to be null. */
private fun errorMessageOf(t: Throwable): String = t.message ?: t.javaClass.simpleName
