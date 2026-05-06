package cross.pda.crypto

/**
 * Block-cipher padding schemes.
 *
 * Two responsibilities live here:
 *
 *  1. Each entry maps to a JCA transformation token (via the internal
 *     `Padding.jcaName` extension in [BlockCipherEngine]) when used by
 *     the symmetric cipher facades ([Aes], [Des], [Tdes], [Sm4]).
 *
 *  2. Each entry exposes pure-Kotlin [pad] / [unpad] helpers driven
 *     directly off the byte layout — useful for ad-hoc framing where
 *     the caller wants the padded buffer without going through JCA, or
 *     where JCA does not support the scheme at all (ANSI X9.23).
 *
 * Padding semantics:
 *
 *  - [PKCS7]      Always appends 1..blockSize bytes; every byte equals
 *                 the padding length. Mapped to JCA `PKCS5Padding`.
 *  - [NO_PADDING] Forwards plaintext verbatim and requires the caller to
 *                 pre-align to a block-size multiple.
 *  - [ANSI_X923]  Always appends 1..blockSize bytes: (N-1) zeros + a
 *                 single byte equal to N. JCA does not support this so
 *                 [pad] / [unpad] are the only API surface.
 *  - [ISO_7816_4] Always appends 1..blockSize bytes: a single `0x80`
 *                 followed by zeros. Identical byte layout to ISO/IEC
 *                 9797-1 Method 2; the [MacPadding] enum exposes the
 *                 same scheme for the MAC family.
 */
enum class Padding {
    PKCS7,
    NO_PADDING,
    ANSI_X923,
    ISO_7816_4;

    /**
     * Returns a freshly-allocated, padded copy of [data]. The result
     * length is always a multiple of [blockSize].
     *
     * Throws [IllegalArgumentException] when [blockSize] is outside
     * `1..255` (the byte-length encoding of ANSI X9.23 caps at 255) or
     * when [NO_PADDING] is used with an unaligned input.
     */
    fun pad(data: ByteArray, blockSize: Int): ByteArray {
        requireValidBlockSize(blockSize)
        return when (this) {
            NO_PADDING -> {
                require(data.size % blockSize == 0) {
                    "NO_PADDING requires data to be a multiple of $blockSize bytes, got ${data.size}"
                }
                data.copyOf()
            }
            PKCS7 -> {
                val padLen = blockSize - (data.size % blockSize)
                ByteArray(data.size + padLen).also { buf ->
                    data.copyInto(buf)
                    for (i in data.size until buf.size) buf[i] = padLen.toByte()
                }
            }
            ANSI_X923 -> {
                val padLen = blockSize - (data.size % blockSize)
                ByteArray(data.size + padLen).also { buf ->
                    data.copyInto(buf)
                    // Bytes between data.size and buf.size-1 are already 0
                    // from ByteArray's default init; only the trailing length
                    // byte needs to be written.
                    buf[buf.size - 1] = padLen.toByte()
                }
            }
            ISO_7816_4 -> {
                val padLen = blockSize - (data.size % blockSize)
                ByteArray(data.size + padLen).also { buf ->
                    data.copyInto(buf)
                    buf[data.size] = 0x80.toByte()
                    // Trailing bytes already zero.
                }
            }
        }
    }

    /**
     * Returns a freshly-allocated copy of [padded] with the padding
     * stripped. The input length must be a non-zero multiple of
     * [blockSize]; otherwise (and for any malformed padding byte
     * sequence) [IllegalArgumentException] is thrown.
     *
     * For [NO_PADDING] this is a defensive copy — there is nothing to
     * remove.
     */
    fun unpad(padded: ByteArray, blockSize: Int): ByteArray {
        requireValidBlockSize(blockSize)
        if (this != NO_PADDING) {
            require(padded.isNotEmpty()) { "unpad input must not be empty" }
        }
        require(padded.size % blockSize == 0) {
            "unpad input must be a multiple of $blockSize bytes, got ${padded.size}"
        }
        return when (this) {
            NO_PADDING -> padded.copyOf()
            PKCS7 -> {
                val padLen = padded.last().toInt() and 0xFF
                require(padLen in 1..blockSize) {
                    "PKCS7: invalid padding length $padLen for blockSize $blockSize"
                }
                // All padding bytes must equal padLen.
                for (i in padded.size - padLen until padded.size) {
                    require((padded[i].toInt() and 0xFF) == padLen) {
                        "PKCS7: malformed padding at offset $i"
                    }
                }
                padded.copyOfRange(0, padded.size - padLen)
            }
            ANSI_X923 -> {
                val padLen = padded.last().toInt() and 0xFF
                require(padLen in 1..blockSize) {
                    "ANSI X9.23: invalid padding length $padLen for blockSize $blockSize"
                }
                // All padding bytes except the last must be 0x00.
                for (i in padded.size - padLen until padded.size - 1) {
                    require(padded[i] == 0.toByte()) {
                        "ANSI X9.23: non-zero filler byte at offset $i"
                    }
                }
                padded.copyOfRange(0, padded.size - padLen)
            }
            ISO_7816_4 -> {
                // Walk back from the tail; first non-zero byte must be 0x80.
                var idx = padded.size - 1
                while (idx >= 0 && padded[idx] == 0.toByte()) idx--
                require(idx >= 0 && padded[idx] == 0x80.toByte()) {
                    "ISO 7816-4: missing 0x80 marker"
                }
                val padLen = padded.size - idx
                require(padLen in 1..blockSize) {
                    "ISO 7816-4: padding length $padLen out of range for blockSize $blockSize"
                }
                padded.copyOfRange(0, idx)
            }
        }
    }

    private fun requireValidBlockSize(blockSize: Int) {
        require(blockSize in 1..255) {
            "blockSize must be in 1..255, got $blockSize"
        }
    }
}
