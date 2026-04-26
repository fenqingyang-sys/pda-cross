package cross.pda.transport

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldNotBeBlank
import java.nio.file.Files
import java.security.cert.X509Certificate

/**
 * Unit tests for [DevKeystore]. The generator runs entirely in-JVM
 * (BouncyCastle + JCE), so the tests do not need a network listener.
 *
 * Cache semantics under test:
 *   - first call to [DevKeystore.loadOrCreate] writes a `.p12` file
 *     to the supplied directory and returns a usable [SslConfig];
 *   - second call with the same directory reuses the cached file
 *     (no new private key is generated — verified by comparing the
 *     leaf certificate's serial number).
 */
class DevKeystoreTest : StringSpec({

    "loadOrCreate creates a PKCS12 file on first call when the cache is empty" {
        val dir = Files.createTempDirectory("pda-cross-keystore-test").toFile()
        try {
            val ssl = DevKeystore.loadOrCreate(dir, clientAuth = false)
            val keystoreFile = dir.resolve(DevKeystore.DEFAULT_FILENAME)

            keystoreFile.exists().shouldBeTrue()
            keystoreFile.length() shouldNotBe 0L

            // SslConfig is a real, usable wrapper — alias must be present
            // and the cert chain non-empty.
            val aliases = ssl.keyStore.aliases().toList()
            aliases.size shouldBe 1
            val alias = aliases.first().also { it.shouldNotBeBlank() }
            val chain = ssl.keyStore.getCertificateChain(alias)
            chain.size shouldBe 1
            (chain[0] is X509Certificate).shouldBeTrue()
        } finally {
            dir.deleteRecursively()
        }
    }

    "loadOrCreate reuses the cached keystore on subsequent calls" {
        val dir = Files.createTempDirectory("pda-cross-keystore-test").toFile()
        try {
            val first = DevKeystore.loadOrCreate(dir, clientAuth = false)
            val firstAlias = first.keyStore.aliases().toList().first()
            val firstSerial = (first.keyStore.getCertificate(firstAlias) as X509Certificate)
                .serialNumber

            val second = DevKeystore.loadOrCreate(dir, clientAuth = false)
            val secondAlias = second.keyStore.aliases().toList().first()
            val secondSerial = (second.keyStore.getCertificate(secondAlias) as X509Certificate)
                .serialNumber

            // Same on-disk file → same serial number. A regenerated cert
            // would have a fresh serial (we use System.currentTimeMillis()).
            secondSerial shouldBe firstSerial
        } finally {
            dir.deleteRecursively()
        }
    }

    "clientAuth flag is propagated to the returned SslConfig" {
        val dir = Files.createTempDirectory("pda-cross-keystore-test").toFile()
        try {
            DevKeystore.loadOrCreate(dir, clientAuth = false).clientAuth shouldBe false
            // Same cached keystore, different SslConfig wrapper for clientAuth.
            DevKeystore.loadOrCreate(dir, clientAuth = true).clientAuth shouldBe true
        } finally {
            dir.deleteRecursively()
        }
    }
})
