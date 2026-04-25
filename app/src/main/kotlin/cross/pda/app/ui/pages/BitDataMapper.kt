package cross.pda.app.ui.pages

import cross.pda.app.ui.dialogs.BitDataRow as UiBitDataRow
import cross.pda.app.ui.dialogs.RuleData as UiRuleData
import cross.pda.storage.BitDataRow as StorageBitDataRow
import cross.pda.storage.RuleData as StorageRuleData

/**
 * Translation between UI-facing dialog models and storage rows for
 * `t_ruledata` / `t_bitdata`.
 *
 * Phase 2B keeps the mapping intentionally narrow:
 *  - [UiRuleData] omits `paramId`; the active profile id is supplied at
 *    the call site (see [NacPage]).
 *  - [UiBitDataRow]'s `bit` is a label ("Message" / "BitN"), [genrule] is
 *    the human-readable rule label ("Fixed", "Echo", …) and `a` is the
 *    rule's parameter payload (e.g. "00" for FIXED). The `b` field is a
 *    pass-through reserved cell that is currently unused — see Agent 3's
 *    Phase 1 note.
 *
 * The integer code mapping below mirrors
 * `cross.pda.nac.generation.BitDataType` exactly (1=FIXED..9=INCREASE).
 */

internal fun StorageRuleData.toUi(): UiRuleData = UiRuleData(id = id, name = name)

internal fun UiRuleData.toStorage(paramId: Int): StorageRuleData =
    StorageRuleData(paramId = paramId, id = id, name = name)

internal fun StorageBitDataRow.toUi(): UiBitDataRow = UiBitDataRow(
    bit = if (bitNo == 0) "Message" else "Bit$bitNo",
    rule = bitDataLabelOf(genrule),
    a = bitdata,
)

internal fun UiBitDataRow.toStorage(paramId: Int, dataId: Int): StorageBitDataRow {
    val n = parseBitToken(bit)
    return StorageBitDataRow(
        paramId = paramId,
        dataId = dataId,
        bitNo = n,
        genrule = bitDataCodeOf(rule),
        bitdata = a,
    )
}

internal fun parseBitToken(s: String): Int {
    val t = s.trim()
    if (t.isEmpty()) return 0
    if (t.equals("Message", ignoreCase = true)) return 0
    return t.removePrefix("Bit").removePrefix("bit").toIntOrNull() ?: 0
}

internal fun bitDataLabelOf(code: Int): String = when (code) {
    1 -> "Fixed"
    2 -> "Echo"
    3 -> "Track"
    4 -> "Get Time"
    5 -> "Get PAN"
    6 -> "Get Expiry"
    7 -> "Gen MAC"
    8 -> "MTI"
    9 -> "Increase"
    else -> "Fixed"
}

internal fun bitDataCodeOf(label: String): Int = when (label.trim()) {
    "Fixed", "" -> 1
    "Echo" -> 2
    "Track" -> 3
    "Get Time" -> 4
    "Get PAN" -> 5
    "Gen MAC" -> 7
    "MTI" -> 8
    "Increase" -> 9
    "Get Expiry" -> 6
    else -> 1 // TODO Phase 2C: surface unknown labels
}
