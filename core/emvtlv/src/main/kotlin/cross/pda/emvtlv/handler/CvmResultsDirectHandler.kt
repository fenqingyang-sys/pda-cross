package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag 9F34 (CVM Results), spec=1. Mirrors `0x41a9c0`:
 * the value is exactly 3 bytes; bytes 1-2 are decoded by the same CVM rule
 * helper used for 8E, byte 3 is the CVM Result lookup (Fail / Successful).
 */
object CvmResultsDirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 3
    private const val CVM_RESULT_SLUG = "cvm_result"

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: CVM Results expects 3 bytes, got ${value.size}"
        }
        val rule = CvmRuleDecoder.decode(value[0].toInt(), value[1].toInt(), lookups)
        val resultCode = value[2].toInt() and 0xFF
        val resultText = lookups.lookup(CVM_RESULT_SLUG, resultCode)
            ?: "Unknown"
        return buildString {
            append("CVM Results\n")
            append("  ")
            CvmRuleDecoder.render(this, rule)
            append('\n').append("  Result: ").append(resultCode)
                .append(" (").append(resultText).append(')')
        }
    }
}
