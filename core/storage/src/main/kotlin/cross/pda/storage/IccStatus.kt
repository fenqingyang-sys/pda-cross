package cross.pda.storage

/**
 * One row of `t_iccstatus` — an EMV SW1/SW2 status code paired with
 * a human-readable explanation.
 *
 * Schema columns: `status TEXT, info TEXT` (V11 alignment, see
 * `Schema.kt`; V10 named the descriptive column `comment`).
 *
 * Status codes are 4-character hex strings (e.g. `"9000"`, `"6A82"`)
 * and are stored verbatim — case is preserved on insert but lookups
 * via [IccStatusDao.findByStatus] are case-insensitive to match
 * V11's `WHERE upper(status)=upper(?)` query.
 */
data class IccStatus(
    val status: String,
    val info: String,
)
