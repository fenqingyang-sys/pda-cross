package cross.pda.app

import cross.pda.app.bootstrap.PdaCliConfig
import cross.pda.app.nac.NacServerController
import cross.pda.storage.AcKeyDao
import cross.pda.storage.AppSettingDao
import cross.pda.storage.ArqcFactorDao
import cross.pda.storage.BitDataDao
import cross.pda.storage.Database
import cross.pda.storage.IccPageParamDao
import cross.pda.storage.Iso8583FieldDao
import cross.pda.storage.NacPageParamDao
import cross.pda.storage.PageParamDao
import cross.pda.storage.PluginDao
import cross.pda.storage.ProxyPageParamDao
import cross.pda.storage.RspRuleDao
import cross.pda.storage.RuleDataDao
import cross.pda.storage.SerMonPageParamDao
import cross.pda.storage.SocketPageParamDao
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
class AppServices(
    val database: Database,
    /**
     * Parsed CLI config from `main(args)`. Defaults to an all-empty
     * config so existing test factories that pass only a [Database] keep
     * working unchanged.
     */
    val cli: PdaCliConfig = PdaCliConfig(),
) : AutoCloseable {

    val sysParamDao: SysParamDao get() = SysParamDao(database)
    val appSettingDao: AppSettingDao get() = AppSettingDao(database)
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
     * Plugin/Arqc, transport) per profile in `t_paramitem` (page=4).
     * Lives at this layer so unit tests can swap the underlying [Database].
     */
    val nacPageParamDao: NacPageParamDao get() = NacPageParamDao(pageParamDao, database)

    /**
     * Persists Proxy page UI state (left listener + right forwarder
     * transport / port / resend) per profile in `t_paramitem` (page=5).
     * Lives at this layer so unit tests can swap the underlying [Database].
     */
    val proxyPageParamDao: ProxyPageParamDao get() = ProxyPageParamDao(pageParamDao, database)

    /**
     * Persists Icc page UI state (CommPort, Slot, EnablePBOC, AutoGetResponse)
     * per profile in `t_paramitem` (page=8). Lives at this layer so unit
     * tests can swap the underlying [Database].
     */
    val iccPageParamDao: IccPageParamDao get() = IccPageParamDao(pageParamDao, database)

    /**
     * Persists SerMon (Serial Monitor) page UI state (AsciiMode, RS232
     * port, opaque SermonOptions flag string) per profile in
     * `t_paramitem` (page=13). Mirrors [nacPageParamDao]'s wiring style
     * so unit tests can swap the underlying [Database].
     */
    val serMonPageParamDao: SerMonPageParamDao get() = SerMonPageParamDao(pageParamDao, database)

    /**
     * Persists Socket page UI state (ServerIP / ServerPort plus the
     * Compose-only protocol / length-prefix / auto-reply selectors) per
     * profile in `t_paramitem` (page=6). The two legacy keys round-trip
     * with PDA `BMI.dmp` byte-for-byte; the rest are pda-cross
     * extensions. Lives at this layer so unit tests can swap the
     * underlying [Database].
     */
    val socketPageParamDao: SocketPageParamDao get() = SocketPageParamDao(pageParamDao, database)

    /**
     * Single shared NAC `Listen` server controller for the UI lifetime.
     * Lazy because not every session opens the Nac tab — keeping the
     * underlying [NacServerController] uninitialised costs nothing and
     * also avoids spinning a CryptoMacProvider until the user clicks
     * Listen.
     */
    val nacServerController: NacServerController by lazy { NacServerController(this) }

    /**
     * Id of the last selected profile, or the first `t_sysparam` row when no
     * saved selection exists yet. If the saved profile was deleted, this
     * self-heals the setting to the fallback (or clears it when no profiles
     * remain).
     */
    fun activeProfileId(): Int? {
        val stored = appSettingDao.activeProfileId()
        if (stored != null && sysParamDao.findById(stored) != null) return stored

        val fallback = sysParamDao.listAll().firstOrNull()?.id
        if (fallback == null) {
            appSettingDao.clearActiveProfileId()
        } else if (stored != fallback) {
            appSettingDao.setActiveProfileId(fallback)
        }
        return fallback
    }

    /** Display name of the active profile, or `null` if none is configured. */
    fun activeProfileName(): String? = activeProfileId()?.let { sysParamDao.findById(it)?.name }

    fun setActiveProfileId(id: Int?) {
        if (id == null) {
            appSettingDao.clearActiveProfileId()
        } else {
            appSettingDao.setActiveProfileId(id)
        }
    }

    override fun close() {
        // Stop the NAC server first so its worker pool releases the
        // SQLite connection before we close it. Idempotent: if the user
        // never opened the Nac tab the lazy delegate returns an idle
        // controller whose stop() is a no-op.
        runCatching { nacServerController.stop() }
        database.close()
    }
}
