package cross.pda.app

import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.res.useResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import cross.pda.app.bootstrap.AppBootstrap
import cross.pda.app.bootstrap.PdaCliConfig
import cross.pda.app.logs.LogLevel
import cross.pda.storage.Database
import kotlin.system.exitProcess

private const val PDA_CROSS_VERSION = "0.1.0"

fun main(args: Array<String>) {
    // Parse V11-aligned CLI args (-func/-template/-ip/-port/-com/-baudrate/
    // -start/-help/-version). Unknown flags fail fast with a USAGE banner.
    val cli: PdaCliConfig = try {
        PdaCliConfig.parse(args)
    } catch (ex: IllegalArgumentException) {
        System.err.println(ex.message)
        exitProcess(2)
    }

    if (cli.help) {
        println(PdaCliConfig.USAGE)
        exitProcess(0)
    }
    if (cli.version) {
        println("pda-cross $PDA_CROSS_VERSION")
        exitProcess(0)
    }

    // Open the user-data SQLite DB once and keep it alive for the entire
    // UI lifetime. Bootstrap (first-launch BMI.dmp import + EMV/ICC seed
    // tables) runs against this same connection — see AppBootstrap.
    val database: Database = try {
        Database.open(AppBootstrap.defaultDatabasePath())
    } catch (t: Throwable) {
        // Disk full / permission denied / locked file: log and rethrow.
        // We can't run the UI without a database (every tab depends on
        // DAO-backed services).
        println("[ERROR] Failed to open database: ${t.message}")
        throw t
    }

    runCatching {
        AppBootstrap(
            database = database,
            dmpResource = AppBootstrap.bundledDmpResource(),
            log = { level: LogLevel, message: String ->
                // Stdout logger — the in-app LogPanel is created later
                // inside the Compose application; pre-UI bootstrap logs
                // go to the console only.
                println("[$level] $message")
            },
        ).runIfNeeded()
    }.onFailure { t ->
        // Defensive: bootstrap is documented as never-throws, but a
        // surprise (e.g. bundled resource missing on a partial build)
        // shouldn't tear down the UI. Log and continue.
        println("[ERROR] Bootstrap pre-UI step failed: ${t.message}")
    }

    val services = AppServices(database, cli)

    try {
        application {
            val windowState = rememberWindowState(size = DpSize(1280.dp, 900.dp))
            val appIcon = remember {
                runCatching {
                    useResource("icons/app-icon.png") { BitmapPainter(loadImageBitmap(it)) }
                }.getOrNull()
            }
            Window(
                onCloseRequest = ::exitApplication,
                title = "PDA Cross",
                state = windowState,
                icon = appIcon,
            ) {
                AppRoot(services = services, onExit = ::exitApplication)
            }
        }
    } finally {
        // Releases the SQLite connection regardless of how the Compose
        // application exits (normal close, exception, JVM shutdown).
        services.close()
    }
}
