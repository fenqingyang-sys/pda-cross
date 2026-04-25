package cross.pda.app.ui.pages

import cross.pda.app.ui.dialogs.ResponseRule
import cross.pda.storage.RspRule

/**
 * Translation between the UI-facing [ResponseRule] (string-typed cells) and
 * the storage row [RspRule] (int-typed columns from `t_rsprule`).
 *
 * Phase 2A keeps the mapping intentionally lossy:
 *  - `dataId` round-trips through `ResponseRule.rsp` as a numeric string
 *    (e.g. "31"). Phase 2C will pretty-print using
 *    [cross.pda.storage.RuleDataDao.findName] so users see "DCC Sale OK"
 *    instead of "31".
 *  - `criteria` codes use a placeholder mapping `0=Normal / 1=Bitmap /
 *    2=ExtraBit`. The real codes need cross-checking against BMI.dmp
 *    imports — see `reports/16 §3.3` (criteria=-1 for default,
 *    criteria=0 for ExtraBit). Phase 2C should reconcile with the
 *    legacy importer.
 */
internal fun RspRule.toUi(): ResponseRule = ResponseRule(
    msg = msgCode,
    proc = procCode,
    bit = if (bitNo == 0) "" else "Bit$bitNo",
    off = if (offset == 0 && length == 0) "" else offset.toString(),
    len = if (length == 0 && offset == 0) "" else length.toString(),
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

internal fun parseBitNo(s: String): Int {
    val trimmed = s.trim()
    if (trimmed.isEmpty()) return 0
    return trimmed.removePrefix("Bit").removePrefix("bit").toIntOrNull() ?: 0
}

internal fun criteriaLabelToCode(label: String): Int = when (label.trim()) {
    "Normal", "" -> 0
    "Bitmap" -> 1
    "ExtraBit" -> 2
    else -> 0 // TODO Phase 2C: surface unknown labels
}

internal fun criteriaCodeToLabel(code: Int): String = when (code) {
    0 -> "Normal"
    1 -> "Bitmap"
    2 -> "ExtraBit"
    else -> "Normal"
}
