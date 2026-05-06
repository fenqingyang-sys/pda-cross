package cross.pda.storage

/**
 * Snapshots and key constants for the Proxy page (page=5 in `t_paramitem`).
 *
 * The Proxy UI persists a left-side listener + right-side forwarder pair
 * per profile (`paramId`) via [ProxyPageParamDao]. The values map onto
 * the original PDA `BMI.dmp` keys byte-for-byte so an exported profile
 * imports back into the original tool unchanged.
 *
 * Field naming conventions (mirrors [NacPageParam]):
 *   - Booleans serialise as `"0"` / `"1"`.
 *   - Ints serialise via [Int.toString].
 *   - `LeftCommType` / `RightCommType` encode as int `0` (RS232) /
 *     `1` (TCP) on disk; the DAO keeps them as ints in the [Snapshot]
 *     because the Proxy UI does not currently expose a transport
 *     selector, so there is no value in routing through a String form
 *     like Nac does.
 *   - `LeftRS232Port` / `RightRS232Port` use the `-1` sentinel for
 *     "unset" (PDA convention).
 *   - `LeftTcpPort` / `RightServerPort` default to `0` for "unconfigured",
 *     matching [NacPageParam.Snapshot.tcpPort]'s handling so a fresh
 *     profile presents an empty input rather than `"0"`.
 */
object ProxyPageParam {

    /** Page number reserved for Proxy UI state in `t_paramitem`. */
    const val PAGE = 5

    /** Snapshot of every persisted Proxy UI value for one profile. */
    data class Snapshot(
        /** Left transport. `0` = RS232, `1` = TCP. PDA default is TCP. */
        val leftCommType: Int = 1,
        /** Left RS232 port id. `-1` = unset (PDA convention). */
        val leftRs232Port: Int = -1,
        /**
         * Left TCP listen port. `0` = unconfigured (matches
         * [NacPageParam.Snapshot.tcpPort] handling — note the legacy
         * default in `BMI.dmp` is `7007`, but the UI treats `0` as
         * "no port shown" so a fresh profile starts blank).
         */
        val leftTcpPort: Int = 0,
        /** Right transport. `0` = RS232, `1` = TCP. PDA default is TCP. */
        val rightCommType: Int = 1,
        /** Right RS232 port id. `-1` = unset (PDA convention). */
        val rightRs232Port: Int = -1,
        /** Right forward TCP port. `0` = unconfigured. */
        val rightServerPort: Int = 0,
        /** Right TCP "ReSend" toggle (forwarder retries on failure). */
        val rightTcpReSend: Boolean = false,

        // ------------------------------------------------------------------
        // 10 advanced boolean flags (BMI.dmp page=5). All default `false`
        // so a fresh profile matches the legacy "all unchecked" baseline.
        // The UI surfaces these as the Advanced chip row on ProxyPage.
        // ------------------------------------------------------------------

        /** `CheckBitmap` — verify ISO8583 bitmap before forwarding L→R. */
        val checkBitmap: Boolean = false,
        /** `IsLeftNoRsp` — left side never sends a response back to the client. */
        val isLeftNoRsp: Boolean = false,
        /** `LeftBcdLength` — left frame length is BCD encoded. */
        val leftBcdLength: Boolean = false,
        /** `LeftIsNacFormat` — left frame uses NAC outer framing (length + body). */
        val leftIsNacFormat: Boolean = false,
        /** `LeftNoLength` — left frame has no length prefix. */
        val leftNoLength: Boolean = false,
        /** `LeftNoRsp` — drop response from right after one L→R forward. */
        val leftNoRsp: Boolean = false,
        /** `LeftSkipLength` — skip length bytes when forwarding L→R. */
        val leftSkipLength: Boolean = false,
        /** `RightBcdLength` — right frame length is BCD encoded. */
        val rightBcdLength: Boolean = false,
        /** `RightCloseAfterRecv` — close right socket after receiving one response (one-txn). */
        val rightCloseAfterRecv: Boolean = false,
        /** `RightNoLength` — right frame has no length prefix. */
        val rightNoLength: Boolean = false,
    )

    /** `t_paramitem.name` keys used by the DAO. Names match BMI.dmp page=5. */
    object Key {
        const val LEFT_COMM_TYPE = "LeftCommType"
        const val LEFT_RS232_PORT = "LeftRS232Port"
        const val LEFT_TCP_PORT = "LeftTcpPort"
        const val RIGHT_COMM_TYPE = "RightCommType"
        const val RIGHT_RS232_PORT = "RightRS232Port"
        const val RIGHT_SERVER_PORT = "RightServerPort"
        const val RIGHT_TCP_RESEND = "RightTcpReSend"

        // 10 advanced boolean keys (BMI.dmp page=5).
        const val CHECK_BITMAP = "CheckBitmap"
        const val IS_LEFT_NO_RSP = "IsLeftNoRsp"
        const val LEFT_BCD_LENGTH = "LeftBcdLength"
        const val LEFT_IS_NAC_FORMAT = "LeftIsNacFormat"
        const val LEFT_NO_LENGTH = "LeftNoLength"
        const val LEFT_NO_RSP = "LeftNoRsp"
        const val LEFT_SKIP_LENGTH = "LeftSkipLength"
        const val RIGHT_BCD_LENGTH = "RightBcdLength"
        const val RIGHT_CLOSE_AFTER_RECV = "RightCloseAfterRecv"
        const val RIGHT_NO_LENGTH = "RightNoLength"
    }
}
