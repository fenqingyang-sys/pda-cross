package cross.pda.app.proxy

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicReference

/**
 * Configuration for one [ProxyForwarder] instance.
 *
 * @property leftListenPort TCP port the forwarder binds on the local
 *   loopback / wildcard address; clients (e.g. POS terminals) connect
 *   here. `0` lets the OS assign a port.
 * @property rightHost Upstream host the forwarder dials for each new
 *   left-side client connection.
 * @property rightPort Upstream TCP port matching [rightHost].
 * @property flags 10 advanced boolean toggles mirroring
 *   `ProxyPageParam.Snapshot`. Each flag corresponds to a chip in the
 *   Proxy page Advanced row; the forwarder reads them on every txn.
 * @property connectTimeoutMs Upstream connect timeout. Surfaces as a
 *   [ProxyEvent.Error] event if the right peer is unreachable.
 */
data class ProxyConfig(
    val leftListenPort: Int,
    val rightHost: String,
    val rightPort: Int,
    val flags: ProxyFlags,
    val connectTimeoutMs: Int = 5_000,
)

/**
 * 10 advanced boolean flags lifted from `BMI.dmp` page=5. Names match
 * `ProxyPageParam.Snapshot` 1:1 so the DAO and UI can hand a [ProxyFlags]
 * straight in without an adapter.
 *
 * Today only [leftNoRsp] and [rightCloseAfterRecv] alter the wire path
 * (V11 §6.3 "no rsp" + "one txn"). The other 8 are accepted and round-
 * tripped so the on-disk `t_paramitem` row keeps every chip the user
 * checked; pretty-printing / NAC framing wiring lands in a follow-up
 * once the framing helpers exist on the codec side.
 */
data class ProxyFlags(
    val checkBitmap: Boolean = false,
    val isLeftNoRsp: Boolean = false,
    val leftBcdLength: Boolean = false,
    val leftIsNacFormat: Boolean = false,
    val leftNoLength: Boolean = false,
    val leftNoRsp: Boolean = false,
    val leftSkipLength: Boolean = false,
    val rightBcdLength: Boolean = false,
    val rightCloseAfterRecv: Boolean = false,
    val rightNoLength: Boolean = false,
)

/**
 * Lifecycle / wire events emitted by [ProxyForwarder.events]. The UI
 * observes this flow to populate the connection bar + wire log.
 */
sealed interface ProxyEvent {
    /** Emitted once after the listen socket is bound and accepting. */
    data class Listening(val port: Int) : ProxyEvent

    /** A new left-side client just connected; [remote] is `host:port`. */
    data class ClientConnected(val remote: String) : ProxyEvent

    /** Bytes flowed from the left-side client to the right upstream. */
    data class L2R(val bytes: ByteArray) : ProxyEvent {
        override fun equals(other: Any?): Boolean =
            other is L2R && bytes.contentEquals(other.bytes)
        override fun hashCode(): Int = bytes.contentHashCode()
    }

    /** Bytes flowed from the right upstream back to the left client. */
    data class R2L(val bytes: ByteArray) : ProxyEvent {
        override fun equals(other: Any?): Boolean =
            other is R2L && bytes.contentEquals(other.bytes)
        override fun hashCode(): Int = bytes.contentHashCode()
    }

    /** Non-fatal error during accept / dial / forward. */
    data class Error(val msg: String) : ProxyEvent

    /** Forwarder fully torn down. */
    data object Stopped : ProxyEvent
}

/**
 * Bidirectional TCP forwarder. One instance owns one listen socket
 * (the "left" side) and dials a fresh upstream socket (the "right"
 * side) per accepted client. Bytes flow in both directions until either
 * end closes; lifecycle / wire events fan out via [events].
 *
 * Threading model: `start()` is `suspend` and runs the accept loop on
 * the calling dispatcher. Per-client work runs on `Dispatchers.IO` via
 * a private supervisor scope so one bad client cannot tear down the
 * accept loop. `stop()` is safe from any thread and idempotent.
 */
class ProxyForwarder(private val config: ProxyConfig) {

    /**
     * Small replay buffer (64) so a UI subscriber that attaches a beat
     * after [start] still sees [ProxyEvent.Listening] / early
     * [ProxyEvent.ClientConnected]; same trick the integration test
     * uses to avoid a subscribe-vs-emit race. 64 is one warm minute of
     * typical wire log volume — beyond that the oldest events drop,
     * which matches the wire-log "live tail" UX.
     */
    private val _events = MutableSharedFlow<ProxyEvent>(
        replay = 64,
        extraBufferCapacity = 256,
    )

    /** Hot stream of forwarder events. Buffer is bounded; subscribers are expected to consume promptly. */
    val events: SharedFlow<ProxyEvent> = _events.asSharedFlow()

    private val server = AtomicReference<ServerSocket?>(null)
    private val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stopMutex = Mutex()

    /**
     * Bind the left-side listen socket and accept clients in a loop.
     * Suspends until the socket is closed (via [stop]) or an
     * unrecoverable bind error occurs. Re-entrancy raises
     * [IllegalStateException] — call [stop] before [start] again.
     */
    suspend fun start() {
        check(server.get() == null) { "ProxyForwarder already running" }
        val srv = ServerSocket()
        srv.reuseAddress = true
        try {
            srv.bind(InetSocketAddress(config.leftListenPort))
        } catch (e: IOException) {
            _events.emit(ProxyEvent.Error("bind ${config.leftListenPort} failed: ${e.message}"))
            srv.close()
            _events.emit(ProxyEvent.Stopped)
            return
        }
        if (!server.compareAndSet(null, srv)) {
            // Lost the race; drop our socket and bail.
            srv.close()
            return
        }
        _events.emit(ProxyEvent.Listening(srv.localPort))

        try {
            withContext(Dispatchers.IO) {
                while (server.get() === srv && !srv.isClosed) {
                    val client = try {
                        runInterruptible { srv.accept() }
                    } catch (_: SocketException) {
                        // Closed by stop()
                        break
                    } catch (e: IOException) {
                        _events.emit(ProxyEvent.Error("accept failed: ${e.message}"))
                        break
                    }
                    workerScope.launch { handleClient(client) }
                }
            }
        } finally {
            // Ensure accept-loop exit emits Stopped exactly once.
            if (server.compareAndSet(srv, null)) {
                runCatching { srv.close() }
                _events.emit(ProxyEvent.Stopped)
            }
        }
    }

    /**
     * Close the listen socket and all in-flight client sockets.
     * Idempotent — a second call is a no-op.
     */
    suspend fun stop() {
        stopMutex.withLock {
            val srv = server.getAndSet(null) ?: return
            runCatching { srv.close() }
            workerScope.coroutineContext[Job]?.cancelChildren()
            _events.emit(ProxyEvent.Stopped)
        }
    }

    /**
     * Per-client pipeline: dial the upstream, then run two pumps in
     * parallel until either side closes. With [ProxyFlags.leftNoRsp]
     * we close the client write half after one L→R chunk; with
     * [ProxyFlags.rightCloseAfterRecv] we tear the connection down
     * after the first R→L chunk reaches the client.
     */
    private suspend fun handleClient(client: Socket) {
        client.use { left ->
            _events.emit(ProxyEvent.ClientConnected("${left.inetAddress?.hostAddress}:${left.port}"))
            val right = try {
                Socket().also { sock ->
                    sock.connect(
                        InetSocketAddress(config.rightHost, config.rightPort),
                        config.connectTimeoutMs,
                    )
                }
            } catch (e: IOException) {
                _events.emit(ProxyEvent.Error("dial ${config.rightHost}:${config.rightPort} failed: ${e.message}"))
                return
            }
            right.use { upstream ->
                coroutineScope {
                    val l2r = async {
                        pump(
                            inStream = left.getInputStream(),
                            outStream = upstream.getOutputStream(),
                            stopAfterFirst = config.flags.leftNoRsp,
                        ) { chunk -> _events.emit(ProxyEvent.L2R(chunk)) }
                        // After last L→R chunk: half-close upstream so
                        // peers that wait for FIN (e.g. half-close
                        // protocols) make progress.
                        runCatching { upstream.shutdownOutput() }
                        if (config.flags.leftNoRsp) {
                            // No response wanted at all — tear the
                            // client down so it sees EOF immediately.
                            runCatching { left.close() }
                        }
                    }
                    val r2l = async {
                        pump(
                            inStream = upstream.getInputStream(),
                            outStream = left.getOutputStream(),
                            stopAfterFirst = config.flags.rightCloseAfterRecv,
                        ) { chunk -> _events.emit(ProxyEvent.R2L(chunk)) }
                        runCatching { left.shutdownOutput() }
                        if (config.flags.rightCloseAfterRecv) {
                            // One transaction done — drop the client
                            // so it sees EOF on the next read.
                            runCatching { left.close() }
                            runCatching { upstream.close() }
                        }
                    }
                    runCatching { l2r.await() }
                    runCatching { r2l.await() }
                }
            }
        }
    }

    /**
     * Copy from [inStream] to [outStream] in 4 KiB chunks until EOF.
     * Each chunk is reported via [onChunk] before the byte slice is
     * forwarded; that lets the UI render the wire log at the same
     * rate the bytes hit the upstream.
     *
     * Set [stopAfterFirst] to bail after the first non-empty chunk;
     * used by `noResponse` / `oneTransaction` flags.
     */
    private suspend fun pump(
        inStream: InputStream,
        outStream: OutputStream,
        stopAfterFirst: Boolean,
        onChunk: suspend (ByteArray) -> Unit,
    ) {
        val buf = ByteArray(4096)
        try {
            while (true) {
                val n = runInterruptible(Dispatchers.IO) {
                    try {
                        inStream.read(buf)
                    } catch (_: IOException) {
                        -1
                    }
                }
                if (n <= 0) return
                val chunk = buf.copyOf(n)
                onChunk(chunk)
                runInterruptible(Dispatchers.IO) {
                    try {
                        outStream.write(chunk)
                        outStream.flush()
                    } catch (_: IOException) {
                        // Peer hung up — propagate as EOF.
                    }
                }
                if (stopAfterFirst) return
            }
        } catch (_: IOException) {
            // Peer hung up — pump terminates cleanly.
        }
    }
}

/**
 * Cancel every child of this scope's job without cancelling the scope
 * itself — used by [ProxyForwarder.stop] so a fresh [ProxyForwarder]
 * instance can reuse the same supervisor scope after stop+restart.
 *
 * Lives in the same file so the implementation detail does not leak
 * into the package surface.
 */
private fun kotlin.coroutines.CoroutineContext.cancelChildren() {
    val job = this[Job] ?: return
    for (child in job.children) {
        child.cancel()
    }
}
