package cross.pda.storage

import cross.pda.iso8583.BitSpec

/**
 * In-memory projection of a single profile's `t_iso8583` rows.
 *
 * [mtiSpec] holds the special `bitno = 0` row (`MsgCode` in BMI) that
 * describes how the MTI is encoded. It is optional because legacy
 * profiles can omit it. [fields] contains the normal ISO 8583 data
 * fields (bits 2..128); bit 1 (the secondary-bitmap flag) is derived
 * by the encoder at pack time and never stored.
 */
data class Iso8583FieldProfile(
    val mtiSpec: BitSpec?,
    val fields: Map<Int, BitSpec>,
) {
    init {
        fields.keys.forEach { bit ->
            require(bit in 2..128) {
                "field bit must be in 2..128, got $bit (bit 0 belongs in mtiSpec; bit 1 is reserved)"
            }
        }
    }

    /**
     * Bit-id → display name map sourced from each field's [BitSpec.name].
     *
     * Bits whose name is blank or whitespace-only are dropped — UI callers
     * (e.g. the Nac Recv pane's `Bit nn FieldName = value` rendering) only
     * want named bits and would otherwise leak `Bit nn  = value` with a
     * stray space.
     *
     * Computed lazily so repeated calls in the same composition cycle do
     * not rebuild the map. A [data class] property declared in the body
     * does not participate in `equals` / `hashCode` / `copy`, so two
     * profiles with the same [fields] still compare equal.
     */
    val bitNames: Map<Int, String> by lazy {
        fields.entries
            .asSequence()
            .filter { it.value.name.isNotBlank() }
            .associate { it.key to it.value.name }
    }

    companion object {
        val EMPTY: Iso8583FieldProfile = Iso8583FieldProfile(mtiSpec = null, fields = emptyMap())
    }
}
