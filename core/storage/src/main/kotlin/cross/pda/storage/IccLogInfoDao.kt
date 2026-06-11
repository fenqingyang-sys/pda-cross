package cross.pda.storage

/**
 * CRUD wrapper around `t_iccloginfo` — the ICC log line classifier.
 *
 * Columns (real-DB schema): `type, data, action, comment`.
 *
 * Logical key is `(type, data, action)` — the same `(type, data)` pair
 * may legitimately fire two different actions (e.g. `recv` lines that
 * also appear as STATUS markers in some flows). The DAO enforces this
 * key in [upsert] and [find]; the underlying table has no UNIQUE
 * constraint to remain `.dmp`-import tolerant.
 */
class IccLogInfoDao(private val database: Database) {

    fun count(): Int = database.withLock {
        database.connection.createStatement().use { stmt ->
            stmt.executeQuery("SELECT COUNT(*) FROM t_iccloginfo").use { rs ->
                rs.next()
                rs.getInt(1)
            }
        }
    }

    /**
     * All rows, ordered by `length(data) DESC` to match V11's
     * `SELECT type, data, action, comment FROM t_iccloginfo
     *  ORDER BY length(data) DESC` query (reports/03 §2.2).
     *
     * Longest markers first means a long prefix (e.g. `APDU SEND:`)
     * always beats a shorter sub-prefix (e.g. `APDU`) during ICC log
     * line classification — the original V10 ASC ordering let short
     * prefixes shadow longer rules.
     */
    fun listAll(): List<IccLogInfo> = database.withLock {
        buildList {
            database.connection.createStatement().use { stmt ->
                stmt.executeQuery(
                    "$BASE_SELECT ORDER BY length(data) DESC"
                ).use { rs ->
                    while (rs.next()) add(rowOf(rs))
                }
            }
        }
    }

    fun find(type: Int, data: String, action: IccLogAction): IccLogInfo? = database.withLock {
        findLocked(type, data, action)
    }

    private fun findLocked(type: Int, data: String, action: IccLogAction): IccLogInfo? {
        database.connection
            .prepareStatement(
                "$BASE_SELECT WHERE type = ? AND data = ? AND action = ?"
            )
            .use { ps ->
                ps.setInt(1, type)
                ps.setString(2, data)
                ps.setInt(3, action.code)
                ps.executeQuery().use { rs ->
                    if (rs.next()) return rowOf(rs)
                }
            }
        return null
    }

    fun upsert(row: IccLogInfo): Unit = database.withLock {
        val existing = findLocked(row.type, row.data, row.action)
        if (existing == null) insert(row) else update(row)
    }

    fun delete(type: Int, data: String, action: IccLogAction): Boolean = database.withLock {
        database.connection
            .prepareStatement(
                "DELETE FROM t_iccloginfo WHERE type = ? AND data = ? AND action = ?"
            )
            .use { ps ->
                ps.setInt(1, type)
                ps.setString(2, data)
                ps.setInt(3, action.code)
                ps.executeUpdate() > 0
            }
    }

    fun deleteAll(): Int = database.withLock {
        database.connection.createStatement().use { stmt ->
            stmt.executeUpdate("DELETE FROM t_iccloginfo")
        }
    }

    fun saveAll(rows: List<IccLogInfo>) {
        database.withTransaction {
            rows.forEach { insert(it) }
        }
    }

    /** Delete existing classifier rows and insert [rows] in one transaction. */
    fun replaceAll(rows: List<IccLogInfo>) {
        database.withTransaction {
            database.connection.createStatement().use { stmt ->
                stmt.executeUpdate("DELETE FROM t_iccloginfo")
            }
            rows.forEach { insert(it) }
        }
    }

    // ---- internals ---------------------------------------------------------

    private fun insert(row: IccLogInfo) {
        database.connection
            .prepareStatement(
                "INSERT INTO t_iccloginfo (type, data, action, comment) VALUES (?, ?, ?, ?)"
            )
            .use { ps ->
                ps.setInt(1, row.type)
                ps.setString(2, row.data)
                ps.setInt(3, row.action.code)
                ps.setString(4, row.comment)
                ps.executeUpdate()
            }
    }

    private fun update(row: IccLogInfo) {
        database.connection
            .prepareStatement(
                "UPDATE t_iccloginfo SET comment = ? " +
                    "WHERE type = ? AND data = ? AND action = ?"
            )
            .use { ps ->
                ps.setString(1, row.comment)
                ps.setInt(2, row.type)
                ps.setString(3, row.data)
                ps.setInt(4, row.action.code)
                ps.executeUpdate()
            }
    }

    private fun rowOf(rs: java.sql.ResultSet): IccLogInfo = IccLogInfo(
        type = rs.getInt(1),
        data = rs.getString(2) ?: "",
        action = IccLogAction.fromCode(rs.getInt(3)),
        comment = rs.getString(4) ?: "",
    )

    private companion object {
        const val BASE_SELECT = "SELECT type, data, action, comment FROM t_iccloginfo"
    }
}
