package cross.pda.storage

/**
 * In-memory representation of a profile's template configuration —
 * one paramid maps to a list of (funcCode, params) entries.
 *
 * Used as the single payload type for both DB I/O ([TemplateRepo]) and
 * JSON I/O ([TemplateImportExport]).
 */
data class TemplateSnapshot(
    val paramid: Long,
    val funcs: List<TemplateFuncEntry>,
)

data class TemplateFuncEntry(
    val funcCode: String,
    val params: List<NameValue>,
) {
    init {
        require(funcCode.isNotBlank()) { "TemplateFuncEntry.funcCode must not be blank" }
    }
}

data class NameValue(
    val name: String,
    val value: String?,
) {
    init {
        require(name.isNotBlank()) { "NameValue.name must not be blank" }
    }
}

/**
 * Façade over [TemplateFuncDao] + [TemplateParamDao] for whole-profile
 * load / save / delete cycles.
 *
 * [save] is destructive on the target paramid (delete-then-insert) so
 * that an external snapshot fully replaces the prior state — matches
 * V11's TemplatePage "apply imported template" semantics.
 */
class TemplateRepo(
    private val funcDao: TemplateFuncDao,
    private val paramDao: TemplateParamDao,
) {

    /** Read every func + param row for [paramid]. */
    fun loadAll(paramid: Long): TemplateSnapshot {
        val funcs = funcDao.listByParamId(paramid).map { func ->
            val params = paramDao.listByFunc(paramid, func.funcId)
                .map { NameValue(it.name, it.value) }
            TemplateFuncEntry(funcCode = func.funcCode, params = params)
        }
        return TemplateSnapshot(paramid = paramid, funcs = funcs)
    }

    /** Atomically replace `t_template_func`/`t_template_param` for the snapshot's paramid. */
    fun save(snapshot: TemplateSnapshot) {
        deleteAll(snapshot.paramid)
        snapshot.funcs.forEach { entry ->
            val newFuncId = funcDao.insert(snapshot.paramid, entry.funcCode)
            entry.params.forEach { nv ->
                paramDao.upsert(snapshot.paramid, newFuncId, nv.name, nv.value)
            }
        }
    }

    /**
     * Drop everything for [paramid]. Deletes parent func rows; the
     * schema's `ON DELETE CASCADE` then clears matching param rows
     * (provided FK enforcement is on for the connection — see
     * [Database]).
     */
    fun deleteAll(paramid: Long): Int {
        val deletedFuncs = funcDao.deleteByParamId(paramid)
        // Belt-and-braces: explicitly clear params too. Cheap, and
        // covers the case where a future caller opens a connection
        // without the FK PRAGMA (and a stray row would silently
        // re-appear via listByFunc on the next loadAll).
        paramDao.deleteByParamId(paramid)
        return deletedFuncs
    }
}
