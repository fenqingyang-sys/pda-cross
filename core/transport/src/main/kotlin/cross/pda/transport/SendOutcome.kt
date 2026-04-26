package cross.pda.transport

/**
 * Result of [NacTcpServer.sendToActiveClient] — narrows the three
 * observable outcomes of pushing bytes to the connected POS terminal:
 *
 *  - [Sent]            bytes flushed to the underlying stream.
 *  - [NoActiveClient]  no peer is currently connected (the UI must
 *                      surface "Work Socket was not connected" — the
 *                      string PDA prints in the same scenario).
 *  - [WriteFailed]     the socket write threw; [cause] carries the
 *                      original IOException for the UI to render.
 *
 * Modelled as a sealed class so a `when` branch is exhaustive — adding
 * a new outcome later is a compile error at every call site.
 */
sealed class SendOutcome {
    data class Sent(val bytesWritten: Int) : SendOutcome()
    data object NoActiveClient : SendOutcome()
    data class WriteFailed(val cause: Throwable) : SendOutcome()
}
