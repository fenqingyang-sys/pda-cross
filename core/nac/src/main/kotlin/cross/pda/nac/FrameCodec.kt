package cross.pda.nac

/**
 * Result of [FrameCodec.decode]: the stripped header (may be empty) and the
 * inner ISO 8583 payload.
 *
 * `ByteArray` uses reference equality by default; both [equals] and
 * [hashCode] are overridden to compare content so tests can assert with
 * plain `shouldBe` / `==` on whole frames.
 */
data class DecodedFrame(val header: ByteArray, val payload: ByteArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecodedFrame) return false
        if (!header.contentEquals(other.header)) return false
        if (!payload.contentEquals(other.payload)) return false
        return true
    }

    override fun hashCode(): Int {
        var result = header.contentHashCode()
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

/**
 * Codec for the outer NAC frame: `[header][length][payload]`.
 *
 * - Length counts only the payload, never the header or the length prefix.
 * - BCD length is fixed at 2 bytes (4 packed decimal digits, 0..9999).
 * - ASCII length is fixed at 4 bytes (4 decimal digits, 0..9999).
 * - BINARY length is fixed at 1 byte (raw big-endian, 0..255).
 * - [LengthFormat.NONE] emits/reads no length prefix.
 *
 * See reports/12 §4 for the spec this implements.
 */
object FrameCodec {

    /** Upper bound imposed by the 4-digit length prefix on both BCD and ASCII formats. */
    private const val MAX_PAYLOAD = 9999

    /** Upper bound imposed by the 1-byte BINARY length prefix. */
    private const val MAX_BINARY_PAYLOAD = 255

    /** Wrap [payload] into a NAC frame per [spec]. */
    fun encode(payload: ByteArray, spec: FrameSpec): ByteArray {
        when (spec.lengthFormat) {
            LengthFormat.NONE -> Unit
            LengthFormat.BCD, LengthFormat.ASCII -> require(payload.size <= MAX_PAYLOAD) {
                "payload length ${payload.size} exceeds max $MAX_PAYLOAD for ${spec.lengthFormat}"
            }
            LengthFormat.BINARY -> require(payload.size <= MAX_BINARY_PAYLOAD) {
                "payload length ${payload.size} exceeds max $MAX_BINARY_PAYLOAD for BINARY"
            }
        }
        val lengthBytes = when (spec.lengthFormat) {
            LengthFormat.NONE -> ByteArray(0)
            LengthFormat.BCD -> encodeBcdLength(payload.size)
            LengthFormat.ASCII -> encodeAsciiLength(payload.size)
            LengthFormat.BINARY -> byteArrayOf(payload.size.toByte())
        }
        val out = ByteArray(spec.header.size + lengthBytes.size + payload.size)
        var offset = 0
        spec.header.copyInto(out, offset); offset += spec.header.size
        lengthBytes.copyInto(out, offset); offset += lengthBytes.size
        payload.copyInto(out, offset)
        return out
    }

    /** Parse [frame] back into header + payload per [spec]. */
    fun decode(frame: ByteArray, spec: FrameSpec): DecodedFrame {
        // 1. Header: strip and verify if spec declares one.
        var cursor = 0
        val header: ByteArray = if (spec.header.isNotEmpty()) {
            if (frame.size < spec.header.size) {
                throw FrameException.TooShort(expected = spec.header.size, actual = frame.size)
            }
            val actual = frame.copyOfRange(0, spec.header.size)
            if (!actual.contentEquals(spec.header)) {
                throw FrameException.HeaderMismatch(expected = spec.header, actual = actual)
            }
            cursor = spec.header.size
            actual
        } else {
            ByteArray(0)
        }

        // 2. Length prefix: decode if the format demands one.
        val declaredLength: Int = when (spec.lengthFormat) {
            LengthFormat.NONE -> frame.size - cursor
            LengthFormat.BCD -> {
                if (frame.size - cursor < 2) {
                    throw FrameException.TooShort(expected = cursor + 2, actual = frame.size)
                }
                val len = decodeBcdLength(frame[cursor], frame[cursor + 1])
                cursor += 2
                len
            }
            LengthFormat.ASCII -> {
                if (frame.size - cursor < 4) {
                    throw FrameException.TooShort(expected = cursor + 4, actual = frame.size)
                }
                val len = decodeAsciiLength(frame, cursor)
                cursor += 4
                len
            }
            LengthFormat.BINARY -> {
                if (frame.size - cursor < 1) {
                    throw FrameException.TooShort(expected = cursor + 1, actual = frame.size)
                }
                val len = frame[cursor].toInt() and 0xFF
                cursor += 1
                len
            }
        }

        // 3. Payload: for BCD/ASCII the declared length must match remaining
        // bytes exactly. NONE has no prefix to check against (declaredLength
        // was set to the remainder above), so the bounds check is skipped.
        val remaining = frame.size - cursor
        if (spec.lengthFormat != LengthFormat.NONE) {
            if (declaredLength > remaining) {
                throw FrameException.TooShort(expected = cursor + declaredLength, actual = frame.size)
            }
            if (declaredLength < remaining) {
                throw FrameException.LengthMismatch(declared = declaredLength, actual = remaining)
            }
        }
        val payload = frame.copyOfRange(cursor, cursor + declaredLength)
        return DecodedFrame(header = header, payload = payload)
    }

    // ---- length encoders ----------------------------------------------------

    private fun encodeBcdLength(length: Int): ByteArray {
        // 4 decimal digits, packed high-nibble first.
        val d0 = (length / 1000) % 10
        val d1 = (length / 100) % 10
        val d2 = (length / 10) % 10
        val d3 = length % 10
        return byteArrayOf(
            ((d0 shl 4) or d1).toByte(),
            ((d2 shl 4) or d3).toByte(),
        )
    }

    private fun encodeAsciiLength(length: Int): ByteArray {
        val text = length.toString().padStart(4, '0')
        return text.toByteArray(Charsets.US_ASCII)
    }

    // ---- length decoders ----------------------------------------------------

    private fun decodeBcdLength(b0: Byte, b1: Byte): Int {
        val n0 = (b0.toInt() ushr 4) and 0x0F
        val n1 = b0.toInt() and 0x0F
        val n2 = (b1.toInt() ushr 4) and 0x0F
        val n3 = b1.toInt() and 0x0F
        if (n0 > 9 || n1 > 9) throw FrameException.InvalidBcdDigit(b0)
        if (n2 > 9 || n3 > 9) throw FrameException.InvalidBcdDigit(b1)
        return n0 * 1000 + n1 * 100 + n2 * 10 + n3
    }

    private fun decodeAsciiLength(frame: ByteArray, offset: Int): Int {
        var value = 0
        for (i in 0 until 4) {
            val b = frame[offset + i]
            val digit = b.toInt() and 0xFF
            if (digit < 0x30 || digit > 0x39) throw FrameException.InvalidAsciiDigit(b)
            value = value * 10 + (digit - 0x30)
        }
        return value
    }
}
