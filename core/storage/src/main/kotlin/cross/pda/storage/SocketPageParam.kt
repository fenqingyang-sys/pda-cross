package cross.pda.storage

/**
 * Snapshots and key constants for the Socket page (page=6 in `t_paramitem`).
 *
 * The Socket UI persists user-configurable client/server settings per
 * profile (`paramId`) via [SocketPageParamDao]. Two of the keys
 * ([SocketPageParam.Key.SERVER_IP] and [SocketPageParam.Key.SERVER_PORT])
 * map onto the original PDA `BMI.dmp` keys byte-for-byte so an exported
 * profile imports back into the original tool unchanged. The remaining
 * three keys are pda-cross extensions that capture UI controls the
 * legacy PDA never persisted (Compose Socket tab adds protocol /
 * length-prefix / auto-reply selectors with no on-disk equivalent).
 *
 * Field naming conventions:
 *   - Ints serialise via [Int.toString].
 *   - Strings store verbatim (mirrors how [IccPageParam.Key.COMM_PORT]
 *     handles non-numeric values).
 *
 * The new keys use PascalCase names so they slot alongside the legacy
 * `ServerIP` / `ServerPort` rows without churning the on-disk shape.
 */
object SocketPageParam {

    /** Page number reserved for Socket UI state in `t_paramitem`. */
    const val PAGE = 6

    /** Snapshot of every persisted Socket UI value for one profile. */
    data class Snapshot(
        /**
         * Listen / connect port. `0` means "no port configured yet" — the
         * UI presents this as a blank text field on first launch, mirroring
         * the legacy PDA's empty-string fallback.
         */
        val serverPort: Int = 0,
        /** Remote host or local bind address. Empty = unconfigured. */
        val serverIp: String = "",
        /**
         * Transport selector for the Socket UI's `tcp` / `udp` / `tls` seg.
         * Verbatim UI value; defaults to `"tcp"` to match the Compose
         * baseline. pda-cross extension — no legacy equivalent.
         */
        val protocol: String = "tcp",
        /**
         * Length-prefix encoding for outgoing frames. Verbatim UI seg
         * values: `"none"` / `"2b"` / `"4b"` / `"asc"`. Defaults to
         * `"2b"` to match the Compose baseline. pda-cross extension.
         */
        val lengthPrefix: String = "2b",
        /**
         * Auto-reply mode selector. Verbatim UI values:
         * `"off"` / `"echo"` / `"script"`. Defaults to `"off"` so a fresh
         * profile never auto-responds without an explicit opt-in.
         * pda-cross extension — the legacy `AutoMode` boolean (0/1) is
         * intentionally NOT touched by this DAO because the UI is
         * tri-state and cannot round-trip through it without lossy
         * mapping.
         */
        val autoReply: String = "off",
    )

    /** `t_paramitem.name` keys used by the DAO. Names match BMI.dmp where possible. */
    object Key {
        // Legacy PDA names — present in BMI.dmp page=6.
        const val SERVER_IP = "ServerIP"
        const val SERVER_PORT = "ServerPort"

        // pda-cross extensions for the Compose Socket tab. PascalCase so
        // they sit alongside the legacy keys without standing out in a
        // dmp dump.
        const val PROTOCOL = "Protocol"
        const val LENGTH_PREFIX = "LengthPrefix"
        const val AUTO_REPLY = "AutoReply"
    }
}
