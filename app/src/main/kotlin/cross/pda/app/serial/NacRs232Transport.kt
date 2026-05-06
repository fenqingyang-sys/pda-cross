package cross.pda.app.serial

import cross.pda.nac.FrameCodec
import cross.pda.nac.FrameException
import cross.pda.nac.FrameSpec
import cross.pda.nac.LengthFormat
import cross.pda.nac.NacResponder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory

/**
 * Stream-aware adapter that runs a [NacResponder] over [SerialDriver].
 *
 * The TCP `NacTcpServer` already accepts whole frames from a socket
 * stream — RS232 needs the same logical contract but the bytes arrive
 * in arbitrary chunks (a 200-byte 8583 frame may surface as 8 × 25-byte
 * `Received` events depending on the kernel's tty buffer flush
 * cadence). We solve that with a small ring buffer plus a length-aware
 * framer that mirrors [FrameCodec.decode].
 *
 * ## Framing
 *
 * The transport supports the same three length prefixes the TCP server
 * does (BCD/ASCII/BINARY); [LengthFormat.NONE] is rejected at start
 * time because there is no other delimiter to terminate a frame on the
 * serial wire (RS232 has no message boundaries). Callers that want
 * streaming raw bytes should not wrap [SerialDriver] in this class —
 * they should subscribe to the driver's events directly.
 *
 * ## Per-frame error handling
 *
 * A malformed length prefix or header throws [FrameException] inside
 * the framer. We log and drop the offending byte then keep scanning
 * — RS232 lines drop bytes on noise often enough that a single
 * desync should not wedge the listener. The caller's [onError]
 * callback fires once per drop so the UI can surface it.
 *
 * ## Lifecycle
 *
 * [start] opens the underlying driver and spins a coroutine that
 * collects `Received` events into the buffer. [stop] cancels the
 * coroutine and closes the driver. Both are idempotent — safe to call
 * from a UI lifecycle hook that may double-fire.
 */
class NacRs232Transport(
    private val driver: SerialDriver,
    private val frameSpec: FrameSpec,
    private val responder: NacResponder,
    private val onError: (String) -> Unit = {},
) {

    private val log = LoggerFactory.getLogger(NacRs232Transport::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var collectorJob: Job? = null

    @Volatile
    private var running: Boolean = false

    val isRunning: Boolean get() = running

    /**
     * Open the port and begin processing inbound frames. Returns
     * `true` on successful open, `false` when the driver could not be
     * opened (the underlying driver emits a [SerialEvent.Error] which
     * the caller can subscribe to for the failure detail).
     *
     * Throws [IllegalArgumentException] if [FrameSpec.lengthFormat] is
     * [LengthFormat.NONE] — see class doc.
     */
    fun start(): Boolean {
        require(frameSpec.lengthFormat != LengthFormat.NONE) {
            "NacRs232Transport requires a length-prefixed FrameSpec; " +
                "RS232 has no message boundaries"
        }
        if (running) return true
        if (!driver.open()) return false
        running = true
        collectorJob = scope.launch {
            val buffer = ArrayDeque<Byte>()
            driver.events.collect { event ->
                when (event) {
                    is SerialEvent.Received -> {
                        event.bytes.forEach { buffer.addLast(it) }
                        drainFrames(buffer)
                    }
                    SerialEvent.Closed -> {
                        // Defensive: if the driver closes underneath us
                        // (cable yanked), drop the buffer so a re-open
                        // doesn't try to splice the next frame into a
                        // half-decoded one.
                        buffer.clear()
                        running = false
                    }
                    is SerialEvent.Error -> onError(event.msg)
                    else -> Unit
                }
            }
        }
        return true
    }

    private suspend fun drainFrames(buffer: ArrayDeque<Byte>) {
        while (true) {
            val expected = peekFrameLength(buffer)
            // PEEK_RESYNC means a noise byte was dropped; loop again so
            // the framer re-evaluates the now-shorter buffer.
            if (expected == PEEK_RESYNC) continue
            // null means the buffer hasn't received enough bytes yet to
            // even know how big the next frame is.
            if (expected == null) return
            if (buffer.size < expected) return
            val frameBytes = ByteArray(expected) { buffer.removeFirst() }
            val payload = try {
                FrameCodec.decode(frameBytes, frameSpec).payload
            } catch (e: FrameException) {
                log.warn("RS232 frame decode failed; dropping ${frameBytes.size} bytes", e)
                onError("frame decode: ${e.message}")
                continue
            }
            val response = try {
                responder.respond(payload)
            } catch (t: Throwable) {
                log.warn("RS232 responder threw on payload of ${payload.size} bytes", t)
                onError("responder: ${t.message ?: t.javaClass.simpleName}")
                continue
            }
            val out = FrameCodec.encode(response, frameSpec)
            driver.send(out)
        }
    }

    /**
     * Inspect the buffer head to determine the on-wire length of the
     * next complete frame, or return `null` when not enough bytes have
     * arrived yet to even know.
     *
     * For BCD / ASCII / BINARY the length prefix sits at the very start
     * — we peek at the first 2 (BCD/BINARY) or 4 (ASCII) bytes,
     * decode the declared payload length, and add the prefix +
     * configured header to compute the total. The peek is non-
     * destructive: bytes are removed only by [drainFrames] once a full
     * frame is in.
     */
    private fun peekFrameLength(buffer: ArrayDeque<Byte>): Int? {
        val headerLen = frameSpec.header.size
        return when (frameSpec.lengthFormat) {
            LengthFormat.NONE -> null // rejected at start()
            LengthFormat.BCD -> {
                if (buffer.size < 2) return null
                val b0 = buffer[0].toInt()
                val b1 = buffer[1].toInt()
                val payload = bcdLen(b0, b1) ?: return resyncOnNoise(buffer)
                2 + headerLen + payload
            }
            LengthFormat.ASCII -> {
                if (buffer.size < 4) return null
                var n = 0
                for (i in 0 until 4) {
                    val b = buffer[i].toInt() and 0xFF
                    if (b !in 0x30..0x39) return resyncOnNoise(buffer)
                    n = n * 10 + (b - 0x30)
                }
                4 + headerLen + n
            }
            LengthFormat.BINARY -> {
                if (buffer.size < 2) return null
                val n = ((buffer[0].toInt() and 0xFF) shl 8) or
                    (buffer[1].toInt() and 0xFF)
                2 + headerLen + n
            }
        }
    }

    /**
     * Drop a single noise byte from the front of [buffer] and report
     * the resync to the caller. Returns [PEEK_RESYNC] so the outer
     * loop re-evaluates the (now shorter) buffer on the next iteration
     * instead of waiting for more bytes (which would never come for a
     * sequence of all-noise input — `null` means "need more bytes",
     * but here we want "retry immediately").
     *
     * Only used for BCD/ASCII length prefixes — BINARY can encode any
     * byte pattern as a valid length, so noise resync is not possible
     * there.
     */
    private fun resyncOnNoise(buffer: ArrayDeque<Byte>): Int {
        if (buffer.isNotEmpty()) {
            val dropped = buffer.removeFirst()
            onError("RS232 resync: dropped noise byte 0x${"%02X".format(dropped)}")
        }
        return PEEK_RESYNC
    }

    private companion object {
        /**
         * Sentinel returned from [peekFrameLength] when a noise byte
         * was just dropped — distinguishes "retry the loop now" from
         * the `null` case ("need more bytes from the wire").
         */
        const val PEEK_RESYNC = -1
    }

    private fun bcdLen(b0: Int, b1: Int): Int? {
        val n0 = (b0 ushr 4) and 0x0F
        val n1 = b0 and 0x0F
        val n2 = (b1 ushr 4) and 0x0F
        val n3 = b1 and 0x0F
        if (n0 > 9 || n1 > 9 || n2 > 9 || n3 > 9) return null
        return n0 * 1000 + n1 * 100 + n2 * 10 + n3
    }

    /**
     * Test seam: feed bytes through the framer without touching
     * jSerialComm. Returns the response payloads the responder produced
     * (frames are decoded, dispatched, and the encoded response captured
     * here for inspection). Used by `NacRs232TransportTest` so the BCD /
     * ASCII / BINARY length-prefix logic is exercised without real
     * hardware.
     */
    internal suspend fun feedForTest(bytes: ByteArray, captured: MutableList<ByteArray>) {
        val buffer = ArrayDeque<Byte>().also {
            bytes.forEach { b -> it.addLast(b) }
        }
        while (true) {
            val expected = peekFrameLength(buffer)
            if (expected == PEEK_RESYNC) continue
            if (expected == null) return
            if (buffer.size < expected) return
            val frameBytes = ByteArray(expected) { buffer.removeFirst() }
            val payload = try {
                FrameCodec.decode(frameBytes, frameSpec).payload
            } catch (e: FrameException) {
                onError("frame decode: ${e.message}")
                continue
            }
            val response = try {
                responder.respond(payload)
            } catch (t: Throwable) {
                onError("responder: ${t.message ?: t.javaClass.simpleName}")
                continue
            }
            captured += FrameCodec.encode(response, frameSpec)
        }
    }

    /**
     * Close the port and stop processing. Idempotent; safe before
     * [start].
     */
    fun stop() {
        if (!running) {
            // Even if start() failed, the user-visible action is "stop"
            // — close the driver so the OS releases the COM port.
            runCatching { driver.close() }
            return
        }
        running = false
        collectorJob?.cancel()
        collectorJob = null
        runCatching { driver.close() }
    }

    /** Tear down without recovery; mirrors [stop] but also disposes the coroutine scope. */
    fun shutdown() {
        stop()
        runBlocking { scope.cancel() }
    }
}
