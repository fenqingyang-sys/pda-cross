package cross.pda.crypto

/**
 * Block-cipher padding schemes.
 *
 * [PKCS7] always appends 1..blockSize bytes so ciphertext length is a multiple
 * of the block size; it is mapped to the JCA token `PKCS5Padding`, which is
 * byte-identical to PKCS#7 for any block size supported by JCA.
 *
 * [NO_PADDING] forwards plaintext verbatim and requires the caller to pre-pad
 * to a block-size multiple; inputs that are not aligned are rejected.
 */
enum class Padding {
    PKCS7,
    NO_PADDING,
}
