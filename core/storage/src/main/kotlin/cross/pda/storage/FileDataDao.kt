package cross.pda.storage

import java.sql.Connection

/**
 * CRUD wrapper for `t_filedata` — the V11 NAC PEM cert content store.
 *
 * V11 reads via:
 *   `SELECT trim(content) FROM t_filedata WHERE type = ?`
 * (reports/03 §2.1) so [findByType] returns content with surrounding
 * whitespace stripped.
 *
 * Schema columns are `(type INTEGER, blockno INTEGER, content TEXT)`
 * (see [Schema]). The [FileData.name] field exposes `blockno` as an
 * optional text label — `null` defaults to `0` to match the legacy
 * `.dmp` import path which always emits `blockno = 0` for single-row
 * cert payloads.
 *
 * Constructor takes a raw [Connection] (not [Database]) so cert
 * bootstrap code paths that already hold a JDBC connection don't
 * need to wrap.
 */
class FileDataDao(private val conn: Connection) {

    /** Single row by type, or `null` when absent. Content is trimmed (matches V11 SQL). */
    fun findByType(type: Int): FileData? {
        conn.prepareStatement(
            "SELECT type, blockno, trim(content) FROM t_filedata WHERE type = ? LIMIT 1"
        ).use { ps ->
            ps.setInt(1, type)
            ps.executeQuery().use { rs ->
                if (rs.next()) return rowOf(rs)
            }
        }
        return null
    }

    /** All rows in insertion order (matches the legacy PDA "no ORDER BY" reads). */
    fun listAll(): List<FileData> = buildList {
        conn.createStatement().use { stmt ->
            stmt.executeQuery(
                "SELECT type, blockno, trim(content) FROM t_filedata"
            ).use { rs ->
                while (rs.next()) add(rowOf(rs))
            }
        }
    }

    /**
     * Insert a single row. [name] is stored in the legacy `blockno`
     * column — non-numeric strings fall back to `0` so the call still
     * succeeds (matching the schema's relaxed typing). Pass `null`
     * to default to `0` explicitly.
     */
    fun insert(type: Int, name: String?, content: String) {
        val blockno = name?.toIntOrNull() ?: 0
        conn.prepareStatement(
            "INSERT INTO t_filedata (type, blockno, content) VALUES (?, ?, ?)"
        ).use { ps ->
            ps.setInt(1, type)
            ps.setInt(2, blockno)
            ps.setString(3, content)
            ps.executeUpdate()
        }
    }

    /** Delete every row whose `type` matches and return the deleted count. */
    fun deleteByType(type: Int): Int {
        conn.prepareStatement("DELETE FROM t_filedata WHERE type = ?").use { ps ->
            ps.setInt(1, type)
            return ps.executeUpdate()
        }
    }

    /** Total row count. */
    fun count(): Int {
        conn.createStatement().use { stmt ->
            stmt.executeQuery("SELECT COUNT(*) FROM t_filedata").use { rs ->
                rs.next()
                return rs.getInt(1)
            }
        }
    }

    private fun rowOf(rs: java.sql.ResultSet): FileData = FileData(
        type = rs.getInt(1),
        name = rs.getInt(2).toString(),
        // V11 uses SQL `trim(content)` which only strips ASCII spaces.
        // We additionally call Kotlin's `trim()` so PEM bodies that come
        // in with trailing newlines (the typical clipboard-paste case)
        // resolve cleanly. SQL+Kotlin double-trim is idempotent.
        content = (rs.getString(3) ?: "").trim(),
    )
}
