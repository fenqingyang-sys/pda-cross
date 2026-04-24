package cross.pda.iso8583

import java.util.TreeSet

/**
 * ISO 8583 primary + optional secondary bitmap. Bits are numbered 1..128.
 *
 * Bit 1 of the primary bitmap is reserved for the "secondary bitmap
 * present" flag. Callers should NOT set it directly — the encoder
 * derives it from whether any bit in 65..128 is present.
 *
 * Bit numbering, with bit 1 at the most-significant bit of byte 0:
 *   bit N -> byte ((N - 1) / 8), mask = 1 shl (7 - ((N - 1) % 8))
 */
data class Bitmap(val bits: Set<Int>) {

    init {
        bits.forEach { require(it in 1..128) { "bit must be in 1..128, got $it" } }
        require(1 !in bits) {
            "bit 1 is reserved for the secondary bitmap flag; do not set it directly"
        }
    }

    /** Does this bitmap require a secondary block. */
    fun hasSecondary(): Boolean = bits.any { it in 65..128 }

    /**
     * Encode to 8 bytes (primary only, when no bits 65..128 are set) or
     * 16 bytes (primary with bit 1 set + secondary). Big-endian, bit 1 is
     * the MSB of the first byte.
     */
    fun encode(): ByteArray {
        val hasSecondary = hasSecondary()
        val out = ByteArray(if (hasSecondary) 16 else 8)
        if (hasSecondary) {
            out[0] = (out[0].toInt() or SECONDARY_FLAG_MASK).toByte()
        }
        for (bit in bits) {
            val byteIndex = (bit - 1) / 8
            val bitMask = 1 shl (7 - ((bit - 1) % 8))
            out[byteIndex] = (out[byteIndex].toInt() or bitMask).toByte()
        }
        return out
    }

    companion object {

        private const val SECONDARY_FLAG_MASK: Int = 0x80

        /**
         * Decode starting at `offset` in `bytes`. Reads 8 bytes for the
         * primary, and if the top bit of byte 0 is set also reads 8 more
         * bytes for the secondary. Returns the decoded `Bitmap` plus the
         * number of bytes consumed (8 or 16).
         *
         * The secondary-flag bit (bit 1 of the primary) is metadata, not
         * data, so it is stripped from the returned [Bitmap.bits].
         */
        fun decode(bytes: ByteArray, offset: Int = 0): Pair<Bitmap, Int> {
            require(offset >= 0) { "offset must be non-negative, got $offset" }
            require(offset + 8 <= bytes.size) {
                "need at least 8 bytes for primary bitmap at offset $offset, have ${bytes.size - offset}"
            }
            val firstByte = bytes[offset].toInt() and 0xFF
            val hasSecondary = (firstByte and SECONDARY_FLAG_MASK) != 0
            val consumed = if (hasSecondary) 16 else 8
            require(offset + consumed <= bytes.size) {
                "secondary bitmap flag is set but only ${bytes.size - offset} bytes available at offset $offset, need 16"
            }

            val bits = TreeSet<Int>()
            for (i in 0 until consumed) {
                val b = bytes[offset + i].toInt() and 0xFF
                if (b == 0) continue
                for (j in 0 until 8) {
                    val mask = 1 shl (7 - j)
                    if ((b and mask) != 0) {
                        val bitNumber = i * 8 + j + 1
                        bits.add(bitNumber)
                    }
                }
            }
            // Strip the metadata flag; it's not a data bit.
            bits.remove(1)
            return Bitmap(bits) to consumed
        }
    }
}
