package cross.pda.iso8583

import cross.pda.codec.Hex
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Byte-level roundtrip tests: `unpack(pack(msg)) == msg` and
 * `pack(unpack(bytes)) == bytes`. The packer and unpacker were
 * implemented in parallel against a shared byte-level spec; these
 * tests catch any drift between the two directions.
 */
class Iso8583RoundtripTest : StringSpec({

    // ---- The Nac screenshot sample (MTI 0810 + bits 3/12/13/24/41) ----------

    val screenshotSpecs = mapOf(
        3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
        12 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
        13 to BitSpec(DataType.N, LengthType.FIXED, 4, Encoding.BCD),
        24 to BitSpec(DataType.N, LengthType.FIXED, 3, Encoding.BCD),
        41 to BitSpec(DataType.AN, LengthType.FIXED, 8, Encoding.ASCII),
    )
    val screenshotMsg = Iso8583Message(
        mti = "0810",
        fields = mapOf(
            3 to "010000".toByteArray(Charsets.US_ASCII),
            12 to "075903".toByteArray(Charsets.US_ASCII),
            13 to "0424".toByteArray(Charsets.US_ASCII),
            24 to "111".toByteArray(Charsets.US_ASCII),
            41 to "70014090".toByteArray(Charsets.US_ASCII),
        ),
    )
    val screenshotWire = Hex.decode(
        "0810" +
            "2018010000800000" +
            "010000" +
            "075903" +
            "0424" +
            "0111" + // bit 24 (N3 BCD odd -> LEFT-pad '0', PDA-true)
            "3730303134303930",
    )

    "Nac screenshot pack(msg) equals the expected wire bytes" {
        Iso8583Packer.pack(screenshotMsg, screenshotSpecs) shouldBe screenshotWire
    }

    "Nac screenshot unpack(wire) equals the original message" {
        Iso8583Unpacker.unpack(screenshotWire, screenshotSpecs) shouldBe screenshotMsg
    }

    "Nac screenshot round-trips (pack → unpack → pack yields same bytes)" {
        val bytes1 = Iso8583Packer.pack(screenshotMsg, screenshotSpecs)
        val msg2 = Iso8583Unpacker.unpack(bytes1, screenshotSpecs)
        val bytes2 = Iso8583Packer.pack(msg2, screenshotSpecs)
        bytes1 shouldBe bytes2
        msg2 shouldBe screenshotMsg
    }

    // ---- LLVAR + LLLVAR + secondary bitmap ----------------------------------

    "message with LLVAR, LLLVAR and secondary bitmap roundtrips" {
        val specs = mapOf(
            2 to BitSpec(DataType.N, LengthType.LLVAR, 19, Encoding.BCD, Encoding.BCD),
            48 to BitSpec(DataType.ANS, LengthType.LLLVAR, 999, Encoding.ASCII, Encoding.ASCII),
            55 to BitSpec(DataType.B, LengthType.LLLVAR, 999, Encoding.BINARY, Encoding.BCD),
            102 to BitSpec(DataType.ANS, LengthType.LLVAR, 28, Encoding.ASCII, Encoding.ASCII),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(
                2 to "6221388800000000888".toByteArray(Charsets.US_ASCII), // 19 digits, odd length BCD
                48 to "hello pda-cross iso 8583 !!".toByteArray(Charsets.US_ASCII), // 27 bytes ANS
                55 to Hex.decode("9F26088D0E5A3F9C1B2C4D9F270180"), // 15 bytes binary
                102 to "ACCOUNT-12345".toByteArray(Charsets.US_ASCII), // 13 bytes ANS
            ),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        val decoded = Iso8583Unpacker.unpack(bytes, specs)
        decoded shouldBe msg
    }

    // ---- MTI ASCII encoding variant ----------------------------------------

    // ---- Zero-length LLVAR --------------------------------------------------

    "zero-length LLVAR roundtrips (prefix 0x00 BCD, empty payload)" {
        val specs = mapOf(
            2 to BitSpec(DataType.N, LengthType.LLVAR, 19, Encoding.BCD, Encoding.BCD),
            39 to BitSpec(DataType.AN, LengthType.FIXED, 3, Encoding.ASCII),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(
                2 to ByteArray(0), // length = 0
                39 to "00 ".toByteArray(Charsets.US_ASCII),
            ),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        val decoded = Iso8583Unpacker.unpack(bytes, specs)
        decoded shouldBe msg
    }

    // ---- LLLVAR-BCD at the 999-length boundary ------------------------------

    "LLLVAR-BCD field at maximum length 999 roundtrips" {
        val specs = mapOf(
            55 to BitSpec(DataType.B, LengthType.LLLVAR, 999, Encoding.BINARY, Encoding.BCD),
        )
        val msg = Iso8583Message(
            mti = "0200",
            fields = mapOf(
                55 to ByteArray(999) { (it and 0xFF).toByte() },
            ),
        )
        val bytes = Iso8583Packer.pack(msg, specs)
        // Expect the 2-byte BCD prefix 0x09 0x99 to appear right after the bitmap.
        val expectedPrefix = Hex.decode("0999")
        bytes.copyOfRange(2 + 8, 2 + 8 + 2) shouldBe expectedPrefix
        val decoded = Iso8583Unpacker.unpack(bytes, specs)
        decoded shouldBe msg
    }

    "message with ASCII-encoded MTI roundtrips" {
        val specs = mapOf(
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            39 to BitSpec(DataType.AN, LengthType.FIXED, 3, Encoding.ASCII),
        )
        val msg = Iso8583Message(
            mti = "0110",
            fields = mapOf(
                3 to "000000".toByteArray(Charsets.US_ASCII),
                39 to "00 ".toByteArray(Charsets.US_ASCII),
            ),
        )
        val bytes = Iso8583Packer.pack(msg, specs, mtiEncoding = Encoding.ASCII)
        val decoded = Iso8583Unpacker.unpack(bytes, specs, mtiEncoding = Encoding.ASCII)
        decoded shouldBe msg
        bytes.copyOfRange(0, 4) shouldBe "0110".toByteArray(Charsets.US_ASCII)
    }
})
