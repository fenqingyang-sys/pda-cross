package cross.pda.app.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.logs.LogLevel
import cross.pda.app.ui.components.HexBlock
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnSize
import cross.pda.app.ui.components.PdaBtnVariant
import cross.pda.app.ui.components.PdaField
import cross.pda.app.ui.components.PdaIconButton
import cross.pda.app.ui.components.PdaInputPrefix
import cross.pda.app.ui.components.PdaPill
import cross.pda.app.ui.components.PdaPillKind
import cross.pda.app.ui.components.PdaSectionTitle
import cross.pda.app.ui.components.PdaSeg
import cross.pda.app.ui.components.PdaSegOption
import cross.pda.app.ui.components.PdaSwitch
import cross.pda.app.ui.components.PdaTextArea
import cross.pda.app.ui.components.PdaTextField
import cross.pda.app.ui.components.PdaToolbar
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts
import cross.pda.crypto.CipherMode
import cross.pda.crypto.Padding

/**
 * Des tab — `screens-a.jsx :: CryptoScreen` translated to Compose.
 *
 * Layout:
 *  * `PdaToolbar` with Encrypt/Decrypt seg + Reset/Run actions.
 *  * 380dp left settings rail (algorithm grid, key length / mode / padding,
 *    keys, options) on a `c.surface` background separated from the right pane
 *    by a vertical hairline.
 *  * Right pane: stacked plaintext editor (top) and ciphertext viewer (bottom).
 *
 * Business logic stays in [DesPageState]; the Run button parses the current
 * UI state into the algorithm/mode/padding enums and dispatches.
 */
@Composable
fun DesPage(onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()

    var direction by remember { mutableStateOf("enc") }
    var algorithm by remember { mutableStateOf("3DES") }
    var keyLengthBits by remember { mutableStateOf("128") }
    var modeLabel by remember { mutableStateOf("CBC") }
    var paddingLabel by remember { mutableStateOf("PKCS7") }
    var keyHex by remember { mutableStateOf("0123456789ABCDEF FEDCBA9876543210") }
    var ivHex by remember { mutableStateOf("00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00") }
    var kcv by remember { mutableStateOf("A1 2C 8B") }
    var optOutputHex by remember { mutableStateOf(true) }
    var optStripWs by remember { mutableStateOf(true) }
    var optAutoDetect by remember { mutableStateOf(false) }
    var plaintext by remember {
        mutableStateOf(
            "00 11 22 33 44 55 66 77\n" +
                "88 99 AA BB CC DD EE FF\n" +
                "6F 36 84 0E 31 50 41 59\n" +
                "2E 53 59 53 2E 44 44 46",
        )
    }
    var ciphertext by remember { mutableStateOf("") }

    val resetAll = {
        direction = "enc"
        algorithm = "3DES"
        keyLengthBits = "128"
        modeLabel = "CBC"
        paddingLabel = "PKCS7"
        keyHex = ""
        ivHex = ""
        kcv = ""
        optOutputHex = true
        optStripWs = true
        optAutoDetect = false
        plaintext = ""
        ciphertext = ""
    }

    val runAction = {
        val algoEnum = algorithmEnumOrNull(algorithm)
        if (algoEnum == null) {
            onLog(LogLevel.INFO, "Des: $algorithm is visual-only, not yet supported")
        } else {
            val cipherMode = mapCipherMode(modeLabel)
            val pad = mapPadding(paddingLabel)
            val effectiveIv = if (cipherMode == CipherMode.ECB) "" else ivHex
            val isEncrypt = direction == "enc"
            val result = if (isEncrypt) {
                DesPageState.encrypt(algoEnum, keyHex, effectiveIv, plaintext, cipherMode, pad)
            } else {
                DesPageState.decrypt(algoEnum, keyHex, effectiveIv, ciphertext, cipherMode, pad)
            }
            result.fold(
                onSuccess = { hex ->
                    if (isEncrypt) ciphertext = formatGrouped(hex) else plaintext = formatGrouped(hex)
                    onLog(
                        LogLevel.INFO,
                        "Des ${if (isEncrypt) "encrypt" else "decrypt"} " +
                            "$algorithm/${cipherMode.name}/${pad.name}: ${hex.take(80)}" +
                            if (hex.length > 80) "…" else "",
                    )
                },
                onFailure = { err ->
                    onLog(
                        LogLevel.ERROR,
                        "Des ${if (isEncrypt) "encrypt" else "decrypt"}: " +
                            (err.message ?: err.javaClass.simpleName),
                    )
                },
            )
        }
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        PdaToolbar(
            title = "Symmetric / Asymmetric cipher",
            sub = "DES / 3DES / AES / SM4 / RSA / SM2",
            leading = {
                PdaSeg(
                    selected = direction,
                    options = listOf(
                        PdaSegOption.of("enc", "Encrypt"),
                        PdaSegOption.of("dec", "Decrypt"),
                    ),
                    onSelect = { direction = it },
                )
            },
            trailing = {
                PdaBtn(
                    label = "Reset",
                    onClick = resetAll,
                    size = PdaBtnSize.Small,
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.Refresh,
                            null,
                            tint = c.ink3,
                            modifier = Modifier.size(12.dp),
                        )
                    },
                )
                PdaBtn(
                    label = "Run",
                    onClick = runAction,
                    size = PdaBtnSize.Small,
                    variant = PdaBtnVariant.Primary,
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.Bolt,
                            null,
                            tint = c.accentFg,
                            modifier = Modifier.size(12.dp),
                        )
                    },
                )
            },
        )

        Row(Modifier.weight(1f).fillMaxWidth()) {
            // ── Left settings rail ────────────────────────────────────────
            DesSettingsRail(
                modifier = Modifier.width(380.dp).fillMaxHeight().background(c.surface),
                algorithm = algorithm,
                onAlgorithm = { algorithm = it },
                keyLengthBits = keyLengthBits,
                onKeyLengthBits = { keyLengthBits = it },
                modeLabel = modeLabel,
                onModeLabel = { modeLabel = it },
                paddingLabel = paddingLabel,
                onPaddingLabel = { paddingLabel = it },
                keyHex = keyHex,
                onKeyHex = { keyHex = it },
                ivHex = ivHex,
                onIvHex = { ivHex = it },
                kcv = kcv,
                onKcv = { kcv = it },
                optOutputHex = optOutputHex,
                onOptOutputHex = { optOutputHex = it },
                optStripWs = optStripWs,
                onOptStripWs = { optStripWs = it },
                optAutoDetect = optAutoDetect,
                onOptAutoDetect = { optAutoDetect = it },
            )
            Box(Modifier.fillMaxHeight().width(1.dp).background(c.hairline))

            // ── Right pane: plaintext on top, ciphertext on bottom ───────
            Column(Modifier.weight(1f).fillMaxHeight()) {
                DesEditorPane(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    title = "Plaintext",
                    pill = null,
                    rightSeg = null,
                    body = {
                        PdaTextArea(
                            value = plaintext,
                            onValueChange = { plaintext = it },
                            modifier = Modifier.fillMaxSize(),
                            mono = true,
                        )
                    },
                )
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
                DesEditorPane(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    title = "Ciphertext",
                    pill = "Encrypted",
                    rightSeg = "hex",
                    body = {
                        if (ciphertext.isBlank()) {
                            PdaTextArea(
                                value = "",
                                onValueChange = {},
                                modifier = Modifier.fillMaxSize(),
                                placeholder = "(no output yet)",
                                readOnly = true,
                            )
                        } else {
                            HexBlock(
                                text = ciphertext,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun DesSettingsRail(
    modifier: Modifier,
    algorithm: String,
    onAlgorithm: (String) -> Unit,
    keyLengthBits: String,
    onKeyLengthBits: (String) -> Unit,
    modeLabel: String,
    onModeLabel: (String) -> Unit,
    paddingLabel: String,
    onPaddingLabel: (String) -> Unit,
    keyHex: String,
    onKeyHex: (String) -> Unit,
    ivHex: String,
    onIvHex: (String) -> Unit,
    kcv: String,
    onKcv: (String) -> Unit,
    optOutputHex: Boolean,
    onOptOutputHex: (Boolean) -> Unit,
    optStripWs: Boolean,
    onOptStripWs: (Boolean) -> Unit,
    optAutoDetect: Boolean,
    onOptAutoDetect: (Boolean) -> Unit,
) {
    val scroll = rememberScrollState()
    Column(
        modifier.padding(22.dp).verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        PdaSectionTitle("Algorithm")

        // 3-column algorithm grid
        val algos = listOf("DES", "3DES", "AES", "SM4", "RSA", "SM2")
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            algos.chunked(3).forEach { rowItems ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowItems.forEach { name ->
                        PdaBtn(
                            label = name,
                            onClick = { onAlgorithm(name) },
                            modifier = Modifier.weight(1f),
                            size = PdaBtnSize.Small,
                            variant = if (algorithm == name) PdaBtnVariant.Primary else PdaBtnVariant.Default,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PdaField("Key length", modifier = Modifier.weight(1f)) {
                PdaSeg(
                    selected = keyLengthBits,
                    options = listOf("64", "128", "192", "256").map { PdaSegOption.of(it) },
                    onSelect = onKeyLengthBits,
                )
            }
            PdaField("Mode", modifier = Modifier.weight(1f)) {
                PdaSeg(
                    selected = modeLabel,
                    options = listOf("ECB", "CBC", "CTR").map { PdaSegOption.of(it) },
                    onSelect = onModeLabel,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        PdaField("Padding") {
            PaddingDropdown(value = paddingLabel, onSelect = onPaddingLabel)
        }

        PdaSectionTitle("Keys", modifier = Modifier.padding(top = 18.dp))
        PdaField("Key (hex)", required = true) {
            PdaTextField(value = keyHex, onValueChange = onKeyHex, mono = true)
        }
        Spacer(Modifier.height(10.dp))
        PdaField("IV (hex)", hint = "16 bytes for AES-CBC") {
            PdaTextField(value = ivHex, onValueChange = onIvHex, mono = true)
        }
        Spacer(Modifier.height(10.dp))
        PdaField("KCV", hint = "auto") {
            PdaInputPrefix(prefix = "3DES", value = kcv, onValueChange = onKcv, mono = true)
        }

        PdaSectionTitle("Options", modifier = Modifier.padding(top = 18.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OptionRow("Output as hex", optOutputHex, onOptOutputHex)
            OptionRow("Strip whitespace", optStripWs, onOptStripWs)
            OptionRow("Auto-detect input", optAutoDetect, onOptAutoDetect)
        }
    }
}

@Composable
private fun OptionRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val c = pdaColors()
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, fontSize = 12.sp, color = c.ink2)
        PdaSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * Light dropdown stand-in — the design wants a select; we render the value
 * inside a bordered box with a tiny "▾" marker. Clicking it cycles through
 * the available padding labels, which keeps the page self-contained without
 * pulling in `DropdownMenu` for a four-option list.
 */
@Composable
private fun PaddingDropdown(value: String, onSelect: (String) -> Unit) {
    val c = pdaColors()
    val options = listOf("None", "PKCS7", "Zero", "ISO9797-1")
    Box(
        Modifier
            .fillMaxWidth()
            .height(30.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(c.surface)
            .border(1.dp, c.hairlineStrong, RoundedCornerShape(6.dp))
            .clickable {
                val idx = options.indexOf(value).coerceAtLeast(0)
                onSelect(options[(idx + 1) % options.size])
            }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(value, fontSize = 12.5f.sp, color = c.ink, fontFamily = pdaFonts().sans)
            Text("▾", fontSize = 11.sp, color = c.ink3)
        }
    }
}

@Composable
private fun DesEditorPane(
    modifier: Modifier,
    title: String,
    pill: String?,
    rightSeg: String?,
    body: @Composable () -> Unit,
) {
    val c = pdaColors()
    Column(modifier.background(c.surface)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(38.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, fontSize = 12.sp, color = c.ink2, fontWeight = FontWeight.SemiBold)
            if (pill != null) {
                PdaPill(text = pill, kind = PdaPillKind.Green, showDot = true)
            }
            Box(Modifier.weight(1f))
            if (rightSeg != null) {
                PdaSeg(
                    selected = rightSeg,
                    options = listOf("hex", "b64", "ascii").map { PdaSegOption.of(it) },
                    onSelect = {},
                )
            }
            PdaIconButton(onClick = {}, size = 26.dp) {
                Icon(
                    Icons.Outlined.ContentCopy,
                    null,
                    tint = c.ink3,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
        Box(Modifier.weight(1f).fillMaxWidth().padding(0.dp)) {
            body()
        }
    }
}

// ─── Mapping helpers ──────────────────────────────────────────────────────

private fun algorithmEnumOrNull(label: String): DesPageState.Algorithm? = when (label) {
    "DES" -> DesPageState.Algorithm.DES
    "3DES" -> DesPageState.Algorithm.TDES
    "AES" -> DesPageState.Algorithm.AES
    "SM4" -> DesPageState.Algorithm.SM4
    else -> null // RSA / SM2 — visual only for now
}

private fun mapCipherMode(label: String): CipherMode = when (label) {
    "ECB" -> CipherMode.ECB
    "CBC" -> CipherMode.CBC
    // CTR isn't in the engine yet — fall back to CBC so the call still runs.
    else -> CipherMode.CBC
}

private fun mapPadding(label: String): Padding = when (label) {
    "None" -> Padding.NO_PADDING
    "PKCS7" -> Padding.PKCS7
    // Zero and ISO9797-1 aren't in the engine yet — degrade to PKCS7.
    else -> Padding.PKCS7
}

/** Group hex bytes into rows of 16 for readability in the ciphertext pane. */
private fun formatGrouped(hex: String, bytesPerRow: Int = 16): String {
    val clean = hex.replace(Regex("\\s+"), "").uppercase()
    if (clean.isEmpty()) return ""
    return clean.chunked(2)
        .chunked(bytesPerRow)
        .joinToString("\n") { it.joinToString(" ") }
}

