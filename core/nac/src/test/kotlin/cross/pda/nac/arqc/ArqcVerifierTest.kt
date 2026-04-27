package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.emvtlv.TlvNode
import cross.pda.emvtlv.TlvParser
import cross.pda.nac.arqc.oracle.ArqcReferenceImpl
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

    "compute is stable (cross-checked against ArqcReferenceImpl)" {
        val nodes = TlvParser.parse(Hex.decode(bit55Hex))
        val arqc = ArqcVerifier.compute(udk, nodes)

        // Cross-check: independent reference implementation produces the same bytes.
        // [oracleCdol1Concat] mirrors the CDOL1 byte-stream rules without
        // calling into [Cdol1Builder] — keeps the oracle's dependency
        // surface disjoint from the production code under test.
        val oracle = ArqcReferenceImpl.computeArqc(udk, oracleCdol1Concat(nodes))
        arqc.contentEquals(oracle) shouldBe true

        // Tripwire hex pin: catches drift if both implementations change in lockstep.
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

/**
 * Independent re-implementation of the CDOL1 byte-stream concatenation
 * used by [Cdol1Builder]. Kept private to this test file so the oracle
 * cross-check ([ArqcReferenceImpl.computeArqc]) sees a code path that
 * does not depend on the production class under test.
 *
 * Order and per-tag default lengths follow Visa CVN10 / EMV §8.1.1:
 *   9F02 9F03 9F1A 95 5F2A 9A 9C 9F37 82 9F36 (9F10?)
 *
 * Missing tags fill with zeros at the canonical length so the MAC
 * remains deterministic — same rule the production builder uses.
 */
private fun oracleCdol1Concat(nodes: List<TlvNode>): ByteArray {
    val tagsAndLengths = listOf(
        "9F02" to 6, "9F03" to 6, "9F1A" to 2, "95" to 5, "5F2A" to 2,
        "9A" to 3, "9C" to 1, "9F37" to 4, "82" to 2, "9F36" to 2,
    )
    val byTag = flatten(nodes).associateBy { it.tag.uppercase() }
    val out = mutableListOf<Byte>()
    for ((tag, defaultLen) in tagsAndLengths) {
        val node = byTag[tag]
        if (node != null) out.addAll(node.value.toList())
        else repeat(defaultLen) { out.add(0) }
    }
    byTag["9F10"]?.let { out.addAll(it.value.toList()) }
    return out.toByteArray()
}

private fun flatten(nodes: List<TlvNode>): List<TlvNode> = buildList {
    for (n in nodes) {
        add(n)
        if (n.children.isNotEmpty()) addAll(flatten(n.children))
    }
}
