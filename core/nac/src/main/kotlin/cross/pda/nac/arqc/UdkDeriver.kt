package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.crypto.CipherMode
import cross.pda.crypto.Padding
import cross.pda.crypto.Tdes

/**
 * Derives a per-card UDK from a Master Derivation Key (MDK), per the
 * EMV Common Personalisation Method (Visa CVN 10 / Method A).
 *
 *   1. Build X = last 16 digits of (PAN || PSN), left-padded with '0'.
 *   2. UDK_left  = 3DES_ECB(MDK, BCD(X))            -- 8 bytes
 *      UDK_right = 3DES_ECB(MDK, BCD(X) XOR FF..FF) -- 8 bytes
 *   3. UDK = UDK_left || UDK_right                  -- 16 bytes (2-key 3DES)
 *
 * The PDA reverse report (reports/06 §1.3) does not pin a specific CVN;
 * Visa CVN 10 is the default because (a) it is the most common Visa
 * personalisation profile, and (b) ADVT test cards in `t_ackey` (BMI
 * dump) are Visa BINs.
 */
object UdkDeriver {

    fun derive(mdkHex: String, pan: String, psn: String, method: CvnMethod = CvnMethod.VISA_CVN10): ByteArray {
        require(method == CvnMethod.VISA_CVN10) { "Only VISA_CVN10 supported in this slice" }
        val mdk = Hex.decode(mdkHex)
        require(mdk.size == 16) { "MDK must be 16 bytes (32 hex), got ${mdk.size}" }

        val combined = pan + psn.padStart(2, '0')      // PSN 不足左补 0 凑 2
        val last16 = combined.takeLast(16).padStart(16, '0')
        require(last16.all { it in '0'..'9' }) { "PAN+PSN must be digits, got '$combined'" }

        val xBytes = bcdPack(last16)                   // 8 bytes
        val xInverted = xBytes.map { (it.toInt().inv() and 0xFF).toByte() }.toByteArray()

        val left = Tdes.encrypt(mdk, xBytes, CipherMode.ECB, Padding.NO_PADDING)
        val right = Tdes.encrypt(mdk, xInverted, CipherMode.ECB, Padding.NO_PADDING)
        return left + right
    }

    private fun bcdPack(digits: String): ByteArray {
        require(digits.length % 2 == 0) { "internal: bcdPack expects even length" }
        return ByteArray(digits.length / 2) { i ->
            val hi = digits[2 * i].digitToInt()
            val lo = digits[2 * i + 1].digitToInt()
            ((hi shl 4) or lo).toByte()
        }
    }
}
