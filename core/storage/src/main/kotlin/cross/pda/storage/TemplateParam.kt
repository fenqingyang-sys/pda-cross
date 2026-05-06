package cross.pda.storage

/**
 * One row of `t_template_param`.
 *
 *   t_template_param(
 *     paramid INTEGER NOT NULL,
 *     func_id INTEGER NOT NULL,
 *     name    TEXT    NOT NULL,
 *     value   TEXT,
 *     PRIMARY KEY (paramid, func_id, name),
 *     FOREIGN KEY (func_id) REFERENCES t_template_func(func_id) ON DELETE CASCADE
 *   )
 *
 * `value` is intentionally nullable — the V11 schema allows NULL and
 * some template entries (e.g. boolean flags absent in the source) come
 * through as `value=NULL` rather than `value=""`.
 */
data class TemplateParam(
    val paramid: Long,
    val funcId: Long,
    val name: String,
    val value: String?,
) {
    init {
        require(name.isNotBlank()) { "TemplateParam.name must not be blank" }
    }
}
