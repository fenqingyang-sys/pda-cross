package cross.pda.storage

/**
 * Read-only accessor for `t_plugin`.
 *
 * The Nac page's Set Plugin modal calls [listAll] to render the
 * registry of available plugin DLLs. Mutations (insert / delete) are
 * intentionally absent — there is no JVM-side SPI yet (handoff §2 κ),
 * so adding a row that nothing can dispatch to is meaningless. When
 * the SPI lands, [upsert] / [delete] join here.
 *
 * Imported via [DmpImporter]; the BMI dump is the source of truth for
 * which plugins exist.
 */
class PluginDao(private val database: Database) {

    fun listAll(): List<PluginInfo> = database.withLock {
        val out = mutableListOf<PluginInfo>()
        database.connection.prepareStatement(
            "SELECT id, name, ver, author, mail FROM t_plugin ORDER BY id ASC",
        ).use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    out.add(
                        PluginInfo(
                            id = rs.getInt(1),
                            name = rs.getString(2) ?: "",
                            version = rs.getString(3) ?: "",
                            author = rs.getString(4) ?: "",
                            email = rs.getString(5) ?: "",
                        ),
                    )
                }
            }
        }
        out
    }
}
