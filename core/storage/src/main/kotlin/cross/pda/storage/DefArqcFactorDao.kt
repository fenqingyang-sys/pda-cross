package cross.pda.storage

class DefArqcFactorDao(private val database: Database) {

    fun listAll(): List<DefArqcFactor> = database.withLock {
        val out = mutableListOf<DefArqcFactor>()
        database.connection.prepareStatement(
            "SELECT item, value, type FROM t_def_arqc_factor ORDER BY item ASC",
        ).use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) out.add(
                    DefArqcFactor(
                        item = rs.getString(1),
                        value = rs.getString(2) ?: "",
                        type = rs.getInt(3),
                    )
                )
            }
        }
        out
    }

    fun upsert(row: DefArqcFactor): Unit = database.withLock {
        database.connection.prepareStatement("DELETE FROM t_def_arqc_factor WHERE item = ?").use { ps ->
            ps.setString(1, row.item); ps.executeUpdate()
        }
        database.connection.prepareStatement(
            "INSERT INTO t_def_arqc_factor (item, value, type) VALUES (?, ?, ?)",
        ).use { ps ->
            ps.setString(1, row.item); ps.setString(2, row.value); ps.setInt(3, row.type)
            ps.executeUpdate()
        }
    }

    /**
     * Initialise per-paramid factors from the default template. No-op
     * when [paramId] already has rows (idempotent).
     */
    fun copyToParam(paramId: Int, target: ArqcFactorDao): Unit = database.withLock {
        if (target.listForParam(paramId).isEmpty()) {
            listAll().forEach { row ->
                target.upsert(ArqcFactor(paramId = paramId, item = row.item, value = row.value, type = row.type))
            }
        }
    }
}
