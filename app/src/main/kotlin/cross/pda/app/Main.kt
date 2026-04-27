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
import cross.pda.app.logs.LogLevel
import cross.pda.storage.Database

fun main() {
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

    val services = AppServices(database)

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
