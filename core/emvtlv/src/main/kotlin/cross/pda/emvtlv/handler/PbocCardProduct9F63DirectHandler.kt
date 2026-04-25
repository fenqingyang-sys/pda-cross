package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag 9F63 (PBOC Card Product Identification). Registered
 * at spec=2 (PBOC). Mirrors PDA's `0x41ac40`.
 *
 * Layout (16 bytes typical):
 * - Bytes 1-8: Bank Identifier Code (BIN). Rendered as hex; if a future
 *   `pboc_bank_bin` slug is shipped we surface it, otherwise BIN-only.
 * - Byte 9: Product capability bitmask
 *   (`9f63_card_product_identification_byte9_product_flags`).
 * - Byte 10: bits 8-4 = product type (`pboc_card_product_type`); bits 3-1 =
 *   version number (decimal).
 * - Byte 11: branched on byte 10's product type:
 *   - Standard card (type=1): simple form lookup.
 *   - Mobile/wearable (types 2, 3, 4, 16, ...): byte 11 also encodes
 *     SE / Token / TEE / Cloud participation flags in the high nibble.
 * - Byte 12: low nibble = manufacturer (`pboc_manufacturer`); high nibble RFU.
 * - Byte 13: cardholder authentication method bitmask
 *   (`9f63_byte13_cardholder_authentication_method_flags`).
 * - Byte 14: RFU for PBOC.
 * - Bytes 15-16: RFU for issuer.
 */
object PbocCardProduct9F63DirectHandler : DirectHandler {

    private const val MIN_LENGTH = 13
    private const val FULL_LENGTH = 16

    private const val BIN_BANK_SLUG = "pboc_bank_bin"
    private const val BYTE9_FLAGS_SLUG = "9f63_card_product_identification_byte9_product_flags"
    private const val PRODUCT_TYPE_SLUG = "pboc_card_product_type"
    private const val MANUFACTURER_SLUG = "pboc_manufacturer"
    private const val BYTE13_FLAGS_SLUG = "9f63_byte13_cardholder_authentication_method_flags"

    /** Product types whose byte 11 includes SE/Token/TEE/Cloud nibble decoding. */
    private val MOBILE_PRODUCT_TYPES = setOf(0x02, 0x03, 0x04, 0x10)

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size < MIN_LENGTH) {
            return "Length error: 9F63 expects at least $MIN_LENGTH bytes, got ${value.size}"
        }
        val sb = StringBuilder()
        sb.append("PBOC Card Product Identification:")

        // Bytes 1-8 BIN.
        val bin = value.copyOfRange(0, 8)
        val binHex = toHex(bin)
        val binValue = bin.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }
        val bankName = lookups.lookups[BIN_BANK_SLUG]?.firstOrNull { it.value.toLong() == binValue }?.text
        sb.append('\n').append("  BIN: ").append(binHex)
        if (bankName != null) {
            sb.append(" (").append(bankName).append(")")
        }

        // Byte 9 capability flags.
        renderBitmask(
            sb = sb,
            heading = "Byte 9 Capability flags",
            slug = BYTE9_FLAGS_SLUG,
            byteValue = value[8].toInt() and 0xFF,
            lookups = lookups,
        )

        // Byte 10: bits 8-4 product type, bits 3-1 version.
        val byte10 = value[9].toInt() and 0xFF
        val productType = (byte10 ushr 3) and 0x1F
        val version = byte10 and 0x07
        sb.append('\n').append("  Byte 10 Product Type: ")
            .append(lookupOrMissing(lookups, PRODUCT_TYPE_SLUG, productType))
            .append(" (0x").append("%02X".format(productType)).append(")")
        sb.append('\n').append("  Byte 10 Version: ").append(version)

        // Byte 11: branched on product type.
        val byte11 = value[10].toInt() and 0xFF
        sb.append('\n').append("  Byte 11 Card Form:")
        if (productType == 0x01) {
            // Standard card: plain form lookup. We don't have a dedicated slug,
            // emit the raw form code so the user sees the value.
            sb.append(' ').append("Standard form 0x").append("%02X".format(byte11))
        } else if (productType in MOBILE_PRODUCT_TYPES) {
            renderMobileForm(sb, byte11)
        } else {
            sb.append(' ').append("0x").append("%02X".format(byte11))
                .append(" (unknown product type ").append(productType).append(")")
        }

        // Byte 12: low nibble = manufacturer, high nibble RFU.
        val byte12 = value[11].toInt() and 0xFF
        val manufacturer = byte12 and 0x0F
        sb.append('\n').append("  Byte 12 Manufacturer: ")
            .append(lookupOrMissing(lookups, MANUFACTURER_SLUG, manufacturer))

        // Byte 13: cardholder authentication method bitmask.
        renderBitmask(
            sb = sb,
            heading = "Byte 13 Cardholder Authentication Method",
            slug = BYTE13_FLAGS_SLUG,
            byteValue = value[12].toInt() and 0xFF,
            lookups = lookups,
        )

        // Byte 14: RFU PBOC.
        if (value.size >= 14) {
            sb.append('\n').append("  Byte 14: RFU (PBOC) = ")
                .append("%02X".format(value[13].toInt() and 0xFF))
        }
        // Bytes 15-16: RFU issuer.
        if (value.size >= FULL_LENGTH) {
            sb.append('\n').append("  Bytes 15-16: RFU (issuer) = ")
                .append(toHex(value.copyOfRange(14, 16)))
        }
        return sb.toString()
    }

    private fun renderMobileForm(sb: StringBuilder, byte11: Int) {
        // Low nibble = mobile/wearable form code; high nibble = SE/Token/TEE/Cloud flags.
        val form = byte11 and 0x0F
        val flags = (byte11 ushr 4) and 0x0F
        val formLabel = when (form) {
            0x00 -> "Bluetooth"
            0x01 -> "Audio Port"
            0x02 -> "Data Port"
            0x03 -> "SD"
            0x04 -> "SIM"
            0x05 -> "Full Phone"
            0x06 -> "Apple"
            0x07 -> "HCE"
            else -> "Unknown form 0x%X".format(form)
        }
        sb.append(' ').append(formLabel)
        sb.append('\n').append("    SE Participation: ").append(flagOnOff(flags, 0x08))
        sb.append('\n').append("    Token Participation: ").append(flagOnOff(flags, 0x04))
        sb.append('\n').append("    TEE Participation: ").append(flagOnOff(flags, 0x02))
        sb.append('\n').append("    Cloud Participation: ").append(flagOnOff(flags, 0x01))
    }

    private fun flagOnOff(nibble: Int, mask: Int): String =
        if ((nibble and mask) != 0) "Yes" else "No"

    private fun renderBitmask(
        sb: StringBuilder,
        heading: String,
        slug: String,
        byteValue: Int,
        lookups: InternalLookupDict,
    ) {
        val rows = lookups.bitmask(slug)
        if (rows == null) {
            sb.append('\n').append("  ").append(heading).append(": <lookup '").append(slug).append("' missing>")
            return
        }
        sb.append('\n').append("  ").append(heading).append(":")
        var any = false
        for (row in rows) {
            if (row.text.trim().equals("RFU", ignoreCase = true)) continue
            if ((byteValue and (1 shl (row.bit - 1))) == 0) continue
            sb.append('\n').append("    Bit ").append(row.bit).append(": ").append(row.text)
            any = true
        }
        if (!any) {
            sb.append(' ').append("(no defined bits set)")
        }
    }

    private fun lookupOrMissing(lookups: InternalLookupDict, slug: String, value: Int): String =
        lookups.lookup(slug, value) ?: "<lookup '$slug' missing>"

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }
}
