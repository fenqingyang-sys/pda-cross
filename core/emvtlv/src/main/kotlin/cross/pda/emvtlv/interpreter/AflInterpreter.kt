package cross.pda.emvtlv.interpreter

/**
 * One 4-byte record inside the AFL (Application File Locator, tag 94).
 *
 * - [sfi] is the Short File Identifier extracted from the high 5 bits of byte
 *   1 (valid range 1..30 per EMV Book 3 §5.3.2).
 * - [firstRecord] / [lastRecord] are the inclusive record numbers to READ.
 * - [offlineAuthRecords] is the count of records -- starting from
 *   [firstRecord] -- that participate in offline data authentication. It must
 *   not exceed `lastRecord - firstRecord + 1`.
 */
data class AflEntry(
    val sfi: Int,
    val firstRecord: Int,
    val lastRecord: Int,
    val offlineAuthRecords: Int,
)

/** Decoded AFL. [raw] is the original concatenated 4-byte records. */
data class Afl(val entries: List<AflEntry>, val raw: ByteArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Afl) return false
        if (entries != other.entries) return false
        if (!raw.contentEquals(other.raw)) return false
        return true
    }

    override fun hashCode(): Int {
        var result = entries.hashCode()
        result = 31 * result + raw.contentHashCode()
        return result
    }
}

/**
 * Strict AFL decoder.
 *
 * Rejects malformed encodings eagerly rather than tolerating them:
 * - length must be a multiple of 4 bytes
 * - low 3 bits of the first byte of each record must be 000 (spec reserves
 *   them for future use)
 * - SFI must be in 1..30 (0 and 31 are RFU per EMV Book 3 §5.3.2)
 * - firstRecord must be <= lastRecord
 * - offlineAuthRecords must not exceed the record span
 *
 * This matches the PDA codebase convention of failing fast on malformed card
 * data rather than silently accepting it into downstream processing.
 */
object AflInterpreter {

    private const val TAG = "AFL"

    fun decode(value: ByteArray): Afl {
        if (value.size % 4 != 0) {
            throw InterpretException.WrongLength(
                tag = TAG,
                expected = 0..Int.MAX_VALUE,
                actual = value.size,
            )
        }
        val entries = (0 until value.size / 4).map { i ->
            val offset = i * 4
            val b0 = value[offset].toInt() and 0xFF
            val first = value[offset + 1].toInt() and 0xFF
            val last = value[offset + 2].toInt() and 0xFF
            val offlineAuth = value[offset + 3].toInt() and 0xFF

            if ((b0 and 0x07) != 0) {
                throw InterpretException.Malformed(
                    tag = TAG,
                    reason = "record ${i + 1}: low 3 bits of SFI byte must be 0",
                )
            }
            val sfi = b0 ushr 3
            if (sfi !in 1..30) {
                throw InterpretException.Malformed(
                    tag = TAG,
                    reason = "record ${i + 1}: SFI $sfi out of valid range 1..30",
                )
            }
            if (first > last) {
                throw InterpretException.Malformed(
                    tag = TAG,
                    reason = "record ${i + 1}: firstRecord $first > lastRecord $last",
                )
            }
            val span = last - first + 1
            if (offlineAuth > span) {
                throw InterpretException.Malformed(
                    tag = TAG,
                    reason = "record ${i + 1}: offlineAuthRecords $offlineAuth exceeds span $span",
                )
            }
            AflEntry(
                sfi = sfi,
                firstRecord = first,
                lastRecord = last,
                offlineAuthRecords = offlineAuth,
            )
        }
        return Afl(entries = entries, raw = value.copyOf())
    }
}
