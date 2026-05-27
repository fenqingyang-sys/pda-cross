package cross.pda.storage

/**
 * CRUD wrapper around `t_iccstatus` — the EMV SW1/SW2 status code
 * dictionary.
 *
 * Columns (real-DB / V11 schema): `status TEXT, info TEXT`.
 *
 * V11 reads it as
 *   `SELECT info FROM t_iccstatus WHERE upper(status) = upper(?)`
 * (reports/03 §2.2). [findByStatus] therefore wraps both sides in
 * `UPPER(...)` so a user typing `6a82` finds a row stored as `6A82`
 * and vice versa.
 *
 * No UNIQUE constraint on `status` — the underlying schema mirrors
 * the legacy PDA `.dmp` import path which has no declared keys.
 * Callers that want "one row per status" semantics should call
 * [deleteAll] before [saveAll], the same pattern used by
 * [IccLogInfoSeed] and [EmvTagSeed].
 */
class IccStatusDao(private val database: Database) {

    /** Row count; cheap, used by [IccStatusSeed.seedIfEmpty] for the empty check. */
    fun count(): Int = database.withLock {
        database.connection.createStatement().use { stmt ->
            stmt.executeQuery("SELECT COUNT(*) FROM t_iccstatus").use { rs ->
                rs.next()
                rs.getInt(1)
            }
        }
    }

    /** All rows in insertion order (no canonical V11 ordering — UI sorts as needed). */
    fun listAll(): List<IccStatus> = database.withLock {
        buildList {
            database.connection.createStatement().use { stmt ->
                stmt.executeQuery(BASE_SELECT).use { rs ->
                    while (rs.next()) add(rowOf(rs))
                }
            }
        }
    }

    /**
     * Case-insensitive lookup by status code.
     *
     * Mirrors V11's `WHERE upper(status) = upper(?)` query: callers
     * may pass the code in any case and the row matches as long as
     * the stored value differs only in case.
     *
     * Returns `null` when no row matches; if multiple rows share the
     * same status (the schema has no UNIQUE constraint), the first
     * one returned by SQLite wins.
     */
    fun findByStatus(status: String): IccStatus? = database.withLock {
        database.connection
            .prepareStatement(
                "$BASE_SELECT WHERE UPPER(status) = UPPER(?) LIMIT 1"
            )
            .use { ps ->
                ps.setString(1, status)
                ps.executeQuery().use { rs ->
                    if (rs.next()) rowOf(rs) else null
                }
            }
    }

    /** Insert a single row. Duplicates on `status` are accepted (no UNIQUE). */
    fun insert(status: String, info: String): Unit = database.withLock {
        insertLocked(status, info)
    }

    private fun insertLocked(status: String, info: String) {
        database.connection
            .prepareStatement("INSERT INTO t_iccstatus (status, info) VALUES (?, ?)")
            .use { ps ->
                ps.setString(1, status)
                ps.setString(2, info)
                ps.executeUpdate()
            }
    }

    /** Bulk-insert [rows] inside a single transaction. */
    fun saveAll(rows: List<IccStatus>) {
        database.withTransaction {
            rows.forEach { insertLocked(it.status, it.info) }
        }
    }

    /** Delete every row; returns the prior row count. */
    fun deleteAll(): Int = database.withLock {
        database.connection.createStatement().use { stmt ->
            stmt.executeUpdate("DELETE FROM t_iccstatus")
        }
    }

    // ---- internals ---------------------------------------------------------

    private fun rowOf(rs: java.sql.ResultSet): IccStatus = IccStatus(
        status = rs.getString(1) ?: "",
        info = rs.getString(2) ?: "",
    )

    private companion object {
        const val BASE_SELECT = "SELECT status, info FROM t_iccstatus"
    }
}
