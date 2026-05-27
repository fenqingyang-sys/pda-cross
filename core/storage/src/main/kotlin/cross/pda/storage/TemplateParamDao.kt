package cross.pda.storage

/**
 * CRUD wrapper around `t_template_param` (V11 template system).
 *
 * Uses `INSERT OR REPLACE` for upsert — V11 EXE strings issue exactly
 * that statement (`reports/03 §2.2`):
 *   INSERT OR REPLACE INTO t_template_param (paramid, func_id, name, value) VALUES (?,?,?,?)
 *
 * The composite PK `(paramid, func_id, name)` is enforced at the schema
 * level; INSERT OR REPLACE uses it to overwrite an existing row in
 * place, matching V11's "set value, idempotent" semantics.
 *
 * [deleteByParamId] removes rows for a paramid directly, but the
 * common path is to delete the parent `t_template_func` rows and let
 * the schema's `ON DELETE CASCADE` clear matching params — which only
 * fires when `PRAGMA foreign_keys = ON` is set on the connection (see
 * [Database] bootstrap).
 */
class TemplateParamDao(private val database: Database) {

    fun upsert(paramid: Long, funcId: Long, name: String, value: String?): Unit = database.withLock {
        require(name.isNotBlank()) { "TemplateParamDao.upsert: name must not be blank" }
        database.connection
            .prepareStatement(
                "INSERT OR REPLACE INTO t_template_param (paramid, func_id, name, value) " +
                    "VALUES (?, ?, ?, ?)"
            )
            .use { ps ->
                ps.setLong(1, paramid)
                ps.setLong(2, funcId)
                ps.setString(3, name)
                if (value == null) ps.setNull(4, java.sql.Types.VARCHAR)
                else ps.setString(4, value)
                ps.executeUpdate()
            }
    }

    fun listByFunc(paramid: Long, funcId: Long): List<TemplateParam> = database.withLock {
        buildList {
            database.connection
                .prepareStatement(
                    "SELECT paramid, func_id, name, value FROM t_template_param " +
                        "WHERE paramid = ? AND func_id = ? ORDER BY name ASC"
                )
                .use { ps ->
                    ps.setLong(1, paramid)
                    ps.setLong(2, funcId)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) {
                            add(
                                TemplateParam(
                                    paramid = rs.getLong(1),
                                    funcId = rs.getLong(2),
                                    name = rs.getString(3) ?: "",
                                    value = rs.getString(4),
                                )
                            )
                        }
                    }
                }
        }
    }

    fun deleteByParamId(paramid: Long): Int = database.withLock {
        database.connection
            .prepareStatement("DELETE FROM t_template_param WHERE paramid = ?")
            .use { ps ->
                ps.setLong(1, paramid)
                ps.executeUpdate()
            }
    }

    fun count(): Int = database.withLock {
        database.connection.createStatement().use { stmt ->
            stmt.executeQuery("SELECT COUNT(*) FROM t_template_param").use { rs ->
                rs.next()
                rs.getInt(1)
            }
        }
    }
}
