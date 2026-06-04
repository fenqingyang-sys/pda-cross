package cross.pda.storage

/**
 * CRUD wrapper around `t_bitdata` — per-dataset bit generation rules.
 *
 * Columns (real-DB schema): `paramid, dataid, bitno, genrule, bitdata`.
 *
 * Key is `(paramId, dataId, bitNo)`. [saveDataset] replaces all rows for a
 * `(paramId, dataId)` pair atomically (delete then insert inside a single
 * [Database.withTransaction]). Row ordering mirrors the original PDA query
 * `ORDER BY abs(bitno) ASC`.
 *
 * Concurrency: every public method takes [Database.withLock]; multi-step
 * operations like [saveDataset] additionally use [Database.withTransaction]
 * which itself takes the same lock.
 */
class BitDataDao(private val database: Database) {

    fun listForDataset(paramId: Int, dataId: Int): List<BitDataRow> = database.withLock {
        listForDatasetLocked(paramId, dataId)
    }

    fun copyDataset(paramId: Int, sourceDataId: Int, targetDataId: Int): Int {
        require(sourceDataId != targetDataId) {
            "sourceDataId and targetDataId must be different"
        }
        return database.withLock {
            if (database.connection.autoCommit) {
                database.withTransaction {
                    copyDatasetLocked(paramId, sourceDataId, targetDataId)
                }
            } else {
                copyDatasetLocked(paramId, sourceDataId, targetDataId)
            }
        }
    }

    private fun listForDatasetLocked(paramId: Int, dataId: Int): List<BitDataRow> =
        buildList {
            database.connection
                .prepareStatement(
                    "SELECT paramid, dataid, bitno, genrule, bitdata FROM t_bitdata " +
                        "WHERE paramid = ? AND dataid = ? ORDER BY abs(bitno) ASC"
                )
                .use { ps ->
                    ps.setInt(1, paramId)
                    ps.setInt(2, dataId)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) add(rowOf(rs))
                    }
                }
        }

    private fun copyDatasetLocked(paramId: Int, sourceDataId: Int, targetDataId: Int): Int {
        val rows = listForDatasetLocked(paramId, sourceDataId)
        deleteDatasetLocked(paramId, targetDataId)
        rows.map { it.copy(dataId = targetDataId) }.forEach(::insertRowLocked)
        return rows.size
    }

    fun find(paramId: Int, dataId: Int, bitNo: Int): BitDataRow? = database.withLock {
        database.connection
            .prepareStatement(
                "SELECT paramid, dataid, bitno, genrule, bitdata FROM t_bitdata " +
                    "WHERE paramid = ? AND dataid = ? AND bitno = ?"
            )
            .use { ps ->
                ps.setInt(1, paramId)
                ps.setInt(2, dataId)
                ps.setInt(3, bitNo)
                ps.executeQuery().use { rs ->
                    if (rs.next()) rowOf(rs) else null
                }
            }
    }

    /**
     * Replace every row for `(paramId, dataId)` with [rows], atomically.
     *
     * Every element of [rows] must have matching `paramId` and `dataId`;
     * otherwise an [IllegalArgumentException] is raised before any write.
     * An empty [rows] simply clears the dataset.
     */
    fun saveDataset(paramId: Int, dataId: Int, rows: List<BitDataRow>) {
        rows.forEach { row ->
            require(row.paramId == paramId && row.dataId == dataId) {
                "Row (paramId=${row.paramId}, dataId=${row.dataId}) does not match " +
                    "target (paramId=$paramId, dataId=$dataId)"
            }
        }
        database.withTransaction {
            deleteDatasetLocked(paramId, dataId)
            rows.forEach(::insertRowLocked)
        }
    }

    fun deleteDataset(paramId: Int, dataId: Int): Int = database.withLock {
        deleteDatasetLocked(paramId, dataId)
    }

    fun deleteAllForParam(paramId: Int): Int = database.withLock {
        database.connection
            .prepareStatement("DELETE FROM t_bitdata WHERE paramid = ?")
            .use { ps ->
                ps.setInt(1, paramId)
                ps.executeUpdate()
            }
    }

    private fun deleteDatasetLocked(paramId: Int, dataId: Int): Int {
        database.connection
            .prepareStatement("DELETE FROM t_bitdata WHERE paramid = ? AND dataid = ?")
            .use { ps ->
                ps.setInt(1, paramId)
                ps.setInt(2, dataId)
                return ps.executeUpdate()
            }
    }

    private fun insertRowLocked(row: BitDataRow) {
        database.connection
            .prepareStatement(
                "INSERT INTO t_bitdata (paramid, dataid, bitno, genrule, bitdata) " +
                    "VALUES (?, ?, ?, ?, ?)"
            )
            .use { ps ->
                ps.setInt(1, row.paramId)
                ps.setInt(2, row.dataId)
                ps.setInt(3, row.bitNo)
                ps.setInt(4, row.genrule)
                ps.setString(5, row.bitdata)
                ps.executeUpdate()
            }
    }

    private fun rowOf(rs: java.sql.ResultSet): BitDataRow = BitDataRow(
        paramId = rs.getInt(1),
        dataId = rs.getInt(2),
        bitNo = rs.getInt(3),
        genrule = rs.getInt(4),
        bitdata = rs.getString(5) ?: "",
    )
}
