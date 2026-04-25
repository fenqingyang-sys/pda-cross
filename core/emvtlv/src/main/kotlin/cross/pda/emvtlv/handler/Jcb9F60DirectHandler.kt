package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag 9F60 (JCB Issuer Update Parameter). Registered at
 * spec=16.
 *
 * Single-byte encoding (mirrors PDA's `0x4185e0`):
 * - bits 8-3: RFU (only rendered when set)
 * - bits 2-1: issuer-update expectation, lookup `jcb_issuer_update_parameter`
 */
object Jcb9F60DirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 1
    private const val SLUG = "jcb_issuer_update_parameter"
    private const val RFU_MASK = 0xFC

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: JCB Issuer Update Parameter expects 1 byte, got ${value.size}"
        }
        val b = value[0].toInt() and 0xFF
        val rfu = b and RFU_MASK
        val code = b and 0x03
        val text = lookups.lookup(SLUG, code) ?: "<lookup '$SLUG' missing>"
        return buildString {
            append("JCB Issuer Update Parameter\n")
            append("  Bits 2-1: ").append(code).append(" (").append(text).append(')')
            if (rfu != 0) {
                append('\n').append("  Bits 8-3 RFU set: 0x").append("%02X".format(rfu))
            }
        }
    }
}
