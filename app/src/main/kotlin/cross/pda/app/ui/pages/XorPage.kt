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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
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
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnSize
import cross.pda.app.ui.components.PdaBtnVariant
import cross.pda.app.ui.components.PdaCheckChip
import cross.pda.app.ui.components.PdaSeg
import cross.pda.app.ui.components.PdaSegOption
import cross.pda.app.ui.components.PdaTextArea
import cross.pda.app.ui.components.PdaTextField
import cross.pda.app.ui.components.PdaToolbar
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts

/**
 * Xor / SM2 / RSA / LRC / Not / Base64 / Hash / ASCII↔BCD utilities tab —
 * `xor.jsx :: XorScreen` translated to Compose.
 *
 * Layout:
 *  * Toolbar with Hex/ASCII view selector.
 *  * Op selector strip (7 ops + description + Run button).
 *  * 2-column body:
 *      - Left: stacked Data 1 / Data 2 panes.
 *      - Right: Result (highlighted), then ASCII / arrow row / BCD.
 *  * Footer: Top most + Key value (Hex) + Style + Load Param / Help / Exit.
 *
 * The XOR operation is implemented inline (byte-wise hex XOR); ASCII↔BCD
 * arrows convert character codes. Other ops only stub their result string —
 * real crypto/codec wiring lives in `:core:crypto` / `:core:codec` and will
 * be hooked up in a later pass.
 */
@Composable
fun XorPage(onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()

    var d1 by remember { mutableStateOf("01 02 03 04 05 06 07 08 09 0A 0B 0C 0D 0E 0F 10") }
    var d2 by remember { mutableStateOf("FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF FF") }
    var result by remember { mutableStateOf("FE FD FC FB FA F9 F8 F7 F6 F5 F4 F3 F2 F1 F0 EF") }
    var ascii by remember { mutableStateOf("1234567890123456") }
    var bcd by remember { mutableStateOf("31 32 33 34 35 36 37 38 39 30 31 32 33 34 35 36") }
    var op by remember { mutableStateOf("xor") }
    var keyHex by remember { mutableStateOf("") }
    var topMost by remember { mutableStateOf(false) }
    var style by remember { mutableStateOf("Olive") }
    var dataView by remember { mutableStateOf("hex") }

    val ops = listOf(
        OpDef("sm2", "SM2", "sign / verify · GM/T 0003"),
        OpDef("rsa", "Rsa", "sign / verify · PKCS#1"),
        OpDef("lrc", "LRC", "longitudinal redundancy"),
        OpDef("xor", "Xor", "D1 ⊕ D2"),
        OpDef("not", "Not", "bitwise complement"),
        OpDef("b64", "Base64", "encode / decode"),
        OpDef("hash", "Hash", "SHA-256 · SM3 · MD5"),
    )
    val activeOp = ops.firstOrNull { it.id == op } ?: ops.first()

    val d1Label = if (op == "sm2" || op == "rsa") "Modul (N)" else "Operand A"
    val d2Label = if (op == "sm2" || op == "rsa") "Exponent (D/E)" else "Operand B"

    val onRun = {
        when (op) {
            "xor" -> {
                val r = xorHex(d1, d2)
                if (r == null) {
                    onLog(LogLevel.ERROR, "Xor: invalid hex input")
                } else {
                    result = r
                    onLog(LogLevel.INFO, "Xor: ${r.take(80)}")
                }
            }
            "not" -> {
                val r = notHex(d1)
                if (r == null) {
                    onLog(LogLevel.ERROR, "Not: invalid hex input")
                } else {
                    result = r
                    onLog(LogLevel.INFO, "Not: ${r.take(80)}")
                }
            }
            "lrc" -> {
                val r = lrcHex(d1)
                if (r == null) {
                    onLog(LogLevel.ERROR, "LRC: invalid hex input")
                } else {
                    result = r
                    onLog(LogLevel.INFO, "LRC: $r")
                }
            }
            else -> {
                onLog(LogLevel.INFO, "${activeOp.label} not yet wired — visual stub")
            }
        }
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        PdaToolbar(
            title = "XOR · Crypto · Codec utilities",
            sub = "${activeOp.label} mode · 16 bytes",
            leading = {
                PdaSeg(
                    selected = dataView,
                    options = listOf(
                        PdaSegOption.of("hex", "Hex"),
                        PdaSegOption.of("ascii", "ASCII"),
                    ),
                    onSelect = { dataView = it },
                )
            },
        )

        // ── Op selector strip ────────────────────────────────────────────
        Row(
            Modifier
                .fillMaxWidth()
                .background(c.surface2)
                .padding(horizontal = 22.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ops.forEach { o ->
                PdaBtn(
                    label = o.label,
                    onClick = { op = o.id },
                    size = PdaBtnSize.Small,
                    variant = if (op == o.id) PdaBtnVariant.Primary else PdaBtnVariant.Default,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(activeOp.desc, fontSize = 11.sp, color = c.ink4)
            Box(Modifier.weight(1f))
            PdaBtn(
                label = "Run",
                onClick = onRun,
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
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))

        // ── Body: 2-column grid ──────────────────────────────────────────
        Row(Modifier.weight(1f).fillMaxWidth()) {
            // LEFT: D1 + D2 stacked
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(c.surface),
            ) {
                DataBlock(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "Data 1",
                    sublabel = d1Label,
                    value = d1,
                    onChange = { d1 = it },
                    mono = true,
                    highlight = false,
                )
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
                DataBlock(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "Data 2",
                    sublabel = d2Label,
                    value = d2,
                    onChange = { d2 = it },
                    mono = true,
                    highlight = false,
                )
            }
            Box(Modifier.fillMaxHeight().width(1.dp).background(c.hairline))

            // RIGHT: Result + ASCII↔BCD
            Column(Modifier.weight(1f).fillMaxHeight()) {
                DataBlock(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "Result",
                    sublabel = null,
                    value = result,
                    onChange = { result = it },
                    mono = true,
                    highlight = true,
                )
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
                DataBlock(
                    modifier = Modifier.weight(0.8f).fillMaxWidth(),
                    label = "ASCII",
                    sublabel = "Data (M/C)",
                    value = ascii,
                    onChange = { ascii = it },
                    mono = false,
                    highlight = false,
                )
                // arrow strip
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .background(c.surface2)
                        .border(1.dp, c.hairline, RoundedCornerShape(0.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
                ) {
                    ArrowButton(icon = Icons.Outlined.ArrowDownward) {
                        bcd = ascii.toCharArray()
                            .joinToString(" ") { ch -> "%02X".format(ch.code) }
                    }
                    ArrowButton(icon = Icons.Outlined.ArrowUpward) {
                        ascii = bcdToAsciiOrCurrent(bcd, ascii)
                    }
                }
                DataBlock(
                    modifier = Modifier.weight(0.8f).fillMaxWidth(),
                    label = "BCD",
                    sublabel = "(Sign)",
                    value = bcd,
                    onChange = { bcd = it },
                    mono = true,
                    highlight = false,
                )
            }
        }

        // ── Footer ───────────────────────────────────────────────────────
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
        Row(
            Modifier
                .fillMaxWidth()
                .background(c.surface2)
                .padding(horizontal = 22.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            PdaCheckChip(label = "Top most", checked = topMost, onClick = { topMost = !topMost })
            Text("Key value (Hex):", fontSize = 12.sp, color = c.ink2)
            Box(Modifier.width(240.dp)) {
                PdaTextField(
                    value = keyHex,
                    onValueChange = { keyHex = it.uppercase() },
                    mono = true,
                    height = 28.dp,
                    placeholder = "(none)",
                )
            }
            Text("Style:", fontSize = 12.sp, color = c.ink2)
            StyleDropdown(value = style, onSelect = { style = it })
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

private data class OpDef(val id: String, val label: String, val desc: String)

@Composable
private fun DataBlock(
    modifier: Modifier,
    label: String,
    sublabel: String?,
    value: String,
    onChange: (String) -> Unit,
    mono: Boolean,
    highlight: Boolean,
) {
    val c = pdaColors()
    val byteCount = if (mono) value.replace(Regex("\\s+"), "").length / 2 else value.length
    val unit = if (mono) "bytes" else "chars"
    Column(
        modifier.background(if (highlight) c.accentSoft else c.surface),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = label.uppercase(),
                fontSize = 11.5f.sp,
                fontWeight = FontWeight.Bold,
                color = if (highlight) c.accentText else c.ink2,
                letterSpacing = 0.5f.sp,
            )
            if (sublabel != null) {
                Text(sublabel, fontSize = 11.sp, color = c.ink4, fontWeight = FontWeight.Medium)
            }
            Box(Modifier.weight(1f))
            Text(
                "$byteCount $unit",
                fontSize = 10.5f.sp,
                color = c.ink4,
                fontFamily = pdaFonts().mono,
            )
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
        ) {
            PdaTextArea(
                value = value,
                onValueChange = onChange,
                modifier = Modifier.fillMaxSize(),
                mono = mono,
            )
        }
    }
}

@Composable
private fun ArrowButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    val c = pdaColors()
    Box(
        Modifier
            .width(36.dp)
            .height(26.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(c.surface)
            .border(1.dp, c.hairline, RoundedCornerShape(6.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = c.ink2, modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun StyleDropdown(value: String, onSelect: (String) -> Unit) {
    val c = pdaColors()
    val options = listOf("Olive", "Slate", "Indigo", "Mono")
    Box(
        Modifier
            .width(120.dp)
            .height(28.dp)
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
            Text(value, fontSize = 12.sp, color = c.ink)
            Text("▾", fontSize = 11.sp, color = c.ink3)
        }
    }
}

// ─── Compute helpers ──────────────────────────────────────────────────────

private fun parseHexBytes(s: String): IntArray? {
    val clean = s.replace(Regex("\\s+"), "")
    if (clean.length % 2 != 0) return null
    return try {
        IntArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16)
        }
    } catch (e: NumberFormatException) {
        null
    }
}

private fun formatBytes(bytes: IntArray): String =
    bytes.joinToString(" ") { "%02X".format(it) }

private fun xorHex(a: String, b: String): String? {
    val aa = parseHexBytes(a) ?: return null
    val bb = parseHexBytes(b) ?: return null
    val n = minOf(aa.size, bb.size)
    if (n == 0) return ""
    val out = IntArray(n) { aa[it] xor bb[it] }
    return formatBytes(out)
}

private fun notHex(a: String): String? {
    val aa = parseHexBytes(a) ?: return null
    val out = IntArray(aa.size) { aa[it].inv() and 0xFF }
    return formatBytes(out)
}

private fun lrcHex(a: String): String? {
    val aa = parseHexBytes(a) ?: return null
    if (aa.isEmpty()) return ""
    var acc = 0
    for (b in aa) acc = acc xor b
    return "%02X".format(acc)
}

private fun bcdToAsciiOrCurrent(bcd: String, fallback: String): String {
    val clean = bcd.replace(Regex("\\s+"), "")
    if (clean.length % 2 != 0) return fallback
    return try {
        buildString {
            for (i in clean.indices step 2) {
                append(clean.substring(i, i + 2).toInt(16).toChar())
            }
        }
    } catch (e: NumberFormatException) {
        fallback
    }
}
