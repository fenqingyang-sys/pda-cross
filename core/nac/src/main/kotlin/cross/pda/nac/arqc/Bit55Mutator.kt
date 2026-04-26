package cross.pda.nac.arqc

import cross.pda.emvtlv.TlvClass
import cross.pda.emvtlv.TlvNode
import cross.pda.emvtlv.TlvParser

/**
 * Insert / replace EMV Tag 91 (Issuer Authentication Data, the ARPC)
 * and Tag 8A (Authorization Response Code, the ARC) in a Bit 55 byte
 * string.
 *
 * The mutator parses the current Bit 55 with [TlvParser], strips any
 * existing 91 / 8A nodes (so a re-run is idempotent), appends the new
 * ones at the end, and re-serialises. Keeping the new tags at the end
 * is fine for issuer-script-style fields — order in EMV is loose for
 * top-level Bit 55 contents.
 *
 * `ffAsNull = false` is passed to the parser because EMV cards
 * sometimes carry 0xFF padding bytes that would otherwise be silently
 * dropped — that would mutate a request before we even get to write
 * the response, and the round-trip (parse → serialize) wouldn't match.
 */
object Bit55Mutator {

    fun writeIssuerAuth(bit55: ByteArray, arpc: ByteArray, arcBytes: ByteArray): ByteArray {
        require(arpc.size == 8) { "ARPC must be 8 bytes" }
        require(arcBytes.size in 1..2) { "ARC must be 1..2 bytes, got ${arcBytes.size}" }

        val existing = if (bit55.isEmpty()) emptyList() else TlvParser.parse(bit55, ffAsNull = false)
        val filtered = existing.filterNot { it.tag.equals("91", true) || it.tag.equals("8A", true) }
        val updated = filtered + listOf(
            TlvNode(tag = "91", tagClass = TlvClass.PRIMITIVE, value = arpc, children = emptyList()),
            TlvNode(tag = "8A", tagClass = TlvClass.PRIMITIVE, value = arcBytes, children = emptyList()),
        )
        return serialize(updated)
    }

    private fun serialize(nodes: List<TlvNode>): ByteArray {
        val out = ArrayList<Byte>(64)
        for (n in nodes) {
            // Tag bytes: parse pairs of hex chars from the TLV tag string.
            for (i in 0 until n.tag.length step 2) {
                val b = n.tag.substring(i, i + 2).toInt(16)
                out.add(b.toByte())
            }
            // Length: BER short form (<128) or long form (1-2 length bytes).
            val len = n.value.size
            when {
                len < 0x80 -> out.add(len.toByte())
                len < 0x100 -> {
                    out.add(0x81.toByte())
                    out.add(len.toByte())
                }
                len < 0x10000 -> {
                    out.add(0x82.toByte())
                    out.add(((len ushr 8) and 0xFF).toByte())
                    out.add((len and 0xFF).toByte())
                }
                else -> error("BER length > 65535 not supported")
            }
            out.addAll(n.value.toList())
        }
        return out.toByteArray()
    }
}
