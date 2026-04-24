package cross.pda.crypto

/**
 * CBC-MAC following ISO/IEC 9797-1 Algorithm 1: encrypt the (padded)
 * message in CBC mode and return the last ciphertext block.
 *
 * The IV defaults to a zero block — the standard form of CBC-MAC. Passing
 * a non-zero IV is accepted for tooling scenarios (e.g. reproducing a
 * captured trace) but breaks the MAC's security properties and should be
 * avoided in production.
 *
 * Note: plain CBC-MAC is only unforgeable for fixed-length messages.
 * Variable-length callers should use an ISO/IEC 9797-1 Algorithm 3
 * construction such as the [RetailMac] in this package.
 */
object CbcMac {

    fun compute(
        cipher: MacCipher,
        key: ByteArray,
        data: ByteArray,
        padding: MacPadding,
        iv: ByteArray? = null,
    ): ByteArray {
        val effectiveIv = iv ?: ByteArray(cipher.blockSize)
        require(effectiveIv.size == cipher.blockSize) {
            "IV must be ${cipher.blockSize} bytes, got ${effectiveIv.size}"
        }
        val padded = MacPaddings.apply(data, cipher.blockSize, padding)
        val ciphertext = encryptCbc(cipher, key, padded, effectiveIv)
        return ciphertext.copyOfRange(ciphertext.size - cipher.blockSize, ciphertext.size)
    }

    @Suppress("DEPRECATION")
    private fun encryptCbc(
        cipher: MacCipher,
        key: ByteArray,
        data: ByteArray,
        iv: ByteArray,
    ): ByteArray = when (cipher) {
        MacCipher.DES -> Des.encrypt(key, data, CipherMode.CBC, Padding.NO_PADDING, iv)
        MacCipher.TDES -> Tdes.encrypt(key, data, CipherMode.CBC, Padding.NO_PADDING, iv)
        MacCipher.AES -> Aes.encrypt(key, data, CipherMode.CBC, Padding.NO_PADDING, iv)
        MacCipher.SM4 -> Sm4.encrypt(key, data, CipherMode.CBC, Padding.NO_PADDING, iv)
    }
}
