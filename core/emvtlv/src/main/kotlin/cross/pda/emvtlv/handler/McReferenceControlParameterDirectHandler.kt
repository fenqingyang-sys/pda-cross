package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag DF8114 (MasterCard Reference Control Parameter).
 * Registered at spec=4.
 *
 * Single-byte encoding (mirrors PDA's `0x417fb0`):
 * - bits 8-7: AC Type, lookup `cryptogram_type_ac_type`
 * - bit 6: RFU
 * - bit 5: `1` = "CDA Signature Requested"; `0` = "CDA Signature Not Requested"
 * - bits 4-1: RFU
 */
object McReferenceControlParameterDirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 1
    private const val AC_TYPE_SLUG = "cryptogram_type_ac_type"
    private const val CDA_BIT = 0x10
    private const val RFU_MASK = 0x2F

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: MC Reference Control Parameter expects 1 byte, got ${value.size}"
        }
        val b = value[0].toInt() and 0xFF
        val acType = (b ushr 6) and 0x03
        val cda = (b and CDA_BIT) != 0
        val rfu = b and RFU_MASK
        val acText = lookups.lookup(AC_TYPE_SLUG, acType) ?: "<lookup '$AC_TYPE_SLUG' missing>"
        return buildString {
            append("MC Reference Control Parameter\n")
            append("  Bits 8-7 (AC Type): ").append(acType).append(" (").append(acText).append(")\n")
            append("  Bit 5: ").append(
                if (cda) "CDA Signature Requested" else "CDA Signature Not Requested",
            )
            if (rfu != 0) {
                append('\n').append("  RFU bits set: 0x").append("%02X".format(rfu))
            }
        }
    }
}
