package cross.pda.storage

/**
 * One row of the EMV tag dictionary (`t_emvtlv`).
 *
 * [tag] is uppercase hex with no leading `0x` — e.g. "42", "5F24", "DF8301".
 * [length] is free-form text because the original dictionary carries
 * values like "5-16", "up to 76", "var", "var. up to 32".
 */
data class EmvTag(
    val tag: String,
    val spec: EmvSpec,
    val source: EmvSource,
    val dataClass: EmvDataClass,
    val length: String,
    val name: String,
)
