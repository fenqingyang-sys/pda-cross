package cross.pda.storage

/**
 * Persistence wrapper for Socket UI state in `t_paramitem` (page=6).
 *
 * Reads and writes a single profile's [SocketPageParam.Snapshot] in
 * terms of the keys defined in [SocketPageParam.Key]. The two legacy
 * keys ([SocketPageParam.Key.SERVER_IP], [SocketPageParam.Key.SERVER_PORT])
 * match PDA `BMI.dmp` byte-for-byte; the three pda-cross extensions
 * cover Compose UI controls the legacy PDA never persisted.
 *
 * All writes go through [PageParamDao.upsert]; multi-key saves are
 * wrapped in a single JDBC transaction so a partial save can never
 * persist a half-edited profile.
 *
 * Integers use base-10 strings. Strings store verbatim.
 */
class SocketPageParamDao(
    private val pageParamDao: PageParamDao,
    private val database: Database,
) {

    /**
     * Load the persisted snapshot for [paramId]. Missing keys fall back
     * to the [SocketPageParam.Snapshot] defaults — this preserves the
     * "first time the user opens the Socket tab on a new profile" path.
     */
    fun load(paramId: Int): SocketPageParam.Snapshot {
        val defaults = SocketPageParam.Snapshot()
        return SocketPageParam.Snapshot(
            serverPort = readInt(paramId, SocketPageParam.Key.SERVER_PORT)
                ?: defaults.serverPort,
            serverIp = readString(paramId, SocketPageParam.Key.SERVER_IP)
                ?: defaults.serverIp,
            protocol = readString(paramId, SocketPageParam.Key.PROTOCOL)
                ?: defaults.protocol,
            lengthPrefix = readString(paramId, SocketPageParam.Key.LENGTH_PREFIX)
                ?: defaults.lengthPrefix,
            autoReply = readString(paramId, SocketPageParam.Key.AUTO_REPLY)
                ?: defaults.autoReply,
        )
    }

    /**
     * Replace every persisted key for [paramId] with the values in
     * [snap]. Wrapped in a single JDBC transaction so the on-disk row
     * set never reflects a half-applied snapshot.
     */
    fun save(paramId: Int, snap: SocketPageParam.Snapshot) {
        database.withTransaction {
            putInt(paramId, SocketPageParam.Key.SERVER_PORT, snap.serverPort)
            putString(paramId, SocketPageParam.Key.SERVER_IP, snap.serverIp)
            putString(paramId, SocketPageParam.Key.PROTOCOL, snap.protocol)
            putString(paramId, SocketPageParam.Key.LENGTH_PREFIX, snap.lengthPrefix)
            putString(paramId, SocketPageParam.Key.AUTO_REPLY, snap.autoReply)
        }
    }

    /**
     * Upsert a single (paramId, name) row to [value]. Used by the Socket
     * UI's per-control onChange handlers so a single edit does not
     * rewrite the other keys.
     */
    fun setSingle(paramId: Int, name: String, value: String) {
        pageParamDao.upsert(
            PageParam(page = SocketPageParam.PAGE, paramId = paramId, name = name, value = value),
        )
    }

    // ---- read helpers --------------------------------------------------

    private fun readString(paramId: Int, name: String): String? =
        pageParamDao.findValue(SocketPageParam.PAGE, paramId, name)

    private fun readInt(paramId: Int, name: String): Int? =
        readString(paramId, name)?.toIntOrNull()

    // ---- write helpers -------------------------------------------------

    private fun putString(paramId: Int, name: String, value: String) =
        setSingle(paramId, name, value)

    private fun putInt(paramId: Int, name: String, value: Int) =
        setSingle(paramId, name, value.toString())
}
