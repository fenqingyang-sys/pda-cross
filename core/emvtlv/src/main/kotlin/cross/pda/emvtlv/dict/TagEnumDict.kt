package cross.pda.emvtlv.dict

/**
 * One row of the tag-enum dictionary. Used by the 1-byte enum handler for
 * tags whose value is a single-byte selector with a small public enum
 * (e.g. 9C Transaction Type, 9F35 Terminal Type).
 */
data class TagEnumEntry(
    val tag: String,
    val spec: Int,
    val value: Int,
    val text: String,
)

/**
 * In-memory tag-enum dictionary indexed by (tag, spec, value).
 *
 * Source: `tag_enum` rows of `emvtlv_builtin_lookup_tables.json` (9 tags,
 * 59 rows at the time of writing).
 */
class TagEnumDict(val entries: List<TagEnumEntry>) {

    private val byKey: Map<Triple<String, Int, Int>, String> =
        entries.associate { Triple(it.tag.uppercase(), it.spec, it.value) to it.text }

    private val keysByTagSpec: Set<Pair<String, Int>> =
        entries.map { it.tag.uppercase() to it.spec }.toSet()

    /** Returns the label for [value] under (tag, spec), or null if unknown. */
    fun lookup(tag: String, spec: Int, value: Int): String? =
        byKey[Triple(tag.uppercase(), spec, value)]

    /** True iff at least one entry exists for (tag, spec). */
    fun hasEntry(tag: String, spec: Int): Boolean =
        keysByTagSpec.contains(tag.uppercase() to spec)

    companion object {
        private const val DICT_PATH = "/tag_enum_dict.tsv"

        fun loadBundled(): TagEnumDict {
            val entries = TsvReader.readResource(DICT_PATH).map { row ->
                require(row.size == 4) { "tag_enum_dict.tsv expects 4 columns, got: $row" }
                TagEnumEntry(
                    tag = row[0].uppercase(),
                    spec = row[1].toInt(),
                    value = row[2].toInt(),
                    text = row[3],
                )
            }
            return TagEnumDict(entries)
        }
    }
}
