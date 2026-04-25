package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.BitFieldHandler
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag 9F69 (Card Authentication Related Data). Registered
 * at spec=2 (PBOC). Mirrors PDA's `0x41b860` / `0x41b8a8`.
 *
 * Layout (7 or 8 bytes):
 * - Byte 1: Version of fDDA.
 * - Bytes 2-5: Unpredictable Number.
 * - Bytes 6-7: Card Transaction Qualifiers (CTQ). The same 2-byte structure
 *   as tag 9F6C — we delegate decoding to [BitFieldHandler] so the bit
 *   labels stay in lockstep with the bundled bit-field dictionary.
 * - Byte 8: RFU (only when present).
 *
 * Constructor-injected with [BitFieldHandler] (option B) so we never reach
 * outside the registry for the recursion target.
 */
class Card9F69DirectHandler(private val bitField: BitFieldHandler) : DirectHandler {

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH_SHORT && value.size != EXPECTED_LENGTH_LONG) {
            return "Length error: 9F69 expects 7 or 8 bytes, got ${value.size}"
        }
        val sb = StringBuilder()
        sb.append("Card Authentication Related Data:")
        sb.append('\n').append("  Version of fDDA = ").append("%02X".format(value[0].toInt() and 0xFF))
        sb.append('\n').append("  Unpredictable Number = ").append(toHex(value.copyOfRange(1, 5)))

        val ctqBytes = value.copyOfRange(5, 7)
        val ctqDecoded = bitField.interpret(CTQ_TAG, CTQ_SPEC, ctqBytes)
        sb.append('\n').append("  CTQ (").append(toHex(ctqBytes)).append("):")
        if (ctqDecoded == null) {
            sb.append('\n').append("    <lookup '9F6C bit-field' missing>")
        } else {
            for (line in ctqDecoded.split('\n')) {
                sb.append('\n').append("    ").append(line)
            }
        }

        if (value.size == EXPECTED_LENGTH_LONG) {
            sb.append('\n').append("  Byte 8 RFU = ").append("%02X".format(value[7].toInt() and 0xFF))
        }
        return sb.toString()
    }

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }

    companion object {
        private const val EXPECTED_LENGTH_SHORT = 7
        private const val EXPECTED_LENGTH_LONG = 8

        /** 9F6C is registered at spec=1 in the bundled bit-field dictionary. */
        private const val CTQ_TAG = "9F6C"
        private const val CTQ_SPEC = 1
    }
}
