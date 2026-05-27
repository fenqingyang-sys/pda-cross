package cross.pda.app.serial

import com.fazecast.jSerialComm.SerialPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.IOException

/**
 * Stop-bit selector understood by [SerialDriver]. Mirrors the three
 * physically meaningful values; the underlying jSerialComm constants
 * are mapped in [toJsc].
 */
enum class StopBits { ONE, ONE_POINT_FIVE, TWO }

/**
 * Parity selector understood by [SerialDriver]. Covers the five values
 * RS232 hardware actually supports — the PDA SerMonPage seg control
 * exposes only a subset (N/E/O), but the driver keeps the full
 * vocabulary so the NAC RS232 transport (which can layer on top) does
 * not need a second enum.
 */
enum class Parity { NONE, ODD, EVEN, MARK, SPACE }

/**
 * Immutable port-open recipe consumed by [SerialDriver].
 *
 * Defaults match the PDA SerMonPage Compose-side baseline (`8N1` @
 * `9600`) so an empty config opens a port with the most common settings
 * for the PED / POS hardware this tool talks to.
 *
 * [readTimeoutMs] / [writeTimeoutMs] are passed through to
 * `SerialPort.setComPortTimeouts` so a stuck device doesn't deadlock
 * the listener thread; values `<= 0` map to "non-blocking" semantics
 * which we intentionally avoid (the read loop relies on a finite block
 * to interleave with `close()`).
 *
 * The class is a `data class` so call sites can build derived configs
 * via `.copy(baudRate = …)` without mutating shared state — fits the
 * project-wide immutability convention.
 */
data class SerialConfig(
    val portName: String,
    val baudRate: Int = 9600,
    val dataBits: Int = 8,
    val stopBits: StopBits = StopBits.ONE,
    val parity: Parity = Parity.NONE,
    val readTimeoutMs: Int = 1000,
    val writeTimeoutMs: Int = 1000,
)

/**
 * Lifecycle / IO events produced by [SerialDriver]. Subscribers (the
 * SerMonPage Log pane, NAC RS232 transport) consume them via the
 * driver's [SerialDriver.events] flow.
 *
 * Two observability decisions are baked in:
 *
 *   1. [Sent] / [Received] expose the raw byte payload so the UI can
 *      render the same hex/ASCII view it does for TCP traffic without a
 *      second framing pass.
 *   2. [Error] always carries a human-readable [msg]; [cause] is
 *      optional because the synthesised "port not found" path has no
 *      underlying [Throwable] to attach.
 */
sealed interface SerialEvent {
    data class Opened(val portName: String) : SerialEvent
    data class Sent(val bytes: ByteArray) : SerialEvent {
        override fun equals(other: Any?): Boolean =
            other is Sent && bytes.contentEquals(other.bytes)
        override fun hashCode(): Int = bytes.contentHashCode()
    }
    data class Received(val bytes: ByteArray) : SerialEvent {
        override fun equals(other: Any?): Boolean =
            other is Received && bytes.contentEquals(other.bytes)
        override fun hashCode(): Int = bytes.contentHashCode()
    }
    data class Error(val msg: String, val cause: Throwable? = null) : SerialEvent
    data object Closed : SerialEvent
}

/**
 * Thin coroutine-friendly wrapper over `com.fazecast.jSerialComm`.
 *
 * Why a wrapper at all:
 *   - jSerialComm is a Java API with mutable timeout / flag state and a
 *     blocking `readBytes`. Pages can't consume that directly without
 *     leaking IO threads into Compose.
 *   - The Compose UI expects an event Flow it can subscribe to from
 *     `LaunchedEffect`. A `SharedFlow` with a small replay buffer means
 *     a late subscriber still sees the most recent `Opened` / `Error`
 *     event without us tracking subscriber lifecycles by hand.
 *
 * Concurrency contract:
 *   - [open] / [close] are guarded by [stateLock] — safe from any
 *     thread but expected to be called from the Compose dispatcher.
 *   - [send] suspends; the actual `writeBytes` call runs synchronously
 *     under [stateLock] because jSerialComm's port handle is not
 *     thread-safe for concurrent writes.
 *   - The read loop is owned by [readerJob] in [scope]; it shuts down
 *     when [close] flips [openFlag] and the next `readBytes` returns
 *     (timeout) — no thread interrupts, no `Thread.stop()` games.
 *
 * Hardware testing:
 *   This driver is unit-tested without real hardware (port not found,
 *   close-before-open). Bytes-on-the-wire validation needs a USB↔serial
 *   loopback adapter; see `docs/manual-test-serial.md` once that
 *   document lands.
 */
class SerialDriver(private val config: SerialConfig) {

    private val log = LoggerFactory.getLogger(SerialDriver::class.java)

    // Replay = 1 so a SerMonPage that subscribes after Open still sees
    // the "Opened" event and can sync the status pill. extraBufferCapacity
    // keeps fast Received bursts from blocking the IO thread; overflow
    // strategy DROP_OLDEST favors UI freshness over historical fidelity.
    private val _events = MutableSharedFlow<SerialEvent>(
        replay = 1,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<SerialEvent> get() = _events.asSharedFlow()

    private val stateLock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var port: SerialPort? = null
    private var readerJob: Job? = null

    @Volatile
    private var openFlag: Boolean = false

    val isOpen: Boolean get() = openFlag

    /**
     * Open the port. Returns `true` on success; on failure returns
     * `false` and emits a [SerialEvent.Error] (UI uses this to flip the
     * status pill back to "Closed" without a thrown exception).
     *
     * Calling open() on an already-open driver is treated as a no-op
     * success — SerMonPage may double-fire the Open button while the
     * background open is in flight.
     */
    fun open(): Boolean = runBlocking { openAsync() }

    suspend fun openAsync(): Boolean = withContext(Dispatchers.IO) {
        stateLock.withLock { openLocked() }
    }

    private suspend fun openLocked(): Boolean {
        if (openFlag) return true
        val ports = SerialPort.getCommPorts()
        val target = ports.firstOrNull {
            it.systemPortName == config.portName ||
                it.descriptivePortName == config.portName
        }
        if (target == null) {
            val msg = "open failed: port '${config.portName}' not found"
            log.warn(msg)
            _events.emit(SerialEvent.Error(msg))
            return false
        }
        return try {
            target.baudRate = config.baudRate
            target.numDataBits = config.dataBits
            target.numStopBits = config.stopBits.toJsc()
            target.parity = config.parity.toJsc()
            target.setComPortTimeouts(
                SerialPort.TIMEOUT_READ_SEMI_BLOCKING,
                config.readTimeoutMs,
                config.writeTimeoutMs,
            )
            if (!target.openPort()) {
                val msg = "open failed: jSerialComm refused to open '${config.portName}'"
                log.warn(msg)
                _events.emit(SerialEvent.Error(msg))
                return false
            }
            port = target
            openFlag = true
            _events.emit(SerialEvent.Opened(config.portName))
            startReader(target)
            true
        } catch (t: Throwable) {
            // Don't leak the JNI exception type into the UI surface —
            // log it and emit a sanitised message.
            log.warn("open threw for '${config.portName}'", t)
            _events.emit(SerialEvent.Error("open failed: ${t.message ?: t.javaClass.simpleName}", t))
            runCatching { target.closePort() }
            port = null
            openFlag = false
            false
        }
    }

    private fun startReader(p: SerialPort) {
        readerJob = scope.launch {
            val buf = ByteArray(READ_CHUNK)
            while (openFlag) {
                val n = try {
                    p.readBytes(buf, buf.size)
                } catch (t: Throwable) {
                    if (openFlag) {
                        log.warn("readBytes threw on '${config.portName}'", t)
                        _events.emit(
                            SerialEvent.Error(
                                "read failed: ${t.message ?: t.javaClass.simpleName}",
                                t,
                            ),
                        )
                    }
                    -1
                }
                when {
                    n < 0 -> break
                    n == 0 -> continue // SEMI_BLOCKING returns 0 on timeout
                    else -> _events.emit(SerialEvent.Received(buf.copyOf(n)))
                }
            }
        }
    }

    /**
     * Send [bytes] to the port. Suspends until the underlying
     * `writeBytes` returns; on failure emits a [SerialEvent.Error] and
     * silently swallows the IOException — the caller's UI surface
     * already shows the Error event in the log pane, re-throwing would
     * just crash the click handler.
     */
    suspend fun send(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        stateLock.withLock {
            val p = port
            if (!openFlag || p == null) {
                _events.emit(SerialEvent.Error("send failed: port not open"))
                return
            }
            try {
                val n = withContext(Dispatchers.IO) {
                    p.writeBytes(bytes, bytes.size)
                }
                if (n < bytes.size) {
                    _events.emit(
                        SerialEvent.Error(
                            "send truncated: wrote $n of ${bytes.size}",
                        ),
                    )
                }
                _events.emit(SerialEvent.Sent(bytes.copyOf()))
            } catch (t: Throwable) {
                log.warn("writeBytes threw on '${config.portName}'", t)
                _events.emit(
                    SerialEvent.Error(
                        "send failed: ${t.message ?: t.javaClass.simpleName}",
                        t,
                    ),
                )
            }
        }
    }

    /**
     * Close the port. Idempotent; safe to call before [open] (used by
     * SerMonPage's `DisposableEffect` cleanup path).
     */
    fun close() {
        runBlocking { closeAsync() }
    }

    suspend fun closeAsync() {
        withContext(Dispatchers.IO) {
            stateLock.withLock {
                if (!openFlag) {
                    // Still emit Closed if a previous open succeeded but
                    // openFlag was already flipped — but if we never
                    // opened at all, stay quiet so subscribers don't get
                    // a phantom Closed event.
                    return@withLock
                }
                openFlag = false
                runCatching { port?.closePort() }
                port = null
                readerJob?.cancel()
                readerJob = null
                try {
                    _events.emit(SerialEvent.Closed)
                } catch (_: IOException) { /* never thrown by SharedFlow.emit */ }
            }
        }
    }

    companion object {
        /**
         * 4 KiB is plenty for a single read pass on RS232 — a 115200 baud
         * link delivers ~14 KB/s, so we drain ~30 ms of traffic per loop
         * iteration which keeps event latency well under what a human can
         * perceive in the SerMonPage hex stream.
         */
        private const val READ_CHUNK = 4096

        /**
         * Enumerate the system COM ports as their kernel-level names
         * (`/dev/tty.*` on macOS/Linux, `COMn` on Windows). Returns an
         * empty list when no ports are present — never null, never
         * throws — so the SerMonPage dropdown can drive its empty state
         * without a guard.
         */
        fun listAvailablePorts(): List<String> =
            SerialPort.getCommPorts().map { it.systemPortName }
    }
}

private fun StopBits.toJsc(): Int = when (this) {
    StopBits.ONE -> SerialPort.ONE_STOP_BIT
    StopBits.ONE_POINT_FIVE -> SerialPort.ONE_POINT_FIVE_STOP_BITS
    StopBits.TWO -> SerialPort.TWO_STOP_BITS
}

private fun Parity.toJsc(): Int = when (this) {
    Parity.NONE -> SerialPort.NO_PARITY
    Parity.ODD -> SerialPort.ODD_PARITY
    Parity.EVEN -> SerialPort.EVEN_PARITY
    Parity.MARK -> SerialPort.MARK_PARITY
    Parity.SPACE -> SerialPort.SPACE_PARITY
}
