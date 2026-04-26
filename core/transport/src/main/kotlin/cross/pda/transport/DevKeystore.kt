package cross.pda.transport

import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Date
import javax.security.auth.x500.X500Principal

/**
 * Self-signed PKCS12 generator used by [NacTcpServer] when the user enables
 * SSL on the NAC tab without supplying their own certificate.
 *
 * **Dev / loopback only.** This intentionally does **not** ship a CA-signed
 * server cert — the simulator is a developer tool that pairs against POS
 * software running on the same workstation, so a self-signed pair is the
 * lowest-friction way to bring SSL up. Production NAC hosts must supply a
 * real KeyStore via a custom [SslConfig] (e.g. by reading an enterprise
 * `.jks` / `.p12` from disk in the bootstrap layer).
 *
 * ## PDA parity
 *
 * The original PDA exposes a `Gen Certs` menu (reports/12 §8) that writes
 * `pda_ca_cert.pem`, `pda_client_cert.pem`, and `pda_client_key.pem` to
 * the working directory. There is no UI control to import a user-supplied
 * cert — the app just generates one and saves it. We mirror that semantic
 * but pick a stable cache location (`~/.pda-cross/<filename>`) instead of
 * the launch-time CWD so repeated `Listen` clicks reuse the same cert and
 * peer pinning stays valid across restarts.
 *
 * ## Cache strategy
 *
 * - First call writes `<cacheDir>/<DEFAULT_FILENAME>` containing a single
 *   RSA-2048 key + 1-year self-signed X.509 entry under alias
 *   [DEFAULT_ALIAS].
 * - Subsequent calls load the existing file unchanged. The serial number
 *   of the cert stays stable across restarts, so a peer that pinned our
 *   fingerprint won't see a churn.
 * - Switching `clientAuth` does **not** invalidate the cache — only the
 *   returned [SslConfig] changes; the keystore on disk is the same.
 *
 * The cache password is hard-coded ([CACHE_PASSWORD]). Anyone with read
 * access to the user's home directory can already exfiltrate the file, so
 * scrambling the password buys no real security; storing it openly keeps
 * the loader simple. **If you redeploy this for non-dev use, replace the
 * generation path with a CA-signed cert read from a real KeyStore.**
 */
object DevKeystore {

    /** File name used inside [defaultCacheDir]. */
    const val DEFAULT_FILENAME: String = "nac-dev-keystore.p12"

    /** KeyStore alias holding the generated key + cert. */
    const val DEFAULT_ALIAS: String = "pda-cross-nac-dev"

    /** Hard-coded password — see class KDoc on why this is acceptable. */
    private val CACHE_PASSWORD: CharArray = "pda-cross-dev".toCharArray()

    private const val KEY_SIZE_BITS: Int = 2048
    private const val SIGNATURE_ALGORITHM: String = "SHA256WithRSA"
    private const val SUBJECT_DN: String = "CN=pda-cross-nac-dev, O=PDA Cross, OU=Dev"
    private const val VALIDITY_DAYS: Long = 365L
    private const val MS_PER_DAY: Long = 24L * 60 * 60 * 1000

    /**
     * Default cache directory: `~/.pda-cross/`. Created on demand.
     * Centralised here so it can be overridden by tests via the
     * [loadOrCreate] `directory` parameter.
     */
    fun defaultCacheDir(): File {
        val home = System.getProperty("user.home")
            ?: error("user.home system property is unset; cannot resolve dev keystore cache")
        return File(home, ".pda-cross")
    }

    /**
     * Return an [SslConfig] backed by `<directory>/<DEFAULT_FILENAME>`,
     * generating the keystore on first use.
     *
     * @param directory  directory holding the cached `.p12`. Created if
     *                   missing. Defaults to [defaultCacheDir].
     * @param clientAuth value to put on the returned [SslConfig.clientAuth]
     *                   field — does **not** affect the on-disk keystore.
     *
     * @throws IllegalStateException if [directory] cannot be created or
     *         is not writable.
     */
    fun loadOrCreate(
        directory: File = defaultCacheDir(),
        clientAuth: Boolean = false,
    ): SslConfig {
        if (!directory.exists() && !directory.mkdirs()) {
            error("Cannot create dev-keystore cache directory: ${directory.absolutePath}")
        }
        if (!directory.isDirectory || !directory.canWrite()) {
            error("Dev-keystore cache directory is not writable: ${directory.absolutePath}")
        }

        val file = File(directory, DEFAULT_FILENAME)
        val ks: KeyStore = if (file.exists() && file.length() > 0L) {
            loadFrom(file)
        } else {
            val fresh = generate()
            writeTo(file, fresh)
            fresh
        }

        // Hand the password back as a fresh CharArray so the caller can
        // zero it without affecting our singleton constant.
        return SslConfig(
            keyStore = ks,
            keyStorePassword = CACHE_PASSWORD.copyOf(),
            clientAuth = clientAuth,
        )
    }

    // ---- internals ---------------------------------------------------------

    private fun loadFrom(file: File): KeyStore {
        val ks = KeyStore.getInstance("PKCS12")
        file.inputStream().use { ks.load(it, CACHE_PASSWORD) }
        return ks
    }

    private fun writeTo(file: File, ks: KeyStore) {
        file.outputStream().use { ks.store(it, CACHE_PASSWORD) }
        // Best-effort tighten perms: owner read/write only on POSIX systems.
        // No-op on Windows / non-POSIX FS — JDK silently throws
        // UnsupportedOperationException, which we swallow because the file
        // already lives under user.home.
        try {
            val perms = java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")
            java.nio.file.Files.setPosixFilePermissions(file.toPath(), perms)
        } catch (_: UnsupportedOperationException) {
            // Non-POSIX FS; rely on the OS user-home ACLs.
        } catch (_: Exception) {
            // Best-effort only — failing to chmod must not block the user.
        }
    }

    private fun generate(): KeyStore {
        val keyPair = generateRsaKeyPair()
        val cert = selfSign(keyPair)

        val ks = KeyStore.getInstance("PKCS12")
        ks.load(null, CACHE_PASSWORD)
        ks.setKeyEntry(
            DEFAULT_ALIAS,
            keyPair.private,
            CACHE_PASSWORD,
            arrayOf<X509Certificate>(cert),
        )
        return ks
    }

    private fun generateRsaKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(KEY_SIZE_BITS)
        return kpg.generateKeyPair()
    }

    private fun selfSign(kp: KeyPair): X509Certificate {
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 60_000L) // tolerate small clock drift on first connect
        val notAfter = Date(now + VALIDITY_DAYS * MS_PER_DAY)
        val subject = X500Principal(SUBJECT_DN)
        val builder = JcaX509v3CertificateBuilder(
            subject,
            BigInteger.valueOf(now),
            notBefore,
            notAfter,
            subject,
            kp.public,
        )
        val signer = JcaContentSignerBuilder(SIGNATURE_ALGORITHM).build(kp.private)
        return JcaX509CertificateConverter().getCertificate(builder.build(signer))
    }
}
