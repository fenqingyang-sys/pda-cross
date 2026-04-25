package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.BitmaskRow
import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag 9F70 (AMEX Card Interface and Payment Capabilities),
 * spec=32. Mirrors `0x4181f0`:
 * - length must be 2 bytes
 * - byte1 bitmask: slug `9f70_amex_interface_capabilities_byte1`
 * - byte2 high nibble bitmask: slug `9f70_amex_payment_capabilities_byte2_high_nibble`
 * - byte2 low  nibble: Dynamic Limit Set / payment-system assigned
 *   (the index doc does not provide a parsed lookup for this nibble; we surface
 *   it as the raw value with the doc-supplied label.)
 */
object AmexCardInterfaceDirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 2
    private const val BYTE1_SLUG = "9f70_amex_interface_capabilities_byte1"
    private const val BYTE2_HIGH_SLUG = "9f70_amex_payment_capabilities_byte2_high_nibble"

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: AMEX 9F70 expects 2 bytes, got ${value.size}"
        }
        val b1 = value[0].toInt() and 0xFF
        val b2 = value[1].toInt() and 0xFF
        val highNibble = (b2 ushr 4) and 0x0F
        val lowNibble = b2 and 0x0F
        return buildString {
            append("AMEX Card Interface and Payment Capabilities\n")
            append("  Byte1 (0x").append("%02X".format(b1)).append(") interface capabilities:")
            renderBitmask(this, b1, lookups.bitmask(BYTE1_SLUG), BYTE1_SLUG)
            append('\n').append("  Byte2 high nibble (0x").append("%X".format(highNibble))
                .append(") payment capabilities:")
            renderBitmask(this, highNibble shl 4, lookups.bitmask(BYTE2_HIGH_SLUG), BYTE2_HIGH_SLUG)
            append('\n').append("  Byte2 low nibble: 0x").append("%X".format(lowNibble))
                .append(" (Dynamic Limit Set / payment-system assigned)")
        }
    }

    private fun renderBitmask(
        builder: StringBuilder,
        rawByte: Int,
        rows: List<BitmaskRow>?,
        slug: String,
    ) {
        if (rows == null) {
            builder.append(" <lookup '").append(slug).append("' missing>")
            return
        }
        var any = false
        for (row in rows) {
            val mask = 1 shl (row.bit - 1)
            if ((rawByte and mask) != 0) {
                builder.append('\n').append("    bit ").append(row.bit).append(": ").append(row.text)
                any = true
            }
        }
        if (!any) builder.append(" (none set)")
    }
}
