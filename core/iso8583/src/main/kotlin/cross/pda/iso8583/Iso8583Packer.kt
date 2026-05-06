package cross.pda.iso8583

import cross.pda.codec.Ascii
import cross.pda.codec.Bcd
import java.io.ByteArrayOutputStream

/**
 * Serialize [Iso8583Message] instances to the byte form defined in the
 * module's byte-level spec.
 *
 * This packer is the write-side counterpart to `Iso8583Unpacker`; both
 * must agree on the wire format. See the project spec for the exact
 * layout of MTI / bitmap / length prefixes / payloads.
 *
 * All input validation (field presence vs. spec, length bounds, data
 * type vs. byte content) is performed up-front; a valid pack call
 * never writes a partial buffer before failing.
 */
object Iso8583Packer {

    private const val LLVAR_MAX_LENGTH: Int = 99
    private const val LLLVAR_MAX_LENGTH: Int = 999
    private const val LLLLVAR_MAX_LENGTH: Int = 9_999
    private const val LLLLLVAR_MAX_LENGTH: Int = 99_999

    fun pack(
        message: Iso8583Message,
        specs: Map<Int, BitSpec>,
        mtiEncoding: Encoding = Encoding.BCD,
    ): ByteArray {
        val out = ByteArrayOutputStream()

        // --- MTI -------------------------------------------------------------
        out.write(encodeMti(message.mti, mtiEncoding))

        // --- Bitmap ----------------------------------------------------------
        val bits = message.fields.keys.toSortedSet()
        val bitmap = Bitmap(bits)
        out.write(bitmap.encode())

        // --- Fields, in ascending bit order ---------------------------------
        for (bit in bits) {
            val value = message.fields[bit]
                ?: error("internal: bit $bit missing from fields after sort")
            val spec = specs[bit]
                ?: throw IllegalArgumentException(
                    "no BitSpec for bit $bit (message has ${bits.size} data fields; " +
                        "specs has ${specs.size} entries)"
                )
            writeField(out, bit, value, spec)
        }

        return out.toByteArray()
    }

    // ------------------------------------------------------------------------
    // MTI
    // ------------------------------------------------------------------------

    private fun encodeMti(mti: String, encoding: Encoding): ByteArray = when (encoding) {
        Encoding.BCD -> Bcd.encode(mti, padOnRight = true) // "0200" -> 02 00
        Encoding.ASCII -> Ascii.encode(mti) // "0200" -> 30 32 30 30
        Encoding.BINARY -> throw IllegalArgumentException(
            "mtiEncoding=BINARY is not valid; use BCD or ASCII"
        )
        Encoding.ASCII_HEX -> throw IllegalArgumentException(
            "mtiEncoding=ASCII_HEX is not valid; use BCD or ASCII"
        )
    }

    // ------------------------------------------------------------------------
    // Field writing
    // ------------------------------------------------------------------------

    private fun writeField(
        out: ByteArrayOutputStream,
        bit: Int,
        value: ByteArray,
        spec: BitSpec,
    ) {
        // Actual length in the spec's natural unit. For A/AN/ANS/B the natural
        // unit is a byte, so it's just value.size. For N/Z the natural unit is
        // a digit; since callers pass ASCII digit bytes, each byte is one
        // digit and the natural length is still value.size.
        val actualLen = value.size

        validateLength(bit, spec, actualLen)
        validateData(bit, spec, value)

        // Length prefix (variable-length types only).
        when (spec.lengthType) {
            LengthType.FIXED -> Unit
            LengthType.LLVAR -> out.write(encodeLengthPrefix(actualLen, width = 2, spec.lengthEncoding))
            LengthType.LLLVAR -> out.write(encodeLengthPrefix(actualLen, width = 3, spec.lengthEncoding))
            LengthType.LLLLVAR -> out.write(encodeLengthPrefix(actualLen, width = 4, spec.lengthEncoding))
            LengthType.LLLLLVAR -> out.write(encodeLengthPrefix(actualLen, width = 5, spec.lengthEncoding))
        }

        // Payload.
        out.write(encodePayload(bit, spec, value))
    }

    private fun validateLength(bit: Int, spec: BitSpec, actualLen: Int) {
        when (spec.lengthType) {
            LengthType.FIXED -> require(actualLen == spec.maxLength) {
                "bit $bit: FIXED field expects exactly ${spec.maxLength} units, got $actualLen"
            }
            LengthType.LLVAR -> {
                require(actualLen in 0..LLVAR_MAX_LENGTH) {
                    "bit $bit: LLVAR length $actualLen out of range 0..$LLVAR_MAX_LENGTH"
                }
                require(actualLen <= spec.maxLength) {
                    "bit $bit: length $actualLen exceeds spec maxLength ${spec.maxLength}"
                }
            }
            LengthType.LLLVAR -> {
                require(actualLen in 0..LLLVAR_MAX_LENGTH) {
                    "bit $bit: LLLVAR length $actualLen out of range 0..$LLLVAR_MAX_LENGTH"
                }
                require(actualLen <= spec.maxLength) {
                    "bit $bit: length $actualLen exceeds spec maxLength ${spec.maxLength}"
                }
            }
            LengthType.LLLLVAR -> {
                require(actualLen in 0..LLLLVAR_MAX_LENGTH) {
                    "bit $bit: LLLLVAR length $actualLen out of range 0..$LLLLVAR_MAX_LENGTH"
                }
                require(actualLen <= spec.maxLength) {
                    "bit $bit: length $actualLen exceeds spec maxLength ${spec.maxLength}"
                }
            }
            LengthType.LLLLLVAR -> {
                require(actualLen in 0..LLLLLVAR_MAX_LENGTH) {
                    "bit $bit: LLLLLVAR length $actualLen out of range 0..$LLLLLVAR_MAX_LENGTH"
                }
                require(actualLen <= spec.maxLength) {
                    "bit $bit: length $actualLen exceeds spec maxLength ${spec.maxLength}"
                }
            }
        }
    }

    private fun validateData(bit: Int, spec: BitSpec, value: ByteArray) {
        when (spec.dataType) {
            DataType.N, DataType.Z -> {
                // BCD and ASCII are the valid wire encodings for N/Z.
                require(spec.dataEncoding == Encoding.BCD || spec.dataEncoding == Encoding.ASCII) {
                    "bit $bit: unsupported dataEncoding ${spec.dataEncoding} for ${spec.dataType}"
                }
                when (spec.dataEncoding) {
                    Encoding.BCD -> {
                        // PDA-compatible lenient charset for N/Z + BCD: accept
                        // 0-9, A-F (treated as hex nibbles), and '=' (mapped to
                        // nibble 0xD per ISO 4909 Track 2). This matches the
                        // unpacker's `decodeZTrack2Payload` so a PAN extracted
                        // from an encrypted Track 2 round-trips back through
                        // the wire without losing data.
                        for (i in value.indices) {
                            val b = value[i].toInt() and 0xFF
                            val ok =
                                b in 0x30..0x39 || // '0'..'9'
                                b in 0x41..0x46 || // 'A'..'F'
                                b in 0x61..0x66 || // 'a'..'f'
                                b == 0x3D          // '='
                            require(ok) {
                                "bit $bit: ${spec.dataType}+BCD field requires {0-9,A-F,a-f,'='}, " +
                                    "byte[$i]=0x%02X is not allowed".format(b)
                            }
                        }
                    }
                    Encoding.ASCII -> {
                        for (i in value.indices) {
                            val b = value[i].toInt() and 0xFF
                            require(b in 0x30..0x39) {
                                "bit $bit: ${spec.dataType}+ASCII field must be ASCII digits, " +
                                    "byte[$i]=0x%02X is not in 0x30..0x39".format(b)
                            }
                        }
                    }
                    Encoding.BINARY -> error("unreachable: BINARY ruled out above")
                    Encoding.ASCII_HEX -> error("unreachable: ASCII_HEX ruled out by BitSpec.init")
                }
            }
            DataType.A, DataType.AN, DataType.ANS -> {
                require(spec.dataEncoding == Encoding.ASCII) {
                    "bit $bit: ${spec.dataType} requires ASCII dataEncoding, got ${spec.dataEncoding}"
                }
            }
            DataType.B -> {
                require(spec.dataEncoding == Encoding.BINARY) {
                    "bit $bit: B requires BINARY dataEncoding, got ${spec.dataEncoding}"
                }
            }
        }
    }

    private fun encodePayload(bit: Int, spec: BitSpec, value: ByteArray): ByteArray {
        return when (spec.dataEncoding) {
            Encoding.BCD -> {
                // Only reached for N/Z after validateData. Use the lenient
                // encoder so PAN-from-encrypted-Track2 round-trips: A..F map
                // to nibbles 0xA..0xF and '=' maps to nibble 0xD. For pure
                // numeric input this is identical to `Bcd.encode`.
                //
                // Padding rules for N/Z + BCD odd-length, byte-level matched
                // against legacy PDA wire dumps (SBI traffic):
                //  - N + FIXED  → LEFT-pad '0' (right-justified). E.g. bit 24
                //    "054" packs to 0x00 0x54.
                //  - N + LLVAR/LLLVAR/etc → RIGHT-pad '0' (left-justified).
                //    E.g. bit 2 PAN "8B556" packs to 0x8B 0x55 0x60. The wire
                //    receiver uses the LL prefix to slice the first 5 nibbles
                //    and ignores the trailing pad nibble.
                //  - Z (Track 2) → RIGHT-pad 'F' per ISO 4909, regardless of
                //    lengthType. Encrypted Track 2 round-trips cleanly because
                //    its raw byte length is always even (40 bytes for SBI).
                val digits = String(value, Charsets.US_ASCII)
                val evened = if (digits.length % 2 == 1) {
                    when (spec.dataType) {
                        DataType.N -> when (spec.lengthType) {
                            LengthType.FIXED -> "0$digits"
                            else -> "${digits}0"
                        }
                        else -> digits // Z falls through to padOnRight=true → 'F'
                    }
                } else {
                    digits
                }
                Bcd.encodeLenient(evened, padOnRight = true)
            }
            Encoding.ASCII -> value.copyOf()
            Encoding.BINARY -> {
                // Only reached for B. maxLength check for FIXED already ran;
                // variable B is byte-count-based and also checked above.
                if (spec.lengthType == LengthType.FIXED) {
                    require(value.size == spec.maxLength) {
                        "bit $bit: FIXED B field expects ${spec.maxLength} bytes, got ${value.size}"
                    }
                }
                value.copyOf()
            }
            Encoding.ASCII_HEX -> error("unreachable: ASCII_HEX ruled out by BitSpec.init")
        }
    }

    // ------------------------------------------------------------------------
    // Length prefix
    // ------------------------------------------------------------------------

    /**
     * Encode an LLVAR / LLLVAR length prefix.
     *
     * [width] is the number of decimal digits the prefix carries: 2 for
     * LLVAR, 3 for LLLVAR.
     *
     * BCD prefixes round up to whole bytes by zero-padding on the left —
     * that is, we pad the decimal string to an even number of digits with
     * a leading '0' before BCD-packing. This matches the "length 123 ->
     * 0x01 0x23" convention in the spec.
     *
     * BINARY prefixes are raw big-endian bytes:
     *   - LLVAR    -> 1 byte  (0..255)
     *   - LLLVAR   -> 2 bytes (0..65535)
     *   - LLLLVAR  -> 2 bytes (0..65535)
     *   - LLLLLVAR -> 3 bytes (0..16777215)
     * The 2-byte case covers both LLLVAR (max 999) and LLLLVAR (max 9999)
     * with margin; the 3-byte LLLLLVAR case covers max 99999.
     *
     * ASCII_HEX prefixes (PDA NacFmt mode 1, "Hex Var Bits=1") render the
     * length as `width` uppercase ASCII hex characters, one character per
     * nibble. e.g. width=2 length=12 -> "0C", width=3 length=255 -> "0FF",
     * width=4 length=4660 -> "1234", width=5 length=65535 -> "0FFFF".
     */
    private fun encodeLengthPrefix(length: Int, width: Int, encoding: Encoding): ByteArray {
        val digitString = length.toString().padStart(width, '0')
        return when (encoding) {
            Encoding.ASCII -> Ascii.encode(digitString)
            Encoding.ASCII_HEX -> {
                val hex = "%0${width}X".format(length)
                require(hex.length == width) {
                    "ASCII_HEX prefix overflow: length $length needs more than $width hex chars"
                }
                hex.toByteArray(Charsets.US_ASCII)
            }
            Encoding.BCD -> {
                // For LLVAR (width=2) BCD packs into 1 byte directly.
                // For LLLVAR (width=3) we left-pad to 4 digits so the output
                // is 2 bytes with a leading zero nibble (e.g. 123 -> 0x01 0x23).
                val evenDigits = if (digitString.length % 2 == 0) digitString
                else "0$digitString"
                Bcd.encode(evenDigits, padOnRight = true)
            }
            Encoding.BINARY -> when (width) {
                2 -> {
                    // LLVAR: 1 byte, 0..255. Caller's actualLen check (LLVAR_MAX_LENGTH=99)
                    // already keeps us within the byte's range.
                    byteArrayOf(length.toByte())
                }
                3, 4 -> {
                    // LLLVAR / LLLLVAR: 2 bytes big-endian, 0..65535. The
                    // packer's natural-length check (max 999 / 9999) fits.
                    byteArrayOf(((length ushr 8) and 0xFF).toByte(), (length and 0xFF).toByte())
                }
                5 -> {
                    // LLLLLVAR: 3 bytes big-endian, 0..16777215. The
                    // natural-length check (max 99999) fits.
                    byteArrayOf(
                        ((length ushr 16) and 0xFF).toByte(),
                        ((length ushr 8) and 0xFF).toByte(),
                        (length and 0xFF).toByte(),
                    )
                }
                else -> throw IllegalArgumentException(
                    "lengthEncoding=BINARY: unsupported decimal width=$width"
                )
            }
        }
    }
}
