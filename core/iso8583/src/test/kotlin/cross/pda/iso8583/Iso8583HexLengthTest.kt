package cross.pda.iso8583

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Coverage for the V11 NAC `NacFmt mode 1` length-prefix encoding:
 * the natural-length value is rendered as N ASCII hex characters,
 * one character per nibble.
 *
 *  - LL    -> 2 hex chars  (e.g. 12 -> "0C", 255 -> "FF")
 *  - LLL   -> 3 hex chars  (e.g. 255 -> "0FF")
 *  - LLLL  -> 4 hex chars  (e.g. 4095 -> "0FFF")
 *  - LLLLL -> 5 hex chars  (e.g. 65535 -> "0FFFF")
 *
 * This sits alongside the existing BCD / ASCII / BINARY length encodings
 * as a fourth option ([Encoding.ASCII_HEX]).
 */
class Iso8583HexLengthTest : StringSpec({

    // ---- LLVAR / 2-char hex prefix -----------------------------------------

    "LLVAR ASCII_HEX prefix uses 2 chars (length 12 -> '0C')" {
        val specs = mapOf(
            2 to BitSpec(DataType.N, LengthType.LLVAR, 19, Encoding.BCD, Encoding.ASCII_HEX),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(2 to "123456789012".toByteArray(Charsets.US_ASCII)),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        // After MTI (2 BCD bytes) + primary bitmap (8 bytes), prefix is "0C".
        val prefixOffset = 2 + 8
        bytes.copyOfRange(prefixOffset, prefixOffset + 2) shouldBe
            "0C".toByteArray(Charsets.US_ASCII)
    }

    "LLVAR ASCII_HEX prefix uses 2 chars (length 0 -> '00')" {
        val specs = mapOf(
            2 to BitSpec(DataType.N, LengthType.LLVAR, 19, Encoding.BCD, Encoding.ASCII_HEX),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(2 to ByteArray(0)),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        val prefixOffset = 2 + 8
        bytes.copyOfRange(prefixOffset, prefixOffset + 2) shouldBe
            "00".toByteArray(Charsets.US_ASCII)
    }

    "LLVAR + B + ASCII_HEX roundtrips at the boundary length 19" {
        val specs = mapOf(
            2 to BitSpec(DataType.B, LengthType.LLVAR, 19, Encoding.BINARY, Encoding.ASCII_HEX),
        )
        val payload = ByteArray(19) { (it and 0xFF).toByte() }
        val msg = Iso8583Message(mti = "0200", fields = mapOf(2 to payload))
        val bytes = Iso8583Packer.pack(msg, specs)
        Iso8583Unpacker.unpack(bytes, specs) shouldBe msg
    }

    // ---- LLLVAR / 3-char hex prefix ----------------------------------------

    "LLLVAR ASCII_HEX prefix uses 3 chars (length 255 -> '0FF')" {
        val specs = mapOf(
            48 to BitSpec(DataType.ANS, LengthType.LLLVAR, 999, Encoding.ASCII, Encoding.ASCII_HEX),
        )
        val payload = ByteArray(255) { ('a'.code + (it % 26)).toByte() }
        val msg = Iso8583Message(mti = "0200", fields = mapOf(48 to payload))
        val bytes = Iso8583Packer.pack(msg, specs)
        // After MTI + primary bitmap (8 bytes), prefix is "0FF".
        val prefixOffset = 2 + 8
        bytes.copyOfRange(prefixOffset, prefixOffset + 3) shouldBe
            "0FF".toByteArray(Charsets.US_ASCII)
    }

    "LLLVAR + ANS + ASCII_HEX roundtrips" {
        val specs = mapOf(
            48 to BitSpec(DataType.ANS, LengthType.LLLVAR, 999, Encoding.ASCII, Encoding.ASCII_HEX),
        )
        val payload = ByteArray(255) { ('a'.code + (it % 26)).toByte() }
        val msg = Iso8583Message(mti = "0200", fields = mapOf(48 to payload))
        val bytes = Iso8583Packer.pack(msg, specs)
        Iso8583Unpacker.unpack(bytes, specs) shouldBe msg
    }

    "LLLVAR ASCII_HEX prefix at the LLLVAR decimal cap pins '3E7' (length 999)" {
        // The packer's LLLVAR_MAX_LENGTH cap (= 999) is the binding constraint
        // on the natural length even when the prefix encoding could carry up
        // to 0xFFF. The wire prefix here is "3E7" (== 999 hex), which still
        // proves the encoder uses all three hex chars and zero-pads on the
        // left for shorter values.
        val specs = mapOf(
            48 to BitSpec(DataType.B, LengthType.LLLVAR, 999, Encoding.BINARY, Encoding.ASCII_HEX),
        )
        val payload = ByteArray(999) { (it and 0xFF).toByte() }
        val msg = Iso8583Message(mti = "0200", fields = mapOf(48 to payload))
        val bytes = Iso8583Packer.pack(msg, specs)
        val prefixOffset = 2 + 8
        bytes.copyOfRange(prefixOffset, prefixOffset + 3) shouldBe
            "3E7".toByteArray(Charsets.US_ASCII)
    }

    // ---- LLLLVAR / 4-char hex prefix ---------------------------------------

    "LLLLVAR ASCII_HEX prefix uses 4 chars (length 4660 -> '1234')" {
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLVAR, 9999, Encoding.BINARY, Encoding.ASCII_HEX),
        )
        val payload = ByteArray(0x1234) { (it and 0xFF).toByte() }
        val msg = Iso8583Message(mti = "0200", fields = mapOf(99 to payload))
        val bytes = Iso8583Packer.pack(msg, specs)
        // Bit 99 -> secondary bitmap -> 16 bytes.
        val prefixOffset = 2 + 16
        bytes.copyOfRange(prefixOffset, prefixOffset + 4) shouldBe
            "1234".toByteArray(Charsets.US_ASCII)
    }

    "LLLLVAR + B + ASCII_HEX roundtrips at length 0" {
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLVAR, 9999, Encoding.BINARY, Encoding.ASCII_HEX),
        )
        val msg = Iso8583Message(mti = "0200", fields = mapOf(99 to ByteArray(0)))
        val bytes = Iso8583Packer.pack(msg, specs)
        Iso8583Unpacker.unpack(bytes, specs) shouldBe msg
    }

    "LLLLVAR + B + ASCII_HEX roundtrips at length 4660" {
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLVAR, 9999, Encoding.BINARY, Encoding.ASCII_HEX),
        )
        val payload = ByteArray(0x1234) { (it and 0xFF).toByte() }
        val msg = Iso8583Message(mti = "0200", fields = mapOf(99 to payload))
        val bytes = Iso8583Packer.pack(msg, specs)
        Iso8583Unpacker.unpack(bytes, specs) shouldBe msg
    }

    // ---- LLLLLVAR / 5-char hex prefix --------------------------------------

    "LLLLLVAR ASCII_HEX prefix uses 5 chars (length 65535 -> '0FFFF')" {
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLLVAR, 99999, Encoding.BINARY, Encoding.ASCII_HEX),
        )
        val payload = ByteArray(65_535) { (it and 0xFF).toByte() }
        val msg = Iso8583Message(mti = "0200", fields = mapOf(99 to payload))
        val bytes = Iso8583Packer.pack(msg, specs)
        val prefixOffset = 2 + 16
        bytes.copyOfRange(prefixOffset, prefixOffset + 5) shouldBe
            "0FFFF".toByteArray(Charsets.US_ASCII)
    }

    "LLLLLVAR + B + ASCII_HEX roundtrips at length 65535" {
        val specs = mapOf(
            99 to BitSpec(DataType.B, LengthType.LLLLLVAR, 99999, Encoding.BINARY, Encoding.ASCII_HEX),
        )
        val payload = ByteArray(65_535) { (it and 0xFF).toByte() }
        val msg = Iso8583Message(mti = "0200", fields = mapOf(99 to payload))
        val bytes = Iso8583Packer.pack(msg, specs)
        Iso8583Unpacker.unpack(bytes, specs) shouldBe msg
    }

    // ---- Decode error paths ------------------------------------------------

    "unpack rejects an LLVAR ASCII_HEX prefix with a non-hex char" {
        val specs = mapOf(
            2 to BitSpec(DataType.N, LengthType.LLVAR, 19, Encoding.BCD, Encoding.ASCII_HEX),
        )
        // Hand-build wire bytes: BCD MTI 0200 + primary bitmap with bit 2 set
        // + ASCII length prefix "0G" (G is not hex) + 1 byte of payload.
        val mti = byteArrayOf(0x02, 0x00)
        val bitmap = ByteArray(8).also { it[0] = 0x40.toByte() } // bit 2
        val badPrefix = "0G".toByteArray(Charsets.US_ASCII)
        val body = byteArrayOf(0x00)
        val wire = mti + bitmap + badPrefix + body
        shouldThrow<IllegalArgumentException> {
            Iso8583Unpacker.unpack(wire, specs)
        }
    }

    // ---- Mixed BCD + ASCII_HEX in a single message -------------------------

    "message mixing BCD-length and ASCII_HEX-length fields roundtrips" {
        val specs = mapOf(
            2  to BitSpec(DataType.N,   LengthType.LLVAR,    19,    Encoding.BCD,    Encoding.BCD),
            48 to BitSpec(DataType.ANS, LengthType.LLLVAR,   999,   Encoding.ASCII,  Encoding.ASCII_HEX),
            62 to BitSpec(DataType.B,   LengthType.LLLLVAR,  9999,  Encoding.BINARY, Encoding.ASCII_HEX),
            63 to BitSpec(DataType.B,   LengthType.LLLLLVAR, 99999, Encoding.BINARY, Encoding.ASCII_HEX),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(
                2  to "12345".toByteArray(Charsets.US_ASCII),
                48 to "an ascii_hex prefixed field".toByteArray(Charsets.US_ASCII),
                62 to ByteArray(1500) { (it and 0xFF).toByte() },
                63 to ByteArray(20_000) { (it and 0xFF).toByte() },
            ),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        Iso8583Unpacker.unpack(bytes, specs) shouldBe msg
    }
})
