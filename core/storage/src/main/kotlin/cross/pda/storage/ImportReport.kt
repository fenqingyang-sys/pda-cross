package cross.pda.storage

/**
 * Outcome of a `.dmp` import.
 *
 * On success, [failedLine] is `null` and [executedCount] reflects how
 * many SQL statements ran. On failure, [failedLine] carries the 1-based
 * line number, [failedSql] holds the SQL as submitted to JDBC (after
 * `%d` substitution), and [errorMessage] echoes the JDBC exception's
 * message. A failure rolls back the entire import — so row counts
 * reported by [executedCount] in the error case are informational only,
 * and the database is unchanged.
 *
 * When a `01,<id>,<name>` profile header was seen before the outcome,
 * [profileId] and [profileName] record the freshly-allocated paramid
 * and the header name (`"New Parameter"` if the original export had an
 * empty name).
 */
data class ImportReport(
    val executedCount: Int,
    val failedLine: Int? = null,
    val failedSql: String? = null,
    val errorMessage: String? = null,
    val profileId: Int? = null,
    val profileName: String? = null,
) {
    val success: Boolean get() = errorMessage == null
}
