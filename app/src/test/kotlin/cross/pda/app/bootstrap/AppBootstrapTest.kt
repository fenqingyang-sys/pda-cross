package cross.pda.app.bootstrap

import cross.pda.app.logs.LogLevel
import cross.pda.storage.Database
import cross.pda.storage.EmvTagDao
import cross.pda.storage.IccLogInfoDao
import cross.pda.storage.IccStatusDao
import cross.pda.storage.IccStatusSeed
import cross.pda.storage.SysParamDao
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveAtLeastSize
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

/**
 * Tests for [AppBootstrap].
 *
 * Uses an in-memory [Database] and a captured-log fake for the logger
 * so tests stay isolated and assert log-level + message content.
 */
class AppBootstrapTest : StringSpec({

    "runIfNeeded on empty DB imports BMI.dmp and seeds EMV tag dictionary" {
        Database.inMemory().use { db ->
            val captured = mutableListOf<Pair<LogLevel, String>>()
            val dmpBytes = readDmpResource()
            val bootstrap = AppBootstrap(
                database = db,
                dmpResource = { ByteArrayInputStream(dmpBytes) },
                log = { lvl, msg -> captured += lvl to msg },
            )

            val result = bootstrap.runIfNeeded()

            result shouldBe BootstrapResult.IMPORTED
            SysParamDao(db).listAll() shouldHaveAtLeastSize 1
            EmvTagDao(db).count() shouldBe 331
            IccLogInfoDao(db).count() shouldBe 35
            // B5: IccStatus EMV SW1SW2 codes seeded on first launch.
            IccStatusDao(db).count() shouldBe IccStatusSeed.DEFAULT_ROWS.size
            captured.any { it.first == LogLevel.INFO } shouldBe true
        }
    }

    "runIfNeeded is idempotent for IccStatus seed (re-run keeps row count stable)" {
        Database.inMemory().use { db ->
            val captured = mutableListOf<Pair<LogLevel, String>>()
            val bootstrap = AppBootstrap(
                database = db,
                dmpResource = { ByteArrayInputStream(readDmpResource()) },
                log = { lvl, msg -> captured += lvl to msg },
            )

            // Run twice — IccStatus rows must NOT duplicate on the second pass.
            bootstrap.runIfNeeded() shouldBe BootstrapResult.IMPORTED
            val firstCount = IccStatusDao(db).count()
            firstCount shouldBe IccStatusSeed.DEFAULT_ROWS.size

            // Second invocation hits the SKIPPED branch (sysparam non-empty)
            // so the seeder does NOT run again — count stays at 25.
            bootstrap.runIfNeeded() shouldBe BootstrapResult.SKIPPED
            IccStatusDao(db).count() shouldBe firstCount
        }
    }

    "runIfNeeded skips DMP import but still seeds dictionaries when t_sysparam already populated" {
        Database.inMemory().use { db ->
            // Pre-populate t_sysparam so the importer should skip.
            SysParamDao(db).upsert(1, "ExistingProfile")
            val emvDao = EmvTagDao(db)
            val iccDao = IccLogInfoDao(db)
            val iccStatusDao = IccStatusDao(db)

            val captured = mutableListOf<Pair<LogLevel, String>>()
            val bootstrap = AppBootstrap(
                database = db,
                dmpResource = { error("DMP should not be read when profiles already exist") },
                log = { lvl, msg -> captured += lvl to msg },
            )

            val result = bootstrap.runIfNeeded()

            result shouldBe BootstrapResult.SKIPPED
            // No new t_sysparam rows beyond what we pre-populated.
            SysParamDao(db).listAll().size shouldBe 1
            // Existing profiles should not block idempotent dictionary repair.
            emvDao.count() shouldBe 331
            iccDao.count() shouldBe 35
            iccStatusDao.count() shouldBe IccStatusSeed.DEFAULT_ROWS.size
            captured.any { it.first == LogLevel.INFO } shouldBe true
        }
    }

    "runIfNeeded returns ERROR and logs error when DMP bytes are invalid" {
        Database.inMemory().use { db ->
            val captured = mutableListOf<Pair<LogLevel, String>>()
            // Bytes that look text-like but reference a non-existent table so
            // the SQL fails at execution time, exercising the failure path
            // through DmpImporter.
            val brokenDmp = """
                01,99,Broken
                INSERT INTO nonexistent_table_xyz VALUES(1, 2, 3);
            """.trimIndent().toByteArray()
            val bootstrap = AppBootstrap(
                database = db,
                dmpResource = { ByteArrayInputStream(brokenDmp) },
                log = { lvl, msg -> captured += lvl to msg },
            )

            val result = bootstrap.runIfNeeded()

            result shouldBe BootstrapResult.ERROR
            // Roll-back: t_sysparam still empty.
            SysParamDao(db).listAll().size shouldBe 0
            // Error log captured.
            captured.any { it.first == LogLevel.ERROR } shouldBe true
        }
    }

    "runIfNeeded returns ERROR when dmpResource provider throws (no crash)" {
        Database.inMemory().use { db ->
            val captured = mutableListOf<Pair<LogLevel, String>>()
            val bootstrap = AppBootstrap(
                database = db,
                dmpResource = { throw IOException("missing resource") },
                log = { lvl, msg -> captured += lvl to msg },
            )

            // Must NOT throw — bootstrap is expected to swallow and report.
            val result = bootstrap.runIfNeeded()

            result shouldBe BootstrapResult.ERROR
            captured.any { it.first == LogLevel.ERROR } shouldBe true
        }
    }

    "runIfNeeded logs INFO with row counts after a successful import" {
        Database.inMemory().use { db ->
            val captured = mutableListOf<Pair<LogLevel, String>>()
            val bootstrap = AppBootstrap(
                database = db,
                dmpResource = { ByteArrayInputStream(readDmpResource()) },
                log = { lvl, msg -> captured += lvl to msg },
            )

            bootstrap.runIfNeeded() shouldBe BootstrapResult.IMPORTED

            val infoMessages = captured.filter { it.first == LogLevel.INFO }.map { it.second }
            infoMessages.size shouldBeGreaterThan 0
            // At least one INFO log mentions the EMV tag count or import.
            infoMessages.joinToString("\n").contains("EMV") shouldBe true
        }
    }

    "runIfNeeded returns ERROR when t_sysparam read fails (closed connection)" {
        // Close the underlying connection BEFORE bootstrap runs so the
        // initial sysparam read throws — exercises the early-failure
        // defensive branch.
        val db = Database.inMemory()
        db.close()
        val captured = mutableListOf<Pair<LogLevel, String>>()
        val bootstrap = AppBootstrap(
            database = db,
            dmpResource = { ByteArrayInputStream(ByteArray(0)) },
            log = { lvl, msg -> captured += lvl to msg },
        )

        val result = bootstrap.runIfNeeded()

        result shouldBe BootstrapResult.ERROR
        captured.any { it.first == LogLevel.ERROR } shouldBe true
        captured.any { it.first == LogLevel.ERROR && it.second.contains("t_sysparam") } shouldBe true
    }

    "defaultDatabasePath resolves under user's Library/Application Support" {
        val path = AppBootstrap.defaultDatabasePath()
        path.toString() shouldContainSubstring "Library/Application Support/pda-cross"
        path.fileName.toString() shouldBe "pda.db"
    }

    "bundledDmpResource opens the bundled BMI.dmp from classpath" {
        // The test resources include BMI.dmp so the bundled resource
        // supplier should yield a non-empty stream of the same bytes.
        val supplier = AppBootstrap.bundledDmpResource(AppBootstrapTest::class.java.classLoader)
        val bytes = supplier().use { it.readBytes() }
        bytes.size shouldBeGreaterThan 0
    }
})

private infix fun String.shouldContainSubstring(needle: String) {
    if (!this.contains(needle)) {
        throw AssertionError("Expected '$this' to contain '$needle'")
    }
}

/**
 * Read the bundled `BMI.dmp` from this module's test classpath. The file
 * is shipped under `app/src/main/resources/` (via Gradle's main resources
 * being on the test runtime classpath) and also via a fallback to the
 * storage module's test resource if the main resource is unavailable.
 */
private fun readDmpResource(): ByteArray {
    val cl = AppBootstrapTest::class.java.classLoader
    val stream: InputStream = cl.getResourceAsStream("BMI.dmp")
        ?: error("BMI.dmp not on test classpath")
    return stream.use { it.readBytes() }
}
