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

    companion object {
        val EMPTY: Iso8583FieldProfile = Iso8583FieldProfile(mtiSpec = null, fields = emptyMap())
    }
}
