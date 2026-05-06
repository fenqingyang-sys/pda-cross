package cross.pda.app.socket

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicReference

/**
 * SocketClientRuntime — F19 Socket Client tests.
 *
 * The runtime is the production-side equivalent of `NacServerController`,
 * but for the *client* role (POS / debugger initiates the connection):
 *  - one TCP/UDP/TLS transport per instance,
 *  - a SharedFlow of lifecycle events (Connected / Sent / Received / Error / Disconnected),
 *  - an auto-reply chain (off / echo / script) that fires on every Received frame.
 *
 * Tests use a real loopback `ServerSocket` on an ephemeral port so we
 * exercise the actual Socket I/O — no mocks of the JDK socket layer. This
 * mirrors `NacServerControllerTest`'s integration approach.
 */
class SocketClientRuntimeTest : StringSpec({

    "tcp connect + send + receive surfaces ordered events on the SharedFlow" {
        val server = ServerSocket(0)
        val port = server.localPort
        // Server thread: accept once, read 4 bytes, write back 5 bytes.
        val serverThread = Thread {
            server.accept().use { peer ->
                val ins = peer.getInputStream()
                val out = peer.getOutputStream()
                val buf = ByteArray(4)
                var n = 0
                while (n < 4) {
                    val r = ins.read(buf, n, 4 - n)
                    if (r < 0) return@use
                    n += r
                }
                out.write(byteArrayOf(0x10, 0x20, 0x30, 0x40, 0x50))
                out.flush()
            }
        }.apply { isDaemon = true; start() }

        try {
            runBlocking {
                val rt = SocketClientRuntime(SocketConfig(host = "127.0.0.1", port = port))
                val collected = mutableListOf<SocketEvent>()
                val collector = launch {
                    rt.events.collect { collected.add(it) }
                }
                rt.connect() shouldBe true
                rt.isConnected shouldBe true
                rt.send(byteArrayOf(0x01, 0x02, 0x03, 0x04))
                // Wait until we receive a Received event.
                withTimeout(2_000) {
                    while (collected.none { it is SocketEvent.Received }) delay(20)
                }
                rt.close()
                withTimeout(2_000) {
                    while (collected.none { it is SocketEvent.Disconnected }) delay(20)
                }
                collector.cancel()

                collected.any { it is SocketEvent.Connected } shouldBe true
                collected.any { it is SocketEvent.Sent } shouldBe true
                val rx = collected.filterIsInstance<SocketEvent.Received>().first()
                rx.bytes shouldBe byteArrayOf(0x10, 0x20, 0x30, 0x40, 0x50)
                rt.isConnected shouldBe false
            }
        } finally {
            runCatching { server.close() }
            serverThread.join(2_000)
        }
    }

    "tcp connect to a closed port surfaces an Error event and stays disconnected" {
        // Bind, then close, so the port is almost certainly free + nothing listening.
        val tmp = ServerSocket(0)
        val deadPort = tmp.localPort
        tmp.close()

        runBlocking {
            val rt = SocketClientRuntime(
                SocketConfig(host = "127.0.0.1", port = deadPort, connectTimeoutMs = 500),
            )
            val collected = mutableListOf<SocketEvent>()
            val collector = launch { rt.events.collect { collected.add(it) } }
            val ok = rt.connect()
            ok shouldBe false
            rt.isConnected shouldBe false
            withTimeout(2_000) {
                while (collected.none { it is SocketEvent.Error }) delay(20)
            }
            collector.cancel()
            collected.any { it is SocketEvent.Error } shouldBe true
        }
    }

    "echo auto-reply mode writes received bytes back to the server" {
        val server = ServerSocket(0)
        val port = server.localPort
        val received = AtomicReference<ByteArray?>(null)
        val serverThread = Thread {
            server.accept().use { peer ->
                val out = peer.getOutputStream()
                // Server pushes a frame to client.
                out.write(byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte()))
                out.flush()
                // Then reads what client echoes back.
                val ins = peer.getInputStream()
                val buf = ByteArray(3)
                var n = 0
                while (n < 3) {
                    val r = ins.read(buf, n, 3 - n)
                    if (r < 0) return@use
                    n += r
                }
                received.set(buf)
            }
        }.apply { isDaemon = true; start() }

        try {
            runBlocking {
                val rt = SocketClientRuntime(
                    SocketConfig(host = "127.0.0.1", port = port, autoReply = AutoReplyMode.Echo),
                )
                val collector = launch { rt.events.collect { /* drain */ } }
                rt.connect() shouldBe true
                // Wait until the echo round-trip completes (server received echoed bytes).
                withTimeout(2_000) {
                    while (received.get() == null) delay(20)
                }
                rt.close()
                collector.cancel()
            }
        } finally {
            runCatching { server.close() }
            serverThread.join(2_000)
        }

        received.get() shouldBe byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
    }

    "script auto-reply with non-null result sends; null result skips" {
        val server = ServerSocket(0)
        val port = server.localPort
        // Two pushes: 0x01 (script returns null → no reply), 0x02 (returns 0xFF → reply).
        // Server reads at most one byte back to verify only the second triggered a send.
        val received = AtomicReference<ByteArray?>(null)
        val serverThread = Thread {
            server.accept().use { peer ->
                val out = peer.getOutputStream()
                out.write(byteArrayOf(0x01))
                out.flush()
                Thread.sleep(150) // let client process / decide not to reply
                out.write(byteArrayOf(0x02))
                out.flush()
                val ins = peer.getInputStream()
                val buf = ByteArray(1)
                val r = ins.read(buf)
                if (r > 0) received.set(buf.copyOf(r))
            }
        }.apply { isDaemon = true; start() }

        try {
            runBlocking {
                val handler: (ByteArray) -> ByteArray? = { bytes ->
                    if (bytes.isNotEmpty() && bytes[0] == 0x02.toByte()) byteArrayOf(0xFF.toByte()) else null
                }
                val rt = SocketClientRuntime(
                    SocketConfig(
                        host = "127.0.0.1",
                        port = port,
                        autoReply = AutoReplyMode.Script(handler),
                    ),
                )
                val collector = launch { rt.events.collect { /* drain */ } }
                rt.connect() shouldBe true
                withTimeout(2_000) {
                    while (received.get() == null) delay(20)
                }
                rt.close()
                collector.cancel()
            }
        } finally {
            runCatching { server.close() }
            serverThread.join(2_000)
        }

        received.get() shouldBe byteArrayOf(0xFF.toByte())
    }

    "close drops isConnected to false and is idempotent" {
        val server = ServerSocket(0)
        val port = server.localPort
        val serverThread = Thread {
            // Accept and just hold the socket open until client closes.
            server.accept().use { peer ->
                runCatching { peer.getInputStream().read() }
            }
        }.apply { isDaemon = true; start() }

        try {
            runBlocking {
                val rt = SocketClientRuntime(SocketConfig(host = "127.0.0.1", port = port))
                rt.connect() shouldBe true
                rt.isConnected shouldBe true
                rt.close()
                rt.isConnected shouldBe false
                rt.close() // idempotent
                rt.isConnected shouldBe false
            }
        } finally {
            runCatching { server.close() }
            serverThread.join(2_000)
        }
    }

    "udp transport sends a datagram and receives a reply" {
        val sock = java.net.DatagramSocket(0)
        val port = sock.localPort
        val replyDelivered = java.util.concurrent.CountDownLatch(1)
        val serverThread = Thread {
            try {
                val buf = ByteArray(64)
                val pkt = java.net.DatagramPacket(buf, buf.size)
                sock.receive(pkt)
                // Echo bytes back to whoever sent them.
                val reply = java.net.DatagramPacket(
                    pkt.data, pkt.length, pkt.address, pkt.port,
                )
                sock.send(reply)
                replyDelivered.countDown()
            } catch (_: Exception) {
                // socket closed by test
            }
        }.apply { isDaemon = true; start() }

        try {
            runBlocking {
                val rt = SocketClientRuntime(
                    SocketConfig(
                        host = "127.0.0.1",
                        port = port,
                        transport = SocketTransport.Udp,
                    ),
                )
                val collected = mutableListOf<SocketEvent>()
                val collector = launch { rt.events.collect { collected.add(it) } }
                rt.connect() shouldBe true
                rt.send(byteArrayOf(0x55, 0x66))
                replyDelivered.await(2, java.util.concurrent.TimeUnit.SECONDS) shouldBe true
                withTimeout(2_000) {
                    while (collected.none { it is SocketEvent.Received }) delay(20)
                }
                rt.close()
                collector.cancel()
                val rx = collected.filterIsInstance<SocketEvent.Received>().first()
                rx.bytes shouldBe byteArrayOf(0x55, 0x66)
            }
        } finally {
            runCatching { sock.close() }
            serverThread.join(2_000)
        }
    }
})
