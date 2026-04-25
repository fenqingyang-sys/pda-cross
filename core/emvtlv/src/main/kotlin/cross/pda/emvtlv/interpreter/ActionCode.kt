package cross.pda.emvtlv.interpreter

/**
 * Decoded form of a 5-byte EMV "action-code" style value.
 *
 * Tags sharing this layout: TVR (95), IAC-Denial (9F0E), IAC-Online (9F0F),
 * IAC-Default (9F0D). Book 3 Annex C5.
 *
 * [raw] is the original bytes. [flags] lists every defined (non-RFU) bit with
 * its set/unset state, in byte-then-bit-descending order.
 */
data class ActionCodeBits(
    val raw: ByteArray,
    val flags: List<BitFlag>,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ActionCodeBits) return false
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

/**
 * Decoder for the 5-byte EMV action-code layout (TVR / IAC-*).
 *
 * RFU bits are intentionally omitted from [ActionCodeBits.flags] — emitting
 * them would force UI code to filter placeholder rows. Callers interested in
 * raw bit state can inspect [ActionCodeBits.raw] directly.
 */
object ActionCodeInterpreter {

    private const val TAG = "TVR/IAC"
    private const val EXPECTED_LENGTH = 5

    /**
     * Each entry is (byteIndex 1-based, bitNumber 1-based, name).
     * Ordered by byte ascending, bit descending, matching the spec tables.
     * Only defined bits appear; RFU positions are skipped.
     */
    private val BIT_TABLE: List<Triple<Int, Int, String>> = listOf(
        // Byte 1: Offline data authentication.
        Triple(1, 8, "Offline data authentication was not performed"),
        Triple(1, 7, "SDA failed"),
        Triple(1, 6, "ICC data missing"),
        Triple(1, 5, "Card appears on terminal exception file"),
        Triple(1, 4, "DDA failed"),
        Triple(1, 3, "CDA failed"),
        Triple(1, 2, "SDA selected"),
        // Byte 2: Processing restrictions.
        Triple(2, 8, "ICC and terminal have different application versions"),
        Triple(2, 7, "Expired application"),
        Triple(2, 6, "Application not yet effective"),
        Triple(2, 5, "Requested service not allowed for card product"),
        Triple(2, 4, "New card"),
        // Byte 3: Cardholder verification.
        Triple(3, 8, "Cardholder verification was not successful"),
        Triple(3, 7, "Unrecognised CVM"),
        Triple(3, 6, "PIN Try Limit exceeded"),
        Triple(3, 5, "PIN entry required and PIN pad not present or not working"),
        Triple(3, 4, "PIN entry required, PIN pad present, but PIN was not entered"),
        Triple(3, 3, "Online PIN entered"),
        // Byte 4: Terminal risk management.
        Triple(4, 8, "Transaction exceeds floor limit"),
        Triple(4, 7, "Lower consecutive offline limit exceeded"),
        Triple(4, 6, "Upper consecutive offline limit exceeded"),
        Triple(4, 5, "Transaction selected randomly for online processing"),
        Triple(4, 4, "Merchant forced transaction online"),
        // Byte 5: Issuer authentication & scripts.
        Triple(5, 8, "Default TDOL used"),
        Triple(5, 7, "Issuer authentication failed"),
        Triple(5, 6, "Script processing failed before final GENERATE AC"),
        Triple(5, 5, "Script processing failed after final GENERATE AC"),
    )

    fun decode(value: ByteArray): ActionCodeBits {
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
        return ActionCodeBits(raw = value.copyOf(), flags = flags)
    }
}
