package cross.pda.emvtlv.interpreter

/**
 * One labelled bit inside a byte.
 *
 * [byteIndex] is 1-based starting from the leftmost byte of the value.
 * [bitNumber] is 1-based per ISO convention: bit 8 is the MSB, bit 1 is the
 * LSB. [set] reflects whether the bit is 1 in the raw value. [name] is the
 * EMV-spec description for that bit; RFU bits are omitted from the output of
 * interpreters rather than being emitted with a placeholder name.
 */
data class BitFlag(
    val byteIndex: Int,
    val bitNumber: Int,
    val set: Boolean,
    val name: String,
)
