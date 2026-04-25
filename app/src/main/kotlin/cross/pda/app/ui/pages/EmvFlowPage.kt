package cross.pda.app.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import cross.pda.app.ui.components.PdaPill
import cross.pda.app.ui.components.PdaPillKind
import cross.pda.app.ui.components.PdaSectionTitle
import cross.pda.app.ui.components.PdaToolbar
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts

/**
 * EMV flow simulator tab — translation of `screens-b.jsx :: EmvFlowScreen`.
 *
 * Layout:
 *  * Toolbar with title + Restart / Run all buttons.
 *  * 340dp steps sidebar — 12 numbered/check circles + name + sub.
 *  * Main step detail column — CVM List table, APDU exchange, TVR pills.
 *  * 360dp trace details column — Transaction KV, Card KV, Decision tree.
 */
@Composable
fun EmvFlowPage(onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()
    Column(Modifier.fillMaxSize().background(c.bg)) {
        PdaToolbar(
            title = "EMV Flow Simulator",
            sub = "contact · L2",
            trailing = {
                PdaBtn(
                    label = "Restart",
                    onClick = { onLog(LogLevel.INFO, "EmvFlow: Restart") },
                    size = PdaBtnSize.Small,
                    leadingIcon = { Icon(Icons.Outlined.Refresh, null, Modifier.size(12.dp)) },
                )
                PdaBtn(
                    label = "Run all",
                    onClick = { onLog(LogLevel.INFO, "EmvFlow: Run all") },
                    size = PdaBtnSize.Small,
                    variant = PdaBtnVariant.Primary,
                    leadingIcon = { Icon(Icons.Outlined.PlayArrow, null, Modifier.size(12.dp)) },
                )
            },
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            // ─── Steps sidebar ───────────────────────────────────────
            val stepsScroll = rememberScrollState()
            Column(
                Modifier
                    .width(340.dp)
                    .fillMaxHeight()
                    .background(c.surface)
                    .verticalScroll(stepsScroll)
                    .padding(14.dp),
            ) {
                EMV_STEPS.forEachIndexed { idx, step ->
                    StepRow(step = step, isLast = idx == EMV_STEPS.lastIndex)
                }
            }
            Box(Modifier.fillMaxHeight().width(1.dp).background(c.hairline))
            // ─── Step detail column ─────────────────────────────────
            Column(Modifier.weight(1f).fillMaxHeight()) {
                StepDetailHeader()
                val mainScroll = rememberScrollState()
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(mainScroll).padding(22.dp),
                ) {
                    PdaSectionTitle("CVM List · 8E")
                    Spacer(Modifier.height(6.dp))
                    CvmTable()
                    Spacer(Modifier.height(22.dp))
                    PdaSectionTitle("APDU exchange")
                    Spacer(Modifier.height(6.dp))
                    ApduHexBlock()
                    Spacer(Modifier.height(16.dp))
                    PdaSectionTitle("TVR after step")
                    Spacer(Modifier.height(6.dp))
                    TvrPills()
                }
            }
            Box(Modifier.fillMaxHeight().width(1.dp).background(c.hairline))
            // ─── Trace details column ───────────────────────────────
            val detailsScroll = rememberScrollState()
            Column(
                Modifier
                    .width(360.dp)
                    .fillMaxHeight()
                    .background(c.surface)
                    .verticalScroll(detailsScroll)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                DetailsSection(title = "Transaction") {
                    KvList(emptyList())
                }
                DetailsSection(title = "Card") {
                    KvList(emptyList())
                }
                DetailsSection(title = "Decision tree") {
                    Text(
                        "",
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
private fun StepRow(step: EmvStep, isLast: Boolean) {
    val c = pdaColors()
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Left column: circle + connecting rail to next row
        val circleBg = when (step.state) {
            "done" -> c.green
            "active" -> c.accent
            else -> c.surface
        }
        val circleFg = if (step.state == "pending") c.ink4 else Color.White
        Column(
            modifier = Modifier.width(30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(8.dp))
            Box(contentAlignment = Alignment.Center) {
                if (step.state == "active") {
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(c.accentSoft),
                    )
                }
                Box(
                    Modifier
                        .size(if (step.state == "active") 22.dp else 26.dp)
                        .clip(CircleShape)
                        .background(circleBg)
                        .let {
                            if (step.state == "pending") it.border(1.dp, c.hairlineStrong, CircleShape)
                            else it
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (step.state == "done") {
                        Icon(
                            Icons.Outlined.Check,
                            contentDescription = null,
                            tint = circleFg,
                            modifier = Modifier.size(13.dp),
                        )
                    } else {
                        Text(
                            text = step.id.toString(),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = circleFg,
                        )
                    }
                }
            }
            // Connecting rail (skipped for the last row)
            if (!isLast) {
                Box(
                    Modifier
                        .width(2.dp)
                        .height(20.dp)
                        .background(c.hairline),
                )
            }
        }
        Column(
            modifier = Modifier.padding(top = 10.dp, bottom = 16.dp),
        ) {
            Text(
                step.name,
                fontSize = 12.5f.sp,
                fontWeight = if (step.state == "active") FontWeight.SemiBold else FontWeight.Medium,
                color = if (step.state == "pending") c.ink3 else c.ink,
            )
            Text(
                step.sub,
                fontSize = 11.sp,
                color = c.ink4,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun StepDetailHeader() {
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
        Text(
            "",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.ink2,
        )
        Spacer(Modifier.weight(1f))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
}

@Composable
private fun CvmTable() {
    val c = pdaColors()
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, c.hairline, RoundedCornerShape(8.dp)),
    ) {
        // Header row
        Row(
            Modifier
                .fillMaxWidth()
                .background(c.surface)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("#", modifier = Modifier.width(36.dp), fontSize = 12.sp, color = c.ink3, fontWeight = FontWeight.Medium)
            Text("Method", modifier = Modifier.weight(1f), fontSize = 12.sp, color = c.ink3, fontWeight = FontWeight.Medium)
            Text("Condition", modifier = Modifier.weight(2f), fontSize = 12.sp, color = c.ink3, fontWeight = FontWeight.Medium)
            Text("Result", modifier = Modifier.width(96.dp), fontSize = 12.sp, color = c.ink3, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline2))
        CVM_ROWS.forEachIndexed { idx, row ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(c.surface)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(row.index, modifier = Modifier.width(36.dp), fontSize = 12.sp, color = c.ink2)
                Text(row.method, modifier = Modifier.weight(1f), fontSize = 12.sp, color = c.ink2)
                Text(row.condition, modifier = Modifier.weight(2f), fontSize = 12.sp, color = c.ink2)
                Box(Modifier.width(96.dp)) {
                    PdaPill(
                        text = row.result,
                        kind = if (row.highlight) PdaPillKind.Violet else PdaPillKind.Default,
                    )
                }
            }
            if (idx != CVM_ROWS.lastIndex) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline2))
            }
        }
    }
}

@Composable
private fun ApduHexBlock() {
    val c = pdaColors()
    val mono = pdaFonts().mono
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(c.surface2)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    "→ tx ",
                    fontFamily = mono,
                    fontSize = 12.sp,
                    color = c.accent,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "",
                    fontFamily = mono,
                    fontSize = 12.sp,
                    color = c.ink,
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    "← rx ",
                    fontFamily = mono,
                    fontSize = 12.sp,
                    color = c.green,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "",
                    fontFamily = mono,
                    fontSize = 12.sp,
                    color = c.ink,
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TvrPills() {
    androidx.compose.foundation.layout.FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TVR_FLAGS.forEachIndexed { i, flag ->
            PdaPill(
                text = flag,
                kind = if (i == 6) PdaPillKind.Violet else PdaPillKind.Default,
            )
        }
    }
}

private data class EmvStep(
    val id: Int,
    val name: String,
    val sub: String,
    val state: String, // "done" | "active" | "pending"
)

private data class CvmRow(
    val index: String,
    val method: String,
    val condition: String,
    val result: String,
    val highlight: Boolean,
)

private val EMV_STEPS = emptyList<EmvStep>()

private val CVM_ROWS = emptyList<CvmRow>()

private val TVR_FLAGS = emptyList<String>()
