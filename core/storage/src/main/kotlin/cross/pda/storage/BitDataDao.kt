package cross.pda.storage

/**
 * CRUD wrapper around `t_bitdata` — per-dataset bit generation rules.
 *
 * Key is `(paramId, dataId, bitNo)`. [saveDataset] replaces all rows for a
 * `(paramId, dataId)` pair atomically (delete then insert inside a single
 * [Database.withTransaction]). Row ordering mirrors the original PDA query
 * `ORDER BY abs(bitno) ASC`.
 */
class BitDataDao(private val database: Database) {

    fun listForDataset(paramId: Int, dataId: Int): List<BitDataRow> = buildList {
        database.connection
            .prepareStatement(
                "SELECT paramid, dataid, bitno, type, data FROM t_bitdata " +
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

    fun find(paramId: Int, dataId: Int, bitNo: Int): BitDataRow? {
        database.connection
            .prepareStatement(
                "SELECT paramid, dataid, bitno, type, data FROM t_bitdata " +
                    "WHERE paramid = ? AND dataid = ? AND bitno = ?"
            )
            .use { ps ->
                ps.setInt(1, paramId)
                ps.setInt(2, dataId)
                ps.setInt(3, bitNo)
                ps.executeQuery().use { rs ->
                    if (rs.next()) return rowOf(rs)
                }
            }
        return null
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
            deleteDataset(paramId, dataId)
            rows.forEach(::insertRow)
        }
    }

    fun deleteDataset(paramId: Int, dataId: Int): Int {
        database.connection
            .prepareStatement("DELETE FROM t_bitdata WHERE paramid = ? AND dataid = ?")
            .use { ps ->
                ps.setInt(1, paramId)
                ps.setInt(2, dataId)
                return ps.executeUpdate()
            }
    }

    fun deleteAllForParam(paramId: Int): Int {
        database.connection
            .prepareStatement("DELETE FROM t_bitdata WHERE paramid = ?")
            .use { ps ->
                ps.setInt(1, paramId)
                return ps.executeUpdate()
            }
    }

    private fun insertRow(row: BitDataRow) {
        database.connection
            .prepareStatement(
                "INSERT INTO t_bitdata (paramid, dataid, bitno, type, data) " +
                    "VALUES (?, ?, ?, ?, ?)"
            )
            .use { ps ->
                ps.setInt(1, row.paramId)
                ps.setInt(2, row.dataId)
                ps.setInt(3, row.bitNo)
                ps.setInt(4, row.type)
                ps.setString(5, row.data)
                ps.executeUpdate()
            }
    }

    private fun rowOf(rs: java.sql.ResultSet): BitDataRow = BitDataRow(
        paramId = rs.getInt(1),
        dataId = rs.getInt(2),
        bitNo = rs.getInt(3),
        type = rs.getInt(4),
        data = rs.getString(5) ?: "",
    )
}
