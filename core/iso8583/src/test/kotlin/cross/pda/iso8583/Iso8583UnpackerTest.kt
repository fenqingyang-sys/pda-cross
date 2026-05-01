package cross.pda.iso8583

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlin.text.Charsets.US_ASCII

/**
 * Contract tests for [Iso8583Unpacker]. Byte-level spec mirrors the
 * packer's test suite so that `pack(unpack(x)) == x` holds.
 */
class Iso8583UnpackerTest : StringSpec({

    // ---- Primary KAT: Nac screenshot ----------------------------------------

    "unpacks the Nac screenshot KAT with 5 fixed fields (BCD + ASCII mix)" {
        // bit 24 N3 BCD odd-length: PDA-true wire is `01 11` (leading 0 pad,
        // value right-justified in the byte field). The previous KAT used
        // `11 1F` which was our packer's earlier (wrong) trailing-F output.
        val wireHex = "08102018010000800000010000075903042401 11 37 30 30 31 34 30 39 30"
        val bytes = Hex.decode(wireHex)

        val specs = mapOf(
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            12 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            13 to BitSpec(DataType.N, LengthType.FIXED, 4, Encoding.BCD),
            24 to BitSpec(DataType.N, LengthType.FIXED, 3, Encoding.BCD),
            41 to BitSpec(DataType.AN, LengthType.FIXED, 8, Encoding.ASCII),
        )

        val msg = Iso8583Unpacker.unpack(bytes, specs, mtiEncoding = Encoding.BCD)

        msg.mti shouldBe "0810"
        msg[3]!!.contentEquals("010000".toByteArray(US_ASCII)) shouldBe true
        msg[12]!!.contentEquals("075903".toByteArray(US_ASCII)) shouldBe true
        msg[13]!!.contentEquals("0424".toByteArray(US_ASCII)) shouldBe true
        msg[24]!!.contentEquals("111".toByteArray(US_ASCII)) shouldBe true
        msg[41]!!.contentEquals("70014090".toByteArray(US_ASCII)) shouldBe true
        msg.fields.size shouldBe 5
    }

    // ---- MTI encodings -------------------------------------------------------

    "unpacks an ASCII-encoded MTI (4 bytes of digits)" {
        // MTI "0200" as ASCII = 30 32 30 30; primary bitmap = 8 zero bytes (no fields)
        val bytes = Hex.decode("303230300000000000000000")
        val msg = Iso8583Unpacker.unpack(bytes, emptyMap(), mtiEncoding = Encoding.ASCII)
        msg.mti shouldBe "0200"
        msg.fields.size shouldBe 0
    }

    "rejects an ASCII MTI with non-digit bytes" {
        // "020A" -> 30 32 30 41 (0x41 is 'A', outside 0x30..0x39)
        val bytes = Hex.decode("303230410000000000000000")
        shouldThrow<IllegalArgumentException> {
            Iso8583Unpacker.unpack(bytes, emptyMap(), mtiEncoding = Encoding.ASCII)
        }
    }

    "rejects MTI encoding other than BCD or ASCII" {
        val bytes = Hex.decode("08100000000000000000")
        shouldThrow<IllegalArgumentException> {
            Iso8583Unpacker.unpack(bytes, emptyMap(), mtiEncoding = Encoding.BINARY)
        }
    }

    // ---- LLVAR / LLLVAR ------------------------------------------------------

    "unpacks an LLVAR-BCD field (bit 2, PAN up to 19 digits, BCD payload)" {
        // MTI 0200 BCD, bitmap bit 2 only -> 0x4000... primary, no secondary
        // LLVAR BCD length = 0x16 (22 nibbles)... wait, use 16 digits for PAN:
        // length prefix = 0x16 -> "16" = 16 digits; payload = 8 bytes BCD of "4111111111111111"
        val wireHex = buildString {
            append("0200")                    // MTI BCD
            append("4000000000000000")        // bitmap: bit 2 set
            append("16")                      // LLVAR BCD length = 16 digits
            append("4111111111111111")        // 8 bytes BCD = "4111111111111111"
        }
        val bytes = Hex.decode(wireHex)

        val specs = mapOf(
            2 to BitSpec(
                dataType = DataType.N,
                lengthType = LengthType.LLVAR,
                maxLength = 19,
                dataEncoding = Encoding.BCD,
                lengthEncoding = Encoding.BCD,
            ),
        )

        val msg = Iso8583Unpacker.unpack(bytes, specs)
        msg.mti shouldBe "0200"
        msg[2]!!.contentEquals("4111111111111111".toByteArray(US_ASCII)) shouldBe true
    }

    "unpacks an LLVAR-BCD field with odd-length digits (BCD right-pad F)" {
        // 15-digit PAN -> ceil(15/2) = 8 bytes; last nibble is F pad.
        // LLVAR BCD length = 0x15 = 15.
        val wireHex = buildString {
            append("0200")
            append("4000000000000000")
            append("15")                      // 15 digits
            append("411111111111111F")        // BCD "411111111111111" + F pad
        }
        val bytes = Hex.decode(wireHex)

        val specs = mapOf(
            2 to BitSpec(DataType.N, LengthType.LLVAR, 19, Encoding.BCD, Encoding.BCD),
        )
        val msg = Iso8583Unpacker.unpack(bytes, specs)
        msg[2]!!.contentEquals("411111111111111".toByteArray(US_ASCII)) shouldBe true
    }

    "unpacks an LLVAR N-field with non-decimal BCD nibbles by falling back to raw hex text" {
        val wireHex = buildString {
            append("0200")
            append("4000000000000000")        // bit 2 only
            append("32")                      // length 32 nibbles / chars
            append("C69996362AF4C3B9E04A381C02DE769F")
        }
        val bytes = Hex.decode(wireHex)
        val specs = mapOf(
            2 to BitSpec(DataType.N, LengthType.LLVAR, 48, Encoding.BCD, Encoding.BCD),
        )
        val msg = Iso8583Unpacker.unpack(bytes, specs)
        msg[2]!!.contentEquals("C69996362AF4C3B9E04A381C02DE769F".toByteArray(US_ASCII)) shouldBe true
    }

    "unpacks an LLLVAR-ASCII field (bit 48, additional data, 3-byte ASCII length)" {
        // "hello" -> length prefix ASCII "005" = 30 30 35; payload ASCII = 68 65 6c 6c 6f
        val wireHex = buildString {
            append("0200")                    // MTI BCD
            append("0000000000010000")        // bitmap: bit 48 only (byte 5 = 0x01)
            append("303035")                  // LLLVAR ASCII "005"
            append("68656C6C6F")              // "hello"
        }
        val bytes = Hex.decode(wireHex)

        val specs = mapOf(
            48 to BitSpec(
                dataType = DataType.ANS,
                lengthType = LengthType.LLLVAR,
                maxLength = 999,
                dataEncoding = Encoding.ASCII,
                lengthEncoding = Encoding.ASCII,
            ),
        )

        val msg = Iso8583Unpacker.unpack(bytes, specs)
        msg[48]!!.contentEquals("hello".toByteArray(US_ASCII)) shouldBe true
    }

    "unpacks an LLVAR-BINARY field (1-byte big-endian length prefix)" {
        // length 5 -> 0x05; payload = 5 ASCII bytes "hello"
        val wireHex = buildString {
            append("0200")
            append("0000000000010000")        // bit 48
            append("05")                      // LLVAR BINARY length = 0x05 = 5
            append("68656C6C6F")              // "hello"
        }
        val bytes = Hex.decode(wireHex)
        val specs = mapOf(
            48 to BitSpec(
                dataType = DataType.ANS,
                lengthType = LengthType.LLVAR,
                maxLength = 99,
                dataEncoding = Encoding.ASCII,
                lengthEncoding = Encoding.BINARY,
            ),
        )
        val msg = Iso8583Unpacker.unpack(bytes, specs)
        msg[48]!!.contentEquals("hello".toByteArray(US_ASCII)) shouldBe true
    }

    "unpacks an LLLVAR-BINARY field (2-byte big-endian length prefix, length 256)" {
        // length 256 -> 0x01 0x00; payload = 256 ASCII bytes (cycling)
        val payload = ByteArray(256) { ('A'.code + (it % 26)).toByte() }
        val wireHex = buildString {
            append("0200")
            append("0000000000010000")        // bit 48
            append("0100")                    // LLLVAR BINARY length = 256 BE
        }
        val bytes = Hex.decode(wireHex) + payload
        val specs = mapOf(
            48 to BitSpec(
                dataType = DataType.ANS,
                lengthType = LengthType.LLLVAR,
                maxLength = 999,
                dataEncoding = Encoding.ASCII,
                lengthEncoding = Encoding.BINARY,
            ),
        )
        val msg = Iso8583Unpacker.unpack(bytes, specs)
        msg[48]!!.contentEquals(payload) shouldBe true
    }

    "unpacks an LLLVAR-BCD field (stored as 4 BCD digits with leading zero)" {
        // LLLVAR BCD: 2 bytes -> "0xyz" with leading 0 nibble. Length = 5 -> "0005" -> 00 05.
        val wireHex = buildString {
            append("0200")
            append("0000000000010000")        // bit 48
            append("0005")                    // LLLVAR BCD "0005" = 5
            append("68656C6C6F")              // "hello"
        }
        val bytes = Hex.decode(wireHex)

        val specs = mapOf(
            48 to BitSpec(
                dataType = DataType.ANS,
                lengthType = LengthType.LLLVAR,
                maxLength = 999,
                dataEncoding = Encoding.ASCII,
                lengthEncoding = Encoding.BCD,
            ),
        )
        val msg = Iso8583Unpacker.unpack(bytes, specs)
        msg[48]!!.contentEquals("hello".toByteArray(US_ASCII)) shouldBe true
    }

    // ---- Secondary bitmap ---------------------------------------------------

    "unpacks a message with a secondary bitmap and a high-bit field (bit 65)" {
        // Bit 65 is the first bit of the secondary bitmap. Primary flag bit 1 is
        // set automatically in wire encoding.
        // 8 bytes of secondary: 80 00 00 00 00 00 00 00 (bit 65 = top of byte 8)
        // Field 65: N FIXED 4 ASCII -> 4 bytes of ASCII digits, say "1234"
        val wireHex = buildString {
            append("0200")
            append("80000000000000008000000000000000") // 16-byte bitmap, bit 65
            append("31323334")                          // "1234" ASCII
        }
        val bytes = Hex.decode(wireHex)

        val specs = mapOf(
            65 to BitSpec(DataType.N, LengthType.FIXED, 4, Encoding.ASCII),
        )
        val msg = Iso8583Unpacker.unpack(bytes, specs)
        msg[65]!!.contentEquals("1234".toByteArray(US_ASCII)) shouldBe true
    }

    // ---- Binary field --------------------------------------------------------

    "unpacks a B FIXED field (bit 64 MAC, 8 raw bytes, stored as-is)" {
        val wireHex = buildString {
            append("0200")
            append("0000000000000001")        // bit 64 only (last bit of primary)
            append("DEADBEEFCAFEBABE")
        }
        val bytes = Hex.decode(wireHex)
        val specs = mapOf(
            64 to BitSpec(DataType.B, LengthType.FIXED, 8, Encoding.BINARY),
        )
        val msg = Iso8583Unpacker.unpack(bytes, specs)
        msg[64]!!.contentEquals(Hex.decode("DEADBEEFCAFEBABE")) shouldBe true
    }

    // ---- Error cases ---------------------------------------------------------

    "drops a bit with no matching spec and stops parsing further bits (legacy PDA leniency)" {
        // Bitmap has bits 3, 4, 5 set; specs only define 3 and 4.
        // Bit 3 N FIXED 6 BCD -> 3 bytes "010000"
        // Bit 4 N FIXED 12 BCD -> 6 bytes "000000010000"
        // Bit 5 has no spec -> we should drop bit 5 and stop, keeping 3 & 4.
        // Trailing bytes after bit 5 don't matter — the wire is allowed to
        // carry whatever the unparsed bits were supposed to occupy.
        val wireHex = buildString {
            append("0200")                    // MTI BCD
            append("3800000000000000")        // bitmap: bits 3, 4, 5 set
            append("010000")                  // bit 3 payload (3 bytes BCD)
            append("000000010000")            // bit 4 payload (6 bytes BCD)
            append("DEADBEEF")                // would be bit 5 + tail; ignored
        }
        val bytes = Hex.decode(wireHex)
        val specs = mapOf(
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            4 to BitSpec(DataType.N, LengthType.FIXED, 12, Encoding.BCD),
        )
        val msg = Iso8583Unpacker.unpack(bytes, specs)
        msg.mti shouldBe "0200"
        msg.fields.size shouldBe 2
        msg[3]!!.contentEquals("010000".toByteArray(US_ASCII)) shouldBe true
        msg[4]!!.contentEquals("000000010000".toByteArray(US_ASCII)) shouldBe true
        msg[5] shouldBe null
    }

    "preserves all bits parsed before an unknown bit is encountered" {
        // bits 3, 12, 24 set; only 3 and 12 have specs. 24 should be dropped
        // and earlier bits 3 + 12 retained intact.
        val wireHex = buildString {
            append("0810")                    // MTI BCD
            append("2010010000000000")        // bitmap: bits 3, 12, 24
            append("010000")                  // bit 3 N FIXED 6 BCD = "010000"
            append("075903")                  // bit 12 N FIXED 6 BCD = "075903"
            append("0111")                    // would be bit 24; dropped
        }
        val bytes = Hex.decode(wireHex)
        val specs = mapOf(
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            12 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
        )
        val msg = Iso8583Unpacker.unpack(bytes, specs)
        msg.fields.size shouldBe 2
        msg[3]!!.contentEquals("010000".toByteArray(US_ASCII)) shouldBe true
        msg[12]!!.contentEquals("075903".toByteArray(US_ASCII)) shouldBe true
        msg[24] shouldBe null
    }

    "throws when there are trailing bytes after the last field" {
        // Same as the Nac KAT (PDA-true bit 24 wire) but with an extra FF byte tacked on.
        val wireHex = "08102018010000800000010000075903042401 11 37 30 30 31 34 30 39 30 FF"
        val bytes = Hex.decode(wireHex)
        val specs = mapOf(
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            12 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            13 to BitSpec(DataType.N, LengthType.FIXED, 4, Encoding.BCD),
            24 to BitSpec(DataType.N, LengthType.FIXED, 3, Encoding.BCD),
            41 to BitSpec(DataType.AN, LengthType.FIXED, 8, Encoding.ASCII),
        )
        val ex = shouldThrow<IllegalArgumentException> {
            Iso8583Unpacker.unpack(bytes, specs)
        }
        ex.message!! shouldContain "trailing"
    }

    "throws when ASCII length prefix digits are out of range" {
        // LLVAR ASCII length bytes should be 0x30..0x39; use 0x3A which is ':'.
        val wireHex = buildString {
            append("0200")
            append("4000000000000000")        // bit 2
            append("303A")                    // '0' ':' -> invalid ASCII digit
            append("31")                      // payload placeholder
        }
        val bytes = Hex.decode(wireHex)
        val specs = mapOf(
            2 to BitSpec(DataType.AN, LengthType.LLVAR, 19, Encoding.ASCII, Encoding.ASCII),
        )
        shouldThrow<IllegalArgumentException> {
            Iso8583Unpacker.unpack(bytes, specs)
        }
    }

    "throws when BCD length prefix exceeds the spec's maxLength" {
        // LLVAR BCD length = 0x25 = 25, but maxLength = 10.
        val wireHex = buildString {
            append("0200")
            append("4000000000000000")        // bit 2
            append("25")                      // length = 25
            // no payload – we fail before reading it
        }
        val bytes = Hex.decode(wireHex)
        val specs = mapOf(
            2 to BitSpec(DataType.N, LengthType.LLVAR, 10, Encoding.BCD, Encoding.BCD),
        )
        shouldThrow<IllegalArgumentException> {
            Iso8583Unpacker.unpack(bytes, specs)
        }
    }

    "throws when payload is truncated (fewer bytes than the declared length)" {
        // LLVAR BCD length = 0x10 = 16 digits -> 8 bytes payload; supply only 4.
        val wireHex = buildString {
            append("0200")
            append("4000000000000000")
            append("16")                      // 16 digits
            append("41111111")                // only 4 of 8 bytes
        }
        val bytes = Hex.decode(wireHex)
        val specs = mapOf(
            2 to BitSpec(DataType.N, LengthType.LLVAR, 19, Encoding.BCD, Encoding.BCD),
        )
        shouldThrow<IllegalArgumentException> {
            Iso8583Unpacker.unpack(bytes, specs)
        }
    }

    "throws when an N ASCII payload contains a non-digit byte" {
        // Bit 2 N FIXED 4 ASCII; payload "12A4" has 'A' at 0x41.
        val wireHex = buildString {
            append("0200")
            append("4000000000000000")
            append("31324134")                // "12A4" ASCII
        }
        val bytes = Hex.decode(wireHex)
        val specs = mapOf(
            2 to BitSpec(DataType.N, LengthType.FIXED, 4, Encoding.ASCII),
        )
        shouldThrow<IllegalArgumentException> {
            Iso8583Unpacker.unpack(bytes, specs)
        }
    }

    "throws when MTI bytes are too short" {
        val bytes = Hex.decode("08") // only one byte for a BCD MTI (needs 2)
        shouldThrow<IllegalArgumentException> {
            Iso8583Unpacker.unpack(bytes, emptyMap(), mtiEncoding = Encoding.BCD)
        }
    }

    "throws when the bitmap bytes are truncated" {
        // MTI ok, but only 4 bytes of bitmap (need 8 for primary).
        val bytes = Hex.decode("081020180100")
        shouldThrow<IllegalArgumentException> {
            Iso8583Unpacker.unpack(bytes, emptyMap())
        }
    }

    // ---- Empty-message round-trip -------------------------------------------

    "unpacks a no-fields message (MTI + all-zero bitmap)" {
        val bytes = Hex.decode("02000000000000000000")
        val msg = Iso8583Unpacker.unpack(bytes, emptyMap())
        msg.mti shouldBe "0200"
        msg.fields.size shouldBe 0
    }

    // ---- BCD pad-nibble validation on odd-length fields ---------------------

    "rejects a non-decimal nibble in a FIXED N field's data window" {
        // FIXED N3 BCD is right-justified: `01 1X` where the leading nibble is
        // the pad and the trailing 3 nibbles are the value. Wire `11 1A`
        // means data window = "11A" — 'A' is not 0..9, so the strict BCD
        // decoder rejects the field. (For FIXED we do not hex-fall-back —
        // that lenient path only makes sense for variable-length echo of
        // encrypted data; FIXED N is always real numeric content.)
        val bytes = Hex.decode(
            "0200" +
                "0000010000000000" + // bitmap with bit 24 set
                "111A",
        )
        val specs = mapOf(24 to BitSpec(DataType.N, LengthType.FIXED, 3, Encoding.BCD))
        shouldThrow<IllegalArgumentException> {
            Iso8583Unpacker.unpack(bytes, specs)
        }
    }

    "accepts the PDA-canonical leading-0 pad nibble on an odd-length FIXED N field" {
        // PDA wire convention for FIXED N3: leading `0` pad with value
        // right-justified in the byte field — `01 11` carries "111", `00 54`
        // carries "054". This is how legacy PDA encodes bit 22 / bit 24 etc.
        val bytes = Hex.decode("0200" + "0000010000000000" + "0111")
        val specs = mapOf(24 to BitSpec(DataType.N, LengthType.FIXED, 3, Encoding.BCD))
        val msg = Iso8583Unpacker.unpack(bytes, specs)
        msg[24] shouldBe "111".toByteArray(US_ASCII)
    }

    "accepts a leading-zero BCD pad nibble on an odd-length N field" {
        val bytes = Hex.decode("0200" + "0000010000000000" + "0555")
        val specs = mapOf(24 to BitSpec(DataType.N, LengthType.FIXED, 3, Encoding.BCD))
        val msg = Iso8583Unpacker.unpack(bytes, specs)
        msg[24] shouldBe "555".toByteArray(US_ASCII)
    }
})
