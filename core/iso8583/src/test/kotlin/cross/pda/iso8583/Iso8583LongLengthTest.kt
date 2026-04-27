package cross.pda.iso8583

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Pack / unpack / roundtrip coverage for [LengthType.LLLLVAR] (4-digit
 * length prefix, 0..9999) and [LengthType.LLLLLVAR] (5-digit length
 * prefix, 0..99999) — the two variable-length types that map to PDA's
 * `t_iso8583.lenattr = 4` and `lenattr = 5` respectively.
 *
 * Wire-format specifics pinned here:
 *   - LLLLVAR BCD   -> 2 bytes, 4 BCD digits, no leading-zero padding
 *   - LLLLVAR ASCII -> 4 ASCII bytes
 *   - LLLLLVAR BCD  -> 3 bytes, 6 BCD digits, one leading `0` nibble
 *   - LLLLLVAR ASCII-> 5 ASCII bytes
 */
class Iso8583LongLengthTest : StringSpec({

    // ---- LLLLVAR wire format -------------------------------------------------

    "LLLLVAR BCD prefix uses 2 bytes with zero-padded 4 digits (length 9)" {
        val specs = mapOf(
            99 to BitSpec(DataType.N, LengthType.LLLLVAR, 9999, Encoding.BCD, Encoding.BCD),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to "123456789".toByteArray(Charsets.US_ASCII)),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        // After MTI (2 BCD bytes) + primary bitmap (8 bytes), prefix is "0009".
        // Bit 99 is in 65..128 -> secondary bitmap present -> 16 bitmap bytes.
        val prefixOffset = 2 + 16
        bytes.copyOfRange(prefixOffset, prefixOffset + 2) shouldBe Hex.decode("0009")
    }

    "LLLLVAR ASCII prefix uses 4 bytes (length 1234)" {
        val specs = mapOf(
            99 to BitSpec(DataType.ANS, LengthType.LLLLVAR, 9999, Encoding.ASCII, Encoding.ASCII),
        )
        val payload = ByteArray(1234) { ('a'.code + (it % 26)).toByte() }
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        // Bit 99 is in 65..128 -> secondary bitmap present -> 16 bitmap bytes.
        val prefixOffset = 2 + 16
        bytes.copyOfRange(prefixOffset, prefixOffset + 4) shouldBe
            "1234".toByteArray(Charsets.US_ASCII)
    }

    "LLLLVAR + N + BCD roundtrips" {
        val specs = mapOf(
            99 to BitSpec(DataType.N, LengthType.LLLLVAR, 9999, Encoding.BCD, Encoding.BCD),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to "123456789".toByteArray(Charsets.US_ASCII)),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        Iso8583Unpacker.unpack(bytes, specs) shouldBe msg
    }

    "LLLLVAR + ANS + ASCII roundtrips with a 1234-byte payload" {
        val specs = mapOf(
            99 to BitSpec(DataType.ANS, LengthType.LLLLVAR, 9999, Encoding.ASCII, Encoding.ASCII),
        )
        val payload = ByteArray(1234) { ('a'.code + (it % 26)).toByte() }
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        Iso8583Unpacker.unpack(bytes, specs) shouldBe msg
    }

    "zero-length LLLLVAR roundtrips (prefix 0x00 0x00, empty payload)" {
        val specs = mapOf(
            99 to BitSpec(DataType.N, LengthType.LLLLVAR, 9999, Encoding.BCD, Encoding.BCD),
            39 to BitSpec(DataType.AN, LengthType.FIXED, 3, Encoding.ASCII),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(
                99 to ByteArray(0),
                39 to "00 ".toByteArray(Charsets.US_ASCII),
            ),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        Iso8583Unpacker.unpack(bytes, specs) shouldBe msg
    }

    "LLLLVAR rejects length > spec.maxLength (boundary 9999)" {
        val specs = mapOf(
            99 to BitSpec(DataType.N, LengthType.LLLLVAR, 9999, Encoding.BCD, Encoding.BCD),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to ByteArray(10_000) { 0x31 }), // 10000 digits, one over max
        )
        shouldThrow<IllegalArgumentException> { Iso8583Packer.pack(msg, specs) }
    }

    "LLLLVAR BCD prefix at full-width max length pins 0x99 0x99" {
        // Guards against "9999" accidentally being treated as odd/padded.
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLVAR, 9999, Encoding.BINARY, Encoding.BCD),
        )
        val payload = ByteArray(9999) { 0x00 }
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        val prefixOffset = 2 + 16
        bytes.copyOfRange(prefixOffset, prefixOffset + 2) shouldBe Hex.decode("9999")
    }

    // ---- LLLLLVAR wire format ------------------------------------------------

    "LLLLLVAR BCD prefix uses 3 bytes with a leading-0 nibble (length 50)" {
        // length 50 -> digits "00050" -> pad-even "000050" -> 0x00 0x00 0x50
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLLVAR, 99999, Encoding.BINARY, Encoding.BCD),
        )
        val payload = ByteArray(50) { (it and 0xFF).toByte() }
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        // Bit 99 is in 65..128 -> secondary bitmap present -> 16 bitmap bytes.
        val prefixOffset = 2 + 16
        bytes.copyOfRange(prefixOffset, prefixOffset + 3) shouldBe Hex.decode("000050")
    }

    "LLLLLVAR ASCII prefix uses 5 bytes (length 300)" {
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLLVAR, 99999, Encoding.BINARY, Encoding.ASCII),
        )
        val payload = ByteArray(300) { (it and 0xFF).toByte() }
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        // Bit 99 is in 65..128 -> secondary bitmap present -> 16 bitmap bytes.
        val prefixOffset = 2 + 16
        bytes.copyOfRange(prefixOffset, prefixOffset + 5) shouldBe
            "00300".toByteArray(Charsets.US_ASCII)
    }

    "LLLLLVAR + B + BCD roundtrips at 12345 bytes" {
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLLVAR, 99999, Encoding.BINARY, Encoding.BCD),
        )
        val payload = ByteArray(12345) { (it and 0xFF).toByte() }
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        Iso8583Unpacker.unpack(bytes, specs) shouldBe msg
    }

    "LLLLLVAR + ANS + ASCII roundtrips at 5000 chars" {
        val specs = mapOf(
            99 to BitSpec(DataType.ANS, LengthType.LLLLLVAR, 99999, Encoding.ASCII, Encoding.ASCII),
        )
        val payload = ByteArray(5000) { ('A'.code + (it % 26)).toByte() }
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        Iso8583Unpacker.unpack(bytes, specs) shouldBe msg
    }

    "LLLLLVAR rejects length > spec.maxLength (boundary 99999)" {
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLLVAR, 99999, Encoding.BINARY, Encoding.BCD),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to ByteArray(100_000) { 0x00 }),
        )
        shouldThrow<IllegalArgumentException> { Iso8583Packer.pack(msg, specs) }
    }

    "LLLLLVAR BCD prefix at full-width max length pins 0x09 0x99 0x99" {
        // Digits "99999" -> pad-even "099999" -> 0x09 0x99 0x99.
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLLVAR, 99999, Encoding.BINARY, Encoding.BCD),
        )
        val payload = ByteArray(99_999) { 0x00 }
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        val prefixOffset = 2 + 16
        bytes.copyOfRange(prefixOffset, prefixOffset + 3) shouldBe Hex.decode("099999")
    }

    // ---- LLLLVAR BINARY length encoding (2 bytes big-endian, 0..65535) -------

    "LLLLVAR BINARY prefix uses 2 bytes big-endian (length 0x1234)" {
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLVAR, 9999, Encoding.BINARY, Encoding.BINARY),
        )
        val payload = ByteArray(0x1234) { (it and 0xFF).toByte() }
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        val prefixOffset = 2 + 16 // bit 99 -> secondary bitmap -> 16 bytes
        bytes.copyOfRange(prefixOffset, prefixOffset + 2) shouldBe Hex.decode("1234")
    }

    "LLLLVAR + B + BINARY length roundtrips at 4660 bytes" {
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLVAR, 9999, Encoding.BINARY, Encoding.BINARY),
        )
        val payload = ByteArray(4660) { (it and 0xFF).toByte() } // 0x1234
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        Iso8583Unpacker.unpack(bytes, specs) shouldBe msg
    }

    "LLLLVAR BINARY at full-width max length pins 0x27 0x0F (9999)" {
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLVAR, 9999, Encoding.BINARY, Encoding.BINARY),
        )
        val payload = ByteArray(9999) { 0x00 }
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        val prefixOffset = 2 + 16
        bytes.copyOfRange(prefixOffset, prefixOffset + 2) shouldBe Hex.decode("270F")
    }

    // ---- LLLLLVAR BINARY length encoding (3 bytes big-endian, 0..16777215) ---

    "LLLLLVAR BINARY prefix uses 3 bytes big-endian (length 0x012345)" {
        // 0x012345 = 74565 — over 0xFFFF so the high byte is non-zero,
        // proving the encoder uses all three prefix bytes (not just two).
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLLVAR, 99999, Encoding.BINARY, Encoding.BINARY),
        )
        val payload = ByteArray(74565) { (it and 0xFF).toByte() }
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        val prefixOffset = 2 + 16
        bytes.copyOfRange(prefixOffset, prefixOffset + 3) shouldBe Hex.decode("012345")
    }

    "LLLLLVAR + B + BINARY length roundtrips at 50000 bytes" {
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLLVAR, 99999, Encoding.BINARY, Encoding.BINARY),
        )
        val payload = ByteArray(50_000) { (it and 0xFF).toByte() }
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        Iso8583Unpacker.unpack(bytes, specs) shouldBe msg
    }

    "LLLLLVAR BINARY at full-width max length pins 0x01 0x86 0x9F (99999)" {
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLLVAR, 99999, Encoding.BINARY, Encoding.BINARY),
        )
        val payload = ByteArray(99_999) { 0x00 }
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        val prefixOffset = 2 + 16
        bytes.copyOfRange(prefixOffset, prefixOffset + 3) shouldBe Hex.decode("01869F")
    }

    // ---- Mixed LL / LLL / LLLL / LLLLL in a single message -------------------

    "message mixing LL / LLL / LLLL / LLLLL length prefixes roundtrips" {
        val specs = mapOf(
            2  to BitSpec(DataType.N, LengthType.LLVAR,    19,    Encoding.BCD,    Encoding.BCD),
            48 to BitSpec(DataType.ANS, LengthType.LLLVAR,  999,   Encoding.ASCII,  Encoding.ASCII),
            62 to BitSpec(DataType.ANS, LengthType.LLLLVAR, 9999,  Encoding.ASCII,  Encoding.ASCII),
            63 to BitSpec(DataType.B, LengthType.LLLLLVAR, 99999, Encoding.BINARY, Encoding.BCD),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(
                2  to "12345".toByteArray(Charsets.US_ASCII),
                48 to "short ans".toByteArray(Charsets.US_ASCII),
                62 to ByteArray(1500) { ('a'.code + (it % 26)).toByte() },
                63 to ByteArray(20_000) { (it and 0xFF).toByte() },
            ),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        Iso8583Unpacker.unpack(bytes, specs) shouldBe msg
    }
})
