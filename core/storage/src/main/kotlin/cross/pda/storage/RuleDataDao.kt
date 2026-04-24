package cross.pda.storage

/**
 * CRUD wrapper around `t_ruledata` — the response-dataset registry.
 *
 * Key is `(paramId, id)`. `name` is trimmed on read, per the EXE
 * `SELECT trim(name)` convention documented in `reports/11`.
 */
class RuleDataDao(private val database: Database) {

    fun listForParam(paramId: Int): List<RuleData> = buildList {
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

    fun findName(paramId: Int, id: Int): String? {
        database.connection
            .prepareStatement("SELECT name FROM t_ruledata WHERE paramid = ? AND id = ?")
            .use { ps ->
                ps.setInt(1, paramId)
                ps.setInt(2, id)
                ps.executeQuery().use { rs ->
                    if (rs.next()) return (rs.getString(1) ?: "").trim()
                }
            }
        return null
    }

    fun findById(paramId: Int, id: Int): RuleData? {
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

    fun upsert(data: RuleData) {
        val existing = findById(data.paramId, data.id)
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

    fun delete(paramId: Int, id: Int): Boolean {
        database.connection
            .prepareStatement("DELETE FROM t_ruledata WHERE paramid = ? AND id = ?")
            .use { ps ->
                ps.setInt(1, paramId)
                ps.setInt(2, id)
                return ps.executeUpdate() > 0
            }
    }

    /**
     * Return `max(id) + 1` within the given [paramId], or `1` if no rows
     * exist. Matches the original PDA's monotonically-increasing allocation
     * scoped to a profile.
     */
    fun allocateId(paramId: Int): Int {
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

    private fun rowOf(rs: java.sql.ResultSet): RuleData = RuleData(
        paramId = rs.getInt(1),
        id = rs.getInt(2),
        name = (rs.getString(3) ?: "").trim(),
    )
}
