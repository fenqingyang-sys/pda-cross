package cross.pda.emvtlv

/**
 * ISO 8825 / BER-TLV parser for EMV / PBOC / contactless data.
 *
 * Implements:
 * - 1..[MAX_TAG_BYTES] byte tags per BER rules (low 5 bits of first byte =
 *   0x1F signals continuation; high bit of each following byte chains to the
 *   next; high bit 0 ends the tag).
 * - BER length: short form (<= 0x7F), long-form 0x81..0x84, indefinite 0x80
 *   rejected, 0x85..0xFF rejected.
 * - Constructed/primitive split on bit 6 of the FIRST tag byte. Constructed
 *   values are recursively parsed as more TLV; primitive values are opaque.
 * - Optional `ffAsNull`: 0xFF bytes at any nesting level (between siblings,
 *   leading, trailing, or inside a constructed template) are padding and
 *   skipped. When disabled, a leading 0xFF raises [TlvException.MalformedTag].
 *
 * All errors are [TlvException] subclasses carrying the offending byte offset.
 * See reports/13 §3.1–3.3 for the spec this implements.
 */
object TlvParser {

    /**
     * Maximum number of bytes the parser will consume for a single tag. BER
     * itself has no hard cap, but real EMV tags stay within 4 bytes
     * (`DF` + 3 continuation bytes). Capping here turns a runaway "every byte
     * has high bit set" sequence into [TlvException.MalformedTag] instead of
     * silently eating the rest of the buffer.
     */
    private const val MAX_TAG_BYTES = 4

    /** Defensive recursion cap for constructed templates. Real EMV nesting is shallow. */
    private const val MAX_CONSTRUCTED_DEPTH = 32

    // Bit masks.
    private const val TAG_CONTINUES_MASK = 0x1F   // low 5 bits of first tag byte
    private const val CONSTRUCTED_MASK = 0x20     // bit 6 of first tag byte
    private const val CONTINUATION_MASK = 0x80    // high bit of continuation byte

    /**
     * Parse [bytes] as a sequence of top-level TLV entries.
     *
     * @param ffAsNull when true, 0xFF padding bytes at any nesting level are
     *   silently skipped. When false, a 0xFF where a tag is expected raises
     *   [TlvException.MalformedTag].
     */
    fun parse(bytes: ByteArray, ffAsNull: Boolean = true): List<TlvNode> =
        parseRange(bytes, 0, bytes.size, ffAsNull, depth = 0)

    /**
     * Parse exactly the byte window [start, end) into a flat list of TLV
     * nodes. Used both for the top level and recursively for constructed
     * template bodies. If the last node doesn't land precisely on [end],
     * something is structurally wrong and [TlvException.Truncated] is raised.
     */
    private fun parseRange(
        bytes: ByteArray,
        start: Int,
        end: Int,
        ffAsNull: Boolean,
        depth: Int,
    ): List<TlvNode> {
        if (depth > MAX_CONSTRUCTED_DEPTH) {
            throw TlvException.MalformedTag(start, "constructed TLV nesting exceeds $MAX_CONSTRUCTED_DEPTH")
        }
        val nodes = mutableListOf<TlvNode>()
        var offset = start
        while (offset < end) {
            val firstByte = bytes[offset].toInt() and 0xFF
            if (firstByte == 0xFF) {
                // Per spec: when ffAsNull=true, 0xFF is padding at any nesting
                // level — skip it. When ffAsNull=false, a 0xFF where a tag is
                // expected is explicitly a malformed tag (even though it
                // structurally starts a multi-byte tag in strict BER).
                if (ffAsNull) {
                    offset++
                    continue
                }
                throw TlvException.MalformedTag(
                    offset,
                    "0xFF is reserved as padding; enable ffAsNull to skip it",
                )
            }

            val (tagInfo, afterTag) = readTag(bytes, offset, end)
            val (length, afterLength) = readLength(bytes, afterTag, end)

            if (length > end - afterLength) {
                throw TlvException.Truncated(
                    expected = length,
                    actual = end - afterLength,
                    offset = afterLength,
                )
            }
            val valueEnd = afterLength + length

            val value = bytes.copyOfRange(afterLength, valueEnd)
            val children = if (tagInfo.constructed) {
                parseRange(bytes, afterLength, valueEnd, ffAsNull, depth + 1)
            } else {
                emptyList()
            }

            nodes.add(
                TlvNode(
                    tag = tagInfo.hex,
                    tagClass = if (tagInfo.constructed) TlvClass.CONSTRUCTED else TlvClass.PRIMITIVE,
                    value = value,
                    children = children,
                )
            )
            offset = valueEnd
        }
        return nodes.toList()
    }

    /** Intermediate tag descriptor returned by [readTag]. */
    private data class TagInfo(val hex: String, val constructed: Boolean)

    /**
     * Read a single tag starting at [offset]. Consumes 1..[MAX_TAG_BYTES]
     * bytes. Throws [TlvException.MalformedTag] if the buffer ends mid-tag or
     * the continuation cap is exceeded.
     *
     * Returns the tag info plus the offset of the first byte after the tag.
     */
    private fun readTag(bytes: ByteArray, offset: Int, end: Int): Pair<TagInfo, Int> {
        if (offset >= end) {
            throw TlvException.MalformedTag(offset, "expected tag byte, buffer ended")
        }
        val first = bytes[offset].toInt() and 0xFF
        val constructed = (first and CONSTRUCTED_MASK) != 0

        val hex = StringBuilder(8)
        appendHex(hex, first)

        // Single-byte tag: low 5 bits != 0x1F.
        if ((first and TAG_CONTINUES_MASK) != TAG_CONTINUES_MASK) {
            return TagInfo(hex.toString(), constructed) to offset + 1
        }

        // Multi-byte tag: read continuation bytes until high bit is 0 or cap
        // is exceeded.
        var cursor = offset + 1
        var tagByteCount = 1
        while (true) {
            if (cursor >= end) {
                throw TlvException.MalformedTag(
                    offset,
                    "multi-byte tag ran past end of buffer",
                )
            }
            if (tagByteCount >= MAX_TAG_BYTES) {
                throw TlvException.MalformedTag(
                    offset,
                    "tag exceeds $MAX_TAG_BYTES bytes",
                )
            }
            val b = bytes[cursor].toInt() and 0xFF
            appendHex(hex, b)
            cursor++
            tagByteCount++
            if ((b and CONTINUATION_MASK) == 0) {
                return TagInfo(hex.toString(), constructed) to cursor
            }
        }
    }

    /**
     * Read a BER length starting at [offset]. Returns the decoded length plus
     * the offset of the first value byte.
     *
     * Rules:
     * - `<= 0x7F` short form.
     * - `0x80` indefinite — rejected.
     * - `0x81..0x84` long form, that many bytes follow.
     * - `>= 0x85` rejected.
     */
    private fun readLength(bytes: ByteArray, offset: Int, end: Int): Pair<Int, Int> {
        if (offset >= end) {
            throw TlvException.MalformedLength(offset, "expected length byte, buffer ended")
        }
        val first = bytes[offset].toInt() and 0xFF

        if (first <= 0x7F) {
            return first to offset + 1
        }
        if (first == 0x80) {
            throw TlvException.IndefiniteLength(offset)
        }
        if (first >= 0x85) {
            throw TlvException.MalformedLength(
                offset,
                "length first byte 0x${"%02X".format(first)} out of supported range",
            )
        }

        val byteCount = first - 0x80  // 1..4
        val lengthStart = offset + 1
        val lengthEnd = lengthStart + byteCount
        if (lengthEnd > end) {
            throw TlvException.MalformedLength(
                offset,
                "long-form length needs $byteCount bytes, buffer has ${end - lengthStart}",
            )
        }
        var value = 0
        for (i in 0 until byteCount) {
            value = (value shl 8) or (bytes[lengthStart + i].toInt() and 0xFF)
        }
        if (value < 0) {
            // 4-byte length with high bit set; our internal API stays Int-based.
            throw TlvException.MalformedLength(offset, "length overflows Int")
        }
        return value to lengthEnd
    }

    private fun appendHex(sb: StringBuilder, value: Int) {
        sb.append(HEX_CHARS[(value ushr 4) and 0x0F])
        sb.append(HEX_CHARS[value and 0x0F])
    }

    private val HEX_CHARS = "0123456789ABCDEF".toCharArray()
}
