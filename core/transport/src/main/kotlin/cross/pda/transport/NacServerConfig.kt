package cross.pda.transport

import cross.pda.nac.FrameSpec
import cross.pda.nac.LengthFormat

/**
 * Tunables for [NacTcpServer]. Every field has a sane default so callers
 * (e.g. tests) can pass `NacServerConfig()` to bind an ephemeral port.
 *
 * @property port              TCP listen port. `0` lets the OS pick an
 *                             ephemeral port; the actual bind address is
 *                             then exposed via [NacTcpServer.boundPort].
 * @property idleTimeoutSeconds idle timeout per accepted connection, in
 *                             seconds. Mirrors the NAC tab's `Idle(s)`
 *                             control (reports/12 §5.5; default `120`).
 *                             We default to 60 to match the task spec.
 *                             Connections with no inbound bytes for this
 *                             long are closed.
 * @property oneTxn            if true, the server closes the connection
 *                             after sending the first response. Mirrors
 *                             the "One Txn?" branch in reports/12 §3.2.
 * @property frameSpec         the outer NAC frame format used to read
 *                             requests and write responses. Defaults to
 *                             BCD length, no header.
 * @property ssl               optional TLS configuration. When non-null
 *                             the server uses SSLServerSocket; when null
 *                             plain TCP is used. Cert generation is the
 *                             caller's responsibility (Wave 4).
 */
data class NacServerConfig(
    val port: Int = 0,
    val idleTimeoutSeconds: Int = 60,
    val oneTxn: Boolean = false,
    val frameSpec: FrameSpec = FrameSpec(LengthFormat.BCD),
    val ssl: SslConfig? = null,
)
