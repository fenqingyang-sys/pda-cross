package cross.pda.nac.rules

import cross.pda.storage.RspRule

/**
 * Outcome of a successful rule match.
 *
 * @property rule the winning `t_rsprule` row — caller uses [RspRule.dataId] to
 *   look up the response dataset in `t_ruledata` / `t_bitdata`.
 * @property criteria the interpreted kind of match (see [Criteria]).
 * @property specificity higher = more specific. 0..3, corresponding to the
 *   four cascade levels in reports/12 §6.3 (msg only = 0, msg+bit = 1,
 *   msg+proc = 2, msg+proc+bit = 3). Exposed for tests and diagnostics.
 */
data class MatchResult(
    val rule: RspRule,
    val criteria: Criteria,
    val specificity: Int,
)
