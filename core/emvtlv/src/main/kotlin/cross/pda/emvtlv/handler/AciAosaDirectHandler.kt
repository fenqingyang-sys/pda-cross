package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag 9F5D (Application Capabilities Information / AOSA),
 * spec=1. Mirrors `0x417850`:
 * - byte1 high nibble: ACI Version Number (slug `aci_version`)
 * - byte1 low  nibble: Data Storage Version (slug `data_storage_version`)
 * - byte2 bits 8-4: RFU
 *   bit 3: Support for field off detection
 *   bit 2: Support for balance reading
 *   bit 1: CDA Supported (As in EMV / Over TC, ARQC and AAC)
 * - byte3: SDS Scheme Indicator (slug `sds_scheme_indicator`)
 */
object AciAosaDirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 3
    private const val ACI_SLUG = "aci_version"
    private const val DSV_SLUG = "data_storage_version"
    private const val SDS_SLUG = "sds_scheme_indicator"

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: ACI/AOSA expects 3 bytes, got ${value.size}"
        }
        val b1 = value[0].toInt() and 0xFF
        val b2 = value[1].toInt() and 0xFF
        val b3 = value[2].toInt() and 0xFF
        val aciVer = (b1 ushr 4) and 0x0F
        val dsv = b1 and 0x0F
        val aciText = lookups.lookup(ACI_SLUG, aciVer) ?: "<lookup '$ACI_SLUG' missing>"
        val dsvText = lookups.lookup(DSV_SLUG, dsv) ?: "<lookup '$DSV_SLUG' missing>"
        val sdsText = lookups.lookup(SDS_SLUG, b3) ?: "<lookup '$SDS_SLUG' missing>"
        val cdaLabel = if ((b2 and 0x01) != 0) {
            "CDA Supported Over TC, ARQC and AAC"
        } else {
            "CDA Supported As in EMV"
        }
        return buildString {
            append("ACI / AOSA\n")
            append("  ACI Version: ").append(aciVer).append(" (").append(aciText).append(")\n")
            append("  Data Storage Version: ").append(dsv).append(" (").append(dsvText).append(")\n")
            append("  Field-off detection supported: ").append((b2 and 0x04) != 0).append('\n')
            append("  Balance reading supported: ").append((b2 and 0x02) != 0).append('\n')
            append("  CDA: ").append(cdaLabel).append('\n')
            append("  SDS Scheme Indicator: ").append(b3).append(" (").append(sdsText).append(')')
        }
    }
}
