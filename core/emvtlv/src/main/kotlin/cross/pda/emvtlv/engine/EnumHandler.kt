package cross.pda.emvtlv.engine

import cross.pda.emvtlv.dict.TagEnumDict

/**
 * Generic 1-byte enum interpreter — the EmvTLV equivalent of PDA's
 * `0x417310` helper backed by the table at `0x63dd28`.
 *
 * Used for tags 9C, 9F35, 9F53, 5F57, 9F7A, 9F62, DF06, DF07, DF60.
 *
 * Output:
 * - "Value 0xXX: <label>" when the byte matches a registered entry.
 * - "Value 0xXX: Unknown" when there is an entry for (tag, spec) but the
 *   particular byte is not in the table.
 * - "Length error: …" when the value is not exactly 1 byte.
 *
 * Spec fallback: PDA's dispatcher tries (tag, current) -> (tag, 2) ->
 * (tag, 1). We implement the same chain here so this engine can stand on
 * its own; the registry also re-runs the chain on direct-handler lookups.
 *
 * Returns null when no enum entry exists for the tag at any of the
 * fallback specs — caller should move on.
 */
class EnumHandler(private val dict: TagEnumDict) {

    fun interpret(tag: String, spec: Int, value: ByteArray): String? {
        val resolvedSpec = resolveSpec(tag, spec) ?: return null
        if (value.size != 1) {
            return "Length error: tag $tag enum expects 1 byte, got ${value.size}"
        }
        val byte = value[0].toInt() and 0xFF
        val label = dict.lookup(tag, resolvedSpec, byte) ?: "Unknown"
        return "Value 0x" + byte.toString(16).uppercase().padStart(2, '0') + ": " + label
    }

    /**
     * Apply spec-fallback: try the requested spec, then 2 (PBOC), then 1
     * (EMV). Returns the spec that has an entry for [tag], or null when
     * nothing matches.
     */
    private fun resolveSpec(tag: String, spec: Int): Int? {
        if (dict.hasEntry(tag, spec)) return spec
        if (spec != 2 && dict.hasEntry(tag, 2)) return 2
        if (spec != 1 && dict.hasEntry(tag, 1)) return 1
        return null
    }
}
