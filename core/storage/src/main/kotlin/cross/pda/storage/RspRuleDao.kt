package cross.pda.storage

/**
 * CRUD wrapper around `t_rsprule` — request-to-response matching rules.
 *
 * Columns (real-DB schema):
 * `paramid, msgcode, procode, bitno, offset, length, criteria, value, dataid`.
 *
 * The real DB has no UNIQUE constraint on the table. The DAO still uses
 * `(paramId, msgCode, procCode, bitNo, criteria, offset)` as a logical
 * upsert key because the same `(msgCode, procCode, bitNo, criteria)`
 * triple can legally produce several match ranges when `offset` differs
 * (e.g. matching different bytes of a single bit value).
 *
 * `value` is preserved verbatim (no trim) because trailing whitespace
 * can carry meaning in the match.
 *
 * Concurrency: every public method takes [Database.withLock] so SELECT/
 * UPDATE pairs (used by [upsert]) cannot interleave between the UI thread
 * and the NAC TCP worker pool.
 */
class RspRuleDao(private val database: Database) {

    fun listForParam(paramId: Int): List<RspRule> = database.withLock {
        buildList {
            database.connection
                .prepareStatement(
                    "$BASE_SELECT WHERE paramid = ? " +
                        "ORDER BY msgcode ASC, procode ASC, bitno ASC, criteria ASC, offset ASC"
                )
                .use { ps ->
                    ps.setInt(1, paramId)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) add(rowOf(rs))
                    }
                }
        }
    }

    fun listByMsgCode(paramId: Int, msgCode: String): List<RspRule> = database.withLock {
        buildList {
            database.connection
                .prepareStatement(
                    "$BASE_SELECT WHERE paramid = ? AND msgcode = ? " +
                        "ORDER BY procode ASC, bitno ASC, criteria ASC, offset ASC"
                )
                .use { ps ->
                    ps.setInt(1, paramId)
                    ps.setString(2, msgCode)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) add(rowOf(rs))
                    }
                }
        }
    }

    fun upsert(rule: RspRule): Unit = database.withLock {
        val exists = keyExistsLocked(
            paramId = rule.paramId,
            msgCode = rule.msgCode,
            procCode = rule.procCode,
            bitNo = rule.bitNo,
            criteria = rule.criteria,
            offset = rule.offset,
        )
        if (!exists) {
            database.connection
                .prepareStatement(
                    "INSERT INTO t_rsprule " +
                        "(paramid, msgcode, procode, bitno, criteria, length, offset, value, dataid) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)"
                )
                .use { ps ->
                    ps.setInt(1, rule.paramId)
                    ps.setString(2, rule.msgCode)
                    ps.setString(3, rule.procCode)
                    ps.setInt(4, rule.bitNo)
                    ps.setInt(5, rule.criteria)
                    ps.setInt(6, rule.length)
                    ps.setInt(7, rule.offset)
                    ps.setString(8, rule.value)
                    ps.setInt(9, rule.dataId)
                    ps.executeUpdate()
                }
        } else {
            database.connection
                .prepareStatement(
                    "UPDATE t_rsprule SET length = ?, value = ?, dataid = ? " +
                        "WHERE paramid = ? AND msgcode = ? AND procode = ? " +
                        "AND bitno = ? AND criteria = ? AND offset = ?"
                )
                .use { ps ->
                    ps.setInt(1, rule.length)
                    ps.setString(2, rule.value)
                    ps.setInt(3, rule.dataId)
                    ps.setInt(4, rule.paramId)
                    ps.setString(5, rule.msgCode)
                    ps.setString(6, rule.procCode)
                    ps.setInt(7, rule.bitNo)
                    ps.setInt(8, rule.criteria)
                    ps.setInt(9, rule.offset)
                    ps.executeUpdate()
                }
        }
    }

    fun delete(
        paramId: Int,
        msgCode: String,
        procCode: String,
        bitNo: Int,
        criteria: Int,
        offset: Int,
    ): Boolean = database.withLock {
        database.connection
            .prepareStatement(
                "DELETE FROM t_rsprule " +
                    "WHERE paramid = ? AND msgcode = ? AND procode = ? " +
                    "AND bitno = ? AND criteria = ? AND offset = ?"
            )
            .use { ps ->
                ps.setInt(1, paramId)
                ps.setString(2, msgCode)
                ps.setString(3, procCode)
                ps.setInt(4, bitNo)
                ps.setInt(5, criteria)
                ps.setInt(6, offset)
                ps.executeUpdate() > 0
            }
    }

    fun deleteAllForParam(paramId: Int): Int = database.withLock {
        database.connection
            .prepareStatement("DELETE FROM t_rsprule WHERE paramid = ?")
            .use { ps ->
                ps.setInt(1, paramId)
                ps.executeUpdate()
            }
    }

    /**
     * Re-point every rule whose `dataid` equals [oldDataId] to [newDataId]
     * within [paramId]. Returns the number of affected rows. Used by the
     * UI's "delete dataset" path to clear references rather than leaving
     * orphan `dataid` pointers that the runtime resolves to empty
     * datasets (silent empty-body responses).
     */
    fun retargetDataId(paramId: Int, oldDataId: Int, newDataId: Int): Int = database.withLock {
        database.connection
            .prepareStatement(
                "UPDATE t_rsprule SET dataid = ? WHERE paramid = ? AND dataid = ?"
            )
            .use { ps ->
                ps.setInt(1, newDataId)
                ps.setInt(2, paramId)
                ps.setInt(3, oldDataId)
                ps.executeUpdate()
            }
    }

    private fun keyExistsLocked(
        paramId: Int,
        msgCode: String,
        procCode: String,
        bitNo: Int,
        criteria: Int,
        offset: Int,
    ): Boolean {
        database.connection
            .prepareStatement(
                "SELECT 1 FROM t_rsprule " +
                    "WHERE paramid = ? AND msgcode = ? AND procode = ? " +
                    "AND bitno = ? AND criteria = ? AND offset = ? LIMIT 1"
            )
            .use { ps ->
                ps.setInt(1, paramId)
                ps.setString(2, msgCode)
                ps.setString(3, procCode)
                ps.setInt(4, bitNo)
                ps.setInt(5, criteria)
                ps.setInt(6, offset)
                ps.executeQuery().use { rs -> return rs.next() }
            }
    }

    private fun rowOf(rs: java.sql.ResultSet): RspRule = RspRule(
        paramId = rs.getInt(1),
        msgCode = rs.getString(2) ?: "",
        procCode = rs.getString(3) ?: "",
        bitNo = rs.getInt(4),
        criteria = rs.getInt(5),
        length = rs.getInt(6),
        offset = rs.getInt(7),
        value = rs.getString(8) ?: "",
        dataId = rs.getInt(9),
    )

    private companion object {
        // Column order mirrors the legacy PDA t_rsprule schema
        // (reports/16 §3.1) so positional INSERTs imported from real
        // BMI.dmp / SBI.dmp scripts land each value in the right column.
        const val BASE_SELECT =
            "SELECT paramid, msgcode, procode, bitno, criteria, length, offset, value, dataid " +
                "FROM t_rsprule"
    }
}
