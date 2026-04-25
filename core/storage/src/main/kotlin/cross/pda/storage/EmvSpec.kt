package cross.pda.storage

/**
 * EMV specification / card scheme under which a tag is defined.
 *
 * Stored as a bitmask so a caller can query the dictionary for
 * several specs at once (see [EmvTagDao.listBySpecMask]). Bit
 * values come from the reverse-engineered EXE (reports/13 §7.1).
 * The display labels preserve the PDA spelling, including the
 * slash in `PBOC/UP`.
 */
enum class EmvSpec(val code: Int) {
    GENERAL(1),
    PBOC_UP(2),
    MASTERCARD(4),
    VISA(8),
    AMEX(16),
    DISCOVER(32),
    FLASH(64),
    JCB(128),
    ;

    companion object {
        fun fromCode(code: Int): EmvSpec = entries.firstOrNull { it.code == code }
            ?: throw IllegalArgumentException("Unknown EmvSpec code=$code")

        fun fromDisplay(display: String): EmvSpec = when (display) {
            "General" -> GENERAL
            "PBOC/UP" -> PBOC_UP
            "MasterCard" -> MASTERCARD
            "VISA" -> VISA
            "AMEX" -> AMEX
            "Discover" -> DISCOVER
            "Flash" -> FLASH
            "JCB" -> JCB
            else -> throw IllegalArgumentException("Unknown EmvSpec display='$display'")
        }
    }
}
