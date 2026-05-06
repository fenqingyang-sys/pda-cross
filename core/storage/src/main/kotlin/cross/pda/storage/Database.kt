package cross.pda.storage

import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager

/**
 * Thin wrapper around a JDBC [Connection] to a SQLite database.
 *
 * [open] and [inMemory] bootstrap the schema on creation; reopening
 * an existing on-disk database is non-destructive because every DDL
 * uses `CREATE TABLE IF NOT EXISTS`.
 *
 * [withTransaction] brackets a block in a BEGIN / COMMIT / ROLLBACK
 * envelope matching original PDA `.dmp` import semantics (reports/09).
 * Nesting is not supported; the original `autoCommit` flag is restored
 * on exit so that a caller can keep the default (`true`) behaviour
 * outside the block.
 *
 * Instances are not thread-safe. Close to release the connection.
 */
class Database internal constructor(val connection: Connection) : AutoCloseable {

    /**
     * Runs [block] inside a single JDBC transaction. Commits on normal
     * return; rolls back if [block] throws and rethrows the original
     * throwable. The original `autoCommit` flag is restored on exit.
     *
     * Nesting is rejected: calling this method while another
     * transaction is already open on the same connection would let the
     * inner commit silently finalize the outer transaction's writes.
     * Callers that need composition should pass the in-progress
     * transaction down explicitly rather than re-entering.
     */
    fun <T> withTransaction(block: () -> T): T {
        require(connection.autoCommit) {
            "withTransaction does not support nesting; autoCommit was already false"
        }
        connection.autoCommit = false
        try {
            val result = block()
            connection.commit()
            return result
        } catch (t: Throwable) {
            // Swallow a secondary rollback failure so the caller sees the
            // original throwable — that's almost always the more useful one.
            try { connection.rollback() } catch (_: Throwable) { /* ignore */ }
            throw t
        } finally {
            connection.autoCommit = true
        }
    }

    override fun close() {
        connection.close()
    }

    companion object {
        /** Open (or create) a SQLite DB at [path]. Schema is bootstrapped on first open. */
        fun open(path: Path): Database {
            val url = "jdbc:sqlite:${path.toAbsolutePath()}"
            val conn = DriverManager.getConnection(url)
            enableForeignKeys(conn)
            Schema.bootstrap(conn)
            return Database(conn)
        }

        /** Open a fresh in-memory SQLite DB. Useful for tests. */
        fun inMemory(): Database {
            val conn = DriverManager.getConnection("jdbc:sqlite::memory:")
            enableForeignKeys(conn)
            Schema.bootstrap(conn)
            return Database(conn)
        }

        /**
         * SQLite ships with `foreign_keys` OFF by default and requires
         * the `PRAGMA foreign_keys = ON` per connection (the setting is
         * not persisted in the file). The V11 template tables declare
         * `FOREIGN KEY (func_id) REFERENCES t_template_func ON DELETE
         * CASCADE`; without this PRAGMA, deleting a `t_template_func`
         * row would orphan its `t_template_param` rows. PRAGMA must run
         * before [Schema.bootstrap] so the bootstrap-side DDL still
         * sees an unenforced FK during the IF NOT EXISTS check.
         */
        private fun enableForeignKeys(conn: java.sql.Connection) {
            conn.createStatement().use { it.execute("PRAGMA foreign_keys = ON") }
        }
    }
}
