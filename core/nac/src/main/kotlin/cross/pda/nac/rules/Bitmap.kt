package cross.pda.nac.rules

/**
 * Decode an ISO 8583 style bitmap from its hex representation into the set
 * of 1-based bit numbers that are set.
 *
 * Bit numbering, matching the ISO 8583 convention used across this codebase:
 * * bit 1 = high bit of byte 0
 * * bit 8 = low bit of byte 0
 * * bit 9 = high bit of byte 1, and so on.
 *
 * Any even-length hex string is accepted, so 8-byte primary bitmaps,
 * 16-byte secondary extensions and 32-byte tertiary extensions all work.
 * Malformed hex raises [MatchException] via [parseHexToBytes].
 */
internal fun parseBitmapBits(hex: String): Set<Int> {
    val bytes = parseHexToBytes(hex)
    if (bytes.isEmpty()) return emptySet()
    val out = LinkedHashSet<Int>()
    for (byteIndex in bytes.indices) {
        val b = bytes[byteIndex].toInt() and 0xFF
        if (b == 0) continue
        for (bitInByte in 0 until 8) {
            // high bit first -> bit number = byteIndex*8 + (bitInByte+1)
            val mask = 1 shl (7 - bitInByte)
            if ((b and mask) != 0) {
                out += byteIndex * 8 + bitInByte + 1
            }
        }
    }
    return out
}
