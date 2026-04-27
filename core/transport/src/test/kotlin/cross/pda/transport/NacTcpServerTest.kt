package cross.pda.transport

import cross.pda.nac.FrameCodec
import cross.pda.nac.FrameSpec
import cross.pda.nac.LengthFormat
import cross.pda.nac.NacResponder
import cross.pda.nac.NacResponderException
import cross.pda.nac.NoMatchException
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import javax.security.auth.x500.X500Principal
import java.math.BigInteger

/**
 * TDD spec for [NacTcpServer]. Frames use [LengthFormat.BCD] (2 bytes packed
 * BCD, max 9999 byte payload) — the same codec used elsewhere in the project.
 */
class NacTcpServerTest : StringSpec({

    val frameSpec = FrameSpec(LengthFormat.BCD)

    "bind to port 0 yields a real ephemeral boundPort" {
        val server = NacTcpServer(NacServerConfig(port = 0), echoResponder())
        try {
            server.start()
            server.boundPort shouldBeGreaterThan 0
        } finally {
            server.stop()
        }
    }

    "echo responder round-trips a frame" {
        val server = NacTcpServer(NacServerConfig(port = 0), echoResponder())
        try {
            server.start()
            val payload = byteArrayOf(0x30, 0x32, 0x31, 0x30, 0x01, 0x02, 0x03)
            val request = FrameCodec.encode(payload, frameSpec)

            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
                sock.soTimeout = 2_000
                sock.getOutputStream().apply { write(request); flush() }
                val received = readOneFrame(sock, frameSpec)
                received shouldBe payload
            }
        } finally {
            server.stop()
        }
    }

    "responder reply is wrapped in the same frame format" {
        // Responder returns a deterministic non-echo payload; client should
        // see exactly that payload after the 2-byte BCD length prefix.
        val replyPayload = byteArrayOf(0x30, 0x32, 0x31, 0x30, 0x55, 0x66)
        val server = NacTcpServer(NacServerConfig(port = 0), NacResponder { replyPayload })
        try {
            server.start()
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
                sock.soTimeout = 2_000
                sock.getOutputStream().apply {
                    write(FrameCodec.encode(byteArrayOf(0x01), frameSpec)); flush()
                }
                readOneFrame(sock, frameSpec) shouldBe replyPayload
            }
        } finally {
            server.stop()
        }
    }

    "idle timeout closes a silent client" {
        // 200ms idle. Client connects, never writes; server should close
        // the socket promptly and the client's read should return EOF.
        val server = NacTcpServer(
            NacServerConfig(port = 0, idleTimeoutSeconds = 1),
            echoResponder(),
            idleTimeoutMillisOverride = 200L,
        )
        try {
            server.start()
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
                sock.soTimeout = 5_000
                val start = System.currentTimeMillis()
                val b = sock.getInputStream().read()
                val elapsed = System.currentTimeMillis() - start
                // Server-side close → client read returns -1 (EOF).
                b shouldBe -1
                // Sanity: the wait was not pathologically long. Generous
                // bound: under 4s on a slow CI box.
                (elapsed < 4_000).shouldBeTrue()
            }
        } finally {
            server.stop()
        }
    }

    "one-txn mode closes connection after first response" {
        val server = NacTcpServer(
            NacServerConfig(port = 0, oneTxn = true),
            echoResponder(),
        )
        try {
            server.start()
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
                sock.soTimeout = 2_000
                val out = sock.getOutputStream()

                val first = byteArrayOf(0x41, 0x42, 0x43)
                out.write(FrameCodec.encode(first, frameSpec)); out.flush()
                readOneFrame(sock, frameSpec) shouldBe first

                // Server closed → next read returns EOF.
                sock.getInputStream().read() shouldBe -1

                // A second send must not produce another response. The
                // write may succeed (TCP send buffer absorbs it) or it
                // may raise a SocketException ("broken pipe" / "connection
                // reset") depending on OS timing. Either way the *read*
                // must stay at EOF — the contract is "no second reply".
                try {
                    repeat(5) {
                        out.write(FrameCodec.encode(ByteArray(64) { 0x55 }, frameSpec))
                        out.flush()
                    }
                } catch (_: IOException) {
                    // expected on some platforms; not required.
                }
                sock.getInputStream().read() shouldBe -1
            }
        } finally {
            server.stop()
        }
    }

    "SSL with clientAuth=true binds without error" {
        // Smoke test: clientAuth=true must propagate to the SSLServerSocket.
        // Full mTLS handshake would require minting a trusted client cert
        // and a custom truststore; that lives in Wave 4. Here we just
        // verify the configuration path doesn't blow up at bind time.
        val (keyStore, password) = generateSelfSignedKeyStore()
        val ssl = SslConfig(keyStore = keyStore, keyStorePassword = password, clientAuth = true)
        val server = NacTcpServer(NacServerConfig(port = 0, ssl = ssl), echoResponder())
        try {
            server.start()
            server.boundPort shouldBeGreaterThan 0
        } finally {
            server.stop()
        }
    }

    "SSL config uses TLS server socket factory" {
        // End-to-end TLS handshake via a self-signed cert generated in-test
        // with BouncyCastle. Verifies NacTcpServer chose SSLServerSocketFactory
        // by attempting a TLS connection through a trust-all client.
        val (keyStore, password) = generateSelfSignedKeyStore()
        val ssl = SslConfig(keyStore = keyStore, keyStorePassword = password, clientAuth = false)
        val server = NacTcpServer(
            NacServerConfig(port = 0, ssl = ssl),
            echoResponder(),
        )
        try {
            server.start()
            val sslContext = SSLContext.getInstance("TLS").apply {
                init(null, arrayOf<TrustManager>(TrustAllManager()), java.security.SecureRandom())
            }
            val sock = sslContext.socketFactory.createSocket("127.0.0.1", server.boundPort) as SSLSocket
            sock.use {
                it.soTimeout = 5_000
                it.startHandshake()

                val payload = byteArrayOf(0x30, 0x32, 0x31, 0x30, 0x01)
                it.outputStream.apply { write(FrameCodec.encode(payload, frameSpec)); flush() }
                readOneFrame(it, frameSpec) shouldBe payload
            }
        } finally {
            server.stop()
        }
    }

    "construction rejects LengthFormat.NONE" {
        val bad = NacServerConfig(port = 0, frameSpec = FrameSpec(LengthFormat.NONE))
        val ex = io.kotest.assertions.throwables.shouldThrow<IllegalArgumentException> {
            NacTcpServer(bad, echoResponder())
        }
        ex.message!!.contains("NONE").shouldBeTrue()
    }

    "construction rejects non-positive idle timeout" {
        io.kotest.assertions.throwables.shouldThrow<IllegalArgumentException> {
            NacTcpServer(NacServerConfig(port = 0, idleTimeoutSeconds = 0), echoResponder())
        }
    }

    "construction rejects out-of-range port" {
        io.kotest.assertions.throwables.shouldThrow<IllegalArgumentException> {
            NacTcpServer(NacServerConfig(port = 70_000), echoResponder())
        }
    }

    "stop is idempotent and safe before start" {
        val server = NacTcpServer(NacServerConfig(port = 0), echoResponder())
        server.stop() // before start: no-op
        server.start()
        server.stop()
        server.stop() // second stop: no-op
        server.boundPort shouldBeGreaterThan 0
    }

    "double start throws IllegalStateException" {
        val server = NacTcpServer(NacServerConfig(port = 0), echoResponder())
        try {
            server.start()
            io.kotest.assertions.throwables.shouldThrow<IllegalStateException> {
                server.start()
            }
        } finally {
            server.stop()
        }
    }

    "BCD frames with header round-trip" {
        val bcdSpec = FrameSpec(LengthFormat.BCD, header = byteArrayOf(0x60, 0x01, 0x00))
        val server = NacTcpServer(
            NacServerConfig(port = 0, frameSpec = bcdSpec),
            echoResponder(),
        )
        try {
            server.start()
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
                sock.soTimeout = 2_000
                val payload = byteArrayOf(0x30, 0x32, 0x31, 0x30, 0x42, 0x44, 0x43)
                sock.getOutputStream().apply {
                    write(FrameCodec.encode(payload, bcdSpec)); flush()
                }
                readOneFrame(sock, bcdSpec) shouldBe payload
            }
        } finally {
            server.stop()
        }
    }

    "NoMatchException is treated as silent drop: connection stays open, next request still answered" {
        // Mirrors PDA's "No response rule defined, skipping process." (reports/16 §8 /
        // reports/12 §5.1): worker logs and continues the read loop, no reply, no
        // close. Other NacResponderExceptions still close the connection.
        val callCount = java.util.concurrent.atomic.AtomicInteger(0)
        val responder = NacResponder { req ->
            val n = callCount.incrementAndGet()
            // First request triggers a "no rule" silent drop; second request is
            // echoed. The same TCP connection serves both — proving the worker
            // did not bail after the first throw.
            if (n == 1) throw NoMatchException("0100") else req.copyOf()
        }
        val server = NacTcpServer(NacServerConfig(port = 0), responder)
        try {
            server.start()
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
                sock.soTimeout = 3_000
                val out = sock.getOutputStream()

                val first = byteArrayOf(0x30, 0x31, 0x30, 0x30, 0x55)
                out.write(FrameCodec.encode(first, frameSpec)); out.flush()

                // Second request on the *same* socket. If the worker had closed
                // after the throw, the read of this reply would see EOF.
                val second = byteArrayOf(0x30, 0x32, 0x31, 0x30, 0x66)
                out.write(FrameCodec.encode(second, frameSpec)); out.flush()

                readOneFrame(sock, frameSpec) shouldBe second
                callCount.get() shouldBe 2
            }
        } finally {
            server.stop()
        }
    }

    "non-NoMatch NacResponderException still closes the connection" {
        // Sanity: silent-drop is reserved for NoMatchException only. Generic
        // failures (parse / pack / generate errors) keep the close-on-throw
        // behaviour so a wedged worker can't keep replying garbage.
        val responder = NacResponder { _ ->
            throw NacResponderException("boom")
        }
        val server = NacTcpServer(NacServerConfig(port = 0), responder)
        try {
            server.start()
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
                sock.soTimeout = 3_000
                val out = sock.getOutputStream()
                out.write(FrameCodec.encode(byteArrayOf(0x01), frameSpec)); out.flush()
                // Server should close → next read returns EOF.
                sock.getInputStream().read() shouldBe -1
            }
        } finally {
            server.stop()
        }
    }

    "ASCII length format frames round-trip" {
        val asciiSpec = FrameSpec(LengthFormat.ASCII, header = byteArrayOf(0x60, 0x01))
        val server = NacTcpServer(
            NacServerConfig(port = 0, frameSpec = asciiSpec),
            echoResponder(),
        )
        try {
            server.start()
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
                sock.soTimeout = 2_000
                val payload = byteArrayOf(0x30, 0x32, 0x31, 0x30, 0x77)
                sock.getOutputStream().apply {
                    write(FrameCodec.encode(payload, asciiSpec)); flush()
                }
                readOneFrame(sock, asciiSpec) shouldBe payload
            }
        } finally {
            server.stop()
        }
    }

    "BINARY length format with header round-trips using length-then-header wire order" {
        val binarySpec = FrameSpec(LengthFormat.BINARY, header = byteArrayOf(0x60, 0x00, 0x54, 0x03, 0x04))
        val server = NacTcpServer(
            NacServerConfig(port = 0, frameSpec = binarySpec),
            echoResponder(),
        )
        try {
            server.start()
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
                sock.soTimeout = 2_000
                val payload = byteArrayOf(0x30, 0x32, 0x31, 0x30, 0x77)
                sock.getOutputStream().apply {
                    write(FrameCodec.encode(payload, binarySpec)); flush()
                }
                readOneFrame(sock, binarySpec) shouldBe payload
            }
        } finally {
            server.stop()
        }
    }

    "BINARY mode without explicit header tolerates legacy TPDU+ISO8583 direct packet" {
        val seen = java.util.concurrent.atomic.AtomicReference<ByteArray>()
        val server = NacTcpServer(
            NacServerConfig(port = 0, frameSpec = FrameSpec(LengthFormat.BINARY)),
            NacResponder { req ->
                seen.set(req)
                byteArrayOf(0x41)
            },
        )
        try {
            server.start()
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
                sock.soTimeout = 2_000
                val isoPayload = byteArrayOf(0x01, 0x10, 0x20, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
                val legacyDirect = byteArrayOf(0x60, 0x00, 0x00, 0x05, 0x55) + isoPayload
                sock.getOutputStream().apply { write(legacyDirect); flush() }
                readOneFrame(sock, FrameSpec(LengthFormat.BINARY)) shouldBe byteArrayOf(0x41)
                seen.get() shouldBe isoPayload
            }
        } finally {
            server.stop()
        }
    }

    "sendToActiveClient with no peer returns NoActiveClient" {
        val server = NacTcpServer(NacServerConfig(port = 0), echoResponder())
        try {
            server.start()
            server.sendToActiveClient(byteArrayOf(0x30, 0x30)) shouldBe SendOutcome.NoActiveClient
        } finally {
            server.stop()
        }
    }

    "sendToActiveClient pushes bytes to the connected peer (BCD framed)" {
        val frameSpec = FrameSpec(LengthFormat.BCD)
        val server = NacTcpServer(NacServerConfig(port = 0), echoResponder())
        try {
            server.start()
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
                sock.soTimeout = 2_000

                // Wait for the server to register the active client. We probe by
                // sending a no-op echo first so the worker thread has a chance to
                // register itself before we test the unsolicited push.
                val ping = FrameCodec.encode(byteArrayOf(0x39, 0x39), frameSpec)
                sock.getOutputStream().apply { write(ping); flush() }
                readOneFrame(sock, frameSpec) shouldBe byteArrayOf(0x39, 0x39)

                val pushed = byteArrayOf(0x30, 0x38, 0x31, 0x30, 0x01)
                val outcome = server.sendToActiveClient(pushed)
                outcome.shouldBeInstanceOf<SendOutcome.Sent>()
                (outcome as SendOutcome.Sent).bytesWritten shouldBeGreaterThan pushed.size

                readOneFrame(sock, frameSpec) shouldBe pushed
            }
        } finally {
            server.stop()
        }
    }

    "closeActiveClient drops the current peer but keeps listening" {
        val frameSpec = FrameSpec(LengthFormat.BCD)
        val server = NacTcpServer(NacServerConfig(port = 0), echoResponder())
        try {
            server.start()
            Socket().use { firstSock ->
                firstSock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
                firstSock.soTimeout = 2_000
                val ping = FrameCodec.encode(byteArrayOf(0x39), frameSpec)
                firstSock.getOutputStream().apply { write(ping); flush() }
                readOneFrame(sock = firstSock, spec = frameSpec) shouldBe byteArrayOf(0x39)

                server.closeActiveClient() shouldBe true

                // First socket should now see EOF on next read.
                val firstStream = DataInputStream(firstSock.getInputStream())
                val sentinel = firstStream.read()
                sentinel shouldBe -1
            }

            // The listen socket is still alive — a second connection should be
            // accepted and serviced.
            Socket().use { secondSock ->
                secondSock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
                secondSock.soTimeout = 2_000
                val ping = FrameCodec.encode(byteArrayOf(0x42), frameSpec)
                secondSock.getOutputStream().apply { write(ping); flush() }
                readOneFrame(secondSock, frameSpec) shouldBe byteArrayOf(0x42)
            }
        } finally {
            server.stop()
        }
    }

    "closeActiveClient with no peer returns false" {
        val server = NacTcpServer(NacServerConfig(port = 0), echoResponder())
        try {
            server.start()
            server.closeActiveClient() shouldBe false
        } finally {
            server.stop()
        }
    }

    "onPeerConnected callback fires with the peer host/port after accept()" {
        // Surface the remote socket address so the UI can show "who connected"
        // in the Client field. The callback runs synchronously on the worker
        // thread before the read loop starts.
        val seen = java.util.concurrent.atomic.AtomicReference<Pair<String, Int>?>(null)
        val latch = java.util.concurrent.CountDownLatch(1)
        val server = NacTcpServer(
            NacServerConfig(port = 0),
            echoResponder(),
            onPeerConnected = { host, port ->
                seen.set(host to port)
                latch.countDown()
            },
        )
        try {
            server.start()
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", server.boundPort), 2_000)
                latch.await(2, java.util.concurrent.TimeUnit.SECONDS).shouldBeTrue()
                val (host, port) = seen.get()!!
                host.isNotBlank().shouldBeTrue()
                (port > 0).shouldBeTrue()
            }
        } finally {
            server.stop()
        }
    }
}) {
    private class TrustAllManager : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}

/** A responder that returns the request payload unchanged. */
private fun echoResponder(): NacResponder = NacResponder { it.copyOf() }

/** Reads one outer frame off [sock] using [spec] and returns the payload. */
private fun readOneFrame(sock: Socket, spec: FrameSpec): ByteArray {
    val din = DataInputStream(sock.getInputStream())
    val len = when (spec.lengthFormat) {
        LengthFormat.BCD -> {
            val buf = ByteArray(2); din.readFully(buf); bcdToInt(buf)
        }
        LengthFormat.ASCII -> {
            val buf = ByteArray(4); din.readFully(buf); String(buf, Charsets.US_ASCII).toInt()
        }
        LengthFormat.BINARY -> {
            val buf = ByteArray(2); din.readFully(buf)
            ((buf[0].toInt() and 0xFF) shl 8) or (buf[1].toInt() and 0xFF)
        }
        LengthFormat.NONE -> error("readOneFrame helper does not support NONE")
    }
    val headerLen = spec.header.size
    val headerBuf = ByteArray(headerLen)
    if (headerLen > 0) din.readFully(headerBuf)
    val payload = ByteArray(len)
    if (len > 0) din.readFully(payload)
    return payload
}

private fun bcdToInt(b: ByteArray): Int {
    val n0 = (b[0].toInt() ushr 4) and 0xF
    val n1 = b[0].toInt() and 0xF
    val n2 = (b[1].toInt() ushr 4) and 0xF
    val n3 = b[1].toInt() and 0xF
    return n0 * 1000 + n1 * 100 + n2 * 10 + n3
}

/**
 * Builds a single-entry KeyStore holding a fresh RSA-2048 key + self-signed
 * X.509 cert valid for one day, suitable for a TLS server socket. Password
 * is fixed because the KeyStore never escapes the test JVM.
 */
private fun generateSelfSignedKeyStore(): Pair<KeyStore, CharArray> {
    val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
    val kp = kpg.generateKeyPair()

    val now = System.currentTimeMillis()
    val notBefore = Date(now - 60_000L)
    val notAfter = Date(now + 24L * 60 * 60 * 1000)
    val subject = X500Principal("CN=pda-cross-test")
    val builder: X509v3CertificateBuilder = JcaX509v3CertificateBuilder(
        subject,
        BigInteger.valueOf(now),
        notBefore,
        notAfter,
        subject,
        kp.public,
    )
    val signer = JcaContentSignerBuilder("SHA256WithRSA").build(kp.private)
    val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))

    val pw = "changeit".toCharArray()
    val ks = KeyStore.getInstance("PKCS12").apply {
        load(null, pw)
        setKeyEntry("pda-cross", kp.private, pw, arrayOf<X509Certificate>(cert))
    }
    // Sanity check that KeyManagerFactory accepts what we built.
    KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).init(ks, pw)
    return ks to pw
}
