package cross.pda.app.ui.pages

import cross.pda.codec.Hex
import cross.pda.iso8583.BitSpec
import cross.pda.iso8583.Bitmap
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.Iso8583Message
import cross.pda.iso8583.Iso8583Packer
import cross.pda.iso8583.Iso8583Unpacker
import cross.pda.iso8583.LengthType
import cross.pda.nac.LengthFormat

/**
 * Pure-logic state for the offline Nac tab.
 *
 * [parseRecv] decodes wire hex into a structured human-readable dump
 * modeled on the Dialog 134 "Send" pane of the original PDA screenshot:
 *
 *     Message = 0810
 *     Bitmap = 20 18 01 00 00 80 00 00
 *     Bit 3 = 010000
 *     Bit 12 = 075903
 *     ...
 *
 * [packSend] parses that same dump back into wire hex. The pair is a
 * self-inverse over valid inputs: `packSend(parseRecv(x)) == x`
 * (case-insensitive hex) and `parseRecv(packSend(s)) == s`.
 *
 * Parsing is tolerant of CRLF endings, blank lines, a missing `Bitmap`
 * line (the bitmap is derived from which bits are present, so it is
 * informational only), and extra whitespace around the `=` sign.
 *
 * Value format per data type:
 *   - `N` / `Z`               : decimal digit string (e.g. `010000`)
 *   - `A` / `AN` / `ANS`      : printable ASCII (e.g. `70014090`)
 *   - `B`                     : uppercase hex (e.g. `9F26088D0E5A3F9C`)
 */
object NacPageState {

    fun parseRecv(
        hex: String,
        specs: Map<Int, BitSpec>,
        mtiEncoding: Encoding = Encoding.BCD,
        outerLengthFormat: LengthFormat = LengthFormat.NONE,
        headerHex: String = "",
        autoStripTpdu: Boolean = true,
        hexLlVarBits: Boolean = false,
        /**
         * Optional bit-id → field-name map (sourced from `t_iso8583.name`).
         * When non-empty, the rendered dump uses
         * `Bit nn FieldName = value` for any bit present in this map and
         * falls back to `Bit nn = value` for bits without a name. Empty
         * map keeps the old `Bit nn = value` output for back-compat.
         */
        bitNames: Map<Int, String> = emptyMap(),
    ): Result<String> = runCatching {
        val framed = stripOuterFrame(parseHex(hex), outerLengthFormat)
        val bytes = stripHeader(framed, headerHex, autoStripTpdu)
        val effectiveSpecs = applyHexLlVarOverride(specs, hexLlVarBits)
        val message = Iso8583Unpacker.unpack(bytes, effectiveSpecs, mtiEncoding = mtiEncoding)
        formatMessage(message, effectiveSpecs, bitNames)
    }

    fun packSend(
        structured: String,
        specs: Map<Int, BitSpec>,
        mtiEncoding: Encoding = Encoding.BCD,
        hexLlVarBits: Boolean = false,
    ): Result<String> = runCatching {
        val effectiveSpecs = applyHexLlVarOverride(specs, hexLlVarBits)
        val message = parseStructured(structured, effectiveSpecs)
        val bytes = Iso8583Packer.pack(message, effectiveSpecs, mtiEncoding = mtiEncoding)
        Hex.encode(bytes, uppercase = true)
    }

    // ------------------------------------------------------------------------
    // Formatting: Iso8583Message -> structured text
    // ------------------------------------------------------------------------

    private fun formatMessage(
        message: Iso8583Message,
        specs: Map<Int, BitSpec>,
        bitNames: Map<Int, String> = emptyMap(),
    ): String {
        val out = StringBuilder()
        out.append("Message = ").append(message.mti)

        val bits = message.fields.keys.toSortedSet()
        val bitmapBytes = Bitmap(bits).encode()
        out.append('\n').append("Bitmap = ")
        bitmapBytes.joinTo(out, separator = " ") { "%02X".format(it.toInt() and 0xFF) }

        for (bit in bits) {
            val spec = specs[bit]
                ?: throw IllegalArgumentException("bit $bit: no BitSpec defined")
            val display = naturalToDisplay(bit, message.fields.getValue(bit), spec)
            out.append('\n').append("Bit ").append(bit)
            bitNames[bit]?.takeIf { it.isNotBlank() }?.let { out.append(' ').append(it) }
            out.append(" = ").append(display)
        }
        return out.toString()
    }

    private fun naturalToDisplay(bit: Int, bytes: ByteArray, spec: BitSpec): String {
        if (bit == 54 && bytes.size >= 2 && bytes[0] == 0.toByte() && isBcdByte(bytes[1].toInt() and 0xFF)) {
            val declaredLength = "%02X".format(bytes[1].toInt() and 0xFF).toInt()
            val payload = bytes.copyOfRange(2, bytes.size)
            return "($declaredLength)" + String(payload, Charsets.US_ASCII)
        }
        if (bit == 57 && bytes.size >= 2 && bytes[0] == 0.toByte() && isBcdByte(bytes[1].toInt() and 0xFF)) {
            val declaredLength = "%02X".format(bytes[1].toInt() and 0xFF).toInt()
            val payload = bytes.copyOfRange(2, bytes.size)
            return "($declaredLength)" + String(payload, Charsets.US_ASCII)
        }
        if (bit == 64 && spec.dataType == DataType.B) {
            return Hex.encode(bytes, uppercase = true).chunked(2).joinToString(" ")
        }
        val rendered = naturalToDisplayValue(bytes, spec)
        return if (spec.lengthType == LengthType.FIXED) rendered else "(${bytes.size})$rendered"
    }

    private fun naturalToDisplayValue(bytes: ByteArray, spec: BitSpec): String = when (spec.dataType) {
        // N / Z / A / AN / ANS share "bytes == ASCII text" natural form coming
        // out of Iso8583Unpacker, so display is a direct String decode.
        DataType.N, DataType.Z, DataType.A, DataType.AN, DataType.ANS ->
            String(bytes, Charsets.US_ASCII)
        DataType.B -> Hex.encode(bytes, uppercase = true).chunked(2).joinToString(" ")
    }

    // ------------------------------------------------------------------------
    // Parsing: hex -> bytes
    // ------------------------------------------------------------------------

    private fun parseHex(raw: String): ByteArray = try {
        Hex.decode(raw)
    } catch (e: IllegalArgumentException) {
        throw IllegalArgumentException("hex: ${e.message}", e)
    }

    private fun stripOuterFrame(bytes: ByteArray, format: LengthFormat): ByteArray {
        if (format == LengthFormat.NONE) return bytes
        val prefixBytes = when (format) {
            LengthFormat.BCD -> 2
            LengthFormat.ASCII -> 4
            LengthFormat.BINARY -> 2
            LengthFormat.NONE -> 0
        }
        require(bytes.size >= prefixBytes) {
            "frame: need $prefixBytes bytes for $format length prefix, have ${bytes.size}"
        }
        val declared = when (format) {
            LengthFormat.BCD -> cross.pda.codec.Bcd.decode(
                bytes.copyOfRange(0, 2),
                digits = 4,
                padOnRight = true,
            ).toInt()
            LengthFormat.ASCII -> {
                val text = String(bytes, 0, 4, Charsets.US_ASCII)
                require(text.all { it in '0'..'9' }) {
                    "frame: ASCII length prefix is not decimal digits: '$text'"
                }
                text.toInt()
            }
            LengthFormat.BINARY -> ((bytes[0].toInt() and 0xFF) shl 8) or
                (bytes[1].toInt() and 0xFF)
            LengthFormat.NONE -> error("unreachable")
        }
        val remaining = bytes.size - prefixBytes
        if (format == LengthFormat.BINARY && declared > remaining && looksLikeTpduPrefixed(bytes)) {
            // Legacy PDA appears to tolerate the all-unchecked receive mode
            // when the input is already `[TPDU][ISO8583]` with no outer
            // length. BMI's `6000000555 0110 ...` sample is one such case:
            // treating `60 00` as a binary length (24576) is obviously
            // impossible, so fall back to the raw TPDU-prefixed payload.
            return bytes
        }
        require(remaining >= declared) {
            "frame: declared $declared bytes, but only $remaining bytes remain after length prefix"
        }
        return bytes.copyOfRange(prefixBytes, prefixBytes + declared)
    }

    private fun stripHeader(bytes: ByteArray, headerHex: String, autoStripTpdu: Boolean): ByteArray {
        val header = headerHex.trim()
        if (header.isNotEmpty()) {
            val headerBytes = parseHex(header)
            require(bytes.size >= headerBytes.size) {
                "header: input shorter than configured header (${headerBytes.size} bytes)"
            }
            require(bytes.copyOfRange(0, headerBytes.size).contentEquals(headerBytes)) {
                "header: input does not start with configured header ${Hex.encode(headerBytes, uppercase = true)}"
            }
            return bytes.copyOfRange(headerBytes.size, bytes.size)
        }

        if (autoStripTpdu && looksLikeTpduPrefixed(bytes)) {
            return bytes.copyOfRange(TPDU_LENGTH_BYTES, bytes.size)
        }
        return bytes
    }

    private fun looksLikeTpduPrefixed(bytes: ByteArray): Boolean {
        if (bytes.size < TPDU_LENGTH_BYTES + 2 + 8) return false
        if ((bytes[0].toInt() and 0xFF) != 0x60) return false
        val mti0 = bytes[TPDU_LENGTH_BYTES].toInt() and 0xFF
        val mti1 = bytes[TPDU_LENGTH_BYTES + 1].toInt() and 0xFF
        return isBcdByte(mti0) && isBcdByte(mti1)
    }

    private fun isBcdByte(value: Int): Boolean =
        ((value ushr 4) and 0x0F) <= 9 && (value and 0x0F) <= 9

    private fun applyHexLlVarOverride(
        specs: Map<Int, BitSpec>,
        hexLlVarBits: Boolean,
    ): Map<Int, BitSpec> {
        if (!hexLlVarBits) return specs
        return specs.mapValues { (_, spec) ->
            if (spec.lengthType == LengthType.FIXED) spec
            else spec.copy(lengthEncoding = Encoding.BINARY)
        }
    }

    // ------------------------------------------------------------------------
    // Parsing: structured text -> Iso8583Message
    // ------------------------------------------------------------------------

    private val messageLineRe = Regex("""^Message\s*=\s*(\S.*?)\s*$""", RegexOption.IGNORE_CASE)
    private val bitmapLineRe = Regex("""^Bitmap\s*=.*$""", RegexOption.IGNORE_CASE)
    private val bitLineRe = Regex("""^Bit\s+(\d+)\s*=\s*(.*?)\s*$""", RegexOption.IGNORE_CASE)

    private fun parseStructured(structured: String, specs: Map<Int, BitSpec>): Iso8583Message {
        val lines = structured
            .replace("\r\n", "\n")
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        var mti: String? = null
        val fields = LinkedHashMap<Int, ByteArray>()

        for (line in lines) {
            val messageMatch = messageLineRe.matchEntire(line)
            if (messageMatch != null) {
                require(mti == null) { "duplicate Message line" }
                mti = messageMatch.groupValues[1]
                continue
            }
            if (bitmapLineRe.matches(line)) {
                // Bitmap is informational — derived from which bits are present.
                continue
            }
            val bitMatch = bitLineRe.matchEntire(line)
            if (bitMatch != null) {
                val bit = bitMatch.groupValues[1].toInt()
                val rawValue = bitMatch.groupValues[2]
                require(bit !in fields) { "bit $bit: duplicate" }
                val spec = specs[bit]
                    ?: throw IllegalArgumentException("bit $bit: no BitSpec defined")
                fields[bit] = valueToNatural(bit, rawValue, spec)
                continue
            }
            throw IllegalArgumentException("unrecognized line: '$line'")
        }

        val resolvedMti = mti
            ?: throw IllegalArgumentException("Message line not found (expected 'Message = <MTI>')")
        return Iso8583Message(mti = resolvedMti, fields = fields)
    }

    private fun valueToNatural(bit: Int, raw: String, spec: BitSpec): ByteArray =
        when (spec.dataType) {
            DataType.N, DataType.Z -> {
                val value = stripDisplayLength(raw)
                require(value.all { it in '0'..'9' }) {
                    "bit $bit: ${spec.dataType} field requires decimal digits, got '$raw'"
                }
                value.toByteArray(Charsets.US_ASCII)
            }
            DataType.A, DataType.AN, DataType.ANS -> {
                val value = stripDisplayLength(raw)
                // Printable ASCII guard keeps the error message close to the
                // input; Iso8583Packer itself permits any byte for A/AN/ANS.
                require(value.all { it.code in 0x20..0x7E }) {
                    "bit $bit: ${spec.dataType} field must be printable ASCII, got '$raw'"
                }
                value.toByteArray(Charsets.US_ASCII)
            }
            DataType.B -> {
                val legacyPrivate = Regex("""^\((\d+)\)(.*)$""").matchEntire(raw)
                if (bit == 57 && legacyPrivate != null) {
                    try {
                        val declared = legacyPrivate.groupValues[1].toInt()
                        val payload = legacyPrivate.groupValues[2].toByteArray(Charsets.US_ASCII)
                        byteArrayOf(0x00, declared.toByte()) + payload
                    } catch (e: RuntimeException) {
                        throw IllegalArgumentException("bit $bit: B field requires hex, ${e.message}", e)
                    }
                } else {
                    try {
                        Hex.decode(stripDisplayLength(raw).replace(Regex("\\s+"), ""))
                    } catch (e: IllegalArgumentException) {
                        throw IllegalArgumentException("bit $bit: B field requires hex, ${e.message}", e)
                    }
                }
            }
        }

    private fun stripDisplayLength(raw: String): String =
        raw.replace(Regex("""^\(\d+\)"""), "")

    private const val TPDU_LENGTH_BYTES = 5
}
