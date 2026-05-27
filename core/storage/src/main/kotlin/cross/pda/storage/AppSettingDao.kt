package cross.pda.storage

/**
 * App-local key/value settings.
 *
 * These rows are intentionally separate from PDA-compatible tables such as
 * `t_paramitem`, so runtime UI choices (for example the currently active
 * profile) do not leak into `.dmp` import/export data.
 */
class AppSettingDao(private val database: Database) {

    fun activeProfileId(): Int? = database.withLock {
        findValue(KEY_ACTIVE_PROFILE_ID)?.toIntOrNull()
    }

    fun setActiveProfileId(id: Int): Unit = database.withLock {
        upsert(KEY_ACTIVE_PROFILE_ID, id.toString())
    }

    fun clearActiveProfileId(): Unit = database.withLock {
        delete(KEY_ACTIVE_PROFILE_ID)
    }

    private fun findValue(name: String): String? {
        database.connection
            .prepareStatement(
                "SELECT value FROM t_appsetting " +
                    "WHERE UPPER(TRIM(name)) = UPPER(TRIM(?)) LIMIT 1"
            )
            .use { ps ->
                ps.setString(1, name)
                ps.executeQuery().use { rs ->
                    if (rs.next()) return (rs.getString(1) ?: "").trim()
                }
            }
        return null
    }

    private fun upsert(name: String, value: String) {
        if (keyExists(name)) {
            database.connection
                .prepareStatement(
                    "UPDATE t_appsetting SET value = ? " +
                        "WHERE UPPER(TRIM(name)) = UPPER(TRIM(?))"
                )
                .use { ps ->
                    ps.setString(1, value)
                    ps.setString(2, name)
                    ps.executeUpdate()
                }
        } else {
            database.connection
                .prepareStatement("INSERT INTO t_appsetting (name, value) VALUES (?, ?)")
                .use { ps ->
                    ps.setString(1, name)
                    ps.setString(2, value)
                    ps.executeUpdate()
                }
        }
    }

    private fun delete(name: String): Boolean {
        database.connection
            .prepareStatement(
                "DELETE FROM t_appsetting WHERE UPPER(TRIM(name)) = UPPER(TRIM(?))"
            )
            .use { ps ->
                ps.setString(1, name)
                return ps.executeUpdate() > 0
            }
    }

    private fun keyExists(name: String): Boolean {
        database.connection
            .prepareStatement(
                "SELECT 1 FROM t_appsetting " +
                    "WHERE UPPER(TRIM(name)) = UPPER(TRIM(?)) LIMIT 1"
            )
            .use { ps ->
                ps.setString(1, name)
                ps.executeQuery().use { rs -> return rs.next() }
            }
    }

    private companion object {
        const val KEY_ACTIVE_PROFILE_ID = "activeProfileId"
    }
}
