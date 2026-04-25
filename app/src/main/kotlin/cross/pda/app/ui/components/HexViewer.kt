package cross.pda.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts

@Immutable
data class HexLine(
    val offset: String,
    val bytes: String,
    val ascii: String,
)

/**
 * Three-column hex grid (offset / bytes / ascii) like the CSS `.hex-grid`.
 * Pass already-formatted [HexLine]s, one per row.
 */
@Composable
fun HexViewer(
    lines: List<HexLine>,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(vertical = 12.dp),
    bordered: Boolean = false,
) {
    val c = pdaColors()
    val mono = pdaFonts().mono
    Box(
        modifier
            .let {
                if (bordered) it
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.surface)
                    .border(1.dp, c.hairline, RoundedCornerShape(8.dp))
                else it.background(c.surface)
            },
    ) {
        LazyColumn(contentPadding = contentPadding) {
            items(lines) { line ->
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = line.offset,
                        modifier = Modifier.width(90.dp).padding(start = 16.dp),
                        color = c.ink4,
                        fontSize = 12.sp,
                        fontFamily = mono,
                        lineHeight = (12 * 1.75f).sp,
                    )
                    Text(
                        text = line.bytes,
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                        color = c.ink,
                        fontSize = 12.sp,
                        fontFamily = mono,
                        lineHeight = (12 * 1.75f).sp,
                    )
                    Text(
                        text = line.ascii,
                        modifier = Modifier
                            .width(180.dp)
                            .padding(start = 12.dp, end = 16.dp),
                        color = c.ink3,
                        fontSize = 12.sp,
                        fontFamily = mono,
                        lineHeight = (12 * 1.75f).sp,
                    )
                }
            }
        }
    }
}

/**
 * Convert a hex string (whitespace tolerated) into [HexLine]s of [bytesPerRow] bytes.
 */
fun hexToLines(hex: String, bytesPerRow: Int = 16): List<HexLine> {
    val clean = hex.replace(Regex("\\s+"), "").uppercase()
    if (clean.isEmpty()) return emptyList()
    val bytes = clean.chunked(2).map { it.padEnd(2, '0') }
    val out = mutableListOf<HexLine>()
    var idx = 0
    while (idx < bytes.size) {
        val row = bytes.subList(idx, minOf(idx + bytesPerRow, bytes.size))
        val offset = "%04X".format(idx)
        val rendered = row.joinToString(" ")
        val ascii = row.joinToString("") {
            val v = it.toInt(16)
            if (v in 32..126) v.toChar().toString() else "."
        }
        out += HexLine(offset, rendered, ascii)
        idx += bytesPerRow
    }
    return out
}

/** Compact monospaced hex block (no offset/ascii columns). */
@Composable
fun HexBlock(
    text: String,
    modifier: Modifier = Modifier,
) {
    val c = pdaColors()
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(c.surface2)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(
            text = text,
            color = c.ink,
            fontFamily = pdaFonts().mono,
            fontSize = 12.sp,
            lineHeight = (12 * 1.75f).sp,
        )
    }
}

/** Section title with trailing horizontal rule. */
@Composable
fun PdaSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    val c = pdaColors()
    Row(
        modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = text.uppercase(),
            color = c.ink3,
            fontSize = 11.sp,
            fontFamily = pdaFonts().sans,
            letterSpacing = (0.06f).sp,
        )
        Box(Modifier.weight(1f).height(1.dp).background(c.hairline))
    }
}
