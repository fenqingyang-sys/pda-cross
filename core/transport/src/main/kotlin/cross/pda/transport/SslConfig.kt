package cross.pda.transport

import java.security.KeyStore

/**
 * TLS configuration for [NacTcpServer]. The server builds an [javax.net.ssl.SSLContext]
 * from these inputs at start time.
 *
 * @property keyStore         caller-provided KeyStore holding the server's
 *                            private key + certificate chain. Must be
 *                            initialised (i.e. already loaded). Generation
 *                            is **not** done here — Wave 4 handles certs.
 * @property keyStorePassword password used both for the KeyStore itself
 *                            and for the key entry inside it (this matches
 *                            the common single-password convention used
 *                            by `keytool` / `KeyManagerFactory.init`). The
 *                            array is held by reference; callers can zero
 *                            it out after [NacTcpServer.stop].
 * @property clientAuth       when true, the SSL server requires the client
 *                            to present a trusted certificate (mTLS). When
 *                            false, anonymous clients are accepted. Note
 *                            that mTLS additionally requires the KeyStore
 *                            to expose the trusted CA chain via the JVM's
 *                            default trust managers; otherwise the handshake
 *                            will fail.
 *
 * `keyStorePassword` is intentionally a `CharArray` rather than `String`
 * so it can be mutated after use.
 */
data class SslConfig(
    val keyStore: KeyStore,
    val keyStorePassword: CharArray,
    val clientAuth: Boolean = false,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SslConfig) return false
        if (keyStore != other.keyStore) return false
        if (!keyStorePassword.contentEquals(other.keyStorePassword)) return false
        if (clientAuth != other.clientAuth) return false
        return true
    }

    override fun hashCode(): Int {
        var result = keyStore.hashCode()
        result = 31 * result + keyStorePassword.contentHashCode()
        result = 31 * result + clientAuth.hashCode()
        return result
    }
}
