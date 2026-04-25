package cross.pda.storage

/**
 * One row of `t_iccloginfo` — a classifier rule that maps a log-line
 * marker (`data`) to an [IccLogAction].
 *
 * `type` is the input format of the marker (1 = ASCII text, 2 = hex);
 * it is intentionally NOT conflated with [action], even though both
 * are stored as integers.
 *
 * `comment` is nullable in the DB; coerced to "" on read.
 */
data class IccLogInfo(
    val type: Int,
    val data: String,
    val action: IccLogAction,
    val comment: String,
)
