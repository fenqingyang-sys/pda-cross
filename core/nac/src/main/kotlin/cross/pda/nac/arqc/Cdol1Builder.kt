package cross.pda.nac.arqc

import cross.pda.emvtlv.TlvNode

/**
 * Builds the byte-string that goes into the ARQC MAC. Per Visa CVN 10
 * (and consistent with most EMV CDOL1 templates), the order is:
 *
 *     9F02 9F03 9F1A 95 5F2A 9A 9C 9F37 82 9F36 (9F10?)
 *
 * Each tag is looked up in [tlvNodes] (the parsed Bit 55). Missing
 * tags get filled with zeros at the tag's "expected length" — keeps
 * the MAC computation deterministic when the issuer omits an optional
 * field (rare in practice; ARQC will then fail to match, which is the
 * correct outcome).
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

    private fun flatten(nodes: List<TlvNode>): List<TlvNode> = buildList {
        for (n in nodes) {
            add(n)
            if (n.children.isNotEmpty()) addAll(flatten(n.children))
        }
    }
}
