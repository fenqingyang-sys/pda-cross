package cross.pda.nac.rules

import cross.pda.iso8583.Iso8583Message
import cross.pda.storage.RspRule
import cross.pda.storage.RspRuleDao

/**
 * Picks at most one `t_rsprule` row for an incoming ISO 8583 request.
 *
 * The cascade and priority are defined in reports/12 §6.3:
 *
 * 1. Candidates come from [RspRuleDao.listByMsgCode] (so `msgCode` is
 *    pre-filtered).
 * 2. Each rule is gated on procedure code (bit 3 of the request, ASCII) and
 *    on its criteria-specific predicate.
 * 3. Among all passing rules, the winner is chosen by:
 *    - highest criteria priority (`Bitmap > ExtraBit > Normal`), then
 *    - highest specificity (`msg+proc+bit = 3`, `msg+bit = 2`,
 *      `msg+proc = 1`, `msg-only = 0` — reports/12 §6.3 explicitly
 *      ranks bit-data specificity above proc-code specificity), then
 *    - stable DAO order (first-seen wins) as a deterministic tiebreaker.
 *
 * Rules whose `criteria` code is unknown are **ignored** rather than
 * raising, so adding a new criteria class in a future DB schema does not
 * break existing matchers. Genuinely corrupt rules (bad hex, etc.) still
 * raise [MatchException] — silent-ignore there would mask data issues.
 */
class RspRuleMatcher(private val dao: RspRuleDao) {

    fun match(input: MatchInput): MatchResult? {
        val candidates = dao.listByMsgCode(input.paramId, input.request.mti)
        if (candidates.isEmpty()) return null

        var best: Scored? = null
        candidates.forEachIndexed { daoIndex, rule ->
            val criteria = Criteria.of(rule.criteria) ?: return@forEachIndexed
            if (!procCodeMatches(rule, input.request)) return@forEachIndexed
            if (!criteriaMatches(criteria, rule, input.request)) return@forEachIndexed

            val specificity = specificityOf(rule)
            val candidate = Scored(rule, criteria, specificity, daoIndex)
            if (best == null || candidate.beats(best!!)) {
                best = candidate
            }
        }
        return best?.let { MatchResult(it.rule, it.criteria, it.specificity) }
    }

    // ---- procedure-code gate ------------------------------------------------

    /**
     * A rule with blank `procCode` always passes. A rule with a non-blank
     * `procCode` requires the request to carry bit 3 AND its ASCII decode
     * must equal the rule's string. Missing bit 3 or a different value skips
     * the rule.
     */
    private fun procCodeMatches(rule: RspRule, request: Iso8583Message): Boolean {
        if (rule.procCode.isBlank()) return true
        val bit3 = request[3] ?: return false
        val requestProc = String(bit3, Charsets.US_ASCII)
        return requestProc == rule.procCode
    }

    // ---- per-criteria predicates -------------------------------------------

    private fun criteriaMatches(
        criteria: Criteria,
        rule: RspRule,
        request: Iso8583Message,
    ): Boolean = when (criteria) {
        Criteria.NORMAL -> normalMatches(rule, request)
        Criteria.BITMAP -> bitmapMatches(rule, request)
        Criteria.EXTRABIT -> extraBitMatches(rule, request)
    }

    private fun normalMatches(rule: RspRule, request: Iso8583Message): Boolean {
        val bit = request[rule.bitNo] ?: return false
        if (rule.length < 0 || rule.offset < 0) {
            throw MatchException(
                "rule has negative offset/length (${ruleId(rule)}): offset=${rule.offset}, length=${rule.length}"
            )
        }
        val end = rule.offset + rule.length
        if (end > bit.size) return false
        val expected = parseHexToBytes(rule.value)
        if (expected.size != rule.length) {
            throw MatchException(
                "rule.value ('${rule.value}') decodes to ${expected.size} bytes but length=${rule.length} (${ruleId(rule)})"
            )
        }
        for (i in 0 until rule.length) {
            if (bit[rule.offset + i] != expected[i]) return false
        }
        return true
    }

    private fun bitmapMatches(rule: RspRule, request: Iso8583Message): Boolean {
        val mandatory = parseBitmapBits(rule.value)
        return mandatory.all { it in request }
    }

    private fun extraBitMatches(rule: RspRule, request: Iso8583Message): Boolean {
        val hasBit = rule.bitNo in request
        if (rule.value.isEmpty()) {
            // "If no data set, match the empty/nonexistent bit" — reports/12 §6.2
            return !hasBit
        }
        if (!hasBit) return false
        val bit = request.getValue(rule.bitNo)
        if (rule.length < 0 || rule.offset < 0) {
            throw MatchException(
                "rule has negative offset/length (${ruleId(rule)}): offset=${rule.offset}, length=${rule.length}"
            )
        }
        val end = rule.offset + rule.length
        if (end > bit.size) return false
        val expected = parseHexToBytes(rule.value)
        if (expected.size != rule.length) {
            throw MatchException(
                "rule.value ('${rule.value}') decodes to ${expected.size} bytes but length=${rule.length} (${ruleId(rule)})"
            )
        }
        for (i in 0 until rule.length) {
            if (bit[rule.offset + i] != expected[i]) return false
        }
        return true
    }

    // ---- specificity / priority --------------------------------------------

    /**
     * Reports/12 §6.3 defines four cascade levels, ordered with `bitData`
     * more specific than `procCode`. Encoded as a 2-bit score where the
     * bit-data bonus occupies the high bit so higher integer = more
     * specific:
     *
     * | bitData | procCode | score | level |
     * |:--:|:--:|:--:|:--|
     * | 1 | 1 | 3 | msg + proc + bit |
     * | 1 | 0 | 2 | msg + bit |
     * | 0 | 1 | 1 | msg + proc |
     * | 0 | 0 | 0 | msg only |
     */
    private fun specificityOf(rule: RspRule): Int {
        val procBonus = if (rule.procCode.isNotBlank()) 1 else 0
        val bitBonus = if (rule.bitNo != 0 && rule.length > 0) 1 else 0
        return (bitBonus shl 1) or procBonus
    }

    /** Diagnostic tag used in MatchException messages to locate the bad row. */
    private fun ruleId(rule: RspRule): String =
        "paramId=${rule.paramId}, msgCode=${rule.msgCode}, procCode=${rule.procCode}, " +
            "bitNo=${rule.bitNo}, criteria=${rule.criteria}, dataId=${rule.dataId}"

    private data class Scored(
        val rule: RspRule,
        val criteria: Criteria,
        val specificity: Int,
        val daoIndex: Int,
    ) {
        fun beats(other: Scored): Boolean {
            val myPriority = priority(criteria)
            val theirPriority = priority(other.criteria)
            if (myPriority != theirPriority) return myPriority > theirPriority
            if (specificity != other.specificity) return specificity > other.specificity
            // Stable DAO order: earlier index wins (i.e. "beats" returns false).
            return false
        }
    }

    private companion object {
        /** Reports/12 §6.3 step 7: Bitmap > ExtraBit > Normal. */
        fun priority(c: Criteria): Int = when (c) {
            Criteria.BITMAP -> 2
            Criteria.EXTRABIT -> 1
            Criteria.NORMAL -> 0
        }
    }
}

/** Convenience — same semantics as `Map.getValue`, for readability. */
private fun Iso8583Message.getValue(bit: Int): ByteArray =
    this[bit] ?: error("bit $bit absent (caller should have checked)")
