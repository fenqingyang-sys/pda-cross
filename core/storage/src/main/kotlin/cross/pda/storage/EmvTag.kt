package cross.pda.storage

/**
 * One row of the EMV tag dictionary (`t_emvtlv`).
 *
 * [tag] is uppercase hex with no leading `0x` — e.g. "42", "5F24", "DF8301".
 * [maxlen] is free-form text because the original dictionary carries
 * values like "5-16", "up to 76", "var", "var. up to 32".
 * [comment] is the human-readable description; nullable in the DB but
 * coerced to "" on read.
 */
data class EmvTag(
    val tag: String,
    val spec: EmvSpec,
    val source: EmvSource,
    val type: EmvDataClass,
    val maxlen: String,
    val comment: String,
)
