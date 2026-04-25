package cross.pda.storage

/**
 * Action a classified ICC log line triggers in the trace viewer.
 *
 * Codes match the integer values stored in `t_iccloginfo.action`:
 *   1 IGNORE   — line is dropped from the trace
 *   2 COMMAND  — line is shown as an outgoing command
 *   3 RESPONSE — line is shown as an incoming response
 *   4 STATUS   — line is parsed for SW1/SW2 status words
 */
enum class IccLogAction(val code: Int) {
    IGNORE(1),
    COMMAND(2),
    RESPONSE(3),
    STATUS(4),
    ;

    companion object {
        fun fromCode(code: Int): IccLogAction = entries.firstOrNull { it.code == code }
            ?: throw IllegalArgumentException("Unknown IccLogAction code=$code")
    }
}
