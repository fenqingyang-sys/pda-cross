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
        val leftCommType: Int = 1,
        val leftRs232Port: Int = -1,
        val leftTcpPort: Int = 0,
        val rightCommType: Int = 1,
        val rightRs232Port: Int = -1,
        val rightServerPort: Int = 0,
        val rightTcpReSend: Boolean = false,

        // 10 advanced boolean flags (BMI.dmp page=5). All default false
        // so a fresh profile matches the legacy "all unchecked" baseline.
        val checkBitmap: Boolean = false,
        val isLeftNoRsp: Boolean = false,
        val leftBcdLength: Boolean = false,
        val leftIsNacFormat: Boolean = false,
        val leftNoLength: Boolean = false,
        val leftNoRsp: Boolean = false,
        val leftSkipLength: Boolean = false,
        val rightBcdLength: Boolean = false,
        val rightCloseAfterRecv: Boolean = false,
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
