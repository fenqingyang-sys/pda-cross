package cross.pda.storage

/**
 * CRUD wrapper around `t_sysparam` — the profile registry.
 *
 * The `.dmp` importer calls [upsert] + [allocateId] when it encounters
 * an `01,<oldId>,<name>` header. The Field Definition Editor queries
 * [listAll] to populate its profile dropdown.
 */
class SysParamDao(private val database: Database) {

    fun listAll(): List<SysParam> = database.withLock {
        buildList {
            database.connection.createStatement().use { stmt ->
                stmt.executeQuery("SELECT id, name FROM t_sysparam ORDER BY id ASC").use { rs ->
                    while (rs.next()) add(SysParam(rs.getInt(1), rs.getString(2) ?: ""))
                }
            }
        }
    }

    fun findById(id: Int): SysParam? = database.withLock {
        findByIdLocked(id)
    }

    private fun findByIdLocked(id: Int): SysParam? {
        database.connection
            .prepareStatement("SELECT id, name FROM t_sysparam WHERE id = ?")
            .use { ps ->
                ps.setInt(1, id)
                ps.executeQuery().use { rs ->
                    if (rs.next()) return SysParam(rs.getInt(1), rs.getString(2) ?: "")
                }
            }
        return null
    }

    fun findByName(name: String): SysParam? = database.withLock {
        database.connection
            .prepareStatement("SELECT id, name FROM t_sysparam WHERE name = ?")
            .use { ps ->
                ps.setString(1, name)
                ps.executeQuery().use { rs ->
                    if (rs.next()) SysParam(rs.getInt(1), rs.getString(2) ?: "") else null
                }
            }
    }

    /**
     * Insert when [id] is absent; otherwise update the row's [name].
     *
     * Performs two round-trips (find-then-insert-or-update) because
     * `t_sysparam` has no UNIQUE constraint to support `INSERT OR REPLACE`.
     * This is safe under the Phase 4d single-writer desktop assumption;
     * a bulk caller that needs atomicity across many upserts should wrap
     * the loop in [Database.withTransaction].
     */
    fun upsert(id: Int, name: String): Unit = database.withLock {
        val existing = findByIdLocked(id)
        if (existing == null) {
            database.connection
                .prepareStatement("INSERT INTO t_sysparam (id, name) VALUES (?, ?)")
                .use { ps ->
                    ps.setInt(1, id)
                    ps.setString(2, name)
                    ps.executeUpdate()
                }
        } else {
            database.connection
                .prepareStatement("UPDATE t_sysparam SET name = ? WHERE id = ?")
                .use { ps ->
                    ps.setString(1, name)
                    ps.setInt(2, id)
                    ps.executeUpdate()
                }
        }
    }

    /**
     * Return the next available id: `max(id) + 1`, or `1` on an empty
     * table. Matches the original PDA's monotonically-increasing
     * profile-id allocation.
     */
    fun allocateId(): Int = database.withLock {
        database.connection.createStatement().use { stmt ->
            stmt.executeQuery("SELECT COALESCE(MAX(id), 0) FROM t_sysparam").use { rs ->
                rs.next()
                rs.getInt(1) + 1
            }
        }
    }

    fun delete(id: Int): Unit = database.withLock {
        database.connection
            .prepareStatement("DELETE FROM t_sysparam WHERE id = ?")
            .use { ps ->
                ps.setInt(1, id)
                ps.executeUpdate()
            }
    }
}
