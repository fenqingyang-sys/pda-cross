package cross.pda.app.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cross.pda.app.logs.LogLevel
import cross.pda.codec.Hex
import cross.pda.emvtlv.TlvNode
import cross.pda.storage.Database
import cross.pda.storage.EmvSpec
import cross.pda.storage.EmvTagDao
import cross.pda.storage.EmvTagSeed
import cross.pda.storage.PageParamDao

/**
 * EmvTLV analyser tab — a thin Compose shell over [EmvTlvPageState].
 *
 * Layout (top to bottom):
 *   1. Hex input (multi-line).
 *   2. Action row: Analyse | Search | FF | Inter | Clear.
 *   3. Body split: Graph (TreeView) | Text (line-per-tag).
 *   4. Side panel: interpreter result.
 *
 * The page owns a per-instance in-memory [Database] seeded from the
 * bundled EMV tag dictionary. A real bootstrap (shared on-disk DB) will
 * land in a later phase; the in-memory copy keeps the analyser usable
 * and the lookup contract the same.
 *
 * MVP excludes: ICC log, ASN.1, spec filter, DIY editor (separate
 * dialog owned by another agent), Set Log Info dialog.
 */
@Composable
fun EmvTlvPage(onLog: (LogLevel, String) -> Unit) {
    val database = remember { Database.inMemory() }
    val dao = remember(database) { EmvTagDao(database) }
    val pageParamDao = remember(database) { PageParamDao(database) }
    DisposableEffect(database) {
        onDispose { database.close() }
    }
    LaunchedEffect(dao) {
        val inserted = EmvTagSeed.seedIfEmpty(dao)
        if (inserted > 0) {
            onLog(LogLevel.INFO, "EmvTLV: seeded $inserted dictionary rows")
        }
    }
    val state = remember(dao, pageParamDao) {
        EmvTlvPageState(
            tagLookup = TagLookup.fromDao(dao),
            params = PageParamEmvTlvParams(pageParamDao),
        )
    }
    EmvTlvPageContent(state = state, onLog = onLog)
}

/**
 * Pure-state Composable, separated from [EmvTlvPage] so a future
 * preview Composable can drive it with a stub [EmvTlvPageState] (no
 * database needed).
 */
@Composable
internal fun EmvTlvPageContent(
    state: EmvTlvPageState,
    onLog: (LogLevel, String) -> Unit,
) {
    var inputHex by remember { mutableStateOf(state.inputHex) }
    var searchQuery by remember { mutableStateOf(state.searchQuery) }
    // Manual recompose token: every state mutation we make through
    // EmvTlvPageState bumps this so the UI re-reads the holder's
    // (non-observable) fields. We feed [revision] into a snapshot
    // captured below so Compose treats this whole Composable as
    // observing the counter.
    var revision by remember { mutableStateOf(0) }
    val snapshot = remember(revision) {
        EmvTlvSnapshot(
            parsedTree = state.parsedTree,
            textOutput = state.textOutput,
            highlightedTagPath = state.highlightedTagPath,
            interpreterResult = state.interpreterResult,
            errorMessage = state.errorMessage,
            currentSpec = state.currentSpec,
            ffAsNull = state.ffAsNull,
            isoMode = state.isoMode,
            isoLen = state.isoLen,
            bcdLen = state.bcdLen,
            showComment = state.showComment,
        )
    }

    val outerScroll = rememberScrollState()

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(outerScroll),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("EMV TLV Analyser", style = MaterialTheme.typography.headlineSmall)

        Text(
            "ISO/BER-TLV mode. Interpret is data-driven: bit-field, enum and " +
                "direct handlers come from the bundled PDA dump (~30 (tag, spec) " +
                "pairs across General/PBOC-UP/MasterCard/VISA/JCB/AMEX/Discover).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // ---- Settings row (page-9 params) -------------------------------
        EmvTlvSettingsRow(
            currentSpec = snapshot.currentSpec,
            ffAsNull = snapshot.ffAsNull,
            showComment = snapshot.showComment,
            isoMode = snapshot.isoMode,
            isoLen = snapshot.isoLen,
            bcdLen = snapshot.bcdLen,
            onSpecChange = { spec ->
                state.setSpec(spec)
                revision++
                onLog(LogLevel.INFO, "EmvTLV Spec: ${spec.name}")
            },
            onFfAsNullChange = { value ->
                state.setFfAsNull(value)
                revision++
            },
            onShowCommentChange = { value ->
                state.setShowComment(value)
                revision++
            },
        )

        // ---- Hex input ---------------------------------------------------
        OutlinedTextField(
            value = inputHex,
            onValueChange = {
                inputHex = it
                state.setInputHex(it)
            },
            label = { Text("Hex TLV input") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp),
        )

        // ---- Search row --------------------------------------------------
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = {
                    searchQuery = it
                    state.setSearchQuery(it)
                },
                label = { Text("Tag (e.g. 9F02)") },
                modifier = Modifier.weight(1f),
            )
        }

        // ---- Action row --------------------------------------------------
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                state.analyse()
                revision++
                state.errorMessage?.let { onLog(LogLevel.ERROR, "EmvTLV Analyse: $it") }
                    ?: onLog(LogLevel.INFO, "EmvTLV Analyse: ${state.parsedTree?.size ?: 0} top-level nodes")
            }) { Text("Analyse") }

            OutlinedButton(onClick = {
                val hit = state.search(searchQuery)
                revision++
                if (hit) {
                    onLog(LogLevel.INFO, "EmvTLV Search '$searchQuery': hit ${state.highlightedTagPath}")
                } else {
                    onLog(LogLevel.WARN, "EmvTLV Search '$searchQuery': not found")
                }
            }) { Text("Search") }

            OutlinedButton(onClick = {
                val hit = state.findFirst(searchQuery)
                revision++
                if (hit) {
                    onLog(LogLevel.INFO, "EmvTLV FF '$searchQuery': hit ${state.highlightedTagPath}")
                } else {
                    onLog(LogLevel.WARN, "EmvTLV FF '$searchQuery': not found")
                }
            }) { Text("FF") }

            OutlinedButton(onClick = {
                val ok = state.interpret(searchQuery)
                revision++
                if (ok) {
                    onLog(LogLevel.INFO, "EmvTLV Inter '$searchQuery': ${state.interpreterResult?.lines()?.size ?: 0} lines")
                } else {
                    val err = state.errorMessage ?: "no match"
                    onLog(LogLevel.WARN, "EmvTLV Inter '$searchQuery': $err")
                }
            }) { Text("Inter") }

            OutlinedButton(onClick = {
                state.clear()
                inputHex = ""
                searchQuery = ""
                revision++
            }) { Text("Clear") }
        }

        snapshot.errorMessage?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        HorizontalDivider()

        // ---- Body: Graph (left) | Text (right) ---------------------------
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Graph", style = MaterialTheme.typography.titleMedium)
                GraphPane(
                    nodes = snapshot.parsedTree ?: emptyList(),
                    highlightPath = snapshot.highlightedTagPath,
                    tagName = { tag -> state.lookupTagName(tag) },
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text("Text", style = MaterialTheme.typography.titleMedium)
                TextPane(text = snapshot.textOutput)
            }
        }

        // ---- Interpreter side panel -------------------------------------
        snapshot.interpreterResult?.let {
            HorizontalDivider()
            Text("Interpretation", style = MaterialTheme.typography.titleMedium)
            Box(
                modifier = Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(12.dp),
            ) {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                )
            }
        }
    }
}

/**
 * Snapshot of the mutable [EmvTlvPageState] taken at the start of each
 * recomposition. Compose only auto-tracks reads of `MutableState`; the
 * holder fields are plain `var`s so we copy them into this snapshot
 * keyed by the [EmvTlvPageContent] revision counter.
 */
private data class EmvTlvSnapshot(
    val parsedTree: List<TlvNode>?,
    val textOutput: String,
    val highlightedTagPath: List<Int>?,
    val interpreterResult: String?,
    val errorMessage: String?,
    val currentSpec: EmvSpec,
    val ffAsNull: Boolean,
    val isoMode: Int,
    val isoLen: Int,
    val bcdLen: Boolean,
    val showComment: Boolean,
)

/**
 * The 6-control "Settings" row above the hex input. Three controls
 * (`Spec`, `FF as null`, `Show comment`) are live; the remaining three
 * (`IsoMode`, `IsoLen`, `BcdLen`) render as disabled placeholders so
 * the feature map matches the reverse-engineering docs. Wiring those
 * three is a follow-up once the parser supports non-ISO modes.
 */
@Composable
private fun EmvTlvSettingsRow(
    currentSpec: EmvSpec,
    ffAsNull: Boolean,
    showComment: Boolean,
    isoMode: Int,
    isoLen: Int,
    bcdLen: Boolean,
    onSpecChange: (EmvSpec) -> Unit,
    onFfAsNullChange: (Boolean) -> Unit,
    onShowCommentChange: (Boolean) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        SpecDropdown(currentSpec = currentSpec, onSpecChange = onSpecChange)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = ffAsNull, onCheckedChange = onFfAsNullChange)
            Text("FF as null", style = MaterialTheme.typography.bodySmall)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = showComment, onCheckedChange = onShowCommentChange)
            Text("Show comment", style = MaterialTheme.typography.bodySmall)
        }

        // Disabled placeholders — wiring lands when the parser supports
        // these modes. Rendered to keep the layout aligned with the
        // reverse-engineered PDA tab.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = bcdLen, onCheckedChange = {}, enabled = false)
            Text(
                "BcdLen (TODO)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Text(
            "IsoMode=$isoMode · IsoLen=$isoLen (TODO)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Plain Compose dropdown for [EmvSpec]. Uses a Button + [DropdownMenu]
 * rather than `ExposedDropdownMenuBox` to avoid the experimental
 * Material3 API on desktop. Items are listed in [EmvSpec.entries]
 * declaration order, which matches the ascending bitmask code in the
 * legacy PDA dropdown.
 */
@Composable
private fun SpecDropdown(
    currentSpec: EmvSpec,
    onSpecChange: (EmvSpec) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.width(220.dp),
        ) {
            Text(
                "Spec: ${currentSpec.name} (code=${currentSpec.code})",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            for (spec in EmvSpec.entries) {
                DropdownMenuItem(
                    text = { Text("${spec.name}  (code=${spec.code})") },
                    onClick = {
                        onSpecChange(spec)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun GraphPane(
    nodes: List<TlvNode>,
    highlightPath: List<Int>?,
    tagName: (String) -> String?,
) {
    if (nodes.isEmpty()) {
        Text(
            "Information in tree view mode",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val scroll = rememberScrollState()
    Column(
        modifier = Modifier.fillMaxWidth().fillMaxHeight().verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        TreeNodeRows(
            nodes = nodes,
            depth = 0,
            highlightPath = highlightPath,
            currentPath = emptyList(),
            tagName = tagName,
        )
    }
}

@Composable
private fun TreeNodeRows(
    nodes: List<TlvNode>,
    depth: Int,
    highlightPath: List<Int>?,
    currentPath: List<Int>,
    tagName: (String) -> String?,
) {
    for ((index, node) in nodes.withIndex()) {
        val path = currentPath + index
        val highlighted = highlightPath != null && path == highlightPath
        TreeNodeRow(node = node, depth = depth, highlighted = highlighted, tagName = tagName)
        if (node.children.isNotEmpty()) {
            TreeNodeRows(
                nodes = node.children,
                depth = depth + 1,
                highlightPath = highlightPath,
                currentPath = path,
                tagName = tagName,
            )
        }
    }
}

@Composable
private fun TreeNodeRow(
    node: TlvNode,
    depth: Int,
    highlighted: Boolean,
    tagName: (String) -> String?,
) {
    val indent = (depth * 16).dp
    val name = tagName(node.tag) ?: "(unknown)"
    val background = if (highlighted) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        Color.Transparent
    }
    Row(
        modifier = Modifier.fillMaxWidth().background(background).padding(start = indent, top = 2.dp, bottom = 2.dp, end = 8.dp),
    ) {
        Text(
            text = "${node.tag}  $name  [${node.value.size}B]",
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal,
            ),
        )
    }
    if (node.children.isEmpty() && node.value.isNotEmpty()) {
        Text(
            modifier = Modifier.padding(start = indent + 16.dp),
            text = "= ${Hex.encode(node.value, uppercase = true)}",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TextPane(text: String) {
    val scroll = rememberScrollState()
    Box(
        modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(12.dp)
            .verticalScroll(scroll),
    ) {
        if (text.isEmpty()) {
            Text(
                "No analysis yet — click Analyse to populate.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            )
        }
    }
}
