package cross.pda.storage

/**
 * Wire-format classification for an EMV tag's value.
 *
 * Stored as the DB column `class`. Codes are sequential 1..6.
 */
enum class EmvDataClass(val code: Int) {
    NUMERIC(1),
    BCD_NUMBER(2),
    BINARY(3),
    AN_ANS(4),
    TRACK_2_3(5),
    VARIOUS(6),
    ;

    companion object {
        fun fromCode(code: Int): EmvDataClass = entries.firstOrNull { it.code == code }
            ?: throw IllegalArgumentException("Unknown EmvDataClass code=$code")

        fun fromDisplay(display: String): EmvDataClass = when (display) {
            "Numeric" -> NUMERIC
            "Bcd Number" -> BCD_NUMBER
            "Binary" -> BINARY
            "An/Ans" -> AN_ANS
            "Track 2/3" -> TRACK_2_3
            "Various" -> VARIOUS
            else -> throw IllegalArgumentException("Unknown EmvDataClass display='$display'")
        }
    }
}
