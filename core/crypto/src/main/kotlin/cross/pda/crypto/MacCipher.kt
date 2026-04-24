package cross.pda.crypto

/**
 * Block cipher choice for the MAC family.
 *
 * Each entry carries its block size; key-size contracts stay with the
 * per-algorithm `object`s ([Des], [Tdes], [Aes], [Sm4]) that the MAC
 * implementations delegate to for the actual encryption step.
 */
enum class MacCipher(val blockSize: Int) {
    DES(8),
    TDES(8),
    AES(16),
    SM4(16),
}
