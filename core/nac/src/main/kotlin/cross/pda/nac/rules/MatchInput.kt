package cross.pda.nac.rules

import cross.pda.iso8583.Iso8583Message

/**
 * Input to [RspRuleMatcher.match]: a parsed incoming request plus the
 * profile (`paramId`) whose `t_rsprule` rows should be considered.
 */
data class MatchInput(
    val request: Iso8583Message,
    val paramId: Int,
)
