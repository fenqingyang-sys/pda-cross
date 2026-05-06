package cross.pda.app.socket

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory

/**
 * Transport variant for [SocketClientRuntime]. Carries any extra parameters
 * the underlying socket needs at construction time so the runtime itself
 * stays transport-agnostic.
 *
 * - [Tcp]: vanilla TCP client.
 * - [Udp]: connectionless UDP. `connect()` binds and resolves the remote
 *   so subsequent `send`/`receive` calls don't need to specify it again.
 * - [Tls]: TLS-over-TCP. When [Tls.truststorePath] is null the runtime
 *   uses the JDK default trust store (good for test servers signed by a
 *   public CA). When provided, the file is loaded as a `JKS` truststore
 *   without a password — the standard convention for client-side anchor
 *   bundles produced by the in-tree `CertGen` tool.
 */
sealed interface SocketTransport {
    data object Tcp : SocketTransport
    data object Udp : SocketTransport
    data class Tls(val truststorePath: String? = null) : SocketTransport
}

/**
 * Auto-reply chain configuration. Mirrors the V11 Socket page UI seg
 * `off / echo / script`.
 *
 * - [Off]: Received bytes are surfaced via the events flow only.
 * - [Echo]: Whatever the server sends is written straight back.
 * - [Script]: Caller-supplied [Script.handler] decides per inbound frame.
 *   Returning `null` skips the reply (useful for filters / partial echoes).
 */
sealed interface AutoReplyMode {
    data object Off : AutoReplyMode
    data object Echo : AutoReplyMode
    data class Script(val handler: (ByteArray) -> ByteArray?) : AutoReplyMode
}

/**
 * Runtime configuration. Pure data class so the UI layer can derive it
 * directly from the persisted [cross.pda.storage.SocketPageParam] snapshot
 * with no extra glue.
 *
 * @param connectTimeoutMs TCP/TLS handshake timeout. UDP ignores this.
 *                         Defaults to 5s — long enough for a slow LAN PDA
 *                         but short enough that an unreachable host
 *                         surfaces an Error within UI patience.
 */
data class SocketConfig(
    val host: String,
    val port: Int,
    val transport: SocketTransport = SocketTransport.Tcp,
    val autoReply: AutoReplyMode = AutoReplyMode.Off,
    val connectTimeoutMs: Int = 5_000,
)

/**
 * Lifecycle events emitted on [SocketClientRuntime.events]. Equivalent to
 * `NacResponderEvent` but client-side. Subscribers in the UI translate
 * each into a log line + state-machine transition.
 *
 * Note: `bytes` arrays are passed by reference. Subscribers must not
 * mutate them; the runtime itself never holds a reference past the emit.
 */
sealed interface SocketEvent {
    data class Connected(val remote: String) : SocketEvent
    data class Sent(val bytes: ByteArray) : SocketEvent
    data class Received(val bytes: ByteArray) : SocketEvent
    data class Error(val message: String, val cause: Throwable?) : SocketEvent
    data object Disconnected : SocketEvent
}

/**
 * F19 Socket Client runtime. One instance per active connection: callers
 * construct a new runtime per `Connect` button press and discard it after
 * `close()`. Reuse-across-connections is intentionally unsupported because
 * mixing post-close state with a fresh connect race-condition'd in V10.
 *
 * Threading model:
 *  - All blocking socket I/O runs on [Dispatchers.IO] inside an internal
 *    [SupervisorJob] scope, so a failed read loop doesn't kill the
 *    [send] coroutine (or vice versa).
 *  - The events flow uses extraBufferCapacity > 0 so the read loop never
 *    suspends on emit even when the UI is slow to drain.
 *  - [send] serializes via a [Mutex] to keep concurrent UI clicks from
 *    interleaving partial frames on the wire.
 */
class SocketClientRuntime(private val config: SocketConfig) {

    private val _events = MutableSharedFlow<SocketEvent>(
        replay = 0,
        extraBufferCapacity = 64,
    )
    val events: SharedFlow<SocketEvent> = _events.asSharedFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sendLock = Mutex()
    private val connected = AtomicBoolean(false)

    // Concrete transport handles. Exactly one of (tcpSocket, udpSocket) is
    // non-null while connected. Held under @Volatile so the read-loop sees
    // a non-null reference even though it runs on a different thread.
    @Volatile private var tcpSocket: Socket? = null
    @Volatile private var udpSocket: DatagramSocket? = null
    @Volatile private var udpRemote: InetSocketAddress? = null
    @Volatile private var readJob: Job? = null

    val isConnected: Boolean get() = connected.get()

    /**
     * Establishes the underlying transport. Returns `true` on success and
     * emits a [SocketEvent.Connected]; returns `false` and emits
     * [SocketEvent.Error] on any failure (host unreachable, refused,
     * timeout, TLS handshake failure …). Never throws — UI callers prefer
     * a boolean over a try/catch in the click handler.
     */
    suspend fun connect(): Boolean {
        if (connected.get()) return true
        return try {
            when (val t = config.transport) {
                SocketTransport.Tcp -> openTcp(plain = true, tls = null)
                is SocketTransport.Tls -> openTcp(plain = false, tls = t)
                SocketTransport.Udp -> openUdp()
            }
            connected.set(true)
            _events.emit(SocketEvent.Connected(remoteLabel()))
            startReadLoop()
            true
        } catch (e: Exception) {
            // Defensive: clean up any half-open handle from a partial open.
            closeQuietly()
            _events.emit(SocketEvent.Error(e.message ?: e.javaClass.simpleName, e))
            false
        }
    }

    /**
     * Writes [bytes] to the server. No-op when not connected (the UI
     * should disable the Send button in that state, but a stale click
     * shouldn't crash the runtime). Errors during the write surface as
     * [SocketEvent.Error] and do **not** auto-close — the read loop will
     * notice on its next iteration and emit Disconnected if the peer is
     * actually gone.
     */
    suspend fun send(bytes: ByteArray) {
        if (!connected.get()) return
        sendLock.withLock {
            try {
                withContext(Dispatchers.IO) {
                    when {
                        tcpSocket != null -> {
                            val out: OutputStream = tcpSocket!!.getOutputStream()
                            out.write(bytes)
                            out.flush()
                        }
                        udpSocket != null -> {
                            val remote = udpRemote
                                ?: throw IOException("UDP not connected")
                            val pkt = DatagramPacket(bytes, bytes.size, remote.address, remote.port)
                            udpSocket!!.send(pkt)
                        }
                        else -> throw IOException("No active transport")
                    }
                }
                _events.emit(SocketEvent.Sent(bytes))
            } catch (e: Exception) {
                _events.emit(SocketEvent.Error(e.message ?: "send failed", e))
            }
        }
    }

    /**
     * Tears the connection down. Idempotent: a second call after the
     * runtime is already disconnected is a silent no-op (matches the V10
     * `DisconnectButton` behaviour where the user can double-click without
     * surprises). The `Disconnected` event is emitted exactly once per
     * lifecycle.
     */
    suspend fun close() {
        if (!connected.compareAndSet(true, false)) return
        readJob?.cancel()
        readJob = null
        closeQuietly()
        _events.emit(SocketEvent.Disconnected)
    }

    // ─── internals ────────────────────────────────────────────────────

    private suspend fun openTcp(plain: Boolean, tls: SocketTransport.Tls?) {
        withContext(Dispatchers.IO) {
            val raw: Socket = if (plain) {
                Socket()
            } else {
                val ctx = buildSslContext(tls!!)
                ctx.socketFactory.createSocket()
            }
            try {
                raw.connect(
                    InetSocketAddress(config.host, config.port),
                    config.connectTimeoutMs,
                )
                if (raw is SSLSocket) raw.startHandshake()
                tcpSocket = raw
            } catch (e: Exception) {
                runCatching { raw.close() }
                throw e
            }
        }
    }

    private suspend fun openUdp() {
        withContext(Dispatchers.IO) {
            // `bind=null` + ephemeral local port. We don't `connect()` at
            // the JDK level so the socket can also receive datagrams from
            // any sender (matches the V11 spec where UDP is symmetric).
            val sock = DatagramSocket()
            try {
                udpRemote = InetSocketAddress(InetAddress.getByName(config.host), config.port)
                udpSocket = sock
            } catch (e: Exception) {
                runCatching { sock.close() }
                throw e
            }
        }
    }

    private fun buildSslContext(tls: SocketTransport.Tls): SSLContext {
        val ctx = SSLContext.getInstance("TLS")
        if (tls.truststorePath == null) {
            // Default JDK trust managers (cacerts) — safe for public CAs.
            ctx.init(null, null, null)
            return ctx
        }
        val ks = KeyStore.getInstance(KeyStore.getDefaultType())
        FileInputStream(tls.truststorePath).use { ks.load(it, null) }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(ks)
        ctx.init(null, tmf.trustManagers, null)
        return ctx
    }

    private fun startReadLoop() {
        readJob = scope.launch {
            try {
                if (tcpSocket != null) tcpReadLoop(tcpSocket!!.getInputStream())
                else if (udpSocket != null) udpReadLoop(udpSocket!!)
            } catch (e: Exception) {
                if (connected.get()) {
                    _events.emit(SocketEvent.Error(e.message ?: "read failed", e))
                }
            } finally {
                // EOF / error — converge to closed state.
                if (connected.compareAndSet(true, false)) {
                    closeQuietly()
                    _events.emit(SocketEvent.Disconnected)
                }
            }
        }
    }

    private suspend fun tcpReadLoop(ins: InputStream) {
        val buf = ByteArray(8 * 1024)
        while (true) {
            val n = withContext(Dispatchers.IO) {
                try { ins.read(buf) } catch (e: IOException) {
                    if (!connected.get()) -1 else throw e
                }
            }
            if (n < 0) break
            if (n == 0) continue
            val frame = buf.copyOf(n)
            _events.emit(SocketEvent.Received(frame))
            handleAutoReply(frame)
        }
    }

    private suspend fun udpReadLoop(sock: DatagramSocket) {
        val buf = ByteArray(64 * 1024)
        while (true) {
            val pkt = DatagramPacket(buf, buf.size)
            withContext(Dispatchers.IO) {
                try { sock.receive(pkt) } catch (e: IOException) {
                    if (!connected.get()) return@withContext
                    throw e
                }
            }
            if (!connected.get()) break
            val frame = pkt.data.copyOfRange(0, pkt.length)
            _events.emit(SocketEvent.Received(frame))
            handleAutoReply(frame)
        }
    }

    private suspend fun handleAutoReply(received: ByteArray) {
        when (val mode = config.autoReply) {
            AutoReplyMode.Off -> Unit
            AutoReplyMode.Echo -> send(received)
            is AutoReplyMode.Script -> {
                // Defensive: a thrown handler must not kill the read loop.
                val reply = try {
                    mode.handler(received)
                } catch (e: Exception) {
                    _events.emit(SocketEvent.Error("script handler threw: ${e.message}", e))
                    null
                }
                if (reply != null) send(reply)
            }
        }
    }

    private fun closeQuietly() {
        runCatching { tcpSocket?.close() }
        tcpSocket = null
        runCatching { udpSocket?.close() }
        udpSocket = null
        udpRemote = null
    }

    private fun remoteLabel(): String = "${config.host}:${config.port}"

    /**
     * Releases the internal coroutine scope. Intended for the UI layer to
     * call from `DisposableEffect.onDispose`. After this, the runtime is
     * permanently dead — construct a new one for a reconnect.
     */
    fun shutdown() {
        runBlocking { close() }
        scope.cancel()
    }
}
