package cross.pda.app.ui.pages

import cross.pda.app.ui.dialogs.ResponseRule
import cross.pda.storage.RspRule

/**
 * Translation between the UI-facing [ResponseRule] (string-typed cells) and
 * the storage row [RspRule] (int-typed columns from `t_rsprule`).
 *
 *  - `dataId` round-trips through `ResponseRule.rsp` as a numeric string
 *    (e.g. "31"). Phase 2C will pretty-print using
 *    [cross.pda.storage.RuleDataDao.findName] so users see "DCC Sale OK"
 *    instead of "31".
 *  - `criteria` mapping confirmed against `BMI.dmp` (reports/16 §3.3):
 *    -1=Normal, 0=ExtraBit, 1=Bitmap. Unknown labels fall back to Normal
 *    so blank UI cells round-trip predictably.
 */
internal fun RspRule.toUi(): ResponseRule = ResponseRule(
    msg = msgCode,
    proc = procCode,
    // Legacy PDA renders both `bitNo == -1` (the "no bit" sentinel from
    // BMI.dmp / SBI.dmp) and `bitNo == 0` as a blank cell. Keep both
    // collapsing to "" so imported dumps display identically to the OLD
    // PDA UI (image #20 of the SBI dump).
    bit = if (bitNo <= 0) "" else "Bit$bitNo",
    // OLD PDA hides Offset/Len whenever `length` is unset — see image
    // #20 where amount-match rules show length=0 + blank cells.
    off = if (length <= 0) "" else offset.toString(),
    len = if (length <= 0) "" else length.toString(),
    crit = criteriaCodeToLabel(criteria),
    value = value,
    rsp = if (dataId == 0) "" else dataId.toString(), // TODO Phase 2C: prettify via RuleDataDao.findName
)

internal fun ResponseRule.toStorage(paramId: Int): RspRule = RspRule(
    paramId = paramId,
    msgCode = msg,
    procCode = proc,
    bitNo = parseBitNo(bit),
    offset = off.toIntOrNull() ?: 0,
    length = len.toIntOrNull() ?: 0,
    criteria = criteriaLabelToCode(crit),
    value = value,
    dataId = rsp.toIntOrNull() ?: 0,
)

internal fun pickRuleDataForResponseRule(
    rules: List<ResponseRule>,
    ruleIndex: Int,
    dataId: Int,
): ResponseRule? =
    rules.getOrNull(ruleIndex)?.copy(rsp = dataId.toString())

internal fun parseBitNo(s: String): Int {
    // Empty cell stores the legacy "no bit" sentinel (-1) so
    // matcher behaviour and OLD PDA dmp shape stay aligned.
    val trimmed = s.trim()
    if (trimmed.isEmpty()) return -1
    return trimmed.removePrefix("Bit").removePrefix("bit").toIntOrNull() ?: -1
}

internal fun criteriaLabelToCode(label: String): Int = when (label.trim()) {
    "Normal", "" -> -1
    "Bitmap" -> 1
    "ExtraBit" -> 0
    else -> -1
}

internal fun criteriaCodeToLabel(code: Int): String = when (code) {
    -1 -> "Normal"
    0 -> "ExtraBit"
    1 -> "Bitmap"
    else -> "Normal"
}
