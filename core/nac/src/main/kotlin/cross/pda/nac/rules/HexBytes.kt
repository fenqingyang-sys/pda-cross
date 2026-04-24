package cross.pda.nac.rules

/**
 * Parse a hex string (`"1A2B"`, `"1a2b"`, `""`) into its byte representation.
 * Empty input yields an empty array. Odd-length or non-hex input raises
 * [MatchException] with the offending text in the message.
 *
 * Internal because the shape of the error path is tied to the matcher;
 * other modules should not lean on this helper.
 */
internal fun parseHexToBytes(text: String): ByteArray {
    if (text.isEmpty()) return ByteArray(0)
    if (text.length % 2 != 0) {
        throw MatchException("hex string must have even length, got '${text}' (length=${text.length})")
    }
    val out = ByteArray(text.length / 2)
    var i = 0
    while (i < text.length) {
        val hi = hexNibble(text[i], text)
        val lo = hexNibble(text[i + 1], text)
        out[i / 2] = ((hi shl 4) or lo).toByte()
        i += 2
    }
    return out
}

private fun hexNibble(ch: Char, full: String): Int = when (ch) {
    in '0'..'9' -> ch - '0'
    in 'a'..'f' -> 10 + (ch - 'a')
    in 'A'..'F' -> 10 + (ch - 'A')
    else -> throw MatchException("non-hex character '$ch' in '$full'")
}
