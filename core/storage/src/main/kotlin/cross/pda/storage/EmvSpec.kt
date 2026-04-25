package cross.pda.storage

/**
 * EMV specification / card scheme under which a tag is defined.
 *
 * Stored as a bitmask so a caller can query the dictionary for
 * several specs at once (see [EmvTagDao.listBySpecMask]). Bit
 * values come from the decrypted real PDA database. The display
 * labels preserve the PDA spelling, including the slash in
 * `PBOC/UP`.
 *
 * Distribution in the real DB:
 *   GENERAL    1   135 rows
 *   PBOC_UP    2    67 rows
 *   MASTERCARD 4   105 rows
 *   VISA       8    12 rows
 *   JCB       16     6 rows
 *   AMEX      32     3 rows
 *   DISCOVER  64     3 rows
 */
enum class EmvSpec(val code: Int) {
    GENERAL(1),
    PBOC_UP(2),
    MASTERCARD(4),
    VISA(8),
    JCB(16),
    AMEX(32),
    DISCOVER(64),
    ;

    companion object {
        fun fromCode(code: Int): EmvSpec = entries.firstOrNull { it.code == code }
            ?: throw IllegalArgumentException("Unknown EmvSpec code=$code")

        fun fromDisplay(display: String): EmvSpec = when (display) {
            "General" -> GENERAL
            "PBOC/UP" -> PBOC_UP
            "MasterCard" -> MASTERCARD
            "VISA" -> VISA
            "JCB" -> JCB
            "AMEX" -> AMEX
            "Discover" -> DISCOVER
            else -> throw IllegalArgumentException("Unknown EmvSpec display='$display'")
        }
    }
}
