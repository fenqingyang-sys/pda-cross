package cross.pda.nac

/**
 * Generates a NAC response payload for an incoming request payload.
 *
 * Implementations receive the **inner** ISO 8583 bytes (post-frame-decode)
 * and return the inner bytes of the reply. The transport layer wraps the
 * result in the same outer frame on the way out — implementations never
 * deal with length prefixes or NAC headers.
 *
 * Lives in `core/nac` (not `core/transport`) because the contract is owned
 * by the rule-engine side: `NacAutoResponder` here is the production
 * implementation. The transport layer consumes this interface as a
 * dependency. Tests typically use a fixed echo or canned-byte responder.
 */
fun interface NacResponder {
    fun respond(request: ByteArray): ByteArray
}
