package cross.pda.app.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.logs.LogLevel
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnVariant
import cross.pda.app.ui.components.PdaField
import cross.pda.app.ui.components.PdaIconButton
import cross.pda.app.ui.components.PdaPanel
import cross.pda.app.ui.components.PdaSectionTitle
import cross.pda.app.ui.components.PdaSeg
import cross.pda.app.ui.components.PdaSegOption
import cross.pda.app.ui.components.PdaTextArea
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts

/**
 * File tab — translation of `screens-b.jsx :: FileScreen`.
 *
 * Layout: 2-column padded grid.
 *  * Left "File / encoding tools" panel — encoding seg + Input/Output text
 *    areas + Swap/Copy/Convert buttons.
 *  * Right "File workspace" panel — dashed drop zone + Recent files list.
 */
@Composable
fun FilePage(onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()

    var encoding by remember { mutableStateOf("hex2asc") }
    var input by remember { mutableStateOf("48 65 6C 6C 6F 2C 20 50 44 41 21") }
    var output by remember { mutableStateOf("Hello, PDA!") }

    Box(Modifier.fillMaxSize().background(c.bg).padding(18.dp)) {
        Row(
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ─── Left panel: File / encoding tools ─────────────────
            PdaPanel(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                title = "File / encoding tools",
                sub = "hex ↔ ascii ↔ base64 ↔ bcd",
            ) {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    PdaSeg(
                        selected = encoding,
                        options = listOf(
                            PdaSegOption.of("hex2asc", "Hex → ASCII"),
                            PdaSegOption.of("asc2hex", "ASCII → Hex"),
                            PdaSegOption.of("b64", "Base64"),
                            PdaSegOption.of("bcd", "BCD"),
                        ),
                        onSelect = { encoding = it },
                    )
                    Spacer(Modifier.height(14.dp))
                    PdaField(label = "Input") {
                        PdaTextArea(
                            value = input,
                            onValueChange = { input = it },
                            modifier = Modifier.fillMaxWidth().height(120.dp),
                            mono = true,
                            code = true,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    PdaField(label = "Output") {
                        PdaTextArea(
                            value = output,
                            onValueChange = { output = it },
                            modifier = Modifier.fillMaxWidth().height(120.dp),
                            mono = true,
                            code = true,
                            readOnly = true,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PdaBtn(
                            label = "Swap",
                            onClick = {
                                val tmp = input; input = output; output = tmp
                            },
                            leadingIcon = { Icon(Icons.Outlined.Refresh, null, Modifier.size(13.dp)) },
                        )
                        PdaBtn(
                            label = "Copy output",
                            onClick = {},
                            leadingIcon = { Icon(Icons.Outlined.ContentCopy, null, Modifier.size(13.dp)) },
                        )
                        Spacer(Modifier.weight(1f))
                        PdaBtn(
                            label = "Convert",
                            onClick = { onLog(LogLevel.INFO, "File: Convert ($encoding)") },
                            variant = PdaBtnVariant.Primary,
                            leadingIcon = { Icon(Icons.Outlined.Bolt, null, Modifier.size(13.dp)) },
                        )
                    }
                }
            }
            // ─── Right panel: File workspace ───────────────────────
            PdaPanel(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                title = "File workspace",
                sub = "drop a .bin / .hex",
            ) {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    DropZone()
                    Spacer(Modifier.height(14.dp))
                    PdaSectionTitle("Recent")
                    FILE_RECENT.forEach { file ->
                        RecentFileRow(name = file.name, size = file.size, type = file.type)
                    }
                }
            }
        }
    }
}

@Composable
private fun DropZone() {
    val c = pdaColors()
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .border(1.5.dp, c.hairlineStrong, RoundedCornerShape(10.dp))
            .padding(30.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Outlined.InsertDriveFile,
            contentDescription = null,
            modifier = Modifier.size(26.dp),
            tint = c.ink3,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Drop file or click to browse",
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = c.ink2,
        )
        Text(
            ".bin · .hex · .txt up to 50 MB",
            fontSize = 11.5f.sp,
            color = c.ink3,
        )
    }
}

@Composable
private fun RecentFileRow(name: String, size: String, type: String) {
    val c = pdaColors()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable { }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            Icons.Outlined.InsertDriveFile,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = c.ink3,
        )
        Text(
            name,
            fontSize = 12.sp,
            fontFamily = pdaFonts().mono,
            color = c.ink,
        )
        Text(
            "$size · $type",
            fontSize = 11.sp,
            color = c.ink4,
        )
        Spacer(Modifier.weight(1f))
        PdaIconButton(onClick = {}, size = 26.dp) {
            Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = c.ink3,
            )
        }
    }
}

private data class RecentFile(val name: String, val size: String, val type: String)

private val FILE_RECENT = listOf(
    RecentFile("cup-0200.bin", "156 B", "NAC frame"),
    RecentFile("tlv-9F26-arqc.hex", "142 B", "EMV TLV"),
    RecentFile("serial-cap-04-25.txt", "4.2 KB", "Serial trace"),
)
