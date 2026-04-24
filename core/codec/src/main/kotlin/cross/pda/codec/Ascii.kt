package cross.pda.codec

/**
 * Strict 7-bit ASCII codec.
 *
 * Accepts the full 0x00..0x7F range — **including control characters
 * (0x00-0x1F) and DEL (0x7F)** — because this tool is used to inspect
 * and construct raw protocol frames where those bytes are legitimate
 * content (e.g. STX/ETX/FS in ISO 8583 edge cases, or embedded nulls
 * in debug dumps).
 *
 * Callers that need printable-only validation (e.g. textual ISO 8583
 * fields, EMV Tag 5F20 Cardholder Name) must layer their own check on
 * top; this codec does not enforce printability.
 *
 * Any byte > 0x7F or character > U+007F is rejected with
 * [IllegalArgumentException].
 */
object Ascii {

    fun encode(text: String): ByteArray {
        val out = ByteArray(text.length)
        for (i in text.indices) {
            val c = text[i].code
            require(c in 0..0x7F) { "non-ASCII character at index $i: U+%04X".format(c) }
            out[i] = c.toByte()
        }
        return out
    }

    fun decode(bytes: ByteArray): String {
        val chars = CharArray(bytes.size)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            require(v <= 0x7F) { "non-ASCII byte at index $i: 0x%02X".format(v) }
            chars[i] = v.toChar()
        }
        return String(chars)
    }
}
