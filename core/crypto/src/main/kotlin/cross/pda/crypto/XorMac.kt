package cross.pda.crypto

/**
 * "Fast mode" XOR-MAC exposed by the original PDA: every block of the
 * (padded) message is XOR-folded into a single block, and that block is
 * encrypted under the selected cipher in ECB mode.
 *
 * This construction is weaker than CBC-MAC and trivially forgeable by
 * permuting blocks, but the original tool supports it for legacy
 * interoperability with terminal test scripts, so we retain it.
 */
object XorMac {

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
