package cross.pda.nac.rules

/**
 * Kind of match a `t_rsprule` row performs against an incoming ISO 8583
 * request. See reports/12 §6.4.
 *
 * The integer [code] is the value stored in `t_rsprule.criteria` in the
 * imported `.dmp` file. The concrete mapping (`NORMAL=0, BITMAP=1,
 * EXTRABIT=2`) is the working assumption for Wave 2 — once the Wave 3
 * importer wires this matcher to real `BMI.dmp` rows, the codes may need
 * to be re-verified. Centralising the int-to-enum conversion in one place
 * (via [of]) keeps that future adjustment a one-line change.
 */
enum class Criteria(val code: Int) {
    /** Compare a bit's `[offset, offset+length)` slice byte-for-byte against `data`. */
    NORMAL(0),

    /** `data` encodes a set of mandatory bit numbers; every set bit must be present in the request. */
    BITMAP(1),

    /**
     * `bitNo` must be present and its leading `length` bytes must equal `data`.
     * An empty `data` inverts the check: the rule matches iff the bit is absent.
     */
    EXTRABIT(2),
    ;

    companion object {
        /** Resolve the enum for a raw code, or `null` if unknown (future-compat: skip, don't throw). */
        fun of(code: Int): Criteria? = entries.firstOrNull { it.code == code }
    }
}
