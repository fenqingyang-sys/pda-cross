package cross.pda.storage

/**
 * Snapshots and key constants for the ICC page (page=8 in `t_paramitem`).
 *
 * The Icc UI persists smart-card / APDU controls per profile (`paramId`)
 * via [IccPageParamDao]. The values map onto the original PDA `BMI.dmp`
 * keys byte-for-byte so an exported profile imports back into the
 * original tool unchanged.
 *
 * Field naming conventions:
 *   - Booleans serialise as `"0"` / `"1"` (matches the EXE's `bool->str`).
 *   - Ints serialise via [Int.toString].
 *   - [Snapshot.commPort] is a String because the cross-desktop port
 *     dropdown surfaces non-numeric values (`"COM1"`, `"USB"`,
 *     `"/dev/tty.usbserial"`) alongside the legacy numeric sentinel
 *     `"-1"` (PDA convention for "unset"). The DAO writes the string
 *     verbatim — the legacy PDA only ever stored numerics, so an
 *     exported `BMI.dmp` round-trips for the unset case at minimum.
 */
object IccPageParam {

    /** Page number reserved for Icc UI state in `t_paramitem`. */
    const val PAGE = 8

    /** Snapshot of every persisted Icc UI value for one profile. */
    data class Snapshot(
        /**
         * Selected reader/COM port. `"-1"` is PDA's "unset" sentinel and
         * the only value the legacy tool ever wrote.
         */
        val commPort: String = "-1",
        /** Reader slot index (hex on the wire / on-screen, int in storage). */
        val slot: Int = 0,
        /** Flip the catalogue dropdown between PBOC (`true`) and EMV (`false`). */
        val enablePboc: Boolean = true,
        /** Auto-issue `00 C0` GET RESPONSE when SW1 = `61xx`. */
        val autoGetResponse: Boolean = true,
    )

    /** `t_paramitem.name` keys used by the DAO. Names match BMI.dmp. */
    object Key {
        const val COMM_PORT = "IccCommPort"
        const val SLOT = "IccSlot"
        const val ENABLE_PBOC = "IccEnablePBOC"
        const val AUTO_GET_RESPONSE = "IccAutoGetResponse"
    }
}
