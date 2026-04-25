package cross.pda.app.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreditCard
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import cross.pda.app.ui.components.PdaSectionTitle
import cross.pda.app.ui.components.PdaTag
import cross.pda.app.ui.components.PdaTagKind
import cross.pda.app.ui.components.PdaTextArea
import cross.pda.app.ui.components.PdaTextField
import cross.pda.app.ui.components.PdaToolbar
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts

/**
 * Icc tab — translation of `screens-b.jsx :: IccScreen`.
 *
 * Layout:
 *  * Toolbar with title + Card present pill + Send APDU button.
 *  * 270dp readers sidebar with Quick AIDs rail.
 *  * Main APDU exchange column showing 5 stacked cards with tx/rx hex rows.
 *  * 320dp details column (ATR / Card info / Compose form).
 */
@Composable
fun IccPage(onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()

    var activeReader by remember { mutableStateOf(0) }
    var cls by remember { mutableStateOf("") }
    var ins by remember { mutableStateOf("") }
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    var data by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        PdaToolbar(
            title = "Smart Card · APDU",
            sub = "javax.smartcardio",
            trailing = {
                PdaBtn(
                    label = "Send APDU",
                    onClick = { onLog(LogLevel.INFO, "Icc: Send APDU") },
                    size = PdaBtnSize.Small,
                    variant = PdaBtnVariant.Primary,
                    leadingIcon = { Icon(Icons.Outlined.Send, null, Modifier.size(12.dp)) },
                )
            },
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            // ─── Readers sidebar ────────────────────────────────
            val sideScroll = rememberScrollState()
            Column(
                Modifier
                    .width(270.dp)
                    .fillMaxHeight()
                    .background(c.surface)
                    .verticalScroll(sideScroll)
                    .padding(16.dp),
            ) {
                PdaSectionTitle("Readers")
                ICC_READERS.forEachIndexed { idx, reader ->
                    ReaderRailItem(
                        name = reader.first,
                        sub = reader.second,
                        active = idx == activeReader,
                        onClick = { activeReader = idx },
                    )
                }
                Spacer(Modifier.height(8.dp))
                PdaSectionTitle("Quick AIDs")
                ICC_AIDS.forEach { aid ->
                    QuickAidItem(text = aid)
                }
            }
            // 1px divider
            Box(Modifier.fillMaxHeight().width(1.dp).background(c.hairline))
            // ─── APDU exchange column ───────────────────────────
            Column(Modifier.weight(1f).fillMaxHeight()) {
                ApduPanelHeader(
                    title = "APDU exchange",
                    label = "${ICC_APDU.size} commands",
                )
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f).background(c.bg),
                    contentPadding = PaddingValues(16.dp),
                ) {
                    items(ICC_APDU) { record ->
                        ApduCard(record)
                        Spacer(Modifier.height(14.dp))
                    }
                }
            }
            // 1px divider
            Box(Modifier.fillMaxHeight().width(1.dp).background(c.hairline))
            // ─── Details column ─────────────────────────────────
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
                DetailsSection(title = "ATR") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(c.surface2)
                            .border(1.dp, c.hairline, RoundedCornerShape(6.dp))
                            .padding(10.dp),
                    ) {
                        Text(
                            "",
                            fontFamily = pdaFonts().mono,
                            fontSize = 11.5f.sp,
                            color = c.ink2,
                        )
                    }
                }
                DetailsSection(title = "Card info") {
                    KvList(emptyList())
                }
                DetailsSection(title = "Compose") {
                    PdaField(label = "CLS / INS / P1 / P2") {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PdaTextField(
                                value = cls, onValueChange = { cls = it },
                                mono = true, modifier = Modifier.weight(1f),
                            )
                            PdaTextField(
                                value = ins, onValueChange = { ins = it },
                                mono = true, modifier = Modifier.weight(1f),
                            )
                            PdaTextField(
                                value = p1, onValueChange = { p1 = it },
                                mono = true, modifier = Modifier.weight(1f),
                            )
                            PdaTextField(
                                value = p2, onValueChange = { p2 = it },
                                mono = true, modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    PdaField(label = "Data") {
                        PdaTextArea(
                            value = data,
                            onValueChange = { data = it },
                            modifier = Modifier.fillMaxWidth().height(72.dp),
                            mono = true,
                            code = true,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    PdaBtn(
                        label = "Send",
                        onClick = { onLog(LogLevel.INFO, "Icc: Send (compose)") },
                        variant = PdaBtnVariant.Primary,
                        modifier = Modifier.fillMaxWidth(),
                        leadingIcon = { Icon(Icons.Outlined.Send, null, Modifier.size(13.dp)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderRailItem(
    name: String,
    sub: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val c = pdaColors()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) c.accentSoft else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            Icons.Outlined.CreditCard,
            contentDescription = null,
            tint = if (active) c.accent else c.ink3,
            modifier = Modifier.size(14.dp),
        )
        Column {
            Text(
                name,
                fontSize = 12.sp,
                color = if (active) c.accentText else c.ink2,
                fontWeight = FontWeight.Medium,
            )
            Text(sub, fontSize = 10.5f.sp, color = c.ink4)
        }
    }
}

@Composable
private fun QuickAidItem(text: String) {
    val c = pdaColors()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable { }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            fontSize = 11.sp,
            fontFamily = pdaFonts().mono,
            color = c.ink2,
        )
    }
}

@Composable
private fun ApduPanelHeader(title: String, label: String) {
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
private fun ApduCard(record: ApduRecord) {
    val c = pdaColors()
    val mono = pdaFonts().mono
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, c.hairline, RoundedCornerShape(8.dp)),
    ) {
        // Header
        Row(
            Modifier
                .fillMaxWidth()
                .background(c.surface2)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PdaTag("${record.cls} ${record.ins}", kind = PdaTagKind.Emv)
            Text(
                record.name,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = c.ink,
            )
            Spacer(Modifier.weight(1f))
            PdaPill(record.sw, kind = PdaPillKind.Green)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
        // tx row
        Row(
            Modifier
                .fillMaxWidth()
                .background(c.surface)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("→", color = c.accent, fontSize = 11.5f.sp, fontFamily = mono)
            Text(
                record.tx,
                modifier = Modifier.weight(1f),
                fontFamily = mono,
                fontSize = 11.5f.sp,
                color = c.ink2,
            )
        }
        // rx row
        Row(
            Modifier
                .fillMaxWidth()
                .background(c.surface2)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("←", color = c.green, fontSize = 11.5f.sp, fontFamily = mono)
            Text(
                record.rx,
                modifier = Modifier.weight(1f),
                fontFamily = mono,
                fontSize = 11.5f.sp,
                color = c.ink2,
            )
        }
    }
}

private data class ApduRecord(
    val cls: String,
    val ins: String,
    val name: String,
    val tx: String,
    val rx: String,
    val sw: String,
)

private val ICC_READERS = emptyList<Pair<String, String>>()

private val ICC_AIDS = emptyList<String>()

private val ICC_APDU = emptyList<ApduRecord>()
