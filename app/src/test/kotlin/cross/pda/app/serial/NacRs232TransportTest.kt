package cross.pda.app.serial

import cross.pda.nac.FrameSpec
import cross.pda.nac.LengthFormat
import cross.pda.nac.NacResponder
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking

/**
 * Unit coverage for the framing logic in [NacRs232Transport]. The
 * underlying [SerialDriver] is constructed against an unreachable port
 * so we can build the transport without opening anything; the framer
 * is exercised via [NacRs232Transport.feedForTest] which bypasses the
 * jSerialComm read loop.
 *
 * Hardware loopback (`stop()` after a real `start()`) is not covered
 * here — see SerMonPage manual test plan.
 */
class NacRs232TransportTest : StringSpec({

    "start with LengthFormat.NONE rejects" {
        val driver = SerialDriver(SerialConfig(portName = "ghost"))
        val t = NacRs232Transport(
            driver = driver,
            frameSpec = FrameSpec(LengthFormat.NONE),
            responder = NacResponder { it },
        )
        shouldThrow<IllegalArgumentException> { t.start() }
        t.stop()
    }

    "BCD-framed request is decoded and an echoed response is encoded" {
        val driver = SerialDriver(SerialConfig(portName = "ghost"))
        val t = NacRs232Transport(
            driver = driver,
            frameSpec = FrameSpec(LengthFormat.BCD),
            // Echo responder: returns the same payload bytes — keeps
            // the test about framing, not 8583 logic.
            responder = NacResponder { it },
        )
        // Frame a 3-byte payload: BCD length prefix 0x0003 then the
        // body. NacRs232Transport should hand back a single encoded
        // response with the same payload.
        val request = byteArrayOf(0x00, 0x03, 0x41, 0x42, 0x43)
        val captured = mutableListOf<ByteArray>()
        runBlocking { t.feedForTest(request, captured) }
        captured shouldHaveSize 1
        captured[0].toList() shouldBe request.toList()
        t.stop()
    }

    "BCD length prefix with non-decimal nibble triggers resync" {
        val driver = SerialDriver(SerialConfig(portName = "ghost"))
        val errors = mutableListOf<String>()
        val t = NacRs232Transport(
            driver = driver,
            frameSpec = FrameSpec(LengthFormat.BCD),
            responder = NacResponder { it },
            onError = { errors += it },
        )
        // First two bytes 0xFF 0xFF cannot be valid BCD (nibbles > 9).
        // The framer should drop them one at a time, then decode the
        // valid frame that follows.
        val noisy = byteArrayOf(
            0xFF.toByte(), 0xFF.toByte(),
            0x00, 0x02, 0x41, 0x42,
        )
        val captured = mutableListOf<ByteArray>()
        runBlocking { t.feedForTest(noisy, captured) }
        captured shouldHaveSize 1
        captured[0].toList() shouldBe listOf<Byte>(0x00, 0x02, 0x41, 0x42)
        // Two noise bytes dropped → at least two resync error messages.
        errors.size shouldBe 2
        t.stop()
    }

    "ASCII-framed request decoded; partial frame returns nothing" {
        val driver = SerialDriver(SerialConfig(portName = "ghost"))
        val t = NacRs232Transport(
            driver = driver,
            frameSpec = FrameSpec(LengthFormat.ASCII),
            responder = NacResponder { it },
        )
        // ASCII length "0003" + body "ABC".
        val request = "0003ABC".toByteArray(Charsets.US_ASCII)
        val captured = mutableListOf<ByteArray>()
        runBlocking { t.feedForTest(request, captured) }
        captured shouldHaveSize 1

        // Only half the next frame arrives — framer must wait for the
        // rest, not throw.
        val partial = "0005AB".toByteArray(Charsets.US_ASCII)
        val captured2 = mutableListOf<ByteArray>()
        runBlocking { t.feedForTest(partial, captured2) }
        captured2 shouldHaveSize 0
        t.stop()
    }

    "BINARY-framed request decoded with header" {
        val driver = SerialDriver(SerialConfig(portName = "ghost"))
        val header = byteArrayOf(0x60, 0x00, 0x00, 0x00, 0x00)
        val t = NacRs232Transport(
            driver = driver,
            frameSpec = FrameSpec(LengthFormat.BINARY, header),
            responder = NacResponder { it },
        )
        // BINARY length 0x0003, header 5 bytes, payload 3 bytes.
        val request = byteArrayOf(
            0x00, 0x03,
            0x60, 0x00, 0x00, 0x00, 0x00,
            0x41, 0x42, 0x43,
        )
        val captured = mutableListOf<ByteArray>()
        runBlocking { t.feedForTest(request, captured) }
        captured shouldHaveSize 1
        captured[0].toList() shouldBe request.toList()
        t.stop()
    }
})
