package cross.pda.nac.rules

/**
 * Kind of match a `t_rsprule` row performs against an incoming ISO 8583
 * request. See reports/12 §6.4.
 *
 * The integer [code] is the value stored in `t_rsprule.criteria` in the
 * imported `.dmp` file. The codes match `BMI.dmp` real values (reports/16
 * §3.3): NORMAL=-1, EXTRABIT=0, BITMAP=1.
 */
enum class Criteria(val code: Int) {
    /** Compare a bit's `[offset, offset+length)` slice byte-for-byte against `data`. */
    NORMAL(-1),

    /** `data` encodes a set of mandatory bit numbers; every set bit must be present in the request. */
    BITMAP(1),

    /**
     * `bitNo` must be present and its leading `length` bytes must equal `data`.
     * An empty `data` inverts the check: the rule matches iff the bit is absent.
     */
    EXTRABIT(0),
    ;

    companion object {
        /** Resolve the enum for a raw code, or `null` if unknown (future-compat: skip, don't throw). */
        fun of(code: Int): Criteria? = entries.firstOrNull { it.code == code }
    }
}
