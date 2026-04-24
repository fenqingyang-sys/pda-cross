package cross.pda.nac.generation

/**
 * Enumerates the per-bit response-generation strategies stored in
 * `t_bitdata.type`.
 *
 * ## Integer code mapping
 *
 * The original Windows PDA tool does not ship a public mapping — the
 * integer code is chosen by the C++ UI and written straight into the
 * column. The codes below are what we actually observed in
 * `BMI.dmp`'s 615 `t_bitdata` rows:
 *
 * | Code | Entry    | Example row                             |
 * |-----:|----------|-----------------------------------------|
 * | 1    | FIXED    | `(1, 39, 1, '00')`    — ISO response code |
 * | 2    | ECHO     | `(1, 3, 2, '')`       — echo bit 3        |
 * | 3    | TRACK    | `(1, 37, 3, '||')`    — track ref (stub)  |
 * | 4    | TIME     | `(1, 12, 4, '2')`     — local time        |
 * | 5    | PAN      | `(1, 2, 5, '35|0')`   — masked PAN (stub) |
 * | 6    | EXPIRY   | `(1, 14, 6, '35|')`   — expiry (stub)     |
 * | 8    | MTI_GEN  | `(1, 0, 8, '2|1')`    — MTI formula       |
 *
 * Codes `7` and `9` were unused by BMI and are reserved here for
 * [MAC] and [INCREASE] respectively. They may need to be adjusted in
 * Wave 3 once real profiles exercising MAC / INCREASE are imported.
 *
 * Only [FIXED], [ECHO], [TIME], [INCREASE] and [MAC] are implemented
 * in Wave 2; the rest are declared so the enum round-trips the
 * observed data, but the generator throws [GenerateException] when it
 * encounters them.
 */
enum class BitDataType(val code: Int, val supported: Boolean) {
    FIXED(code = 1, supported = true),
    ECHO(code = 2, supported = true),
    TRACK(code = 3, supported = false),
    TIME(code = 4, supported = true),
    PAN(code = 5, supported = false),
    EXPIRY(code = 6, supported = false),
    MAC(code = 7, supported = true),
    MTI_GEN(code = 8, supported = false),
    INCREASE(code = 9, supported = true);

    companion object {
        private val byCode: Map<Int, BitDataType> = entries.associateBy(BitDataType::code)

        /**
         * Look up a [BitDataType] by its stored integer [code].
         *
         * @throws GenerateException if [code] is not one of the known
         *   types. The message includes the offending code so the
         *   user-facing error pinpoints the row that caused it.
         */
        fun fromCode(code: Int): BitDataType =
            byCode[code]
                ?: throw GenerateException("Unknown BitData type code: $code")
    }
}
