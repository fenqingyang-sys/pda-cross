package cross.pda.transport

import cross.pda.nac.FrameCodec
import cross.pda.nac.FrameSpec
import cross.pda.nac.LengthFormat
import cross.pda.nac.NacResponder
import cross.pda.nac.AutoDisabledException
import cross.pda.nac.NoMatchException
import cross.pda.nac.log.NacDiag
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket

/**
 * NAC host simulator TCP/SSL server. Listens for POS connections, decodes
 * each request frame using the configured [FrameSpec], delegates to a
 * pluggable [NacResponder] for the reply payload, and writes the reply
 * back wrapped in the same frame format.
 *
 * Mirrors reports/12 §3 ("Listen / Receive / Auto Response") at the
 * transport layer. Higher-level concerns (rule matching, ARQC, plugins)
 * live in the responder implementation.
 *
 * Threading model:
 *  - one acceptor thread runs `accept()` in a tight loop;
 *  - one cached executor handles each accepted connection on its own
 *    worker thread;
 *  - [stop] interrupts and joins everything; it is safe to call from any
 *    thread, including the JVM shutdown hook.
 *
 * @param config    listen-side configuration; see [NacServerConfig].
 * @param responder strategy that turns a request payload into a reply
 *                  payload. Called on the worker thread.
 * @param onPeerConnected optional callback fired once per accepted peer
 *                  with the resolved remote host (IP literal or hostname)
 *                  and remote port. Invoked synchronously on the worker
 *                  thread before the read loop starts. The UI uses this
 *                  to display the remote address of the connected POS.
 *                  Listener errors are swallowed — callbacks must not
 *                  break the accept loop.
 * @param onClientClosed optional callback fired when the active peer
 *                  disconnects naturally (EOF, idle timeout, read/write
 *                  failure, one-transaction completion). Operator-driven
 *                  close and server shutdown clear the active handle first
 *                  so callers can emit exactly one close event themselves.
 * @param idleTimeoutMillisOverride **internal**. Tests pass a sub-second
 *                  override here so they don't have to wait the
 *                  config-default 60s. Production code leaves this null
 *                  and the value comes from [NacServerConfig.idleTimeoutSeconds].
 */
class NacTcpServer(
    private val config: NacServerConfig,
    private val responder: NacResponder,
    private val onPeerConnected: ((host: String, port: Int) -> Unit)? = null,
    private val onClientClosed: (() -> Unit)? = null,
    internal val idleTimeoutMillisOverride: Long? = null,
) {
    init {
        require(config.frameSpec.lengthFormat != LengthFormat.NONE) {
            "NacTcpServer requires a length-prefixed frame format; got NONE. " +
                "Switch FrameSpec to BCD or ASCII (see reports/12 §4.3)."
        }
        require(config.idleTimeoutSeconds > 0) {
            "idleTimeoutSeconds must be positive, got ${config.idleTimeoutSeconds}"
        }
        require(config.port in 0..65_535) {
            "port must be 0..65535, got ${config.port}"
        }
    }

    private val running = AtomicBoolean(false)
    // CopyOnWriteArraySet gives snapshot-safe iteration in stop() while
    // worker threads are concurrently removing themselves on disconnect.
    private val activeSockets: MutableSet<Socket> = CopyOnWriteArraySet()

    /**
     * The most recently accepted client. Updated by [handleClient] on
     * entry and cleared on exit. `null` while no peer is connected.
     *
     * Holds an [ActiveClient] that bundles the socket with its output
     * stream + a per-client write lock. The lock guarantees that an
     * unsolicited [sendToActiveClient] write cannot interleave with the
     * responder writing a normal reply on the worker thread.
     *
     * `AtomicReference` (vs `@Volatile var`) so swap-on-accept is a
     * single CAS rather than a guarded field — keeps the multi-client
     * race surface small without introducing a mutex on the hot path.
     */
    private val activeClient = AtomicReference<ActiveClient?>(null)

    private data class ActiveClient(
        val socket: Socket,
        val output: OutputStream,
        val writeLock: Any = Any(),
    )

    private data class ReadFrameResult(
        val bytes: ByteArray,
        val alreadyPayload: Boolean = false,
    )

    private var serverSocket: ServerSocket? = null
    private var acceptorThread: Thread? = null
    private var workers: ExecutorService? = null

    /**
     * Bound port. Available only after [start]; before that, returns -1.
     * After [stop], the cached value is kept so callers can log it.
     */
    @Volatile
    var boundPort: Int = -1
        private set

    private val idleTimeoutMillis: Int
        get() {
            val raw = idleTimeoutMillisOverride
                ?: (config.idleTimeoutSeconds.toLong() * 1_000L)
            // Clamp to Int range; sub-second overrides become small ints
            // which Socket.setSoTimeout supports natively.
            return raw.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
        }

    /**
     * Bind, start accepting, and return immediately. The accept loop runs
     * on a daemon background thread until [stop] is called.
     *
     * Calling [start] more than once without an intervening [stop] throws.
     */
    fun start() {
        check(running.compareAndSet(false, true)) {
            "NacTcpServer already started; call stop() before start()."
        }
        val socket = try {
            openServerSocket()
        } catch (t: Throwable) {
            running.set(false)
            throw t
        }
        serverSocket = socket
        boundPort = socket.localPort

        // Cached pool: spawn-on-demand, reuse idle threads, daemons so
        // they don't keep the JVM alive on shutdown hook paths.
        val pool = Executors.newCachedThreadPool { r ->
            Thread(r, "nac-tcp-worker").apply { isDaemon = true }
        }
        workers = pool

        val accept = Thread({ runAcceptLoop(socket, pool) }, "nac-tcp-acceptor")
        accept.isDaemon = true
        acceptorThread = accept
        accept.start()
    }

    /**
     * Close the listening socket, close all live client sockets, and join
     * the worker pool. Safe to call from any thread; idempotent (a second
     * call is a no-op).
     */
    fun stop() {
        if (!running.compareAndSet(true, false)) return

        // 1. Close listening socket — unblocks the acceptor's accept().
        try {
            serverSocket?.close()
        } catch (_: IOException) {
            // best-effort: socket may already be closed.
        }

        // 2. Close all live client sockets — unblocks workers stuck on read.
        activeClient.getAndSet(null)
        // Use ArrayList(coll) (which delegates to COW#toArray — an atomic
        // snapshot) instead of stdlib toList(): the latter combines
        // COW#size with a fresh iterator, and a worker that removes itself
        // between those two reads makes the iterator's hasNext lie about
        // the remaining element count → NoSuchElementException.
        val snapshot = ArrayList(activeSockets)
        for (s in snapshot) {
            try {
                s.close()
            } catch (_: IOException) {
                // best-effort.
            }
        }
        activeSockets.clear()

        // 3. Join acceptor thread.
        acceptorThread?.let {
            it.interrupt()
            it.join(2_000)
        }
        acceptorThread = null

        // 4. Shut down worker pool.
        workers?.let { pool ->
            pool.shutdownNow()
            try {
                pool.awaitTermination(2, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        workers = null
        serverSocket = null
    }

    // ---- internals ---------------------------------------------------------

    private fun openServerSocket(): ServerSocket {
        val ssl = config.ssl
        return if (ssl == null) {
            ServerSocket(config.port)
        } else {
            buildSslServerSocket(ssl)
        }
    }

    private fun buildSslServerSocket(ssl: SslConfig): SSLServerSocket {
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(ssl.keyStore, ssl.keyStorePassword)
        // No explicit TrustManager: rely on JVM defaults. mTLS callers who
        // need a custom truststore should layer it onto the JVM's
        // javax.net.ssl.trustStore property — keeps SslConfig minimal.
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(kmf.keyManagers, null, java.security.SecureRandom())
        val factory = ctx.serverSocketFactory
        val sock = factory.createServerSocket(config.port) as SSLServerSocket
        if (ssl.clientAuth) sock.needClientAuth = true
        return sock
    }

    private fun runAcceptLoop(socket: ServerSocket, pool: ExecutorService) {
        while (running.get() && !socket.isClosed) {
            val client: Socket = try {
                socket.accept()
            } catch (_: SocketException) {
                // Listening socket was closed — normal shutdown path.
                break
            } catch (_: IOException) {
                // Other I/O failure on accept; bail out of the loop.
                break
            }
            activeSockets.add(client)
            try {
                pool.execute { handleClient(client) }
            } catch (re: java.util.concurrent.RejectedExecutionException) {
                // Pool already shut down (stop() raced). Close the socket.
                activeSockets.remove(client)
                try { client.close() } catch (_: IOException) { /* best-effort */ }
            }
        }
    }

    private fun handleClient(client: Socket) {
        val handle = ActiveClient(client, client.getOutputStream())
        activeClient.set(handle)
        notifyPeerConnected(client)
        try {
            client.soTimeout = idleTimeoutMillis
            val input = DataInputStream(client.getInputStream())
            val output = handle.output

            while (running.get() && !client.isClosed) {
                val request = try {
                    val frame = readOneFrame(input, config.frameSpec)
                    if (frame == null) {
                        NacDiag.log("Server", "EOF on read; breaking loop")
                        break // EOF
                    }
                    frame
                } catch (_: InterruptedIOException) {
                    // soTimeout fired with no bytes read — idle timeout.
                    NacDiag.log("Server", "idleTimeout fired; breaking loop")
                    break
                } catch (_: EOFException) {
                    // Peer closed mid-frame; treat as disconnect.
                    NacDiag.log("Server", "peer closed mid-frame; breaking loop")
                    break
                } catch (e: IOException) {
                    NacDiag.log("Server", "IOException on read ${e.javaClass.simpleName}: ${e.message}; breaking loop")
                    break
                }

                NacDiag.log("Server", "FRAME-IN size=${request.size} hex=${NacDiag.hex(request)}")
                val responsePayload = try {
                    responder.respond(request)
                } catch (e: NoMatchException) {
                    NacDiag.log("Server", "caught NoMatchException mti=${e.mti} -> ${if (config.oneTxn) "break" else "continue"}")
                    // No rule matched: PDA logs "No response rule defined,
                    // skipping process." (reports/16 §8 / reports/12 §5.1)
                    // and keeps the connection open for the next request.
                    // We do *not* write back and we do *not* close — the UI
                    // sees a NoMatch event via NacAutoResponder; the wire
                    // peer simply waits or sends another request.
                    if (config.oneTxn) break else continue
                } catch (e: AutoDisabledException) {
                    NacDiag.log("Server", "caught AutoDisabledException mti=${e.mti} -> ${if (config.oneTxn) "break" else "continue"}")
                    // User has Auto off — drop request silently, mirror the
                    // NoMatch path. UI gets a NacResponderEvent.Skipped
                    // event via the onEvent callback.
                    if (config.oneTxn) break else continue
                } catch (e: Exception) {
                    NacDiag.log("Server", "caught ${e.javaClass.simpleName}: ${e.message}; closing connection")
                    // Other responder failures (parse, generate, pack) keep
                    // the close-on-throw behaviour: a wedged worker must
                    // not be allowed to keep replying garbage.
                    break
                }
                val responseFrame = FrameCodec.encode(responsePayload, config.frameSpec)
                try {
                    synchronized(handle.writeLock) {
                        output.write(responseFrame)
                        output.flush()
                    }
                    NacDiag.log("Server", "FRAME-OUT size=${responseFrame.size} hex=${NacDiag.hex(responseFrame)}")
                } catch (e: IOException) {
                    NacDiag.log("Server", "FRAME-OUT-FAIL ${e.javaClass.simpleName}: ${e.message}; breaking loop")
                    break
                }

                if (config.oneTxn) break
            }
        } finally {
            val wasActive = activeClient.compareAndSet(handle, null)
            activeSockets.remove(client)
            try { client.close() } catch (_: IOException) { /* best-effort */ }
            if (wasActive) notifyClientClosed()
        }
    }

    /**
     * Resolve the peer's remote host (IP literal — `hostAddress` skips
     * reverse-DNS so we don't block the worker on a broken resolver) and
     * port, then hand them to [onPeerConnected]. Listener errors are
     * swallowed: a buggy subscriber must not break the accept loop.
     */
    private fun notifyPeerConnected(client: Socket) {
        val cb = onPeerConnected ?: return
        val host = client.inetAddress?.hostAddress ?: return
        val port = client.port
        try {
            cb(host, port)
        } catch (_: Throwable) {
            // best-effort: subscriber bugs are not the server's problem.
        }
    }

    private fun notifyClientClosed() {
        val cb = onClientClosed ?: return
        try {
            cb()
        } catch (_: Throwable) {
            // best-effort: subscriber bugs are not the server's problem.
        }
    }

    /**
     * Reads exactly one outer frame off [input] using [spec]'s length +
     * length-prefix conventions, then hands the assembled bytes to
     * [FrameCodec.decode] for validation. Returns the inner payload, or
     * `null` if the stream ended cleanly before any frame began.
     */
    private fun readOneFrame(input: DataInputStream, spec: FrameSpec): ByteArray? {
        val frame = readFrameBytes(input, spec) ?: return null
        return if (frame.alreadyPayload) frame.bytes else FrameCodec.decode(frame.bytes, spec).payload
    }

    private fun readFrameBytes(input: DataInputStream, spec: FrameSpec): ReadFrameResult? {
        // 1. Length prefix: clean EOF on the first byte means the peer hung
        //    up between transactions, which is fine.
        val (lenBytes, payloadLen) = when (spec.lengthFormat) {
            LengthFormat.BCD -> {
                val buf = ByteArray(2)
                val first = input.read()
                if (first == -1) return null
                buf[0] = first.toByte()
                input.readFully(buf, 1, 1)
                buf to bcdToInt(buf)
            }
            LengthFormat.ASCII -> {
                val buf = ByteArray(4)
                val first = input.read()
                if (first == -1) return null
                buf[0] = first.toByte()
                input.readFully(buf, 1, 3)
                buf to asciiToInt(buf)
            }
            LengthFormat.BINARY -> {
                val buf = ByteArray(2)
                val first = input.read()
                if (first == -1) return null
                buf[0] = first.toByte()
                input.readFully(buf, 1, 1)
                if (spec.header.isEmpty() && (buf[0].toInt() and 0xFF) == 0x60) {
                    val probe = ByteArray(5)
                    input.readFully(probe)
                    val candidate = buf + probe
                    if (looksLikeLegacyTpduPrefixed(candidate)) {
                        val full = readLegacyDirectPacket(input, candidate)
                        return ReadFrameResult(
                            bytes = full.copyOfRange(LEGACY_TPDU_BYTES, full.size),
                            alreadyPayload = true,
                        )
                    }
                    val payloadLen = ((buf[0].toInt() and 0xFF) shl 8) or (buf[1].toInt() and 0xFF)
                    val payload = ByteArray(payloadLen)
                    val copied = minOf(probe.size, payloadLen)
                    if (copied > 0) probe.copyInto(payload, destinationOffset = 0, startIndex = 0, endIndex = copied)
                    if (payloadLen > copied) input.readFully(payload, copied, payloadLen - copied)
                    return ReadFrameResult(bytes = buf + payload)
                }
                buf to (((buf[0].toInt() and 0xFF) shl 8) or (buf[1].toInt() and 0xFF))
            }
            LengthFormat.NONE -> {
                // Guarded by the init { } require() above. Reaching here
                // would be a bug in the class.
                error("unreachable: NONE rejected at construction")
            }
        }

        // 2. Header.
        val header = if (spec.header.isNotEmpty()) {
            ByteArray(spec.header.size).also { input.readFully(it) }
        } else {
            ByteArray(0)
        }

        // 3. Payload.
        val payload = ByteArray(payloadLen)
        if (payloadLen > 0) input.readFully(payload)

        // 4. Reassemble for FrameCodec.decode (single source of truth on
        //    bounds / digit validation).
        val out = ByteArray(header.size + lenBytes.size + payload.size)
        var offset = 0
        lenBytes.copyInto(out, offset); offset += lenBytes.size
        header.copyInto(out, offset); offset += header.size
        payload.copyInto(out, offset)
        return ReadFrameResult(bytes = out)
    }

    private fun looksLikeLegacyTpduPrefixed(bytes: ByteArray): Boolean {
        if (bytes.size < LEGACY_TPDU_BYTES + 2) return false
        if ((bytes[0].toInt() and 0xFF) != 0x60) return false
        return isBcdByte(bytes[LEGACY_TPDU_BYTES].toInt() and 0xFF) &&
            isBcdByte(bytes[LEGACY_TPDU_BYTES + 1].toInt() and 0xFF)
    }

    private fun isBcdByte(value: Int): Boolean =
        ((value ushr 4) and 0x0F) <= 9 && (value and 0x0F) <= 9

    private fun readLegacyDirectPacket(input: DataInputStream, prefix: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(prefix.size + 64)
        out.write(prefix)
        var quietPolls = 0
        while (quietPolls < LEGACY_PACKET_QUIET_POLLS) {
            val available = input.available()
            if (available > 0) {
                val buf = ByteArray(available)
                input.readFully(buf)
                out.write(buf)
                quietPolls = 0
                continue
            }
            try {
                Thread.sleep(LEGACY_PACKET_POLL_MILLIS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
            quietPolls++
        }
        return out.toByteArray()
    }

    /**
     * Push [bytes] to the currently connected client, wrapping them in
     * the configured [FrameSpec] (length prefix + optional header).
     *
     * Returns:
     *  - [SendOutcome.NoActiveClient] when no peer is connected
     *  - [SendOutcome.Sent] with the wire-bytes count after a successful
     *    `write + flush`
     *  - [SendOutcome.WriteFailed] when the socket throws (network down,
     *    SSL handshake mid-flight, peer reset)
     *
     * Thread-safe: serialises against the per-client write lock so an
     * unsolicited push cannot interleave with the responder writing a
     * normal reply.
     *
     * Used by the UI's manual `Send` button (Dialog 134 control 1024).
     */
    fun sendToActiveClient(bytes: ByteArray): SendOutcome {
        val handle = activeClient.get() ?: return SendOutcome.NoActiveClient
        val framed = FrameCodec.encode(bytes, config.frameSpec)
        return try {
            synchronized(handle.writeLock) {
                handle.output.write(framed)
                handle.output.flush()
            }
            SendOutcome.Sent(framed.size)
        } catch (t: IOException) {
            SendOutcome.WriteFailed(t)
        }
    }

    /**
     * Close the currently connected client, if any, leaving the listen
     * socket and accept loop intact. Mirrors PDA Close button (1020):
     * `0x42cf40` only kills the per-client socket, not the listener.
     *
     * Returns `true` when a peer was closed, `false` when no peer was
     * connected (UI uses this to decide whether to flash a status hint).
     */
    fun closeActiveClient(): Boolean {
        val handle = activeClient.getAndSet(null) ?: return false
        try {
            handle.socket.close()
        } catch (_: IOException) {
            // best-effort
        }
        activeSockets.remove(handle.socket)
        return true
    }

    private companion object {
        const val LEGACY_TPDU_BYTES = 5
        const val LEGACY_PACKET_POLL_MILLIS = 10L
        const val LEGACY_PACKET_QUIET_POLLS = 3

        private fun bcdToInt(b: ByteArray): Int {
            val n0 = (b[0].toInt() ushr 4) and 0xF
            val n1 = b[0].toInt() and 0xF
            val n2 = (b[1].toInt() ushr 4) and 0xF
            val n3 = b[1].toInt() and 0xF
            // Defer digit-range validation to FrameCodec.decode; if a nibble
            // is >9 the assembled frame round-trip will throw and the
            // worker exits cleanly.
            return (n0 and 0xF) * 1000 + (n1 and 0xF) * 100 +
                (n2 and 0xF) * 10 + (n3 and 0xF)
        }

        private fun asciiToInt(b: ByteArray): Int {
            var v = 0
            for (i in 0 until 4) {
                val ch = b[i].toInt() and 0xFF
                if (ch in 0x30..0x39) {
                    v = v * 10 + (ch - 0x30)
                } else {
                    // Same comment as bcdToInt: let FrameCodec validate.
                    return 0
                }
            }
            return v
        }
    }
}
