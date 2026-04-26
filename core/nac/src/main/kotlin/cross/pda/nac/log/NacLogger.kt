package cross.pda.nac.log

import cross.pda.nac.NacResponderEvent
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * Append-only binary logger fed by [NacResponderEvent.Request] and
 * [NacResponderEvent.Response] events.
 *
 * Each record is a fixed-format frame:
 *
 *  ```
 *  +0   1   direction marker (0x52 'R' = Request inbound, 0x54 'T' = Response outbound)
 *  +1   8   wall-clock millis since epoch (big-endian 64-bit)
 *  +9   N   raw wire bytes (no encoding)
 *  +9+N 1   0x0A line terminator
 *  ```
 *
 * The format is intentionally minimal and self-describing rather than
 * mirroring PDA's Win32 SaveLog struct: the original spec's binary
 * header has not been reverse-engineered with confidence (reports/12
 * §3.2 covers only the externally visible behaviour, not the on-disk
 * layout). Future compatibility shims can add a `LogFormat` paramitem
 * if a Win32 reader needs to consume the file.
 *
 * ## Failure policy
 *
 * Any [IOException] during append (disk full, read-only filesystem,
 * non-existent parent we couldn't create, …) is swallowed. The NAC
 * responder pipeline must keep flowing — losing a log line is far
 * preferable to crashing a TCP worker mid-transaction. This mirrors
 * [cross.pda.nac.NacAutoResponder.emit]'s subscriber-error swallow.
 *
 * ## Threading
 *
 * The NacAutoResponder fans events out synchronously on a single TCP
 * worker thread; multiple workers (one per accepted client) may share
 * one logger instance via [cross.pda.app.nac.NacServerController]'s
 * subscriber list, so the writer is wrapped in `synchronized(lock)`
 * to serialise concurrent appends.
 */
class NacLogger(
    private val logDir: Path,
    private val fileName: String,
    private val clock: () -> Long = System::currentTimeMillis,
) : AutoCloseable {

    private val lock = Any()

    /** Opened lazily on first successful append; null until then or after [close]. */
    private var channel: FileChannel? = null

    /** Sticky after a fatal IO failure so we don't keep retrying every call. */
    private var failed: Boolean = false

    fun onEvent(event: NacResponderEvent) {
        when (event) {
            is NacResponderEvent.Request -> append(REQUEST_MARKER, event.bytes)
            is NacResponderEvent.Response -> append(RESPONSE_MARKER, event.bytes)
            else -> Unit
        }
    }

    private fun append(direction: Byte, payload: ByteArray) {
        synchronized(lock) {
            if (failed) return
            try {
                val ch = ensureChannel()
                val record = buildRecord(direction, clock(), payload)
                val buf = ByteBuffer.wrap(record)
                while (buf.hasRemaining()) ch.write(buf)
            } catch (_: IOException) {
                // Sticky failure: avoid retry storms after the first fault.
                failed = true
                // Best-effort close so the FD does not leak.
                try { channel?.close() } catch (_: IOException) { /* ignore */ }
                channel = null
            }
        }
    }

    private fun ensureChannel(): FileChannel {
        channel?.let { return it }
        Files.createDirectories(logDir)
        val opened = FileChannel.open(
            logDir.resolve(fileName),
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE,
            StandardOpenOption.APPEND,
        )
        channel = opened
        return opened
    }

    override fun close() {
        synchronized(lock) {
            try { channel?.close() } catch (_: IOException) { /* ignore */ }
            channel = null
        }
    }

    private companion object {
        private const val REQUEST_MARKER: Byte = 0x52 // 'R'
        private const val RESPONSE_MARKER: Byte = 0x54 // 'T'
        private const val LINE_TERMINATOR: Byte = 0x0A
        private const val HEADER_SIZE: Int = 1 + 8 // direction + timestamp
        private const val TRAILER_SIZE: Int = 1 // line terminator

        private fun buildRecord(direction: Byte, timestampMillis: Long, payload: ByteArray): ByteArray {
            val out = ByteArray(HEADER_SIZE + payload.size + TRAILER_SIZE)
            out[0] = direction
            // Big-endian 64-bit timestamp at +1..8.
            for (i in 0 until 8) {
                val shift = (7 - i) * 8
                out[1 + i] = ((timestampMillis ushr shift) and 0xFF).toByte()
            }
            System.arraycopy(payload, 0, out, HEADER_SIZE, payload.size)
            out[HEADER_SIZE + payload.size] = LINE_TERMINATOR
            return out
        }
    }
}
