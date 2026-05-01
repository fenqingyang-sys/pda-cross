package cross.pda.storage

/**
 * Snapshots and key constants for the SerMon (Serial Monitor) page
 * (page=13 in `t_paramitem`).
 *
 * The SerMon UI persists per-profile settings via [SerMonPageParamDao].
 * The on-disk row layout matches the original PDA `BMI.dmp` byte-for-byte
 * so an exported profile imports back into the original tool unchanged.
 *
 * Real `BMI.dmp` ships exactly three keys at page=13:
 *   - `AsciiMode`       boolean (`"0"`/`"1"`)
 *   - `RS232Port`       int (`-1` = unset, PDA convention)
 *   - `SermonOptions`   opaque string. Observed real value is `"127"`,
 *                       which looks like a packed flag bitmask (0x7F = 7
 *                       trigger bits enabled) but no formal decoding is
 *                       documented. Stored as an opaque [String] for
 *                       round-trip fidelity; UI semantics can layer on
 *                       top later without a schema change.
 *
 * Field naming conventions:
 *   - Booleans serialise as `"0"` / `"1"` (matches the EXE's `bool->str`).
 *   - Ints serialise via [Int.toString].
 *   - Strings store as-is.
 */
object SerMonPageParam {

    /** Page number reserved for SerMon UI state in `t_paramitem`. */
    const val PAGE = 13

    /** Snapshot of every persisted SerMon UI value for one profile. */
    data class Snapshot(
        /** ASCII display mode toggle. PDA default is `false` (hex view). */
        val asciiMode: Boolean = false,
        /** Selected COM port. `-1` = none configured (PDA convention). */
        val rs232Port: Int = -1,
        /**
         * Opaque packed-flags string from PDA (observed `"127"`). Empty
         * default mirrors the "first time the user opens SerMon on a new
         * profile" path; the SerMon page treats the value as a black box
         * round-tripped to disk verbatim.
         */
        val sermonOptions: String = "",
    )

    /** `t_paramitem.name` keys used by the DAO. Names match BMI.dmp. */
    object Key {
        const val ASCII_MODE = "AsciiMode"
        const val RS232_PORT = "RS232Port"
        const val SERMON_OPTIONS = "SermonOptions"
    }
}
