package cross.pda.codec

/**
 * Hex string ↔ byte array codec.
 *
 * Encode produces uppercase hex by default, with no separator.
 * Decode is case-insensitive and tolerates whitespace (space, tab, newline),
 * dashes, underscores, and colons as separators — common in hex dumps.
 */
object Hex {

    private val HEX_UPPER = "0123456789ABCDEF".toCharArray()
    private val HEX_LOWER = "0123456789abcdef".toCharArray()

    fun encode(bytes: ByteArray, uppercase: Boolean = true): String {
        val alphabet = if (uppercase) HEX_UPPER else HEX_LOWER
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val b = bytes[i].toInt() and 0xFF
            chars[i * 2] = alphabet[b ushr 4]
            chars[i * 2 + 1] = alphabet[b and 0x0F]
        }
        return String(chars)
    }

    fun decode(hex: String): ByteArray {
        val cleaned = buildString(hex.length) {
            for (c in hex) {
                if (!c.isWhitespace() && c != '-' && c != '_' && c != ':') append(c)
            }
        }
        require(cleaned.length % 2 == 0) { "hex string must have even length after stripping separators: '$cleaned'" }
        val out = ByteArray(cleaned.length / 2)
        for (i in out.indices) {
            val hi = nibble(cleaned[i * 2])
            val lo = nibble(cleaned[i * 2 + 1])
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun nibble(c: Char): Int =
        when (c) {
            in '0'..'9' -> c - '0'
            in 'a'..'f' -> c - 'a' + 10
            in 'A'..'F' -> c - 'A' + 10
            else -> throw IllegalArgumentException("not a hex character: '$c'")
        }
}
