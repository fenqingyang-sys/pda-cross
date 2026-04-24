package cross.pda.storage

/**
 * One row of `t_paramitem` — a general key/value parameter scoped by
 * `(page, paramId, name)`.
 *
 * `page` groups parameters by editor feature (e.g. `page = 4` is the NAC
 * page in the original PDA). `value` preserves leading/trailing whitespace
 * as stored; only DAO read helpers trim to match the EXE `SELECT trim(value)`
 * convention.
 */
data class PageParam(val page: Int, val paramId: Int, val name: String, val value: String)
