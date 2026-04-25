package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/** Decoded view of a single 2-byte CVM Rule (used by 8E and 9F34). */
data class CvmRule(
    val rfuBit: Boolean,
    val applyNextOnFail: Boolean,
    val cvmCode: Int,
    val cvmCodeText: String,
    val conditionCode: Int,
    val conditionText: String,
)

/**
 * Decodes the 2-byte CVM Rule layout shared by `8E` and `9F34`. Mirrors the
 * legacy `0x417000` helper: byte1 carries an RFU flag (bit8), the
 * fail/next-rule flag (bit7) and the CVM Code (bits 6-1); byte2 is the
 * Condition Code.
 *
 * Both lookup slugs (`cvm_code`, `cvm_condition_code`) come from the bundled
 * internal dictionary; if the slug or the value within it is missing we fall
 * back to a `<lookup '...' missing>` placeholder so the UI keeps rendering.
 */
internal object CvmRuleDecoder {

    const val CVM_CODE_SLUG = "cvm_code"
    const val CVM_CONDITION_SLUG = "cvm_condition_code"

    fun decode(byte1: Int, byte2: Int, lookups: InternalLookupDict): CvmRule {
        val b1 = byte1 and 0xFF
        val b2 = byte2 and 0xFF
        val cvmCode = b1 and 0x3F
        return CvmRule(
            rfuBit = (b1 and 0x80) != 0,
            applyNextOnFail = (b1 and 0x40) != 0,
            cvmCode = cvmCode,
            cvmCodeText = lookups.lookup(CVM_CODE_SLUG, cvmCode)
                ?: "<lookup '$CVM_CODE_SLUG' missing>",
            conditionCode = b2,
            conditionText = lookups.lookup(CVM_CONDITION_SLUG, b2)
                ?: "<lookup '$CVM_CONDITION_SLUG' missing>",
        )
    }

    /** Render a single rule onto the given builder; caller controls separator. */
    fun render(builder: StringBuilder, rule: CvmRule) {
        val failBranch = if (rule.applyNextOnFail) {
            "Apply succeeding CV rule if this CVM unsuccessful"
        } else {
            "Fail cardholder verification if this CVM unsuccessful"
        }
        builder.append("CVM=").append(rule.cvmCode)
            .append(" (").append(rule.cvmCodeText).append("), ")
            .append("Cond=").append(rule.conditionCode)
            .append(" (").append(rule.conditionText).append("), ")
            .append(failBranch)
        if (rule.rfuBit) builder.append(", RFU bit set")
    }
}

/**
 * Direct handler for tag 8E (CVM List), spec=1. Mirrors `0x41aa20`:
 * - bytes 1-4: Amount X (binary unsigned, 32-bit)
 * - bytes 5-8: Amount Y
 * - bytes 9..: pairs of 2-byte CVM rules.
 *
 * Length must be at least 8 and the rules region must be a multiple of 2.
 */
object CvmListDirectHandler : DirectHandler {

    private const val MIN_HEADER = 8

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size < MIN_HEADER) {
            return "Length error: CVM List expects at least 8 bytes, got ${value.size}"
        }
        val ruleBytes = value.size - MIN_HEADER
        if (ruleBytes % 2 != 0) {
            return "Length error: CVM List rules region must be a multiple of 2 bytes, got $ruleBytes"
        }
        val amountX = readUInt32(value, 0)
        val amountY = readUInt32(value, 4)
        return buildString {
            append("CVM List\n")
            append("  Amount X: ").append(amountX).append('\n')
            append("  Amount Y: ").append(amountY)
            val rules = ruleBytes / 2
            for (i in 0 until rules) {
                val off = MIN_HEADER + i * 2
                val rule = CvmRuleDecoder.decode(
                    value[off].toInt(),
                    value[off + 1].toInt(),
                    lookups,
                )
                append('\n').append("  Rule ").append(i + 1).append(": ")
                CvmRuleDecoder.render(this, rule)
            }
        }
    }

    private fun readUInt32(bytes: ByteArray, offset: Int): Long {
        var v = 0L
        for (i in 0 until 4) v = (v shl 8) or (bytes[offset + i].toLong() and 0xFF)
        return v
    }
}
