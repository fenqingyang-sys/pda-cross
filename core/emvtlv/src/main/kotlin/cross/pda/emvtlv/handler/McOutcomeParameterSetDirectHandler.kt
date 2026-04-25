package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.BitmaskRow
import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag DF8129 (MC Outcome Parameter Set), spec=4.
 * Mirrors `0x417c90`. Minimum 5 bytes; trailing bytes (when present) are
 * passed through as hex since the index doc lists them as "field-off /
 * removal timeout per doc" without a parsed structure.
 *
 * Per EV3-Medium task spec:
 * - byte 1: Status (`outcome_status`)
 * - byte 2: Start (`outcome_start`)
 * - byte 3: Online Response Data (`outcome_online_response_data`)
 * - byte 4: CVM (`outcome_cvm`)
 * - byte 5 high nibble: Alternate Interface (`outcome_alternate_interface_preference`)
 * - byte 5 low  nibble: bitmask (`df8129_outcome_parameter_set_byte5_flags`,
 *   bits 1..4 only — see UNCLEAR note in EV3-Medium report).
 * - byte 6+ : extra (rendered as hex; index doc references field-off /
 *   removal timeout but no parsed layout was provided in the spec.)
 */
object McOutcomeParameterSetDirectHandler : DirectHandler {

    private const val MIN_LENGTH = 5
    private const val STATUS_SLUG = "outcome_status"
    private const val START_SLUG = "outcome_start"
    private const val ONLINE_SLUG = "outcome_online_response_data"
    private const val CVM_SLUG = "outcome_cvm"
    private const val ALT_IF_SLUG = "outcome_alternate_interface_preference"
    private const val BYTE5_FLAGS_SLUG = "df8129_outcome_parameter_set_byte5_flags"

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size < MIN_LENGTH) {
            return "Length error: MC Outcome Parameter Set expects at least 5 bytes, got ${value.size}"
        }
        val status = value[0].toInt() and 0xFF
        val start = value[1].toInt() and 0xFF
        val online = value[2].toInt() and 0xFF
        val cvm = value[3].toInt() and 0xFF
        val byte5 = value[4].toInt() and 0xFF
        val highNibble = (byte5 ushr 4) and 0x0F
        val lowNibble = byte5 and 0x0F
        return buildString {
            append("MC Outcome Parameter Set\n")
            append("  Status: ").append(status)
                .append(" (").append(label(lookups, STATUS_SLUG, status)).append(")\n")
            append("  Start: ").append(start)
                .append(" (").append(label(lookups, START_SLUG, start)).append(")\n")
            append("  Online Response Data: ").append(online)
                .append(" (").append(label(lookups, ONLINE_SLUG, online)).append(")\n")
            append("  CVM: ").append(cvm)
                .append(" (").append(label(lookups, CVM_SLUG, cvm)).append(")\n")
            append("  Alternate Interface: ").append(highNibble)
                .append(" (").append(label(lookups, ALT_IF_SLUG, highNibble)).append(")\n")
            append("  Byte5 low nibble flags (0x").append("%X".format(lowNibble)).append("):")
            renderBitmaskLowNibble(this, lowNibble, lookups.bitmask(BYTE5_FLAGS_SLUG))
            if (value.size > MIN_LENGTH) {
                append('\n').append("  Extra: ").append(hex(value, MIN_LENGTH, value.size - MIN_LENGTH))
            }
        }
    }

    private fun label(lookups: InternalLookupDict, slug: String, value: Int): String =
        lookups.lookup(slug, value) ?: "<lookup '$slug' missing>"

    private fun renderBitmaskLowNibble(builder: StringBuilder, lowNibble: Int, rows: List<BitmaskRow>?) {
        if (rows == null) {
            builder.append(" <lookup '").append(BYTE5_FLAGS_SLUG).append("' missing>")
            return
        }
        var any = false
        for (row in rows) {
            if (row.bit > 4) continue
            val mask = 1 shl (row.bit - 1)
            if ((lowNibble and mask) != 0) {
                builder.append('\n').append("    bit ").append(row.bit).append(": ").append(row.text)
                any = true
            }
        }
        if (!any) builder.append(" (none set)")
    }

    private fun hex(bytes: ByteArray, offset: Int, length: Int): String =
        buildString(length * 2) {
            for (i in 0 until length) append("%02X".format(bytes[offset + i].toInt() and 0xFF))
        }
}
