package cross.pda.app.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.logs.LogLevel
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnSize
import cross.pda.app.ui.components.PdaPill
import cross.pda.app.ui.components.PdaPillKind
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts

/**
 * Bitmap analyser tab — single 16-byte hex input drives a 1..128
 * checkbox grid (8 columns × 16 rows). Toggling a cell flips the
 * corresponding bit in the buffer; trailing zero bytes are dropped
 * when only the primary bitmap (bits 1..64) is in use.
 *
 * Friendly ISO-8583 field names are shown next to common bits; the
 * remaining cells render the bit number alone. The summary strip
 * below the grid mirrors the design's "Primary / Secondary" hex
 * split plus a comma-separated list of set fields.
 */
@Composable
fun BitmapPage(onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()
    var hex by remember { mutableStateOf(DEFAULT_HEX) }

    val setBits = remember(hex) { deriveBits(hex) }

    Column(
        Modifier.fillMaxSize().background(c.bg).padding(18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(c.surface)
                .border(1.dp, c.hairline, RoundedCornerShape(10.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            BitmapInputRow(
                hex = hex,
                setCount = setBits.size,
                onHexChange = { hex = it.uppercase() },
                onClear = {
                    hex = ZERO_HEX
                    onLog(LogLevel.INFO, "Bitmap: cleared")
                },
                onCopy = {
                    onLog(LogLevel.INFO, "Bitmap: $hex")
                },
            )

            BitmapGrid(
                setBits = setBits,
                onToggle = { bit ->
                    hex = toggleBit(hex, bit)
                },
            )

            SummaryStrip(hex = hex, setBits = setBits)
        }
    }
}

// ──────────────────────────────────────────────────────────────────────
// Top input row
// ──────────────────────────────────────────────────────────────────────

@Composable
private fun BitmapInputRow(
    hex: String,
    setCount: Int,
    onHexChange: (String) -> Unit,
    onClear: () -> Unit,
    onCopy: () -> Unit,
) {
    val c = pdaColors()
    val mono = pdaFonts().mono
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "Bitmap:",
            modifier = Modifier.width(70.dp),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.ink2,
        )

        // Accent-tinted hex input
        Box(
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(c.accentSoft)
                .border(1.dp, c.accent, RoundedCornerShape(6.dp))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = hex,
                onValueChange = onHexChange,
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(
                    fontFamily = mono,
                    fontSize = 13.5f.sp,
                    color = c.accentText,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.05f.sp,
                ),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        PdaPill(text = "$setCount bits set", kind = PdaPillKind.Violet)

        PdaBtn(
            label = "Copy",
            onClick = onCopy,
            size = PdaBtnSize.Small,
            leadingIcon = {
                Icon(
                    Icons.Outlined.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = c.ink2,
                )
            },
        )
        PdaBtn(
            label = "Clear",
            onClick = onClear,
            size = PdaBtnSize.Small,
            leadingIcon = {
                Icon(
                    Icons.Outlined.Delete,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = c.ink2,
                )
            },
        )
    }
}

// ──────────────────────────────────────────────────────────────────────
// 8 × 16 grid (bit = col * 16 + row + 1)
// ──────────────────────────────────────────────────────────────────────

@Composable
private fun BitmapGrid(
    setBits: Set<Int>,
    onToggle: (Int) -> Unit,
) {
    val c = pdaColors()
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "Setting:",
            modifier = Modifier.width(70.dp).padding(top = 6.dp),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.ink2,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(c.surface2)
                .border(1.dp, c.hairline, RoundedCornerShape(10.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (row in 0 until 16) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    for (col in 0 until 8) {
                        val bit = col * 16 + row + 1
                        val isOn = bit in setBits
                        Box(modifier = Modifier.weight(1f)) {
                            BitCell(
                                bit = bit,
                                isOn = isOn,
                                onClick = { onToggle(bit) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BitCell(
    bit: Int,
    isOn: Boolean,
    onClick: () -> Unit,
) {
    val c = pdaColors()
    val mono = pdaFonts().mono
    val name = FRIENDLY_NAMES[bit]

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(5.dp))
            .background(if (isOn) c.accentSoft else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        // Square checkbox
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(if (isOn) c.accent else Color.Transparent)
                .border(
                    1.5.dp,
                    if (isOn) c.accent else c.hairlineStrong,
                    RoundedCornerShape(3.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (isOn) {
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = null,
                    modifier = Modifier.size(9.dp),
                    tint = Color.White,
                )
            }
        }

        // Bit number
        Text(
            text = bit.toString(),
            modifier = Modifier.width(22.dp),
            fontFamily = mono,
            fontSize = 11.5f.sp,
            color = if (isOn) c.accentText else c.ink3,
            fontWeight = if (isOn) FontWeight.SemiBold else FontWeight.Medium,
        )

        if (name != null) {
            Text(
                text = name,
                fontSize = 10.5f.sp,
                color = if (isOn) c.accentText else c.ink4,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

// ──────────────────────────────────────────────────────────────────────
// Summary strip
// ──────────────────────────────────────────────────────────────────────

@Composable
private fun SummaryStrip(hex: String, setBits: Set<Int>) {
    val c = pdaColors()
    val mono = pdaFonts().mono

    val padded = remember(hex) {
        hex.replace(Regex("\\s+"), "").uppercase().padEnd(32, '0')
    }
    val primary = remember(padded) { formatHex(padded.substring(0, 16)) }
    val secondary = remember(padded) { formatHex(padded.substring(16, 32)) }
    val fieldList = remember(setBits) {
        val sorted = setBits.sorted()
        val head = sorted.take(12).joinToString(" · ") { "F${it.toString().padStart(3, '0')}" }
        if (sorted.size > 12) "$head · …" else head
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(c.surface2)
            .border(1.dp, c.hairline, RoundedCornerShape(8.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Primary",
                fontSize = 11.5f.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.ink,
            )
            Spacer(Modifier.width(6.dp))
            Text(text = "1–64 ·", fontSize = 11.5f.sp, color = c.ink3)
            Spacer(Modifier.width(6.dp))
            Text(text = primary, fontSize = 11.5f.sp, color = c.ink3, fontFamily = mono)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Secondary",
                fontSize = 11.5f.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.ink,
            )
            Spacer(Modifier.width(6.dp))
            Text(text = "65–128 ·", fontSize = 11.5f.sp, color = c.ink3)
            Spacer(Modifier.width(6.dp))
            Text(text = secondary, fontSize = 11.5f.sp, color = c.ink3, fontFamily = mono)
        }
        Spacer(Modifier.weight(1f))
        if (fieldList.isNotEmpty()) {
            Text(text = fieldList, fontSize = 11.5f.sp, color = c.ink3)
        }
    }
}

// ──────────────────────────────────────────────────────────────────────
// Bit math
// ──────────────────────────────────────────────────────────────────────

private const val DEFAULT_HEX = "303801000E800681"
private const val ZERO_HEX = "0000000000000000"

private val FRIENDLY_NAMES: Map<Int, String> = mapOf(
    1 to "Secondary bitmap",
    2 to "PAN",
    3 to "Processing Code",
    4 to "Amount, Transaction",
    7 to "Transmission D/T",
    11 to "STAN",
    12 to "Time, Local",
    13 to "Date, Local",
    14 to "Date, Expiration",
    18 to "Merchant Type",
    22 to "POS Entry Mode",
    23 to "Card Seq #",
    25 to "POS Cond. Code",
    32 to "Acquirer ID",
    35 to "Track 2",
    41 to "Terminal ID",
    42 to "Card Acceptor ID",
    49 to "Currency",
    52 to "PIN Data",
    55 to "ICC Data",
    60 to "Reserved",
    62 to "Reserved",
    64 to "MAC",
)

/**
 * Decode [hex] (whitespace tolerated, padded out to 16 bytes) into the
 * set of 1-based bits that are on. Bits are numbered MSB-first per
 * byte, matching ISO-8583.
 */
private fun deriveBits(hex: String): Set<Int> {
    val clean = hex.replace(Regex("\\s+"), "")
    val bytes = IntArray(16)
    var i = 0
    while (i + 1 < clean.length && i / 2 < 16) {
        bytes[i / 2] = clean.substring(i, i + 2).toIntOrNull(16) ?: 0
        i += 2
    }
    val out = mutableSetOf<Int>()
    for (bit in 1..128) {
        val byteIdx = (bit - 1) / 8
        if (byteIdx >= bytes.size) break
        val mask = 0x80 shr ((bit - 1) % 8)
        if ((bytes[byteIdx] and mask) != 0) out += bit
    }
    return out
}

/**
 * Flip [bit] (1-based) in [hex] and return the new hex string. If the
 * resulting buffer has no secondary bits set and bit 1 is clear, the
 * trailing zero bytes are dropped so the primary-only case stays
 * compact (8 bytes / 16 hex chars).
 */
private fun toggleBit(hex: String, bit: Int): String {
    val clean = hex.replace(Regex("\\s+"), "").padEnd(32, '0')
    val bytes = IntArray(16)
    for (i in 0 until 16) {
        val s = clean.substring(i * 2, i * 2 + 2)
        bytes[i] = s.toIntOrNull(16) ?: 0
    }
    val byteIdx = (bit - 1) / 8
    val mask = 0x80 shr ((bit - 1) % 8)
    bytes[byteIdx] = bytes[byteIdx] xor mask

    // Was the original input wider than the primary bitmap?
    val originalWide = clean.trimEnd('0').length > 16
    val needsSecondary = originalWide || bit > 64 || (bytes[0] and 0x80) != 0
    val effective = if (needsSecondary) bytes else bytes.copyOfRange(0, 8)
    return effective.joinToString("") {
        (it and 0xFF).toString(16).padStart(2, '0').uppercase()
    }
}

/** Insert a space every two hex chars: `"AABBCC" -> "AA BB CC"`. */
private fun formatHex(s: String): String =
    s.chunked(2).joinToString(" ")
