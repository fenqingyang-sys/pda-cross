package cross.pda.storage

/**
 * CRUD wrapper around `t_ruledata` — the response-dataset registry.
 *
 * Key is `(paramId, id)`. `name` is trimmed on read, per the EXE
 * `SELECT trim(name)` convention documented in `reports/11`.
 *
 * Concurrency: every public method is wrapped in [Database.withLock] so
 * the SELECT-then-INSERT pair inside [upsert] / [allocateAndInsert] is
 * not interleaved by another thread.
 */
class RuleDataDao(private val database: Database) {

    fun listForParam(paramId: Int): List<RuleData> = database.withLock {
        buildList {
            database.connection
                .prepareStatement(
                    "SELECT paramid, id, name FROM t_ruledata " +
                        "WHERE paramid = ? ORDER BY id ASC"
                )
                .use { ps ->
                    ps.setInt(1, paramId)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) add(rowOf(rs))
                    }
                }
        }
    }

    fun findName(paramId: Int, id: Int): String? = database.withLock {
        database.connection
            .prepareStatement("SELECT name FROM t_ruledata WHERE paramid = ? AND id = ?")
            .use { ps ->
                ps.setInt(1, paramId)
                ps.setInt(2, id)
                ps.executeQuery().use { rs ->
                    if (rs.next()) (rs.getString(1) ?: "").trim() else null
                }
            }
    }

    fun findById(paramId: Int, id: Int): RuleData? = database.withLock {
        findByIdLocked(paramId, id)
    }

    fun upsert(data: RuleData): Unit = database.withLock {
        upsertLocked(data)
    }

    fun delete(paramId: Int, id: Int): Boolean = database.withLock {
        database.connection
            .prepareStatement("DELETE FROM t_ruledata WHERE paramid = ? AND id = ?")
            .use { ps ->
                ps.setInt(1, paramId)
                ps.setInt(2, id)
                ps.executeUpdate() > 0
            }
    }

    /**
     * Return `max(id) + 1` within the given [paramId], or `1` if no rows
     * exist. Matches the original PDA's monotonically-increasing allocation
     * scoped to a profile.
     *
     * Note: this is a single SELECT and is **not** a reservation. Two
     * back-to-back calls without an intervening INSERT will return the
     * same value. Callers that need a fresh id for a new row should use
     * [allocateAndInsert] instead, which holds the connection lock for
     * the entire SELECT-then-INSERT pair.
     */
    fun allocateId(paramId: Int): Int = database.withLock { allocateIdLocked(paramId) }

    /**
     * Atomically allocate a fresh id within [paramId], insert a row with
     * `name = `[name], and return the new id. The whole sequence runs
     * under one [Database.withLock] so two concurrent callers cannot end
     * up with the same id.
     */
    fun allocateAndInsert(paramId: Int, name: String): Int = database.withLock {
        val newId = allocateIdLocked(paramId)
        upsertLocked(RuleData(paramId = paramId, id = newId, name = name))
        newId
    }

    private fun allocateIdLocked(paramId: Int): Int {
        database.connection
            .prepareStatement("SELECT COALESCE(MAX(id), 0) FROM t_ruledata WHERE paramid = ?")
            .use { ps ->
                ps.setInt(1, paramId)
                ps.executeQuery().use { rs ->
                    rs.next()
                    return rs.getInt(1) + 1
                }
            }
    }

    private fun findByIdLocked(paramId: Int, id: Int): RuleData? {
        database.connection
            .prepareStatement("SELECT paramid, id, name FROM t_ruledata WHERE paramid = ? AND id = ?")
            .use { ps ->
                ps.setInt(1, paramId)
                ps.setInt(2, id)
                ps.executeQuery().use { rs ->
                    if (rs.next()) return rowOf(rs)
                }
            }
        return null
    }

    private fun upsertLocked(data: RuleData) {
        val existing = findByIdLocked(data.paramId, data.id)
        if (existing == null) {
            database.connection
                .prepareStatement(
                    "INSERT INTO t_ruledata (paramid, id, name) VALUES (?, ?, ?)"
                )
                .use { ps ->
                    ps.setInt(1, data.paramId)
                    ps.setInt(2, data.id)
                    ps.setString(3, data.name)
                    ps.executeUpdate()
                }
        } else {
            database.connection
                .prepareStatement(
                    "UPDATE t_ruledata SET name = ? WHERE paramid = ? AND id = ?"
                )
                .use { ps ->
                    ps.setString(1, data.name)
                    ps.setInt(2, data.paramId)
                    ps.setInt(3, data.id)
                    ps.executeUpdate()
                }
        }
    }

    private fun rowOf(rs: java.sql.ResultSet): RuleData = RuleData(
        paramId = rs.getInt(1),
        id = rs.getInt(2),
        name = (rs.getString(3) ?: "").trim(),
    )
}
