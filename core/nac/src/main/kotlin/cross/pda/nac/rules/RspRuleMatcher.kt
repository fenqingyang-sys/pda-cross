package cross.pda.nac.rules

import cross.pda.iso8583.Iso8583Message
import cross.pda.nac.log.NacDiag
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
        NacDiag.log(
            "Matcher",
            "paramId=${input.paramId} mti=${input.request.mti} candidates=${candidates.size}",
        )
        if (candidates.isEmpty()) return null

        var best: Scored? = null
        candidates.forEachIndexed { daoIndex, rule ->
            val tag = "rule#$daoIndex(proc='${rule.procCode}',bit=${rule.bitNo}," +
                "crit=${rule.criteria},off=${rule.offset},len=${rule.length}," +
                "val='${rule.value}',data=${rule.dataId})"
            val criteria = Criteria.of(rule.criteria)
            if (criteria == null) {
                NacDiag.log("Matcher", "$tag SKIP unknown-criteria")
                return@forEachIndexed
            }
            if (!procCodeMatches(rule, input.request)) {
                NacDiag.log("Matcher", "$tag SKIP procCode-gate")
                return@forEachIndexed
            }
            if (!criteriaMatches(criteria, rule, input.request)) {
                NacDiag.log("Matcher", "$tag SKIP criteria-gate")
                return@forEachIndexed
            }

            val specificity = specificityOf(rule)
            val candidate = Scored(rule, criteria, specificity, daoIndex)
            NacDiag.log("Matcher", "$tag PASS specificity=$specificity")
            if (best == null || candidate.beats(best!!)) {
                best = candidate
            }
        }
        val winner = best?.let { MatchResult(it.rule, it.criteria, it.specificity) }
        NacDiag.log(
            "Matcher",
            "winner=" + (winner?.let { "dataId=${it.rule.dataId} spec=${it.specificity}" } ?: "<none>"),
        )
        return winner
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

    /**
     * Compare the bit content against [rule.value] as raw ASCII bytes.
     *
     * Legacy PDA semantics (BMI.dmp / SBI.dmp):
     *  - `bitNo < 0` is the sentinel for "no bit comparison" — the rule
     *    is a msg(+proc) fallback. Only meaningful when [rule.value] is
     *    empty; non-empty value with no bit makes the rule a no-match.
     *  - `length == 0` with non-empty value means "auto-derive length
     *    from the value" — the legacy UI shows blank Offset/Len cells
     *    in this case (see image #20 of the SBI dump).
     *  - `value` is treated as raw ASCII bytes, not hex. Iso8583Unpacker
     *    decodes BCD-N fields back to ASCII digits before the matcher
     *    runs, and the .dmp files store text-style values like 'TTDCC'
     *    or '000000030000' that are not valid hex.
     */
    private fun normalMatches(rule: RspRule, request: Iso8583Message): Boolean {
        if (rule.bitNo < 0) {
            // Pure msg(+proc) rule — bit lookup is intentionally skipped.
            // A non-empty value here is a config bug; treat as no-match.
            return rule.value.isEmpty()
        }
        val bit = request[rule.bitNo] ?: return false
        if (rule.offset < 0) {
            throw MatchException(
                "rule has negative offset (${ruleId(rule)}): offset=${rule.offset}"
            )
        }
        return matchAsciiBytes(rule, bit)
    }

    private fun bitmapMatches(rule: RspRule, request: Iso8583Message): Boolean {
        val mandatory = parseBitmapBits(rule.value)
        return mandatory.all { it in request }
    }

    private fun extraBitMatches(rule: RspRule, request: Iso8583Message): Boolean {
        if (rule.bitNo < 0) {
            // ExtraBit always checks a specific extra bit (reports/12 §6.3
            // step 6 "always check the extra bit"); a missing bit number
            // makes the rule meaningless rather than a wildcard.
            return false
        }
        val hasBit = rule.bitNo in request
        if (rule.value.isEmpty()) {
            // "If no data set, match the empty/nonexistent bit" — reports/12 §6.2
            return !hasBit
        }
        if (!hasBit) return false
        val bit = request.getValue(rule.bitNo)
        if (rule.offset < 0) {
            throw MatchException(
                "rule has negative offset (${ruleId(rule)}): offset=${rule.offset}"
            )
        }
        return matchAsciiBytes(rule, bit)
    }

    /**
     * Byte-compare [rule.value] (as ASCII) against the slice
     * `bit[offset .. offset + len)`. `len` is `rule.length` when positive
     * and otherwise auto-derived from the value's byte length. Returns
     * `false` (rather than throwing) when the slice would overrun the bit
     * — a length/value mismatch is a routing miss, not a config bug worth
     * tearing down the connection over.
     */
    private fun matchAsciiBytes(rule: RspRule, bit: ByteArray): Boolean {
        val expected = rule.value.toByteArray(Charsets.US_ASCII)
        val effectiveLen = if (rule.length > 0) rule.length else expected.size
        if (effectiveLen == 0) return true
        if (effectiveLen > expected.size) return false
        if (rule.offset + effectiveLen > bit.size) return false
        for (i in 0 until effectiveLen) {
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
        // Legacy PDA: bitNo>0 plus either explicit length or a non-empty
        // value means the rule has bit-data specificity. bitNo==0 / -1
        // are "no bit" sentinels and contribute no bonus.
        val bitBonus =
            if (rule.bitNo > 0 && (rule.length > 0 || rule.value.isNotEmpty())) 1 else 0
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
