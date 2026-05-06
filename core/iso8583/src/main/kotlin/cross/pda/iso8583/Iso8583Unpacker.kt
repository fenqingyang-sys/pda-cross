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
        // Lenient fallback: if the wire bitmap claims a bit we have no
        // BitSpec for, the legacy PDA tool drops the unknown bit and any
        // bits that follow (without a spec we can't tell how many bytes the
        // payload occupies, so the byte cursor is unrecoverable for later
        // bits). Whatever was parsed successfully before the unknown bit is
        // kept. Mirrors the graceful-fallback style used in
        // `decodeNzBcdPayload` for non-decimal nibbles. See bug context:
        // strict throw here was aborting whole transactions when a POS sent
        // a bit the active profile didn't define.
        var skippedUnknownBit = false
        for (bit in bitmap.bits) {
            val spec = specs[bit]
            if (spec == null) {
                System.err.println(
                    "[ISO8583-WARN] no BitSpec for bit $bit (present in bitmap); " +
                        "dropping it and skipping any further bits in this message"
                )
                skippedUnknownBit = true
                break
            }
            val (payload, consumed) = decodeField(bytes, offset, bit, spec)
            fields[bit] = payload
            offset += consumed
        }

        // ---- Trailing-byte guard ------------------------------------------
        // Skip the strict guard only when we bailed out on an unknown bit,
        // because the wire still contains the unparsed remainder of the
        // message. Genuinely truncated / malformed payloads above continue
        // to throw (require()) before we reach this point.
        if (!skippedUnknownBit) {
            require(offset == bytes.size) {
                "trailing bytes after last field: ${bytes.size - offset} bytes leftover"
            }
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
            Encoding.ASCII_HEX -> throw IllegalArgumentException(
                "MTI encoding ASCII_HEX is not supported; use BCD or ASCII"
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
        Encoding.ASCII_HEX -> 2 // 2 ASCII hex chars (1 byte per nibble), 0..0xFF
    }

    private fun lllvarWireBytes(enc: Encoding): Int = when (enc) {
        Encoding.BCD -> 2      // 4 BCD digits in 2 bytes (leading zero)
        Encoding.ASCII -> 3    // 3 ASCII digits in 3 bytes
        Encoding.BINARY -> 2   // 2 raw bytes big-endian, 0..65535
        Encoding.ASCII_HEX -> 3 // 3 ASCII hex chars, 0..0xFFF
    }

    private fun llllvarWireBytes(enc: Encoding): Int = when (enc) {
        Encoding.BCD -> 2      // 4 BCD digits in 2 bytes (digit string is already even-width; no nibble padding)
        Encoding.ASCII -> 4    // 4 ASCII digits in 4 bytes
        Encoding.BINARY -> 2   // 2 raw bytes big-endian, 0..65535 (covers 9999 max with margin)
        Encoding.ASCII_HEX -> 4 // 4 ASCII hex chars, 0..0xFFFF
    }

    private fun lllllvarWireBytes(enc: Encoding): Int = when (enc) {
        Encoding.BCD -> 3      // 6 BCD digits in 3 bytes (leading zero nibble)
        Encoding.ASCII -> 5    // 5 ASCII digits in 5 bytes
        Encoding.BINARY -> 3   // 3 raw bytes big-endian, 0..16777215 (covers 99999 max with margin)
        Encoding.ASCII_HEX -> 5 // 5 ASCII hex chars, 0..0xFFFFF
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
            Encoding.ASCII_HEX -> {
                // PDA NacFmt mode 1: `wireBytes` ASCII hex characters,
                // one character per nibble. Accept upper- or lower-case.
                val chars = CharArray(wireBytes)
                for (i in 0 until wireBytes) {
                    val v = slice[i].toInt() and 0xFF
                    val isHex = v in 0x30..0x39 || v in 0x41..0x46 || v in 0x61..0x66
                    require(isHex) {
                        "bit $bit: ASCII_HEX length byte at index $i is not a hex digit: 0x%02X".format(v)
                    }
                    chars[i] = v.toChar()
                }
                Integer.parseInt(String(chars), 16).toString()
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
                    val digits = if (spec.dataType == DataType.Z) {
                        // PDA.exe Z (Track 2) decoder: ISO 4909 nibble map —
                        // 0..9 → '0'..'9', 0xD → '=' (field separator),
                        // others → hex char. Trailing 0xF nibbles are padding
                        // and are stripped. Crucially, this preserves '=' for
                        // PAN/expiry extractors when the wire carries
                        // encrypted (non-BCD) Track 2 — `Hex.encode` would
                        // emit 'D' instead and break extractPan.
                        decodeZTrack2Payload(slice, naturalLength)
                    } else {
                        // N + BCD: padding direction is lengthType-dependent.
                        // FIXED right-justifies (pad on left); LLVAR/etc
                        // left-justify (pad on right). Mirrors the packer.
                        decodeNzBcdPayload(bit, slice, naturalLength, spec.lengthType)
                    }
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
                Encoding.ASCII_HEX -> error("unreachable: ASCII_HEX ruled out by BitSpec.init")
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
                Encoding.ASCII_HEX -> error("unreachable: ASCII_HEX ruled out by BitSpec.init")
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

    /**
     * N + BCD payload decoder, lengthType-aware.
     *
     * For odd-length fields the pad direction depends on the length type:
     *  - `FIXED` → right-justified value with leading pad (take trailing
     *    `naturalLength` nibbles)
     *  - any variable type → left-justified value with trailing pad (take
     *    leading `naturalLength` nibbles)
     *
     * The pad nibble itself is ignored — its value can be `0`, `F`, or any
     * legacy convention; the LL prefix or FIXED maxLength is the source of
     * truth for what is data and what is filler. This matches PDA's wire
     * convention observed against real SBI traffic and keeps the packer
     * symmetric.
     *
     * @param padOnRight `true` for take-leading (variable types and even
     *   length); `false` for take-trailing (odd FIXED).
     */
    private fun decodeBcdPayload(
        bit: Int,
        slice: ByteArray,
        naturalLength: Int,
        padOnRight: Boolean,
    ): String {
        if (naturalLength <= 0 || naturalLength % 2 == 0) {
            return Bcd.decode(slice, digits = naturalLength, padOnRight = true)
        }
        return Bcd.decode(slice, digits = naturalLength, padOnRight = padOnRight)
    }

    /**
     * PDA-style Track 2 (Z type, BCD encoding) nibble decode. Mirrors
     * `PDA.exe`'s ISO 4909 nibble mapping:
     *
     *  - `0x0..0x9`  → `'0'..'9'`
     *  - `0xA..0xC`, `0xE` → uppercase hex char (`'A'..'C'`, `'E'`)
     *  - `0xD`       → `'='` (Track 2 field separator)
     *  - `0xF`       → padding; trailing F nibbles are stripped
     *
     * Why we mirror this even when the wire carries an encrypted (non-BCD)
     * Track 2 payload: legacy `t_bitdata` rows shipped with SBI.dmp use a
     * `GET PAN` extractor that splits `request[35]` on `=` (see
     * `BitDataGenerator.extractPan`, RE-anchored at PDA.exe @ 0x42d9f9).
     * On encrypted Track 2 — random-looking nibbles 0..F — the standard
     * `Hex.encode` fallback emits `'D'` for nibble 0xD and the splitter
     * never finds `=`, aborting the response generation. PDA's Z decoder
     * does *not* take that fallback: it always treats 0xD as `=`, which
     * statistically produces several `=` markers per encrypted Track 2
     * field and lets the PAN extractor return a (garbage but harmless)
     * substring instead of throwing. Reverse-engineered against the
     * Win32 PDA.exe SBI SALE OK pipeline.
     */
    private fun decodeZTrack2Payload(slice: ByteArray, naturalLength: Int): String {
        val sb = StringBuilder(naturalLength)
        for (b in slice) {
            val v = b.toInt() and 0xFF
            sb.append(track2Nibble((v ushr 4) and 0x0F))
            sb.append(track2Nibble(v and 0x0F))
        }
        // Trim padding: any trailing 'F' (0xF nibble in PDA's Track 2 map)
        // and clip to the declared naturalLength. PDA truncates at the
        // first padding nibble at the tail; mid-field F nibbles in
        // encrypted data stay in place (they may decode to letter chars
        // higher up in the cascade, but PDA's specific behavior here is
        // "strip trailing 0xF, keep the rest").
        var end = sb.length
        while (end > 0 && sb[end - 1] == 'F') end--
        val trimmed = sb.substring(0, end)
        return if (trimmed.length > naturalLength) trimmed.substring(0, naturalLength) else trimmed
    }

    private fun track2Nibble(n: Int): Char = when (n) {
        in 0..9 -> ('0' + n)
        0xA -> 'A'
        0xB -> 'B'
        0xC -> 'C'
        0xD -> '='
        0xE -> 'E'
        0xF -> 'F'
        else -> error("nibble out of range: $n")
    }

    private fun decodeNzBcdPayload(
        bit: Int,
        slice: ByteArray,
        naturalLength: Int,
        lengthType: LengthType,
    ): String {
        // FIXED takes the trailing window (right-justified BCD); variable
        // types take the leading window (left-justified, pad on right).
        val padOnRight = lengthType != LengthType.FIXED || naturalLength % 2 == 0
        return try {
            decodeBcdPayload(bit, slice, naturalLength, padOnRight)
        } catch (e: IllegalArgumentException) {
            // Encrypted / non-BCD round-trip (e.g. PAN echoed back from an
            // encrypted Track 2 extraction): the slice may carry hex
            // letters that strict BCD decode rejects. Fall back to the raw
            // hex representation, sliced from whichever end the lengthType
            // says holds the data. FIXED N stays strict — those fields are
            // always real numeric content (proc code, amount, time, …) so a
            // non-decimal nibble there signals a malformed wire.
            if (lengthType != LengthType.FIXED && slice.any(::hasNonDecimalNibble)) {
                val hexAll = Hex.encode(slice, uppercase = true)
                if (padOnRight) hexAll.take(naturalLength) else hexAll.takeLast(naturalLength)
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
