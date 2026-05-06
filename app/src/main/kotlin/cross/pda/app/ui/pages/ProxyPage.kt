package cross.pda.app.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cable
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.AppServices
import cross.pda.app.logs.LogLevel
import cross.pda.app.proxy.ProxyConfig
import cross.pda.app.proxy.ProxyEvent
import cross.pda.app.proxy.ProxyFlags
import cross.pda.app.proxy.ProxyForwarder
import cross.pda.storage.ProxyPageParam
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnSize
import cross.pda.app.ui.components.PdaField
import cross.pda.app.ui.components.PdaInputPrefix
import cross.pda.app.ui.components.PdaSectionTitle
import cross.pda.app.ui.components.PdaSeg
import cross.pda.app.ui.components.PdaSegOption
import cross.pda.app.ui.components.PdaToolbar
import cross.pda.app.ui.components.segOptions
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts

/**
 * Proxy tab — translation of `screens-b.jsx :: ProxyScreen`.
 *
 * Layout:
 *  * Top toolbar with title + Listening pill + Stop button.
 *  * Left 300dp sidebar: Listen / Forward inputs, Mode segmented control,
 *    Connections rail.
 *  * Right column: Wire log header + monospaced log lines (time / level / msg).
 */
@Composable
fun ProxyPage(services: AppServices, onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()

    // Active profile id drives the per-profile load on entry. Re-read on
    // every composition so a profile switch elsewhere in the app (Nac
    // tab's picker, import) hydrates this page on the next visit.
    val profileId = remember { services.activeProfileId() }

    var listenPort by remember { mutableStateOf("") }
    var forwardTo by remember { mutableStateOf("") }
    var forwardHost by remember { mutableStateOf("127.0.0.1") }
    var mode by remember { mutableStateOf("tap") }
    var filter by remember { mutableStateOf("all") }
    var activeConn by remember { mutableStateOf(0) }

    // Live wire log + connection rail entries fed by ProxyForwarder events.
    // Mutable state lists rebuild on every change which is fine for the
    // small expected volumes; if this grows to thousands of packets a
    // SnapshotStateList swap-on-clear pattern is the right next step.
    val wireLog = remember { mutableStateListOf<Triple<String, String, String>>() }
    val connectionRail = remember { mutableStateListOf<Pair<String, String>>() }

    // Live forwarder lifecycle. `null` = stopped; non-null = running.
    // Held outside DisposableEffect so the Stop button can call stop()
    // without re-running the effect.
    var forwarder by remember { mutableStateOf<ProxyForwarder?>(null) }
    var listening by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    // Tear the forwarder down when the user navigates away from the
    // Proxy tab. Mirrors NacServerController.stop() ergonomics.
    DisposableEffect(Unit) {
        onDispose {
            val running = forwarder
            if (running != null) {
                coroutineScope.launch { running.stop() }
            }
        }
    }

    // Hydrate Listen on / Forward to from t_paramitem (page=5) on first
    // composition for this profile. Missing rows fall through the DAO's
    // Snapshot defaults so a fresh profile shows empty inputs (port 0 is
    // treated as "unset" — matches NacPage's tcpPort handling).
    LaunchedEffect(profileId) {
        profileId?.let { pid ->
            runCatching { services.proxyPageParamDao.load(pid) }
                .onSuccess { snap ->
                    listenPort = if (snap.leftTcpPort > 0) snap.leftTcpPort.toString() else ""
                    forwardTo = if (snap.rightServerPort > 0) snap.rightServerPort.toString() else ""
                }
                .onFailure {
                    onLog(LogLevel.WARN, "Proxy load page state failed: ${it.message}")
                }
        }
    }

    // Single-key persistence helper. Mirrors NacPage.persistSingle so a
    // single edit writes only one row. Failures degrade to a WARN log so
    // a transient DB hiccup doesn't drop the in-memory state — the next
    // save overwrites whatever stale row remains.
    fun persistSingle(name: String, value: String) {
        profileId?.let { pid ->
            runCatching { services.proxyPageParamDao.setSingle(pid, name, value) }
                .onFailure { onLog(LogLevel.WARN, "Proxy persist $name failed: ${it.message}") }
        }
    }

    // Coerce a free-form text input into the on-disk int form. Empty /
    // non-numeric inputs persist as `"0"` (the "unconfigured" sentinel
    // shared with [NacPageParam.Snapshot.tcpPort]). Negative values
    // collapse to `0` too — port 0 is the only meaningful "unset" value
    // here; the RS232 -1 convention belongs to a different field.
    fun persistPort(name: String, raw: String) {
        val n = raw.trim().toIntOrNull()?.takeIf { it >= 0 } ?: 0
        persistSingle(name, n.toString())
    }

    /** Append one line to the wire log; UI re-composes for free. */
    fun appendWire(level: String, msg: String) {
        val ts = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        wireLog.add(Triple(ts, level, msg))
        if (wireLog.size > 1_000) wireLog.removeAt(0)
    }

    /**
     * Format an opaque chunk for the wire log. Short chunks render
     * verbatim (printable bytes only); larger ones collapse to a hex
     * preview so a 1KB blob doesn't blow out the UI.
     */
    fun formatChunk(bytes: ByteArray): String {
        val previewLen = minOf(bytes.size, 32)
        val hex = bytes.copyOf(previewLen).joinToString("") { "%02X".format(it) }
        val tail = if (bytes.size > previewLen) "… (${bytes.size}B)" else " (${bytes.size}B)"
        return "$hex$tail"
    }

    /** Build a [ProxyConfig] from the currently persisted snapshot + UI inputs. */
    fun buildConfig(snap: ProxyPageParam.Snapshot): ProxyConfig? {
        val left = listenPort.trim().toIntOrNull()?.takeIf { it in 1..65_535 } ?: return null
        val right = forwardTo.trim().toIntOrNull()?.takeIf { it in 1..65_535 } ?: return null
        return ProxyConfig(
            leftListenPort = left,
            rightHost = forwardHost.ifBlank { "127.0.0.1" },
            rightPort = right,
            flags = ProxyFlags(
                checkBitmap = snap.checkBitmap,
                isLeftNoRsp = snap.isLeftNoRsp,
                leftBcdLength = snap.leftBcdLength,
                leftIsNacFormat = snap.leftIsNacFormat,
                leftNoLength = snap.leftNoLength,
                leftNoRsp = snap.leftNoRsp,
                leftSkipLength = snap.leftSkipLength,
                rightBcdLength = snap.rightBcdLength,
                rightCloseAfterRecv = snap.rightCloseAfterRecv,
                rightNoLength = snap.rightNoLength,
            ),
        )
    }

    /** Start the forwarder. Idempotent — second click is a no-op. */
    fun startForwarder() {
        if (forwarder != null) return
        val pid = profileId
        val snap = if (pid != null) {
            runCatching { services.proxyPageParamDao.load(pid) }.getOrDefault(ProxyPageParam.Snapshot())
        } else {
            ProxyPageParam.Snapshot()
        }
        val cfg = buildConfig(snap)
        if (cfg == null) {
            onLog(LogLevel.WARN, "Proxy: set Listen + Forward port (1..65535) before Start")
            return
        }
        val fwd = ProxyForwarder(cfg)
        forwarder = fwd
        coroutineScope.launch {
            fwd.events.collect { evt ->
                when (evt) {
                    is ProxyEvent.Listening -> {
                        listening = true
                        appendWire("info", "listening on ${evt.port} → ${cfg.rightHost}:${cfg.rightPort}")
                    }
                    is ProxyEvent.ClientConnected -> {
                        appendWire("info", "client connected: ${evt.remote}")
                        if (connectionRail.none { it.first == evt.remote }) {
                            connectionRail.add(evt.remote to "active")
                        }
                    }
                    is ProxyEvent.L2R -> appendWire("tx", "L→R ${formatChunk(evt.bytes)}")
                    is ProxyEvent.R2L -> appendWire("rx", "R→L ${formatChunk(evt.bytes)}")
                    is ProxyEvent.Error -> appendWire("err", evt.msg)
                    is ProxyEvent.Stopped -> {
                        listening = false
                        appendWire("info", "stopped")
                    }
                }
            }
        }
        coroutineScope.launch {
            runCatching { fwd.start() }.onFailure {
                appendWire("err", "start failed: ${it.message}")
                onLog(LogLevel.WARN, "Proxy start failed: ${it.message}")
            }
        }
    }

    /** Stop the forwarder. Safe when not running. */
    fun stopForwarder() {
        val running = forwarder ?: return
        forwarder = null
        coroutineScope.launch { runCatching { running.stop() } }
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        PdaToolbar(
            title = "TCP Proxy",
            sub = if (listening) "listening on $listenPort → ${forwardHost}:$forwardTo" else "man-in-the-middle for 8583/NAC traffic",
            trailing = {
                if (listening) {
                    PdaBtn(
                        label = "Stop",
                        onClick = { stopForwarder() },
                        size = PdaBtnSize.Small,
                        leadingIcon = { Icon(Icons.Outlined.Stop, null, Modifier.size(12.dp)) },
                    )
                } else {
                    PdaBtn(
                        label = "Start",
                        onClick = { startForwarder() },
                        size = PdaBtnSize.Small,
                        leadingIcon = { Icon(Icons.Outlined.PlayArrow, null, Modifier.size(12.dp)) },
                    )
                }
            },
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            // Sidebar -------------------------------------------------------
            Column(
                Modifier
                    .width(300.dp)
                    .fillMaxHeight()
                    .background(c.surface)
                    .padding(18.dp),
            ) {
                PdaField(label = "Listen on") {
                    PdaInputPrefix(
                        prefix = "0.0.0.0",
                        value = listenPort,
                        onValueChange = {
                            listenPort = it
                            persistPort(ProxyPageParam.Key.LEFT_TCP_PORT, it)
                        },
                    )
                }
                Spacer(Modifier.height(12.dp))
                PdaField(label = "Forward to") {
                    PdaInputPrefix(
                        prefix = "tcp://",
                        value = forwardTo,
                        onValueChange = {
                            forwardTo = it
                            persistPort(ProxyPageParam.Key.RIGHT_SERVER_PORT, it)
                        },
                    )
                }
                Spacer(Modifier.height(14.dp))
                PdaField(label = "Mode") {
                    PdaSeg(
                        selected = mode,
                        options = listOf(
                            PdaSegOption.of("tap", "Tap"),
                            PdaSegOption.of("edit", "Edit"),
                            PdaSegOption.of("replay", "Replay"),
                        ),
                        onSelect = { mode = it },
                    )
                }
                Spacer(Modifier.height(14.dp))
                PdaSectionTitle("Connections")
                connectionRail.forEachIndexed { idx, conn ->
                    ConnectionRailItem(
                        text = conn.first,
                        meta = conn.second,
                        active = idx == activeConn,
                        onClick = { activeConn = idx },
                    )
                }
            }
            // 1px divider -----------------------------------------------
            Box(Modifier.fillMaxHeight().width(1.dp).background(c.hairline))
            // Wire log column -----------------------------------------------
            Column(Modifier.weight(1f).fillMaxHeight()) {
                val filteredLog = if (filter == "all") wireLog else wireLog.filter { it.second == filter }
                PanelHeader(
                    title = "Wire log",
                    label = "${filteredLog.size} packets",
                    rightContent = {
                        PdaSeg(
                            selected = filter,
                            options = segOptions("all", "tx", "rx", "err"),
                            onSelect = { filter = it },
                            height = 24.dp,
                        )
                        PdaBtn(
                            label = "Clear",
                            onClick = { wireLog.clear() },
                            size = PdaBtnSize.Small,
                            leadingIcon = { Icon(Icons.Outlined.Delete, null, Modifier.size(12.dp)) },
                        )
                    },
                )
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f).background(c.surface),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp, horizontal = 14.dp),
                ) {
                    items(filteredLog.size) { i ->
                        val (t, lvl, msg) = filteredLog[i]
                        ProxyLogLine(time = t, level = lvl, message = msg)
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionRailItem(
    text: String,
    meta: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val c = pdaColors()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            Icons.Outlined.Cable,
            contentDescription = null,
            tint = if (active) c.accent else c.ink3,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = text,
            fontSize = 12.sp,
            fontFamily = pdaFonts().mono,
            color = if (active) c.accentText else c.ink2,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.weight(1f))
        Text(meta, fontSize = 10.5f.sp, color = c.ink4)
    }
}

@Composable
private fun PanelHeader(
    title: String,
    label: String,
    rightContent: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val c = pdaColors()
    Row(
        Modifier
            .fillMaxWidth()
            .height(38.dp)
            .background(c.surface)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.ink2)
        Text(label, fontSize = 12.sp, color = c.ink3, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        rightContent()
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
}

@Composable
private fun ProxyLogLine(time: String, level: String, message: String) {
    val c = pdaColors()
    val mono = pdaFonts().mono
    val lvlColor = when (level) {
        "tx" -> c.accent
        "rx" -> c.green
        "err" -> c.red
        else -> c.ink3
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 1.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            time,
            modifier = Modifier.width(72.dp),
            fontSize = 11.5f.sp,
            fontFamily = mono,
            color = c.ink4,
            lineHeight = (11.5f * 1.7f).sp,
        )
        Text(
            level.uppercase(),
            modifier = Modifier.width(56.dp).padding(end = 8.dp),
            fontSize = 11.5f.sp,
            fontFamily = mono,
            color = lvlColor,
            fontWeight = FontWeight.SemiBold,
            lineHeight = (11.5f * 1.7f).sp,
        )
        Text(
            message,
            modifier = Modifier.fillMaxWidth(),
            fontSize = 11.5f.sp,
            fontFamily = mono,
            color = c.ink2,
            lineHeight = (11.5f * 1.7f).sp,
        )
    }
}

