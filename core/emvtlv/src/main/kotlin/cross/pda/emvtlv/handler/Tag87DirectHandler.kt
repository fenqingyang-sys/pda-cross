package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag 87 (Application Priority Indicator). Registered at
 * spec=1.
 *
 * Single-byte encoding (mirrors PDA's `0x417770`):
 * - bit 8: `1` = "Application may not be selected without confirmation by
 *   cardholder"; `0` = "Application may be selected without confirmation by
 *   cardholder"
 * - bits 7-5: RFU
 * - bits 4-1: priority — `0` = "No priority assigned", `1..15` = "Priority N
 *   (1 = highest)"
 */
object Tag87DirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 1

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: Application Priority Indicator expects 1 byte, got ${value.size}"
        }
        val b = value[0].toInt() and 0xFF
        val confirmRequired = (b and 0x80) != 0
        val priority = b and 0x0F
        return buildString {
            append("Application Priority Indicator\n")
            append("  ")
            append(
                if (confirmRequired) {
                    "Application may not be selected without confirmation by cardholder"
                } else {
                    "Application may be selected without confirmation by cardholder"
                },
            )
            append('\n')
            append("  Priority: ").append(priority).append(" (")
            append(
                when (priority) {
                    0 -> "No priority assigned"
                    1 -> "Priority 1 (1 = highest)"
                    in 2..15 -> "Priority $priority"
                    else -> "Priority $priority"
                },
            )
            append(')')
        }
    }
}
