package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tags DF31 (spec=1) and 9F5B (spec=8) — Issuer Script
 * Results. Mirrors `0x4175c0` / `0x41761c`:
 * - length must be a multiple of 5
 * - byte1 bits 8-5: result lookup (`issuer_script_processing_result`)
 *   note: PDA shifts the high nibble down so the low 4-bit value is used.
 * - byte1 bits 4-1: sequence number; 0 = "Not specified" else decimal.
 * - bytes 2-5: script identifier as 4-byte hex blob.
 */
object IssuerScriptResultsDirectHandler : DirectHandler {

    private const val GROUP = 5
    private const val RESULT_SLUG = "issuer_script_processing_result"

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size == 0 || value.size % GROUP != 0) {
            return "Length error: Issuer Script Results expects a multiple of 5 bytes, got ${value.size}"
        }
        val groups = value.size / GROUP
        return buildString {
            append("Issuer Script Results")
            for (i in 0 until groups) {
                val off = i * GROUP
                val b1 = value[off].toInt() and 0xFF
                val resultCode = (b1 ushr 4) and 0x0F
                val seq = b1 and 0x0F
                val resultText = lookups.lookup(RESULT_SLUG, resultCode)
                    ?: "<lookup '$RESULT_SLUG' missing>"
                val seqText = if (seq == 0) "Not specified" else seq.toString()
                val scriptId = buildString(8) {
                    for (k in 1..4) append("%02X".format(value[off + k].toInt() and 0xFF))
                }
                append('\n').append("  Group ").append(i + 1).append(": ")
                    .append("result=").append(resultCode)
                    .append(" (").append(resultText).append("), ")
                    .append("seq=").append(seqText).append(", ")
                    .append("scriptId=").append(scriptId)
            }
        }
    }
}
