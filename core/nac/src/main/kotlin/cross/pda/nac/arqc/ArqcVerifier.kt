package cross.pda.nac.arqc

import cross.pda.crypto.MacPadding
import cross.pda.crypto.Padding
import cross.pda.crypto.RetailMac
import cross.pda.emvtlv.TlvNode

/**
 * Verifies an incoming ARQC tag (9F26) against an expected value
 * computed from the request's CDOL1 data + a session key.
 *
 * Two MAC algorithms live behind this object:
 *
 *  - **DES path** (Visa CVN10 / EMV CCD legacy): X9.19 RetailMAC over
 *    CDOL1, ISO/IEC 9797-1 padding method 2. Key is the 16-byte UDK.
 *    See [compute] / [verify].
 *
 *  - **SM3 path** (V11 GM extension, CSU first nibble = 4): SM4-CBC-MAC
 *    over CDOL1, ISO/IEC 7816-4 padding (same byte layout as ISO 9797-1
 *    method 2 but emitted by [Padding.ISO_7816_4]). Key is the 16-byte
 *    SK_AC derived from `SkAcDeriver` for the SM3 mode. See [computeSm4]
 *    / [verifySm4]. Truncation: first 8 bytes of the last block (matches
 *    `PdaAlgorithm.dll`, reports/05 §2.5).
 */
object ArqcVerifier {

    private const val KEY_LEN = 16

    // ---- DES path (3DES RetailMAC) ----------------------------------------

    /** Returns true iff [bit55Nodes] contains a 9F26 that matches the
     *  computed ARQC. False when 9F26 is missing or different. */
    fun verify(udk: ByteArray, bit55Nodes: List<TlvNode>): Boolean {
        require(udk.size == KEY_LEN) { "UDK must be 16 bytes (2-key 3DES)" }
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

    // ---- SM3 path (SM4-CBC-MAC) -------------------------------------------

    /**
     * V11 GM ARQC verifier: SM4-CBC-MAC over CDOL1 with [skAc] as the
     * 16-byte session key. Returns true iff [bit55Nodes] contains a
     * 9F26 that matches; false on missing tag or mismatch.
     */
    fun verifySm4(skAc: ByteArray, bit55Nodes: List<TlvNode>): Boolean {
        require(skAc.size == KEY_LEN) { "SK_AC must be 16 bytes (SM4)" }
        val expected = computeSm4(skAc, bit55Nodes)
        val actual = findTag(bit55Nodes, "9F26") ?: return false
        return actual.contentEquals(expected)
    }

    /**
     * Standalone CDOL1 → expected ARQC for the V11 GM SM4 path. Same
     * CDOL1 byte ordering as [compute] (the Cdol1Builder layout already
     * matches the PDA's GM expectation per reports/05 §2.5).
     */
    fun computeSm4(skAc: ByteArray, bit55Nodes: List<TlvNode>): ByteArray {
        val data = Cdol1Builder.build(bit55Nodes)
        return Sm4CbcMac.mac(skAc, data, Padding.ISO_7816_4)
    }

    // ---- internals --------------------------------------------------------

    private fun findTag(nodes: List<TlvNode>, tag: String): ByteArray? {
        for (n in nodes) {
            if (n.tag.equals(tag, ignoreCase = true)) return n.value
            findTag(n.children, tag)?.let { return it }
        }
        return null
    }
}
