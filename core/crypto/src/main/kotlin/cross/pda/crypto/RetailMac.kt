package cross.pda.crypto

/**
 * ANSI X9.19 Retail MAC — ISO/IEC 9797-1 Algorithm 3 with DES as the
 * underlying block cipher. Implements every key-length variant the
 * original PDA (Mac Calculator Dialog 137) exposes:
 *
 *   - 8-byte key  → single-DES X9.19.  Final transform is E_K1(Yn),
 *                   which is simply the last CBC-MAC block.
 *   - 16-byte key → 2-key 3DES X9.19.  Final transform is
 *                   E_K1(D_K2(Yn)).
 *   - 24-byte key → 3-key 3DES X9.52.  Final transform is
 *                   E_K3(D_K2(Yn)). Selected by ticking the PDA's
 *                   "X9.52" checkbox, which is purely a 3DES key-length
 *                   switch and not a separate MAC mode.
 *
 * The [iccMacPadding] flag corresponds to the PDA's "ICC Mac" checkbox:
 * a single `0x80` byte is appended to the input before the normal
 * padding step runs. With [MacPadding.ISO9797_METHOD_1] that exactly
 * reproduces ISO/IEC 9797-1 padding method 2 (bit padding); with other
 * padding modes the effect stacks.
 */
object RetailMac {

    private const val BLOCK_SIZE = 8
    private val VALID_KEY_SIZES = intArrayOf(8, 16, 24)

    fun compute(
        key: ByteArray,
        data: ByteArray,
        padding: MacPadding,
        iv: ByteArray? = null,
        iccMacPadding: Boolean = false,
    ): ByteArray {
        require(key.size in VALID_KEY_SIZES) {
            "Retail MAC key must be 8 (DES), 16 (2-key 3DES) or 24 bytes (3-key 3DES / X9.52), got ${key.size}"
        }
        val effectiveIv = iv ?: ByteArray(BLOCK_SIZE)
        require(effectiveIv.size == BLOCK_SIZE) {
            "IV must be $BLOCK_SIZE bytes, got ${effectiveIv.size}"
        }

        val k1 = key.copyOfRange(0, BLOCK_SIZE)
        val effectiveData = if (iccMacPadding) data + 0x80.toByte() else data
        val padded = MacPaddings.apply(effectiveData, BLOCK_SIZE, padding)

        // Phase 1: CBC-MAC the (padded) message under single-DES with K1.
        @Suppress("DEPRECATION")
        val cbcOut = Des.encrypt(
            k1,
            padded,
            CipherMode.CBC,
            Padding.NO_PADDING,
            effectiveIv,
        )
        val yn = cbcOut.copyOfRange(cbcOut.size - BLOCK_SIZE, cbcOut.size)

        // Phase 2: final transform. Key size drives which keying option
        // of ISO/IEC 9797-1 Algorithm 3 applies.
        return when (key.size) {
            8 -> yn
            16 -> {
                val k2 = key.copyOfRange(BLOCK_SIZE, 2 * BLOCK_SIZE)
                @Suppress("DEPRECATION")
                val decrypted = Des.decrypt(k2, yn, CipherMode.ECB, Padding.NO_PADDING)
                @Suppress("DEPRECATION")
                Des.encrypt(k1, decrypted, CipherMode.ECB, Padding.NO_PADDING)
            }
            24 -> {
                val k2 = key.copyOfRange(BLOCK_SIZE, 2 * BLOCK_SIZE)
                val k3 = key.copyOfRange(2 * BLOCK_SIZE, 3 * BLOCK_SIZE)
                @Suppress("DEPRECATION")
                val decrypted = Des.decrypt(k2, yn, CipherMode.ECB, Padding.NO_PADDING)
                @Suppress("DEPRECATION")
                Des.encrypt(k3, decrypted, CipherMode.ECB, Padding.NO_PADDING)
            }
            else -> error("unreachable")
        }
    }
}
