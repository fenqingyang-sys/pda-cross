package cross.pda.storage

/**
 * One row of `t_template_func`.
 *
 *   t_template_func(func_id INTEGER PK AUTOINCREMENT, paramid INTEGER NOT NULL, func_code TEXT NOT NULL)
 *
 * `funcId` is assigned by SQLite on insert; callers pass `paramid` and
 * `funcCode` to [TemplateFuncDao.insert] and receive the generated id back.
 *
 * `paramid` ties a func entry to a profile (`t_sysparam.id`); `funcCode` is
 * the V11-defined feature key (e.g. `"PROXY_LEFT_PORT"`, `"ARQC"`).
 */
data class TemplateFunc(
    val funcId: Long,
    val paramid: Long,
    val funcCode: String,
) {
    init {
        require(funcCode.isNotBlank()) { "TemplateFunc.funcCode must not be blank" }
    }
}
