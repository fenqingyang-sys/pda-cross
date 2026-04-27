package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import java.nio.file.Files

class DatabaseTest : StringSpec({

    "inMemory creates all PDA and app-local tables" {
        Database.inMemory().use { db ->
            val expected = listOf(
                "t_sysparam", "t_paramitem", "t_iso8583", "t_ruledata",
                "t_bitdata", "t_rsprule", "t_arqc_factor", "t_filedata",
                "t_appsetting",
            )
            val actual = mutableListOf<String>()
            db.connection.createStatement().use { stmt ->
                stmt.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { rs ->
                    while (rs.next()) actual += rs.getString(1)
                }
            }
            actual shouldContainAll expected
        }
    }

    "open(path) persists inserts across reopens" {
        val tempFile = Files.createTempFile("pda-storage-test", ".db")
        try {
            Database.open(tempFile).use { db ->
                db.connection.createStatement().use { stmt ->
                    stmt.executeUpdate("INSERT INTO t_sysparam (id, name) VALUES (7, 'Probe')")
                }
            }
            Database.open(tempFile).use { db ->
                db.connection.createStatement().use { stmt ->
                    stmt.executeQuery("SELECT name FROM t_sysparam WHERE id = 7").use { rs ->
                        rs.next() shouldBe true
                        rs.getString(1) shouldBe "Probe"
                    }
                }
            }
        } finally {
            Files.deleteIfExists(tempFile)
        }
    }

    "open(path) is idempotent — bootstrap preserves existing data" {
        val tempFile = Files.createTempFile("pda-storage-test", ".db")
        try {
            Database.open(tempFile).use {
                it.connection.createStatement().executeUpdate(
                    "INSERT INTO t_sysparam (id, name) VALUES (42, 'BMI')"
                )
            }
            Database.open(tempFile).use {
                it.connection.createStatement()
                    .executeQuery("SELECT COUNT(*) FROM t_sysparam WHERE id = 42")
                    .use { rs ->
                        rs.next() shouldBe true
                        rs.getInt(1) shouldBe 1
                    }
            }
        } finally {
            Files.deleteIfExists(tempFile)
        }
    }

    "withTransaction commits on normal return" {
        Database.inMemory().use { db ->
            db.withTransaction {
                db.connection.createStatement().use { stmt ->
                    stmt.executeUpdate("INSERT INTO t_sysparam (id, name) VALUES (1, 'A')")
                }
            }
            db.connection.createStatement().use { stmt ->
                stmt.executeQuery("SELECT name FROM t_sysparam WHERE id = 1").use { rs ->
                    rs.next() shouldBe true
                    rs.getString(1) shouldBe "A"
                }
            }
        }
    }

    "withTransaction rolls back on throw" {
        Database.inMemory().use { db ->
            try {
                db.withTransaction {
                    db.connection.createStatement().use { stmt ->
                        stmt.executeUpdate("INSERT INTO t_sysparam (id, name) VALUES (1, 'A')")
                    }
                    throw RuntimeException("rollback please")
                }
            } catch (_: RuntimeException) {
                // expected
            }
            db.connection.createStatement().use { stmt ->
                stmt.executeQuery("SELECT COUNT(*) FROM t_sysparam").use { rs ->
                    rs.next() shouldBe true
                    rs.getInt(1) shouldBe 0
                }
            }
        }
    }

    "withTransaction restores the original autoCommit flag after commit" {
        Database.inMemory().use { db ->
            val original = db.connection.autoCommit
            db.withTransaction {
                db.connection.autoCommit shouldBe false
            }
            db.connection.autoCommit shouldBe original
        }
    }

    "withTransaction restores autoCommit after rollback path too" {
        Database.inMemory().use { db ->
            val original = db.connection.autoCommit
            try {
                db.withTransaction<Unit> { throw RuntimeException("nope") }
            } catch (_: RuntimeException) {
                // expected
            }
            db.connection.autoCommit shouldBe original
        }
    }

    "withTransaction rethrows the original exception after rollback" {
        Database.inMemory().use { db ->
            val original = RuntimeException("original")
            val caught = try {
                db.withTransaction<Unit> { throw original }
                null
            } catch (t: Throwable) { t }
            caught shouldBe original
        }
    }

    "withTransaction rejects nesting (autoCommit already false)" {
        Database.inMemory().use { db ->
            db.connection.autoCommit = false
            try {
                val result = runCatching {
                    db.withTransaction<Unit> { /* never reached */ }
                }
                result.isFailure shouldBe true
                (result.exceptionOrNull() is IllegalArgumentException) shouldBe true
            } finally {
                db.connection.autoCommit = true
            }
        }
    }
})
