package cross.pda.storage

/**
 * Persistence wrapper for Icc UI state in `t_paramitem` (page=8).
 *
 * Reads and writes a single profile's [IccPageParam.Snapshot] in terms
 * of the keys defined in [IccPageParam.Key]. The row layout matches
 * PDA `BMI.dmp` byte-for-byte so an exported profile imports back into
 * the original tool unchanged.
 *
 * All writes go through [PageParamDao.upsert]; multi-key saves are
 * wrapped in a single JDBC transaction so a partial save can never
 * persist a half-edited profile.
 *
 * Boolean values use `"0"` / `"1"`. Integers use base-10 strings.
 * [IccPageParam.Snapshot.commPort] is stored verbatim (see the class
 * doc for the rationale).
 */
class IccPageParamDao(
    private val pageParamDao: PageParamDao,
    private val database: Database,
) {

    /**
     * Load the persisted snapshot for [paramId]. Missing keys fall back
     * to the [IccPageParam.Snapshot] defaults — this preserves the
     * "first time the user opens the Icc tab on a new profile" path.
     */
    fun load(paramId: Int): IccPageParam.Snapshot {
        val defaults = IccPageParam.Snapshot()
        return IccPageParam.Snapshot(
            commPort = readString(paramId, IccPageParam.Key.COMM_PORT)
                ?: defaults.commPort,
            slot = readInt(paramId, IccPageParam.Key.SLOT)
                ?: defaults.slot,
            enablePboc = readBool(paramId, IccPageParam.Key.ENABLE_PBOC)
                ?: defaults.enablePboc,
            autoGetResponse = readBool(paramId, IccPageParam.Key.AUTO_GET_RESPONSE)
                ?: defaults.autoGetResponse,
        )
    }

    /**
     * Replace every persisted key for [paramId] with the values in
     * [snap]. Wrapped in a single JDBC transaction so the on-disk row
     * set never reflects a half-applied snapshot.
     */
    fun save(paramId: Int, snap: IccPageParam.Snapshot) {
        database.withTransaction {
            putString(paramId, IccPageParam.Key.COMM_PORT, snap.commPort)
            putInt(paramId, IccPageParam.Key.SLOT, snap.slot)
            putBool(paramId, IccPageParam.Key.ENABLE_PBOC, snap.enablePboc)
            putBool(paramId, IccPageParam.Key.AUTO_GET_RESPONSE, snap.autoGetResponse)
        }
    }

    /**
     * Upsert a single (paramId, name) row to [value]. Used by the Icc
     * UI's per-control onChange handlers so a single chip toggle does
     * not rewrite the other keys.
     */
    fun setSingle(paramId: Int, name: String, value: String) {
        pageParamDao.upsert(
            PageParam(page = IccPageParam.PAGE, paramId = paramId, name = name, value = value),
        )
    }

    // ---- read helpers --------------------------------------------------

    private fun readString(paramId: Int, name: String): String? =
        pageParamDao.findValue(IccPageParam.PAGE, paramId, name)

    private fun readInt(paramId: Int, name: String): Int? =
        readString(paramId, name)?.toIntOrNull()

    private fun readBool(paramId: Int, name: String): Boolean? =
        readString(paramId, name)?.let { it == "1" }

    // ---- write helpers -------------------------------------------------

    private fun putString(paramId: Int, name: String, value: String) =
        setSingle(paramId, name, value)

    private fun putInt(paramId: Int, name: String, value: Int) =
        setSingle(paramId, name, value.toString())

    private fun putBool(paramId: Int, name: String, value: Boolean) =
        setSingle(paramId, name, if (value) "1" else "0")
}
