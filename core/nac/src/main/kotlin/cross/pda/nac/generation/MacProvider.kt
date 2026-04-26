package cross.pda.nac.generation

/**
 * Parsed `Gen Mac` (genrule=7) row, ready to be handed to a real MAC
 * implementation.
 *
 * Layout mirrors PDA's `t_bitdata.bitdata` for the MAC handler at
 * `0x42db57`: `keyId|mode|keyHex|bitList`. The generator pre-validates
 * `keyHex` length (16/32/48 ASCII hex), pre-decodes it to [key] bytes
 * (8/16/24 bytes), parses [keyId] and [mode] as integers, and gathers
 * the request payload over [bitList] (empty = all request bits).
 *
 * Concrete MAC algorithms (DES / 2-key 3DES / 3-key 3DES, X9.19 / X9.52,
 * see `PDA_V10_outputs/reports/07_mac_algorithm_deep_reverse.md`)
 * decide what to do with [keyId] and [mode]. Tests can supply a
 * deterministic fake.
 */
data class MacRequest(
    /** First `|`-segment as parsed integer (typically 0..N indexing into `t_ackey`). */
    val keyId: Int,
    /** Second `|`-segment as parsed integer (PDA's MAC mode flag set). */
    val mode: Int,
    /** Decoded MAC key bytes — 8 / 16 / 24 bytes for single / 2-key / 3-key DES. */
    val key: ByteArray,
    /**
     * Fourth `|`-segment, parsed as a list of ISO 8583 bit numbers.
     * Empty means "MAC over the full request" (PDA tooltip: `List of
     * Bit No. for MAC data(empty for full packet)`).
     */
    val bitList: List<Int>,
    /**
     * Request payload bytes already concatenated in the order PDA would
     * have used: MTI ASCII bytes followed by each selected bit's value
     * (in [bitList] order, or ascending bit order when [bitList] is
     * empty). Implementations typically hand this straight to the MAC
     * primitive without re-collecting it.
     */
    val data: ByteArray,
    /**
     * Initial vector for CBC-style chains (Retail / Cup / Cbc). Defaults
     * to a zero block of the cipher's block size. Sourced from PDA's
     * `t_paramitem.MacVector` when wiring through the parameter store.
     */
    val iv: ByteArray? = null,
    /**
     * Mirror of PDA's `ICC Mac` checkbox: when true the MAC implementation
     * appends a single `0x80` byte to [data] before padding. Currently
     * only honoured by Retail (X9.19) — that is the only mode where the
     * legacy tool exposes the checkbox.
     */
    val iccMacPadding: Boolean = false,
    /**
     * Mirror of PDA's `Bcd2Asc` checkbox: when true the CUP MAC
     * implementation returns the upper-hex of the first half of the MAC
     * block instead of the raw bytes. Ignored by every other mode.
     */
    val bcd2Asc: Boolean = false,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MacRequest) return false
        return keyId == other.keyId &&
            mode == other.mode &&
            key.contentEquals(other.key) &&
            bitList == other.bitList &&
            data.contentEquals(other.data) &&
            iv.contentEqualsOrBothNull(other.iv) &&
            iccMacPadding == other.iccMacPadding &&
            bcd2Asc == other.bcd2Asc
    }

    override fun hashCode(): Int {
        var result = keyId
        result = 31 * result + mode
        result = 31 * result + key.contentHashCode()
        result = 31 * result + bitList.hashCode()
        result = 31 * result + data.contentHashCode()
        result = 31 * result + (iv?.contentHashCode() ?: 0)
        result = 31 * result + iccMacPadding.hashCode()
        result = 31 * result + bcd2Asc.hashCode()
        return result
    }

    private fun ByteArray?.contentEqualsOrBothNull(other: ByteArray?): Boolean {
        if (this == null && other == null) return true
        if (this == null || other == null) return false
        return this.contentEquals(other)
    }
}

/**
 * Abstracts MAC computation so [BitDataGenerator] stays free of any
 * crypto dependency. The real implementation will live in `core/crypto`
 * and consume the parsed [MacRequest]; tests supply a deterministic
 * fake.
 */
fun interface MacProvider {
    /** Compute a MAC over [request]; result goes into the target ISO 8583 bit. */
    fun compute(request: MacRequest): ByteArray
}
