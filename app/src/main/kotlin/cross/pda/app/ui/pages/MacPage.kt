package cross.pda.app.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cross.pda.app.logs.LogLevel
import cross.pda.crypto.MacCipher
import cross.pda.crypto.MacPadding

/**
 * Mac tab: compute CBC-MAC / Fast MAC / XOR MAC / ANSI X9.19 Retail MAC / UnionPay MAC.
 *
 * Business logic lives in [MacPageState]; this Composable only binds inputs.
 * Cipher picker is hidden for X9.19 Retail (DES-only). IV field is hidden for
 * Fast MAC. The `ICC Mac` checkbox appears only for X9.19 Retail, and the
 * `Bcd2Asc` checkbox only for CUP MAC.
 */
@Composable
fun MacPage(onLog: (LogLevel, String) -> Unit) {
    var macMode by remember { mutableStateOf(MacPageState.Mode.CBC) }
    var cipher by remember { mutableStateOf(MacCipher.AES) }
    var padding by remember { mutableStateOf(MacPadding.ISO9797_METHOD_1) }
    var iccMac by remember { mutableStateOf(false) }
    var bcd2Asc by remember { mutableStateOf(false) }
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
            EnumDropdown("Mode", macMode, MacPageState.Mode.entries.toList()) { macMode = it }
            if (macMode != MacPageState.Mode.X9_19_RETAIL) {
                EnumDropdown("Cipher", cipher, MacCipher.entries.toList()) { cipher = it }
            }
            EnumDropdown("Padding", padding, MacPadding.entries.toList()) { padding = it }
        }

        if (macMode == MacPageState.Mode.X9_19_RETAIL ||
            macMode == MacPageState.Mode.CUP
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (macMode == MacPageState.Mode.X9_19_RETAIL) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = iccMac, onCheckedChange = { iccMac = it })
                        Spacer(Modifier.width(4.dp))
                        Text("ICC Mac (prepend 0x80 before padding)")
                    }
                }
                if (macMode == MacPageState.Mode.CUP) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = bcd2Asc, onCheckedChange = { bcd2Asc = it })
                        Spacer(Modifier.width(4.dp))
                        Text("Bcd2Asc (return first half-block as ASCII hex)")
                    }
                }
            }
        }

        OutlinedTextField(
            value = keyHex,
            onValueChange = { keyHex = it },
            label = { Text(keyLabel(macMode)) },
            modifier = Modifier.fillMaxWidth(),
        )

        if (macMode != MacPageState.Mode.FAST) {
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
                MacPageState.compute(
                    macMode = macMode,
                    cipher = cipher,
                    keyHex = keyHex,
                    ivHex = ivHex,
                    dataHex = dataHex,
                    padding = padding,
                    iccMacPadding = iccMac,
                    bcd2Asc = bcd2Asc,
                ).fold(
                    onSuccess = {
                        outputHex = it
                        error = null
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
                keyHex = ""; ivHex = ""; dataHex = ""; outputHex = ""
                error = null
                iccMac = false
                bcd2Asc = false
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
    MacPageState.Mode.X9_19_RETAIL ->
        "Key (hex — 8 = DES, 16 = 2-key 3DES, 24 = X9.52 3-key 3DES)"
    MacPageState.Mode.XOR -> "Key (hex, not used in XOR mode — leave blank if you like)"
    else -> "Key (hex)"
}

/** Falls back to the exception class name when `message` happens to be null. */
private fun errorMessageOf(t: Throwable): String = t.message ?: t.javaClass.simpleName
