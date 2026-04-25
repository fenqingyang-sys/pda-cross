package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag DF4B (POS Cardholder Interaction Information),
 * spec=4 (MasterCard). Mirrors `0x417f40`:
 * - byte 1: Version Number
 * - byte 2: PCII bitmask (slug `df4b_pcii_byte2_flags`)
 * - byte 3: RFU
 */
object PciiDirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 3
    private const val PCII_SLUG = "df4b_pcii_byte2_flags"

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: PCII expects 3 bytes, got ${value.size}"
        }
        val version = value[0].toInt() and 0xFF
        val flagsByte = value[1].toInt() and 0xFF
        val rfu = value[2].toInt() and 0xFF
        return buildString {
            append("POS Cardholder Interaction Information\n")
            append("  Version Number: ").append(version).append('\n')
            append("  Byte2 flags (0x").append("%02X".format(flagsByte)).append("):")
            val rows = lookups.bitmask(PCII_SLUG)
            if (rows == null) {
                append(" <lookup '").append(PCII_SLUG).append("' missing>")
            } else {
                var any = false
                for (row in rows) {
                    val mask = 1 shl (row.bit - 1)
                    if ((flagsByte and mask) != 0) {
                        append('\n').append("    bit ").append(row.bit).append(": ").append(row.text)
                        any = true
                    }
                }
                if (!any) append(" (none)")
            }
            append('\n').append("  Byte3 RFU: 0x").append("%02X".format(rfu))
        }
    }
}
