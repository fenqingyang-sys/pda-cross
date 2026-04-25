package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tags 9F4D and DF4D (Log Entry). Registered at spec=1.
 *
 * Two-byte encoding (mirrors PDA's `0x4173a0`):
 * - byte 1: SFI of the file containing the transaction log
 * - byte 2: Maximum number of records (decimal)
 *
 * The legacy implementation also caches the SFI on `this+0x69d`/`+0x69e` per
 * tag; that side effect doesn't apply to a stateless interpreter, so it is
 * intentionally omitted.
 */
object LogEntryDirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 2

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: Invalid Log Entry data, it must be 2bytes (got ${value.size})"
        }
        val sfi = value[0].toInt() and 0xFF
        val maxRecords = value[1].toInt() and 0xFF
        return buildString {
            append("Log Entry\n")
            append("  SFI = ").append("%02X".format(sfi))
            append(" (SFI of file containing log)\n")
            append("  Maximum number of records: ").append(maxRecords)
        }
    }
}
