package cross.pda.nac.arqc

import cross.pda.crypto.CipherMode
import cross.pda.crypto.Padding
import cross.pda.crypto.Sm3
import cross.pda.crypto.Tdes

/**
 * Selector for the [SkAcDeriver] back-end:
 *
 *  - [Des] follows EMV CCD 4.4 §A1.3 "Common Session Key" derivation —
 *    `SK_left = 3DES(IMK, F1)`, `SK_right = 3DES(IMK, F2)` where F1/F2
 *    are 8-byte derivation blocks built from the ATC.
 *  - [Sm3] is the V11.1 GM extension used when the card's CSU first
 *    nibble is `4`; SK_AC is the first 16 bytes of
 *    `SM3(IMK_AC || PAN_BCD || PSN || ATC || extra)`. See
 *    `reports/05_pda_algorithm_dll_reverse.md §2.5` (`r12b == 4` branch
 *    of `PdaAlgorithm_GenerateARPC`).
 */
sealed interface SkAcMode {
    data object Des : SkAcMode
    data object Sm3 : SkAcMode
}

/**
 * Derives the per-transaction Application Cryptogram session key
 * (SK_AC) from the per-card master key (IMK_AC, sometimes called UDK).
 *
 * Both back-ends emit a 16-byte key suitable for downstream cryptogram
 * generation (3DES for [SkAcMode.Des], SM4 for [SkAcMode.Sm3]).
 *
 * The DES path mirrors the EMV CCD 4.4 §A1.3 Common Session Key spec
 * (sometimes called the "EMV2000 derivation"):
 *
 * ```
 * F1 = ATC_high || ATC_low || F0 || 00*5
 * F2 = ATC_high || ATC_low || F0 || 00*5  with byte 2 inverted
 *      (the V11 DLL uses the simplified two-block form documented in
 *      `reports/05 §2.5` Step 3 — an ATC-keyed pair of 3DES encrypts.)
 * SK_AC = 3DES(IMK, F1) || 3DES(IMK, F2)
 * ```
 *
 * The SM3 path collapses the same logical inputs into a single hash:
 *
 * ```
 * SK_AC = SM3(IMK_AC || PAN_BCD || PSN || ATC_BE || extra)[0..15]
 * ```
 *
 * `extra` carries any additional EMV TLV bytes V11 splices in (typically
 * the 14-slot pre-image — `9F02 9F03 9F1A 95 5F2A 9A 9C 9F37 82 9F36
 * 9F10 9F26 9F27 5A 5F34`). When unspecified the call still produces a
 * stable key — useful for unit tests and for MAC paths that don't carry
 * card data.
 */
object SkAcDeriver {

    private const val IMK_LEN = 16
    private const val SK_AC_LEN = 16
    private const val DES_BLOCK = 8
    /** ATC byte position inside the EMV2000 CCD F1/F2 derivation block. */
    private const val ATC_HIGH_OFFSET = 0
    private const val ATC_LOW_OFFSET = 1
    /** Diversifier nibble that flips F1 → F2 in the EMV CCD spec. */
    private const val EMV_F1_DIVERSIFIER: Byte = 0xF0.toByte()
    private const val EMV_F2_DIVERSIFIER: Byte = 0x0F.toByte()

    fun derive(
        mode: SkAcMode,
        imkAc: ByteArray,
        pan: String,
        psn: Int,
        atc: Int,
        extra: ByteArray = ByteArray(0),
    ): ByteArray {
        require(imkAc.size == IMK_LEN) { "IMK_AC must be 16 bytes, got ${imkAc.size}" }
        return when (mode) {
            SkAcMode.Des -> deriveDes(imkAc, atc)
            SkAcMode.Sm3 -> deriveSm3(imkAc, pan, psn, atc, extra)
        }
    }

    private fun deriveDes(imkAc: ByteArray, atc: Int): ByteArray {
        val atcHigh = ((atc ushr 8) and 0xFF).toByte()
        val atcLow = (atc and 0xFF).toByte()

        val f1 = ByteArray(DES_BLOCK).also {
            it[ATC_HIGH_OFFSET] = atcHigh
            it[ATC_LOW_OFFSET] = atcLow
            it[2] = EMV_F1_DIVERSIFIER
        }
        val f2 = ByteArray(DES_BLOCK).also {
            it[ATC_HIGH_OFFSET] = atcHigh
            it[ATC_LOW_OFFSET] = atcLow
            it[2] = EMV_F2_DIVERSIFIER
        }

        val left = Tdes.encrypt(imkAc, f1, CipherMode.ECB, Padding.NO_PADDING)
        val right = Tdes.encrypt(imkAc, f2, CipherMode.ECB, Padding.NO_PADDING)
        return left + right
    }

    private fun deriveSm3(
        imkAc: ByteArray,
        pan: String,
        psn: Int,
        atc: Int,
        extra: ByteArray,
    ): ByteArray {
        require(pan.all { it in '0'..'9' }) { "PAN must be decimal digits, got '$pan'" }

        val panBcd = bcdPack(pan)
        val psnByte = byteArrayOf((psn and 0xFF).toByte())
        val atcBytes = byteArrayOf(((atc ushr 8) and 0xFF).toByte(), (atc and 0xFF).toByte())

        val preimage = imkAc + panBcd + psnByte + atcBytes + extra
        return Sm3.hash(preimage).copyOf(SK_AC_LEN)
    }

    private fun bcdPack(digits: String): ByteArray {
        // Left-pad with '0' to even length so each pair packs into one byte.
        val padded = if (digits.length % 2 == 0) digits else "0$digits"
        return ByteArray(padded.length / 2) { i ->
            val hi = padded[2 * i].digitToInt()
            val lo = padded[2 * i + 1].digitToInt()
            ((hi shl 4) or lo).toByte()
        }
    }
}
