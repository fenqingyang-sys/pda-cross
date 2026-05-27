package cross.pda.storage

/**
 * CRUD wrapper around `t_paramitem`.
 *
 * Key is `(page, paramId, name)`. Name matching is case-insensitive to
 * mirror the EXE's `UPPER(TRIM(name)) = UPPER(TRIM(?))` query pattern (see
 * `reports/11_sqlite_schema_and_import_decisions.md`). Read helpers
 * trim the stored value to match EXE `SELECT trim(value)`.
 */
class PageParamDao(private val database: Database) {

    fun findValue(page: Int, paramId: Int, name: String): String? = database.withLock {
        database.connection
            .prepareStatement(
                "SELECT value FROM t_paramitem " +
                    "WHERE page = ? AND paramid = ? AND UPPER(TRIM(name)) = UPPER(TRIM(?))"
            )
            .use { ps ->
                ps.setInt(1, page)
                ps.setInt(2, paramId)
                ps.setString(3, name)
                ps.executeQuery().use { rs ->
                    if (rs.next()) (rs.getString(1) ?: "").trim() else null
                }
            }
    }

    fun listForPage(page: Int, paramId: Int): List<PageParam> = database.withLock {
        buildList {
            database.connection
                .prepareStatement(
                    "SELECT page, paramid, name, value FROM t_paramitem " +
                        "WHERE page = ? AND paramid = ? ORDER BY name ASC"
                )
                .use { ps ->
                    ps.setInt(1, page)
                    ps.setInt(2, paramId)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) add(rowOf(rs))
                    }
                }
        }
    }

    fun listForParam(paramId: Int): List<PageParam> = database.withLock {
        buildList {
            database.connection
                .prepareStatement(
                    "SELECT page, paramid, name, value FROM t_paramitem " +
                        "WHERE paramid = ? ORDER BY page ASC, name ASC"
                )
                .use { ps ->
                    ps.setInt(1, paramId)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) add(rowOf(rs))
                    }
                }
        }
    }

    /**
     * Insert when no row exists for `(page, paramId, name)` (case-insensitive
     * name), otherwise update the value. Two round-trips (find-then-write)
     * per the existing [SysParamDao] style; callers batching many upserts
     * should wrap the loop in [Database.withTransaction].
     */
    fun upsert(param: PageParam): Unit = database.withLock {
        val exists = keyExists(param.page, param.paramId, param.name)
        if (!exists) {
            database.connection
                .prepareStatement(
                    "INSERT INTO t_paramitem (page, paramid, name, value) VALUES (?, ?, ?, ?)"
                )
                .use { ps ->
                    ps.setInt(1, param.page)
                    ps.setInt(2, param.paramId)
                    ps.setString(3, param.name)
                    ps.setString(4, param.value)
                    ps.executeUpdate()
                }
        } else {
            database.connection
                .prepareStatement(
                    "UPDATE t_paramitem SET value = ? " +
                        "WHERE page = ? AND paramid = ? AND UPPER(TRIM(name)) = UPPER(TRIM(?))"
                )
                .use { ps ->
                    ps.setString(1, param.value)
                    ps.setInt(2, param.page)
                    ps.setInt(3, param.paramId)
                    ps.setString(4, param.name)
                    ps.executeUpdate()
                }
        }
    }

    fun delete(page: Int, paramId: Int, name: String): Boolean = database.withLock {
        database.connection
            .prepareStatement(
                "DELETE FROM t_paramitem " +
                    "WHERE page = ? AND paramid = ? AND UPPER(TRIM(name)) = UPPER(TRIM(?))"
            )
            .use { ps ->
                ps.setInt(1, page)
                ps.setInt(2, paramId)
                ps.setString(3, name)
                ps.executeUpdate() > 0
            }
    }

    fun deleteAllForParam(paramId: Int): Int = database.withLock {
        database.connection
            .prepareStatement("DELETE FROM t_paramitem WHERE paramid = ?")
            .use { ps ->
                ps.setInt(1, paramId)
                ps.executeUpdate()
            }
    }

    private fun keyExists(page: Int, paramId: Int, name: String): Boolean {
        database.connection
            .prepareStatement(
                "SELECT 1 FROM t_paramitem " +
                    "WHERE page = ? AND paramid = ? AND UPPER(TRIM(name)) = UPPER(TRIM(?)) LIMIT 1"
            )
            .use { ps ->
                ps.setInt(1, page)
                ps.setInt(2, paramId)
                ps.setString(3, name)
                ps.executeQuery().use { rs -> return rs.next() }
            }
    }

    private fun rowOf(rs: java.sql.ResultSet): PageParam = PageParam(
        page = rs.getInt(1),
        paramId = rs.getInt(2),
        name = (rs.getString(3) ?: "").trim(),
        // Trim to match EXE `SELECT trim(value)` and keep findValue/list
        // consistent for the same row.
        value = (rs.getString(4) ?: "").trim(),
    )
}
