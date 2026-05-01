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
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.AppServices
import cross.pda.app.logs.LogLevel
import cross.pda.storage.ProxyPageParam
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
    var mode by remember { mutableStateOf("tap") }
    var filter by remember { mutableStateOf("all") }
    var activeConn by remember { mutableStateOf(0) }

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

    Column(Modifier.fillMaxSize().background(c.bg)) {
        PdaToolbar(
            title = "TCP Proxy",
            sub = "man-in-the-middle for 8583/NAC traffic",
            trailing = {
                PdaBtn(
                    label = "Stop",
                    onClick = { onLog(LogLevel.INFO, "Proxy: Stop") },
                    size = PdaBtnSize.Small,
                    leadingIcon = { Icon(Icons.Outlined.Stop, null, Modifier.size(12.dp)) },
                )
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
                PROXY_CONNECTIONS.forEachIndexed { idx, conn ->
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
                PanelHeader(
                    title = "Wire log",
                    label = "${PROXY_LOG.size} packets",
                    rightContent = {
                        PdaSeg(
                            selected = filter,
                            options = segOptions("all", "tx", "rx", "err"),
                            onSelect = { filter = it },
                            height = 24.dp,
                        )
                        PdaBtn(
                            label = "Clear",
                            onClick = {},
                            size = PdaBtnSize.Small,
                            leadingIcon = { Icon(Icons.Outlined.Delete, null, Modifier.size(12.dp)) },
                        )
                    },
                )
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f).background(c.surface),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp, horizontal = 14.dp),
                ) {
                    items(PROXY_LOG.size) { i ->
                        val (t, lvl, msg) = PROXY_LOG[i]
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

private val PROXY_CONNECTIONS = emptyList<Pair<String, String>>()

private val PROXY_LOG = emptyList<Triple<String, String, String>>()
