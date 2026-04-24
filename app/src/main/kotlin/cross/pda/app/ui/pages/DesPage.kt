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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cross.pda.app.logs.LogLevel
import cross.pda.crypto.CipherMode
import cross.pda.crypto.Padding

/**
 * Des tab: run DES / 3DES / AES / SM4 encrypt/decrypt interactively.
 *
 * Business logic (hex parsing, dispatch, error wrapping) lives in
 * [DesPageState]; this Composable only binds that logic to input fields.
 */
@Composable
fun DesPage(onLog: (LogLevel, String) -> Unit) {
    var algorithm by remember { mutableStateOf(DesPageState.Algorithm.AES) }
    var mode by remember { mutableStateOf(CipherMode.ECB) }
    var padding by remember { mutableStateOf(Padding.PKCS7) }
    var x952 by remember { mutableStateOf(false) }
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
        Text("Block cipher", style = MaterialTheme.typography.headlineSmall)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EnumDropdown("Algo", algorithm, DesPageState.Algorithm.entries) { algorithm = it }
            EnumDropdown("Mode", mode, CipherMode.entries.toList()) { mode = it }
            EnumDropdown("Padding", padding, Padding.entries.toList()) { padding = it }
        }

        if (algorithm == DesPageState.Algorithm.TDES) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = x952, onCheckedChange = { x952 = it })
                Spacer(Modifier.width(4.dp))
                Text("X9.52 (3-key TDES, 24-byte key)")
            }
        }

        OutlinedTextField(
            value = keyHex,
            onValueChange = { keyHex = it },
            label = { Text(keyLabel(algorithm, x952)) },
            modifier = Modifier.fillMaxWidth(),
        )

        if (mode == CipherMode.CBC) {
            OutlinedTextField(
                value = ivHex,
                onValueChange = { ivHex = it },
                label = { Text("IV (hex)") },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        OutlinedTextField(
            value = dataHex,
            onValueChange = { dataHex = it },
            label = { Text("Input (hex)") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                DesPageState.encrypt(algorithm, keyHex, ivHex, dataHex, mode, padding, x952).fold(
                    onSuccess = {
                        outputHex = it
                        error = null
                        onLog(
                            LogLevel.INFO,
                            "Des encrypt ${algorithm.name}/${mode.name}/${padding.name}: " +
                                it.take(80) + if (it.length > 80) "…" else "",
                        )
                    },
                    onFailure = {
                        outputHex = ""
                        error = errorMessageOf(it)
                        onLog(LogLevel.ERROR, "Des encrypt: ${errorMessageOf(it)}")
                    },
                )
            }) { Text("Encrypt") }

            Button(onClick = {
                DesPageState.decrypt(algorithm, keyHex, ivHex, dataHex, mode, padding, x952).fold(
                    onSuccess = {
                        outputHex = it
                        error = null
                        onLog(
                            LogLevel.INFO,
                            "Des decrypt ${algorithm.name}/${mode.name}/${padding.name}: " +
                                it.take(80) + if (it.length > 80) "…" else "",
                        )
                    },
                    onFailure = {
                        outputHex = ""
                        error = errorMessageOf(it)
                        onLog(LogLevel.ERROR, "Des decrypt: ${errorMessageOf(it)}")
                    },
                )
            }) { Text("Decrypt") }

            OutlinedButton(onClick = {
                keyHex = ""; ivHex = ""; dataHex = ""; outputHex = ""
                error = null
                x952 = false
            }) { Text("Clear") }
        }

        OutlinedTextField(
            value = outputHex,
            onValueChange = {},
            label = { Text("Output (hex)") },
            readOnly = true,
            modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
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

/** Falls back to the exception class name when `message` happens to be null. */
private fun errorMessageOf(t: Throwable): String = t.message ?: t.javaClass.simpleName

private fun keyLabel(algorithm: DesPageState.Algorithm, x952: Boolean): String = when (algorithm) {
    DesPageState.Algorithm.DES -> "Key (hex, 8 bytes)"
    DesPageState.Algorithm.TDES -> if (x952) "Key (hex, 24 bytes = K1||K2||K3)" else "Key (hex, 16 bytes = K1||K2)"
    DesPageState.Algorithm.AES -> "Key (hex, 16 / 24 / 32 bytes)"
    DesPageState.Algorithm.SM4 -> "Key (hex, 16 bytes)"
}
