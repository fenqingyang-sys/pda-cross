package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.emvtlv.TlvParser
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class ArqcVerifierTest : StringSpec({

    val udk = UdkDeriver.derive(
        mdkHex = "0123456789ABCDEFFEDCBA9876543210",
        pan = "4761739001010119",
        psn = "01",
    )

    // A made-up Bit 55 carrying the standard CDOL1 tags + 9F26 = 8 zeros
    // (verify will compute its own and compare). The test pins the
    // expected ARQC to whatever compute() outputs, then re-uses that
    // expected value as 9F26 to drive verify() to true.
    val bit55Hex = (
        "9F0206000000001000" +    // 9F02 Amount = 1000
            "9F0306000000000000" + // 9F03 OtherAmount = 0
            "9F1A020156" +          // 9F1A CountryCode = 0156 (China)
            "95050000000000" +      // 95   TVR (5 bytes)
            "5F2A020156" +          // 5F2A Currency = 0156
            "9A03260426" +          // 9A   Date 2026-04-26
            "9C0100" +              // 9C   TxnType
            "9F3704A1B2C3D4" +      // 9F37 UN
            "8202F800" +            // 82   AIP
            "9F3602001A"            // 9F36 ATC
    ).replace(" ", "")

    "compute is stable (self-pinned)" {
        val nodes = TlvParser.parse(Hex.decode(bit55Hex))
        val arqc = ArqcVerifier.compute(udk, nodes)
        // Self-pinned vector. TODO: replace with EMV Book 2 Annex A2
        // published vector once available.
        Hex.encode(arqc, uppercase = true) shouldBe "04F8D757AE08AA80"
    }

    "verify returns true when 9F26 matches computed ARQC" {
        val rawNodes = TlvParser.parse(Hex.decode(bit55Hex))
        val expected = ArqcVerifier.compute(udk, rawNodes)
        val withArqc = TlvParser.parse(Hex.decode(bit55Hex + "9F2608" + Hex.encode(expected)))
        ArqcVerifier.verify(udk, withArqc) shouldBe true
    }

    "verify returns false when 9F26 differs" {
        val withWrongArqc = TlvParser.parse(Hex.decode(bit55Hex + "9F26080000000000000000"))
        ArqcVerifier.verify(udk, withWrongArqc) shouldBe false
    }

    "verify returns false when 9F26 is missing" {
        val noArqc = TlvParser.parse(Hex.decode(bit55Hex))
        ArqcVerifier.verify(udk, noArqc) shouldBe false
    }
})
