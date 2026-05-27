package cross.pda.storage

import java.sql.Statement

/**
 * CRUD wrapper around `t_template_func` (V11 template system).
 *
 *   t_template_func(func_id INTEGER PK AUTOINCREMENT, paramid INTEGER NOT NULL, func_code TEXT NOT NULL)
 *
 * Insert returns the SQLite-assigned `func_id` so the caller can write
 * matching `t_template_param` rows via [TemplateParamDao]. Per-paramid
 * deletes cascade to `t_template_param` via the schema-level FK
 * (provided FK enforcement is on for this connection — see [Database]).
 *
 * SQL mirrors the V11 EXE strings (`reports/03 §2.2`):
 *   INSERT INTO t_template_func (paramid, func_code) VALUES (?,?)
 *   SELECT func_id, func_code FROM t_template_func WHERE paramid=?
 *   DELETE FROM t_template_func WHERE paramid=?
 */
class TemplateFuncDao(private val database: Database) {

    fun insert(paramid: Long, funcCode: String): Long = database.withLock {
        require(funcCode.isNotBlank()) { "TemplateFuncDao.insert: funcCode must not be blank" }
        database.connection
            .prepareStatement(
                "INSERT INTO t_template_func (paramid, func_code) VALUES (?, ?)",
                Statement.RETURN_GENERATED_KEYS,
            )
            .use { ps ->
                ps.setLong(1, paramid)
                ps.setString(2, funcCode)
                ps.executeUpdate()
                ps.generatedKeys.use { keys ->
                    check(keys.next()) { "INSERT into t_template_func returned no generated key" }
                    keys.getLong(1)
                }
            }
    }

    fun listByParamId(paramid: Long): List<TemplateFunc> = database.withLock {
        buildList {
            database.connection
                .prepareStatement(
                    "SELECT func_id, paramid, func_code FROM t_template_func " +
                        "WHERE paramid = ? ORDER BY func_id ASC"
                )
                .use { ps ->
                    ps.setLong(1, paramid)
                    ps.executeQuery().use { rs ->
                        while (rs.next()) {
                            add(
                                TemplateFunc(
                                    funcId = rs.getLong(1),
                                    paramid = rs.getLong(2),
                                    funcCode = rs.getString(3) ?: "",
                                )
                            )
                        }
                    }
                }
        }
    }

    fun deleteByParamId(paramid: Long): Int = database.withLock {
        database.connection
            .prepareStatement("DELETE FROM t_template_func WHERE paramid = ?")
            .use { ps ->
                ps.setLong(1, paramid)
                ps.executeUpdate()
            }
    }

    fun count(): Int = database.withLock {
        database.connection.createStatement().use { stmt ->
            stmt.executeQuery("SELECT COUNT(*) FROM t_template_func").use { rs ->
                rs.next()
                rs.getInt(1)
            }
        }
    }
}
