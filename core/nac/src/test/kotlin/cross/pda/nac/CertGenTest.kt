package cross.pda.nac

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.io.ByteArrayInputStream
import java.security.KeyFactory
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/**
 * Tests for [CertGen] — pinning the externally-observable contract of
 * the V11 NAC bundle generator:
 *
 *  - The bundle returns three PEM blocks (CA cert, server cert, server
 *    key) each wrapped with the canonical BEGIN/END markers.
 *  - The two certs round-trip through `java.security.cert.X509Certificate`
 *    (BC is not required on the parser side — we use the platform's
 *    default `X.509` factory).
 *  - The server cert is signed by the CA (issuer == CA subject).
 *  - The server key matches the server cert public key.
 */
class CertGenTest : StringSpec({

    "bundle exposes three PEM blocks with canonical markers" {
        val bundle = CertGen.generateBundle(cn = "PDA Test", validityDays = 30)

        bundle.caCertPem shouldContain "-----BEGIN CERTIFICATE-----"
        bundle.caCertPem shouldContain "-----END CERTIFICATE-----"
        bundle.serverCertPem shouldContain "-----BEGIN CERTIFICATE-----"
        bundle.serverCertPem shouldContain "-----END CERTIFICATE-----"
        bundle.serverKeyPem shouldContain "-----BEGIN PRIVATE KEY-----"
        bundle.serverKeyPem shouldContain "-----END PRIVATE KEY-----"
    }

    "CA + server certs parse via X509 factory; server signed by CA" {
        val bundle = CertGen.generateBundle(cn = "PDA Test", validityDays = 30)

        val cf = CertificateFactory.getInstance("X.509")
        val ca = cf.generateCertificate(ByteArrayInputStream(bundle.caCertPem.toByteArray())) as X509Certificate
        val server = cf.generateCertificate(ByteArrayInputStream(bundle.serverCertPem.toByteArray())) as X509Certificate

        // Issuer/subject relationship
        server.issuerX500Principal shouldBe ca.subjectX500Principal

        // Signature actually validates with the CA public key
        server.verify(ca.publicKey)
    }

    "server private key matches the server cert public key" {
        val bundle = CertGen.generateBundle(cn = "PDA Test", validityDays = 30)

        val cf = CertificateFactory.getInstance("X.509")
        val server = cf.generateCertificate(ByteArrayInputStream(bundle.serverCertPem.toByteArray())) as X509Certificate

        val keyDer = decodePemBody(bundle.serverKeyPem, "PRIVATE KEY")
        val privateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyDer))

        // RSA: derive public modulus/exponent from both sides
        val pubFromCert = server.publicKey as java.security.interfaces.RSAPublicKey
        val privKey = privateKey as java.security.interfaces.RSAPrivateCrtKey
        privKey.modulus shouldBe pubFromCert.modulus
        privKey.publicExponent shouldBe pubFromCert.publicExponent
    }

    "server cert advertises serverAuth EKU" {
        val bundle = CertGen.generateBundle(cn = "PDA Test", validityDays = 30)
        val cf = CertificateFactory.getInstance("X.509")
        val server = cf.generateCertificate(ByteArrayInputStream(bundle.serverCertPem.toByteArray())) as X509Certificate

        // 1.3.6.1.5.5.7.3.1 = id-kp-serverAuth
        val ekus = server.extendedKeyUsage ?: emptyList()
        ekus shouldHaveSize 1
        ekus.first() shouldBe "1.3.6.1.5.5.7.3.1"
    }

    "CA cert subject reflects requested common name" {
        val bundle = CertGen.generateBundle(cn = "PDA-Cross-Dev-CN", validityDays = 90)
        val cf = CertificateFactory.getInstance("X.509")
        val ca = cf.generateCertificate(ByteArrayInputStream(bundle.caCertPem.toByteArray())) as X509Certificate
        ca.subjectX500Principal.name shouldContain "PDA-Cross-Dev-CN"
    }
})

private fun decodePemBody(pem: String, type: String): ByteArray {
    val begin = "-----BEGIN $type-----"
    val end = "-----END $type-----"
    val body = pem.substringAfter(begin).substringBefore(end)
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("")
    return Base64.getDecoder().decode(body)
}
