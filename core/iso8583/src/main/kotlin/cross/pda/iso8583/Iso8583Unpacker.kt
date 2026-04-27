package cross.pda.iso8583

import cross.pda.codec.Bcd
import cross.pda.codec.Hex

/**
 * Byte-level ISO 8583 deserializer. Paired with the packer — the
 * contract is `pack(unpack(x)) == x` and `unpack(pack(m)) == m`.
 *
 * Input layout:
 *   MTI (2 BCD bytes or 4 ASCII bytes)
 *   | primary bitmap (8 bytes) [+ secondary bitmap (8 bytes) if top
 *     bit of primary is set]
 *   | for each set bit (ascending), according to `specs[bit]`:
 *       optional length prefix (LLVAR / LLLVAR) + payload
 *
 * Trailing bytes after the last field are rejected.
 */
object Iso8583Unpacker {

    fun unpack(
        bytes: ByteArray,
        specs: Map<Int, BitSpec>,
        mtiEncoding: Encoding = Encoding.BCD,
    ): Iso8583Message {
        var offset = 0

        // ---- MTI -----------------------------------------------------------
        val (mti, mtiConsumed) = decodeMti(bytes, offset, mtiEncoding)
        offset += mtiConsumed

        // ---- Bitmap --------------------------------------------------------
        val (bitmap, bitmapConsumed) = Bitmap.decode(bytes, offset)
        offset += bitmapConsumed

        // ---- Fields (ascending bit order) ---------------------------------
        // `bitmap.bits` is already a TreeSet, so iteration is ascending.
        val fields = LinkedHashMap<Int, ByteArray>(bitmap.bits.size)
        for (bit in bitmap.bits) {
            val spec = specs[bit]
                ?: throw IllegalArgumentException(
                    "no BitSpec supplied for bit $bit (present in bitmap)"
                )
            val (payload, consumed) = decodeField(bytes, offset, bit, spec)
            fields[bit] = payload
            offset += consumed
        }

        // ---- Trailing-byte guard ------------------------------------------
        require(offset == bytes.size) {
            "trailing bytes after last field: ${bytes.size - offset} bytes leftover"
        }

        return Iso8583Message(mti = mti, fields = fields)
    }

    // --------------------------------------------------------------------
    // MTI
    // --------------------------------------------------------------------

    private fun decodeMti(
        bytes: ByteArray,
        offset: Int,
        encoding: Encoding,
    ): Pair<String, Int> =
        when (encoding) {
            Encoding.BCD -> {
                require(offset + 2 <= bytes.size) {
                    "need 2 bytes for BCD MTI at offset $offset, have ${bytes.size - offset}"
                }
                val slice = bytes.copyOfRange(offset, offset + 2)
                val mti = Bcd.decode(slice, digits = 4, padOnRight = true)
                mti to 2
            }
            Encoding.ASCII -> {
                require(offset + 4 <= bytes.size) {
                    "need 4 bytes for ASCII MTI at offset $offset, have ${bytes.size - offset}"
                }
                val chars = CharArray(4)
                for (i in 0 until 4) {
                    val v = bytes[offset + i].toInt() and 0xFF
                    require(v in 0x30..0x39) {
                        "ASCII MTI byte at index $i is not a digit: 0x%02X".format(v)
                    }
                    chars[i] = v.toChar()
                }
                String(chars) to 4
            }
            Encoding.BINARY -> throw IllegalArgumentException(
                "MTI encoding BINARY is not supported; use BCD or ASCII"
            )
        }

    // --------------------------------------------------------------------
    // Single field
    // --------------------------------------------------------------------

    /**
     * Decode a single field starting at [offset]. Returns (payloadBytes,
     * totalBytesConsumed) where totalBytesConsumed = lengthPrefixBytes +
     * payloadWireBytes.
     */
    private fun decodeField(
        bytes: ByteArray,
        offset: Int,
        bit: Int,
        spec: BitSpec,
    ): Pair<ByteArray, Int> {
        var cur = offset

        // Length prefix (decodes to the "natural length" — digit count for
        // N/Z, char count for A/AN/ANS, byte count for B).
        val (naturalLength, prefixConsumed) = when (spec.lengthType) {
            LengthType.FIXED -> spec.maxLength to 0
            LengthType.LLVAR -> readLengthPrefix(
                bytes, cur, bit, spec.lengthEncoding,
                wireBytes = llvarWireBytes(spec.lengthEncoding),
            )
            LengthType.LLLVAR -> readLengthPrefix(
                bytes, cur, bit, spec.lengthEncoding,
                wireBytes = lllvarWireBytes(spec.lengthEncoding),
            )
            LengthType.LLLLVAR -> readLengthPrefix(
                bytes, cur, bit, spec.lengthEncoding,
                wireBytes = llllvarWireBytes(spec.lengthEncoding),
            )
            LengthType.LLLLLVAR -> readLengthPrefix(
                bytes, cur, bit, spec.lengthEncoding,
                wireBytes = lllllvarWireBytes(spec.lengthEncoding),
            )
        }
        cur += prefixConsumed
        require(naturalLength in 0..spec.maxLength) {
            "bit $bit length prefix $naturalLength exceeds spec.maxLength ${spec.maxLength}"
        }

        // Payload bytes
        val (payload, payloadConsumed) = decodePayload(bytes, cur, bit, spec, naturalLength)
        cur += payloadConsumed

        return payload to (cur - offset)
    }

    private fun llvarWireBytes(enc: Encoding): Int = when (enc) {
        Encoding.BCD -> 1      // 2 BCD digits in 1 byte
        Encoding.ASCII -> 2    // 2 ASCII digits in 2 bytes
        Encoding.BINARY -> 1   // 1 raw byte, 0..255
    }

    private fun lllvarWireBytes(enc: Encoding): Int = when (enc) {
        Encoding.BCD -> 2      // 4 BCD digits in 2 bytes (leading zero)
        Encoding.ASCII -> 3    // 3 ASCII digits in 3 bytes
        Encoding.BINARY -> 2   // 2 raw bytes big-endian, 0..65535
    }

    private fun llllvarWireBytes(enc: Encoding): Int = when (enc) {
        Encoding.BCD -> 2      // 4 BCD digits in 2 bytes (digit string is already even-width; no nibble padding)
        Encoding.ASCII -> 4    // 4 ASCII digits in 4 bytes
        Encoding.BINARY -> 2   // 2 raw bytes big-endian, 0..65535 (covers 9999 max with margin)
    }

    private fun lllllvarWireBytes(enc: Encoding): Int = when (enc) {
        Encoding.BCD -> 3      // 6 BCD digits in 3 bytes (leading zero nibble)
        Encoding.ASCII -> 5    // 5 ASCII digits in 5 bytes
        Encoding.BINARY -> 3   // 3 raw bytes big-endian, 0..16777215 (covers 99999 max with margin)
    }

    /**
     * Shared helper for LLVAR and LLLVAR: read `wireBytes` bytes and parse
     * them as either BCD nibbles (padOnRight=true; for LLLVAR the wire is
     * 2 bytes = 4 nibbles "0xyz" so the leading 0 becomes part of the
     * parsed integer but doesn't change its value) or `wireBytes` ASCII
     * bytes.
     */
    private fun readLengthPrefix(
        bytes: ByteArray,
        offset: Int,
        bit: Int,
        encoding: Encoding,
        wireBytes: Int,
    ): Pair<Int, Int> {
        require(offset + wireBytes <= bytes.size) {
            "bit $bit: length prefix truncated at offset $offset (need $wireBytes bytes, have ${bytes.size - offset})"
        }
        val slice = bytes.copyOfRange(offset, offset + wireBytes)
        val lengthStr = when (encoding) {
            Encoding.BCD -> {
                // BCD length prefix uses 2 nibbles per byte; take the full
                // window so LLLVAR "0xyz" comes through intact (leading 0
                // is harmless for Int.parse).
                val digits = wireBytes * 2
                Bcd.decode(slice, digits = digits, padOnRight = true)
            }
            Encoding.ASCII -> {
                val chars = CharArray(wireBytes)
                for (i in 0 until wireBytes) {
                    val v = slice[i].toInt() and 0xFF
                    require(v in 0x30..0x39) {
                        "bit $bit: ASCII length byte at index $i is not a digit: 0x%02X".format(v)
                    }
                    chars[i] = v.toChar()
                }
                String(chars)
            }
            Encoding.BINARY -> {
                // Big-endian raw bytes: each byte contributes 8 bits to the
                // length value. wireBytes is 1 (LLVAR), 2 (LLLVAR / LLLLVAR),
                // or 3 (LLLLLVAR).
                var v = 0
                for (i in 0 until wireBytes) {
                    v = (v shl 8) or (slice[i].toInt() and 0xFF)
                }
                v.toString()
            }
        }
        val value = lengthStr.toInt()
        require(value >= 0) { "bit $bit: length prefix parsed to negative value $value" }
        return value to wireBytes
    }

    // --------------------------------------------------------------------
    // Payload
    // --------------------------------------------------------------------

    /**
     * Decode the payload portion for a field. Returns (payloadBytes,
     * wireBytesConsumed).
     *
     * Normalized to the "natural form":
     *   N / Z  -> ASCII digit bytes (length == naturalLength)
     *   A / AN / ANS -> raw ASCII bytes (length == naturalLength)
     *   B     -> raw bytes (length == naturalLength)
     */
    private fun decodePayload(
        bytes: ByteArray,
        offset: Int,
        bit: Int,
        spec: BitSpec,
        naturalLength: Int,
    ): Pair<ByteArray, Int> {
        return when (spec.dataType) {
            DataType.N, DataType.Z -> when (spec.dataEncoding) {
                Encoding.BCD -> {
                    val wireBytes = (naturalLength + 1) / 2   // ceil(n / 2)
                    require(offset + wireBytes <= bytes.size) {
                        "bit $bit: payload truncated (need $wireBytes BCD bytes, have ${bytes.size - offset})"
                    }
                    val slice = bytes.copyOfRange(offset, offset + wireBytes)
                    val digits = decodeNzBcdPayload(bit, slice, naturalLength)
                    digits.toByteArray(Charsets.US_ASCII) to wireBytes
                }
                Encoding.ASCII -> {
                    require(offset + naturalLength <= bytes.size) {
                        "bit $bit: payload truncated (need $naturalLength ASCII bytes, have ${bytes.size - offset})"
                    }
                    val out = bytes.copyOfRange(offset, offset + naturalLength)
                    validateAsciiDigits(out, bit)
                    out to naturalLength
                }
                Encoding.BINARY -> throw IllegalArgumentException(
                    "bit $bit: BINARY data encoding is invalid for ${spec.dataType}"
                )
            }

            DataType.A, DataType.AN, DataType.ANS -> when (spec.dataEncoding) {
                Encoding.ASCII -> {
                    require(offset + naturalLength <= bytes.size) {
                        "bit $bit: payload truncated (need $naturalLength ASCII bytes, have ${bytes.size - offset})"
                    }
                    bytes.copyOfRange(offset, offset + naturalLength) to naturalLength
                }
                Encoding.BCD, Encoding.BINARY -> throw IllegalArgumentException(
                    "bit $bit: data encoding ${spec.dataEncoding} is invalid for ${spec.dataType}"
                )
            }

            DataType.B -> when (spec.dataEncoding) {
                Encoding.BINARY -> {
                    require(offset + naturalLength <= bytes.size) {
                        "bit $bit: payload truncated (need $naturalLength binary bytes, have ${bytes.size - offset})"
                    }
                    bytes.copyOfRange(offset, offset + naturalLength) to naturalLength
                }
                else -> throw IllegalArgumentException(
                    "bit $bit: data encoding ${spec.dataEncoding} is invalid for B; use BINARY"
                )
            }
        }
    }

    private fun decodeBcdPayload(bit: Int, slice: ByteArray, naturalLength: Int): String {
        if (naturalLength <= 0 || naturalLength % 2 == 0) {
            return Bcd.decode(slice, digits = naturalLength, padOnRight = true)
        }

        val firstNibble = (slice.first().toInt() ushr 4) and 0x0F
        val lastNibble = slice.last().toInt() and 0x0F
        return when {
            lastNibble == 0x0F -> Bcd.decode(slice, digits = naturalLength, padOnRight = true)
            firstNibble == 0x00 -> Bcd.decode(slice, digits = naturalLength, padOnRight = false)
            else -> throw IllegalArgumentException(
                "bit $bit: BCD pad nibble must be trailing 0xF or leading 0x0 for odd-length field, got first=0x%X last=0x%X"
                    .format(firstNibble, lastNibble)
            )
        }
    }

    private fun decodeNzBcdPayload(bit: Int, slice: ByteArray, naturalLength: Int): String {
        return try {
            decodeBcdPayload(bit, slice, naturalLength)
        } catch (e: IllegalArgumentException) {
            if (naturalLength % 2 == 0 && slice.any(::hasNonDecimalNibble)) {
                Hex.encode(slice, uppercase = true).take(naturalLength)
            } else {
                throw e
            }
        }
    }

    private fun hasNonDecimalNibble(value: Byte): Boolean {
        val int = value.toInt() and 0xFF
        return ((int ushr 4) and 0x0F) > 9 || (int and 0x0F) > 9
    }

    private fun validateAsciiDigits(bytes: ByteArray, bit: Int) {
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            require(v in 0x30..0x39) {
                "bit $bit: N/Z ASCII byte at index $i is not a digit: 0x%02X".format(v)
            }
        }
    }
}
