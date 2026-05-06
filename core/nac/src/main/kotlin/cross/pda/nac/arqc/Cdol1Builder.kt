package cross.pda.nac.arqc

import cross.pda.emvtlv.TlvNode

/**
 * Builds the byte-string for ARQC MAC computation and the V11 ARPC
 * pre-image. Two distinct call sites exist:
 *
 *  - [build] feeds the X9.19 RetailMAC that produces ARQC (Visa CVN 10
 *    layout): `9F02 9F03 9F1A 95 5F2A 9A 9C 9F37 82 9F36 (9F10?)`.
 *    Order and per-tag lengths must remain stable — the existing pinned
 *    ARQC vector `04F8D757AE08AA80` asserts against this exact stream.
 *
 *  - [buildArpcPreImage] feeds the V11.1 ARPC computation that drives
 *    SK_AC derivation + ARPC encryption. V11 reverses to a 14-slot
 *    layout (10 standard + IAD + ARQC + CID + PAN + PSN, 85 bytes
 *    total) — see `reports/05 §2.5` and `diff/D_emv_icc_diff.md §4.3`.
 *    Until the SM3/SM4 SK_AC pipeline lands this is exposed as a pure
 *    pre-image builder, not consumed by [ArqcVerifier].
 *
 * Both methods zero-fill missing tags at the tag's canonical length so
 * the byte stream stays deterministic — when the issuer omits a field,
 * the resulting MAC simply fails to match (the correct outcome).
 */
object Cdol1Builder {

    private val DEFAULT_TAGS_AND_LENGTHS: List<Pair<String, Int>> = listOf(
        "9F02" to 6,    // Amount, Authorised
        "9F03" to 6,    // Amount, Other
        "9F1A" to 2,    // Terminal Country Code
        "95"   to 5,    // Terminal Verification Results
        "5F2A" to 2,    // Transaction Currency Code
        "9A"   to 3,    // Transaction Date
        "9C"   to 1,    // Transaction Type
        "9F37" to 4,    // Unpredictable Number
        "82"   to 2,    // Application Interchange Profile
        "9F36" to 2,    // Application Transaction Counter (ATC)
        // 9F10 (Issuer Application Data) only included when present
    )

    /**
     * V11 ARPC pre-image layout. 14 fixed slots, total 85 bytes when
     * every tag is present at canonical length. Order matches
     * `PdaAlgorithm_GenerateARPC` (reports/05 §2.5):
     *
     * `9F02 9F03 9F1A 95 5F2A 9A 9C 9F37 82 9F36 9F10 9F26 9F27 5A 5F34`
     *
     * The four tail slots (9F26, 9F27, 5A, 5F34) are V11-new vs the
     * legacy [DEFAULT_TAGS_AND_LENGTHS] — they carry the on-card
     * cryptogram bits the SK_AC derivation needs for CSU=0/4.
     */
    private val ARPC_PREIMAGE_TAGS_AND_LENGTHS: List<Pair<String, Int>> = listOf(
        "9F02" to 6,    // Amount, Authorised
        "9F03" to 6,    // Amount, Other
        "9F1A" to 2,    // Terminal Country Code
        "95"   to 5,    // Terminal Verification Results
        "5F2A" to 2,    // Transaction Currency Code
        "9A"   to 3,    // Transaction Date
        "9C"   to 1,    // Transaction Type
        "9F37" to 4,    // Unpredictable Number
        "82"   to 2,    // Application Interchange Profile
        "9F36" to 2,    // Application Transaction Counter (ATC)
        "9F10" to 32,   // Issuer Application Data (canonical 32B)
        "9F26" to 8,    // Application Cryptogram (V11-new)
        "9F27" to 1,    // Cryptogram Information Data (V11-new)
        "5A"   to 10,   // PAN (V11-new; F-padded to 10B)
        "5F34" to 1,    // PAN Sequence Number (V11-new)
    )

    /**
     * X9.19 ARQC MAC input. Used by [ArqcVerifier.compute] to feed
     * RetailMAC; the byte order and per-tag default lengths must not
     * change without re-pinning the ARQC test vectors.
     */
    fun build(tlvNodes: List<TlvNode>): ByteArray {
        val flat = flatten(tlvNodes).associateBy { it.tag.uppercase() }
        val out = ArrayList<Byte>(64)
        for ((tag, defaultLen) in DEFAULT_TAGS_AND_LENGTHS) {
            val node = flat[tag]
            if (node != null) {
                out.addAll(node.value.toList())
            } else {
                repeat(defaultLen) { out.add(0) }
            }
        }
        flat["9F10"]?.let { out.addAll(it.value.toList()) }
        return out.toByteArray()
    }

    /**
     * V11 ARPC pre-image builder. Always emits exactly 85 bytes when
     * every slot is at canonical length — missing tags zero-fill, and
     * present tags are inserted by `value` (not re-truncated). Callers
     * that need length validation should enforce it before invocation.
     */
    fun buildArpcPreImage(tlvNodes: List<TlvNode>): ByteArray {
        val flat = flatten(tlvNodes).associateBy { it.tag.uppercase() }
        val totalLen = ARPC_PREIMAGE_TAGS_AND_LENGTHS.sumOf { it.second }
        val out = ArrayList<Byte>(totalLen)
        for ((tag, defaultLen) in ARPC_PREIMAGE_TAGS_AND_LENGTHS) {
            val node = flat[tag]
            if (node != null) {
                out.addAll(node.value.toList())
            } else {
                repeat(defaultLen) { out.add(0) }
            }
        }
        return out.toByteArray()
    }

    private fun flatten(nodes: List<TlvNode>): List<TlvNode> = buildList {
        for (n in nodes) {
            add(n)
            if (n.children.isNotEmpty()) addAll(flatten(n.children))
        }
    }
}
