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
    // First-launch bootstrap: open the user-data SQLite DB and, if
    // empty, import the bundled BMI.dmp + seed the EMV tag dictionary.
    // Bootstrap never throws — failures are logged via the printed
    // logger below and the UI still launches.
    runCatching {
        Database.open(AppBootstrap.defaultDatabasePath()).use { db ->
            AppBootstrap(
                database = db,
                dmpResource = AppBootstrap.bundledDmpResource(),
                log = { level: LogLevel, message: String ->
                    // Stdout logger — the in-app LogPanel is created
                    // later inside the Compose application; pre-UI
                    // bootstrap logs go to the console only.
                    println("[$level] $message")
                },
            ).runIfNeeded()
        }
    }.onFailure { t ->
        // Defensive: shouldn't happen since bootstrap swallows its own
        // errors, but Database.open could fail for unrelated reasons
        // (disk full, permissions). Log and continue — the UI still
        // boots so the user can investigate.
        println("[ERROR] Bootstrap pre-UI step failed: ${t.message}")
    }

    application {
        val windowState = rememberWindowState(size = DpSize(1280.dp, 800.dp))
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
            AppRoot(onExit = ::exitApplication)
        }
    }
}
