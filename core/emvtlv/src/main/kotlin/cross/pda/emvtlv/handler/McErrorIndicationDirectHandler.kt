package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag DF8115 (MasterCard Error Indication), spec=4.
 * Mirrors `0x417b90`:
 * - byte1: L1 (`error_indication_l1`)
 * - byte2: L2 (`error_indication_l2`)
 * - byte3: L3 (`error_indication_l3`)
 * - bytes 4-5: SW12 (status bytes from card, hex)
 * - byte6: Msg On Error — same enum as Message Identifier
 */
object McErrorIndicationDirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 6
    private const val L1_SLUG = "error_indication_l1"
    private const val L2_SLUG = "error_indication_l2"
    private const val L3_SLUG = "error_indication_l3"
    private const val MSG_SLUG = "message_identifier"

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: MC Error Indication expects 6 bytes, got ${value.size}"
        }
        val b1 = value[0].toInt() and 0xFF
        val b2 = value[1].toInt() and 0xFF
        val b3 = value[2].toInt() and 0xFF
        val sw12 = "%02X%02X".format(value[3].toInt() and 0xFF, value[4].toInt() and 0xFF)
        val b6 = value[5].toInt() and 0xFF
        return buildString {
            append("MC Error Indication\n")
            append("  L1: ").append(b1).append(" (").append(label(lookups, L1_SLUG, b1)).append(")\n")
            append("  L2: ").append(b2).append(" (").append(label(lookups, L2_SLUG, b2)).append(")\n")
            append("  L3: ").append(b3).append(" (").append(label(lookups, L3_SLUG, b3)).append(")\n")
            append("  SW12: ").append(sw12).append('\n')
            append("  Msg On Error: ").append(b6).append(" (").append(label(lookups, MSG_SLUG, b6)).append(')')
        }
    }

    private fun label(lookups: InternalLookupDict, slug: String, value: Int): String =
        lookups.lookup(slug, value) ?: "<lookup '$slug' missing>"
}
