package cross.pda.storage

/**
 * Persistence wrapper for Nac UI state in `t_paramitem` (page=4).
 *
 * Reads and writes a single profile's [NacPageParam.Snapshot] in terms
 * of the keys defined in [NacPageParam.Key]. The outer-frame Recv length
 * UI stores as three booleans on disk ([NacPageParam.Key.BCD_LENGTH] /
 * [NacPageParam.Key.ASCII_LENGTH] / [NacPageParam.Key.NO_LENGTH]) plus a
 * separate [NacPageParam.Key.HEX_LLVAR_BITS] boolean for ISO8583 LL/LLL
 * parsing, so the row layout matches PDA `BMI.dmp` byte-for-byte. The DAO
 * reconstructs the single-mode outer-length string on read.
 *
 * All writes go through [PageParamDao.upsert]; multi-key saves are
 * wrapped in a single JDBC transaction so a partial save can never
 * persist a half-edited profile.
 *
 * Boolean values use `"0"` / `"1"`. Integers use base-10 strings.
 */
class NacPageParamDao(
    private val pageParamDao: PageParamDao,
    private val database: Database,
) {

    /**
     * Load the persisted snapshot for [paramId]. Missing keys fall back
     * to the [NacPageParam.Snapshot] defaults — this preserves the
     * "first time the user opens the Nac tab on a new profile" path.
     */
    fun load(paramId: Int): NacPageParam.Snapshot {
        val defaults = NacPageParam.Snapshot()
        return NacPageParam.Snapshot(
            recvLengthMode = decodeRecvLengthMode(paramId, defaults.recvLengthMode),
            hexLlVarBits = readBool(paramId, NacPageParam.Key.HEX_LLVAR_BITS)
                ?: defaults.hexLlVarBits,
            infoHeader = readString(paramId, NacPageParam.Key.INFO_HEADER)
                ?: defaults.infoHeader,
            delaySeconds = readInt(paramId, NacPageParam.Key.DELAY_TIME)
                ?: defaults.delaySeconds,
            idleSeconds = readInt(paramId, NacPageParam.Key.IDLE_TIME)
                ?: defaults.idleSeconds,
            saveLog = readBool(paramId, NacPageParam.Key.SAVE_LOG)
                ?: defaults.saveLog,
            usePlugin = readBool(paramId, NacPageParam.Key.USE_PLUGIN)
                ?: defaults.usePlugin,
            enableArqc = readBool(paramId, NacPageParam.Key.ENABLE_ARQC)
                ?: defaults.enableArqc,
            bitName = readBool(paramId, NacPageParam.Key.BIT_NAME)
                ?: defaults.bitName,
            clientAuth = readBool(paramId, NacPageParam.Key.CLIENT_AUTH)
                ?: defaults.clientAuth,
            closeAfterSend = readBool(paramId, NacPageParam.Key.CLOSE_AFTER_SEND)
                ?: defaults.closeAfterSend,
            commType = decodeCommType(paramId, defaults.commType),
            enableSsl = readBool(paramId, NacPageParam.Key.ENABLE_SSL)
                ?: defaults.enableSsl,
            pluginId = readString(paramId, NacPageParam.Key.PLUGIN_ID)
                ?: defaults.pluginId,
            tcpPort = readInt(paramId, NacPageParam.Key.TCP_PORT)
                ?: defaults.tcpPort,
            rs232Attr = readInt(paramId, NacPageParam.Key.RS232_ATTR)
                ?: defaults.rs232Attr,
            rs232Port = readInt(paramId, NacPageParam.Key.RS232_PORT)
                ?: defaults.rs232Port,
        )
    }

    /**
     * Replace every persisted key for [paramId] with the values in
     * [snap]. Wrapped in a single JDBC transaction so the on-disk row
     * set never reflects a half-applied snapshot.
     */
    fun save(paramId: Int, snap: NacPageParam.Snapshot) {
        database.withTransaction {
            writeRecvLengthBooleans(paramId, snap.recvLengthMode)
            putBool(paramId, NacPageParam.Key.HEX_LLVAR_BITS, snap.hexLlVarBits)
            putString(paramId, NacPageParam.Key.INFO_HEADER, snap.infoHeader)
            putInt(paramId, NacPageParam.Key.DELAY_TIME, snap.delaySeconds)
            putInt(paramId, NacPageParam.Key.IDLE_TIME, snap.idleSeconds)
            putBool(paramId, NacPageParam.Key.SAVE_LOG, snap.saveLog)
            putBool(paramId, NacPageParam.Key.USE_PLUGIN, snap.usePlugin)
            putBool(paramId, NacPageParam.Key.ENABLE_ARQC, snap.enableArqc)
            putBool(paramId, NacPageParam.Key.BIT_NAME, snap.bitName)
            putBool(paramId, NacPageParam.Key.CLIENT_AUTH, snap.clientAuth)
            putBool(paramId, NacPageParam.Key.CLOSE_AFTER_SEND, snap.closeAfterSend)
            putInt(paramId, NacPageParam.Key.COMM_TYPE, encodeCommType(snap.commType))
            putBool(paramId, NacPageParam.Key.ENABLE_SSL, snap.enableSsl)
            putString(paramId, NacPageParam.Key.PLUGIN_ID, snap.pluginId)
            putInt(paramId, NacPageParam.Key.TCP_PORT, snap.tcpPort)
            putInt(paramId, NacPageParam.Key.RS232_ATTR, snap.rs232Attr)
            putInt(paramId, NacPageParam.Key.RS232_PORT, snap.rs232Port)
        }
    }

    /**
     * Atomically rewrite the three outer-frame Recv length booleans so
     * [mode] is the only one set. `"BINARY"` collapses to all-zero,
     * matching the old PDA's "everything unchecked" default.
     *
     * Unknown [mode] strings collapse to all-zero / `"BINARY"` (matches
     * [decodeRecvLengthMode]'s all-zero fallback).
     */
    fun setRecvLengthMode(paramId: Int, mode: String) {
        database.withTransaction { writeRecvLengthBooleans(paramId, mode) }
    }

    /**
     * Upsert a single (paramId, name) row to [value]. Used by the Nac
     * UI's per-control onChange handlers so a single chip toggle does
     * not rewrite the other six keys.
     */
    fun setSingle(paramId: Int, name: String, value: String) {
        pageParamDao.upsert(
            PageParam(page = NacPageParam.PAGE, paramId = paramId, name = name, value = value),
        )
    }

    // ---- read helpers --------------------------------------------------

    private fun readString(paramId: Int, name: String): String? =
        pageParamDao.findValue(NacPageParam.PAGE, paramId, name)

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

    // ---- Recv outer length-mode 3-boolean coding ------------------------

    /**
     * Read the three outer-frame Recv length booleans and collapse them
     * to one of `"BINARY"` / `"BCD"` / `"ASCII"` / `"NONE"`. All-zero
     * (or all-missing) returns [default]. When more than one boolean is
     * `true` (corrupt import), mirror the old PDA priority:
     * `NoLength > BcdLength > AsciiLength > default-binary`.
     */
    private fun decodeRecvLengthMode(paramId: Int, default: String): String {
        val noLen = readBool(paramId, NacPageParam.Key.NO_LENGTH) ?: false
        val bcd = readBool(paramId, NacPageParam.Key.BCD_LENGTH) ?: false
        val ascii = readBool(paramId, NacPageParam.Key.ASCII_LENGTH) ?: false
        return when {
            noLen -> "NONE"
            bcd -> "BCD"
            ascii -> "ASCII"
            else -> default
        }
    }

    /**
     * Write the three outer-frame Recv length booleans for [mode]. For
     * `"BINARY"` all three are `"0"`; otherwise exactly one is `"1"`.
     * Caller is responsible for wrapping this in a transaction — both
     * [save] and [setRecvLengthMode] do.
     */
    private fun writeRecvLengthBooleans(paramId: Int, mode: String) {
        putBool(paramId, NacPageParam.Key.BCD_LENGTH, mode == "BCD")
        putBool(paramId, NacPageParam.Key.ASCII_LENGTH, mode == "ASCII")
        putBool(paramId, NacPageParam.Key.NO_LENGTH, mode == "NONE")
    }

    // ---- CommType int <-> String coding -------------------------------
    // PDA stores CommType as an int (0 = RS232, 1 = TCP — observed in
    // BMI.dmp). The Snapshot exposes it as a String so the UI segment
    // selector ("TCP" / "RS232") doesn't have to know the wire format.

    private fun decodeCommType(paramId: Int, default: String): String =
        when (readInt(paramId, NacPageParam.Key.COMM_TYPE)) {
            0 -> "RS232"
            1 -> "TCP"
            null -> default
            else -> default // unknown int -> fall back, mirrors readBool's all-zero behaviour
        }

    private fun encodeCommType(value: String): Int = when (value) {
        "RS232" -> 0
        "TCP" -> 1
        else -> 1 // default to TCP (32/32 BMI rows use TCP)
    }
}
