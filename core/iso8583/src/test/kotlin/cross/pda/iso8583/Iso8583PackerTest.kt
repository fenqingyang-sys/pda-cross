package cross.pda.iso8583

import cross.pda.codec.Hex
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

class Iso8583PackerTest : StringSpec({

    // ----- Primary KAT (matches the Nac screenshot) --------------------------

    "Nac screenshot KAT: 0810 with bits 3/12/13/24/41 packs to exact bytes" {
        val specs = mapOf(
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            12 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            13 to BitSpec(DataType.N, LengthType.FIXED, 4, Encoding.BCD),
            24 to BitSpec(DataType.N, LengthType.FIXED, 3, Encoding.BCD),
            41 to BitSpec(DataType.AN, LengthType.FIXED, 8, Encoding.ASCII),
        )
        val msg = Iso8583Message(
            mti = "0810",
            fields = mapOf(
                3 to "010000".toByteArray(Charsets.US_ASCII),
                12 to "075903".toByteArray(Charsets.US_ASCII),
                13 to "0424".toByteArray(Charsets.US_ASCII),
                24 to "111".toByteArray(Charsets.US_ASCII),
                41 to "70014090".toByteArray(Charsets.US_ASCII),
            ),
        )
        val expected = Hex.decode(
            "0810" + // MTI BCD
                "2018010000800000" + // bitmap
                "010000" + // bit 3 (n6 BCD)
                "075903" + // bit 12 (n6 BCD)
                "0424" + // bit 13 (n4 BCD)
                "0111" + // bit 24 (N3 BCD odd -> LEFT-pad '0', PDA-true)
                "3730303134303930", // bit 41 ASCII "70014090"
        )
        Iso8583Packer.pack(msg, specs) shouldBe expected
    }

    // ----- MTI encodings -----------------------------------------------------

    "MTI BCD: 0200 -> 0x02 0x00" {
        val bytes = Iso8583Packer.pack(
            Iso8583Message("0200", emptyMap()),
            emptyMap(),
            mtiEncoding = Encoding.BCD,
        )
        bytes shouldBe Hex.decode("0200" + "0000000000000000")
    }

    "MTI ASCII: 0200 -> 0x30 0x32 0x30 0x30 (4 bytes)" {
        val bytes = Iso8583Packer.pack(
            Iso8583Message("0200", emptyMap()),
            emptyMap(),
            mtiEncoding = Encoding.ASCII,
        )
        bytes shouldBe Hex.decode("30323030" + "0000000000000000")
    }

    "MTI BINARY encoding is rejected" {
        shouldThrow<IllegalArgumentException> {
            Iso8583Packer.pack(
                Iso8583Message("0200", emptyMap()),
                emptyMap(),
                mtiEncoding = Encoding.BINARY,
            )
        }
    }

    // ----- LLVAR variants ----------------------------------------------------

    "LLVAR BCD length prefix: an..19 ASCII payload of length 17" {
        val specs = mapOf(
            32 to BitSpec(DataType.AN, LengthType.LLVAR, 19, Encoding.ASCII, Encoding.BCD),
        )
        val value = "12345678901234567" // 17 chars
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(32 to value.toByteArray(Charsets.US_ASCII)),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        // MTI 0200, bitmap has bit 32, prefix 0x17, then ASCII payload
        val bitmap = Bitmap(setOf(32)).encode()
        val expected = Hex.decode("0200") + bitmap + byteArrayOf(0x17) + value.toByteArray(Charsets.US_ASCII)
        bytes shouldBe expected
    }

    "LLVAR ASCII length prefix: an..19 ASCII payload of length 17" {
        val specs = mapOf(
            32 to BitSpec(DataType.AN, LengthType.LLVAR, 19, Encoding.ASCII, Encoding.ASCII),
        )
        val value = "12345678901234567"
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(32 to value.toByteArray(Charsets.US_ASCII)),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        val bitmap = Bitmap(setOf(32)).encode()
        // ASCII "17" = 0x31 0x37
        val expected = Hex.decode("0200") + bitmap + byteArrayOf(0x31, 0x37) + value.toByteArray(Charsets.US_ASCII)
        bytes shouldBe expected
    }

    "LLVAR BCD N with odd-digit payload: 5 digits pack to 3 bytes with TRAILING-0 right-pad" {
        // prefix = 0x05 (BCD); payload 12345 -> 0x12 0x34 0x50.
        // PDA wire convention for N + LLVAR with odd-length: left-justify the
        // useful nibbles and append a single '0' nibble to make the byte
        // count whole. The receiver uses LL=05 to ignore the trailing pad.
        // (FIXED N differs — see the bit 24 "Nac screenshot KAT" — and uses
        // leading '0' pad; this asymmetry is preserved in the packer.)
        val specs = mapOf(
            99 to BitSpec(DataType.N, LengthType.LLVAR, 19, Encoding.BCD, Encoding.BCD),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(99 to "12345".toByteArray(Charsets.US_ASCII)),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        val bitmap = Bitmap(setOf(99)).encode()
        val expected = Hex.decode("0200") + bitmap + Hex.decode("05") + Hex.decode("123450")
        bytes shouldBe expected
    }

    "LLLVAR ASCII length prefix with b..999 and 7 byte payload emits 3 digit prefix" {
        val specs = mapOf(
            55 to BitSpec(DataType.B, LengthType.LLLVAR, 999, Encoding.BINARY, Encoding.ASCII),
        )
        val payload = Hex.decode("DEADBEEFCAFE11")
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(55 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        val bitmap = Bitmap(setOf(55)).encode()
        // ASCII "007" = 0x30 0x30 0x37
        val expected = Hex.decode("0200") + bitmap + byteArrayOf(0x30, 0x30, 0x37) + payload
        bytes shouldBe expected
    }

    "LLVAR BINARY length prefix: 5 ASCII bytes -> 0x05 prefix (1 byte)" {
        val specs = mapOf(
            48 to BitSpec(DataType.ANS, LengthType.LLVAR, 99, Encoding.ASCII, Encoding.BINARY),
        )
        val payload = "hello".toByteArray(Charsets.US_ASCII)
        val msg = Iso8583Message(mti = "0200", fields = mapOf(48 to payload))
        val bytes = Iso8583Packer.pack(msg, specs)
        val bitmap = Bitmap(setOf(48)).encode()
        val expected = Hex.decode("0200") + bitmap + byteArrayOf(0x05) + payload
        bytes shouldBe expected
    }

    "LLVAR BINARY round-trip: pack then unpack returns original message" {
        val specs = mapOf(
            48 to BitSpec(DataType.ANS, LengthType.LLVAR, 99, Encoding.ASCII, Encoding.BINARY),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(48 to "hello".toByteArray(Charsets.US_ASCII)),
        )
        Iso8583Unpacker.unpack(Iso8583Packer.pack(msg, specs), specs) shouldBe msg
    }

    "LLLVAR BINARY length prefix: length 256 -> 0x01 0x00 (2 bytes)" {
        val specs = mapOf(
            48 to BitSpec(DataType.ANS, LengthType.LLLVAR, 999, Encoding.ASCII, Encoding.BINARY),
        )
        val payload = ByteArray(256) { ('A'.code + (it % 26)).toByte() }
        val msg = Iso8583Message(mti = "0200", fields = mapOf(48 to payload))
        val bytes = Iso8583Packer.pack(msg, specs)
        val bitmap = Bitmap(setOf(48)).encode()
        val expected = Hex.decode("0200") + bitmap + byteArrayOf(0x01, 0x00) + payload
        bytes shouldBe expected
    }

    "LLLVAR BINARY round-trip: pack then unpack returns original message" {
        val specs = mapOf(
            48 to BitSpec(DataType.ANS, LengthType.LLLVAR, 999, Encoding.ASCII, Encoding.BINARY),
        )
        val payload = ByteArray(256) { ('A'.code + (it % 26)).toByte() }
        val msg = Iso8583Message(mti = "0200", fields = mapOf(48 to payload))
        Iso8583Unpacker.unpack(Iso8583Packer.pack(msg, specs), specs) shouldBe msg
    }

    "LLLVAR BCD length prefix: length 123 -> 0x01 0x23 (2 bytes)" {
        val specs = mapOf(
            55 to BitSpec(DataType.B, LengthType.LLLVAR, 999, Encoding.BINARY, Encoding.BCD),
        )
        val payload = ByteArray(123) { (it and 0xFF).toByte() }
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(55 to payload),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        val bitmap = Bitmap(setOf(55)).encode()
        val expected = Hex.decode("0200") + bitmap + Hex.decode("0123") + payload
        bytes shouldBe expected
    }

    // ----- Secondary bitmap --------------------------------------------------

    "bit 100 present forces 16 byte bitmap" {
        val specs = mapOf(
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            100 to BitSpec(DataType.AN, LengthType.FIXED, 4, Encoding.ASCII),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(
                3 to "010000".toByteArray(Charsets.US_ASCII),
                100 to "ABCD".toByteArray(Charsets.US_ASCII),
            ),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        val bitmap = Bitmap(setOf(3, 100)).encode()
        bitmap.size shouldBe 16
        val expected = Hex.decode("0200") + bitmap +
            Hex.decode("010000") +
            "ABCD".toByteArray(Charsets.US_ASCII)
        bytes shouldBe expected
    }

    // ----- Field emission order ---------------------------------------------

    "fields are emitted in ascending bit-number order regardless of map insertion order" {
        val specs = mapOf(
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            12 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
        )
        // Insert 12 first, then 3 — result must still be 3 before 12.
        val msg = Iso8583Message(
            mti = "0200",
            fields = linkedMapOf(
                12 to "075903".toByteArray(Charsets.US_ASCII),
                3 to "010000".toByteArray(Charsets.US_ASCII),
            ),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        val bitmap = Bitmap(setOf(3, 12)).encode()
        val expected = Hex.decode("0200") + bitmap +
            Hex.decode("010000") + // bit 3
            Hex.decode("075903") // bit 12
        bytes shouldBe expected
    }

    // ----- Error cases -------------------------------------------------------

    "missing spec for present bit -> IllegalArgumentException mentioning the bit" {
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(7 to "ABC".toByteArray(Charsets.US_ASCII)),
        )
        val ex = shouldThrow<IllegalArgumentException> {
            Iso8583Packer.pack(msg, emptyMap())
        }
        ex.message!! shouldContain "7"
    }

    "FIXED length mismatch (too short) is rejected" {
        val specs = mapOf(
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(3 to "12345".toByteArray(Charsets.US_ASCII)), // 5, not 6
        )
        shouldThrow<IllegalArgumentException> { Iso8583Packer.pack(msg, specs) }
    }

    "FIXED length mismatch (too long) is rejected" {
        val specs = mapOf(
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(3 to "1234567".toByteArray(Charsets.US_ASCII)), // 7, not 6
        )
        shouldThrow<IllegalArgumentException> { Iso8583Packer.pack(msg, specs) }
    }

    "LLVAR value exceeding maxLength is rejected" {
        val specs = mapOf(
            32 to BitSpec(DataType.AN, LengthType.LLVAR, 5, Encoding.ASCII),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(32 to "123456".toByteArray(Charsets.US_ASCII)), // 6 > 5
        )
        shouldThrow<IllegalArgumentException> { Iso8583Packer.pack(msg, specs) }
    }

    "LLVAR value length > 99 is rejected even if spec allows it" {
        val specs = mapOf(
            32 to BitSpec(DataType.AN, LengthType.LLVAR, 999, Encoding.ASCII),
        )
        // LLVAR intrinsic ceiling is 99
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(32 to ByteArray(100) { 'A'.code.toByte() }),
        )
        shouldThrow<IllegalArgumentException> { Iso8583Packer.pack(msg, specs) }
    }

    "LLLVAR value length > 999 is rejected" {
        val specs = mapOf(
            32 to BitSpec(DataType.AN, LengthType.LLLVAR, 10_000, Encoding.ASCII),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(32 to ByteArray(1000) { 'A'.code.toByte() }),
        )
        shouldThrow<IllegalArgumentException> { Iso8583Packer.pack(msg, specs) }
    }

    "N+BCD accepts hex letters and '=' (PAN-from-encrypted-Track2 round-trip)" {
        // Mirrors PDA.exe: N/Z + BCD packer accepts the same charset that the
        // Z (Track 2) unpacker emits — 0..9, A..F (as hex nibbles), '=' (0xD).
        // Without this, a PAN extracted from an encrypted Track 2 cannot be
        // echoed back into bit 2 (N+BCD) and the response generation aborts.
        val specs = mapOf(
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(3 to byteArrayOf(0x31, 0x32, 0x33, 0x34, 0x35, 0x41)), // '12345A'
        )
        // Should NOT throw — 'A' is a valid hex nibble for the lenient BCD encoder.
        Iso8583Packer.pack(msg, specs)
    }

    "N+BCD rejects non-hex/non-'=' bytes" {
        val specs = mapOf(
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(3 to byteArrayOf(0x31, 0x32, 0x33, 0x34, 0x35, 0x47)), // '12345G'
        )
        shouldThrow<IllegalArgumentException> { Iso8583Packer.pack(msg, specs) }
    }

    "N+ASCII still rejects non-digits (lenient charset is BCD-only)" {
        val specs = mapOf(
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.ASCII),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(3 to byteArrayOf(0x31, 0x32, 0x33, 0x34, 0x35, 0x41)), // '12345A'
        )
        shouldThrow<IllegalArgumentException> { Iso8583Packer.pack(msg, specs) }
    }

    "BCD data encoding on AN spec is rejected at pack time" {
        val specs = mapOf(
            41 to BitSpec(DataType.AN, LengthType.FIXED, 8, Encoding.BCD),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(41 to "70014090".toByteArray(Charsets.US_ASCII)),
        )
        shouldThrow<IllegalArgumentException> { Iso8583Packer.pack(msg, specs) }
    }

    // ----- A small zero-field / empty message sanity case --------------------

    "empty message with MTI only packs to MTI + 8 zero bitmap" {
        val bytes = Iso8583Packer.pack(
            Iso8583Message("0800", emptyMap()),
            emptyMap(),
        )
        bytes shouldBe Hex.decode("0800" + "0000000000000000")
    }
})
