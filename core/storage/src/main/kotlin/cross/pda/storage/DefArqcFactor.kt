package cross.pda.storage

/**
 * One row of `t_def_arqc_factor`, the global default ARQC factor
 * template. New profiles seed their per-paramid `t_arqc_factor` rows
 * by copying these — see [DefArqcFactorDao.copyToParam].
 */
data class DefArqcFactor(
    val item: String,
    val value: String,
    val type: Int,
)
