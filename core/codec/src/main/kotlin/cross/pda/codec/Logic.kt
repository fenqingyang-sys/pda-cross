package cross.pda.codec

/**
 * Bytewise logical / shift operators for the V11 LogicPage 6-op set
 * (`→ 01_FUNCTIONAL_PLAN.md F14`, `→ B_algo_diff.md §5`,
 * `→ 01_app_so_dart_ui_reverse.md §3.6.4`).
 *
 * All ops are pure: every call allocates a fresh array, never mutating
 * inputs. AND / OR / XOR require equal-length operands. NOT / LSHIFT /
 * RSHIFT take a single operand (plus shift count for the latter two).
 *
 * Shifts treat the input as a single big-endian bit-string of fixed
 * width (`8 * input.size` bits). Bits shifted past the high or low end
 * are dropped; vacated positions are zero-filled. The output array
 * always has the same length as the input - the caller is responsible
 * for pre-padding when growth is desired.
 *
 * XOR is delegated to [Xor.xor] so the existing protocol code paths
 * (LRC, MAC) and the LogicPage UI use the same byte-level routine.
 */
object Logic {

    /** Bytewise AND. Requires `a.size == b.size`. */
    fun and(a: ByteArray, b: ByteArray): ByteArray {
        require(a.size == b.size) {
            "and requires equal lengths, got ${a.size} and ${b.size}"
        }
        val out = ByteArray(a.size)
        for (i in a.indices) {
            out[i] = ((a[i].toInt() and 0xFF) and (b[i].toInt() and 0xFF)).toByte()
        }
        return out
    }

    /** Bytewise OR. Requires `a.size == b.size`. */
    fun or(a: ByteArray, b: ByteArray): ByteArray {
        require(a.size == b.size) {
            "or requires equal lengths, got ${a.size} and ${b.size}"
        }
        val out = ByteArray(a.size)
        for (i in a.indices) {
            out[i] = ((a[i].toInt() and 0xFF) or (b[i].toInt() and 0xFF)).toByte()
        }
        return out
    }

    /** Bytewise XOR (delegates to [Xor.xor]). Requires `a.size == b.size`. */
    fun xor(a: ByteArray, b: ByteArray): ByteArray = Xor.xor(a, b)

    /** Bytewise complement: `out[i] = ~a[i]`. */
    fun not(a: ByteArray): ByteArray {
        val out = ByteArray(a.size)
        for (i in a.indices) {
            out[i] = (a[i].toInt().inv() and 0xFF).toByte()
        }
        return out
    }

    /**
     * Big-endian left shift by [bits]. The output has the same length as
     * [a]; bits shifted past the MSB are discarded; vacated low bits are
     * zero-filled. `bits` may exceed 8 (whole-byte shifts are honoured).
     *
     * Examples:
     *   `lshift([0x01], 1)        == [0x02]`
     *   `lshift([0xFF], 4)        == [0xF0]`
     *   `lshift([0x01, 0x80], 1)  == [0x03, 0x00]`
     *   `lshift([0x12, 0x34], 8)  == [0x34, 0x00]`
     */
    fun lshift(a: ByteArray, bits: Int): ByteArray {
        require(bits >= 0) { "lshift bits must be non-negative, got $bits" }
        if (a.isEmpty()) return ByteArray(0)
        val out = ByteArray(a.size)
        if (bits == 0) {
            a.copyInto(out)
            return out
        }
        val totalBits = a.size * 8
        if (bits >= totalBits) return out // entire stream shifts out, all zeros
        val byteShift = bits / 8
        val bitShift = bits % 8
        if (bitShift == 0) {
            // Whole-byte shift: copy a[byteShift..] into out[0..].
            for (i in 0 until a.size - byteShift) {
                out[i] = a[i + byteShift]
            }
            return out
        }
        // Mixed byte+bit: combine adjacent source bytes.
        val invBit = 8 - bitShift
        for (i in 0 until a.size - byteShift) {
            val hi = (a[i + byteShift].toInt() and 0xFF) shl bitShift
            val lo = if (i + byteShift + 1 < a.size) {
                (a[i + byteShift + 1].toInt() and 0xFF) ushr invBit
            } else {
                0
            }
            out[i] = ((hi or lo) and 0xFF).toByte()
        }
        return out
    }

    /**
     * Big-endian right shift by [bits]. The output has the same length as
     * [a]; bits shifted past the LSB are discarded; vacated high bits are
     * zero-filled. `bits` may exceed 8.
     *
     * Examples:
     *   `rshift([0xF0], 4)        == [0x0F]`
     *   `rshift([0x01, 0x80], 1)  == [0x00, 0xC0]`
     *   `rshift([0x12, 0x34], 8)  == [0x00, 0x12]`
     */
    fun rshift(a: ByteArray, bits: Int): ByteArray {
        require(bits >= 0) { "rshift bits must be non-negative, got $bits" }
        if (a.isEmpty()) return ByteArray(0)
        val out = ByteArray(a.size)
        if (bits == 0) {
            a.copyInto(out)
            return out
        }
        val totalBits = a.size * 8
        if (bits >= totalBits) return out
        val byteShift = bits / 8
        val bitShift = bits % 8
        if (bitShift == 0) {
            for (i in byteShift until a.size) {
                out[i] = a[i - byteShift]
            }
            return out
        }
        val invBit = 8 - bitShift
        for (i in byteShift until a.size) {
            val lo = (a[i - byteShift].toInt() and 0xFF) ushr bitShift
            val hi = if (i - byteShift - 1 >= 0) {
                (a[i - byteShift - 1].toInt() and 0xFF) shl invBit
            } else {
                0
            }
            out[i] = ((hi or lo) and 0xFF).toByte()
        }
        return out
    }
}
