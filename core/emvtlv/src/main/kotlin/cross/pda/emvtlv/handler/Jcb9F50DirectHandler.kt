package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag 9F50 (JCB Cardholder Verification Status). Registered
 * at spec=16.
 *
 * Single-byte encoding (mirrors PDA's `0x4184e0`):
 * - bit 8: RFU
 * - bits 7-5: high-nibble lookup `jcb_cv_status_high_nibble`
 * - bits 4-1: low-nibble lookup `jcb_cv_status_low_nibble`
 *
 * Although bits 7-5 only span 3 bits, the legacy implementation indexes the
 * high-nibble table with the **full** high nibble (`(b >> 4) & 0x0F`), which
 * is what we replicate here.
 */
object Jcb9F50DirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 1
    private const val HIGH_SLUG = "jcb_cv_status_high_nibble"
    private const val LOW_SLUG = "jcb_cv_status_low_nibble"

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: JCB Cardholder Verification Status expects 1 byte, got ${value.size}"
        }
        val b = value[0].toInt() and 0xFF
        val highNibble = (b ushr 4) and 0x0F
        val lowNibble = b and 0x0F
        val highText = lookups.lookup(HIGH_SLUG, highNibble) ?: "<lookup '$HIGH_SLUG' missing>"
        val lowText = lookups.lookup(LOW_SLUG, lowNibble) ?: "<lookup '$LOW_SLUG' missing>"
        return buildString {
            append("JCB Cardholder Verification Status\n")
            append("  High nibble (bits 7-5): ").append(highNibble).append(" (").append(highText).append(")\n")
            append("  Low nibble (bits 4-1): ").append(lowNibble).append(" (").append(lowText).append(')')
        }
    }
}
