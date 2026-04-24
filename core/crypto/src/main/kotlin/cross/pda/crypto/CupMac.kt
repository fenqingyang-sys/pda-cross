package cross.pda.crypto

import cross.pda.codec.Hex

/**
 * UnionPay/PBOC "CUP" MAC pipeline exposed by the original PDA
 * (Mac Calculator Dialog 137, mode = CUP; also reachable from the
 * NAC BitData "Gen Mac" flow). Recovered from `0x42a8f0` and friends
 * in `reports/07_mac_algorithm_deep_reverse.md`.
 *
 * Pipeline for a message `data`, initial vector `iv`, block cipher
 * `cipher` with block size `B`:
 *
 *   state   = iv XOR (data split into B-byte blocks, each XOR-folded)
 *   ascHex  = ASCII_UPPER_HEX(state)           // length 2*B
 *   left    = ascHex[0..B)                     // B ASCII bytes
 *   right   = ascHex[B..2*B)                   // B ASCII bytes
 *   x       = ENC(cipher, key, left)
 *   x       = x XOR right
 *   mac     = ENC(cipher, key, x)
 *
 *   if bcd2Asc:
 *       return ASCII_UPPER_HEX(mac[0..B/2))    // B ASCII bytes
 *   else:
 *       return mac
 *
 * The Bcd2Asc branch is how the original tool exposes a short,
 * human-readable MAC form on its UI; the pre-hex raw block is what
 * goes on the wire in a NAC ISO 8583 packet.
 */
object CupMac {

    fun compute(
        cipher: MacCipher,
        key: ByteArray,
        data: ByteArray,
        padding: MacPadding,
        iv: ByteArray? = null,
        bcd2Asc: Boolean = false,
    ): ByteArray {
        val blockSize = cipher.blockSize
        val effectiveIv = iv ?: ByteArray(blockSize)
        require(effectiveIv.size == blockSize) {
            "IV must be $blockSize bytes, got ${effectiveIv.size}"
        }

        // Step 1: XOR-fold every block of the (padded) message into state.
        val padded = MacPaddings.apply(data, blockSize, padding)
        val state = effectiveIv.copyOf()
        var offset = 0
        while (offset < padded.size) {
            for (i in 0 until blockSize) {
                state[i] = (state[i].toInt() xor padded[offset + i].toInt()).toByte()
            }
            offset += blockSize
        }

        // Steps 2–3: ASCII-hex the folded state, split into left/right halves.
        val asciiHex = Hex.encode(state, uppercase = true).toByteArray(Charsets.US_ASCII)
        val left = asciiHex.copyOfRange(0, blockSize)
        val right = asciiHex.copyOfRange(blockSize, 2 * blockSize)

        // Steps 4–6: double encrypt with an XOR of the right half in between.
        val encLeft = encryptBlock(cipher, key, left)
        val xored = ByteArray(blockSize) { i ->
            (encLeft[i].toInt() xor right[i].toInt()).toByte()
        }
        val mac = encryptBlock(cipher, key, xored)

        // Step 7: optional Bcd2Asc post-processing.
        return if (bcd2Asc) {
            val half = mac.copyOfRange(0, blockSize / 2)
            Hex.encode(half, uppercase = true).toByteArray(Charsets.US_ASCII)
        } else {
            mac
        }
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
