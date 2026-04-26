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
 * Rule labels mirror the original Windows PDA's "Bit Data Setting"
 * dropdown verbatim — Fixed / Echo / Increase / Random / Get Time /
 * Get Pan / Get Expiry / Gen Mac. The integer code mapping below still
 * reflects the codes observed in BMI.dmp and is being tracked for a
 * follow-up swap in `cross.pda.nac.generation.BitDataType`.
 */

/**
 * Ordered list of rule labels shown in the Bit Data Setting Rule
 * dropdown. Order matches the original Windows PDA combo (reports/12
 * / `BitData Setting` screenshot).
 */
val BIT_DATA_RULE_LABELS: List<String> = listOf(
    "Fixed",
    "Echo",
    "Increase",
    "Random",
    "Get Time",
    "Get Pan",
    "Get Expiry",
    "Gen Mac",
)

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

/**
 * Resolve `t_bitdata.genrule` integer code → display label.
 *
 * Codes 1..8 are PDA's canonical slots (see
 * `cross.pda.nac.generation.BitDataType` and `PDA_V10_outputs/reports/18`).
 * Unknown / out-of-range codes default to "Fixed" so the dropdown stays
 * anchored on a valid selection.
 */
internal fun bitDataLabelOf(code: Int): String = when (code) {
    1 -> "Fixed"
    2 -> "Echo"
    3 -> "Random"
    4 -> "Get Time"
    5 -> "Get Pan"
    6 -> "Get Expiry"
    7 -> "Gen Mac"
    8 -> "Increase"
    else -> "Fixed"
}

/**
 * Resolve display label → `t_bitdata.genrule` integer code.
 * Empty / unknown labels collapse to FIXED (1), matching how PDA
 * treats a freshly-added row with no rule selected.
 */
internal fun bitDataCodeOf(label: String): Int = when (label.trim()) {
    "Fixed", "" -> 1
    "Echo" -> 2
    "Random" -> 3
    "Get Time" -> 4
    "Get Pan" -> 5
    "Get Expiry" -> 6
    "Gen Mac" -> 7
    "Increase" -> 8
    else -> 1
}
