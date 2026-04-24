package cross.pda.codec

/**
 * Longitudinal Redundancy Check (ISO 1155 / ASTM E1381): XOR of all bytes.
 *
 * Common in serial protocols and older payment frames (STX...ETX LRC).
 * Empty input returns 0x00. Appending the LRC to the data yields a new
 * stream whose LRC is 0, which is the standard parity check.
 */
object Lrc {

    fun of(bytes: ByteArray): Byte {
        var acc = 0
        for (b in bytes) acc = acc xor (b.toInt() and 0xFF)
        return acc.toByte()
    }
}
