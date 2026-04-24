package cross.pda.crypto

/**
 * ANSI X9.19 Retail MAC — ISO/IEC 9797-1 Algorithm 3 with DES as the
 * underlying block cipher.
 *
 * The 16-byte key is split into K1 (bytes 0..7) and K2 (bytes 8..15).
 * The MAC is computed in two phases:
 *   1. CBC-MAC the (padded) message under single-DES with K1 and a zero
 *      IV, producing an 8-byte intermediate Yn.
 *   2. Apply the final "decrypt-encrypt" transform E_K1(D_K2(Yn)).
 *
 * Output is always 8 bytes; truncation is left to the caller.
 *
 * The related ANSI X9.52 "3-key TDES MAC" construction is out of scope
 * for this module — use [CbcMac] with [MacCipher.TDES] if a 3-key TDES
 * CBC-MAC is needed.
 */
object RetailMac {

    private const val BLOCK_SIZE = 8

    fun compute(
        key: ByteArray,
        data: ByteArray,
        padding: MacPadding,
    ): ByteArray {
        require(key.size == 16) {
            "X9.19 Retail MAC key must be 16 bytes (K1||K2), got ${key.size}"
        }
        val k1 = key.copyOfRange(0, BLOCK_SIZE)
        val k2 = key.copyOfRange(BLOCK_SIZE, 2 * BLOCK_SIZE)
        val padded = MacPaddings.apply(data, BLOCK_SIZE, padding)

        // Phase 1: CBC-MAC the message under single-DES with K1.
        @Suppress("DEPRECATION")
        val cbcOut = Des.encrypt(
            k1,
            padded,
            CipherMode.CBC,
            Padding.NO_PADDING,
            ByteArray(BLOCK_SIZE),
        )
        val yn = cbcOut.copyOfRange(cbcOut.size - BLOCK_SIZE, cbcOut.size)

        // Phase 2: final transform E_K1(D_K2(Yn)).
        @Suppress("DEPRECATION")
        val decrypted = Des.decrypt(k2, yn, CipherMode.ECB, Padding.NO_PADDING)
        @Suppress("DEPRECATION")
        return Des.encrypt(k1, decrypted, CipherMode.ECB, Padding.NO_PADDING)
    }
}
