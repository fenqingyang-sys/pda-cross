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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cable
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.logs.LogLevel
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnSize
import cross.pda.app.ui.components.PdaBtnVariant
import cross.pda.app.ui.components.PdaField
import cross.pda.app.ui.components.PdaPill
import cross.pda.app.ui.components.PdaPillKind
import cross.pda.app.ui.components.PdaSeg
import cross.pda.app.ui.components.PdaSegOption
import cross.pda.app.ui.components.PdaTextArea
import cross.pda.app.ui.components.PdaTextField
import cross.pda.app.ui.components.PdaToolbar
import cross.pda.app.ui.components.segOptions
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts

/**
 * Socket tab — translation of `screens-b.jsx :: SocketScreen`.
 *
 * Layout:
 *  * Toolbar with title + tcp/udp/tls seg + Connected pill + Send button.
 *  * 320dp settings sidebar (Host/Port, Length prefix, Auto-reply, Disconnect).
 *  * Stream column (header + log + textarea editor footer).
 *  * 320dp details column (Stats KV, Frame note).
 */
@Composable
fun SocketPage(onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()

    var protocol by remember { mutableStateOf("tcp") }
    var host by remember { mutableStateOf("10.21.0.4") }
    var port by remember { mutableStateOf("8583") }
    var lenPrefix by remember { mutableStateOf("2b") }
    var autoReply by remember { mutableStateOf("off") }
    var draft by remember { mutableStateOf("60 00 00 00 00 08 00 22 3C 44 81 28 E0 9A 00…") }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        PdaToolbar(
            title = "Socket Debugger",
            sub = "TCP / UDP client + listener",
            leading = {
                PdaSeg(
                    selected = protocol,
                    options = segOptions("tcp", "udp", "tls"),
                    onSelect = { protocol = it },
                )
            },
            trailing = {
                PdaPill("Connected", kind = PdaPillKind.Green, showDot = true)
                PdaBtn(
                    label = "Send",
                    onClick = { onLog(LogLevel.INFO, "Socket: Send") },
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
                        PdaTextField(value = host, onValueChange = { host = it }, mono = true)
                    }
                    PdaField(label = "Port", modifier = Modifier.width(96.dp)) {
                        PdaTextField(value = port, onValueChange = { port = it }, mono = true)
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
                        onSelect = { lenPrefix = it },
                    )
                }
                Spacer(Modifier.height(12.dp))
                PdaField(label = "Auto-reply") {
                    PdaSeg(
                        selected = autoReply,
                        options = segOptions("off", "echo", "script"),
                        onSelect = { autoReply = it },
                    )
                }
                Spacer(Modifier.height(18.dp))
                PdaBtn(
                    label = "Disconnect",
                    onClick = { onLog(LogLevel.INFO, "Socket: Disconnect") },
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
                    items(SOCKET_STREAM.size) { i ->
                        val (kind, label, body) = SOCKET_STREAM[i]
                        StreamLine(time = "14:31:0$i", kind = kind, label = label, body = body)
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
                            "Up" to "00:14:22",
                            "TX" to "312 packets · 48.2 KB",
                            "RX" to "309 packets · 19.1 KB",
                            "RTT (avg)" to "14ms",
                            "Errors" to "0",
                        ),
                    )
                }
                DetailsSection(title = "Frame") {
                    Text(
                        "2-byte big-endian length prefix detected. Each TX frame is auto-prefixed with its body length.",
                        fontSize = 11.5f.sp,
                        color = c.ink3,
                        lineHeight = (11.5f * 1.55f).sp,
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

private val SOCKET_STREAM = listOf(
    Triple("t", "→ TX", "00 A4   60 00 00 00 00 02 00 72 3C 44 81 28 E0 9A 00 …"),
    Triple("r", "← RX", "00 3E   60 00 00 00 00 02 10 30 3C 44 81 08 C0 80 02 …"),
    Triple("t", "→ TX", "00 4A   60 00 00 00 00 08 00 22 3C 44 81 28 E0 9A 00 …"),
    Triple("r", "← RX", "00 4A   60 00 00 00 00 08 10 22 3C 44 81 28 E0 9A 00 …"),
)
