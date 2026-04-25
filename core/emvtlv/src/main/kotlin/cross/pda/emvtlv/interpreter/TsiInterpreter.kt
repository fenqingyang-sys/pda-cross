package cross.pda.emvtlv.interpreter

/**
 * Decoded TSI (Transaction Status Information, tag 9B). 2 bytes, only byte 1
 * carries defined bits; byte 2 is entirely RFU and therefore contributes no
 * entries to [flags].
 */
data class Tsi(val raw: ByteArray, val flags: List<BitFlag>) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Tsi) return false
        if (!raw.contentEquals(other.raw)) return false
        if (flags != other.flags) return false
        return true
    }

    override fun hashCode(): Int {
        var result = raw.contentHashCode()
        result = 31 * result + flags.hashCode()
        return result
    }
}

object TsiInterpreter {

    private const val TAG = "TSI"
    private const val EXPECTED_LENGTH = 2

    private val BIT_TABLE: List<Triple<Int, Int, String>> = listOf(
        Triple(1, 8, "Offline data authentication was performed"),
        Triple(1, 7, "Cardholder verification was performed"),
        Triple(1, 6, "Card risk management was performed"),
        Triple(1, 5, "Issuer authentication was performed"),
        Triple(1, 4, "Terminal risk management was performed"),
        Triple(1, 3, "Script processing was performed"),
        // Byte 2 is entirely RFU -- intentionally omitted.
    )

    fun decode(value: ByteArray): Tsi {
        if (value.size != EXPECTED_LENGTH) {
            throw InterpretException.WrongLength(
                tag = TAG,
                expected = EXPECTED_LENGTH..EXPECTED_LENGTH,
                actual = value.size,
            )
        }
        val flags = BIT_TABLE.map { (byteIndex, bitNumber, name) ->
            val byte = value[byteIndex - 1].toInt() and 0xFF
            val mask = 1 shl (bitNumber - 1)
            BitFlag(
                byteIndex = byteIndex,
                bitNumber = bitNumber,
                set = (byte and mask) != 0,
                name = name,
            )
        }
        return Tsi(raw = value.copyOf(), flags = flags)
    }
}
