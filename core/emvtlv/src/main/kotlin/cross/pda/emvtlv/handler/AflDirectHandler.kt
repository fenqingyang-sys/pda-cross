package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * One 4-byte record inside the AFL (Application File Locator, tag 94).
 *
 * - [sfi] is the Short File Identifier extracted from the high 5 bits of
 *   byte 1 (valid range 1..30 per EMV Book 3 §5.3.2).
 * - [firstRecord] / [lastRecord] are the inclusive record numbers to READ.
 * - [offlineAuthRecords] is the count of records — starting from
 *   [firstRecord] — that participate in offline data authentication.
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
 * Direct handler for tag 94 (AFL). Registered at spec=1.
 *
 * Strict — rejects malformed encodings rather than silently accepting them
 * (matches the project convention of failing fast on bad card data). Any
 * structural error is returned as an "AFL malformed: …" line rather than
 * thrown; the registry surfaces the string in the UI's "Inter result" panel.
 */
object AflDirectHandler : DirectHandler {

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size % 4 != 0) {
            return "Length error: AFL expects a multiple of 4 bytes, got ${value.size}"
        }
        val afl = try {
            decode(value)
        } catch (e: IllegalArgumentException) {
            return "AFL malformed: ${e.message ?: "unknown"}"
        }
        return render(afl)
    }

    /** Pure decode — exposed for tests. Throws [IllegalArgumentException] on bad data. */
    fun decode(value: ByteArray): Afl {
        require(value.size % 4 == 0) { "AFL length ${value.size} is not a multiple of 4" }
        val entries = (0 until value.size / 4).map { i ->
            val offset = i * 4
            val b0 = value[offset].toInt() and 0xFF
            val first = value[offset + 1].toInt() and 0xFF
            val last = value[offset + 2].toInt() and 0xFF
            val offlineAuth = value[offset + 3].toInt() and 0xFF

            require((b0 and 0x07) == 0) {
                "record ${i + 1}: low 3 bits of SFI byte must be 0"
            }
            val sfi = b0 ushr 3
            require(sfi in 1..30) { "record ${i + 1}: SFI $sfi out of valid range 1..30" }
            require(first <= last) {
                "record ${i + 1}: firstRecord $first > lastRecord $last"
            }
            val span = last - first + 1
            require(offlineAuth <= span) {
                "record ${i + 1}: offlineAuthRecords $offlineAuth exceeds span $span"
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

    private fun render(afl: Afl): String = buildString {
        append("AFL")
        if (afl.entries.isEmpty()) {
            append("\n  (no entries)")
            return@buildString
        }
        for ((i, e) in afl.entries.withIndex()) {
            append('\n')
            append("  Entry ").append(i + 1)
                .append(": SFI=").append(e.sfi)
                .append(", records ").append(e.firstRecord)
                .append("..").append(e.lastRecord)
                .append(", offlineAuth=").append(e.offlineAuthRecords)
        }
    }
}
