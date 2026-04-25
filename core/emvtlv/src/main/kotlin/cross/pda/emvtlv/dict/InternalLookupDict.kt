package cross.pda.emvtlv.dict

/** A single (value -> label) row inside an internal lookup table. */
data class LookupRow(val value: Int, val text: String)

/** A single (bit -> label) row inside an internal bitmask block. */
data class BitmaskRow(val bit: Int, val text: String)

/**
 * Internal helper dictionaries used by **direct handlers** (not by the
 * generic engines). These are nameless lookup blocks inside PDA's binary
 * (e.g. "Cryptogram Type / AC Type", "CVM Code") that hand-rolled handlers
 * for tags like 9F27 / 9F10 reach into when decoding sub-fields.
 *
 * Three sub-dictionaries:
 * - [lookups]: slug -> [LookupRow]s, integer-keyed.
 * - [bitmasks]: slug -> [BitmaskRow]s, bit-keyed (1..8 MSB-first).
 * - [arc8a]: ARC code (e.g. "Y1") -> human-readable label.
 *
 * Source: `lookup`/`bitmask`/`arc_8a` rows of
 * `emvtlv_builtin_lookup_tables.json`.
 */
class InternalLookupDict(
    val lookups: Map<String, List<LookupRow>>,
    val bitmasks: Map<String, List<BitmaskRow>>,
    val arc8a: Map<String, String>,
) {

    /** Look up [value] in the named [slug] table. Null when unknown. */
    fun lookup(slug: String, value: Int): String? =
        lookups[slug]?.firstOrNull { it.value == value }?.text

    /** Bitmask rows for [slug] (or null if no such block). */
    fun bitmask(slug: String): List<BitmaskRow>? = bitmasks[slug]

    /** Looks up an Authorisation Response Code label for tag 8A. */
    fun arc(code: String): String? = arc8a[code]

    companion object {
        private const val LOOKUP_PATH = "/internal_lookup_dict.tsv"
        private const val BITMASK_PATH = "/internal_bitmask_dict.tsv"
        private const val ARC_PATH = "/arc_8a_dict.tsv"

        fun loadBundled(): InternalLookupDict {
            val lookups: Map<String, List<LookupRow>> = TsvReader.readResource(LOOKUP_PATH)
                .map { row ->
                    require(row.size == 4) { "internal_lookup_dict.tsv expects 4 columns, got: $row" }
                    row[0] to LookupRow(value = row[2].toInt(), text = row[3])
                }
                .groupBy({ it.first }, { it.second })

            val bitmasks: Map<String, List<BitmaskRow>> = TsvReader.readResource(BITMASK_PATH)
                .map { row ->
                    require(row.size == 4) { "internal_bitmask_dict.tsv expects 4 columns, got: $row" }
                    row[0] to BitmaskRow(bit = row[2].toInt(), text = row[3])
                }
                .groupBy({ it.first }, { it.second })

            val arc: Map<String, String> = TsvReader.readResource(ARC_PATH).associate { row ->
                require(row.size == 2) { "arc_8a_dict.tsv expects 2 columns, got: $row" }
                row[0] to row[1]
            }

            return InternalLookupDict(lookups, bitmasks, arc)
        }
    }
}
