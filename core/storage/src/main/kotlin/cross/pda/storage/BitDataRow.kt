package cross.pda.storage

/**
 * One row of `t_bitdata` — a bit-value generation rule belonging to the
 * dataset identified by `(paramId, dataId)`.
 *
 * `bitNo` can legally be negative (original PDA uses the sign to flag
 * "optional" bits); ordering by `abs(bitNo)` mirrors the EXE query.
 * `type` is an integer tag whose semantics are defined by the NAC
 * response-rule engine (see `reports/07`).
 */
data class BitDataRow(
    val paramId: Int,
    val dataId: Int,
    val bitNo: Int,
    val type: Int,
    val data: String,
)
