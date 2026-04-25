package cross.pda.app

import cross.pda.storage.BitDataDao
import cross.pda.storage.Database
import cross.pda.storage.Iso8583FieldDao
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
        database.close()
    }
}
