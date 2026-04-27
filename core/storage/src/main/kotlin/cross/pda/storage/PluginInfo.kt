package cross.pda.storage

/**
 * One row of `t_plugin` — the registry of plugin DLLs the original PDA
 * loaded at startup.
 *
 *   t_plugin(id INTEGER, name TEXT, ver TEXT, author TEXT, mail TEXT)
 *
 * `name` doubles as the foreign key into `t_paramitem.PluginID` (the
 * key the Nac page persists when the operator selects a plugin) and
 * into `t_plugin_param.name` (the per-plugin KV configuration table).
 *
 * The plugin SPI itself (`κ` in handoff §2) is deferred — JVM cannot
 * load a Win32 DLL directly. Until the SPI lands, [PluginInfo] is
 * read-only metadata: the Set Plugin modal lets the operator pick which
 * plugin name to remember on the profile, but `ProcReq` / `ProcRsp`
 * hooks are not invoked.
 */
data class PluginInfo(
    val id: Int,
    val name: String,
    val version: String,
    val author: String,
    val email: String,
)
