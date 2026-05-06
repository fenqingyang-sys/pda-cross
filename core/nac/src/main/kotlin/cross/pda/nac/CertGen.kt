package cross.pda.nac

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Date

/**
 * Self-signed CA + server cert generator used by the V11 NAC bootstrap
 * to populate `t_filedata` (types 6 / 7 / 8 are the conventional CA /
 * server cert / server key slots).
 *
 * The output PEM bodies are deterministic in shape (Base64, 64-char
 * lines, BEGIN/END markers) but the byte content varies per call —
 * RSA key generation is randomised. Tests should pin _shape_ (markers,
 * issuer/subject relationship, EKU) not bytes.
 *
 * BouncyCastle provider is created locally; nothing is installed into
 * the JVM-wide `Security` registry so consumers don't pick up an
 * unexpected provider.
 */
object CertGen {

    /**
     * The three PEM blocks produced together: a self-signed CA, a
     * server cert chained off the CA, and the server's RSA private key
     * in PKCS#8 (the format `KeyFactory.generatePrivate(PKCS8EncodedKeySpec)`
     * accepts directly).
     */
    data class CertBundle(
        val caCertPem: String,
        val serverCertPem: String,
        val serverKeyPem: String,
    )

    /**
     * Generate a fresh CA + server pair.
     *
     * @param cn Common Name embedded in both the CA and server subjects.
     *     The server uses `<cn> Server` to differentiate.
     * @param validityDays days from "now" the certs are valid for. Both
     *     certs share the same lifetime.
     * @param keyBits RSA modulus size; 2048 by default to match the V11
     *     PDA's reference bundle.
     */
    fun generateBundle(
        cn: String = "PDA Cross Dev",
        validityDays: Int = DEFAULT_VALIDITY_DAYS,
        keyBits: Int = DEFAULT_KEY_BITS,
    ): CertBundle {
        require(validityDays > 0) { "validityDays must be > 0, got $validityDays" }
        require(keyBits >= 1024) { "keyBits must be >= 1024 for RSA, got $keyBits" }

        val provider = BouncyCastleProvider()
        val converter = JcaX509CertificateConverter().setProvider(provider)
        val random = SecureRandom()

        val now = System.currentTimeMillis()
        val notBefore = Date(now - SKEW_MILLIS)
        val notAfter = Date(now + validityDays * DAY_MILLIS)

        // ---- CA ---------------------------------------------------------
        val caKp = generateRsa(keyBits, random)
        val caSubject = X500Name("CN=$cn CA")
        val caCert = buildCert(
            issuerName = caSubject,
            issuerKey = caKp.private,
            subjectName = caSubject,
            subjectPubKey = caKp.public,
            serial = randomSerial(random),
            notBefore = notBefore,
            notAfter = notAfter,
            isCa = true,
            includeServerEku = false,
            converter = converter,
        )

        // ---- Server -----------------------------------------------------
        val serverKp = generateRsa(keyBits, random)
        val serverSubject = X500Name("CN=$cn Server")
        val serverCert = buildCert(
            issuerName = caSubject,
            issuerKey = caKp.private,
            subjectName = serverSubject,
            subjectPubKey = serverKp.public,
            serial = randomSerial(random),
            notBefore = notBefore,
            notAfter = notAfter,
            isCa = false,
            includeServerEku = true,
            converter = converter,
        )

        return CertBundle(
            caCertPem = pem("CERTIFICATE", caCert.encoded),
            serverCertPem = pem("CERTIFICATE", serverCert.encoded),
            serverKeyPem = pem("PRIVATE KEY", serverKp.private.toPkcs8Bytes()),
        )
    }

    private fun generateRsa(bits: Int, random: SecureRandom): KeyPair {
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(bits, random)
        return gen.generateKeyPair()
    }

    @Suppress("LongParameterList")
    private fun buildCert(
        issuerName: X500Name,
        issuerKey: PrivateKey,
        subjectName: X500Name,
        subjectPubKey: java.security.PublicKey,
        serial: BigInteger,
        notBefore: Date,
        notAfter: Date,
        isCa: Boolean,
        includeServerEku: Boolean,
        converter: JcaX509CertificateConverter,
    ): X509Certificate {
        val pubInfo = SubjectPublicKeyInfo.getInstance(subjectPubKey.encoded)
        val builder = X509v3CertificateBuilder(
            issuerName,
            serial,
            notBefore,
            notAfter,
            subjectName,
            pubInfo,
        )
        if (isCa) {
            builder.addExtension(Extension.basicConstraints, true, BasicConstraints(true))
            builder.addExtension(
                Extension.keyUsage,
                true,
                KeyUsage(KeyUsage.keyCertSign or KeyUsage.cRLSign),
            )
        } else {
            builder.addExtension(Extension.basicConstraints, false, BasicConstraints(false))
            builder.addExtension(
                Extension.keyUsage,
                true,
                KeyUsage(KeyUsage.digitalSignature or KeyUsage.keyEncipherment),
            )
        }
        if (includeServerEku) {
            builder.addExtension(
                Extension.extendedKeyUsage,
                false,
                ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth),
            )
        }
        val signer = JcaContentSignerBuilder("SHA256WithRSA").build(issuerKey)
        val holder = builder.build(signer)
        return converter.getCertificate(holder)
    }

    /** PKCS#8 DER bytes for any [PrivateKey] (the JCA default `getEncoded()` form). */
    private fun PrivateKey.toPkcs8Bytes(): ByteArray = encoded

    /** Random 64-bit positive serial. Avoids leaking issuance time. */
    private fun randomSerial(random: SecureRandom): BigInteger {
        // BigInteger(numBits, Random) is non-negative — exactly what we want.
        return BigInteger(SERIAL_BITS, random)
    }

    /**
     * Wrap [der] in PEM markers with 64-char Base64 lines (the canonical
     * RFC 7468 form). Hand-rolled to avoid pulling in `BCPEMWriter`,
     * which would also add provider-specific headers.
     */
    private fun pem(type: String, der: ByteArray): String {
        val body = Base64.getMimeEncoder(PEM_LINE_LEN, "\n".toByteArray()).encodeToString(der)
        return buildString {
            append("-----BEGIN ").append(type).append("-----\n")
            append(body)
            if (!body.endsWith("\n")) append('\n')
            append("-----END ").append(type).append("-----\n")
        }
    }

    private const val DEFAULT_VALIDITY_DAYS = 3650
    private const val DEFAULT_KEY_BITS = 2048
    private const val DAY_MILLIS = 24L * 60 * 60 * 1000
    /** 5-minute leeway against terminal clock skew. */
    private const val SKEW_MILLIS = 5L * 60 * 1000
    private const val SERIAL_BITS = 64
    private const val PEM_LINE_LEN = 64
}
