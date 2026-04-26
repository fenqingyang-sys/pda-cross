package cross.pda.storage

/**
 * Snapshots and key constants for the NAC page (page=4 in `t_paramitem`).
 *
 * The Nac UI persists chip and text-field state per profile (`paramId`)
 * via [NacPageParamDao]. The values map onto the original PDA
 * `BMI.dmp` keys so an exported profile keeps the same UI shape on
 * import.
 *
 * Field naming conventions:
 *   - Booleans serialise as `"0"` / `"1"` (matches the EXE's `bool->str`).
 *   - Ints serialise via [Int.toString].
 *   - The 4-mode Recv length chip (BCD / Ascii / Hex / No Len) collapses
 *     into a single key [Key.RECV_LENGTH_MODE] with one of the four
 *     enum names. The PDA stored these as four separate boolean keys
 *     (`BcdLength`, `AsciiLength`, `HexLength`, `NoLength`); collapsing
 *     to one key reflects the UI invariant that exactly one mode is
 *     selected at a time.
 */
object NacPageParam {

    /** Page number reserved for Nac UI state in `t_paramitem`. */
    const val PAGE = 4

    /** Snapshot of every persisted Nac UI value for one profile. */
    data class Snapshot(
        /** "BCD" | "ASCII" | "HEX" | "NONE" — the 4 Recv length-mode chips. */
        val recvLengthMode: String = "BCD",
        /** Header bytes (hex string) that the Recv pane strips before parsing. */
        val infoHeader: String = "",
        /** Listen response delay in seconds (0..N). */
        val delaySeconds: Int = 0,
        /** Listen idle timeout in seconds. Defaults to 120 (PDA default). */
        val idleSeconds: Int = 120,
        /** Persist a binary log of Request/Response wire bytes during Listen. */
        val saveLog: Boolean = false,
        /** Forward Request bytes to a plugin SPI before responding. */
        val usePlugin: Boolean = false,
        /** Compute / inject ARQC into bit 55 on auto-response. */
        val enableArqc: Boolean = false,
    )

    /** `t_paramitem.name` keys used by the DAO. */
    object Key {
        const val RECV_LENGTH_MODE = "RecvLengthMode"
        const val INFO_HEADER = "InfoHeader"
        const val DELAY_TIME = "DelayTime"
        const val IDLE_TIME = "IdleTime"
        const val SAVE_LOG = "SaveLog"
        const val USE_PLUGIN = "UsePlugin"
        const val ENABLE_ARQC = "EnableARQC"
    }
}
