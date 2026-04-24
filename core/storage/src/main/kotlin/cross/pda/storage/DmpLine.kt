package cross.pda.storage

/**
 * One classified line of a `.dmp` file.
 *
 * See reports/09 §3 for the full classification table. A legacy
 * `.dmp` has at most three meaningful shapes per line — a comment/header
 * to skip, a profile header introducing a new paramid, or a SQL
 * statement — so this sealed hierarchy has matching subtypes.
 */
sealed class DmpLine {

    /** Blank line, shell-style comment (`#`, `//`), `00,...` header, or unknown control code. */
    data object Ignore : DmpLine()

    /**
     * `01,<oldId>,<name>` — enters profile-import mode. [oldId] is the
     * paramid recorded by the original exporter and is informational
     * only; the importer allocates a fresh local id. [name] defaults to
     * `"New Parameter"` when the export omitted it.
     */
    data class ProfileHeader(val oldId: Int, val name: String) : DmpLine()

    /**
     * A SQL statement to execute. For `code=02` lines and the default
     * (uncoded) branch, [substituteProfileId] is true and `%d` tokens
     * are replaced with the current profile id at execution time. For
     * `code=03` lines the payload executes verbatim.
     */
    data class Sql(val text: String, val substituteProfileId: Boolean) : DmpLine()
}
