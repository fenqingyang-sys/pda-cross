package cross.pda.app

import cross.pda.app.nac.NacServerController
import cross.pda.storage.AcKeyDao
import cross.pda.storage.ArqcFactorDao
import cross.pda.storage.BitDataDao
import cross.pda.storage.Database
import cross.pda.storage.Iso8583FieldDao
import cross.pda.storage.NacPageParamDao
import cross.pda.storage.PageParamDao
import cross.pda.storage.PluginDao
import cross.pda.storage.RspRuleDao
import cross.pda.storage.RuleDataDao
import cross.pda.storage.SysParamDao

/**
 * Long-lived app dependencies (DB-backed DAOs, active profile).
 *
 * Created once in [main] after [cross.pda.app.bootstrap.AppBootstrap]
 * has run, and held open for the entire UI lifetime. [close] releases
 * the underlying SQLite connection on application exit.
 *
 * Pages take this object directly (no global singleton) so unit tests
 * and previews can supply an in-memory [Database] without touching
 * `~/Library/Application Support/pda-cross/pda.db`.
 */
class AppServices(val database: Database) : AutoCloseable {

    val sysParamDao: SysParamDao get() = SysParamDao(database)
    val iso8583FieldDao: Iso8583FieldDao get() = Iso8583FieldDao(database)
    val rspRuleDao: RspRuleDao get() = RspRuleDao(database)
    val ruleDataDao: RuleDataDao get() = RuleDataDao(database)
    val bitDataDao: BitDataDao get() = BitDataDao(database)
    val acKeyDao: AcKeyDao get() = AcKeyDao(database)
    val arqcFactorDao: ArqcFactorDao get() = ArqcFactorDao(database)
    val pageParamDao: PageParamDao get() = PageParamDao(database)
    val pluginDao: PluginDao get() = PluginDao(database)
    /**
     * Persists Nac page UI state (Recv length mode, header, delay/idle,
     * SaveLog/Plugin/Arqc) per profile in `t_paramitem` (page=4).
     * Lives at this layer so unit tests can swap the underlying [Database].
     */
    val nacPageParamDao: NacPageParamDao get() = NacPageParamDao(pageParamDao, database)

    /**
     * Single shared NAC `Listen` server controller for the UI lifetime.
     * Lazy because not every session opens the Nac tab — keeping the
     * underlying [NacServerController] uninitialised costs nothing and
     * also avoids spinning a CryptoMacProvider until the user clicks
     * Listen.
     */
    val nacServerController: NacServerController by lazy { NacServerController(this) }

    /**
     * Id of the first row in `t_sysparam` (BMI after first-launch
     * bootstrap), or `null` if the registry is empty — e.g. when the
     * bundled BMI.dmp import failed and the user has not imported a
     * profile manually yet.
     */
    fun activeProfileId(): Int? = sysParamDao.listAll().firstOrNull()?.id

    /** Display name of the active profile, or `null` if none is configured. */
    fun activeProfileName(): String? = sysParamDao.listAll().firstOrNull()?.name

    override fun close() {
        // Stop the NAC server first so its worker pool releases the
        // SQLite connection before we close it. Idempotent: if the user
        // never opened the Nac tab the lazy delegate returns an idle
        // controller whose stop() is a no-op.
        runCatching { nacServerController.stop() }
        database.close()
    }
}
