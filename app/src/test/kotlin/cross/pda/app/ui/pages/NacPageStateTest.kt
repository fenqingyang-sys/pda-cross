package cross.pda.app.ui.pages

import cross.pda.codec.Hex
import cross.pda.iso8583.BitSpec
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.LengthType
import cross.pda.nac.LengthFormat
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.should
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.contain
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

/**
 * Pure-logic tests for the Nac tab state object.
 *
 * The "screenshot" specs + wire mirror the Iso8583Roundtrip pinned
 * vector (MTI 0810 + bits 3/12/13/24/41 from reports/03_ui_inventory.md
 * Dialog 134). Per-case specs cover B/ANS/LLVAR/secondary-bitmap paths.
 */
class NacPageStateTest : StringSpec({

    val screenshotSpecs: Map<Int, BitSpec> = mapOf(
        3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
        12 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
        13 to BitSpec(DataType.N, LengthType.FIXED, 4, Encoding.BCD),
        24 to BitSpec(DataType.N, LengthType.FIXED, 3, Encoding.BCD),
        41 to BitSpec(DataType.AN, LengthType.FIXED, 8, Encoding.ASCII),
    )

    val screenshotHex =
        "0810" +
            "2018010000800000" +
            "010000" +
            "075903" +
            "0424" +
            "0111" + // bit 24 (N3 BCD odd -> LEFT-pad '0', PDA-true)
            "3730303134303930"

    val legacyPdaHex =
        "60000005550110303801000E800681310000000000000000000010115335042405553034323430323837363137383837363137383030373030313430" +
            "3930002033303031343632443030303030303031393936360012910AB8FFA17E5858D007303000863030303246464630303030303030303030303031" +
            "3031303230343030303030303030303030303030303030303032303130313038373030313430393030303030303030303337413742386C7541554F59" +
            "42446768383D5C1228481BB7E065"

    val sbiFrameHex =
        "010960005403040200703C058020000B0432C69996362AF4C3B9E04A381C02DE769F00000000000000100000000910183204272810007100540080" +
            "56D5DFF796F5FC28F613A334BFCA518E36E905594F7EC43989A125DAF444F9296074D7F4C3BA10840020000000000000000000000000321409" +
            "A4E0A0000E013357134341021234567895D28101211282736000000F5F2A0203565F340101820200208407A0000000031010950500000000009A03" +
            "2604279B0200009C01009F02060000000010009F03060000000000009F100706011203A000009F1A0203569F260867FE7E34FF86924B9F270180" +
            "9F36020DF09F370496D3B2105F3401019F6E04407005000000010006303030303035"

    val screenshotStructured = listOf(
        "Message = 0810",
        "Bitmap = 20 18 01 00 00 80 00 00",
        "Bit 3 = 010000",
        "Bit 12 = 075903",
        "Bit 13 = 0424",
        "Bit 24 = 111",
        "Bit 41 = 70014090",
    ).joinToString("\n")

    // ---------------------------------------------------------------
    // parseRecv — happy path
    // ---------------------------------------------------------------

    "parseRecv on the screenshot wire emits the expected structured text" {
        NacPageState.parseRecv(screenshotHex, screenshotSpecs)
            .getOrThrow() shouldBe screenshotStructured
    }

    "parseRecv renders bits in ascending order regardless of spec-map order" {
        val shuffled = screenshotSpecs.entries
            .reversed()
            .associate { it.key to it.value }
        val out = NacPageState.parseRecv(screenshotHex, shuffled).getOrThrow()
        val bitLines = out.lines().filter { it.startsWith("Bit ") }
        val nums = bitLines.map { Regex("""Bit (\d+)""").find(it)!!.groupValues[1].toInt() }
        nums shouldBe listOf(3, 12, 13, 24, 41)
    }

    "parseRecv renders the bitmap as space-separated uppercase hex bytes" {
        val out = NacPageState.parseRecv(screenshotHex, screenshotSpecs).getOrThrow()
        out should contain("Bitmap = 20 18 01 00 00 80 00 00")
    }

    "parseRecv renders binary (B) fields as uppercase hex" {
        // Bit 55, LLLVAR BCD length 8 payload 9F26088D0E5A3F9C
        val specs = mapOf(
            55 to BitSpec(DataType.B, LengthType.LLLVAR, 999, Encoding.BINARY, Encoding.BCD),
        )
        val wire =
            "0200" + // MTI BCD
                "0000000000000200" + // primary bitmap, bit 55
                "0008" + // LLLVAR BCD prefix (4 nibbles -> 2 bytes) for 8
                "9F26088D0E5A3F9C" // 8-byte payload
        val out = NacPageState.parseRecv(wire, specs).getOrThrow()
        out should contain("Bit 55 = (8)9F 26 08 8D 0E 5A 3F 9C")
    }

    "parseRecv decodes the legacy PDA NAC sample with TPDU and extended fields" {
        val legacyPdaSpecs: Map<Int, BitSpec> = linkedMapOf(
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            4 to BitSpec(DataType.N, LengthType.FIXED, 12, Encoding.BCD),
            11 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            12 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            13 to BitSpec(DataType.N, LengthType.FIXED, 4, Encoding.BCD),
            24 to BitSpec(DataType.N, LengthType.FIXED, 3, Encoding.BCD),
            37 to BitSpec(DataType.AN, LengthType.FIXED, 12, Encoding.ASCII),
            38 to BitSpec(DataType.AN, LengthType.FIXED, 6, Encoding.ASCII),
            39 to BitSpec(DataType.AN, LengthType.FIXED, 2, Encoding.ASCII),
            41 to BitSpec(DataType.AN, LengthType.FIXED, 8, Encoding.ASCII),
            54 to BitSpec(DataType.ANS, LengthType.LLLVAR, 999, Encoding.ASCII, Encoding.BCD),
            55 to BitSpec(DataType.B, LengthType.LLLVAR, 255, Encoding.BINARY, Encoding.BCD),
            57 to BitSpec(DataType.ANS, LengthType.LLLVAR, 999, Encoding.ASCII, Encoding.BCD),
            64 to BitSpec(DataType.B, LengthType.FIXED, 8, Encoding.BINARY),
        )
        val out = NacPageState.parseRecv(legacyPdaHex, legacyPdaSpecs).getOrThrow()
        out should contain("Message = 0110")
        out should contain("Bitmap = 30 38 01 00 0E 80 06 81")
        out should contain("Bit 3 = 310000")
        out should contain("Bit 4 = 000000000000")
        out should contain("Bit 11 = 000010")
        out should contain("Bit 24 = 555")
        out should contain("Bit 37 = 042402876178")
        out should contain("Bit 54 = (20)3001462D000000019966")
        out should contain("Bit 55 = (12)91 0A B8 FF A1 7E 58 58 D0 07 30 30")
        out should contain("Bit 57 = (86)0002FFF000000000000101020400000000000000000002010108700140900000000037A7B8luAUOYBDgh8=")
        out should contain("Bit 64 = 5C 12 28 48 1B B7 E0 65")
    }

    "parseRecv tolerates BMI TPDU+ISO8583 input even when outerLengthFormat is BINARY" {
        val legacyPdaSpecs: Map<Int, BitSpec> = linkedMapOf(
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            4 to BitSpec(DataType.N, LengthType.FIXED, 12, Encoding.BCD),
            11 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            12 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            13 to BitSpec(DataType.N, LengthType.FIXED, 4, Encoding.BCD),
            24 to BitSpec(DataType.N, LengthType.FIXED, 3, Encoding.BCD),
            37 to BitSpec(DataType.AN, LengthType.FIXED, 12, Encoding.ASCII),
            38 to BitSpec(DataType.AN, LengthType.FIXED, 6, Encoding.ASCII),
            39 to BitSpec(DataType.AN, LengthType.FIXED, 2, Encoding.ASCII),
            41 to BitSpec(DataType.AN, LengthType.FIXED, 8, Encoding.ASCII),
            54 to BitSpec(DataType.ANS, LengthType.LLLVAR, 999, Encoding.ASCII, Encoding.BCD),
            55 to BitSpec(DataType.B, LengthType.LLLVAR, 255, Encoding.BINARY, Encoding.BCD),
            57 to BitSpec(DataType.ANS, LengthType.LLLVAR, 999, Encoding.ASCII, Encoding.BCD),
            64 to BitSpec(DataType.B, LengthType.FIXED, 8, Encoding.BINARY),
        )
        val out = NacPageState.parseRecv(
            hex = legacyPdaHex,
            specs = legacyPdaSpecs,
            outerLengthFormat = LengthFormat.BINARY,
            autoStripTpdu = true,
        ).getOrThrow()
        out should contain("Message = 0110")
        out should contain("Bitmap = 30 38 01 00 0E 80 06 81")
    }

    "parseRecv decodes the SBI frame when outer length is default binary and TPDU is auto-stripped" {
        val sbiSpecs: Map<Int, BitSpec> = linkedMapOf(
            2 to BitSpec(DataType.N, LengthType.LLVAR, 48, Encoding.BCD, Encoding.BCD),
            3 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            4 to BitSpec(DataType.N, LengthType.FIXED, 12, Encoding.BCD),
            11 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            12 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            13 to BitSpec(DataType.N, LengthType.FIXED, 4, Encoding.BCD),
            14 to BitSpec(DataType.N, LengthType.FIXED, 4, Encoding.BCD),
            22 to BitSpec(DataType.N, LengthType.FIXED, 3, Encoding.BCD),
            24 to BitSpec(DataType.N, LengthType.FIXED, 3, Encoding.BCD),
            25 to BitSpec(DataType.N, LengthType.FIXED, 2, Encoding.BCD),
            35 to BitSpec(DataType.Z, LengthType.LLVAR, 80, Encoding.BCD, Encoding.BCD),
            53 to BitSpec(DataType.B, LengthType.FIXED, 22, Encoding.BINARY),
            55 to BitSpec(DataType.B, LengthType.LLLVAR, 255, Encoding.BINARY, Encoding.BCD),
            56 to BitSpec(DataType.N, LengthType.FIXED, 6, Encoding.BCD),
            62 to BitSpec(DataType.B, LengthType.LLLVAR, 999, Encoding.BINARY, Encoding.BCD),
        )
        val out = NacPageState.parseRecv(
            hex = sbiFrameHex,
            specs = sbiSpecs,
            outerLengthFormat = LengthFormat.BINARY,
            autoStripTpdu = true,
        ).getOrThrow()
        out should contain("Message = 0200")
        out should contain("Bitmap = 70 3C 05 80 20 00 0B 04")
        out should contain("Bit 3 = 000000")
        out should contain("Bit 11 = 000009")
    }

    "parseRecv renders a 16-byte secondary bitmap when bits 65..128 are present" {
        val specs = mapOf(
            2 to BitSpec(DataType.N, LengthType.LLVAR, 19, Encoding.BCD, Encoding.BCD),
            102 to BitSpec(DataType.ANS, LengthType.LLVAR, 28, Encoding.ASCII, Encoding.ASCII),
        )
        // bit 2   -> primary byte 0 mask 0x40 (combined with bit-1 secondary flag 0x80 -> 0xC0)
        // bit 102 -> secondary byte 4 mask 0x04 (full-byte index 12 = secondary[4])
        // bit 2 payload: "123" BCD pad-right -> 0x12 0x3F, prefix BCD "03"
        // bit 102 payload: ASCII "ABCDEF", prefix ASCII "06" = 0x30 0x36
        val wire =
            "0200" +
                "C000000000000000" + // primary
                "0000000004000000" + // secondary (bit 102)
                "03" + // LLVAR BCD prefix for 3 digits
                "123F" + // 3 BCD digits "123" padded with F
                "3036" + // LLVAR ASCII prefix "06" as two ASCII bytes
                "414243444546" // "ABCDEF"
        val out = NacPageState.parseRecv(wire, specs).getOrThrow()
        out should contain("Bitmap = C0 00 00 00 00 00 00 00 00 00 00 00 04 00 00 00")
        out should contain("Bit 2 = (3)123")
        out should contain("Bit 102 = (6)ABCDEF")
    }

    // ---------------------------------------------------------------
    // parseRecv — failures
    // ---------------------------------------------------------------

    "parseRecv with odd-length hex returns Failure whose message names 'hex'" {
        val result = NacPageState.parseRecv("ABC", screenshotSpecs)
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!!.lowercase() should contain("hex")
    }

    "parseRecv tolerates a bit present in the bitmap but missing a spec (legacy PDA leniency)" {
        // Legacy PDA behavior: drop the unknown bit (and any later bits) and
        // keep whatever was successfully parsed. Bit 41 has no spec here, so
        // bits 3/12/13/24 must still come through and bit 41 must be absent.
        val incomplete = screenshotSpecs - 41
        val out = NacPageState.parseRecv(screenshotHex, incomplete).getOrThrow()
        out shouldContain "Bit 3 = 010000"
        out shouldContain "Bit 12 = 075903"
        out shouldContain "Bit 13 = 0424"
        out shouldContain "Bit 24 = 111"
        out shouldNotContain "Bit 41"
    }

    "parseRecv with truncated input returns Failure" {
        val truncated = screenshotHex.dropLast(4)
        val result = NacPageState.parseRecv(truncated, screenshotSpecs)
        result.isFailure shouldBe true
    }

    // ---------------------------------------------------------------
    // packSend — happy path
    // ---------------------------------------------------------------

    "packSend on the screenshot structured text produces the screenshot wire hex" {
        NacPageState.packSend(screenshotStructured, screenshotSpecs)
            .getOrThrow() shouldBe screenshotHex.uppercase()
    }

    "packSend tolerates a missing Bitmap line (bitmap derives from fields)" {
        val withoutBitmap = screenshotStructured.lines()
            .filterNot { it.trim().startsWith("Bitmap") }
            .joinToString("\n")
        NacPageState.packSend(withoutBitmap, screenshotSpecs)
            .getOrThrow() shouldBe screenshotHex.uppercase()
    }

    "packSend tolerates CRLF line endings and blank lines" {
        val messy = screenshotStructured.replace("\n", "\r\n\r\n")
        NacPageState.packSend(messy, screenshotSpecs)
            .getOrThrow() shouldBe screenshotHex.uppercase()
    }

    "packSend returns uppercase hex with no separators" {
        val out = NacPageState.packSend(screenshotStructured, screenshotSpecs).getOrThrow()
        out shouldBe out.uppercase()
        out.all { it in '0'..'9' || it in 'A'..'F' } shouldBe true
    }

    // ---------------------------------------------------------------
    // packSend — failures
    // ---------------------------------------------------------------

    "packSend without a Message line returns Failure mentioning message/MTI" {
        val noMti = "Bit 3 = 010000"
        val result = NacPageState.packSend(noMti, screenshotSpecs)
        result.isFailure shouldBe true
        val msg = result.exceptionOrNull()!!.message!!.lowercase()
        (msg.contains("message") || msg.contains("mti")) shouldBe true
    }

    "packSend with a bit missing from specs returns Failure naming that bit" {
        val structured = "Message = 0200\nBit 99 = 12345"
        val result = NacPageState.packSend(structured, screenshotSpecs)
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("99")
    }

    "packSend with a non-digit N-field value returns Failure naming that bit" {
        val structured = "Message = 0810\nBit 3 = abcdef"
        val result = NacPageState.packSend(structured, screenshotSpecs)
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("3")
    }

    "packSend with an MTI that is not 4 decimal digits returns Failure naming the offending MTI" {
        val structured = "Message = 08A0\nBit 3 = 010000"
        val result = NacPageState.packSend(structured, screenshotSpecs)
        result.isFailure shouldBe true
        // Iso8583Message.init catches this first; its message names MTI + the value.
        val msg = result.exceptionOrNull()!!.message!!
        msg should contain("MTI")
        msg should contain("08A0")
    }

    "packSend with a 1-character MTI fails with a clear error (regression guard)" {
        // Guards against a future regression where the Message regex might
        // accept very short tokens. Iso8583Message.init rejects anything
        // that is not exactly 4 digits; we only care that the error message
        // is clear about it.
        val result = NacPageState.packSend("Message = X\nBit 3 = 010000", screenshotSpecs)
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("MTI")
    }

    "packSend with a duplicate bit returns Failure naming that bit" {
        val structured = listOf(
            "Message = 0810",
            "Bit 3 = 010000",
            "Bit 3 = 020000",
        ).joinToString("\n")
        val result = NacPageState.packSend(structured, screenshotSpecs)
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("3")
    }

    "packSend with a FIXED-field value longer than maxLength returns Failure naming the bit" {
        // bit 3 spec is FIXED 6 digits, value "1234567" is 7 digits
        val structured = "Message = 0810\nBit 3 = 1234567"
        val result = NacPageState.packSend(structured, screenshotSpecs)
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message!! should contain("3")
    }

    "packSend with a blank input returns Failure" {
        val result = NacPageState.packSend("   \n\n", screenshotSpecs)
        result.isFailure shouldBe true
    }

    // ---------------------------------------------------------------
    // Roundtrips
    // ---------------------------------------------------------------

    "roundtrip hex -> structured -> hex matches the screenshot wire" {
        val structured = NacPageState.parseRecv(screenshotHex, screenshotSpecs).getOrThrow()
        val repacked = NacPageState.packSend(structured, screenshotSpecs).getOrThrow()
        repacked shouldBe screenshotHex.uppercase()
    }

    "roundtrip structured -> hex -> structured matches the screenshot structured text" {
        val hex = NacPageState.packSend(screenshotStructured, screenshotSpecs).getOrThrow()
        val reparsed = NacPageState.parseRecv(hex, screenshotSpecs).getOrThrow()
        reparsed shouldBe screenshotStructured
    }

    // ---------------------------------------------------------------
    // MTI encoding variants
    // ---------------------------------------------------------------

    "parseRecv with MTI ASCII encoding renders Message = 0810" {
        val wire =
            "30383130" + // ASCII "0810"
                "2018010000800000" +
                "010000" +
                "075903" +
                "0424" +
                "0111" + // bit 24 (N3 BCD odd -> LEFT-pad '0', PDA-true)
                "3730303134303930"
        val out = NacPageState.parseRecv(wire, screenshotSpecs, mtiEncoding = Encoding.ASCII)
            .getOrThrow()
        out should contain("Message = 0810")
        // First four hex chars map to ASCII "0810"
        val structured = out
        val hex = NacPageState.packSend(structured, screenshotSpecs, mtiEncoding = Encoding.ASCII)
            .getOrThrow()
        hex.substring(0, 8) shouldBe "30383130"
    }

    // ---------------------------------------------------------------
    // Sanity check — default wireHex is valid hex
    // ---------------------------------------------------------------

    "test fixture: screenshotHex is a valid even-length hex string" {
        // Catches copy-paste errors in the fixture itself.
        Hex.decode(screenshotHex).size shouldBe 28
    }

    // ---------------------------------------------------------------
    // BitName toggle: parseRecv with explicit bitNames map
    // ---------------------------------------------------------------

    "parseRecv with bitNames emits Bit nn FieldName = value" {
        val parsed = NacPageState.parseRecv(
            hex = screenshotHex,
            specs = screenshotSpecs,
            bitNames = mapOf(3 to "ProcCode", 12 to "LocalTime"),
        ).getOrThrow()

        parsed shouldContain "Bit 3 ProcCode = "
        parsed shouldContain "Bit 12 LocalTime = "
    }

    "parseRecv with empty bitNames falls back to Bit nn = value (back-compat)" {
        val parsed = NacPageState.parseRecv(
            hex = screenshotHex,
            specs = screenshotSpecs,
        ).getOrThrow()

        parsed shouldContain "Bit 3 = "
        parsed shouldNotContain "ProcCode"
    }

    // Regression for the "0 bits set" panel bug: NacPage.kt parses each
    // structured line with `^Bit\s+(\d+)\s*=\s*(.*?)\s*$`. When parseRecv
    // injects field names ("Bit 3 Processing Code = ..."), that regex
    // silently fails and every bit row is dropped from the Recv / Send
    // panels. This test mirrors the UI regex and asserts the default
    // output (no bitNames) lines up bit-for-bit, so any future change to
    // formatMessage that re-introduces an inline name has to also update
    // the UI parser.
    "parseRecv default output matches NacPage BIT_LINE regex (UI panel contract)" {
        val parsed = NacPageState.parseRecv(
            hex = screenshotHex,
            specs = screenshotSpecs,
        ).getOrThrow()

        val uiBitLine = Regex("""^Bit\s+(\d+)\s*=\s*(.*?)\s*$""", RegexOption.IGNORE_CASE)
        val matched = parsed.lines().count { uiBitLine.matches(it.trim()) }
        matched shouldBe screenshotSpecs.size
    }
})
