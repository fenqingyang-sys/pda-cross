package cross.pda.crypto

/**
 * Padding schemes available to the MAC family.
 *
 * [NONE] requires the input to already be a multiple of the block size.
 * [ISO9797_METHOD_1] appends zero bytes to the next block boundary, or
 * returns the input unchanged when it is already aligned.
 * [ISO9797_METHOD_2] always appends `0x80` followed by zeros to the next
 * block boundary — even if the input is already aligned, one full block
 * of padding is added. This is the only unambiguous scheme of the three.
 */
enum class MacPadding {
    NONE,
    ISO9797_METHOD_1,
    ISO9797_METHOD_2,
}
