package cross.pda.app.bootstrap

import cross.pda.app.logs.LogLevel
import cross.pda.storage.Database
import cross.pda.storage.DmpImporter
import cross.pda.storage.EmvTagDao
import cross.pda.storage.EmvTagSeed
import cross.pda.storage.IccLogInfoDao
import cross.pda.storage.IccLogInfoSeed
import cross.pda.storage.IccStatusDao
import cross.pda.storage.IccStatusSeed
import cross.pda.storage.SysParamDao
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Outcome of [AppBootstrap.runIfNeeded].
 *
 * - [IMPORTED]: First-launch path — `t_sysparam` was empty, the bundled
 *   BMI.dmp was imported, and the EMV tag dictionary was seeded.
 * - [SKIPPED]: `t_sysparam` already had rows; auto-import was skipped.
 * - [ERROR]: Something failed mid-bootstrap. Database state is rolled
 *   back per the underlying [DmpImporter] transaction. The application
 *   may continue to launch — bootstrap NEVER throws.
 */
enum class BootstrapResult { IMPORTED, SKIPPED, ERROR }

/**
 * First-launch initializer.
 *
 * On a freshly-created database (no rows in `t_sysparam`) this runs:
 *  1. Import the bundled `BMI.dmp` resource via [DmpImporter] — populates
 *     `t_iso8583`, `t_paramitem`, `t_bitdata`, `t_rsprule`, `t_ruledata`,
 *     `t_arqc_factor`, and the seed `t_sysparam` profile row.
 *  2. Seed `t_emvtlv` with the EMV tag dictionary via [EmvTagSeed.seedIfEmpty].
 *  3. Seed `t_iccloginfo` with the ICC log classifier rules via
 *     [IccLogInfoSeed.seedIfEmpty].
 *
 * If `t_sysparam` already has rows the call is a no-op ([SKIPPED]).
 *
 * Failures (DMP read errors, malformed bytes, SQL errors) are caught,
 * logged at [LogLevel.ERROR], and reported as [BootstrapResult.ERROR].
 * The application is expected to continue starting — bootstrap is best
 * effort and must never crash the UI.
 *
 * Threading: invoked from `main` before the Compose application starts.
 * Not thread-safe; callers must not invoke concurrently on the same
 * [Database] instance.
 *
 * @param database open SQLite [Database] (e.g. [Database.open] on the
 *     user data path, or [Database.inMemory] in tests).
 * @param dmpResource a fresh [InputStream] over the `BMI.dmp` bytes.
 *     Invoked only when the import path is taken; the supplier shape
 *     also lets tests inject malformed bytes or simulate I/O errors.
 * @param log structured logger sink, typically wired to the in-app
 *     [cross.pda.app.logs.LogBuffer] via `(level, message) -> Unit`.
 */
class AppBootstrap(
    private val database: Database,
    private val dmpResource: () -> InputStream,
    private val log: (LogLevel, String) -> Unit,
) {

    /**
     * Run the auto-import if the database is empty. Never throws —
     * any failure is logged and surfaced via the return value.
     */
    fun runIfNeeded(): BootstrapResult {
        val sysParamDao = SysParamDao(database)
        val existingProfiles = try {
            sysParamDao.listAll().size
        } catch (t: Throwable) {
            log(LogLevel.ERROR, "Bootstrap: failed to read t_sysparam: ${t.message}")
            return BootstrapResult.ERROR
        }

        if (existingProfiles > 0) {
            log(
                LogLevel.INFO,
                "Bootstrap: t_sysparam has $existingProfiles row(s); skipping auto-import.",
            )
            return seedDictionaries(BootstrapResult.SKIPPED)
        }

        log(LogLevel.INFO, "Bootstrap: empty database detected; importing bundled BMI.dmp.")

        val dmpContent = try {
            dmpResource().use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (t: Throwable) {
            log(LogLevel.ERROR, "Bootstrap: failed to read BMI.dmp resource: ${t.message}")
            return BootstrapResult.ERROR
        }

        val report = try {
            DmpImporter(database).import(dmpContent)
        } catch (t: Throwable) {
            log(LogLevel.ERROR, "Bootstrap: DMP import threw: ${t.message}")
            return BootstrapResult.ERROR
        }

        if (!report.success) {
            log(
                LogLevel.ERROR,
                "Bootstrap: DMP import failed at line ${report.failedLine}: ${report.errorMessage}",
            )
            return BootstrapResult.ERROR
        }

        log(
            LogLevel.INFO,
            "Bootstrap: imported ${report.executedCount} statements " +
                "(profile=${report.profileName} id=${report.profileId}).",
        )

        return seedDictionaries(BootstrapResult.IMPORTED)
    }

    private fun seedDictionaries(successResult: BootstrapResult): BootstrapResult {
        val seeded = try {
            EmvTagSeed.seedIfEmpty(EmvTagDao(database))
        } catch (t: Throwable) {
            log(LogLevel.ERROR, "Bootstrap: EMV tag seed failed: ${t.message}")
            return BootstrapResult.ERROR
        }

        log(LogLevel.INFO, "Bootstrap: seeded $seeded EMV tag rows into t_emvtlv.")

        val iccLogSeeded = try {
            IccLogInfoSeed.seedIfEmpty(IccLogInfoDao(database))
        } catch (t: Throwable) {
            log(LogLevel.ERROR, "Bootstrap: ICC log info seed failed: ${t.message}")
            return BootstrapResult.ERROR
        }

        log(LogLevel.INFO, "Bootstrap: seeded $iccLogSeeded ICC log rows into t_iccloginfo.")

        // B5: IccStatus seed — EMV SW1SW2 dictionary (25 rows, idempotent).
        // Uses [IccStatusSeed.seedIfEmpty]'s built-in count() guard so a
        // re-run on a populated table is a no-op.
        val iccStatusSeeded = try {
            IccStatusSeed.seedIfEmpty(IccStatusDao(database))
        } catch (t: Throwable) {
            log(LogLevel.ERROR, "Bootstrap: ICC status seed failed: ${t.message}")
            return BootstrapResult.ERROR
        }

        log(LogLevel.INFO, "Bootstrap: seeded $iccStatusSeeded ICC status rows into t_iccstatus.")
        return successResult
    }

    companion object {
        /**
         * Default user data directory on macOS:
         * `~/Library/Application Support/pda-cross/`.
         *
         * macOS-only project — no Windows/Linux fallback. The directory
         * is created on first call.
         */
        fun defaultUserDataDir(): Path {
            val home = System.getProperty("user.home")
                ?: error("user.home system property is not set")
            val dir = Paths.get(home, "Library", "Application Support", "pda-cross")
            Files.createDirectories(dir)
            return dir
        }

        /** Default on-disk database path under [defaultUserDataDir]. */
        fun defaultDatabasePath(): Path = defaultUserDataDir().resolve("pda.db")

        /** Classpath path of the bundled BMI.dmp resource. */
        const val BMI_DMP_RESOURCE: String = "BMI.dmp"

        /**
         * Convenience supplier opening the bundled `BMI.dmp` from the
         * given [classLoader]. Fails fast with a clear error if the
         * binary was not bundled into the jar.
         */
        fun bundledDmpResource(
            classLoader: ClassLoader = AppBootstrap::class.java.classLoader,
        ): () -> InputStream = {
            classLoader.getResourceAsStream(BMI_DMP_RESOURCE)
                ?: error("Bundled resource not found on classpath: $BMI_DMP_RESOURCE")
        }
    }
}
