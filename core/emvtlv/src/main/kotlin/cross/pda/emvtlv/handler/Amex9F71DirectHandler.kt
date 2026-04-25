package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag 9F71 (AMEX Mobile CVM Results). Registered at
 * spec=32.
 *
 * Three-byte encoding (mirrors PDA's `0x4182a0`):
 * - byte 1: lookup `amex_mobile_cvm_byte1` (Mobile CVM Performed)
 * - byte 2: lookup `amex_mobile_cvm_byte2` (Mobile CVM Required)
 * - byte 3: lookup `amex_mobile_cvm_byte3` (Mobile CVM Result)
 *
 * Each byte is treated as an unsigned integer index into its own table.
 * Unknown values fall through to a placeholder.
 */
object Amex9F71DirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 3
    private const val BYTE1_SLUG = "amex_mobile_cvm_byte1"
    private const val BYTE2_SLUG = "amex_mobile_cvm_byte2"
    private const val BYTE3_SLUG = "amex_mobile_cvm_byte3"

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: AMEX Mobile CVM Results expects 3 bytes, got ${value.size}"
        }
        val b1 = value[0].toInt() and 0xFF
        val b2 = value[1].toInt() and 0xFF
        val b3 = value[2].toInt() and 0xFF
        val t1 = lookups.lookup(BYTE1_SLUG, b1) ?: "<lookup '$BYTE1_SLUG' missing>"
        val t2 = lookups.lookup(BYTE2_SLUG, b2) ?: "<lookup '$BYTE2_SLUG' missing>"
        val t3 = lookups.lookup(BYTE3_SLUG, b3) ?: "<lookup '$BYTE3_SLUG' missing>"
        return buildString {
            append("AMEX Mobile CVM Results\n")
            append("  Byte1 (CVM Performed): 0x").append("%02X".format(b1))
                .append(" (").append(t1).append(")\n")
            append("  Byte2 (CVM Required): 0x").append("%02X".format(b2))
                .append(" (").append(t2).append(")\n")
            append("  Byte3 (CVM Result): 0x").append("%02X".format(b3))
                .append(" (").append(t3).append(')')
        }
    }
}
