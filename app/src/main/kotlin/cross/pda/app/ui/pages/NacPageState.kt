package cross.pda.app.ui.pages

import cross.pda.codec.Hex
import cross.pda.iso8583.BitSpec
import cross.pda.iso8583.Bitmap
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.Iso8583Message
import cross.pda.iso8583.Iso8583Packer
import cross.pda.iso8583.Iso8583Unpacker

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
    ): Result<String> = runCatching {
        val bytes = parseHex(hex)
        val message = Iso8583Unpacker.unpack(bytes, specs, mtiEncoding = mtiEncoding)
        formatMessage(message, specs)
    }

    fun packSend(
        structured: String,
        specs: Map<Int, BitSpec>,
        mtiEncoding: Encoding = Encoding.BCD,
    ): Result<String> = runCatching {
        val message = parseStructured(structured, specs)
        val bytes = Iso8583Packer.pack(message, specs, mtiEncoding = mtiEncoding)
        Hex.encode(bytes, uppercase = true)
    }

    // ------------------------------------------------------------------------
    // Formatting: Iso8583Message -> structured text
    // ------------------------------------------------------------------------

    private fun formatMessage(message: Iso8583Message, specs: Map<Int, BitSpec>): String {
        val out = StringBuilder()
        out.append("Message = ").append(message.mti)

        val bits = message.fields.keys.toSortedSet()
        val bitmapBytes = Bitmap(bits).encode()
        out.append('\n').append("Bitmap = ")
        bitmapBytes.joinTo(out, separator = " ") { "%02X".format(it.toInt() and 0xFF) }

        for (bit in bits) {
            val spec = specs[bit]
                ?: throw IllegalArgumentException("bit $bit: no BitSpec defined")
            val display = naturalToDisplay(message.fields.getValue(bit), spec)
            out.append('\n').append("Bit ").append(bit).append(" = ").append(display)
        }
        return out.toString()
    }

    private fun naturalToDisplay(bytes: ByteArray, spec: BitSpec): String = when (spec.dataType) {
        // N / Z / A / AN / ANS share "bytes == ASCII text" natural form coming
        // out of Iso8583Unpacker, so display is a direct String decode.
        DataType.N, DataType.Z, DataType.A, DataType.AN, DataType.ANS ->
            String(bytes, Charsets.US_ASCII)
        DataType.B -> Hex.encode(bytes, uppercase = true)
    }

    // ------------------------------------------------------------------------
    // Parsing: hex -> bytes
    // ------------------------------------------------------------------------

    private fun parseHex(raw: String): ByteArray = try {
        Hex.decode(raw)
    } catch (e: IllegalArgumentException) {
        throw IllegalArgumentException("hex: ${e.message}", e)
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
                require(raw.all { it in '0'..'9' }) {
                    "bit $bit: ${spec.dataType} field requires decimal digits, got '$raw'"
                }
                raw.toByteArray(Charsets.US_ASCII)
            }
            DataType.A, DataType.AN, DataType.ANS -> {
                // Printable ASCII guard keeps the error message close to the
                // input; Iso8583Packer itself permits any byte for A/AN/ANS.
                require(raw.all { it.code in 0x20..0x7E }) {
                    "bit $bit: ${spec.dataType} field must be printable ASCII, got '$raw'"
                }
                raw.toByteArray(Charsets.US_ASCII)
            }
            DataType.B -> try {
                Hex.decode(raw)
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("bit $bit: B field requires hex, ${e.message}", e)
            }
        }
}
