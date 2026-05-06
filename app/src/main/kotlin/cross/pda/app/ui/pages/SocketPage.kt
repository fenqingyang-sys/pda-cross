package cross.pda.app.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cable
import androidx.compose.material.icons.outlined.Send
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.AppServices
import cross.pda.app.logs.LogLevel
import cross.pda.app.socket.AutoReplyMode
import cross.pda.app.socket.SocketClientRuntime
import cross.pda.app.socket.SocketConfig
import cross.pda.app.socket.SocketEvent
import cross.pda.app.socket.SocketTransport
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnSize
import cross.pda.app.ui.components.PdaBtnVariant
import cross.pda.app.ui.components.PdaField
import cross.pda.app.ui.components.PdaSeg
import cross.pda.app.ui.components.PdaSegOption
import cross.pda.app.ui.components.PdaTextArea
import cross.pda.app.ui.components.PdaTextField
import cross.pda.app.ui.components.PdaToolbar
import cross.pda.app.ui.components.segOptions
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts
import cross.pda.storage.SocketPageParam
import kotlinx.coroutines.launch

/**
 * Socket tab — translation of `screens-b.jsx :: SocketScreen`.
 *
 * Layout:
 *  * Toolbar with title + tcp/udp/tls seg + Connected pill + Send button.
 *  * 320dp settings sidebar (Host/Port, Length prefix, Auto-reply, Disconnect).
 *  * Stream column (header + log + textarea editor footer).
 *  * 320dp details column (Stats KV, Frame note).
 *
 * V11 wiring: the bottom Connect/Disconnect button + toolbar Send drive
 * a real [SocketClientRuntime]. Each connect creates a fresh runtime so
 * the read/write coroutines are bound to that connection's lifetime;
 * disconnect cancels them and the next connect spins up a clean instance.
 */
@Composable
fun SocketPage(services: AppServices, onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()

    // Active profile drives per-paramId persistence in t_paramitem (page=6).
    // Mirrors NacPage / IccPage hydration so a profile import / switch
    // re-hydrates the user-visible chips/fields. Snapshot defaults
    // ("tcp" / "" / "" / "2b" / "off") match the previous hard-coded
    // baseline so first-launch behaviour is unchanged.
    val profileId = remember { services.activeProfileId() }

    var protocol by remember { mutableStateOf("tcp") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var lenPrefix by remember { mutableStateOf("2b") }
    var autoReply by remember { mutableStateOf("off") }
    var draft by remember { mutableStateOf("") }

    // F19 Socket Client runtime — created per Connect, dropped on
    // Disconnect. `runtime` is the only source of truth for the
    // connection-state pill; isConnected is rolled up from it on each
    // event. The streamLines list feeds the Stream panel in arrival
    // order (oldest first; most recent at the bottom).
    val scope = rememberCoroutineScope()
    var runtime by remember { mutableStateOf<SocketClientRuntime?>(null) }
    var isConnected by remember { mutableStateOf(false) }
    val streamLines = remember { mutableStateListOf<Triple<String, String, String>>() }

    // Tear down any live runtime if the user navigates away mid-connection
    // so we don't leak the read coroutine + socket fd. Mirrors NacPage's
    // controller.stop() lifecycle.
    DisposableEffect(Unit) {
        onDispose { runtime?.shutdown() }
    }

    // Single-key persistence helper. Called from each chip / TextField
    // onChange so a single edit writes only one row. Failures degrade
    // to a WARN log so a transient DB hiccup doesn't drop the in-memory
    // state — the next save overwrites whatever stale row remains.
    fun persistSingle(name: String, value: String) {
        profileId?.let { pid ->
            runCatching { services.socketPageParamDao.setSingle(pid, name, value) }
                .onFailure { onLog(LogLevel.WARN, "Socket persist $name failed: ${it.message}") }
        }
    }

    // Hex-string -> bytes parser. Mirrors the codec page convention:
    // any non-hex char is silently dropped (so the user can paste
    // wireshark-style "0x10 0x20" or "10 20"). Returns null on a leftover
    // odd nibble so a typing user doesn't accidentally truncate.
    fun parseHexBytes(s: String): ByteArray? {
        val cleaned = s.filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        if (cleaned.length % 2 != 0) return null
        return runCatching {
            ByteArray(cleaned.length / 2) { i ->
                cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        }.getOrNull()
    }

    fun bytesPreview(b: ByteArray): String =
        b.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    // Subscribes to the runtime's events SharedFlow on a dedicated
    // coroutine and routes each event to the in-page log + Stream
    // panel. Cancelled implicitly when `runtime` changes (LaunchedEffect
    // re-keys on the runtime instance).
    LaunchedEffect(runtime) {
        val rt = runtime ?: return@LaunchedEffect
        rt.events.collect { ev ->
            when (ev) {
                is SocketEvent.Connected -> {
                    isConnected = true
                    streamLines.add(Triple("c", "CONN", ev.remote))
                    onLog(LogLevel.INFO, "Socket connected ${ev.remote}")
                }
                is SocketEvent.Sent -> {
                    streamLines.add(Triple("t", "TX", bytesPreview(ev.bytes)))
                }
                is SocketEvent.Received -> {
                    streamLines.add(Triple("r", "RX", bytesPreview(ev.bytes)))
                }
                is SocketEvent.Error -> {
                    streamLines.add(Triple("e", "ERR", ev.message))
                    onLog(LogLevel.WARN, "Socket error: ${ev.message}")
                }
                SocketEvent.Disconnected -> {
                    isConnected = false
                    streamLines.add(Triple("c", "DISC", ""))
                    onLog(LogLevel.INFO, "Socket disconnected")
                }
            }
        }
    }

    // On profile change, pull the persisted snapshot for that paramId
    // from t_paramitem (page=6) and inject it into the UI state. New
    // profiles (no rows yet) get the Snapshot defaults so the initial
    // chip layout matches the previous hard-coded baseline.
    LaunchedEffect(profileId) {
        profileId?.let { pid ->
            runCatching { services.socketPageParamDao.load(pid) }
                .onSuccess { snap ->
                    protocol = snap.protocol
                    host = snap.serverIp
                    port = if (snap.serverPort > 0) snap.serverPort.toString() else ""
                    lenPrefix = snap.lengthPrefix
                    autoReply = snap.autoReply
                }
                .onFailure {
                    onLog(LogLevel.WARN, "Socket load page state failed: ${it.message}")
                }
        }
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        PdaToolbar(
            title = "Socket Debugger",
            sub = "TCP / UDP client + listener",
            leading = {
                PdaSeg(
                    selected = protocol,
                    options = segOptions("tcp", "udp", "tls"),
                    onSelect = {
                        protocol = it
                        persistSingle(SocketPageParam.Key.PROTOCOL, it)
                    },
                )
            },
            trailing = {
                PdaBtn(
                    label = "Send",
                    onClick = {
                        val rt = runtime
                        if (rt == null || !isConnected) {
                            onLog(LogLevel.WARN, "Socket: not connected")
                            return@PdaBtn
                        }
                        val bytes = parseHexBytes(draft)
                        if (bytes == null) {
                            onLog(LogLevel.WARN, "Socket: invalid hex payload")
                            return@PdaBtn
                        }
                        scope.launch { rt.send(bytes) }
                    },
                    size = PdaBtnSize.Small,
                    variant = PdaBtnVariant.Primary,
                    leadingIcon = { Icon(Icons.Outlined.Send, null, Modifier.size(12.dp)) },
                )
            },
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            // ─── Settings sidebar ─────────────────────────────────────
            val sideScroll = rememberScrollState()
            Column(
                Modifier
                    .width(320.dp)
                    .fillMaxHeight()
                    .background(c.surface)
                    .verticalScroll(sideScroll)
                    .padding(18.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PdaField(label = "Host", modifier = Modifier.weight(1f)) {
                        PdaTextField(
                            value = host,
                            onValueChange = {
                                host = it
                                persistSingle(SocketPageParam.Key.SERVER_IP, it)
                            },
                            mono = true,
                        )
                    }
                    PdaField(label = "Port", modifier = Modifier.width(96.dp)) {
                        PdaTextField(
                            value = port,
                            onValueChange = {
                                port = it
                                // Blank persists as 0 (Snapshot's "unconfigured" sentinel);
                                // unparseable values do not touch the row so a transient
                                // half-typed string can't poison the on-disk port.
                                val parsed = it.trim().toIntOrNull()
                                if (it.isBlank()) {
                                    persistSingle(SocketPageParam.Key.SERVER_PORT, "0")
                                } else if (parsed != null) {
                                    persistSingle(SocketPageParam.Key.SERVER_PORT, parsed.toString())
                                }
                            },
                            mono = true,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                PdaField(label = "Length prefix") {
                    PdaSeg(
                        selected = lenPrefix,
                        options = listOf(
                            PdaSegOption.of("none", "None"),
                            PdaSegOption.of("2b", "2 BE"),
                            PdaSegOption.of("4b", "4 BE"),
                            PdaSegOption.of("asc", "ASCII"),
                        ),
                        onSelect = {
                            lenPrefix = it
                            persistSingle(SocketPageParam.Key.LENGTH_PREFIX, it)
                        },
                    )
                }
                Spacer(Modifier.height(12.dp))
                PdaField(label = "Auto-reply") {
                    PdaSeg(
                        selected = autoReply,
                        options = segOptions("off", "echo", "script"),
                        onSelect = {
                            autoReply = it
                            persistSingle(SocketPageParam.Key.AUTO_REPLY, it)
                        },
                    )
                }
                Spacer(Modifier.height(18.dp))
                PdaBtn(
                    label = if (isConnected) "Disconnect" else "Connect",
                    onClick = {
                        val rt = runtime
                        if (rt != null && isConnected) {
                            scope.launch { rt.close() }
                            return@PdaBtn
                        }
                        val parsedPort = port.trim().toIntOrNull()
                        if (host.isBlank() || parsedPort == null || parsedPort !in 1..65_535) {
                            onLog(LogLevel.WARN, "Socket: host/port required")
                            return@PdaBtn
                        }
                        val transport = when (protocol) {
                            "udp" -> SocketTransport.Udp
                            "tls" -> SocketTransport.Tls()
                            else -> SocketTransport.Tcp
                        }
                        val replyMode = when (autoReply) {
                            "echo" -> AutoReplyMode.Echo
                            // Script mode is wired through the runtime API but
                            // there's no UI yet for the user to supply a handler.
                            // Defaulting to Off here keeps the chip honest while
                            // the script editor is still pending; a follow-up PR
                            // will surface a small Kotlin/JS expression box.
                            "script" -> AutoReplyMode.Off
                            else -> AutoReplyMode.Off
                        }
                        // Drop any stale runtime so we don't leak its scope
                        // when the user reconnects from a previous session.
                        runtime?.shutdown()
                        val fresh = SocketClientRuntime(
                            SocketConfig(
                                host = host.trim(),
                                port = parsedPort,
                                transport = transport,
                                autoReply = replyMode,
                            ),
                        )
                        runtime = fresh
                        scope.launch { fresh.connect() }
                    },
                    size = PdaBtnSize.Large,
                    modifier = Modifier.fillMaxWidth(),
                    leadingIcon = { Icon(Icons.Outlined.Cable, null, Modifier.size(13.dp)) },
                )
            }
            // 1px divider
            Box(Modifier.fillMaxHeight().width(1.dp).background(c.hairline))
            // ─── Stream column ────────────────────────────────────────
            Column(Modifier.weight(1f).fillMaxHeight()) {
                StreamPanelHeader(title = "Stream", label = "duplex")
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f).background(c.surface),
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = 14.dp),
                ) {
                    items(streamLines.size) { i ->
                        val (kind, label, body) = streamLines[i]
                        StreamLine(time = "", kind = kind, label = label, body = body)
                    }
                }
                // Bottom editor
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(c.surface)
                        .padding(12.dp),
                ) {
                    PdaTextArea(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 70.dp),
                        mono = true,
                        code = true,
                    )
                }
            }
            // 1px divider
            Box(Modifier.fillMaxHeight().width(1.dp).background(c.hairline))
            // ─── Details column ───────────────────────────────────────
            val detailsScroll = rememberScrollState()
            Column(
                Modifier
                    .width(320.dp)
                    .fillMaxHeight()
                    .background(c.surface)
                    .verticalScroll(detailsScroll)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                DetailsSection(title = "Stats") {
                    KvList(
                        listOf(
                            "Up" to "",
                            "TX" to "",
                            "RX" to "",
                            "RTT (avg)" to "",
                            "Errors" to "",
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamPanelHeader(title: String, label: String) {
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
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
}

@Composable
private fun StreamLine(time: String, kind: String, label: String, body: String) {
    val c = pdaColors()
    val mono = pdaFonts().mono
    val color = if (kind == "t") c.accent else c.green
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
            label,
            modifier = Modifier.width(56.dp).padding(end = 8.dp),
            fontSize = 11.5f.sp,
            fontFamily = mono,
            color = color,
            fontWeight = FontWeight.SemiBold,
            lineHeight = (11.5f * 1.7f).sp,
        )
        Text(
            body,
            modifier = Modifier.fillMaxWidth(),
            fontSize = 11.5f.sp,
            fontFamily = mono,
            color = c.ink2,
            lineHeight = (11.5f * 1.7f).sp,
        )
    }
}

@Composable
internal fun DetailsSection(title: String, content: @Composable () -> Unit) {
    val c = pdaColors()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title.uppercase(),
            color = c.ink2,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.05f.sp,
        )
        content()
    }
}

@Composable
internal fun KvList(items: List<Pair<String, String>>) {
    val c = pdaColors()
    val mono = pdaFonts().mono
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (k, v) ->
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    k,
                    modifier = Modifier.width(110.dp),
                    fontSize = 12.sp,
                    color = c.ink3,
                )
                Text(
                    v,
                    modifier = Modifier.weight(1f),
                    fontSize = 11.5f.sp,
                    color = c.ink,
                    fontFamily = mono,
                )
            }
        }
    }
}
