package cross.pda.storage

/**
 * Executes a legacy PDA `.dmp` text script against a [Database].
 *
 * The import is wrapped in a single [Database.withTransaction]. Any SQL
 * failure rolls the transaction back so partial imports never leak
 * into the database (reports/09 §5). See [classify] for the per-line
 * control-code semantics and [ImportReport] for the outcome shape.
 *
 * When a `01,<oldId>,<name>` header is encountered, the importer
 * allocates a fresh local paramid via [SysParamDao.allocateId], writes
 * it to `t_sysparam`, and substitutes every subsequent `%d` token in
 * `code=02`/bare-SQL lines with that id. `code=03` lines execute
 * verbatim.
 */
class DmpImporter(private val database: Database) {

    private val sysParamDao = SysParamDao(database)

    /**
     * Import from raw file bytes. Decodes via [DmpCharset] so legacy
     * Windows GBK dumps and new UTF-8 dumps both round-trip correctly —
     * callers should prefer this over reading the file as text themselves.
     */
    fun import(bytes: ByteArray): ImportReport = import(DmpCharset.decode(bytes))

    fun import(content: String): ImportReport {
        var executed = 0
        var profileId: Int? = null
        var profileName: String? = null
        var failedLine: Int? = null
        var failedSql: String? = null
        var errorMessage: String? = null

        try {
            database.withTransaction {
                content.lineSequence().forEachIndexed { index, rawLine ->
                    val lineNumber = index + 1
                    when (val classified = classify(rawLine)) {
                        is DmpLine.Ignore -> Unit

                        is DmpLine.ProfileHeader -> {
                            val allocated = sysParamDao.allocateId()
                            sysParamDao.upsert(allocated, classified.name)
                            profileId = allocated
                            profileName = classified.name
                        }

                        is DmpLine.Sql -> {
                            val sql = resolveSql(classified, profileId)
                            try {
                                validateAllowedSql(sql)
                                database.connection.createStatement().use { stmt ->
                                    stmt.execute(sql)
                                }
                                executed++
                            } catch (t: Throwable) {
                                failedLine = lineNumber
                                failedSql = sql
                                errorMessage = t.message
                                throw t
                            }
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            if (errorMessage == null) {
                errorMessage = t.message ?: t::class.qualifiedName ?: "DMP import failed"
            }
            // Swallowed: the details are already captured above and the
            // transaction is rolled back. Null out profile fields so the
            // failure report doesn't dangle a paramid that no longer exists
            // in t_sysparam.
            profileId = null
            profileName = null
        }

        return ImportReport(
            executedCount = executed,
            failedLine = failedLine,
            failedSql = failedSql,
            errorMessage = errorMessage,
            profileId = profileId,
            profileName = profileName,
        )
    }

    /**
     * Resolve a [DmpLine.Sql] to the actual SQL string to submit.
     *
     * `%d` substitution uses plain `String.replace` rather than
     * `String.format` so unrelated `%` tokens (`%Y`, `%%`, percent literals
     * inside stored values) pass through untouched.
     */
    private fun resolveSql(line: DmpLine.Sql, profileId: Int?): String {
        if (!line.substituteProfileId) return line.text
        if (profileId == null) return line.text
        return replaceProfileIdPlaceholders(line.text, profileId)
    }

    private fun replaceProfileIdPlaceholders(sql: String, profileId: Int): String {
        val replacement = profileId.toString()
        val out = StringBuilder(sql.length)
        var inString = false
        var i = 0
        while (i < sql.length) {
            val ch = sql[i]
            if (ch == '\'') {
                out.append(ch)
                if (inString && i + 1 < sql.length && sql[i + 1] == '\'') {
                    out.append(sql[i + 1])
                    i += 2
                    continue
                }
                inString = !inString
                i++
                continue
            }
            if (!inString && ch == '%' && i + 1 < sql.length && sql[i + 1] == 'd') {
                out.append(replacement)
                i += 2
                continue
            }
            out.append(ch)
            i++
        }
        return out.toString()
    }

    private fun validateAllowedSql(sql: String) {
        val statement = singleStatementWithoutTrailingSemicolon(sql)
        val insert = INSERT_REGEX.matchEntire(statement)
        if (insert != null) {
            val table = insert.groupValues[1].lowercase()
            require(table in ALLOWED_INSERT_TABLES) {
                "DMP SQL not allowed: INSERT targets table $table"
            }
            return
        }

        val delete = DELETE_FILEDATA_REGEX.matchEntire(statement)
        if (delete != null) return

        throw IllegalArgumentException("DMP SQL not allowed")
    }

    private fun singleStatementWithoutTrailingSemicolon(sql: String): String {
        val trimmed = sql.trim()
        require(trimmed.isNotEmpty()) { "DMP SQL not allowed: empty statement" }

        var inString = false
        var trailingSemicolonAt: Int? = null
        var i = 0
        while (i < trimmed.length) {
            val ch = trimmed[i]
            if (ch == '\'') {
                if (inString && i + 1 < trimmed.length && trimmed[i + 1] == '\'') {
                    i += 2
                    continue
                }
                inString = !inString
                i++
                continue
            }
            if (!inString && ch == ';') {
                if (trailingSemicolonAt != null || trimmed.substring(i + 1).isNotBlank()) {
                    throw IllegalArgumentException("DMP SQL multiple statements are not allowed")
                }
                trailingSemicolonAt = i
            }
            i++
        }
        return if (trailingSemicolonAt == null) trimmed else trimmed.substring(0, trailingSemicolonAt).trimEnd()
    }

    private companion object {
        private val INSERT_REGEX =
            Regex("""(?is)\Ainsert\s+into\s+([A-Za-z_][A-Za-z0-9_]*)\s*(?:\([^)]*\)\s*)?values\s*\(.+\)\z""")
        private val DELETE_FILEDATA_REGEX =
            Regex("""(?is)\Adelete\s+from\s+t_filedata\s+where\s+type\s*=\s*\d+\z""")

        private val ALLOWED_INSERT_TABLES = setOf(
            "t_sysparam",
            "t_paramitem",
            "t_appsetting",
            "t_iso8583",
            "t_ruledata",
            "t_bitdata",
            "t_rsprule",
            "t_arqc_factor",
            "t_filedata",
            "t_emvtlv",
            "t_ackey",
            "t_def_arqc_factor",
            "t_iccloginfo",
            "t_iccstatus",
            "t_plugin",
        )
    }
}
