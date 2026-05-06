package cross.pda.nac

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import kotlin.random.Random

/**
 * Coverage for [StxEtxLrcCodec], the V11 NAC framing codec extracted from
 * `pda_nac_proxy.dll PdaNacProxy_NacFmt_Encode`.
 *
 * Frame layout:
 *   STX (0x02) | LL (2 bytes, big-endian) | body | ETX (0x03) | LRC (1 byte)
 * LRC is the XOR of LL_hi, LL_lo, ETX, and every body byte.
 *
 * Two length encodings are supported (matches PDA's `length_mode`):
 *   - [StxEtxLrcCodec.LengthMode.BINARY]      — raw 2-byte big-endian
 *   - [StxEtxLrcCodec.LengthMode.BCD_PACKED]  — 4 BCD digits in 2 bytes
 *
 * Body upper bound is `0xfc00` (64512) bytes — the limit the DLL enforces.
 */
class StxEtxLrcCodecTest : StringSpec({

    // ---- BINARY length-mode round trips -----------------------------------

    "encode/decode round trips empty body" {
        val body = ByteArray(0)
        val frame = StxEtxLrcCodec.encode(body)
        // STX + 2-byte LL + ETX + LRC = 5 bytes.
        frame.size shouldBe 5
        StxEtxLrcCodec.decode(frame) shouldBe body
    }

    "encode/decode round trips a 1-byte body" {
        val body = byteArrayOf(0x42)
        val frame = StxEtxLrcCodec.encode(body)
        StxEtxLrcCodec.decode(frame) shouldBe body
    }

    "encode/decode round trips a body at the 0xfc00 upper bound" {
        val body = ByteArray(0xfc00) { (it and 0xFF).toByte() }
        val frame = StxEtxLrcCodec.encode(body)
        // STX + 2-byte LL + body + ETX + LRC.
        frame.size shouldBe 0xfc00 + 5
        StxEtxLrcCodec.decode(frame) shouldBe body
    }

    "encode rejects a body larger than 0xfc00" {
        val body = ByteArray(0xfc00 + 1)
        shouldThrow<IllegalArgumentException> { StxEtxLrcCodec.encode(body) }
    }

    "encode/decode round trips a 1024-byte random body" {
        val body = ByteArray(1024).also { Random(seed = 0xC0FFEEL).nextBytes(it) }
        val frame = StxEtxLrcCodec.encode(body)
        StxEtxLrcCodec.decode(frame) shouldBe body
    }

    // ---- BCD_PACKED length-mode round trips --------------------------------

    "BCD_PACKED encode/decode round trips a 12-byte body" {
        val body = ByteArray(12) { (it + 1).toByte() }
        val frame = StxEtxLrcCodec.encode(body, StxEtxLrcCodec.LengthMode.BCD_PACKED)
        // length 12 -> BCD packed "0012" -> 0x00 0x12 (note: BCD digits, not binary).
        frame[1] shouldBe 0x00
        frame[2] shouldBe 0x12
        StxEtxLrcCodec.decode(frame, StxEtxLrcCodec.LengthMode.BCD_PACKED) shouldBe body
    }

    "BCD_PACKED encode/decode round trips a 1234-byte body" {
        val body = ByteArray(1234) { (it and 0xFF).toByte() }
        val frame = StxEtxLrcCodec.encode(body, StxEtxLrcCodec.LengthMode.BCD_PACKED)
        // 1234 -> BCD digits "1234" -> 0x12 0x34.
        frame[1] shouldBe 0x12
        frame[2] shouldBe 0x34
        StxEtxLrcCodec.decode(frame, StxEtxLrcCodec.LengthMode.BCD_PACKED) shouldBe body
    }

    "BCD_PACKED rejects a body length whose decimal exceeds 4 BCD digits" {
        // length 10000 cannot fit in 4 BCD digits (max 9999), even though
        // 10000 < 0xfc00. Encoder must reject *before* attempting to pack.
        val body = ByteArray(10_000)
        shouldThrow<IllegalArgumentException> {
            StxEtxLrcCodec.encode(body, StxEtxLrcCodec.LengthMode.BCD_PACKED)
        }
    }

    // ---- Hand-computed wire-format KAT -------------------------------------

    "BINARY frame for body {0x10, 0x20, 0x30} pins exact wire bytes and LRC" {
        val body = byteArrayOf(0x10, 0x20, 0x30)
        val frame = StxEtxLrcCodec.encode(body)
        // STX=02, LL=00 03, body=10 20 30, ETX=03,
        // LRC = 0x00 ^ 0x03 ^ 0x03 ^ 0x10 ^ 0x20 ^ 0x30 = 0x00.
        frame shouldBe byteArrayOf(
            0x02,
            0x00, 0x03,
            0x10, 0x20, 0x30,
            0x03,
            0x00,
        )
    }

    "empty-body BINARY frame pins exact wire bytes and LRC" {
        // STX=02, LL=00 00, ETX=03, LRC = 0x00 ^ 0x00 ^ 0x03 = 0x03.
        StxEtxLrcCodec.encode(ByteArray(0)) shouldBe byteArrayOf(
            0x02, 0x00, 0x00, 0x03, 0x03,
        )
    }

    // ---- Decode error paths ------------------------------------------------

    "decode rejects a frame missing STX" {
        // First byte != 0x02.
        val frame = byteArrayOf(0x01, 0x00, 0x00, 0x03, 0x03)
        shouldThrow<StxEtxLrcCodec.DecodeError> { StxEtxLrcCodec.decode(frame) }
    }

    "decode rejects a frame with wrong ETX placement" {
        // STX=02, LL=00 03, body=10 20 30, ETX byte set to 0xFF.
        val frame = byteArrayOf(0x02, 0x00, 0x03, 0x10, 0x20, 0x30, 0xFF.toByte(), 0x00)
        shouldThrow<StxEtxLrcCodec.DecodeError> { StxEtxLrcCodec.decode(frame) }
    }

    "decode rejects a frame with bad LRC" {
        // Same wire as the KAT above but with LRC flipped.
        val frame = byteArrayOf(0x02, 0x00, 0x03, 0x10, 0x20, 0x30, 0x03, 0x7F)
        shouldThrow<StxEtxLrcCodec.DecodeError> { StxEtxLrcCodec.decode(frame) }
    }

    "decode rejects a length prefix larger than the available body" {
        // LL claims 100 body bytes but only 3 are present.
        val frame = byteArrayOf(0x02, 0x00, 0x64, 0x10, 0x20, 0x30, 0x03, 0x00)
        shouldThrow<StxEtxLrcCodec.DecodeError> { StxEtxLrcCodec.decode(frame) }
    }

    "decode rejects a frame shorter than the minimal 5-byte envelope" {
        shouldThrow<StxEtxLrcCodec.DecodeError> {
            StxEtxLrcCodec.decode(byteArrayOf(0x02, 0x00, 0x00, 0x03))
        }
    }

    "decode rejects BCD_PACKED frame whose length nibbles are not BCD" {
        // LL nibble 0xA is not a valid BCD digit. Body bytes: none claimed
        // (0xA0 -> attempt to parse 4 nibbles as decimal fails).
        val frame = byteArrayOf(0x02, 0xA0.toByte(), 0x00, 0x03, 0xA3.toByte())
        shouldThrow<StxEtxLrcCodec.DecodeError> {
            StxEtxLrcCodec.decode(frame, StxEtxLrcCodec.LengthMode.BCD_PACKED)
        }
    }
})
