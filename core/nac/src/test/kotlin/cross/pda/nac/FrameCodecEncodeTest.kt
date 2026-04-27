package cross.pda.nac

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Encoder coverage for [FrameCodec.encode]. Each test pins a specific wire
 * layout so reports/12 "BCD Len / Ascii / No Len / Header" semantics remain
 * frozen even if the implementation is refactored.
 *
 * Wire layout under test: `[length][header][payload]`
 *   - length counts only the payload (not header, not the length prefix itself)
 *   - BCD length is 2 bytes, 4 packed decimal digits
 *   - ASCII length is 4 bytes, 4 decimal characters
 *   - NONE emits no length prefix
 */
class FrameCodecEncodeTest : StringSpec({

    "NONE + no header returns payload identical" {
        val payload = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
        val spec = FrameSpec(LengthFormat.NONE)
        FrameCodec.encode(payload, spec) shouldBe payload
    }

    "NONE + header prepends header bytes then payload" {
        val payload = byteArrayOf(0xAA.toByte(), 0xBB.toByte())
        val header = byteArrayOf(0x60, 0x01, 0x00)
        val spec = FrameSpec(LengthFormat.NONE, header)
        FrameCodec.encode(payload, spec) shouldBe
            byteArrayOf(0x60, 0x01, 0x00, 0xAA.toByte(), 0xBB.toByte())
    }

    "BCD + no header + 3-byte payload emits 0x00 0x03 length prefix" {
        val payload = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
        val spec = FrameSpec(LengthFormat.BCD)
        FrameCodec.encode(payload, spec) shouldBe
            byteArrayOf(0x00, 0x03, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
    }

    "BCD + 123-byte payload emits 0x01 0x23 length prefix" {
        val payload = ByteArray(123) { 0x41 }
        val spec = FrameSpec(LengthFormat.BCD)
        val out = FrameCodec.encode(payload, spec)
        out.size shouldBe 2 + 123
        out.copyOfRange(0, 2) shouldBe byteArrayOf(0x01, 0x23)
    }

    "BCD + 9999-byte payload emits 0x99 0x99 length prefix (upper bound)" {
        val payload = ByteArray(9999) { 0x00 }
        val spec = FrameSpec(LengthFormat.BCD)
        val out = FrameCodec.encode(payload, spec)
        out.size shouldBe 2 + 9999
        out.copyOfRange(0, 2) shouldBe byteArrayOf(0x99.toByte(), 0x99.toByte())
    }

    "BCD rejects payloads > 9999 bytes" {
        val payload = ByteArray(10_000) { 0x00 }
        val spec = FrameSpec(LengthFormat.BCD)
        shouldThrow<IllegalArgumentException> { FrameCodec.encode(payload, spec) }
    }

    "ASCII + 123-byte payload emits \"0123\" length prefix" {
        val payload = ByteArray(123) { 0x41 }
        val spec = FrameSpec(LengthFormat.ASCII)
        val out = FrameCodec.encode(payload, spec)
        out.size shouldBe 4 + 123
        out.copyOfRange(0, 4) shouldBe byteArrayOf(0x30, 0x31, 0x32, 0x33)
    }

    "ASCII + 1-byte payload emits \"0001\" length prefix" {
        val payload = byteArrayOf(0x7F)
        val spec = FrameSpec(LengthFormat.ASCII)
        FrameCodec.encode(payload, spec) shouldBe
            byteArrayOf(0x30, 0x30, 0x30, 0x31, 0x7F)
    }

    "ASCII + 9999 payload with header places length before header then payload" {
        val header = byteArrayOf(0x60, 0x00, 0x31)
        val payload = ByteArray(9999) { 0x55 }
        val spec = FrameSpec(LengthFormat.ASCII, header)
        val out = FrameCodec.encode(payload, spec)
        out.size shouldBe 3 + 4 + 9999
        out.copyOfRange(0, 4) shouldBe byteArrayOf(0x39, 0x39, 0x39, 0x39)
        out.copyOfRange(4, 7) shouldBe header
    }

    "BCD + empty payload still emits 0x00 0x00 length prefix" {
        val spec = FrameSpec(LengthFormat.BCD)
        FrameCodec.encode(ByteArray(0), spec) shouldBe byteArrayOf(0x00, 0x00)
    }

    "ASCII rejects payloads > 9999 bytes" {
        val payload = ByteArray(10_000) { 0x00 }
        val spec = FrameSpec(LengthFormat.ASCII)
        shouldThrow<IllegalArgumentException> { FrameCodec.encode(payload, spec) }
    }

    "BINARY + 5-byte payload emits 0x00 0x05 length prefix" {
        val payload = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte())
        val spec = FrameSpec(LengthFormat.BINARY)
        FrameCodec.encode(payload, spec) shouldBe
            byteArrayOf(0x00, 0x05, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte())
    }

    "BINARY + 256-byte payload emits 0x01 0x00 length prefix" {
        val payload = ByteArray(256) { 0x00 }
        val spec = FrameSpec(LengthFormat.BINARY)
        val out = FrameCodec.encode(payload, spec)
        out.size shouldBe 2 + 256
        out.copyOfRange(0, 2) shouldBe byteArrayOf(0x01, 0x00)
    }

    "BINARY rejects payloads > 65535 bytes" {
        val payload = ByteArray(65_536) { 0x00 }
        val spec = FrameSpec(LengthFormat.BINARY)
        shouldThrow<IllegalArgumentException> { FrameCodec.encode(payload, spec) }
    }

    "BINARY + empty payload still emits 0x00 0x00 length prefix" {
        val spec = FrameSpec(LengthFormat.BINARY)
        FrameCodec.encode(ByteArray(0), spec) shouldBe byteArrayOf(0x00, 0x00)
    }
})
