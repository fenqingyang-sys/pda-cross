package cross.pda.emvtlv.interpreter

/** AC type selected by CID bits 8-7. */
enum class CryptogramType { AAC, TC, ARQC, RFU }

/**
 * Decoded CID (Cryptogram Information Data, tag 9F27). Single byte layout:
 * - bits 8-7: AC type
 * - bit 6: payment-system reserved
 * - bit 5: advice required
 * - bits 4-1: reason/advice code
 */
data class Cid(
    val raw: Byte,
    val cryptogramType: CryptogramType,
    val paymentSystemBit: Boolean,
    val adviceRequired: Boolean,
    val reasonCode: Int,
    val reasonDescription: String,
)

object CidInterpreter {

    private const val TAG = "CID"
    private const val EXPECTED_LENGTH = 1

    /**
     * EMV-defined reason-code descriptions. Values outside 0..3 are
     * payment-system proprietary per Book 3 Annex C7.1 — we surface a single
     * generic description to avoid inventing labels for proprietary codes.
     */
    private fun describeReason(code: Int): String = when (code) {
        0 -> "No information given"
        1 -> "Service not allowed"
        2 -> "PIN Try Limit exceeded"
        3 -> "Issuer authentication failed"
        else -> "Payment system proprietary code $code"
    }

    fun decode(value: ByteArray): Cid {
        if (value.size != EXPECTED_LENGTH) {
            throw InterpretException.WrongLength(
                tag = TAG,
                expected = EXPECTED_LENGTH..EXPECTED_LENGTH,
                actual = value.size,
            )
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
        return Cid(
            raw = value[0],
            cryptogramType = cryptogramType,
            paymentSystemBit = paymentSystemBit,
            adviceRequired = adviceRequired,
            reasonCode = reasonCode,
            reasonDescription = describeReason(reasonCode),
        )
    }
}
