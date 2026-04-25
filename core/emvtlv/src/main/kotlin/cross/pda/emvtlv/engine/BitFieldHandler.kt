package cross.pda.emvtlv.engine

import cross.pda.emvtlv.dict.BitFieldDict
import cross.pda.emvtlv.dict.BitFieldEntry

/**
 * Generic bit-field interpreter — the EmvTLV equivalent of PDA's
 * `0x41a550` helper backed by the table at `0x63e070`.
 *
 * Output convention (matches `reverse_pages` documentation):
 * - Print one line per bit that is **set** to 1 in the value.
 * - Skip bits whose label is "RFU" entirely (set or not) — the source
 *   tables include explicit "RFU" placeholders for many positions; PDA
 *   skips them in the rendered output.
 * - Then append every special-rule line (free-form Chinese descriptions
 *   from the source `specials[]` array) verbatim.
 *
 * Returns null when no entry exists for (tag, spec); the caller is then
 * expected to try the next dispatch step.
 *
 * Length rule: the value must be exactly `ceil(maxByte / 1)` bytes where
 * `maxByte` is the highest byte index referenced by the dictionary for the
 * given (tag, spec). Mismatch produces a "Length error: …" string rather
 * than throwing — matches the PDA UI's "show the error in place" style.
 */
class BitFieldHandler(private val dict: BitFieldDict) {

    fun interpret(tag: String, spec: Int, value: ByteArray): String? {
        val entries = dict.lookup(tag, spec)
        if (entries.isEmpty()) return null

        val expectedBytes = entries.maxOf { it.byte }
        if (value.size != expectedBytes) {
            return "Length error: tag $tag (spec=$spec) expects $expectedBytes byte(s), got ${value.size}"
        }

        val sb = StringBuilder()
        var hadAnyLine = false
        // Render in dictionary order (already byte-ascending, bit-descending in the source).
        for (e in entries) {
            if (isRfu(e.text)) continue
            if (!isBitSet(value, e.byte, e.bit)) continue
            if (hadAnyLine) sb.append('\n')
            sb.append("Byte ").append(e.byte)
                .append(" Bit ").append(e.bit)
                .append(": ").append(e.text)
            hadAnyLine = true
        }
        for (line in dict.specialsFor(tag, spec)) {
            if (hadAnyLine) sb.append('\n')
            sb.append(line)
            hadAnyLine = true
        }
        if (!hadAnyLine) {
            // Match the convention used by the legacy ActionCode renderer.
            return "(no defined bits set)"
        }
        return sb.toString()
    }

    private fun isBitSet(value: ByteArray, byteIdx1: Int, bitIdx1: Int): Boolean {
        val b = value[byteIdx1 - 1].toInt() and 0xFF
        val mask = 1 shl (bitIdx1 - 1)
        return (b and mask) != 0
    }

    /** "RFU" placeholders may appear in any case with surrounding whitespace. */
    private fun isRfu(text: String): Boolean = text.trim().equals("RFU", ignoreCase = true)
}

/** Convenience extension used by tests/registry that need [BitFieldEntry]s. */
internal fun BitFieldDict.entriesFor(tag: String, spec: Int): List<BitFieldEntry> = lookup(tag, spec)
