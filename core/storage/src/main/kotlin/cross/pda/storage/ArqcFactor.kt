package cross.pda.storage

/**
 * One row of `t_arqc_factor` — a single factor in the ARQC/MAC input
 * assembly for the given profile.
 *
 * `item` is the factor name (e.g. "Amount", "ATC"); `value` is either a
 * literal value or an EMV tag / variable reference. `type` is the
 * per-factor flag defined in `reports/06` (formatting / source hints).
 */
data class ArqcFactor(val paramId: Int, val item: String, val value: String, val type: Int)
