package cross.pda.storage

/**
 * One row of `t_ruledata` — metadata for a response dataset referenced by
 * `t_bitdata.dataid` and `t_rsprule.dataid`.
 */
data class RuleData(val paramId: Int, val id: Int, val name: String)
