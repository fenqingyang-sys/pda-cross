package cross.pda.nac.arqc

import cross.pda.crypto.MacPadding
import cross.pda.crypto.RetailMac
import cross.pda.emvtlv.TlvNode

/**
 * Verifies an incoming ARQC tag (9F26) against an expected value
 * computed from the request's CDOL1 data + UDK.
 *
 *   expected_ARQC = X9.19 RetailMAC(UDK, CDOL1_bytes, ISO9797 method 2)
 *
 * Padding mode 2 is the EMV-mandated padding (single 0x80 byte then
 * zero-fill to the next 8-byte boundary).
 */
object ArqcVerifier {

    /** Returns true iff [bit55Nodes] contains a 9F26 that matches the
     *  computed ARQC. False when 9F26 is missing or different. */
    fun verify(udk: ByteArray, bit55Nodes: List<TlvNode>): Boolean {
        require(udk.size == 16) { "UDK must be 16 bytes (2-key 3DES)" }
        val expected = compute(udk, bit55Nodes)
        val actual = findTag(bit55Nodes, "9F26") ?: return false
        return actual.contentEquals(expected)
    }

    /** Standalone CDOL1 → expected ARQC. Exposed for ARPC generation
     *  and for tests that want to round-trip the algorithm without
     *  going through a full Bit 55. */
    fun compute(udk: ByteArray, bit55Nodes: List<TlvNode>): ByteArray {
        val data = Cdol1Builder.build(bit55Nodes)
        return RetailMac.compute(
            key = udk,
            data = data,
            padding = MacPadding.ISO9797_METHOD_2,
            iv = null,
            iccMacPadding = false,
        )
    }

    private fun findTag(nodes: List<TlvNode>, tag: String): ByteArray? {
        for (n in nodes) {
            if (n.tag.equals(tag, ignoreCase = true)) return n.value
            findTag(n.children, tag)?.let { return it }
        }
        return null
    }
}
