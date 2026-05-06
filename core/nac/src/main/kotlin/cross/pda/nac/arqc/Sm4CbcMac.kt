package cross.pda.nac.arqc

import cross.pda.crypto.CipherMode
import cross.pda.crypto.Padding
import cross.pda.crypto.Sm4

/**
 * SM4-CBC-MAC over an arbitrary-length message → 8-byte tag.
 *
 * The V11 PDA's GM (国密) ARQC path computes the cryptogram as:
 *
 *   pad   = ISO/IEC 7816-4 by default (single 0x80 then zero-fill to
 *           the next 16-byte block; ANSI X9.23 also supported for
 *           interop with terminals that follow that convention).
 *   block = SM4-CBC, IV = 0, no padding (we handled it above).
 *   tag   = first 8 bytes of the LAST 16-byte ciphertext block.
 *
 * The same 16-byte key is used for every block — this is plain CBC-MAC,
 * NOT a retail/Algorithm-3 construction. Plain CBC-MAC is only secure
 * for fixed-length messages; the EMV CDOL1 stream we MAC has a fixed
 * shape per the V11 ARPC pre-image (`Cdol1Builder.buildArpcPreImage`)
 * so the security caveat doesn't bite at the protocol layer.
 *
 * Truncation policy: take **first 8 bytes** of the last block (NOT the
 * conventional MAC-from-tail). This matches `PdaAlgorithm.dll` reverse-
 * engineering at `reports/05 §2.5` — the 9F26 wire field is 8 bytes and
 * the V11 routine emits the leading half.
 */
object Sm4CbcMac {

    /** MAC tag length (bytes). */
    const val TAG_LEN: Int = 8

    /**
     * Compute the MAC tag.
     *
     * @throws IllegalArgumentException if [key] is not exactly 16 bytes.
     * @throws IllegalArgumentException if [padding] is [Padding.NO_PADDING]
     *     and [message] is not already a multiple of the block size.
     */
    fun mac(
        key: ByteArray,
        message: ByteArray,
        padding: Padding = Padding.ISO_7816_4,
    ): ByteArray {
        require(key.size == SM4_KEY_LEN) { "SM4 key must be $SM4_KEY_LEN bytes, got ${key.size}" }
        val padded = padding.pad(message, Sm4.BLOCK_SIZE)
        val iv = ByteArray(Sm4.BLOCK_SIZE)
        val ct = Sm4.encrypt(key, padded, CipherMode.CBC, Padding.NO_PADDING, iv)
        val lastBlock = ct.copyOfRange(ct.size - Sm4.BLOCK_SIZE, ct.size)
        return lastBlock.copyOf(TAG_LEN)
    }

    private const val SM4_KEY_LEN = 16
}
