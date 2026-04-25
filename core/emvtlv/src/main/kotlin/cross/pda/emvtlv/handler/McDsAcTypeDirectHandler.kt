package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag DF8108 (MasterCard DS AC Type). Registered at
 * spec=4.
 *
 * Single-byte encoding (mirrors PDA's `0x417ae0`):
 * - bits 8-7: AC Type, lookup `cryptogram_type_ac_type`
 * - bits 6-1: RFU (only rendered when set)
 */
object McDsAcTypeDirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 1
    private const val AC_TYPE_SLUG = "cryptogram_type_ac_type"
    private const val RFU_MASK = 0x3F

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: MC DS AC Type expects 1 byte, got ${value.size}"
        }
        val b = value[0].toInt() and 0xFF
        val acType = (b ushr 6) and 0x03
        val rfu = b and RFU_MASK
        val acText = lookups.lookup(AC_TYPE_SLUG, acType) ?: "<lookup '$AC_TYPE_SLUG' missing>"
        return buildString {
            append("MC DS AC Type\n")
            append("  Bits 8-7 (AC Type): ").append(acType).append(" (").append(acText).append(')')
            if (rfu != 0) {
                append('\n').append("  Bits 6-1 RFU set: 0x").append("%02X".format(rfu))
            }
        }
    }
}
