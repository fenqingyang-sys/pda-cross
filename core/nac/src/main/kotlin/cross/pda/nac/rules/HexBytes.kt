package cross.pda.nac.rules

/**
 * Parse a hex string (`"1A2B"`, `"1a2b"`, `"12 34 AB CD"`, `""`) into
 * its byte representation. ASCII whitespace separators are tolerated so
 * that BITMAP-criteria rules and other matcher inputs imported from
 * legacy Windows PDA `.dmp` files round-trip without surprise — the
 * legacy tool accepts space-separated hex literals routinely. Empty
 * input yields an empty array; odd-length (after whitespace strip) or
 * non-hex input raises [MatchException] with the offending text.
 *
 * Internal because the shape of the error path is tied to the matcher;
 * other modules should not lean on this helper.
 */
internal fun parseHexToBytes(text: String): ByteArray {
    if (text.isEmpty()) return ByteArray(0)
    val compact = text.filterNot { it.isWhitespace() }
    if (compact.isEmpty()) return ByteArray(0)
    if (compact.length % 2 != 0) {
        throw MatchException("hex string must have even length, got '${text}' (length=${compact.length})")
    }
    val out = ByteArray(compact.length / 2)
    var i = 0
    while (i < compact.length) {
        val hi = hexNibble(compact[i], text)
        val lo = hexNibble(compact[i + 1], text)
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
