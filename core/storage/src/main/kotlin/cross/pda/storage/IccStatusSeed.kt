package cross.pda.storage

/**
 * Default EMV / ISO 7816-4 SW1 SW2 dictionary loaded into [t_iccstatus]
 * on first run.
 *
 * Source: V10 hard-coded subset in `IccPageState.SW_LOOKUP` (10 rows)
 * widened with the most common ISO 7816-4 codes that appear in EMV
 * Book 1/3 §6.5.6 — the table the V11 PDA exposes through
 * `SELECT info FROM t_iccstatus WHERE upper(status) = upper(?)`.
 *
 * Status codes are stored uppercase; lookups via
 * [IccStatusDao.findByStatus] are case-insensitive so user input in
 * any case still resolves.
 *
 * Wildcard families (`61xx`, `6Cxx`, `63Cx`) are intentionally NOT
 * seeded as table rows — they need parametric formatting (e.g.
 * `"$xx bytes still available"`) which is the UI layer's job.
 * The hard-coded `IccPageState.statusComment` already handles those
 * three families and falls through to a DB lookup for the rest.
 *
 * Not yet wired into `AppBootstrap` — see B5 integration task.
 */
object IccStatusSeed {

    /**
     * The default seed rows. Keep the order stable so [IccStatusDao.listAll]
     * gives a predictable read for tests and any UI that displays the
     * raw dictionary.
     */
    val DEFAULT_ROWS: List<IccStatus> = listOf(
        // Process completed
        IccStatus("9000", "Process completed (success)"),
        // Wrong length
        IccStatus("6700", "Wrong length"),
        // 69xx — Command not allowed
        IccStatus("6981", "Command incompatible with file structure"),
        IccStatus("6982", "Security status not satisfied"),
        IccStatus("6983", "Authentication method blocked"),
        IccStatus("6984", "Referenced data invalidated"),
        IccStatus("6985", "Conditions of use not satisfied"),
        IccStatus("6986", "Command not allowed (no current EF)"),
        IccStatus("6987", "Expected SM data objects missing"),
        IccStatus("6988", "SM data objects incorrect"),
        // 6Axx — Wrong parameters
        IccStatus("6A80", "Incorrect parameters in the data field"),
        IccStatus("6A81", "Function not supported"),
        IccStatus("6A82", "File not found"),
        IccStatus("6A83", "Record not found"),
        IccStatus("6A84", "Not enough memory space in the file"),
        IccStatus("6A85", "Lc inconsistent with TLV structure"),
        IccStatus("6A86", "Incorrect parameters P1-P2"),
        IccStatus("6A87", "Lc inconsistent with P1-P2"),
        IccStatus("6A88", "Referenced data not found"),
        // 6B/6D/6E — generic class/instruction errors
        IccStatus("6B00", "Wrong parameters P1-P2"),
        IccStatus("6D00", "Instruction code not supported"),
        IccStatus("6E00", "Class not supported"),
        IccStatus("6F00", "No precise diagnosis"),
        // 65xx / 66xx — memory / security
        IccStatus("6581", "Memory failure"),
        IccStatus("6600", "Security-related issue"),
    )

    /**
     * Idempotent seed: loads [DEFAULT_ROWS] into [dao] only when
     * `t_iccstatus` is empty. Returns the number of rows inserted
     * (0 when the table already had data).
     */
    fun seedIfEmpty(dao: IccStatusDao): Int {
        if (dao.count() > 0) return 0
        dao.saveAll(DEFAULT_ROWS)
        return DEFAULT_ROWS.size
    }
}
