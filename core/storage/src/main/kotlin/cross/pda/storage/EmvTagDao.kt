package cross.pda.storage

/**
 * CRUD wrapper around `t_emvtlv` — the EMV tag dictionary.
 *
 * Columns (real-DB schema): `tag, spec, source, type, maxlen, comment`.
 *
 * `(tag, spec)` is NOT unique. The original PDA dictionary has
 * legitimate duplicate `(tag, spec)` rows (e.g. `9F5C JCB` carries
 * two unrelated meanings), and the EXE's `INSERT INTO t_emvtlv`
 * has no UNIQUE constraint. [find] therefore returns the first
 * matching row; [findByTag] is the canonical multi-result query.
 * [upsert] updates the first match if any, otherwise inserts.
 *
 * The UI-facing [listAll] ordering matches the reverse-engineered
 * EXE query (`ORDER BY length(tag), tag ASC`), which groups short
 * tags (`42`, `4F`, …) before long ones (`DF8301`, `FF8106`).
 */
class EmvTagDao(private val database: Database) {

    /** Row count; cheap, used by [EmvTagSeed.seedIfEmpty] for the empty check. */
    fun count(): Int = database.withLock {
        database.connection.createStatement().use { stmt ->
            stmt.executeQuery("SELECT COUNT(*) FROM t_emvtlv").use { rs ->
                rs.next()
                rs.getInt(1)
            }
        }
    }

    /** All rows, ordered the way the original PDA displays them. */
    fun listAll(): List<EmvTag> = database.withLock {
        buildList {
            database.connection.createStatement().use { stmt ->
                stmt.executeQuery(BASE_SELECT + " ORDER BY length(tag), tag ASC").use { rs ->
                    while (rs.next()) add(rs.toEmvTag())
                }
            }
        }
    }

    /**
     * All rows for a given tag across specs, ordered by `spec ASC`.
     *
     * Lookup is case-insensitive on the [tag] hex string to match V11's
     * `WHERE UPPER(tag) = UPPER(?)` query (D_emv_icc_diff §1). The seed
     * inserts upper-case hex but user input from the UI search box may
     * be either case; both must resolve.
     */
    fun findByTag(tag: String): List<EmvTag> = database.withLock {
        buildList {
            database.connection
                .prepareStatement("$BASE_SELECT WHERE UPPER(tag) = UPPER(?) ORDER BY spec ASC")
                .use { ps ->
                    ps.setString(1, tag)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) add(rs.toEmvTag())
                    }
                }
        }
    }

    /** Specific (tag, spec) tuple, or null when absent. */
    fun find(tag: String, spec: EmvSpec): EmvTag? = database.withLock {
        findLocked(tag, spec)
    }

    private fun findLocked(tag: String, spec: EmvSpec): EmvTag? {
        database.connection
            .prepareStatement("$BASE_SELECT WHERE tag = ? AND spec = ?")
            .use { ps ->
                ps.setString(1, tag)
                ps.setInt(2, spec.code)
                ps.executeQuery().use { rs ->
                    if (rs.next()) return rs.toEmvTag()
                }
            }
        return null
    }

    /**
     * Case-insensitive substring search on `comment`. An empty [keyword]
     * returns [listAll]; non-empty keywords use `LIKE` with both sides
     * lower-cased so it behaves consistently across SQLite builds that
     * do not load the ICU extension.
     */
    fun searchByName(keyword: String): List<EmvTag> {
        if (keyword.isEmpty()) return listAll()
        val pattern = "%" + keyword.lowercase() + "%"
        return database.withLock {
            buildList {
                database.connection
                    .prepareStatement(
                        "$BASE_SELECT WHERE lower(comment) LIKE ? " +
                            "ORDER BY length(tag), tag ASC"
                    )
                    .use { ps ->
                        ps.setString(1, pattern)
                        ps.executeQuery().use { rs ->
                            while (rs.next()) add(rs.toEmvTag())
                        }
                    }
            }
        }
    }

    /**
     * Return every row whose `spec` bit is set in [specMask].
     *
     * A mask of `0` returns an empty list (nothing requested);
     * `0xFF` returns everything. Rows whose `spec` column holds a
     * value that does not match any known enum bit are skipped —
     * this cannot happen under the DAO's own inserts but guards
     * hand-edited databases.
     */
    fun listBySpecMask(specMask: Int): List<EmvTag> {
        if (specMask == 0) return emptyList()
        val matching = EmvSpec.entries.filter { (it.code and specMask) != 0 }
        if (matching.isEmpty()) return emptyList()
        val placeholders = matching.joinToString(",") { "?" }
        val sql = "$BASE_SELECT WHERE spec IN ($placeholders) " +
            "ORDER BY length(tag), tag ASC"
        return database.withLock {
            buildList {
                database.connection.prepareStatement(sql).use { ps ->
                    matching.forEachIndexed { idx, s -> ps.setInt(idx + 1, s.code) }
                    ps.executeQuery().use { rs ->
                        while (rs.next()) add(rs.toEmvTag())
                    }
                }
            }
        }
    }

    /**
     * Find-then-insert-or-update on the (tag, spec) composite key.
     * Two round-trips, same shape as [SysParamDao.upsert]; bulk
     * callers should use [saveAll] or wrap a loop in
     * [Database.withTransaction] for atomicity.
     */
    fun upsert(row: EmvTag): Unit = database.withLock {
        val existing = findLocked(row.tag, row.spec)
        if (existing == null) {
            insert(row)
        } else {
            update(row)
        }
    }

    /** True if a row was present and got deleted; false if there was nothing to delete. */
    fun delete(tag: String, spec: EmvSpec): Boolean = database.withLock {
        database.connection
            .prepareStatement("DELETE FROM t_emvtlv WHERE tag = ? AND spec = ?")
            .use { ps ->
                ps.setString(1, tag)
                ps.setInt(2, spec.code)
                ps.executeUpdate() > 0
            }
    }

    /** Delete every row; returns the number of rows that were there. */
    fun deleteAll(): Int = database.withLock {
        database.connection.createStatement().use { stmt ->
            stmt.executeUpdate("DELETE FROM t_emvtlv")
        }
    }

    /**
     * Bulk-insert [tags] inside a single transaction. `(tag, spec)`
     * duplicates are accepted intentionally — the EMV dictionary
     * defines several "same tag, same spec, different meaning"
     * entries (e.g. `9F5C JCB` carries two unrelated rows). Existing
     * DB rows are left alone — call [deleteAll] first for a clean
     * reseed.
     */
    fun saveAll(tags: List<EmvTag>) {
        database.withTransaction {
            tags.forEach { insert(it) }
        }
    }

    /** Delete existing dictionary rows and insert [tags] in one transaction. */
    fun replaceAll(tags: List<EmvTag>) {
        database.withTransaction {
            database.connection.createStatement().use { stmt ->
                stmt.executeUpdate("DELETE FROM t_emvtlv")
            }
            tags.forEach { insert(it) }
        }
    }

    // ---- internals ---------------------------------------------------------

    private fun insert(row: EmvTag) {
        database.connection
            .prepareStatement(
                "INSERT INTO t_emvtlv (tag, spec, source, type, maxlen, comment) " +
                    "VALUES (?, ?, ?, ?, ?, ?)"
            )
            .use { ps ->
                ps.setString(1, row.tag)
                ps.setInt(2, row.spec.code)
                ps.setInt(3, row.source.code)
                ps.setInt(4, row.type.code)
                ps.setString(5, row.maxlen)
                ps.setString(6, row.comment)
                ps.executeUpdate()
            }
    }

    private fun update(row: EmvTag) {
        database.connection
            .prepareStatement(
                "UPDATE t_emvtlv SET source = ?, type = ?, maxlen = ?, comment = ? " +
                    "WHERE tag = ? AND spec = ?"
            )
            .use { ps ->
                ps.setInt(1, row.source.code)
                ps.setInt(2, row.type.code)
                ps.setString(3, row.maxlen)
                ps.setString(4, row.comment)
                ps.setString(5, row.tag)
                ps.setInt(6, row.spec.code)
                ps.executeUpdate()
            }
    }

    private fun java.sql.ResultSet.toEmvTag(): EmvTag = EmvTag(
        tag = getString(1) ?: "",
        spec = EmvSpec.fromCode(getInt(2)),
        source = EmvSource.fromCode(getInt(3)),
        type = EmvDataClass.fromCode(getInt(4)),
        maxlen = getString(5) ?: "",
        comment = getString(6) ?: "",
    )

    private companion object {
        const val BASE_SELECT =
            "SELECT tag, spec, source, type, maxlen, comment FROM t_emvtlv"
    }
}
