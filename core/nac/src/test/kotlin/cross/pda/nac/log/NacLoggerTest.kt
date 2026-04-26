package cross.pda.nac.log

import cross.pda.iso8583.Iso8583Message
import cross.pda.nac.NacResponderEvent
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path

/**
 * Unit tests for [NacLogger]. The logger appends one fixed-format
 * record per Request/Response event:
 *
 *  +0   1   direction marker: 0x52 ('R') for Request, 0x54 ('T') for Response
 *  +1   8   wall-clock millis since epoch (big-endian 64-bit)
 *  +9   N   raw wire bytes (no encoding, binary direct)
 *  +9+N 1   0x0A line terminator
 *
 * Tests pin the byte layout, parent-directory creation, and the
 * silent-IO-error policy (the responder pipeline must keep flowing
 * even if the disk is full / read-only).
 */
class NacLoggerTest : StringSpec({

    "writes Request record with R direction marker" {
        val dir = Files.createTempDirectory("nac-logger-test")
        try {
            val fileName = "nac_test.log"
            val payload = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05)
            val fixedClock = 0x0102030405060708L
            NacLogger(dir, fileName, clock = { fixedClock }).use { logger ->
                logger.onEvent(NacResponderEvent.Request(payload))
            }

            val file = dir.resolve(fileName)
            Files.exists(file) shouldBe true
            val bytes = Files.readAllBytes(file)
            bytes.size shouldBe (1 + 8 + payload.size + 1)
            bytes[0] shouldBe 'R'.code.toByte()
            // Bytes 1..8 are the timestamp big-endian.
            val tsBuf = ByteBuffer.wrap(bytes, 1, 8)
            tsBuf.long shouldBe fixedClock
            // Payload follows.
            for (i in payload.indices) bytes[9 + i] shouldBe payload[i]
            // 0x0A line terminator at the end.
            bytes[9 + payload.size] shouldBe 0x0A.toByte()
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    "writes Response record with T direction marker" {
        val dir = Files.createTempDirectory("nac-logger-test")
        try {
            val fileName = "nac_test.log"
            val payload = byteArrayOf(0x10, 0x20, 0x88.toByte(), 0xFF.toByte())
            val fixedClock = 0x00112233_44556677L
            val emptyMessage = Iso8583Message(mti = "0110", fields = emptyMap())
            NacLogger(dir, fileName, clock = { fixedClock }).use { logger ->
                logger.onEvent(
                    NacResponderEvent.Response(emptyMessage, emptyMessage, payload),
                )
            }

            val bytes = Files.readAllBytes(dir.resolve(fileName))
            bytes.size shouldBe (1 + 8 + payload.size + 1)
            bytes[0] shouldBe 'T'.code.toByte()
            val tsBuf = ByteBuffer.wrap(bytes, 1, 8)
            tsBuf.long shouldBe fixedClock
            for (i in payload.indices) bytes[9 + i] shouldBe payload[i]
            bytes[9 + payload.size] shouldBe 0x0A.toByte()
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    "creates parent directory if missing" {
        val parent = Files.createTempDirectory("nac-logger-test")
        try {
            // logDir does not exist yet — the logger must create it on first append.
            val logDir = parent.resolve("does-not-exist-yet")
            Files.exists(logDir) shouldBe false

            val fileName = "nac_test.log"
            NacLogger(logDir, fileName, clock = { 1L }).use { logger ->
                logger.onEvent(NacResponderEvent.Request(byteArrayOf(0x11)))
            }

            Files.exists(logDir) shouldBe true
            Files.isDirectory(logDir) shouldBe true
            Files.size(logDir.resolve(fileName)) shouldBeGreaterThan 0L
        } finally {
            parent.toFile().deleteRecursively()
        }
    }

    "swallows IO errors silently" {
        // Force an IOException by passing a path whose parent is actually
        // a regular file, not a directory. Files.createDirectories will
        // throw FileAlreadyExistsException, which the logger must swallow.
        val parent = Files.createTempDirectory("nac-logger-test")
        try {
            val regularFile: Path = Files.createFile(parent.resolve("not-a-dir"))
            val logDir = regularFile.resolve("logs") // illegal: parent is a file

            val logger = NacLogger(logDir, "nac_bad.log", clock = { 1L })
            // No exception must escape onEvent / close even though IO will fail.
            logger.onEvent(NacResponderEvent.Request(byteArrayOf(0x01)))
            logger.onEvent(
                NacResponderEvent.Response(
                    Iso8583Message(mti = "0110", fields = emptyMap()),
                    Iso8583Message(mti = "0110", fields = emptyMap()),
                    byteArrayOf(0x02),
                ),
            )
            logger.close()
        } finally {
            parent.toFile().deleteRecursively()
        }
    }
})
