package cross.pda.storage

/**
 * Persistence wrapper for Proxy UI state in `t_paramitem` (page=5).
 *
 * Reads and writes a single profile's [ProxyPageParam.Snapshot] in
 * terms of the keys defined in [ProxyPageParam.Key]. The row layout
 * matches PDA `BMI.dmp` page=5 byte-for-byte so an exported profile
 * imports back into the original tool unchanged.
 *
 * All writes go through [PageParamDao.upsert]; multi-key saves are
 * wrapped in a single JDBC transaction so a partial save can never
 * persist a half-edited profile.
 *
 * Boolean values use `"0"` / `"1"`. Integers use base-10 strings.
 */
class ProxyPageParamDao(
    private val pageParamDao: PageParamDao,
    private val database: Database,
) {

    /**
     * Load the persisted snapshot for [paramId]. Missing keys fall back
     * to the [ProxyPageParam.Snapshot] defaults — this preserves the
     * "first time the user opens the Proxy tab on a new profile" path.
     */
    fun load(paramId: Int): ProxyPageParam.Snapshot {
        val defaults = ProxyPageParam.Snapshot()
        return ProxyPageParam.Snapshot(
            leftCommType = readInt(paramId, ProxyPageParam.Key.LEFT_COMM_TYPE)
                ?: defaults.leftCommType,
            leftRs232Port = readInt(paramId, ProxyPageParam.Key.LEFT_RS232_PORT)
                ?: defaults.leftRs232Port,
            leftTcpPort = readInt(paramId, ProxyPageParam.Key.LEFT_TCP_PORT)
                ?: defaults.leftTcpPort,
            rightCommType = readInt(paramId, ProxyPageParam.Key.RIGHT_COMM_TYPE)
                ?: defaults.rightCommType,
            rightRs232Port = readInt(paramId, ProxyPageParam.Key.RIGHT_RS232_PORT)
                ?: defaults.rightRs232Port,
            rightServerPort = readInt(paramId, ProxyPageParam.Key.RIGHT_SERVER_PORT)
                ?: defaults.rightServerPort,
            rightTcpReSend = readBool(paramId, ProxyPageParam.Key.RIGHT_TCP_RESEND)
                ?: defaults.rightTcpReSend,
            checkBitmap = readBool(paramId, ProxyPageParam.Key.CHECK_BITMAP)
                ?: defaults.checkBitmap,
            isLeftNoRsp = readBool(paramId, ProxyPageParam.Key.IS_LEFT_NO_RSP)
                ?: defaults.isLeftNoRsp,
            leftBcdLength = readBool(paramId, ProxyPageParam.Key.LEFT_BCD_LENGTH)
                ?: defaults.leftBcdLength,
            leftIsNacFormat = readBool(paramId, ProxyPageParam.Key.LEFT_IS_NAC_FORMAT)
                ?: defaults.leftIsNacFormat,
            leftNoLength = readBool(paramId, ProxyPageParam.Key.LEFT_NO_LENGTH)
                ?: defaults.leftNoLength,
            leftNoRsp = readBool(paramId, ProxyPageParam.Key.LEFT_NO_RSP)
                ?: defaults.leftNoRsp,
            leftSkipLength = readBool(paramId, ProxyPageParam.Key.LEFT_SKIP_LENGTH)
                ?: defaults.leftSkipLength,
            rightBcdLength = readBool(paramId, ProxyPageParam.Key.RIGHT_BCD_LENGTH)
                ?: defaults.rightBcdLength,
            rightCloseAfterRecv = readBool(paramId, ProxyPageParam.Key.RIGHT_CLOSE_AFTER_RECV)
                ?: defaults.rightCloseAfterRecv,
            rightNoLength = readBool(paramId, ProxyPageParam.Key.RIGHT_NO_LENGTH)
                ?: defaults.rightNoLength,
        )
    }

    /**
     * Replace every persisted key for [paramId] with the values in
     * [snap]. Wrapped in a single JDBC transaction so the on-disk row
     * set never reflects a half-applied snapshot.
     */
    fun save(paramId: Int, snap: ProxyPageParam.Snapshot) {
        database.withTransaction {
            putInt(paramId, ProxyPageParam.Key.LEFT_COMM_TYPE, snap.leftCommType)
            putInt(paramId, ProxyPageParam.Key.LEFT_RS232_PORT, snap.leftRs232Port)
            putInt(paramId, ProxyPageParam.Key.LEFT_TCP_PORT, snap.leftTcpPort)
            putInt(paramId, ProxyPageParam.Key.RIGHT_COMM_TYPE, snap.rightCommType)
            putInt(paramId, ProxyPageParam.Key.RIGHT_RS232_PORT, snap.rightRs232Port)
            putInt(paramId, ProxyPageParam.Key.RIGHT_SERVER_PORT, snap.rightServerPort)
            putBool(paramId, ProxyPageParam.Key.RIGHT_TCP_RESEND, snap.rightTcpReSend)
            putBool(paramId, ProxyPageParam.Key.CHECK_BITMAP, snap.checkBitmap)
            putBool(paramId, ProxyPageParam.Key.IS_LEFT_NO_RSP, snap.isLeftNoRsp)
            putBool(paramId, ProxyPageParam.Key.LEFT_BCD_LENGTH, snap.leftBcdLength)
            putBool(paramId, ProxyPageParam.Key.LEFT_IS_NAC_FORMAT, snap.leftIsNacFormat)
            putBool(paramId, ProxyPageParam.Key.LEFT_NO_LENGTH, snap.leftNoLength)
            putBool(paramId, ProxyPageParam.Key.LEFT_NO_RSP, snap.leftNoRsp)
            putBool(paramId, ProxyPageParam.Key.LEFT_SKIP_LENGTH, snap.leftSkipLength)
            putBool(paramId, ProxyPageParam.Key.RIGHT_BCD_LENGTH, snap.rightBcdLength)
            putBool(paramId, ProxyPageParam.Key.RIGHT_CLOSE_AFTER_RECV, snap.rightCloseAfterRecv)
            putBool(paramId, ProxyPageParam.Key.RIGHT_NO_LENGTH, snap.rightNoLength)
        }
    }

    /**
     * Upsert a single (paramId, name) row to [value]. Used by the Proxy
     * UI's per-control onChange handlers so a single edit does not
     * rewrite the other six keys.
     */
    fun setSingle(paramId: Int, name: String, value: String) {
        pageParamDao.upsert(
            PageParam(page = ProxyPageParam.PAGE, paramId = paramId, name = name, value = value),
        )
    }

    // ---- read helpers --------------------------------------------------

    private fun readString(paramId: Int, name: String): String? =
        pageParamDao.findValue(ProxyPageParam.PAGE, paramId, name)

    private fun readInt(paramId: Int, name: String): Int? =
        readString(paramId, name)?.toIntOrNull()

    private fun readBool(paramId: Int, name: String): Boolean? =
        readString(paramId, name)?.let { it == "1" }

    // ---- write helpers -------------------------------------------------

    private fun putInt(paramId: Int, name: String, value: Int) =
        setSingle(paramId, name, value.toString())

    private fun putBool(paramId: Int, name: String, value: Boolean) =
        setSingle(paramId, name, if (value) "1" else "0")
}
