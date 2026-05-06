package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.emvtlv.TlvParser
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

/**
 * Tests for the V11-aligned 14-slot ARPC pre-image builder.
 *
 * Slots (in order, with V11 EMV 4.4 default lengths — total 85 bytes):
 *
 *   9F02  6  Amount, Authorised
 *   9F03  6  Amount, Other
 *   9F1A  2  Terminal Country Code
 *   95    5  Terminal Verification Results
 *   5F2A  2  Transaction Currency Code
 *   9A    3  Transaction Date
 *   9C    1  Transaction Type
 *   9F37  4  Unpredictable Number
 *   82    2  Application Interchange Profile
 *   9F36  2  Application Transaction Counter
 *   9F10 32  Issuer Application Data
 *   9F26  8  Application Cryptogram          (V11-new vs old 11-slot)
 *   9F27  1  Cryptogram Information Data     (V11-new)
 *   5A   10  PAN                              (V11-new)
 *   5F34  1  PAN Sequence Number              (V11-new)
 *
 * Source: PDA_V11_outputs/diff/D_emv_icc_diff.md §4.3
 *         + reports/05 §2.5 (PdaAlgorithm_GenerateARPC slot table).
 *
 * The legacy `Cdol1Builder.build()` (10 slots + optional 9F10) stays
 * intact for the X9.19 ARQC MAC path — it is what the existing pinned
 * ARQC vector `04F8D757AE08AA80` asserts against.
 */
class Cdol1BuilderTest : StringSpec({

    // ---- 14-slot ARPC pre-image: structure -------------------------------

    "buildArpcPreImage produces exactly 85 bytes when every slot is present" {
        val nodes = TlvParser.parse(Hex.decode(allFifteenSlotsHex()))
        val out = Cdol1Builder.buildArpcPreImage(nodes)
        out.size shouldBe 85
    }

    "buildArpcPreImage lays the slots out in V11 order" {
        val nodes = TlvParser.parse(Hex.decode(allFifteenSlotsHex()))
        val out = Cdol1Builder.buildArpcPreImage(nodes)

        // Slice off each slot and compare to the original 'value' bytes.
        var off = 0
        val slice: (Int) -> ByteArray = { len ->
            val window = out.copyOfRange(off, off + len)
            off += len
            window
        }

        // Per-slot expected values (constants used by allFifteenSlotsHex below).
        slice(6) shouldBe Hex.decode("000000001000")              // 9F02
        slice(6) shouldBe Hex.decode("000000000000")              // 9F03
        slice(2) shouldBe Hex.decode("0156")                      // 9F1A
        slice(5) shouldBe Hex.decode("0000000000")                // 95
        slice(2) shouldBe Hex.decode("0156")                      // 5F2A
        slice(3) shouldBe Hex.decode("260426")                    // 9A
        slice(1) shouldBe Hex.decode("00")                        // 9C
        slice(4) shouldBe Hex.decode("A1B2C3D4")                  // 9F37
        slice(2) shouldBe Hex.decode("F800")                      // 82
        slice(2) shouldBe Hex.decode("001A")                      // 9F36
        slice(32) shouldBe Hex.decode("0F" + "00".repeat(31))     // 9F10 (32B IAD)
        slice(8) shouldBe Hex.decode("1122334455667788")          // 9F26
        slice(1) shouldBe Hex.decode("80")                        // 9F27
        slice(10) shouldBe Hex.decode("4761739001010119FFFF")     // 5A (10B PAN, F-padded)
        slice(1) shouldBe Hex.decode("01")                        // 5F34
        off shouldBe 85
    }

    "buildArpcPreImage zero-fills missing slots at the canonical length" {
        // Empty TLV list → every slot is filled with zeros at its expected
        // length (deterministic input keeps any downstream MAC/SK derivation
        // stable instead of failing with a NullPointerException).
        val out = Cdol1Builder.buildArpcPreImage(emptyList())
        out.size shouldBe 85
        out.all { it == 0.toByte() } shouldBe true
    }

    // ---- Legacy 11-slot ARQC MAC input: untouched ------------------------

    "legacy build() still uses 10 slots + optional 9F10 (V11 ARQC MAC path)" {
        val nodes = TlvParser.parse(Hex.decode(allFifteenSlotsHex()))
        val legacy = Cdol1Builder.build(nodes)
        // Sum of canonical lengths for 9F02 9F03 9F1A 95 5F2A 9A 9C 9F37 82 9F36 9F10
        // = 6+6+2+5+2+3+1+4+2+2 + 32 = 65 bytes
        legacy.size shouldBe 65
        // First 33 bytes are the 10 standard slots (9F02..9F36); legacy must
        // not append the V11-new tags (9F26/9F27/5A/5F34) at the tail.
        legacy.copyOfRange(0, 33) shouldBe Hex.decode(
            "000000001000" + "000000000000" + "0156" + "0000000000" +
                "0156" + "260426" + "00" + "A1B2C3D4" + "F800" + "001A",
        )
        // Last 32 bytes are the IAD (9F10).
        legacy.copyOfRange(33, 65) shouldBe Hex.decode("0F" + "00".repeat(31))
    }
})

/**
 * Builds a Bit 55-style TLV stream containing all 15 tags the V11 ARPC
 * pre-image consumes (the 14 slots + 9F10 IAD). PAN is 16 nibbles +
 * `FF` filler to round to 10 bytes, matching the EMV BCD convention.
 */
private fun allFifteenSlotsHex(): String = (
    "9F0206000000001000" +                  // 9F02 6B
        "9F0306000000000000" +              // 9F03 6B
        "9F1A020156" +                      // 9F1A 2B
        "95050000000000" +                  // 95   5B
        "5F2A020156" +                      // 5F2A 2B
        "9A03260426" +                      // 9A   3B
        "9C0100" +                          // 9C   1B
        "9F3704A1B2C3D4" +                  // 9F37 4B
        "8202F800" +                        // 82   2B
        "9F3602001A" +                      // 9F36 2B
        "9F10200F" + "00".repeat(31) +     // 9F10 32B (IAD)
        "9F26081122334455667788" +          // 9F26 8B  (ARQC)
        "9F270180" +                        // 9F27 1B  (CID)
        "5A0A4761739001010119FFFF" +        // 5A   10B (PAN, F-padded)
        "5F340101"                          // 5F34 1B
    ).replace(" ", "")
