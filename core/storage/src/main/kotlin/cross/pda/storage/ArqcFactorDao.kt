package cross.pda.storage

/**
 * CRUD wrapper around `t_arqc_factor`.
 *
 * Columns (real-DB schema): `paramid, item, value, type`.
 *
 * Key is `(paramId, item)`. `item` matching is case-insensitive to mirror
 * the EXE `UPPER(TRIM(item)) = UPPER(TRIM(?))` query pattern; `item` is trimmed on
 * read per the `SELECT trim(item)` convention.
 */
class ArqcFactorDao(private val database: Database) {

    fun listForParam(paramId: Int): List<ArqcFactor> = database.withLock {
        buildList {
            database.connection
                .prepareStatement(
                    "SELECT paramid, item, value, type FROM t_arqc_factor " +
                        "WHERE paramid = ? ORDER BY item ASC"
                )
                .use { ps ->
                    ps.setInt(1, paramId)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) add(rowOf(rs))
                    }
                }
        }
    }

    fun findByItem(paramId: Int, item: String): ArqcFactor? = database.withLock {
        database.connection
            .prepareStatement(
                "SELECT paramid, item, value, type FROM t_arqc_factor " +
                    "WHERE paramid = ? AND UPPER(TRIM(item)) = UPPER(TRIM(?))"
            )
            .use { ps ->
                ps.setInt(1, paramId)
                ps.setString(2, item)
                ps.executeQuery().use { rs ->
                    if (rs.next()) rowOf(rs) else null
                }
            }
    }

    fun upsert(factor: ArqcFactor): Unit = database.withLock {
        val existing = findByItem(factor.paramId, factor.item)
        if (existing == null) {
            database.connection
                .prepareStatement(
                    "INSERT INTO t_arqc_factor (paramid, item, value, type) VALUES (?, ?, ?, ?)"
                )
                .use { ps ->
                    ps.setInt(1, factor.paramId)
                    ps.setString(2, factor.item)
                    ps.setString(3, factor.value)
                    ps.setInt(4, factor.type)
                    ps.executeUpdate()
                }
        } else {
            database.connection
                .prepareStatement(
                    "UPDATE t_arqc_factor SET value = ?, type = ? " +
                        "WHERE paramid = ? AND UPPER(TRIM(item)) = UPPER(TRIM(?))"
                )
                .use { ps ->
                    ps.setString(1, factor.value)
                    ps.setInt(2, factor.type)
                    ps.setInt(3, factor.paramId)
                    ps.setString(4, factor.item)
                    ps.executeUpdate()
                }
        }
    }

    fun delete(paramId: Int, item: String): Boolean = database.withLock {
        database.connection
            .prepareStatement(
                "DELETE FROM t_arqc_factor WHERE paramid = ? AND UPPER(TRIM(item)) = UPPER(TRIM(?))"
            )
            .use { ps ->
                ps.setInt(1, paramId)
                ps.setString(2, item)
                ps.executeUpdate() > 0
            }
    }

    fun deleteAllForParam(paramId: Int): Int = database.withLock {
        database.connection
            .prepareStatement("DELETE FROM t_arqc_factor WHERE paramid = ?")
            .use { ps ->
                ps.setInt(1, paramId)
                ps.executeUpdate()
            }
    }

    private fun rowOf(rs: java.sql.ResultSet): ArqcFactor = ArqcFactor(
        paramId = rs.getInt(1),
        item = (rs.getString(2) ?: "").trim(),
        value = rs.getString(3) ?: "",
        type = rs.getInt(4),
    )
}
