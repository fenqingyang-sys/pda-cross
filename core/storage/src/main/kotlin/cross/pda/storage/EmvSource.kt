package cross.pda.storage

/**
 * Origin of an EMV tag's value during a transaction, encoded as a
 * 3-bit mask (`ICC | TERMINAL | ISSUER`).
 *
 * The decrypted PDA database stores `source` as a bitmask, with all
 * 5 observed codes (1, 2, 3, 4, 6) explainable as combinations of
 * the three primitive sources. Display labels preserve the PDA
 * spelling, including the `Terml` typo in `ICC/Terml/Issuer`.
 */
enum class EmvSourceFlag(val bit: Int) {
    ICC(1),
    TERMINAL(2),
    ISSUER(4),
}

@JvmInline
value class EmvSource(val mask: Int) {

    init {
        require(mask in 1..7) { "Invalid EmvSource mask=$mask" }
    }

    /** Convenience getter — the same value as [mask], named for symmetry with EmvSpec.code. */
    val code: Int get() = mask

    fun has(flag: EmvSourceFlag): Boolean = (mask and flag.bit) != 0

    val flags: Set<EmvSourceFlag>
        get() = EmvSourceFlag.entries.filterTo(mutableSetOf()) { has(it) }

    val displayName: String
        get() = when (mask) {
            1 -> "ICC"
            2 -> "Terminal"
            3 -> "ICC/Terminal"
            4 -> "Issuer"
            5 -> "ICC/Issuer"
            6 -> "Term/Issuer"
            7 -> "ICC/Terml/Issuer"
            else -> error("unreachable")
        }

    companion object {
        val ICC: EmvSource = EmvSource(1)
        val TERMINAL: EmvSource = EmvSource(2)
        val ICC_TERMINAL: EmvSource = EmvSource(3)
        val ISSUER: EmvSource = EmvSource(4)
        val ICC_ISSUER: EmvSource = EmvSource(5)
        val TERM_ISSUER: EmvSource = EmvSource(6)
        val ICC_TERML_ISSUER: EmvSource = EmvSource(7)

        fun fromCode(code: Int): EmvSource = EmvSource(code)

        fun fromDisplay(display: String): EmvSource = when (display) {
            "ICC" -> ICC
            "Terminal" -> TERMINAL
            "ICC/Terminal" -> ICC_TERMINAL
            "Issuer" -> ISSUER
            "ICC/Issuer" -> ICC_ISSUER
            "Term/Issuer" -> TERM_ISSUER
            "ICC/Terml/Issuer" -> ICC_TERML_ISSUER
            else -> throw IllegalArgumentException("Unknown EmvSource display='$display'")
        }
    }
}
