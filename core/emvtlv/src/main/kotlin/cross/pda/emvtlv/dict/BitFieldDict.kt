package cross.pda.emvtlv.dict

/**
 * One row of the bit-field dictionary: the label for a single bit position
 * inside a (tag, spec) value.
 *
 * - [tag] is uppercase hex, no leading zeros stripped (matches BER tag form).
 * - [spec] is the PDA spec id (1=EMV, 2=PBOC/qPBOC, 4=MasterCard, 16=JCB,
 *   32=AMEX, 64=Discover) — see PDA's spec dropdown.
 * - [byte] is 1-indexed from the leftmost byte of the value.
 * - [bit] is 1-indexed MSB-first (8 = MSB, 1 = LSB), per ISO/EMV convention.
 */
data class BitFieldEntry(
    val tag: String,
    val spec: Int,
    val byte: Int,
    val bit: Int,
    val text: String,
)

/**
 * Free-form descriptive line attached to a (tag, spec) pair. Mirrors the
 * `specials[]` array in the source JSON dumps — these encode "if Byte2 Bit8
 * is unset, additionally print …" type rules that don't fit the bit table.
 *
 * Renderers append every special verbatim after the per-bit lines. Real
 * conditional logic is left to direct handlers (the conditions are encoded
 * in Chinese prose in the source).
 */
data class BitFieldSpecial(
    val tag: String,
    val spec: Int,
    val text: String,
)

/**
 * In-memory bit-field dictionary. Loaded once from classpath TSVs and
 * indexed by (tag, spec) for O(1) lookup.
 *
 * Source: `emvtlv_builtin_bitfield_tables.json` from the PDA reverse-
 * engineering dump (38 tag/spec entries, 816 bit rows, 3 specials at the
 * time this code was written).
 */
class BitFieldDict(
    val entries: List<BitFieldEntry>,
    val specials: List<BitFieldSpecial>,
) {

    private val byKey: Map<Pair<String, Int>, List<BitFieldEntry>> =
        entries.groupBy { it.tag.uppercase() to it.spec }

    private val specialsByKey: Map<Pair<String, Int>, List<BitFieldSpecial>> =
        specials.groupBy { it.tag.uppercase() to it.spec }

    /** Bits for the given (tag, spec). Returns empty list when none registered. */
    fun lookup(tag: String, spec: Int): List<BitFieldEntry> =
        byKey[tag.uppercase() to spec].orEmpty()

    /** Free-form special lines for the given (tag, spec). */
    fun specialsFor(tag: String, spec: Int): List<String> =
        specialsByKey[tag.uppercase() to spec].orEmpty().map { it.text }

    /** True iff [lookup] would return at least one entry. */
    fun hasEntry(tag: String, spec: Int): Boolean = byKey.containsKey(tag.uppercase() to spec)

    companion object {
        private const val DICT_PATH = "/bitfield_dict.tsv"
        private const val SPECIALS_PATH = "/bitfield_specials.tsv"

        fun loadBundled(): BitFieldDict {
            val entries = TsvReader.readResource(DICT_PATH).map { row ->
                require(row.size == 5) { "bitfield_dict.tsv expects 5 columns, got: $row" }
                BitFieldEntry(
                    tag = row[0].uppercase(),
                    spec = row[1].toInt(),
                    byte = row[2].toInt(),
                    bit = row[3].toInt(),
                    text = row[4],
                )
            }
            val specials = TsvReader.readResource(SPECIALS_PATH).map { row ->
                require(row.size == 3) { "bitfield_specials.tsv expects 3 columns, got: $row" }
                BitFieldSpecial(
                    tag = row[0].uppercase(),
                    spec = row[1].toInt(),
                    text = row[2],
                )
            }
            return BitFieldDict(entries, specials)
        }
    }
}
