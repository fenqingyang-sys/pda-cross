package cross.pda.nac

/**
 * V11 NAC framing codec, ported from
 * `pda_nac_proxy.dll PdaNacProxy_NacFmt_Encode`.
 *
 * Wire layout:
 * ```
 *   +-----+----+----+--------+-----+-----+
 *   | STX | LL | LL |  body  | ETX | LRC |
 *   |0x02 |MSB |LSB |  ...   |0x03 |  ^^ |
 *   +-----+----+----+--------+-----+-----+
 * ```
 *
 *  - STX is always `0x02`, ETX is always `0x03`.
 *  - LL is a 2-byte length prefix; the actual encoding is selected by
 *    [LengthMode]:
 *      - [LengthMode.BINARY]     — raw big-endian unsigned 16-bit integer.
 *      - [LengthMode.BCD_PACKED] — 4 BCD digits packed into 2 bytes,
 *        i.e. `(d0 d1) (d2 d3)` where `d0..d3` are decimal digits.
 *  - LRC is the XOR of `LL_hi`, `LL_lo`, `ETX`, and every body byte.
 *  - Body length is bounded by [MAX_BODY] (`0xfc00` = 64512); the original
 *    DLL refuses anything larger.
 */
object StxEtxLrcCodec {

    const val STX: Byte = 0x02
    const val ETX: Byte = 0x03

    /** Hard cap on the body length, matching the source DLL. */
    const val MAX_BODY: Int = 0xfc00

    /** Maximum body length representable as 4 BCD digits. */
    private const val BCD_PACKED_MAX_BODY: Int = 9_999

    /** Length-prefix encoding, mirroring the DLL's `length_mode` switch. */
    enum class LengthMode { BINARY, BCD_PACKED }

    /**
     * Thrown by [decode] for any structural / integrity failure: short
     * buffer, bad STX/ETX, length mismatch, BCD nibble out of range, or
     * LRC mismatch.
     */
    class DecodeError(message: String) : RuntimeException(message)

    /**
     * Wrap [body] into a NAC frame. Throws [IllegalArgumentException] if
     * the body exceeds [MAX_BODY], or — for [LengthMode.BCD_PACKED] —
     * exceeds the 4-digit BCD representation cap.
     */
    fun encode(body: ByteArray, lengthMode: LengthMode = LengthMode.BINARY): ByteArray {
        require(body.size <= MAX_BODY) {
            "body length ${body.size} exceeds max $MAX_BODY"
        }
        val (llHi, llLo) = encodeLength(body.size, lengthMode)

        val out = ByteArray(1 + 2 + body.size + 1 + 1)
        var offset = 0
        out[offset++] = STX
        out[offset++] = llHi
        out[offset++] = llLo
        body.copyInto(out, offset); offset += body.size
        out[offset++] = ETX
        out[offset] = computeLrc(llHi, llLo, body)
        return out
    }

    /**
     * Parse [frame] back to its body bytes, verifying STX/ETX placement,
     * the declared length, and the LRC. Throws [DecodeError] on any
     * inconsistency.
     */
    fun decode(frame: ByteArray, lengthMode: LengthMode = LengthMode.BINARY): ByteArray {
        // Minimum envelope: STX + LL_hi + LL_lo + ETX + LRC = 5 bytes.
        if (frame.size < 5) {
            throw DecodeError(
                "frame too short: need at least 5 bytes, got ${frame.size}"
            )
        }
        if (frame[0] != STX) {
            throw DecodeError(
                "expected STX 0x%02X at offset 0, got 0x%02X".format(STX, frame[0])
            )
        }

        val llHi = frame[1]
        val llLo = frame[2]
        val declaredLen = decodeLength(llHi, llLo, lengthMode)
        if (declaredLen > MAX_BODY) {
            throw DecodeError(
                "declared body length $declaredLen exceeds max $MAX_BODY"
            )
        }

        val expectedTotal = 1 + 2 + declaredLen + 1 + 1
        if (frame.size != expectedTotal) {
            throw DecodeError(
                "frame size ${frame.size} does not match expected $expectedTotal " +
                    "(declared body length $declaredLen)"
            )
        }

        val etxOffset = 3 + declaredLen
        if (frame[etxOffset] != ETX) {
            throw DecodeError(
                "expected ETX 0x%02X at offset $etxOffset, got 0x%02X"
                    .format(ETX, frame[etxOffset])
            )
        }

        val body = frame.copyOfRange(3, 3 + declaredLen)
        val expectedLrc = computeLrc(llHi, llLo, body)
        val actualLrc = frame[etxOffset + 1]
        if (actualLrc != expectedLrc) {
            throw DecodeError(
                "LRC mismatch: expected 0x%02X, got 0x%02X"
                    .format(expectedLrc, actualLrc)
            )
        }

        return body
    }

    // ---- Internals -----------------------------------------------------

    /** Compute LRC = XOR(LL_hi, LL_lo, ETX, body[0..n-1]). */
    private fun computeLrc(llHi: Byte, llLo: Byte, body: ByteArray): Byte {
        var lrc = (llHi.toInt() and 0xFF) xor (llLo.toInt() and 0xFF) xor (ETX.toInt() and 0xFF)
        for (b in body) {
            lrc = lrc xor (b.toInt() and 0xFF)
        }
        return lrc.toByte()
    }

    /** Encode [length] into the 2-byte LL prefix per [mode]. */
    private fun encodeLength(length: Int, mode: LengthMode): Pair<Byte, Byte> = when (mode) {
        LengthMode.BINARY -> {
            ((length ushr 8) and 0xFF).toByte() to (length and 0xFF).toByte()
        }
        LengthMode.BCD_PACKED -> {
            require(length <= BCD_PACKED_MAX_BODY) {
                "body length $length exceeds BCD-packed max $BCD_PACKED_MAX_BODY"
            }
            val digits = length.toString().padStart(4, '0')
            val d0 = digits[0].digitToInt()
            val d1 = digits[1].digitToInt()
            val d2 = digits[2].digitToInt()
            val d3 = digits[3].digitToInt()
            ((d0 shl 4) or d1).toByte() to ((d2 shl 4) or d3).toByte()
        }
    }

    /** Decode the 2-byte LL prefix per [mode]. */
    private fun decodeLength(llHi: Byte, llLo: Byte, mode: LengthMode): Int = when (mode) {
        LengthMode.BINARY -> {
            ((llHi.toInt() and 0xFF) shl 8) or (llLo.toInt() and 0xFF)
        }
        LengthMode.BCD_PACKED -> {
            val n0 = (llHi.toInt() ushr 4) and 0x0F
            val n1 = llHi.toInt() and 0x0F
            val n2 = (llLo.toInt() ushr 4) and 0x0F
            val n3 = llLo.toInt() and 0x0F
            if (n0 > 9 || n1 > 9 || n2 > 9 || n3 > 9) {
                throw DecodeError(
                    "BCD-packed length contains non-decimal nibble: " +
                        "0x%02X 0x%02X".format(llHi, llLo)
                )
            }
            n0 * 1000 + n1 * 100 + n2 * 10 + n3
        }
    }
}
