package cross.pda.transport

/**
 * Generates a NAC response payload for an incoming request payload.
 *
 * Implementations receive the **inner** ISO 8583 bytes (post-frame-decode)
 * and return the inner bytes of the reply. The server wraps the result in
 * the same outer frame on the way out — implementations never deal with
 * length prefixes or NAC headers.
 *
 * Production wires up `:core:nac` `RspRuleMatcher` + `BitDataGenerator`
 * here. Tests typically use a fixed echo or canned-byte responder.
 */
fun interface NacResponder {
    fun respond(request: ByteArray): ByteArray
}
