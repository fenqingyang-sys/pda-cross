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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.logs.LogLevel
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnSize
import cross.pda.app.ui.components.PdaBtnVariant
import cross.pda.app.ui.components.PdaCheckChip
import cross.pda.app.ui.components.PdaCheckbox
import cross.pda.app.ui.components.PdaPill
import cross.pda.app.ui.components.PdaPillKind
import cross.pda.app.ui.components.PdaTextField
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts

/**
 * Des tab — `pda/project/des.jsx :: DesScreen` translated to Compose.
 *
 * Mirrors the legacy PDA `Dialog 129` layout: a centered card with the
 * Data / Result / Key fields and a big square "Go" button, followed by four
 * fieldset-style groups (Mode / Operation / Algorithm / Notes), and a footer
 * toolbar (Top most + Key value + Style + Load Param / Help / Exit).
 *
 * Note the **inverted UI labels** preserved from the legacy tool:
 *  * Group "Mode"      selects the algorithm (Single / Triple / SM4 / AES)
 *  * Group "Algorithm" selects the cipher mode (None / CBC / ECB)
 *
 * Business logic (label parsing, key-length validation, X9.52 dispatch) lives
 * in [DesPageState] so this file stays presentational.
 */
@Composable
fun DesPage(onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()

    // First-run state is empty across Data / Result / Key — no baked-in
    // sample values. The reference design pre-fills these for screenshot
    // purposes, but the app should wait for user input.
    var data by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    // "Mode" group → algorithm selection (DesAlgo).
    var algoLabel by remember { mutableStateOf("Triple") }
    // "Operation" group.
    var operLabel by remember { mutableStateOf("Encrypt") }
    // "Algorithm" group → cipher mode (DesMode).
    var modeLabel by remember { mutableStateOf("CBC") }
    var x952 by remember { mutableStateOf(false) }
    var topMost by remember { mutableStateOf(false) }
    var styleName by remember { mutableStateOf("Olive") }
    var keyValueByte by remember { mutableStateOf("") }

    // Hide the byte pill while the field is empty so a fresh form does not
    // show a misleading "0 bytes" next to a blank input.
    val dataLen: Int? = if (data.isBlank()) null else hexByteCount(data)
    val keyLen: Int? = if (key.isBlank()) null else hexByteCount(key)
    val resultLen: Int? = if (result.isBlank()) null else hexByteCount(result)

    val onGo = {
        DesPageState.run(
            algoLabel = algoLabel,
            modeLabel = modeLabel,
            operLabel = operLabel,
            x952 = x952,
            dataHex = data,
            keyHex = key,
        ).fold(
            onSuccess = { hex ->
                result = hex
                onLog(
                    LogLevel.INFO,
                    "Des $algoLabel · $modeLabel · $operLabel: " +
                        hex.take(80) + if (hex.length > 80) "…" else "",
                )
            },
            onFailure = { err ->
                onLog(
                    LogLevel.ERROR,
                    "Des $algoLabel · $modeLabel · $operLabel: " +
                        (err.message ?: err.javaClass.simpleName),
                )
            },
        )
    }

    Column(Modifier.fillMaxSize().background(c.surface2)) {

        // ── Centered scrollable workspace ─────────────────────────────────
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .fillMaxWidth()
                    .padding(start = 40.dp, end = 40.dp, top = 24.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {

                // ── Encrypt / Decrypt card ───────────────────────────────
                Column(
                    Modifier
                        .widthIn(max = 880.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surface)
                        .border(1.dp, c.hairline, RoundedCornerShape(10.dp))
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.Lock, null, tint = c.accent, modifier = Modifier.size(13.dp))
                        Text(
                            text = "ENCRYPT / DECRYPT",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.ink2,
                            letterSpacing = 0.7f.sp,
                        )
                        PdaPill(
                            text = "$algoLabel · $modeLabel · $operLabel",
                            kind = PdaPillKind.Violet,
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        // Left column: Data / Result / Key
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            FieldRow(label = "Data", byteLen = dataLen) {
                                CodeTextArea(
                                    value = data,
                                    onValueChange = { data = it },
                                    rows = 2,
                                    placeholder = "Hex bytes to encrypt or decrypt",
                                )
                            }
                            FieldRow(label = "Result", byteLen = resultLen) {
                                CodeTextArea(
                                    value = result,
                                    onValueChange = { result = it },
                                    rows = 2,
                                    accent = true,
                                    placeholder = "(no output yet)",
                                )
                            }
                            FieldRow(label = "Key", byteLen = keyLen) {
                                PdaTextField(
                                    value = key,
                                    onValueChange = { key = it },
                                    placeholder = "Hex key value",
                                    mono = true,
                                    height = 32.dp,
                                )
                            }
                        }

                        // Right column: big Go button + X9.52
                        Column(
                            Modifier.padding(top = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            GoButton(onClick = onGo)
                            X952Toggle(checked = x952, onCheckedChange = { x952 = it })
                        }
                    }
                }

                // ── 4-column groups: Mode / Operation / Algorithm / Notes ─
                // The "Mode" and "Algorithm" group labels are intentionally
                // inverted from their business meaning to mirror the legacy
                // PDA Dialog 129. See [DesPageState] KDoc for the full
                // mapping.
                Row(
                    Modifier.widthIn(max = 880.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // "Mode" group (legacy label) selects the algorithm.
                    DesGroup(label = "Mode", modifier = Modifier.weight(1f)) {
                        DesPageState.ALGO_LABELS.forEach { m ->
                            DesRadio(label = m, checked = algoLabel == m) { algoLabel = m }
                        }
                    }
                    DesGroup(label = "Operation", modifier = Modifier.weight(1f)) {
                        DesPageState.OPER_LABELS.forEach { o ->
                            DesRadio(label = o, checked = operLabel == o) { operLabel = o }
                        }
                    }
                    // "Algorithm" group (legacy label) selects the cipher mode.
                    DesGroup(label = "Algorithm", modifier = Modifier.weight(1f)) {
                        DesPageState.MODE_LABELS.forEach { a ->
                            DesRadio(label = a, checked = modeLabel == a) { modeLabel = a }
                        }
                    }
                    DesGroup(label = "Notes", modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Enable X9.52 to use a 24-byte key for triple-DES instead of the default 16-byte (2-key 3DES).",
                            fontSize = 11.5f.sp,
                            color = c.ink3,
                            lineHeight = (11.5f * 1.55f).sp,
                        )
                    }
                }
            }
        }

        // ── Footer toolbar ────────────────────────────────────────────────
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
        Row(
            Modifier
                .fillMaxWidth()
                .background(c.surface)
                .padding(horizontal = 22.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PdaCheckChip(label = "Top most", checked = topMost, onClick = { topMost = !topMost })
            VerticalSep()
            Text("Key value (Hex)", fontSize = 11.5f.sp, color = c.ink3)
            Box(Modifier.width(56.dp)) {
                PdaTextField(
                    value = keyValueByte,
                    onValueChange = { keyValueByte = it.uppercase() },
                    mono = true,
                    height = 26.dp,
                    placeholder = "00",
                )
            }
            VerticalSep()
            Text("Style", fontSize = 11.5f.sp, color = c.ink3)
            StyleDropdown(value = styleName, onSelect = { styleName = it })
            Box(Modifier.weight(1f))
            PdaBtn(
                label = "Load Param",
                onClick = {},
                size = PdaBtnSize.Small,
                leadingIcon = {
                    Icon(Icons.Outlined.Folder, null, tint = c.ink3, modifier = Modifier.size(12.dp))
                },
            )
            PdaBtn(
                label = "Help",
                onClick = {},
                size = PdaBtnSize.Small,
                leadingIcon = {
                    Icon(Icons.Outlined.Info, null, tint = c.ink3, modifier = Modifier.size(12.dp))
                },
            )
            PdaBtn(
                label = "Exit",
                onClick = {},
                size = PdaBtnSize.Small,
                leadingIcon = {
                    Icon(Icons.Outlined.Close, null, tint = c.ink3, modifier = Modifier.size(12.dp))
                },
            )
        }
    }
}

// ─── Local building blocks ────────────────────────────────────────────────

@Composable
private fun FieldRow(
    label: String,
    byteLen: Int?,
    content: @Composable () -> Unit,
) {
    val c = pdaColors()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = label,
                fontSize = 11.5f.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.ink2,
                modifier = Modifier.widthIn(min = 50.dp),
            )
            if (byteLen != null) {
                PdaPill(text = "$byteLen bytes")
            }
        }
        content()
    }
}

/**
 * Multi-line monospace input that mirrors the design's `<textarea class="textarea code">`.
 * `accent = true` paints the result-field background with `--accent-soft` and ink with
 * `--accent-text`, matching the highlighted "Result" row in the design.
 */
@Composable
private fun CodeTextArea(
    value: String,
    onValueChange: (String) -> Unit,
    rows: Int,
    accent: Boolean = false,
    placeholder: String? = null,
) {
    val c = pdaColors()
    val bg = if (accent) c.accentSoft else c.surface
    val ink = if (accent) c.accentText else c.ink
    val style = LocalTextStyle.current.copy(
        fontFamily = pdaFonts().mono,
        fontSize = 13.sp,
        lineHeight = (13 * 1.5f).sp,
        letterSpacing = 0.5f.sp,
        color = ink,
    )
    val rowHeight = 22.dp
    val verticalPad = 10.dp
    val target = rowHeight * rows + verticalPad * 2
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = target)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, c.hairlineStrong, RoundedCornerShape(6.dp))
            .padding(horizontal = 12.dp, vertical = verticalPad),
    ) {
        if (value.isEmpty() && placeholder != null) {
            Text(
                text = placeholder,
                color = c.ink4,
                fontSize = style.fontSize,
                fontFamily = style.fontFamily,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = style,
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun GoButton(onClick: () -> Unit) {
    val c = pdaColors()
    Column(
        Modifier
            .width(100.dp)
            .height(96.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(c.accent)
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Outlined.Bolt, null, tint = c.accentFg, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Go",
            color = c.accentFg,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun X952Toggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val c = pdaColors()
    Row(
        Modifier
            .clip(RoundedCornerShape(5.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PdaCheckbox(checked = checked, onCheckedChange = onCheckedChange)
        Text("X9.52", fontSize = 12.sp, color = c.ink2)
    }
}

/** Fieldset-style panel with a small uppercase legend, matching the design `<fieldset>`. */
@Composable
private fun DesGroup(
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val c = pdaColors()
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(c.surface)
            .border(1.dp, c.hairline, RoundedCornerShape(8.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column {
            Text(
                text = label.uppercase(),
                fontSize = 10.5f.sp,
                fontWeight = FontWeight.Bold,
                color = c.ink3,
                letterSpacing = 0.7f.sp,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                content()
            }
        }
    }
}

/** Radio button with an accent-filled inner dot, matching `des.jsx :: DesRadio`. */
@Composable
private fun DesRadio(
    label: String,
    checked: Boolean,
    onClick: () -> Unit,
) {
    val c = pdaColors()
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            Modifier
                .size(13.dp)
                .clip(CircleShape)
                .border(1.5.dp, if (checked) c.accent else c.hairlineStrong, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(c.accent))
            }
        }
        Text(
            text = label,
            fontSize = 12.5f.sp,
            color = if (checked) c.accentText else c.ink2,
            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

@Composable
private fun VerticalSep() {
    val c = pdaColors()
    Box(Modifier.width(1.dp).height(18.dp).background(c.hairline))
}

@Composable
private fun StyleDropdown(value: String, onSelect: (String) -> Unit) {
    val c = pdaColors()
    val options = listOf("Olive", "Default", "Onyx", "Coral")
    Box(
        Modifier
            .width(110.dp)
            .height(26.dp)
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
            Text(value, fontSize = 12.sp, color = c.ink, modifier = Modifier.wrapContentSize())
            Text("▾", fontSize = 11.sp, color = c.ink3)
        }
    }
}

private fun hexByteCount(s: String): Int =
    s.replace(Regex("\\s+"), "").length / 2
