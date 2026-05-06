package cross.pda.app.proxy

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.seconds

/**
 * Integration test for [ProxyForwarder] driven through real loopback
 * sockets. Boots a small in-process echo / sink server as the upstream
 * "right" peer, points a [ProxyForwarder] at it, then has a client
 * connect to the proxy's "left" listen socket and exercises the
 * forwarding paths covered by the V11 spec.
 */
class ProxyForwarderTest : StringSpec({

    fun freePort(): Int = ServerSocket(0).use { it.localPort }

    fun runProxyTest(block: suspend CoroutineScope.() -> Unit) = runBlocking {
        withTimeout(15.seconds) { block() }
    }

    "ProxyFlags exposes all 10 advanced boolean toggles" {
        val flags = ProxyFlags(
            checkBitmap = true,
            isLeftNoRsp = true,
            leftBcdLength = true,
            leftIsNacFormat = true,
            leftNoLength = true,
            leftNoRsp = true,
            leftSkipLength = true,
            rightBcdLength = true,
            rightCloseAfterRecv = true,
            rightNoLength = true,
        )
        flags.checkBitmap shouldBe true
        flags.isLeftNoRsp shouldBe true
        flags.leftBcdLength shouldBe true
        flags.leftIsNacFormat shouldBe true
        flags.leftNoLength shouldBe true
        flags.leftNoRsp shouldBe true
        flags.leftSkipLength shouldBe true
        flags.rightBcdLength shouldBe true
        flags.rightCloseAfterRecv shouldBe true
        flags.rightNoLength shouldBe true
        val defaults = ProxyFlags()
        defaults.checkBitmap shouldBe false
        defaults.isLeftNoRsp shouldBe false
        defaults.leftBcdLength shouldBe false
        defaults.leftIsNacFormat shouldBe false
        defaults.leftNoLength shouldBe false
        defaults.leftNoRsp shouldBe false
        defaults.leftSkipLength shouldBe false
        defaults.rightBcdLength shouldBe false
        defaults.rightCloseAfterRecv shouldBe false
        defaults.rightNoLength shouldBe false
    }

    "L->R then R->L: bytes flow through the forwarder and an echo upstream returns them" {
        runProxyTest {
            val rightPort = freePort()
            val leftPort = freePort()
            val echo = startEchoServer(rightPort)
            try {
                val captured = CopyOnWriteArrayList<ProxyEvent>()
                val fwd = ProxyForwarder(
                    ProxyConfig(
                        leftListenPort = leftPort,
                        rightHost = "127.0.0.1",
                        rightPort = rightPort,
                        flags = ProxyFlags(),
                    ),
                )
                val collector: Job = launch(Dispatchers.IO) {
                    fwd.events.collect { captured.add(it) }
                }
                val server: Job = launch(Dispatchers.IO) { fwd.start() }
                try {
                    awaitListening(captured, leftPort)
                    Socket().use { client ->
                        client.connect(InetSocketAddress("127.0.0.1", leftPort), 2_000)
                        client.outputStream.write("hello".toByteArray())
                        client.outputStream.flush()
                        val buf = ByteArray(5)
                        val n = client.inputStream.read(buf)
                        n shouldBe 5
                        String(buf, 0, n) shouldBe "hello"
                    }
                    awaitEvent<ProxyEvent.L2R>(captured)
                    awaitEvent<ProxyEvent.R2L>(captured)
                    val l2r = captured.filterIsInstance<ProxyEvent.L2R>().first()
                    String(l2r.bytes) shouldBe "hello"
                    val r2l = captured.filterIsInstance<ProxyEvent.R2L>().first()
                    String(r2l.bytes) shouldBe "hello"
                } finally {
                    fwd.stop()
                    server.cancel()
                    collector.cancel()
                }
            } finally {
                echo.close()
            }
        }
    }

    "noResponse=true: forwarder closes after L->R without waiting for upstream reply" {
        runProxyTest {
            val rightPort = freePort()
            val leftPort = freePort()
            val sink = startSinkServer(rightPort)
            try {
                val captured = CopyOnWriteArrayList<ProxyEvent>()
                val fwd = ProxyForwarder(
                    ProxyConfig(
                        leftListenPort = leftPort,
                        rightHost = "127.0.0.1",
                        rightPort = rightPort,
                        flags = ProxyFlags(leftNoRsp = true),
                    ),
                )
                val collector: Job = launch(Dispatchers.IO) {
                    fwd.events.collect { captured.add(it) }
                }
                val server: Job = launch(Dispatchers.IO) { fwd.start() }
                try {
                    awaitListening(captured, leftPort)
                    Socket().use { client ->
                        client.connect(InetSocketAddress("127.0.0.1", leftPort), 2_000)
                        client.outputStream.write("ping".toByteArray())
                        client.outputStream.flush()
                        client.soTimeout = 3_000
                        val n = client.inputStream.read(ByteArray(8))
                        n shouldBe -1
                    }
                    awaitEvent<ProxyEvent.L2R>(captured)
                } finally {
                    fwd.stop()
                    server.cancel()
                    collector.cancel()
                }
            } finally {
                sink.close()
            }
        }
    }

    "oneTransaction=true: forwarder closes the client connection after one full L->R + R->L cycle" {
        runProxyTest {
            val rightPort = freePort()
            val leftPort = freePort()
            val echo = startEchoServer(rightPort)
            try {
                val captured = CopyOnWriteArrayList<ProxyEvent>()
                val fwd = ProxyForwarder(
                    ProxyConfig(
                        leftListenPort = leftPort,
                        rightHost = "127.0.0.1",
                        rightPort = rightPort,
                        flags = ProxyFlags(rightCloseAfterRecv = true),
                    ),
                )
                val collector: Job = launch(Dispatchers.IO) {
                    fwd.events.collect { captured.add(it) }
                }
                val server: Job = launch(Dispatchers.IO) { fwd.start() }
                try {
                    awaitListening(captured, leftPort)
                    Socket().use { client ->
                        client.connect(InetSocketAddress("127.0.0.1", leftPort), 2_000)
                        client.outputStream.write("hi".toByteArray())
                        client.outputStream.flush()
                        client.soTimeout = 3_000
                        val firstBuf = ByteArray(2)
                        val n1 = client.inputStream.read(firstBuf)
                        n1 shouldBe 2
                        String(firstBuf) shouldBe "hi"
                        val n2 = client.inputStream.read(ByteArray(8))
                        n2 shouldBe -1
                    }
                    awaitEvent<ProxyEvent.L2R>(captured)
                    awaitEvent<ProxyEvent.R2L>(captured)
                } finally {
                    fwd.stop()
                    server.cancel()
                    collector.cancel()
                }
            } finally {
                echo.close()
            }
        }
    }

    "stop() emits Stopped and releases the listen port" {
        runProxyTest {
            val rightPort = freePort()
            val leftPort = freePort()
            val echo = startEchoServer(rightPort)
            try {
                val captured = CopyOnWriteArrayList<ProxyEvent>()
                val fwd = ProxyForwarder(
                    ProxyConfig(
                        leftListenPort = leftPort,
                        rightHost = "127.0.0.1",
                        rightPort = rightPort,
                        flags = ProxyFlags(),
                    ),
                )
                val collector: Job = launch(Dispatchers.IO) {
                    fwd.events.collect { captured.add(it) }
                }
                val server: Job = launch(Dispatchers.IO) { fwd.start() }
                awaitListening(captured, leftPort)
                fwd.stop()
                awaitEvent<ProxyEvent.Stopped>(captured)
                ServerSocket(leftPort).close()
                server.cancel()
                collector.cancel()
            } finally {
                echo.close()
            }
        }
    }
})

// ---- Helpers ----------------------------------------------------------

private inline fun <reified T : ProxyEvent> awaitEvent(
    captured: List<ProxyEvent>,
    timeoutMs: Long = 5_000,
) {
    val start = System.currentTimeMillis()
    while (System.currentTimeMillis() - start < timeoutMs) {
        if (captured.any { it is T }) return
        Thread.sleep(20)
    }
    error("Timed out waiting for ${T::class.simpleName}; got ${captured.map { it::class.simpleName }}")
}

private fun awaitListening(captured: List<ProxyEvent>, port: Int, timeoutMs: Long = 3_000) {
    val start = System.currentTimeMillis()
    while (System.currentTimeMillis() - start < timeoutMs) {
        if (captured.any { it is ProxyEvent.Listening && it.port == port }) return
        Thread.sleep(20)
    }
    error("ProxyForwarder did not start listening on $port; events=$captured")
}

/** Tiny echo server: accepts repeatedly, echoes input back until EOF. */
private fun startEchoServer(port: Int): ServerSocket {
    val srv = ServerSocket()
    srv.reuseAddress = true
    srv.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), port))
    Thread({
        try {
            while (!srv.isClosed) {
                val s = try {
                    srv.accept()
                } catch (_: IOException) {
                    return@Thread
                }
                Thread({
                    s.use { sock ->
                        val ins = sock.getInputStream()
                        val outs = sock.getOutputStream()
                        val buf = ByteArray(4096)
                        while (true) {
                            val n = try {
                                ins.read(buf)
                            } catch (_: IOException) {
                                return@use
                            }
                            if (n <= 0) return@use
                            outs.write(buf, 0, n)
                            outs.flush()
                        }
                    }
                }, "test-echo-worker").apply { isDaemon = true }.start()
            }
        } catch (_: IOException) {
        }
    }, "test-echo-acceptor").apply { isDaemon = true }.start()
    return srv
}

/** Sink server: accepts and consumes input but never replies. */
private fun startSinkServer(port: Int): ServerSocket {
    val srv = ServerSocket()
    srv.reuseAddress = true
    srv.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), port))
    Thread({
        try {
            while (!srv.isClosed) {
                val s = try {
                    srv.accept()
                } catch (_: IOException) {
                    return@Thread
                }
                Thread({
                    s.use { sock ->
                        val ins = sock.getInputStream()
                        val buf = ByteArray(4096)
                        while (true) {
                            val n = try {
                                ins.read(buf)
                            } catch (_: IOException) {
                                return@use
                            }
                            if (n <= 0) return@use
                        }
                    }
                }, "test-sink-worker").apply { isDaemon = true }.start()
            }
        } catch (_: IOException) {
        }
    }, "test-sink-acceptor").apply { isDaemon = true }.start()
    return srv
}
