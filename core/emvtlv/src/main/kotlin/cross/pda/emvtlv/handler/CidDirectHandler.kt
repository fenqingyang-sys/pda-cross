package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/** AC type selected by CID bits 8-7. */
enum class CryptogramType { AAC, TC, ARQC, RFU }

/**
 * Decoded CID (Cryptogram Information Data, tag 9F27). Single byte layout:
 * - bits 8-7: AC type
 * - bit 6: payment-system reserved
 * - bit 5: advice required
 * - bits 4-1: reason/advice code
 *
 * Public so tests / future direct handlers can reuse the structured form.
 */
data class Cid(
    val raw: Byte,
    val cryptogramType: CryptogramType,
    val paymentSystemBit: Boolean,
    val adviceRequired: Boolean,
    val reasonCode: Int,
    val reasonDescription: String,
)

/**
 * Direct handler for tag 9F27 (CID). Registered at spec=1.
 *
 * Mirrors the legacy `CidInterpreter` semantics so tests don't drift; the
 * only change is the surface shape — it now plugs into [DirectHandler] and
 * looks up reason-code labels from [InternalLookupDict] when available
 * (slug `cid_reason_advice_code`, sourced from the binary's lookup table
 * for codes 0..3). For codes outside that table we keep the legacy
 * "proprietary" wording rather than inventing new labels.
 */
object CidDirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 1

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: CID expects 1 byte, got ${value.size}"
        }
        val cid = decode(value, lookups)
        return buildString {
            append("CID\n")
            append("  Cryptogram type: ").append(cid.cryptogramType.name).append('\n')
            append("  Payment system bit: ").append(cid.paymentSystemBit).append('\n')
            append("  Advice required: ").append(cid.adviceRequired).append('\n')
            append("  Reason code: ").append(cid.reasonCode)
                .append(" (").append(cid.reasonDescription).append(")")
        }
    }

    /**
     * Pure decode — exposed for tests. Resolves the reason description
     * from [InternalLookupDict] first, then falls back to the EMV Book 3
     * Annex C7.1 "proprietary" wording for codes 4..15.
     */
    fun decode(value: ByteArray, lookups: InternalLookupDict): Cid {
        require(value.size == EXPECTED_LENGTH) {
            "CID expects 1 byte, got ${value.size}"
        }
        val b = value[0].toInt() and 0xFF
        val acBits = (b ushr 6) and 0x03
        val cryptogramType = when (acBits) {
            0b00 -> CryptogramType.AAC
            0b01 -> CryptogramType.TC
            0b10 -> CryptogramType.ARQC
            else -> CryptogramType.RFU
        }
        val paymentSystemBit = (b and 0x20) != 0
        val adviceRequired = (b and 0x08) != 0
        val reasonCode = b and 0x0F
        val reasonDescription = lookups.lookup("cid_reason_advice_code", reasonCode)
            ?: defaultReasonLabel(reasonCode)
        return Cid(
            raw = value[0],
            cryptogramType = cryptogramType,
            paymentSystemBit = paymentSystemBit,
            adviceRequired = adviceRequired,
            reasonCode = reasonCode,
            reasonDescription = reasonDescription,
        )
    }

    private fun defaultReasonLabel(code: Int): String = when (code) {
        0 -> "No information given"
        1 -> "Service not allowed"
        2 -> "PIN Try Limit exceeded"
        3 -> "Issuer authentication failed"
        else -> "Payment system proprietary code $code"
    }
}
