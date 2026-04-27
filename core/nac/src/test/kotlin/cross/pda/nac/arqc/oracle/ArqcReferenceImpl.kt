package cross.pda.nac.arqc.oracle

import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Independent reference implementation of Visa CVN10 (Method A) UDK
 * derivation, ARQC computation (X9.19 Retail MAC over the EMV Book 2
 * §8.1.1 CDOL1 byte stream) and ARPC generation (Method 1, EMV Book 2
 * §8.2.1).
 *
 * Used **only** in tests as a second oracle to cross-check the
 * production [cross.pda.nac.arqc] package. Two independent
 * implementations producing the same output gives the same confidence
 * as a published vector — see project handoff (§4.2 fourth slice α).
 *
 * Built on `javax.crypto.Cipher` ("DESede/ECB/NoPadding" + "DES/ECB/NoPadding")
 * and Kotlin stdlib so the dependency surface is intentionally disjoint
 * from the production code's `cross.pda.crypto.{Tdes, RetailMac}` helpers.
 *
 * No imports of `cross.pda.crypto.*` or `cross.pda.nac.arqc.*` are
 * permitted in this file (enforced by code review and by the test that
 * cross-checks the production implementations against this oracle).
 */
object ArqcReferenceImpl {

    private const val DES_BLOCK_SIZE = 8

    /**
     * Visa CVN10 / Method A UDK derivation.
     *
     *   Y      = last 16 ASCII digits of (PAN || PSN), left-padded with '0'
     *   Y_left = BCD-pack Y into 8 bytes (each byte holds 2 digits)
     *   UDK_L  = TDES_ECB(MDK_16B, Y_left)
     *   UDK_R  = TDES_ECB(MDK_16B, Y_left XOR 0xFFFFFFFFFFFFFFFF)
     *   UDK    = UDK_L || UDK_R          (16 bytes)
     *
     * @param mdk 16-byte Master Derivation Key (2-key TDES)
     * @param pan card PAN as decimal string
     * @param psn PAN Sequence Number as decimal string (left-padded to 2 digits)
     * @return 16-byte UDK (UDK_L || UDK_R)
     */
    fun deriveUdk(mdk: ByteArray, pan: String, psn: String): ByteArray {
        require(mdk.size == 16) { "MDK must be 16 bytes, got ${mdk.size}" }

        val psnPadded = psn.padStart(2, '0')
        val combined = pan + psnPadded
        val last16 = combined.takeLast(16).padStart(16, '0')
        require(last16.all { it in '0'..'9' }) {
            "PAN+PSN must be decimal digits, got '$combined'"
        }

        val yLeft = bcdPack(last16)
        val yRight = ByteArray(yLeft.size) { i -> (yLeft[i].toInt() xor 0xFF).toByte() }

        val udkLeft = tdesEcbEncrypt(mdk, yLeft)
        val udkRight = tdesEcbEncrypt(mdk, yRight)
        return udkLeft + udkRight
    }

    /**
     * EMV ARQC = X9.19 Retail MAC (ISO/IEC 9797-1 Algorithm 3) over
     * the CDOL1 byte stream, with ISO/IEC 9797-1 padding method 2
     * (single 0x80 byte then zero-fill to the next 8-byte boundary).
     *
     * For a 16-byte UDK = K1 || K2:
     *   CBC-MAC the padded data under single-DES with K1 (IV = 0).
     *   Take the last 8-byte block Yn.
     *   Final transform:  ARQC = E_K1(D_K2(Yn))
     *
     * @param udk 16-byte UDK (K1 || K2)
     * @param cdol1Bytes the byte-string fed to the MAC (per EMV §8.1.1
     *        the concatenation of CDOL1 tag values; padding is applied
     *        internally)
     * @return 8-byte ARQC
     */
    fun computeArqc(udk: ByteArray, cdol1Bytes: ByteArray): ByteArray {
        require(udk.size == 16) { "UDK must be 16 bytes, got ${udk.size}" }
        val k1 = udk.copyOfRange(0, DES_BLOCK_SIZE)
        val k2 = udk.copyOfRange(DES_BLOCK_SIZE, 2 * DES_BLOCK_SIZE)

        val padded = iso9797Method2Pad(cdol1Bytes, DES_BLOCK_SIZE)

        // Phase 1: CBC-MAC under single-DES K1 (IV = 0).
        var prev = ByteArray(DES_BLOCK_SIZE)
        var i = 0
        while (i < padded.size) {
            val block = ByteArray(DES_BLOCK_SIZE) { j -> (padded[i + j].toInt() xor prev[j].toInt()).toByte() }
            prev = singleDesEcbEncrypt(k1, block)
            i += DES_BLOCK_SIZE
        }
        val yn = prev

        // Phase 2: final transform E_K1(D_K2(Yn)).
        val decrypted = singleDesEcbDecrypt(k2, yn)
        return singleDesEcbEncrypt(k1, decrypted)
    }

    /**
     * EMV Issuer Authentication ARPC Method 1:
     *
     *   ARPC = TDES_ECB(UDK, ARQC XOR pad8(ARC))
     *
     * Where pad8(ARC) right-pads the raw ARC bytes to 8 with 0x00.
     *
     * @param udk 16-byte UDK
     * @param arqc 8-byte ARQC (the value of EMV tag 9F26)
     * @param arc 1..8 raw ARC bytes (typically 2 ASCII digits like "00", "59")
     * @return 8-byte ARPC (the value carried in EMV tag 91)
     */
    fun generateArpcMethod1(udk: ByteArray, arqc: ByteArray, arc: ByteArray): ByteArray {
        require(udk.size == 16) { "UDK must be 16 bytes, got ${udk.size}" }
        require(arqc.size == DES_BLOCK_SIZE) { "ARQC must be 8 bytes, got ${arqc.size}" }
        require(arc.size in 1..DES_BLOCK_SIZE) { "ARC must be 1..8 bytes, got ${arc.size}" }

        val padded = ByteArray(DES_BLOCK_SIZE)
        arc.copyInto(padded, 0)
        val xored = ByteArray(DES_BLOCK_SIZE) { i -> (arqc[i].toInt() xor padded[i].toInt()).toByte() }
        return tdesEcbEncrypt(udk, xored)
    }

    // ---------- private helpers ----------

    /** ISO/IEC 9797-1 padding method 2: append 0x80, then 0x00s to the next block boundary. */
    private fun iso9797Method2Pad(data: ByteArray, blockSize: Int): ByteArray {
        val padLen = blockSize - (data.size % blockSize)
        // padLen ∈ [1..blockSize]; always at least one byte (the 0x80).
        val out = ByteArray(data.size + padLen)
        data.copyInto(out, 0)
        out[data.size] = 0x80.toByte()
        // remaining bytes are 0x00 by ByteArray default
        return out
    }

    private fun bcdPack(digits: String): ByteArray {
        require(digits.length % 2 == 0) { "bcdPack expects even length, got ${digits.length}" }
        return ByteArray(digits.length / 2) { i ->
            val hi = digits[2 * i].digitToInt()
            val lo = digits[2 * i + 1].digitToInt()
            ((hi shl 4) or lo).toByte()
        }
    }

    /** TDES_ECB encrypt one block (or many, with NoPadding). 16-byte key is expanded to K1||K2||K1. */
    private fun tdesEcbEncrypt(key: ByteArray, data: ByteArray): ByteArray {
        val expanded = if (key.size == 24) key else key + key.copyOfRange(0, 8)
        val cipher = Cipher.getInstance("DESede/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(expanded, "DESede"))
        return cipher.doFinal(data)
    }

    /** Single-DES ECB encrypt. */
    private fun singleDesEcbEncrypt(key8: ByteArray, data: ByteArray): ByteArray {
        require(key8.size == DES_BLOCK_SIZE) { "DES key must be 8 bytes, got ${key8.size}" }
        val cipher = Cipher.getInstance("DES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key8, "DES"))
        return cipher.doFinal(data)
    }

    /** Single-DES ECB decrypt. */
    private fun singleDesEcbDecrypt(key8: ByteArray, data: ByteArray): ByteArray {
        require(key8.size == DES_BLOCK_SIZE) { "DES key must be 8 bytes, got ${key8.size}" }
        val cipher = Cipher.getInstance("DES/ECB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key8, "DES"))
        return cipher.doFinal(data)
    }
}
