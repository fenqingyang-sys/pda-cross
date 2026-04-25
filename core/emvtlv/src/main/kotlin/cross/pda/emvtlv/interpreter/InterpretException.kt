package cross.pda.emvtlv.interpreter

/**
 * Errors raised by tag-specific interpreters when a TLV value cannot be
 * decoded. A sealed hierarchy so UI layers can branch on the cause without
 * string matching.
 */
sealed class InterpretException(message: String) : RuntimeException(message) {

    /** Input length was outside the [expected] range for the given [tag]. */
    class WrongLength(
        val tag: String,
        val expected: IntRange,
        val actual: Int,
    ) : InterpretException(
        "$tag must be ${expected.first}..${expected.last} bytes, got $actual",
    )

    /** Input length was correct but internal structure was invalid. */
    class Malformed(
        val tag: String,
        val reason: String,
    ) : InterpretException("$tag malformed: $reason")
}
