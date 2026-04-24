package cross.pda.crypto

/**
 * "Fast mode" MAC exposed by the original PDA (Mac Calculator Dialog 137,
 * mode = None). Every block of the (padded) message is XOR-folded into a
 * single block, and that single block is then encrypted once under the
 * selected cipher in ECB mode.
 *
 * This construction is weaker than CBC-MAC and trivially forgeable by
 * permuting blocks, but the original tool supports it for legacy
 * interoperability with terminal test scripts, so we retain it.
 *
 * Note: the Phase 3b commit (61ac31e) exposed this algorithm under the
 * name `XorMac`, which was misleading — the PDA's actual "Xor" mode
 * does no final encryption. That class has been renamed here, and the
 * pure-XOR form is exposed separately as [XorMac].
 */
object FastMac {

    fun compute(
        cipher: MacCipher,
        key: ByteArray,
        data: ByteArray,
        padding: MacPadding,
    ): ByteArray {
        val padded = MacPaddings.apply(data, cipher.blockSize, padding)
        val folded = xorFold(padded, cipher.blockSize)
        return encryptBlock(cipher, key, folded)
    }

    private fun xorFold(data: ByteArray, blockSize: Int): ByteArray {
        val out = ByteArray(blockSize)
        var offset = 0
        while (offset < data.size) {
            for (i in 0 until blockSize) {
                out[i] = (out[i].toInt() xor data[offset + i].toInt()).toByte()
            }
            offset += blockSize
        }
        return out
    }

    @Suppress("DEPRECATION")
    private fun encryptBlock(
        cipher: MacCipher,
        key: ByteArray,
        block: ByteArray,
    ): ByteArray = when (cipher) {
        MacCipher.DES -> Des.encrypt(key, block, CipherMode.ECB, Padding.NO_PADDING)
        MacCipher.TDES -> Tdes.encrypt(key, block, CipherMode.ECB, Padding.NO_PADDING)
        MacCipher.AES -> Aes.encrypt(key, block, CipherMode.ECB, Padding.NO_PADDING)
        MacCipher.SM4 -> Sm4.encrypt(key, block, CipherMode.ECB, Padding.NO_PADDING)
    }
}
