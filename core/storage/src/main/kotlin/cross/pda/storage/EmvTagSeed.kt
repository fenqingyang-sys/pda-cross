package cross.pda.storage

/**
 * Loads the bundled EMV tag dictionary into [t_emvtlv].
 *
 * The TSV at [RESOURCE_PATH] is a 331-row dump from the decrypted
 * Windows PDA `pda.db`. Header columns map 1:1 to schema columns:
 *
 * | TSV header | DB column |
 * |------------|-----------|
 * | tag        | tag       |
 * | spec       | spec      |
 * | source     | source    |
 * | type       | type      |
 * | maxlen     | maxlen    |
 * | comment    | comment   |
 *
 * Numeric columns hold raw integer codes (e.g. `1` for `EmvSpec.GENERAL`,
 * `3` for `EmvSource(ICC|TERMINAL)`), not display labels.
 */
object EmvTagSeed {

    /** Classpath path of the bundled TSV (rooted at jar root). */
    const val RESOURCE_PATH: String = "/emvtlv_seed.tsv"

    /**
     * Parse a TSV [content] string into [EmvTag] rows.
     *
     * The first line is the header and is skipped. Blank lines are
     * tolerated. Errors raise [IllegalArgumentException] with the
     * 1-based source line number AND the offending column value so a
     * malformed dictionary can be fixed without binary search.
     */
    fun parse(content: String): List<EmvTag> {
        val lines = content.lineSequence().toList()
        if (lines.isEmpty()) return emptyList()

        val out = ArrayList<EmvTag>(lines.size)
        // Header is line 1; data starts at line 2.
        for (idx in 1 until lines.size) {
            val lineNumber = idx + 1
            val raw = lines[idx]
            if (raw.isBlank()) continue
            val cols = raw.split('\t')
            require(cols.size == 6) {
                "TSV line $lineNumber has ${cols.size} columns, expected 6"
            }
            val parsed = try {
                EmvTag(
                    tag = cols[0],
                    spec = EmvSpec.fromCode(parseIntColumn(cols[1], "spec")),
                    source = EmvSource.fromCode(parseIntColumn(cols[2], "source")),
                    type = EmvDataClass.fromCode(parseIntColumn(cols[3], "type")),
                    maxlen = cols[4],
                    comment = cols[5],
                )
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException(
                    "TSV line $lineNumber: ${e.message}",
                    e,
                )
            }
            out.add(parsed)
        }
        return out
    }

    private fun parseIntColumn(raw: String, columnName: String): Int =
        raw.toIntOrNull()
            ?: throw IllegalArgumentException(
                "$columnName column expected an integer, got '$raw'",
            )

    /** Read the bundled TSV from the given [classLoader] and parse it. */
    fun parseBundled(
        classLoader: ClassLoader = EmvTagSeed::class.java.classLoader!!,
    ): List<EmvTag> {
        val resourceName = RESOURCE_PATH.removePrefix("/")
        val stream = classLoader.getResourceAsStream(resourceName)
            ?: error("Bundled resource not found on classpath: $RESOURCE_PATH")
        val content = stream.use { it.readBytes().toString(Charsets.UTF_8) }
        return parse(content)
    }

    /**
     * Idempotent seed: loads the bundled dictionary into [dao] only when
     * `t_emvtlv` is empty. Returns the number of rows inserted (0 when
     * the table already had data).
     */
    fun seedIfEmpty(
        dao: EmvTagDao,
        classLoader: ClassLoader = EmvTagSeed::class.java.classLoader!!,
    ): Int {
        if (dao.count() > 0) return 0
        val rows = parseBundled(classLoader)
        dao.saveAll(rows)
        return rows.size
    }
}
