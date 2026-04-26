package cross.pda.nac

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import kotlin.random.Random

/**
 * Roundtrip coverage: for each supported (LengthFormat × with/without header)
 * combination, `decode(encode(p, spec), spec).payload == p`.
 *
 * Also pins a large (1000-byte) BCD roundtrip to guard against silent
 * truncation or buffer-sizing regressions.
 */
class FrameCodecRoundtripTest : StringSpec({

    val header = byteArrayOf(0x60, 0x01, 0x00)

    "NONE roundtrips without header" {
        val payload = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val spec = FrameSpec(LengthFormat.NONE)
        FrameCodec.decode(FrameCodec.encode(payload, spec), spec).payload shouldBe payload
    }

    "NONE roundtrips with header" {
        val payload = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val spec = FrameSpec(LengthFormat.NONE, header)
        val decoded = FrameCodec.decode(FrameCodec.encode(payload, spec), spec)
        decoded.payload shouldBe payload
        decoded.header shouldBe header
    }

    "BCD roundtrips without header" {
        val payload = ByteArray(50) { (it and 0xFF).toByte() }
        val spec = FrameSpec(LengthFormat.BCD)
        FrameCodec.decode(FrameCodec.encode(payload, spec), spec).payload shouldBe payload
    }

    "BCD roundtrips with header" {
        val payload = ByteArray(50) { (it and 0xFF).toByte() }
        val spec = FrameSpec(LengthFormat.BCD, header)
        val decoded = FrameCodec.decode(FrameCodec.encode(payload, spec), spec)
        decoded.payload shouldBe payload
        decoded.header shouldBe header
    }

    "ASCII roundtrips without header" {
        val payload = ByteArray(77) { ('A'.code + (it % 26)).toByte() }
        val spec = FrameSpec(LengthFormat.ASCII)
        FrameCodec.decode(FrameCodec.encode(payload, spec), spec).payload shouldBe payload
    }

    "ASCII roundtrips with header" {
        val payload = ByteArray(77) { ('A'.code + (it % 26)).toByte() }
        val spec = FrameSpec(LengthFormat.ASCII, header)
        val decoded = FrameCodec.decode(FrameCodec.encode(payload, spec), spec)
        decoded.payload shouldBe payload
        decoded.header shouldBe header
    }

    "BCD roundtrips a 1000-byte random payload" {
        val rnd = Random(seed = 0xFEEDBEEFL)
        val payload = ByteArray(1000).also { rnd.nextBytes(it) }
        val spec = FrameSpec(LengthFormat.BCD)
        FrameCodec.decode(FrameCodec.encode(payload, spec), spec).payload shouldBe payload
    }

    "BINARY roundtrips without header (1-byte length)" {
        // 5-byte payload preceded by 0x05 length byte.
        val payload = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05)
        val spec = FrameSpec(LengthFormat.BINARY)
        FrameCodec.decode(FrameCodec.encode(payload, spec), spec).payload shouldBe payload
    }

    "BINARY roundtrips with header" {
        val payload = ByteArray(50) { (it and 0xFF).toByte() }
        val spec = FrameSpec(LengthFormat.BINARY, header)
        val decoded = FrameCodec.decode(FrameCodec.encode(payload, spec), spec)
        decoded.payload shouldBe payload
        decoded.header shouldBe header
    }

    "BINARY roundtrips a 255-byte payload (upper bound)" {
        val payload = ByteArray(255) { (it and 0xFF).toByte() }
        val spec = FrameSpec(LengthFormat.BINARY)
        FrameCodec.decode(FrameCodec.encode(payload, spec), spec).payload shouldBe payload
    }
})
