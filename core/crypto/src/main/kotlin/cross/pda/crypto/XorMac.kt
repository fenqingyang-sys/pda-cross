package cross.pda.crypto

/**
 * Pure-XOR MAC exposed by the original PDA (Mac Calculator Dialog 137,
 * mode = Xor). XOR-folds every block of the (padded) message into a
 * single block of `blockSize` bytes and returns it verbatim — no final
 * encryption, no key.
 *
 * This is not a real MAC (any caller who knows the algorithm can forge
 * collisions by permuting or reordering blocks) but the original tool
 * uses it for checksumming and basic interop, so we retain it. Do not
 * rely on it for message authentication.
 */
object XorMac {

    fun compute(
        data: ByteArray,
        blockSize: Int,
        padding: MacPadding,
        iv: ByteArray? = null,
    ): ByteArray {
        require(blockSize > 0) { "blockSize must be positive, got $blockSize" }
        val state = (iv ?: ByteArray(blockSize)).copyOf()
        require(state.size == blockSize) {
            "IV must be $blockSize bytes, got ${state.size}"
        }
        val padded = MacPaddings.apply(data, blockSize, padding)
        var offset = 0
        while (offset < padded.size) {
            for (i in 0 until blockSize) {
                state[i] = (state[i].toInt() xor padded[offset + i].toInt()).toByte()
            }
            offset += blockSize
        }
        // Defensive copy: `state` is the working buffer; returning it raw would
        // hand the caller a reference they could mutate into our internals
        // between calls in surprising ways.
        return state.copyOf()
    }
}
