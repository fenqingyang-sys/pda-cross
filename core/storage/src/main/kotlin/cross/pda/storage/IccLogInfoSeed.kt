package cross.pda.storage

/**
 * Loads the bundled ICC log classifier rules into [t_iccloginfo].
 *
 * The TSV at [RESOURCE_PATH] is a 35-row dump from the decrypted
 * Windows PDA `pda.db`. Header columns map 1:1 to schema columns:
 *
 * | TSV header | DB column |
 * |------------|-----------|
 * | type       | type      |
 * | data       | data      |
 * | action     | action    |
 * | comment    | comment   |
 *
 * Numeric columns hold raw integer codes (e.g. `2` for COMMAND).
 */
object IccLogInfoSeed {

    /** Classpath path of the bundled TSV (rooted at jar root). */
    const val RESOURCE_PATH: String = "/iccloginfo_seed.tsv"

    /**
     * Parse a TSV [content] string into [IccLogInfo] rows.
     *
     * The first line is the header and is skipped. Blank lines are
     * tolerated. Errors raise [IllegalArgumentException] with the
     * 1-based source line number AND the offending column value.
     */
    fun parse(content: String): List<IccLogInfo> {
        val lines = content.lineSequence().toList()
        if (lines.isEmpty()) return emptyList()

        val out = ArrayList<IccLogInfo>(lines.size)
        // Header is line 1; data starts at line 2.
        for (idx in 1 until lines.size) {
            val lineNumber = idx + 1
            val raw = lines[idx]
            if (raw.isBlank()) continue
            val cols = raw.split('\t')
            require(cols.size == 4) {
                "TSV line $lineNumber has ${cols.size} columns, expected 4"
            }
            val parsed = try {
                IccLogInfo(
                    type = parseIntColumn(cols[0], "type"),
                    data = cols[1],
                    action = IccLogAction.fromCode(parseIntColumn(cols[2], "action")),
                    comment = cols[3],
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
        classLoader: ClassLoader = IccLogInfoSeed::class.java.classLoader!!,
    ): List<IccLogInfo> {
        val resourceName = RESOURCE_PATH.removePrefix("/")
        val stream = classLoader.getResourceAsStream(resourceName)
            ?: error("Bundled resource not found on classpath: $RESOURCE_PATH")
        val content = stream.use { it.readBytes().toString(Charsets.UTF_8) }
        return parse(content)
    }

    /**
     * Idempotent seed: loads the bundled rules into [dao] only when
     * `t_iccloginfo` is empty. Returns the number of rows inserted (0
     * when the table already had data).
     */
    fun seedIfEmpty(
        dao: IccLogInfoDao,
        classLoader: ClassLoader = IccLogInfoSeed::class.java.classLoader!!,
    ): Int {
        if (dao.count() > 0) return 0
        val rows = parseBundled(classLoader)
        dao.saveAll(rows)
        return rows.size
    }
}
