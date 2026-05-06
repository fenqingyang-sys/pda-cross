package cross.pda.crypto

import org.bouncycastle.crypto.digests.SM3Digest

/**
 * SM3 cryptographic hash (GM/T 0004-2012, GB/T 32905-2016).
 *
 * SM3 produces a 256-bit (32-byte) digest and is the Chinese national
 * standard companion to SM2/SM4. This object exposes a focused, one-shot
 * API for byte arrays — the primary downstream consumer is the V11 GM
 * ARPC chain (`CSU = 4` path) where SK_AC is derived as
 * `SM3(IMK_AC || PAN || PSN || ATC || ...)[0..15]`.
 *
 * Backed directly by BouncyCastle's lightweight [SM3Digest] (the same
 * implementation used by `core/codec/Hash.sm3`). Each call constructs a
 * fresh digest instance, so the API is safe for concurrent callers.
 *
 * For dropdown-style runtime algorithm selection see
 * [cross.pda.codec.Hash]; prefer this object at static call sites where
 * SM3 is fixed.
 */
object Sm3 {

    /** SM3 digest output length in bytes (256 bits / 8 = 32). */
    const val DIGEST_SIZE: Int = 32

    /**
     * Computes the SM3 hash of [input] and returns the 32-byte digest.
     */
    fun hash(input: ByteArray): ByteArray {
        val digest = SM3Digest()
        digest.update(input, 0, input.size)
        val out = ByteArray(DIGEST_SIZE)
        digest.doFinal(out, 0)
        return out
    }
}
