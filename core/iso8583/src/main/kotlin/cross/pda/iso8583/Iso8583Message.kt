package cross.pda.iso8583

/**
 * An ISO 8583 message: a 4-character MTI plus a map from bit number
 * (2..128) to the raw field value as the caller supplied it.
 *
 * The caller is responsible for providing bytes in the form the
 * matching [BitSpec] expects (e.g. "digits as ASCII bytes" for an
 * `N` field encoded as ASCII).
 *
 * Bit 1 is reserved for the secondary-bitmap flag and must NOT
 * appear as a data field; constructing a message with bit 1 in
 * [fields] raises [IllegalArgumentException].
 *
 * Ownership: the message treats [fields] and every contained
 * [ByteArray] as owned by itself. Callers should not mutate the
 * passed map or arrays after construction — this type does not
 * defensively copy.
 */
data class Iso8583Message(
    val mti: String,
    val fields: Map<Int, ByteArray>,
) {
    init {
        require(mti.length == 4 && mti.all { it in '0'..'9' }) {
            "MTI must be exactly 4 decimal digits, got '$mti'"
        }
        fields.keys.forEach { bit ->
            require(bit in 2..128) { "field bit must be in 2..128, got $bit" }
        }
    }

    /** Convenience: look up a field value, or `null` if absent. */
    operator fun get(bit: Int): ByteArray? = fields[bit]

    /** Convenience: is [bit] present in [fields]. */
    operator fun contains(bit: Int): Boolean = bit in fields

    // The default data-class equals/hashCode use reference equality on
    // ByteArray, which is almost never what callers want. Compare the
    // payloads byte-by-byte instead.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Iso8583Message) return false
        if (mti != other.mti) return false
        if (fields.size != other.fields.size) return false
        for ((bit, bytes) in fields) {
            val theirs = other.fields[bit] ?: return false
            if (!bytes.contentEquals(theirs)) return false
        }
        return true
    }

    override fun hashCode(): Int {
        var result = mti.hashCode()
        // Accumulate fields in ascending bit order with a polynomial hash so
        // the result stays stable across map iteration order variations yet
        // remains bit-position-sensitive. A purely XOR accumulation would
        // collide on swapped `(bit, value)` pairs whose per-entry hashes
        // happen to match.
        for (bit in fields.keys.sorted()) {
            val bytes = fields.getValue(bit)
            result = 31 * result + bit
            result = 31 * result + bytes.contentHashCode()
        }
        return result
    }
}
