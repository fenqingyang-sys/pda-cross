package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tags DF811E and DF812C (Mag-stripe CVM Capability —
 * CVM Required / CVM Not Required variants). Registered at spec=4 for both.
 *
 * Single-byte encoding (mirrors PDA's `0x417c50`):
 * - bits 8-5 (high nibble): CVM capability, lookup `cvm_capability`
 * - bits 4-1 (low nibble): RFU (only rendered when set)
 */
object MagStripeCvmCapabilityDirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 1
    private const val SLUG = "cvm_capability"
    private const val LOW_NIBBLE_MASK = 0x0F

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: Mag-stripe CVM Capability expects 1 byte, got ${value.size}"
        }
        val b = value[0].toInt() and 0xFF
        val high = (b ushr 4) and 0x0F
        val low = b and LOW_NIBBLE_MASK
        val text = lookups.lookup(SLUG, high) ?: "<lookup '$SLUG' missing>"
        return buildString {
            append("Mag-stripe CVM Capability\n")
            append("  High nibble (bits 8-5): ").append(high).append(" (").append(text).append(')')
            if (low != 0) {
                append('\n').append("  Low nibble RFU set: 0x").append("%X".format(low))
            }
        }
    }
}
