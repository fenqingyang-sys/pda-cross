package cross.pda.nac

/**
 * Failure modes raised by [FrameCodec.decode]. Wording intentionally echoes
 * the strings surfaced by reports/12 (e.g. "Data too short!", "Data Format
 * error, length=...") so UI error banners stay consistent with the Windows
 * PDA V10 reference tool.
 */
sealed class FrameException(message: String) : RuntimeException(message) {

    /** Input ran out before all required bytes (header, length, or payload) could be read. */
    class TooShort(val expected: Int, val actual: Int) :
        FrameException("Data too short! expected=$expected actual=$actual")

    /** Declared length does not match the number of bytes actually available (trailing bytes present). */
    class LengthMismatch(val declared: Int, val actual: Int) :
        FrameException("Data Format error, declared=$declared actual=$actual")

    /** A BCD length nibble was not in 0..9. */
    class InvalidBcdDigit(val byte: Byte) :
        FrameException("Invalid BCD digit: 0x${byte.toUByte().toString(16).uppercase().padStart(2, '0')}")

    /** An ASCII length byte was not a decimal digit (0x30..0x39). */
    class InvalidAsciiDigit(val byte: Byte) :
        FrameException("Invalid ASCII digit: 0x${byte.toUByte().toString(16).uppercase().padStart(2, '0')}")

    /** Frame's leading bytes did not match [FrameSpec.header]. */
    class HeaderMismatch(val expected: ByteArray, val actual: ByteArray) :
        FrameException("Header mismatch") {

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is HeaderMismatch) return false
            return expected.contentEquals(other.expected) &&
                actual.contentEquals(other.actual)
        }

        override fun hashCode(): Int =
            31 * expected.contentHashCode() + actual.contentHashCode()
    }
}
