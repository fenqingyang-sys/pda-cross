package cross.pda.nac

/**
 * NAC frame shape: `[header][length][payload]`.
 *
 * @property lengthFormat how the outer length prefix is encoded; see [LengthFormat].
 * @property header       raw header bytes prepended before (or stripped after)
 *                        the length prefix on the ISO 8583 side. Empty = no
 *                        header. Mirrors reports/12 §4 "Header: NAC/TPDU/机构头".
 *
 * `ByteArray` defaults to reference equality, so [equals] / [hashCode] are
 * overridden to use content comparison — otherwise two logically-identical
 * specs would not be equal and would not work as map keys.
 */
data class FrameSpec(
    val lengthFormat: LengthFormat,
    val header: ByteArray = ByteArray(0),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FrameSpec) return false
        if (lengthFormat != other.lengthFormat) return false
        if (!header.contentEquals(other.header)) return false
        return true
    }

    override fun hashCode(): Int {
        var result = lengthFormat.hashCode()
        result = 31 * result + header.contentHashCode()
        return result
    }
}
