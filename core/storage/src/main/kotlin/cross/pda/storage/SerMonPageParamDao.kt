package cross.pda.storage

/**
 * Persistence wrapper for SerMon UI state in `t_paramitem` (page=13).
 *
 * Reads and writes a single profile's [SerMonPageParam.Snapshot] in
 * terms of the keys defined in [SerMonPageParam.Key]. The on-disk row
 * layout matches PDA `BMI.dmp` byte-for-byte so an exported profile
 * imports back into the original tool unchanged.
 *
 * All writes go through [PageParamDao.upsert]; multi-key saves are
 * wrapped in a single JDBC transaction so a partial save can never
 * persist a half-edited profile.
 *
 * Boolean values use `"0"` / `"1"`. Integers use base-10 strings.
 * `SermonOptions` is stored as an opaque [String] (see
 * [SerMonPageParam.Snapshot.sermonOptions]).
 */
class SerMonPageParamDao(
    private val pageParamDao: PageParamDao,
    private val database: Database,
) {

    /**
     * Load the persisted snapshot for [paramId]. Missing keys fall back
     * to the [SerMonPageParam.Snapshot] defaults — this preserves the
     * "first time the user opens the SerMon tab on a new profile" path.
     */
    fun load(paramId: Int): SerMonPageParam.Snapshot {
        val defaults = SerMonPageParam.Snapshot()
        return SerMonPageParam.Snapshot(
            asciiMode = readBool(paramId, SerMonPageParam.Key.ASCII_MODE)
                ?: defaults.asciiMode,
            rs232Port = readInt(paramId, SerMonPageParam.Key.RS232_PORT)
                ?: defaults.rs232Port,
            sermonOptions = readString(paramId, SerMonPageParam.Key.SERMON_OPTIONS)
                ?: defaults.sermonOptions,
        )
    }

    /**
     * Replace every persisted key for [paramId] with the values in
     * [snap]. Wrapped in a single JDBC transaction so the on-disk row
     * set never reflects a half-applied snapshot.
     */
    fun save(paramId: Int, snap: SerMonPageParam.Snapshot) {
        database.withTransaction {
            putBool(paramId, SerMonPageParam.Key.ASCII_MODE, snap.asciiMode)
            putInt(paramId, SerMonPageParam.Key.RS232_PORT, snap.rs232Port)
            putString(paramId, SerMonPageParam.Key.SERMON_OPTIONS, snap.sermonOptions)
        }
    }

    /**
     * Upsert a single (paramId, name) row to [value]. Used by the
     * SerMon UI's per-control onChange handlers so a single toggle does
     * not rewrite the other keys.
     */
    fun setSingle(paramId: Int, name: String, value: String) {
        pageParamDao.upsert(
            PageParam(page = SerMonPageParam.PAGE, paramId = paramId, name = name, value = value),
        )
    }

    // ---- read helpers --------------------------------------------------

    private fun readString(paramId: Int, name: String): String? =
        pageParamDao.findValue(SerMonPageParam.PAGE, paramId, name)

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
