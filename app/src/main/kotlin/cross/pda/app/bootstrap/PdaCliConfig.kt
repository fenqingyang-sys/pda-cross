package cross.pda.app.bootstrap

/**
 * V11-aligned CLI argument config. Mirrors the 9 flags accepted by
 * legacy `pda.exe`:
 *
 *  | flag        | semantics                                      |
 *  |-------------|------------------------------------------------|
 *  | `-func`     | jump to a tab on launch (e.g. `Nac`, `Socket`) |
 *  | `-template` | preload a saved profile JSON                   |
 *  | `-ip`       | socket transport host override                 |
 *  | `-port`     | socket transport port override                 |
 *  | `-com`      | serial transport device override               |
 *  | `-baudrate` | serial transport speed override                |
 *  | `-start`    | auto-trigger the active tab's primary action   |
 *  | `-help`     | print [USAGE] then exit                        |
 *  | `-version`  | print version then exit                        |
 *
 * `-help` / `-version` set the corresponding boolean and let the call
 * site decide how to terminate (so [parse] stays unit-testable without
 * involving `exitProcess`).
 *
 * Unknown flags fail fast with [IllegalArgumentException] — silently
 * ignoring them masks typos at the launch script layer.
 */
data class PdaCliConfig(
    val func: String? = null,
    val templateFile: String? = null,
    val ip: String? = null,
    val port: Int? = null,
    val com: String? = null,
    val baudrate: Int? = null,
    val autoStart: Boolean = false,
    val help: Boolean = false,
    val version: Boolean = false,
) {
    companion object {
        const val USAGE: String =
            "Usage: pda-cross [-func X] [-template f.json] [-ip A] [-port N] " +
                "[-com COM3] [-baudrate B] [-start] [-help] [-version]"

        fun parse(args: Array<String>): PdaCliConfig {
            var func: String? = null
            var templateFile: String? = null
            var ip: String? = null
            var port: Int? = null
            var com: String? = null
            var baudrate: Int? = null
            var autoStart = false
            var help = false
            var version = false

            var i = 0
            while (i < args.size) {
                val a = args[i]
                when (a) {
                    "-func" -> { func = nextValue(args, i, a); i += 2 }
                    "-template" -> { templateFile = nextValue(args, i, a); i += 2 }
                    "-ip" -> { ip = nextValue(args, i, a); i += 2 }
                    "-port" -> { port = nextInt(args, i, a); i += 2 }
                    "-com" -> { com = nextValue(args, i, a); i += 2 }
                    "-baudrate" -> { baudrate = nextInt(args, i, a); i += 2 }
                    "-start" -> { autoStart = true; i += 1 }
                    "-help" -> { help = true; i += 1 }
                    "-version" -> { version = true; i += 1 }
                    else -> throw IllegalArgumentException(
                        "unknown CLI argument: \"$a\". $USAGE",
                    )
                }
            }
            return PdaCliConfig(
                func = func,
                templateFile = templateFile,
                ip = ip,
                port = port,
                com = com,
                baudrate = baudrate,
                autoStart = autoStart,
                help = help,
                version = version,
            )
        }

        private fun nextValue(args: Array<String>, i: Int, flag: String): String {
            require(i + 1 < args.size) { "missing value for $flag. $USAGE" }
            return args[i + 1]
        }

        private fun nextInt(args: Array<String>, i: Int, flag: String): Int {
            val raw = nextValue(args, i, flag)
            return raw.toIntOrNull()
                ?: throw IllegalArgumentException(
                    "$flag expects a number, got \"$raw\". $USAGE",
                )
        }
    }
}
