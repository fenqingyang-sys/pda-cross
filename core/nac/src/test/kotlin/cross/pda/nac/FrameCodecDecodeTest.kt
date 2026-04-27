package cross.pda.nac

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Decoder coverage for [FrameCodec.decode]. Asserts:
 *  - length is decoded first, then header is verified, then payload
 *  - exact-length consumption (LengthMismatch on trailing bytes, TooShort on
 *    insufficient bytes)
 *  - BCD/ASCII digit validation
 *
 * Mirrors the receive-side rules in reports/12 §4: "Recv detail — BCD Len /
 * ASCII / No Len / Header".
 */
class FrameCodecDecodeTest : StringSpec({

    "NONE + no header returns payload as-is with empty header" {
        val frame = byteArrayOf(0xAA.toByte(), 0xBB.toByte())
        val spec = FrameSpec(LengthFormat.NONE)
        val decoded = FrameCodec.decode(frame, spec)
        decoded shouldBe DecodedFrame(ByteArray(0), byteArrayOf(0xAA.toByte(), 0xBB.toByte()))
    }

    "NONE + header strips header then returns remainder as payload" {
        val header = byteArrayOf(0x60, 0x01)
        val frame = byteArrayOf(0x60, 0x01, 0xAA.toByte(), 0xBB.toByte())
        val spec = FrameSpec(LengthFormat.NONE, header)
        val decoded = FrameCodec.decode(frame, spec)
        decoded shouldBe DecodedFrame(header, byteArrayOf(0xAA.toByte(), 0xBB.toByte()))
    }

    "header mismatch raises HeaderMismatch" {
        val spec = FrameSpec(LengthFormat.NONE, byteArrayOf(0x60, 0x01))
        val frame = byteArrayOf(0x60, 0x02, 0xAA.toByte())
        shouldThrow<FrameException.HeaderMismatch> { FrameCodec.decode(frame, spec) }
    }

    "BCD + 3-byte payload decodes to exact payload" {
        val frame = byteArrayOf(0x00, 0x03, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
        val spec = FrameSpec(LengthFormat.BCD)
        val decoded = FrameCodec.decode(frame, spec)
        decoded.payload shouldBe byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
        decoded.header.size shouldBe 0
    }

    "BCD declared length > remaining bytes raises TooShort" {
        val frame = byteArrayOf(0x00, 0x05, 0xAA.toByte(), 0xBB.toByte())
        val spec = FrameSpec(LengthFormat.BCD)
        shouldThrow<FrameException.TooShort> { FrameCodec.decode(frame, spec) }
    }

    "BCD declared length < remaining bytes raises LengthMismatch" {
        val frame = byteArrayOf(0x00, 0x02, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
        val spec = FrameSpec(LengthFormat.BCD)
        shouldThrow<FrameException.LengthMismatch> { FrameCodec.decode(frame, spec) }
    }

    "BCD invalid nibble (0xA in length) raises InvalidBcdDigit" {
        // 0xA1 has high nibble 0xA which is not a decimal digit.
        val frame = byteArrayOf(0xA1.toByte(), 0x00)
        val spec = FrameSpec(LengthFormat.BCD)
        shouldThrow<FrameException.InvalidBcdDigit> { FrameCodec.decode(frame, spec) }
    }

    "ASCII + \"0003\" length decodes a 3-byte payload" {
        val frame = byteArrayOf(0x30, 0x30, 0x30, 0x33, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
        val spec = FrameSpec(LengthFormat.ASCII)
        val decoded = FrameCodec.decode(frame, spec)
        decoded.payload shouldBe byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
    }

    "ASCII non-digit byte in length raises InvalidAsciiDigit" {
        // 0x40 ('@') is not a decimal digit.
        val frame = byteArrayOf(0x40, 0x30, 0x30, 0x31, 0xAA.toByte())
        val spec = FrameSpec(LengthFormat.ASCII)
        shouldThrow<FrameException.InvalidAsciiDigit> { FrameCodec.decode(frame, spec) }
    }

    "BCD frame shorter than length prefix raises TooShort" {
        val spec = FrameSpec(LengthFormat.BCD)
        shouldThrow<FrameException.TooShort> { FrameCodec.decode(byteArrayOf(0x00), spec) }
    }

    "ASCII frame shorter than length prefix raises TooShort" {
        val spec = FrameSpec(LengthFormat.ASCII)
        shouldThrow<FrameException.TooShort> { FrameCodec.decode(byteArrayOf(0x30, 0x30), spec) }
    }

    "header present on input but shorter than spec.header raises TooShort" {
        val spec = FrameSpec(LengthFormat.NONE, byteArrayOf(0x60, 0x01, 0x00))
        shouldThrow<FrameException.TooShort> { FrameCodec.decode(byteArrayOf(0x60, 0x01), spec) }
    }

    "BCD with header reads length then strips header then payload" {
        val header = byteArrayOf(0x60, 0x00)
        val frame = byteArrayOf(0x00, 0x02, 0x60, 0x00, 0xAA.toByte(), 0xBB.toByte())
        val spec = FrameSpec(LengthFormat.BCD, header)
        val decoded = FrameCodec.decode(frame, spec)
        decoded shouldBe DecodedFrame(header, byteArrayOf(0xAA.toByte(), 0xBB.toByte()))
    }

    "BCD empty frame raises TooShort (socket read returned 0 bytes)" {
        val spec = FrameSpec(LengthFormat.BCD)
        shouldThrow<FrameException.TooShort> { FrameCodec.decode(ByteArray(0), spec) }
    }

    "ASCII empty frame raises TooShort (socket read returned 0 bytes)" {
        val spec = FrameSpec(LengthFormat.ASCII)
        shouldThrow<FrameException.TooShort> { FrameCodec.decode(ByteArray(0), spec) }
    }

    "BINARY + 3-byte payload decodes to exact payload" {
        val frame = byteArrayOf(0x00, 0x03, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
        val spec = FrameSpec(LengthFormat.BINARY)
        val decoded = FrameCodec.decode(frame, spec)
        decoded.payload shouldBe byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
        decoded.header.size shouldBe 0
    }

    "BINARY declared length > remaining bytes raises TooShort" {
        val frame = byteArrayOf(0x00, 0x05, 0xAA.toByte(), 0xBB.toByte())
        val spec = FrameSpec(LengthFormat.BINARY)
        shouldThrow<FrameException.TooShort> { FrameCodec.decode(frame, spec) }
    }

    "BINARY declared length < remaining bytes raises LengthMismatch" {
        val frame = byteArrayOf(0x00, 0x02, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
        val spec = FrameSpec(LengthFormat.BINARY)
        shouldThrow<FrameException.LengthMismatch> { FrameCodec.decode(frame, spec) }
    }

    "BINARY empty frame raises TooShort (socket read returned 0 bytes)" {
        val spec = FrameSpec(LengthFormat.BINARY)
        shouldThrow<FrameException.TooShort> { FrameCodec.decode(ByteArray(0), spec) }
    }

    "BINARY with header reads 2-byte length before verifying header" {
        val header = byteArrayOf(0x60, 0x00, 0x54, 0x03, 0x04)
        val frame = byteArrayOf(0x00, 0x02, *header, 0xAA.toByte(), 0xBB.toByte())
        val spec = FrameSpec(LengthFormat.BINARY, header)
        val decoded = FrameCodec.decode(frame, spec)
        decoded shouldBe DecodedFrame(header, byteArrayOf(0xAA.toByte(), 0xBB.toByte()))
    }
})
