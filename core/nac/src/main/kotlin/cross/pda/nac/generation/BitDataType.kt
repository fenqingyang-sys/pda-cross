package cross.pda.nac.generation

/**
 * Per-bit response-generation strategy stored in `t_bitdata.genrule`.
 *
 * Codes 1..8 mirror the legacy Windows PDA's `Bit Data Setting`
 * dropdown verbatim — confirmed against `PDA.exe`'s 8-entry switch
 * table at `0x42ddcc`:
 *
 * ```
 * case 1 (FIXED)    -> 0x0042d4ce
 * case 2 (ECHO)     -> 0x0042d41c
 * case 3 (RANDOM)   -> 0x0042d5f2
 * case 4 (TIME)     -> 0x0042d8e2
 * case 5 (PAN)      -> 0x0042d9f9
 * case 6 (EXPIRY)   -> 0x0042d9f9   (shares handler with PAN)
 * case 7 (MAC)      -> 0x0042db57
 * case 8 (INCREASE) -> 0x0042dcb6
 * ```
 *
 * Earlier waves parked `INCREASE` on a fictitious code 9 because the
 * dispatcher had not been reverse-engineered yet. The mapping has been
 * corrected to PDA's slot 8, matching `BMI.dmp` and the production
 * `pda.db` (1754/1754 INCREASE rows live on code 8; no row was ever
 * observed on code 9).
 */
enum class BitDataType(val code: Int) {
    FIXED(code = 1),
    ECHO(code = 2),
    RANDOM(code = 3),
    TIME(code = 4),
    PAN(code = 5),
    EXPIRY(code = 6),
    MAC(code = 7),
    INCREASE(code = 8);

    companion object {
        private val byCode: Map<Int, BitDataType> = entries.associateBy(BitDataType::code)

        /**
         * Look up a [BitDataType] by its stored integer [code].
         *
         * @throws GenerateException if [code] is not one of the eight
         *   known PDA codes. The message includes the offending code so
         *   the user-facing error pinpoints the row that caused it.
         */
        fun fromCode(code: Int): BitDataType =
            byCode[code]
                ?: throw GenerateException("Unknown BitData type code: $code")
    }
}
