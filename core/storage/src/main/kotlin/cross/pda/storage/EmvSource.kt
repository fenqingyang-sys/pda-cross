package cross.pda.storage

/**
 * Origin of an EMV tag's value during a transaction.
 *
 * Codes are sequential 1..7. Display labels preserve the PDA
 * spelling, including the `Terml` typo in `ICC/Terml/Issuer`.
 */
enum class EmvSource(val code: Int) {
    TERMINAL(1),
    ISSUER(2),
    ICC(3),
    ICC_TERMINAL(4),
    ICC_ISSUER(5),
    TERM_ISSUER(6),
    ICC_TERML_ISSUER(7),
    ;

    companion object {
        fun fromCode(code: Int): EmvSource = entries.firstOrNull { it.code == code }
            ?: throw IllegalArgumentException("Unknown EmvSource code=$code")

        fun fromDisplay(display: String): EmvSource = when (display) {
            "Terminal" -> TERMINAL
            "Issuer" -> ISSUER
            "ICC" -> ICC
            "ICC/Terminal" -> ICC_TERMINAL
            "ICC/Issuer" -> ICC_ISSUER
            "Term/Issuer" -> TERM_ISSUER
            "ICC/Terml/Issuer" -> ICC_TERML_ISSUER
            else -> throw IllegalArgumentException("Unknown EmvSource display='$display'")
        }
    }
}
