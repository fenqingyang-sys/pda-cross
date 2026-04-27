package cross.pda.storage

/**
 * Snapshots and key constants for the NAC page (page=4 in `t_paramitem`).
 *
 * The Nac UI persists chip and text-field state per profile (`paramId`)
 * via [NacPageParamDao]. The values map onto the original PDA
 * `BMI.dmp` keys byte-for-byte so an exported profile imports back into
 * the original tool unchanged.
 *
 * Field naming conventions:
 *   - Booleans serialise as `"0"` / `"1"` (matches the EXE's `bool->str`).
 *   - Ints serialise via [Int.toString].
 *   - The three outer-frame length toggles (BCD / Ascii / No Len) store
 *     as three separate boolean keys ([Key.BCD_LENGTH], [Key.ASCII_LENGTH],
 *     [Key.NO_LENGTH]) — the same shape PDA writes in `BMI.dmp`. The DAO
 *     reconstructs the single-mode UI string on read (priority
 *     `NoLength > BcdLength > AsciiLength > default-binary`; all-zero
 *     defaults to `"BINARY"`).
 *   - `HexLLVarBits` is a separate boolean: it changes ISO8583 LL/LLL
 *     field length parsing, not the outer NAC frame length.
 */
object NacPageParam {

    /** Page number reserved for Nac UI state in `t_paramitem`. */
    const val PAGE = 4

    /** Snapshot of every persisted Nac UI value for one profile. */
    data class Snapshot(
        /**
         * "BINARY" | "BCD" | "ASCII" | "NONE" — the outer NAC frame
         * length mode. `BINARY` is the old PDA's all-unchecked default.
         */
        val recvLengthMode: String = "BINARY",
        /** Mirrors PDA `HexLLVarBits` — ISO8583 LL/LLL length is raw hex/binary. */
        val hexLlVarBits: Boolean = false,
        /** Header bytes (hex string) that the Recv pane strips before parsing. */
        val infoHeader: String = "",
        /** Listen response delay in seconds (0..N). */
        val delaySeconds: Int = 0,
        /** Listen idle timeout in seconds. Defaults to 120 (PDA default). */
        val idleSeconds: Int = 120,
        /** Persist a binary log of Request/Response wire bytes during Listen. */
        val saveLog: Boolean = false,
        /** Forward Request bytes to a plugin SPI before responding. */
        val usePlugin: Boolean = false,
        /** Compute / inject ARQC into bit 55 on auto-response. */
        val enableArqc: Boolean = false,
        /** Render `Bit nn FieldName = value` instead of `Bit nn = value`. */
        val bitName: Boolean = false,
        /** Require client certificate during the SSL handshake. */
        val clientAuth: Boolean = false,
        /** Drop the work socket after sending one response (PDA "One Txn"). */
        val closeAfterSend: Boolean = false,
        /**
         * Transport selector. `"TCP"` or `"RS232"`. PDA stores as `1`/`0`
         * in `CommType`; the DAO converts on read/write. Defaults to TCP
         * (32/32 BMI rows use TCP).
         */
        val commType: String = "TCP",
        /** Toggle SSL/TLS on the listen socket. */
        val enableSsl: Boolean = false,
        /** Selected plugin name (matches `t_plugin.name`). Empty = none. */
        val pluginId: String = "",
        /** Listen port for TCP transport. 0 = none configured. */
        val tcpPort: Int = 0,
        /** Index into the 9-entry RS232 baud/parity/data/stop combo table. */
        val rs232Attr: Int = 0,
        /** Selected COM port for RS232 transport. -1 = none configured (PDA convention). */
        val rs232Port: Int = -1,
    )

    /** `t_paramitem.name` keys used by the DAO. Names match BMI.dmp. */
    object Key {
        // 3 outer-frame length booleans (PDA BMI native). When all are 0,
        // the old PDA falls back to a 2-byte big-endian binary length.
        const val BCD_LENGTH = "BcdLength"
        const val ASCII_LENGTH = "AsciiLength"
        const val NO_LENGTH = "NoLength"
        // Separate ISO8583 variable-field length toggle. Despite the
        // "Bits" suffix this is still a plain boolean ("0"/"1"), not a mask.
        const val HEX_LLVAR_BITS = "HexLLVarBits"

        const val INFO_HEADER = "InfoHeader"
        const val DELAY_TIME = "DelayTime"
        const val IDLE_TIME = "IdleTime"
        const val SAVE_LOG = "SaveLog"
        const val USE_PLUGIN = "UsePlugin"
        const val ENABLE_ARQC = "EnableARQC"

        // 9 keys added by handoff §2 θ.2 — fully covers the 19 distinct
        // names the shipped BMI.dmp uses on page=4. CommType encodes as
        // an int (0=RS232, 1=TCP) on disk; the DAO maps to/from the
        // Snapshot's String form.
        const val BIT_NAME = "BitName"
        const val CLIENT_AUTH = "ClientAuth"
        const val CLOSE_AFTER_SEND = "CloseAfterSend"
        const val COMM_TYPE = "CommType"
        const val ENABLE_SSL = "EnableSSL"
        const val PLUGIN_ID = "PluginID"
        const val TCP_PORT = "TcpPort"
        const val RS232_ATTR = "RS232Attr"
        const val RS232_PORT = "RS232Port"
    }
}
