package cross.pda.storage

/**
 * One row of `t_filedata` — the on-disk store V11 NAC reads PEM
 * certificate bodies from via
 *   `SELECT trim(content) FROM t_filedata WHERE type = ?`
 *
 * The legacy schema column order is `(type, blockno, content)`
 * (see [Schema]). [name] surfaces `blockno` as an opaque text
 * tag so callers can supply human-meaningful labels (CA / server
 * / private key) without depending on the legacy numeric column.
 */
data class FileData(
    val type: Int,
    val name: String?,
    val content: String,
)
