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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.logs.LogLevel
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnSize
import cross.pda.app.ui.components.PdaBtnVariant
import cross.pda.app.ui.components.PdaPill
import cross.pda.app.ui.components.PdaPillKind
import cross.pda.app.ui.components.PdaTag
import cross.pda.app.ui.components.PdaTagKind
import cross.pda.app.ui.dialogs.IccLogInfoDialog
import cross.pda.app.ui.dialogs.IccLogInfoState
import cross.pda.app.ui.dialogs.SetTlvInfoDialog
import cross.pda.app.ui.dialogs.SetTlvInfoState
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts
import cross.pda.emvtlv.TlvClass
import cross.pda.emvtlv.TlvNode
import cross.pda.storage.Database
import cross.pda.storage.EmvTag
import cross.pda.storage.EmvTagDao
import cross.pda.storage.EmvTagSeed
import cross.pda.storage.IccLogInfoDao
import cross.pda.storage.PageParamDao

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
            dictionary = EmvDictionary.fromDao(dao),
        )
    }
    val iccLogDao = remember(database) { IccLogInfoDao(database) }
    var showDiyTags by remember { mutableStateOf(false) }
    var showSetLog by remember { mutableStateOf(false) }
    EmvTlvPageContent(
        state = state,
        onLog = onLog,
        onOpenDiyTags = { showDiyTags = true },
        onOpenSetLog = { showSetLog = true },
    )
    if (showDiyTags) {
        // Each open builds a fresh state so a Cancel/Close discards
        // un-saved edits without leaking into the next session.
        val tlvState = remember(dao) { SetTlvInfoState(dao).also { it.load() } }
        SetTlvInfoDialog(
            state = tlvState,
            onClose = { showDiyTags = false },
        )
    }
    if (showSetLog) {
        val logState = remember(iccLogDao) { IccLogInfoState(iccLogDao).also { it.load() } }
        IccLogInfoDialog(
            state = logState,
            onClose = { showSetLog = false },
        )
    }
}

@Composable
internal fun EmvTlvPageContent(
    state: EmvTlvPageState,
    onLog: (LogLevel, String) -> Unit,
    onOpenDiyTags: () -> Unit = {},
    onOpenSetLog: () -> Unit = {},
) {
    val c = pdaColors()
    var inputHex by remember { mutableStateOf("") }
    var view by remember { mutableStateOf("graph") }
    var tagSpec by remember { mutableStateOf("ISO") }
    var lenSpec by remember { mutableStateOf("ISO") }
    var bcd by remember { mutableStateOf(false) }
    var ff by remember { mutableStateOf(false) }
    var inter by remember { mutableStateOf(true) }
    var specVersion by remember { mutableStateOf("Generic") }

    // Compose-state wrappers: plain-var state fields in EmvTlvPageState
    // don't auto-recompose; snapshot them after each analyse() call.
    var treeSnapshot by remember { mutableStateOf<List<TlvNode>?>(null) }
    var errorSnapshot by remember { mutableStateOf<String?>(null) }

    // F22 / F23 wiring: the dictionary search input + the Load button.
    // Search input drives state.searchDictionary(); Load forces a
    // fresh DAO read so external edits (DIY dialog, .dmp import)
    // become visible without an app restart.
    var searchInput by remember { mutableStateOf("") }
    var dictionaryResults by remember { mutableStateOf<List<EmvTag>?>(null) }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        TlvDictionaryToolbar(
            searchInput = searchInput,
            onSearchChange = { searchInput = it },
            onSearch = {
                state.setSearchQuery(searchInput)
                dictionaryResults = state.searchDictionary()
                onLog(
                    LogLevel.INFO,
                    "EmvTLV: dictionary query '$searchInput' -> ${dictionaryResults?.size ?: 0} rows",
                )
            },
            onLoad = {
                state.reload()
                searchInput = ""
                dictionaryResults = state.dictionarySnapshot
                onLog(
                    LogLevel.INFO,
                    "EmvTLV: dictionary reloaded -> ${dictionaryResults?.size ?: 0} rows",
                )
            },
            onOpenDiyTags = onOpenDiyTags,
            onOpenSetLog = onOpenSetLog,
        )

        TlvInputSection(
            inputHex = inputHex,
            onInputChange = { inputHex = it },
            onAnalyse = {
                state.setInputHex(inputHex)
                state.analyse()
                treeSnapshot = state.parsedTree
                errorSnapshot = state.errorMessage
                // V11-style multi-TLV: each row in TlvDecodeColumn is
                // collapsed by default and calls interpretFor(tag) on
                // expand. We no longer pre-interpret the first node —
                // that hid every later tag behind a 40-row TVR dump.
                if (errorSnapshot != null) {
                    onLog(LogLevel.ERROR, "EmvTLV: $errorSnapshot")
                } else {
                    onLog(LogLevel.INFO, "EmvTLV: ${treeSnapshot?.size ?: 0} top-level tags")
                }
            },
        )

        if (dictionaryResults != null) {
            TlvDictionaryResults(
                results = dictionaryResults!!,
                onClear = {
                    dictionaryResults = null
                    searchInput = ""
                    state.setSearchQuery("")
                },
            )
        }

        Row(Modifier.fillMaxWidth().weight(1f)) {
            TlvDecodeColumn(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                view = view,
                tree = treeSnapshot,
                error = errorSnapshot,
                lookupTagName = state::lookupTagName,
                interpretFor = state::interpretFor,
            )
            VerticalHairline()
            TlvControlSidebar(
                modifier = Modifier.width(200.dp).fillMaxHeight(),
                view = view, onViewChange = { view = it },
                tagSpec = tagSpec, onTagSpecChange = { tagSpec = it },
                lenSpec = lenSpec, onLenSpecChange = { lenSpec = it },
                bcd = bcd, onBcdChange = { bcd = it },
                ff = ff, onFfChange = { ff = it },
                inter = inter, onInterChange = { inter = it },
                specVersion = specVersion, onSpecChange = { specVersion = it },
                onOpenDiyTags = onOpenDiyTags,
            )
        }
    }
}

// ──────────────────────────────────────────────────────────────────────
// Top: F22/F23/F26 dictionary toolbar (Search / Load / Set Log / DIY)
// ──────────────────────────────────────────────────────────────────────

@Composable
private fun TlvDictionaryToolbar(
    searchInput: String,
    onSearchChange: (String) -> Unit,
    onSearch: () -> Unit,
    onLoad: () -> Unit,
    onOpenDiyTags: () -> Unit,
    onOpenSetLog: () -> Unit,
) {
    val c = pdaColors()
    val mono = pdaFonts().mono
    Column(Modifier.fillMaxWidth().background(c.surface2)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "DICTIONARY",
                fontSize = 11.5f.sp,
                fontWeight = FontWeight.Bold,
                color = c.ink2,
                letterSpacing = 0.05f.sp,
            )
            Box(
                Modifier
                    .height(28.dp)
                    .widthIn(min = 220.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.dp, c.hairlineStrong, RoundedCornerShape(6.dp))
                    .background(c.surface)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = searchInput,
                    onValueChange = onSearchChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        fontFamily = mono,
                        fontSize = 12.sp,
                        color = c.ink,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (searchInput.isEmpty()) {
                    Text(
                        text = "Tag (e.g. 9F02) or name…",
                        fontSize = 12.sp,
                        color = c.ink4,
                    )
                }
            }
            PdaBtn(
                label = "Search",
                onClick = onSearch,
                size = PdaBtnSize.Small,
                variant = PdaBtnVariant.Default,
            )
            PdaBtn(
                label = "Load",
                onClick = onLoad,
                size = PdaBtnSize.Small,
                variant = PdaBtnVariant.Default,
            )
            Spacer(Modifier.weight(1f))
            PdaBtn(
                label = "Set Log",
                onClick = onOpenSetLog,
                size = PdaBtnSize.Small,
                variant = PdaBtnVariant.Default,
            )
            PdaBtn(
                label = "DIY tags",
                onClick = onOpenDiyTags,
                size = PdaBtnSize.Small,
                variant = PdaBtnVariant.Default,
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
    }
}

@Composable
private fun TlvDictionaryResults(
    results: List<EmvTag>,
    onClear: () -> Unit,
) {
    val c = pdaColors()
    val mono = pdaFonts().mono
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxWidth().background(c.surface)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "RESULTS",
                fontSize = 11.5f.sp,
                fontWeight = FontWeight.Bold,
                color = c.ink2,
                letterSpacing = 0.05f.sp,
            )
            PdaPill(text = "${results.size} rows", kind = PdaPillKind.Violet)
            Spacer(Modifier.weight(1f))
            PdaBtn(
                label = "Clear",
                onClick = onClear,
                size = PdaBtnSize.Small,
                variant = PdaBtnVariant.Ghost,
            )
        }
        Column(
            Modifier.fillMaxWidth()
                .heightIn(max = 180.dp)
                .verticalScroll(scroll)
                .padding(horizontal = 22.dp, vertical = 4.dp),
        ) {
            if (results.isEmpty()) {
                Text(
                    "No matching dictionary entries.",
                    fontSize = 12.sp,
                    color = c.ink4,
                )
            } else {
                results.forEach { row ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = row.tag,
                            fontSize = 12.sp,
                            fontFamily = mono,
                            fontWeight = FontWeight.SemiBold,
                            color = c.accentText,
                            modifier = Modifier.widthIn(min = 60.dp),
                        )
                        Text(
                            text = row.comment,
                            fontSize = 12.sp,
                            color = c.ink2,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = row.spec.name,
                            fontSize = 11.sp,
                            color = c.ink4,
                            fontFamily = mono,
                        )
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
    }
}

// ──────────────────────────────────────────────────────────────────────
// Top: TLV input section
// ──────────────────────────────────────────────────────────────────────

@Composable
private fun TlvInputSection(
    inputHex: String,
    onInputChange: (String) -> Unit,
    onAnalyse: () -> Unit,
) {
    val c = pdaColors()
    val mono = pdaFonts().mono
    val byteCount = remember(inputHex) {
        inputHex.replace(Regex("\\s+"), "").length / 2
    }

    Column(Modifier.fillMaxWidth().background(c.surface)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Label row
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "TLV INPUT",
                    fontSize = 11.5f.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.ink2,
                    letterSpacing = 0.05f.sp,
                )
                PdaPill(text = "$byteCount bytes", kind = PdaPillKind.Violet)
                Spacer(Modifier.weight(1f))
                PdaBtn(
                    label = "Analyse  ⌘↵",
                    onClick = onAnalyse,
                    size = PdaBtnSize.Small,
                    variant = PdaBtnVariant.Primary,
                    leadingIcon = {
                        Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(12.dp), tint = c.accentFg)
                    },
                )
            }

            // Textarea
            BasicTextField(
                value = inputHex,
                onValueChange = onInputChange,
                textStyle = TextStyle(
                    fontFamily = mono,
                    fontSize = 14.sp,
                    color = c.ink,
                    lineHeight = (14 * 1.6f).sp,
                    letterSpacing = 0.04f.sp,
                ),
                modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
    }
}

// ──────────────────────────────────────────────────────────────────────
// Left: decode column
// ──────────────────────────────────────────────────────────────────────

@Composable
private fun TlvDecodeColumn(
    modifier: Modifier = Modifier,
    view: String,
    tree: List<TlvNode>?,
    error: String?,
    lookupTagName: (String) -> String?,
    interpretFor: (String) -> String?,
) {
    val c = pdaColors()
    val mono = pdaFonts().mono
    val scroll = rememberScrollState()

    Box(modifier.background(c.surface)) {
        when {
            error != null -> {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(error, fontSize = 12.sp, color = c.red)
                }
            }
            tree == null -> {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Paste a TLV stream above and click Analyse",
                        fontSize = 12.sp,
                        color = c.ink4,
                    )
                }
            }
            view == "text" -> {
                val textOutput = tree.joinToString("\n\n") { node ->
                    val name = lookupTagName(node.tag) ?: "(unknown)"
                    val hex = node.value.joinToString(" ") { "%02X".format(it) }
                    "Tag: ${node.tag}  ($name)\nLength: ${node.value.size}\nValue:  $hex"
                }
                Column(
                    Modifier.fillMaxSize().verticalScroll(scroll).padding(14.dp),
                ) {
                    Text(
                        text = textOutput,
                        fontSize = 12.sp,
                        fontFamily = mono,
                        color = c.ink2,
                        lineHeight = (12 * 1.7f).sp,
                    )
                }
            }
            else -> {
                // F24: walk constructed templates depth-first so the
                // user can see every nested tag without manual parse.
                // V11-style multi-TLV: each row collapses by default —
                // only the header is visible, click to expand the
                // Length / Value / per-tag interpreter output. This
                // keeps every top-level tag in view when the input
                // contains several TLVs (the V10 PDA shows the same
                // collapsible tree).
                val flat = remember(tree) { flattenTlvTree(tree) }
                Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(vertical = 6.dp)) {
                    flat.forEach { row ->
                        TlvNodeItem(
                            node = row.node,
                            tagName = lookupTagName(row.node.tag) ?: "(unknown)",
                            depth = row.depth,
                            interpretFor = interpretFor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TlvNodeItem(
    node: TlvNode,
    tagName: String,
    depth: Int = 0,
    interpretFor: (String) -> String? = { null },
) {
    val c = pdaColors()
    val mono = pdaFonts().mono

    val tagKind = tagKindFor(node.tag, node.tagClass)
    val rawHex = buildString {
        append(node.tag.chunked(2).joinToString(" "))
        append(" ")
        append("%02X".format(node.value.size))
        val valueBytes = node.value.take(6).joinToString(" ") { "%02X".format(it) }
        if (valueBytes.isNotEmpty()) append(" $valueBytes")
        if (node.value.size > 6) append(" …")
    }
    val lenHex = "%02X".format(node.value.size)
    val valuePretty = node.value.joinToString(" ") { "%02X".format(it) }

    // F24: indent nested rows so the parent / child relationship is
    // visible at a glance. 18.dp per level keeps deep templates
    // (e.g. 6F → A5 → 50) on screen without horizontal scroll.
    val leftIndent = (14 + depth * 18).dp

    // V11-style collapsible row. Default collapsed so a multi-TLV
    // input (e.g. `9505...9F33...`) shows one header per top-level
    // tag instead of letting tag #0's 40-row TVR dump push tag #1
    // off the visible scroll. Click the header to expand.
    var expanded by remember(node) { mutableStateOf(false) }
    // Keyed on (node, expanded) so reopening a row recomputes once
    // and a second collapse → expand cycle doesn't keep stale text.
    val interp = remember(node, expanded) {
        if (expanded) interpretFor(node.tag) else null
    }
    val arrowIcon = if (expanded) {
        Icons.Outlined.KeyboardArrowDown
    } else {
        Icons.Outlined.KeyboardArrowRight
    }

    Column(Modifier.fillMaxWidth().padding(start = leftIndent, end = 14.dp)) {
        Spacer(Modifier.height(4.dp))
        // Tag header row — click toggles expanded.
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(c.accentSoft)
                .clickable { expanded = !expanded }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(arrowIcon, null, Modifier.size(12.dp), tint = c.ink4)
            PdaTag(text = node.tag, kind = tagKind)
            Text(
                text = tagName,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.accentText,
                modifier = Modifier.weight(1f),
            )
            Text(rawHex, fontSize = 11.sp, color = c.ink3, fontFamily = mono)
        }

        // Decode lines — only when expanded.
        if (expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 22.dp, top = 2.dp, bottom = 6.dp)) {
                TlvLine(label = "Length", value = "= $lenHex")
                TlvLine(label = "Value ", value = "= $valuePretty", accent = true)

                if (interp != null) {
                    Spacer(Modifier.height(2.dp))
                    interp.lines().filter { it.isNotBlank() }.forEach { line ->
                        val colonIdx = line.indexOf(':')
                        val label: String
                        val value: String
                        if (colonIdx > 0) {
                            label = line.substring(0, colonIdx).trim()
                            value = ": " + line.substring(colonIdx + 1).trim()
                        } else {
                            label = line.trim()
                            value = ""
                        }
                        TlvLine(label = label, value = value)
                    }
                }
            }
        }
    }
}

@Composable
private fun TlvLine(
    label: String,
    value: String,
    accent: Boolean = false,
) {
    val c = pdaColors()
    val mono = pdaFonts().mono
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (accent) c.accent else c.ink5),
        )
        Text(
            text = label,
            modifier = Modifier.widthIn(min = 100.dp),
            fontSize = 12.sp,
            fontFamily = mono,
            fontWeight = FontWeight.SemiBold,
            color = c.ink2,
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontFamily = mono,
            color = if (accent) c.accentText else c.ink,
            fontWeight = if (accent) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

// ──────────────────────────────────────────────────────────────────────
// Right: control sidebar
// ──────────────────────────────────────────────────────────────────────

@Composable
private fun TlvControlSidebar(
    modifier: Modifier = Modifier,
    view: String, onViewChange: (String) -> Unit,
    tagSpec: String, onTagSpecChange: (String) -> Unit,
    lenSpec: String, onLenSpecChange: (String) -> Unit,
    bcd: Boolean, onBcdChange: (Boolean) -> Unit,
    ff: Boolean, onFfChange: (Boolean) -> Unit,
    inter: Boolean, onInterChange: (Boolean) -> Unit,
    specVersion: String, onSpecChange: (String) -> Unit,
    onOpenDiyTags: () -> Unit = {},
) {
    val c = pdaColors()

    Column(
        modifier.background(c.surface2).padding(14.dp, 16.dp),
    ) {
        SidebarSection(title = "VIEW") {
            SidebarRadio("Graph", view == "graph") { onViewChange("graph") }
            SidebarRadio("Text", view == "text") { onViewChange("text") }
        }
        Spacer(Modifier.height(14.dp))

        SidebarSection(title = "TAG") {
            SidebarDropdown(tagSpec, listOf("ISO", "EMV", "UnionPay"), onTagSpecChange)
        }
        Spacer(Modifier.height(14.dp))

        SidebarSection(title = "LENGTH") {
            SidebarDropdown(lenSpec, listOf("ISO", "BER", "Fixed"), onLenSpecChange)
            Spacer(Modifier.height(6.dp))
            SidebarCheck("BCD", bcd, onBcdChange)
        }
        Spacer(Modifier.height(14.dp))

        SidebarSection(title = "SPEC") {
            SidebarDropdown(specVersion, listOf("Generic", "EMV 4.4", "UnionPay v1.0"), onSpecChange)
            Spacer(Modifier.height(6.dp))
            SidebarCheck("FF", ff, onFfChange)
            SidebarCheck("Inter", inter, onInterChange)
        }

        Spacer(Modifier.weight(1f))
        PdaBtn(
            label = "DIY tags",
            onClick = onOpenDiyTags,
            size = PdaBtnSize.Small,
            modifier = Modifier.fillMaxWidth(),
            leadingIcon = {
                Icon(Icons.Outlined.Settings, null, Modifier.size(12.dp), tint = c.ink3)
            },
        )
    }
}

@Composable
private fun SidebarSection(title: String, content: @Composable () -> Unit) {
    val c = pdaColors()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = title,
            fontSize = 10.5f.sp,
            fontWeight = FontWeight.Bold,
            color = c.ink3,
            letterSpacing = 0.06f.sp,
        )
        content()
    }
}

@Composable
private fun SidebarRadio(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = pdaColors()
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(13.dp)
                .clip(RoundedCornerShape(999.dp))
                .border(1.5.dp, if (selected) c.accent else c.hairlineStrong, RoundedCornerShape(999.dp))
                .background(c.surface),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(Modifier.size(6.dp).clip(RoundedCornerShape(999.dp)).background(c.accent))
            }
        }
        Text(label, fontSize = 12.sp, color = c.ink2)
    }
}

@Composable
private fun SidebarDropdown(
    selected: String,
    options: List<String>,
    onSelect: (String) -> Unit,
) {
    val c = pdaColors()
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .height(28.dp)
                .clip(RoundedCornerShape(5.dp))
                .border(1.dp, c.hairlineStrong, RoundedCornerShape(5.dp))
                .background(c.surface)
                .clickable { expanded = true }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(selected, fontSize = 12.sp, color = c.ink2, modifier = Modifier.weight(1f))
            Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(12.dp), tint = c.ink4)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { opt ->
                DropdownMenuItem(
                    text = { Text(opt, fontSize = 12.sp) },
                    onClick = { onSelect(opt); expanded = false },
                )
            }
        }
    }
}

@Composable
private fun SidebarCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = pdaColors()
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(13.dp)
                .clip(RoundedCornerShape(3.dp))
                .border(
                    1.5.dp,
                    if (checked) c.accent else c.hairlineStrong,
                    RoundedCornerShape(3.dp),
                )
                .background(if (checked) c.accent else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Icon(Icons.Outlined.Check, null, Modifier.size(9.dp), tint = c.accentFg)
            }
        }
        Text(label, fontSize = 11.5f.sp, color = c.ink2)
    }
}

// ──────────────────────────────────────────────────────────────────────
// Utilities
// ──────────────────────────────────────────────────────────────────────

@Composable
private fun VerticalHairline() {
    val c = pdaColors()
    Box(Modifier.width(1.dp).fillMaxHeight().background(c.hairline))
}

private fun tagKindFor(tag: String, tagClass: TlvClass): PdaTagKind = when {
    tagClass == TlvClass.CONSTRUCTED -> PdaTagKind.Template
    tag in setOf("9F10", "9F11", "9F4D", "9F61", "9F62", "9F63") -> PdaTagKind.Issuer
    tag in setOf("84", "4F", "50", "87", "9F38") -> PdaTagKind.App
    else -> PdaTagKind.Emv
}

// ──────────────────────────────────────────────────────────────────────
// F24: flatten the parsed tree so the Graph view can recurse
// ──────────────────────────────────────────────────────────────────────

/**
 * One row in the flattened pre-order traversal of a [TlvNode] tree.
 * The renderer indents each row by `depth * indent`.
 */
internal data class FlattenedTlvRow(val node: TlvNode, val depth: Int)

/**
 * Walk [nodes] depth-first and emit one [FlattenedTlvRow] per node.
 * Children are emitted immediately after their parent, so the resulting
 * list reads top-to-bottom in the order the user expects to see them
 * in the Graph view.
 */
internal fun flattenTlvTree(
    nodes: List<TlvNode>,
    depth: Int = 0,
): List<FlattenedTlvRow> {
    val out = ArrayList<FlattenedTlvRow>(nodes.size)
    for (node in nodes) {
        out += FlattenedTlvRow(node, depth)
        if (node.children.isNotEmpty()) {
            out += flattenTlvTree(node.children, depth + 1)
        }
    }
    return out
}
