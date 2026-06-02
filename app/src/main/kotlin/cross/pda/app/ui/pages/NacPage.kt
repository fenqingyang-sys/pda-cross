package cross.pda.app.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Power
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cross.pda.app.AppServices
import cross.pda.app.bootstrap.AppBootstrap
import cross.pda.app.logs.LogLevel
import cross.pda.app.nac.NacServerController
import cross.pda.app.nac.NacTransport
import cross.pda.app.nac.detectLocalIpv4
import cross.pda.app.serial.SerialConfig
import cross.pda.codec.Hex
import cross.pda.nac.FrameSpec
import cross.pda.nac.LengthFormat
import cross.pda.nac.NacResponderEvent
import cross.pda.nac.log.NacDiag
import cross.pda.transport.SendOutcome
import cross.pda.app.ui.components.PdaBtn
import cross.pda.app.ui.components.PdaBtnSize
import cross.pda.app.ui.components.PdaBtnVariant
import cross.pda.app.ui.components.PdaCheckChip
import cross.pda.app.ui.components.PdaField
import cross.pda.app.ui.components.PdaPanel
import cross.pda.app.ui.components.PdaPill
import cross.pda.app.ui.components.PdaPillKind
import cross.pda.app.ui.components.PdaSeg
import cross.pda.app.ui.components.PdaSegOption
import cross.pda.app.ui.components.PdaTag
import cross.pda.app.ui.components.PdaTagKind
import cross.pda.app.ui.components.PdaTextArea
import cross.pda.app.ui.components.PdaTextField
import cross.pda.app.ui.dialogs.BitDataModal
import cross.pda.app.ui.dialogs.BitDataRow
import cross.pda.app.ui.dialogs.FieldRow
import cross.pda.app.ui.dialogs.Iso8583BitsModal
import cross.pda.app.ui.dialogs.ResponseRule
import cross.pda.app.ui.dialogs.RuleData
import cross.pda.app.ui.dialogs.SelectParamModal
import cross.pda.app.ui.dialogs.SetDataModal
import cross.pda.app.ui.dialogs.SetRuleModal
import cross.pda.app.ui.theme.pdaColors
import cross.pda.app.ui.theme.pdaFonts
import cross.pda.iso8583.Alignment as IsoAlignment
import cross.pda.iso8583.BitSpec
import cross.pda.iso8583.DataType
import cross.pda.iso8583.Encoding
import cross.pda.iso8583.LengthType
import cross.pda.storage.DmpExporter
import cross.pda.storage.DmpImporter
import cross.pda.storage.Iso8583FieldProfile
import cross.pda.storage.NacPageParam
import cross.pda.storage.RuleData as StorageRuleData
import cross.pda.storage.SysParam
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import kotlinx.coroutines.launch

/**
 * Recv pane outer-frame length mode. Mirrors the PDA's BcdLength /
 * AsciiLength / NoLength controls plus the implicit all-unchecked
 * `"BINARY"` default.
 *
 * `HexLLVarBits` is tracked separately: it changes ISO8583 LL/LLL field
 * parsing, not the outer NAC frame length.
 */
private enum class RecvLengthMode { BINARY, BCD, ASCII, NONE }

/**
 * One captured-or-pasted incoming message. [hex] is the canonical
 * uppercase hex with all whitespace stripped; [parsed] is the rendered
 * structured form. [seq] is monotonic per-page session; the UI uses it
 * as the React-style key when listing cards.
 */
private data class RecvEntry(
    val seq: Int,
    val hex: String,
    val parsed: String,
    val source: RecvSource,
    val timestamp: Long,
)

/**
 * Provenance of a [RecvEntry]. `RECV` lands when the TCP responder
 * surfaces an inbound frame; `MANUAL` lands when the operator pastes
 * hex into the draft slot and clicks UnPack.
 */
private enum class RecvSource { RECV, MANUAL }

/** Sibling of [RecvEntry] for the Send (outgoing) side. */
private data class SendEntry(
    val seq: Int,
    val hex: String,
    val structured: String,
    val source: SendSource,
    val timestamp: Long,
)

/**
 * Provenance of a [SendEntry]. `AUTO` is an auto-response packed by the
 * responder pipeline; `MANUAL` is a hand-composed draft the operator
 * sent (or just packed) themselves.
 */
private enum class SendSource { AUTO, MANUAL }

internal data class NacParseContextKey(
    val profileId: Int?,
    val profileVersion: Int,
)

internal object NacHistoryCache {
    fun shouldClear(previous: NacParseContextKey?, current: NacParseContextKey): Boolean =
        previous != null && previous != current
}

/**
 * Cap on each pane's accumulated history. PDA's chatty `0800` polling
 * loop can fill this in seconds; we evict oldest-first so the operator
 * always sees the most recent traffic without growing the list
 * unbounded. Tunable upward if a longer trail is needed.
 */
private const val HISTORY_MAX = 80

/** `HH:mm:ss` formatter used in the Recv / Send card headers. */
private val ENTRY_TIME_FMT: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")

private fun formatEntryTime(epochMillis: Long): String =
    java.time.Instant.ofEpochMilli(epochMillis)
        .atZone(java.time.ZoneId.systemDefault())
        .format(ENTRY_TIME_FMT)

private fun RecvSource.tag(): String = when (this) {
    RecvSource.RECV -> "recv"
    RecvSource.MANUAL -> "manual"
}

private fun SendSource.tag(): String = when (this) {
    SendSource.AUTO -> "auto"
    SendSource.MANUAL -> "manual"
}

private fun parseRecvLengthMode(stored: String): RecvLengthMode =
    runCatching { RecvLengthMode.valueOf(stored) }.getOrDefault(RecvLengthMode.BINARY)

/**
 * Nac · 8583 Message Console (Compose translation of `pda/project/nac.jsx`).
 *
 * Layout: a vertical Column of three panels.
 *   1. Receive pane — raw hex on the left, parsed bits on the right.
 *   2. Send pane    — bit editor on the left, packed wire bytes on the right.
 *   3. Connection footer — TCP/RS232 + host/port/Listen/Connect + status.
 *
 * Wires the UnPack/Pack buttons to [NacPageState] using the active
 * profile's `t_iso8583` rows loaded via [AppServices.iso8583FieldDao].
 * Errors surface via [onLog] at ERROR level.
 */
@Composable
fun NacPage(services: AppServices, onLog: (LogLevel, String) -> Unit) {
    val c = pdaColors()
    val uiScope = rememberCoroutineScope()

    // --- Active profile (BMI on first launch; re-pointable on import) --
    var profileId by remember { mutableStateOf(services.activeProfileId()) }
    var profileVersion by remember { mutableStateOf(0) }
    val profile: Iso8583FieldProfile = remember(profileId, profileVersion) {
        profileId?.let { services.iso8583FieldDao.loadProfile(it) }
            ?: Iso8583FieldProfile.EMPTY
    }
    val parserSpecs: Map<Int, BitSpec> = remember(profile) { profile.fields }
    val profileRows: List<FieldRow> = remember(profile) { profileToRows(profile) }

    // --- Recv pane state -------------------------------------------------
    // Each TCP request and each manual `UnPack` click appends a [RecvEntry]
    // to [recvEntries]. The right-side detail panel always renders the
    // entry whose `seq` matches [recvSelectedSeq] — clicking a card
    // switches selection. [recvDraftHex] is the always-visible top
    // textarea for paste-and-parse; UnPack consumes it, creates a new
    // entry, and clears the draft. The list is capped at [HISTORY_MAX]
    // entries with FIFO eviction so a chatty peer cannot grow it
    // unbounded.
    val recvEntries = remember { mutableStateListOf<RecvEntry>() }
    var recvDraftHex by remember { mutableStateOf("") }
    var recvSelectedSeq by remember { mutableStateOf<Int?>(null) }
    var recvNextSeq by remember { mutableStateOf(1) }
    var recvUnpack by remember { mutableStateOf(true) }
    // Outer-frame length toggle. Old PDA default is all-unchecked binary.
    var recvLengthMode by remember { mutableStateOf(RecvLengthMode.BINARY) }
    // Separate `HexLLVarBits` checkbox for ISO8583 LL/LLL field lengths.
    var recvHexLlVarBits by remember { mutableStateOf(false) }
    var recvDisplayMode by remember { mutableStateOf("hex") } // "hex" | "ascii"

    // --- Send pane state -------------------------------------------------
    // Same model as the Recv pane: every auto-response (Response event)
    // and every manual Pack/Send click appends a [SendEntry]. The right
    // pane shows the entry matching [sendSelectedSeq]. [sendDraftStructured]
    // is the BitEditorList draft for hand-composed responses.
    val sendEntries = remember { mutableStateListOf<SendEntry>() }
    var sendDraftStructured by remember { mutableStateOf("") }
    var sendSelectedSeq by remember { mutableStateOf<Int?>(null) }
    var sendNextSeq by remember { mutableStateOf(1) }
    var lastHistoryContext by remember { mutableStateOf<NacParseContextKey?>(null) }
    var sendAuto by remember { mutableStateOf(true) }
    var sendPack by remember { mutableStateOf(true) }
    var sendPlugin by remember { mutableStateOf(false) }
    var sendArqc by remember { mutableStateOf(false) }
    // Diagnostic stderr trace (`[NAC-DIAG]` prefix). Initial value reflects
    // whatever the JVM started with (env var / sysprop) so a CI launch with
    // `NAC_DIAG=1` shows the chip already lit.
    var sendDiag by remember { mutableStateOf(NacDiag.isEnabled()) }
    // Selected plugin name (matches `t_plugin.name`). Empty = none.
    // Surfaced through the Set Plugin modal (handoff §2 ζ); persisted as
    // `t_paramitem.PluginID` for round-trip with PDA's BMI.dmp.
    var pluginId by remember { mutableStateOf("") }
    var delay by remember { mutableStateOf("0") }
    var idle by remember { mutableStateOf("120") }

    // --- Header strip ----------------------------------------------------
    var header by remember { mutableStateOf("") }
    var keyHex by remember { mutableStateOf("") }

    // Single-key persistence helper. Called from each chip / TextField
    // onChange so a single edit writes only one row. Failures degrade to
    // a WARN log so a transient DB hiccup doesn't drop the in-memory
    // state — the next save overwrites whatever stale row remains.
    fun persistSingle(name: String, value: String) {
        profileId?.let { pid ->
            runCatching { services.nacPageParamDao.setSingle(pid, name, value) }
                .onFailure { onLog(LogLevel.WARN, "Nac persist $name failed: ${it.message}") }
        }
    }

    // History helpers ----------------------------------------------------
    // Caller picks the seq counter via [next] so we keep the
    // monotonic state in the surrounding Composable.
    fun appendRecvEntry(hex: String, parsed: String, source: RecvSource) {
        val seq = recvNextSeq
        recvNextSeq = seq + 1
        recvEntries.add(
            RecvEntry(
                seq = seq,
                hex = hex,
                parsed = parsed,
                source = source,
                timestamp = System.currentTimeMillis(),
            ),
        )
        while (recvEntries.size > HISTORY_MAX) recvEntries.removeAt(0)
        recvSelectedSeq = seq
    }

    fun appendSendEntry(hex: String, structured: String, source: SendSource) {
        val seq = sendNextSeq
        sendNextSeq = seq + 1
        sendEntries.add(
            SendEntry(
                seq = seq,
                hex = hex,
                structured = structured,
                source = source,
                timestamp = System.currentTimeMillis(),
            ),
        )
        while (sendEntries.size > HISTORY_MAX) sendEntries.removeAt(0)
        sendSelectedSeq = seq
    }

    LaunchedEffect(profileId, profileVersion) {
        val current = NacParseContextKey(profileId = profileId, profileVersion = profileVersion)
        if (NacHistoryCache.shouldClear(lastHistoryContext, current)) {
            recvEntries.clear()
            recvSelectedSeq = null
            recvNextSeq = 1
            sendEntries.clear()
            sendSelectedSeq = null
            sendNextSeq = 1
        }
        lastHistoryContext = current
    }

    // Selected-entry views (read-only). Right-side detail panels read
    // from these so a click on any historical card immediately reflects
    // in the parse / wire-bytes view without a ceremony.
    val selectedRecv: RecvEntry? = recvEntries.firstOrNull { it.seq == recvSelectedSeq }
    val selectedSend: SendEntry? = sendEntries.firstOrNull { it.seq == sendSelectedSeq }

    fun activateProfile(newId: Int?) {
        if (newId != profileId) {
            profileId = newId
            profileVersion++
        }
        runCatching { services.setActiveProfileId(newId) }
            .onFailure { onLog(LogLevel.WARN, "Persist active profile failed: ${it.message}") }
        // Hot-swap the running listener's paramId so a profile change
        // (picker, delete + re-import, Load Default) is picked up on the
        // next incoming request without forcing the operator to Stop and
        // Listen again. The lookup is wrapped in a runCatching because
        // activateProfile is called during initial composition before
        // services.nacServerController is reachable in some test harnesses.
        if (newId != null) {
            runCatching {
                val controller = services.nacServerController
                if (controller.isRunning) {
                    controller.updateParamId(newId)
                    onLog(LogLevel.INFO, "Nac: listener rebound to profile $newId")
                }
            }
        }
    }

    // --- Modal state ----------------------------------------------------
    var iso8583ModalOpen by remember { mutableStateOf(false) }
    var selectParamOpen by remember { mutableStateOf(false) }
    // Bumped after every New / Delete / Import to force the profiles list
    // to re-query SysParamDao on the next composition.
    var profilesVersion by remember { mutableStateOf(0) }
    val profiles: List<SysParam> = remember(profilesVersion) {
        runCatching { services.sysParamDao.listAll() }
            .onFailure { onLog(LogLevel.ERROR, "Param list failed: ${it.message}") }
            .getOrDefault(emptyList())
    }

    // --- Rsp Data menu / modal state ------------------------------------
    var rspMenuOpen by remember { mutableStateOf(false) }
    var setRuleOpen by remember { mutableStateOf(false) }
    var setDataOpen by remember { mutableStateOf(false) }
    var setAcKeyOpen by remember { mutableStateOf(false) }
    var setFactorOpen by remember { mutableStateOf(false) }
    var setPluginOpen by remember { mutableStateOf(false) }
    // V11 alignment: top-row dedicated buttons for the five setting
    // dialogs (Protocol / Response / Factor / AcKey / Plugin). The
    // existing dropdown wiring above stays intact so a deep-link from
    // the Send pane's "Rsp Data" menu still works; the new buttons
    // simply provide a faster top-level entry point.
    var settingDialogs by remember { mutableStateOf(NacSettingDialogsState()) }
    var bitDataOpenForDataId by remember { mutableStateOf<Int?>(null) }
    var bitDataOpenForName by remember { mutableStateOf("") }
    // Non-null while SetDataModal is open in picker mode for the rule at
    // this index. Drives both pickerMode and the re-open-SetRuleModal flow.
    var dataPickerForRuleIdx by remember { mutableStateOf<Int?>(null) }

    // --- Modal data state (rsp rule / data / bitdata DAOs land in Phase 2) -
    var rspRulesVersion by remember { mutableStateOf(0) }
    val rspRules: SnapshotStateList<ResponseRule> = remember(profileId, rspRulesVersion) {
        val list = mutableStateListOf<ResponseRule>()
        profileId?.let { id ->
            runCatching { services.rspRuleDao.listForParam(id) }
                .onSuccess { rows -> rows.forEach { list.add(it.toUi()) } }
                .onFailure { onLog(LogLevel.ERROR, "RspRule load failed: ${it.message}") }
        }
        list
    }
    var ruleDatasVersion by remember { mutableStateOf(0) }
    val ruleDatas: SnapshotStateList<RuleData> = remember(profileId, ruleDatasVersion) {
        val list = mutableStateListOf<RuleData>()
        profileId?.let { id ->
            runCatching { services.ruleDataDao.listForParam(id) }
                .onSuccess { rows -> rows.forEach { list.add(it.toUi()) } }
                .onFailure { onLog(LogLevel.ERROR, "RuleData load failed: ${it.message}") }
        }
        list
    }
    val bitDataRowsByDataId = remember { mutableStateMapOf<Int, MutableList<BitDataRow>>() }
    val availableBits: List<Int> = remember(profile) { profile.fields.keys.sorted() }
    // Lookup table for the Response Rule modal — resolves numeric rsp ids
    // back to their RuleData display name. Recomputed when the underlying
    // list changes; toList() forces a snapshot so remember() can observe it.
    val ruleDataNameById: Map<Int, String> = remember(ruleDatas.toList()) {
        ruleDatas.associate { it.id to it.name }
    }

    // --- Connection footer state ----------------------------------------
    var transport by remember { mutableStateOf("tcp") } // "tcp" | "rs232"
    // HOST is informational only — the listen socket binds to 0.0.0.0
    // regardless. We auto-fill it with the machine's LAN IPv4 so the
    // operator can read the address off the screen and point the POS at
    // it without checking system network settings.
    var host by remember { mutableStateOf(detectLocalIpv4()) }
    var port by remember { mutableStateOf("") }
    var client by remember { mutableStateOf("") }
    var connected by remember { mutableStateOf(false) }
    var oneTxn by remember { mutableStateOf(false) }
    var useSsl by remember { mutableStateOf(false) }
    var clientAuth by remember { mutableStateOf(false) }
    // Remote peer address shown in the connection bar in TCP mode. We're
    // a passive host simulator (the listen socket binds, the POS dials
    // in), so without this the operator can't tell which device just
    // connected. Cleared on ClientClosed so the field doesn't show stale
    // info after the peer disconnects. RS232 reuses the manual Client
    // input — only displayed in TCP mode.
    var peerAddress by remember { mutableStateOf<String?>(null) }

    val clipboardManager = LocalClipboardManager.current

    // --- Persisted state hydration --------------------------------------
    // On profile change, pull the persisted snapshot for that paramId from
    // t_paramitem (page=4) and inject it into the UI state. New profiles
    // (no rows yet) get the Snapshot defaults so the initial chip layout
    // matches the previous hard-coded baseline.
    //
    // Placed after every UI state declaration so the LaunchedEffect lambda
    // can write into all of them without forward-reference errors.
    LaunchedEffect(profileId) {
        profileId?.let { pid ->
            runCatching { services.nacPageParamDao.load(pid) }
                .onSuccess { snap ->
                    recvLengthMode = parseRecvLengthMode(snap.recvLengthMode)
                    recvHexLlVarBits = snap.hexLlVarBits
                    header = snap.infoHeader
                    delay = snap.delaySeconds.toString()
                    idle = snap.idleSeconds.toString()
                    sendPlugin = snap.usePlugin
                    sendArqc = snap.enableArqc
                    clientAuth = snap.clientAuth
                    oneTxn = snap.closeAfterSend
                    transport = snap.commType.lowercase() // "TCP" -> "tcp"
                    useSsl = snap.enableSsl
                    pluginId = snap.pluginId
                    // rs232Attr / rs232Port have no UI control yet
                    // (handoff κ/λ) but the DAO still preserves them on save.
                    port = if (snap.tcpPort > 0) snap.tcpPort.toString() else ""
                }
                .onFailure {
                    onLog(LogLevel.WARN, "Nac load page state failed: ${it.message}")
                }
        }
    }

    // --- NAC Listen state ----------------------------------------------
    val nacController: NacServerController = remember(services) { services.nacServerController }
    var listening by remember { mutableStateOf(nacController.isRunning) }
    var lastListenError by remember { mutableStateOf<String?>(null) }

    // Subscribe once per current parse context; unsubscribe on dispose.
    // Events arrive on transport worker threads, so all Compose state
    // mutations are marshalled onto the composable coroutine scope.
    DisposableEffect(nacController, parserSpecs, recvHexLlVarBits) {
        val unsub = nacController.subscribe { event ->
            uiScope.launch {
                when (event) {
                    is NacResponderEvent.Request -> {
                        // First request from a peer means accept() succeeded —
                        // flip the Connected pill so the user sees it.
                        connected = true
                        val hex = Hex.encode(event.bytes, uppercase = true)
                        val parsed = NacPageState.parseRecv(
                            hex = hex,
                            specs = parserSpecs,
                            outerLengthFormat = LengthFormat.NONE,
                            headerHex = "",
                            autoStripTpdu = false,
                            hexLlVarBits = recvHexLlVarBits,
                        ).fold(
                            onSuccess = { it },
                            onFailure = { "// ERROR: ${it.message ?: it.javaClass.simpleName}" },
                        )
                        appendRecvEntry(hex = hex, parsed = parsed, source = RecvSource.RECV)
                    }
                    is NacResponderEvent.Response -> {
                        val hex = Hex.encode(event.bytes, uppercase = true)
                        val structured = NacPageState.parseRecv(
                            hex = hex,
                            specs = parserSpecs,
                            outerLengthFormat = LengthFormat.NONE,
                            headerHex = "",
                            autoStripTpdu = false,
                            hexLlVarBits = recvHexLlVarBits,
                        ).getOrDefault("")
                        appendSendEntry(hex = hex, structured = structured, source = SendSource.AUTO)
                        onLog(LogLevel.INFO, "Nac auto-response: MTI ${event.response.mti}, ${event.bytes.size} bytes")
                    }
                    is NacResponderEvent.MatchedRule -> {
                        onLog(LogLevel.INFO, "Nac rule matched: dataId=${event.match.rule.dataId}")
                    }
                    is NacResponderEvent.NoMatch -> {
                        // Mirrors PDA's "No response rule defined, skipping process."
                        // (reports/16 §8). We log INFO not WARN — with auto-mode off,
                        // an unmatched MTI is a normal "wait for the operator" state,
                        // not an error condition.
                        onLog(
                            LogLevel.INFO,
                            "Nac: no response rule defined for MTI ${event.request.mti}, skipping",
                        )
                    }
                    is NacResponderEvent.Skipped -> {
                        // Auto disabled — request received but the responder
                        // short-circuited. UI surfaces as INFO because this is
                        // the user's own choice (they unchecked Auto), not an
                        // error. Connected pill still flips on so the operator
                        // sees the peer landed.
                        connected = true
                        onLog(
                            LogLevel.INFO,
                            "Nac: Auto disabled, ignored ${event.request.size} bytes (${event.reason})",
                        )
                    }
                    is NacResponderEvent.Error -> {
                        lastListenError = event.cause.message
                        onLog(LogLevel.WARN, "Nac responder error: ${event.cause.message}")
                    }
                    is NacResponderEvent.Arqc -> {
                        onLog(
                            LogLevel.INFO,
                            "Nac ARQC ${event.result::class.simpleName}",
                        )
                    }
                    NacResponderEvent.ClientClosed -> {
                        // Single source of truth for the Connected pill.
                        // Both operator-driven Close and listener Stop flow
                        // through here so the click handler never has to
                        // mutate `connected` itself (handoff §2 ε).
                        connected = false
                        // Drop the resolved peer address so the connection
                        // bar doesn't display stale info after the POS goes
                        // away. The next accept will repopulate via
                        // PeerConnected.
                        peerAddress = null
                    }
                    is NacResponderEvent.PeerConnected -> {
                        // First Request also flips `connected` to true; this
                        // event arrives strictly earlier (right after accept,
                        // before any frame is read), so the bar can show the
                        // remote address immediately even if the POS goes
                        // silent before sending its first request.
                        connected = true
                        peerAddress = "${event.host}:${event.port}"
                    }
                }
            }
        }
        onDispose { unsub() }
    }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        Column(
            Modifier.fillMaxSize().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // ---------- Top toolbar row (title + small fields + Load Param) --
            TopToolbarRow(
                header = header,
                onHeaderChange = {
                    header = it
                    persistSingle(NacPageParam.Key.INFO_HEADER, it)
                },
                keyHex = keyHex,
                onKeyHexChange = { keyHex = it },
                onLoadParam = { selectParamOpen = true },
            )

            // ---------- V11 setting buttons row ------------------------------
            // Five top-level buttons that map 1:1 onto the V11 NAC page's
            // setting dialogs. Each click flips the V11 holder (drives
            // the pure-state test) and the legacy per-modal boolean
            // (drives the actual render block further down). Setting
            // the legacy flag directly avoids a LaunchedEffect mirror
            // and the "re-open same dialog after close" edge case it
            // would create.
            SettingDialogsRow(
                // Without an active profile every modal's persistence
                // path silently no-ops (`profileId?.let { ... }`), which
                // would let the operator believe edits were saved while
                // nothing reached the DB. Disable the buttons so the
                // pre-condition is visible up front.
                enabled = profileId != null,
                onProtocol = {
                    settingDialogs = settingDialogs.show(NacSettingDialog.Protocol)
                    iso8583ModalOpen = true
                },
                onResponse = {
                    settingDialogs = settingDialogs.show(NacSettingDialog.Response)
                    setRuleOpen = true
                },
                onFactor = {
                    settingDialogs = settingDialogs.show(NacSettingDialog.Factor)
                    setFactorOpen = true
                },
                onAcKey = {
                    settingDialogs = settingDialogs.show(NacSettingDialog.AcKey)
                    setAcKeyOpen = true
                },
                onPlugin = {
                    settingDialogs = settingDialogs.show(NacSettingDialog.Plugin)
                    setPluginOpen = true
                },
            )

            // ---------- Recv pane --------------------------------------------
            PdaPanel(modifier = Modifier.fillMaxWidth().weight(1f)) {
                Column(Modifier.fillMaxSize()) {
                    RecvHeaderRow(
                        unpack = recvUnpack,
                        onUnpackToggle = { recvUnpack = !recvUnpack },
                        mode = recvLengthMode,
                        onModeSelect = { newMode ->
                            recvLengthMode = if (recvLengthMode == newMode) RecvLengthMode.BINARY else newMode
                            profileId?.let { pid ->
                                runCatching {
                                    services.nacPageParamDao.setRecvLengthMode(pid, recvLengthMode.name)
                                }.onFailure {
                                    onLog(LogLevel.WARN, "Nac persist RecvLengthMode failed: ${it.message}")
                                }
                            }
                        },
                        hexLlVarBits = recvHexLlVarBits,
                        onHexToggle = {
                            recvHexLlVarBits = !recvHexLlVarBits
                            persistSingle(
                                NacPageParam.Key.HEX_LLVAR_BITS,
                                if (recvHexLlVarBits) "1" else "0",
                            )
                        },
                        displayMode = recvDisplayMode,
                        onDisplayModeChange = { recvDisplayMode = it },
                        onCopy = {
                            // Cope the *currently viewed* Recv entry's raw
                            // bytes as a clean uppercase hex string. Falls
                            // back to a no-op when no entry is selected so
                            // a stray click doesn't blow away whatever the
                            // user already had on their clipboard.
                            val hex = selectedRecv?.hex
                            if (!hex.isNullOrBlank()) {
                                clipboardManager.setText(AnnotatedString(hex))
                                onLog(LogLevel.INFO, "Nac Recv copied #${selectedRecv?.seq}: ${hex.length / 2} bytes")
                            }
                        },
                        onClear = {
                            recvEntries.clear()
                            recvDraftHex = ""
                            recvSelectedSeq = null
                            recvNextSeq = 1
                        },
                        onIso8583 = { iso8583ModalOpen = true },
                        onUnPack = {
                            // UnPack consumes the current draft hex (top
                            // textarea), parses it, and lands the result as a
                            // new entry at the bottom of the list. Auto-
                            // received messages already accumulate via the
                            // Request event handler — UnPack is purely the
                            // manual paste-and-parse path.
                            val draft = recvDraftHex.trim()
                            if (draft.isNotEmpty()) {
                                val canonical = draft.uppercase().replace(Regex("\\s+"), "")
                                NacPageState.parseRecv(
                                    hex = draft,
                                    specs = parserSpecs,
                                    outerLengthFormat = when (recvLengthMode) {
                                        RecvLengthMode.BINARY -> LengthFormat.BINARY
                                        RecvLengthMode.BCD -> LengthFormat.BCD
                                        RecvLengthMode.ASCII -> LengthFormat.ASCII
                                        RecvLengthMode.NONE -> LengthFormat.NONE
                                    },
                                    headerHex = header,
                                    autoStripTpdu = true,
                                    hexLlVarBits = recvHexLlVarBits,
                                ).fold(
                                    onSuccess = {
                                        appendRecvEntry(
                                            hex = canonical,
                                            parsed = it,
                                            source = RecvSource.MANUAL,
                                        )
                                        recvDraftHex = ""
                                        onLog(LogLevel.INFO, "Nac UnPack: ${it.lines().size} lines")
                                    },
                                    onFailure = {
                                        val msg = errorMessageOf(it)
                                        appendRecvEntry(
                                            hex = canonical,
                                            parsed = "// ERROR: $msg",
                                            source = RecvSource.MANUAL,
                                        )
                                        recvDraftHex = ""
                                        onLog(LogLevel.ERROR, "Nac UnPack: $msg")
                                    },
                                )
                            }
                        },
                    )
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        // Raw bytes — left half. Single scrollable card
                        // stack: completed RecvEntries (TCP receives +
                        // manual UnPacks) above an editable `#new` card
                        // pinned at the bottom for paste-and-parse.
                        Column(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        ) {
                            SubHeaderStrip(
                                title = "Raw bytes",
                                pillText = "${recvEntries.size}/$HISTORY_MAX",
                                pillKind = PdaPillKind.Green,
                                pillDot = true,
                                details = null,
                                trailing = null,
                                background = c.surface2,
                            )
                            EntryStack(
                                draft = recvDraftHex,
                                onDraftChange = { recvDraftHex = it },
                                draftPlaceholder = "Paste 8583 wire hex bytes — UnPack appends as a new entry",
                                entries = recvEntries.map { e ->
                                    HistoryCard(
                                        seq = e.seq,
                                        title = "#${e.seq} · ${e.source.tag()} · " +
                                            "${formatEntryTime(e.timestamp)} · ${e.hex.length / 2}B",
                                        body = formatHexBlock(e.hex),
                                    )
                                },
                                selectedSeq = recvSelectedSeq,
                                onSelect = { recvSelectedSeq = it },
                            )
                        }
                        // Right border between two halves
                        Box(Modifier.fillMaxHeight().width(1.dp).background(c.hairline))
                        // Parsed bits — right half. Tracks the selected
                        // entry; falls back to an empty/placeholder state
                        // when nothing is selected.
                        Column(Modifier.weight(1f).fillMaxHeight().background(c.surface2)) {
                            val parsedView = selectedRecv?.parsed.orEmpty()
                            SubHeaderStrip(
                                title = "Unpacked fields",
                                pillText = if (selectedRecv == null) "—" else "${parsedBitsCount(parsedView)} bits set",
                                pillKind = PdaPillKind.Violet,
                                pillDot = false,
                                details = selectedRecv?.let { "Recv #${it.seq}" },
                                trailing = if (selectedRecv == null) null else "MTI ${extractMti(parsedView)}",
                                background = c.surface,
                            )
                            ParsedBitsList(
                                structured = parsedView,
                            )
                        }
                    }
                }
            }

            // ---------- Send pane --------------------------------------------
            PdaPanel(modifier = Modifier.fillMaxWidth().weight(1f)) {
                Column(Modifier.fillMaxSize()) {
                    SendHeaderRow(
                        auto = sendAuto,
                        onAutoToggle = {
                            sendAuto = !sendAuto
                            if (nacController.isRunning) {
                                nacController.updateResponderConfig(autoEnabled = sendAuto)
                            }
                            onLog(LogLevel.INFO, "Nac Auto = $sendAuto")
                        },
                        pack = sendPack, onPackToggle = { sendPack = !sendPack },
                        plugin = sendPlugin,
                        onPluginToggle = {
                            sendPlugin = !sendPlugin
                            persistSingle(NacPageParam.Key.USE_PLUGIN, if (sendPlugin) "1" else "0")
                        },
                        arqc = sendArqc,
                        onArqcToggle = {
                            sendArqc = !sendArqc
                            if (nacController.isRunning) {
                                nacController.updateResponderConfig(arqcEnabled = sendArqc)
                            }
                            persistSingle(NacPageParam.Key.ENABLE_ARQC, if (sendArqc) "1" else "0")
                            onLog(LogLevel.INFO, "Nac ARQC = $sendArqc")
                        },
                        diag = sendDiag,
                        onDiagToggle = {
                            sendDiag = !sendDiag
                            NacDiag.setEnabled(sendDiag)
                            onLog(LogLevel.INFO, "Nac Diag = $sendDiag (stderr [NAC-DIAG] tracing)")
                        },
                        delay = delay,
                        onDelayChange = {
                            delay = it
                            persistSingle(NacPageParam.Key.DELAY_TIME, it.trim().toIntOrNull()?.toString() ?: "0")
                        },
                        idle = idle,
                        onIdleChange = {
                            idle = it
                            persistSingle(NacPageParam.Key.IDLE_TIME, it.trim().toIntOrNull()?.toString() ?: "120")
                        },
                        onRspData = { rspMenuOpen = true },
                        rspMenuExpanded = rspMenuOpen,
                        onRspMenuDismiss = { rspMenuOpen = false },
                        onPickSetRule = { rspMenuOpen = false; setRuleOpen = true },
                        onPickSetData = { rspMenuOpen = false; setDataOpen = true },
                        onPickSetAcKey = { rspMenuOpen = false; setAcKeyOpen = true },
                        onPickSetFactor = { rspMenuOpen = false; setFactorOpen = true },
                        onPickSetPlugin = { rspMenuOpen = false; setPluginOpen = true },
                        enabledSend = connected,
                        onSend = {
                            // Build the wire-bytes payload from the
                            // hand-composed draft, push it through the
                            // active server-to-client channel, then land
                            // both the structured form and the resulting
                            // hex as a new SendEntry. Pack-on routes the
                            // draft through the ISO8583 packer; Pack-off
                            // treats the draft itself as raw hex so the
                            // operator can replay a captured frame
                            // verbatim.
                            val draft = sendDraftStructured
                            val packResult: Pair<ByteArray, String>? = if (sendPack) {
                                NacPageState.packSend(
                                    structured = draft,
                                    specs = parserSpecs,
                                    hexLlVarBits = recvHexLlVarBits,
                                ).fold(
                                    onSuccess = { hex ->
                                        onLog(LogLevel.INFO, "Nac Pack: ${hex.length / 2} bytes")
                                        runCatching { Hex.decode(hex) }
                                            .getOrNull()
                                            ?.let { it to hex.uppercase().replace(Regex("\\s+"), "") }
                                    },
                                    onFailure = {
                                        val msg = errorMessageOf(it)
                                        lastListenError = "Pack failed: $msg"
                                        onLog(LogLevel.ERROR, "Nac Pack: $msg")
                                        null
                                    },
                                )
                            } else {
                                val cleaned = draft.replace(Regex("\\s+"), "")
                                runCatching { Hex.decode(cleaned) }
                                    .onFailure {
                                        val msg = errorMessageOf(it)
                                        lastListenError = "Invalid hex: $msg"
                                        onLog(LogLevel.ERROR, "Nac Send raw hex parse failed: $msg")
                                    }
                                    .getOrNull()
                                    ?.let { it to cleaned.uppercase() }
                            }
                            if (packResult != null) {
                                val (payload, hex) = packResult
                                when (val outcome = nacController.sendNow(payload)) {
                                    is SendOutcome.Sent -> {
                                        lastListenError = null
                                        appendSendEntry(
                                            hex = hex,
                                            structured = draft,
                                            source = SendSource.MANUAL,
                                        )
                                        sendDraftStructured = ""
                                        onLog(
                                            LogLevel.INFO,
                                            "Nac Send → ${payload.size}B (wire ${outcome.bytesWritten}B)",
                                        )
                                    }
                                    SendOutcome.NoActiveClient -> {
                                        lastListenError = "Work Socket was not connected"
                                        onLog(LogLevel.WARN, "Nac Send: no active client")
                                    }
                                    is SendOutcome.WriteFailed -> {
                                        val msg = outcome.cause.message ?: outcome.cause.javaClass.simpleName
                                        lastListenError = "TCP send package failed: $msg"
                                        onLog(LogLevel.ERROR, "Nac Send write failed: $msg")
                                    }
                                }
                            }
                        },
                        onClear = {
                            sendEntries.clear()
                            sendDraftStructured = ""
                            sendSelectedSeq = null
                            sendNextSeq = 1
                        },
                        onCopy = {
                            // Symmetric with the Recv-pane Copy: pull the
                            // currently viewed Send entry's wire bytes
                            // (post-pack hex) onto the clipboard so the
                            // operator can paste it into capture tools or
                            // diff against an expected response. No-op
                            // when nothing is selected.
                            val hex = selectedSend?.hex
                            if (!hex.isNullOrBlank()) {
                                clipboardManager.setText(AnnotatedString(hex))
                                onLog(LogLevel.INFO, "Nac Send copied #${selectedSend?.seq}: ${hex.length / 2} bytes")
                            }
                        },
                    )
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        // Structured-edit card stack — left half.
                        // Auto-responses (TCP Response events) and manual
                        // Packs both land here as completed cards above
                        // the editable `#new` slot, mirroring the Recv
                        // pane's layout for symmetry.
                        Column(Modifier.weight(1.1f).fillMaxHeight().background(c.surface)) {
                            EntryStack(
                                draft = sendDraftStructured,
                                onDraftChange = { sendDraftStructured = it },
                                draftPlaceholder = "Compose 8583 fields here, then Send — or wait for an auto-response.",
                                entries = sendEntries.map { e ->
                                    HistoryCard(
                                        seq = e.seq,
                                        title = "#${e.seq} · ${e.source.tag()} · " +
                                            "${formatEntryTime(e.timestamp)} · " +
                                            "MTI ${extractMti(e.structured).ifBlank { "—" }} · " +
                                            "${e.hex.length / 2}B",
                                        body = e.structured.ifBlank { formatHexBlock(e.hex) },
                                    )
                                },
                                selectedSeq = sendSelectedSeq,
                                onSelect = { sendSelectedSeq = it },
                            )
                        }
                        Box(Modifier.fillMaxHeight().width(1.dp).background(c.hairline))
                        // Parsed bits for the SELECTED Send entry — right
                        // half. Mirrors the Recv pane's "Unpacked fields"
                        // layout so the operator can read the outgoing
                        // message field-by-field instead of re-decoding hex
                        // by eye. Re-parses the wire bytes on demand —
                        // `autoStripTpdu = true` handles the legacy 5-byte
                        // TPDU that NacAutoResponder prepends to auto
                        // responses; manual sends carry no TPDU and pass
                        // through the heuristic unchanged.
                        Column(Modifier.weight(1f).fillMaxHeight().background(c.surface2)) {
                            val sendParsedView = remember(
                                selectedSend?.hex,
                                parserSpecs,
                                recvHexLlVarBits,
                                profile,
                            ) {
                                selectedSend?.hex
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { hex ->
                                        NacPageState.parseRecv(
                                            hex = hex,
                                            specs = parserSpecs,
                                            outerLengthFormat = LengthFormat.NONE,
                                            headerHex = "",
                                            autoStripTpdu = true,
                                            hexLlVarBits = recvHexLlVarBits,
                                        ).getOrDefault("")
                                    }
                                    .orEmpty()
                            }
                            SubHeaderStrip(
                                title = "Unpacked fields",
                                pillText = if (selectedSend == null) "—"
                                else "${parsedBitsCount(sendParsedView)} bits set",
                                pillKind = PdaPillKind.Violet,
                                pillDot = false,
                                details = selectedSend?.let { "Send #${it.seq}" },
                                trailing = if (selectedSend == null) null
                                else "MTI ${extractMti(sendParsedView)}",
                                background = c.surface,
                            )
                            ParsedBitsList(structured = sendParsedView)
                        }
                    }
                }
            }

            // ---------- Connection footer ------------------------------------
            ConnectionFooter(
                transport = transport,
                onTransportChange = {
                    transport = it
                    // UI uses lowercase "tcp" / "rs232"; BMI stores "TCP" / "RS232".
                    persistSingle(NacPageParam.Key.COMM_TYPE, when (it) {
                        "rs232" -> "0"
                        else -> "1"
                    })
                },
                host = host,
                onHostChange = { host = it },
                port = port,
                onPortChange = {
                    port = it
                    // 0 / blank persist as 0 (PDA "no port configured" state).
                    persistSingle(NacPageParam.Key.TCP_PORT, it.trim().toIntOrNull()?.toString() ?: "0")
                },
                client = client,
                onClientChange = { client = it },
                peerAddress = peerAddress,
                oneTxn = oneTxn,
                onOneTxnToggle = {
                    oneTxn = !oneTxn
                    persistSingle(NacPageParam.Key.CLOSE_AFTER_SEND, if (oneTxn) "1" else "0")
                },
                useSsl = useSsl,
                onSslToggle = {
                    useSsl = !useSsl
                    persistSingle(NacPageParam.Key.ENABLE_SSL, if (useSsl) "1" else "0")
                },
                clientAuth = clientAuth,
                onClientAuthToggle = {
                    clientAuth = !clientAuth
                    persistSingle(NacPageParam.Key.CLIENT_AUTH, if (clientAuth) "1" else "0")
                },
                connected = connected,
                listening = listening,
                // While running, the Stop button must stay live; otherwise
                // Listen needs a loaded profile and a parseable port. HOST
                // is purely an informational display (the listen socket
                // always binds to 0.0.0.0), so we deliberately do not gate
                // on it.
                listenEnabled = listening || (
                    profileId != null &&
                        (port.trim().toIntOrNull() ?: -1) in 0..65_535
                    ),
                onListen = {
                    if (listening) {
                        runCatching { nacController.stop() }
                            .onSuccess {
                                listening = false
                                onLog(LogLevel.INFO, "Nac Listen stopped")
                            }
                            .onFailure {
                                onLog(LogLevel.ERROR, "Nac Listen stop failed: ${it.message}")
                            }
                    } else {
                        val pid = profileId
                        val portInt = port.trim().toIntOrNull()
                        when {
                            pid == null -> onLog(
                                LogLevel.ERROR,
                                "Nac Listen: no active profile (use Load Param first)",
                            )
                            portInt == null || portInt !in 0..65_535 -> onLog(
                                LogLevel.ERROR,
                                "Nac Listen: port must be 0..65535, got '$port'",
                            )
                            else -> runCatching {
                                lastListenError = null
                                val frameHeader = if (header.isBlank()) {
                                    ByteArray(0)
                                } else {
                                    Hex.decode(header)
                                }
                                // RS232 reuses the manual Client input as the
                                // serial port name (e.g. "/dev/tty.usbserial-A1"
                                // or "COM3") — see ConnectionFooter docs. When
                                // empty, NacServerController emits a clear
                                // Error event.
                                val nacTransport = if (transport == "rs232") {
                                    NacTransport.RS232
                                } else {
                                    NacTransport.TCP
                                }
                                val serialCfg: SerialConfig? = if (nacTransport == NacTransport.RS232) {
                                    val portName = client.trim()
                                    if (portName.isEmpty()) null else SerialConfig(portName = portName)
                                } else {
                                    null
                                }
                                nacController.start(
                                    NacServerController.Config(
                                        paramId = pid,
                                        port = portInt,
                                        idleTimeoutSeconds = idle.trim().toIntOrNull()?.coerceAtLeast(1) ?: 60,
                                        oneTxn = oneTxn,
                                        frameSpec = when (recvLengthMode) {
                                            RecvLengthMode.BINARY -> FrameSpec(LengthFormat.BINARY, frameHeader)
                                            RecvLengthMode.BCD -> FrameSpec(LengthFormat.BCD, frameHeader)
                                            RecvLengthMode.ASCII -> FrameSpec(LengthFormat.ASCII, frameHeader)
                                            // No-length frames cannot be served by NacTcpServer
                                            // (it requires a length-prefixed format); fall back to BCD.
                                            RecvLengthMode.NONE -> FrameSpec(LengthFormat.BCD, frameHeader)
                                        },
                                        // SSL: useSsl + clientAuth flow into NacServerController,
                                        // which synthesises a self-signed dev keystore via
                                        // DevKeystore.loadOrCreate (cached under ~/.pda-cross/).
                                        // Mirrors the original PDA's "Gen Certs" semantics
                                        // (reports/12 §8) — there's no UI control to import a
                                        // user-supplied cert.
                                        useSsl = useSsl,
                                        clientAuth = clientAuth,
                                        responseDelaySeconds = delay.trim().toIntOrNull()
                                            ?.coerceAtLeast(0) ?: 0,
                                        autoEnabled = sendAuto,
                                        enableArqc = sendArqc,
                                        transport = nacTransport,
                                        serialConfig = serialCfg,
                                    ),
                                )
                            }.onSuccess {
                                // RS232's start() may report failure via an
                                // Error event rather than throwing (missing
                                // port name, unknown COM port, NONE length
                                // spec). Reflect that via isRunning so the
                                // UI doesn't show "Listening" on a transport
                                // that never opened.
                                if (nacController.isRunning) {
                                    listening = true
                                    val where = if (transport == "rs232") {
                                        "RS232 ${client.ifBlank { "(no port)" }}"
                                    } else {
                                        "port ${nacController.boundPort()}"
                                    }
                                    onLog(LogLevel.INFO, "Nac Listen started on $where")
                                } else {
                                    listening = false
                                    onLog(LogLevel.ERROR, "Nac Listen start failed (see Error events)")
                                }
                            }.onFailure {
                                onLog(LogLevel.ERROR, "Nac Listen start failed: ${it.message}")
                            }
                        }
                    }
                },
                onCloseClick = {
                    // Mirrors PDA Close button (1020): only the per-client
                    // socket is dropped; the listener stays bound so the
                    // next POS connection is accepted normally. NAC is a
                    // passive host simulator — there is no outbound Connect
                    // gesture, so the button is always Close. Common use:
                    // operator wants to simulate "no response" by closing
                    // the work socket without sending a reply.
                    // The pill flip is handled by the ClientClosed event
                    // dispatched from the controller — handoff §2 ε.
                    if (nacController.closeCurrentClient()) {
                        onLog(LogLevel.INFO, "Nac client closed (listener still bound)")
                    } else {
                        onLog(LogLevel.WARN, "Nac Close: no active client")
                    }
                },
            )
        }
        // --- Modal stack ---
        if (iso8583ModalOpen) {
            // Hold the editable copy locally so Cancel reverts cleanly. We
            // re-key on `profileVersion` so a successful Accept-then-reopen
            // pulls in the freshly-persisted rows without stale edits.
            val editingRows = remember(profileVersion, iso8583ModalOpen) {
                mutableStateListOf<FieldRow>().apply { addAll(profileRows) }
            }
            Iso8583BitsModal(
                onDismiss = {
                    iso8583ModalOpen = false
                    settingDialogs = settingDialogs.hide(NacSettingDialog.Protocol)
                },
                rows = editingRows,
                canEdit = profileId != null,
                onAdd = {
                    // Pick the smallest free bit in 2..128 (mirrors
                    // FieldEditorState.addRow). Bit 1 is reserved for the
                    // secondary-bitmap flag and never edited.
                    val used = editingRows.map { it.bit }.toSet()
                    val nextBit = (2..128).firstOrNull { it !in used }
                    if (nextBit != null) {
                        editingRows.add(
                            FieldRow(
                                bit = nextBit,
                                name = "",
                                dataType = DataType.N,
                                lengthType = LengthType.LLVAR,
                                maxLength = 1,
                                alignment = IsoAlignment.AUTO,
                                padding = "",
                            ),
                        )
                        // Keep the user-facing list bit-sorted to match the
                        // PDA's `ORDER BY abs(bitno) ASC` query.
                        val sorted = editingRows.sortedBy { kotlin.math.abs(it.bit) }
                        editingRows.clear()
                        editingRows.addAll(sorted)
                    }
                },
                onUpdate = { idx, r ->
                    if (idx in editingRows.indices) {
                        editingRows[idx] = r
                        // Re-sort defensively so a renumber settles on the
                        // next render, matching FieldEditorState.updateRow.
                        val sorted = editingRows.sortedBy { kotlin.math.abs(it.bit) }
                        editingRows.clear()
                        editingRows.addAll(sorted)
                    }
                },
                onDelete = { idx ->
                    if (idx in editingRows.indices) editingRows.removeAt(idx)
                },
                onLoadDefault = {
                    val oldId = profileId
                    runCatching {
                        val dmp = AppBootstrap.bundledDmpResource()
                            .invoke()
                            .use { it.readBytes().toString(Charsets.UTF_8) }
                        val report = DmpImporter(services.database).import(dmp)
                        if (!report.success) {
                            throw IllegalStateException(
                                "DMP import failed at line ${report.failedLine}: ${report.errorMessage}",
                            )
                        }
                        report.profileId
                            ?: throw IllegalStateException("DMP import produced no profile id")
                    }
                        .onSuccess { newId ->
                            activateProfile(newId)
                            // Garbage-collect the previous profile so t_sysparam
                            // doesn't accumulate one orphan per Load Default.
                            // Skip if the importer somehow allocated the same id
                            // (shouldn't happen given allocateId() returns max+1).
                            if (oldId != null && oldId != newId) {
                                runCatching {
                                    services.iso8583FieldDao.deleteProfile(oldId)
                                    services.rspRuleDao.deleteAllForParam(oldId)
                                    services.bitDataDao.deleteAllForParam(oldId)
                                    services.ruleDataDao.listForParam(oldId).forEach {
                                        services.ruleDataDao.delete(oldId, it.id)
                                    }
                                    services.sysParamDao.delete(oldId)
                                }.onFailure {
                                    onLog(LogLevel.WARN, "Iso8583 Bits: cleanup of old profile $oldId failed: ${it.message}")
                                }
                            }
                            onLog(LogLevel.INFO, "Iso8583 Bits: replaced profile $oldId with default BMI ($newId)")
                        }
                        .onFailure {
                            onLog(LogLevel.ERROR, "Iso8583 Bits: load default failed: ${it.message}")
                        }
                },
                onLoadBasic = { variant ->
                    // CUP / EDC templates aren't bundled in this build. Stubbed
                    // log; wire actual templates once the DMP files ship.
                    onLog(
                        LogLevel.WARN,
                        "Iso8583 Bits: Load Basic ($variant) not yet bundled — pending CUP/EDC DMP templates",
                    )
                },
                onSave = { newRows ->
                    val id = profileId
                    if (id == null) {
                        // The Settings-row Protocol button is already
                        // disabled when profileId is null, but the legacy
                        // "Rsp Data" dropdown can still open this modal,
                        // so guard the save path explicitly instead of
                        // letting profileId?.let drop the rows on the floor.
                        onLog(LogLevel.ERROR, "Iso8583 Bits save: no active profile")
                    } else {
                        // TODO: surface validation failures inline once we
                        // wire FieldEditorState's checks into the modal.
                        runCatching { services.iso8583FieldDao.saveProfile(id, rowsToProfile(newRows)) }
                            .onSuccess {
                                profileVersion++
                                onLog(LogLevel.INFO, "Iso8583 Bits: saved ${newRows.size} fields to profile $id")
                            }
                            .onFailure {
                                onLog(LogLevel.ERROR, "Iso8583 Bits: save failed: ${it.message}")
                            }
                    }
                    iso8583ModalOpen = false
                    settingDialogs = settingDialogs.hide(NacSettingDialog.Protocol)
                },
            )
        }
        if (setRuleOpen) {
            SetRuleModal(
                onDismiss = {
                    setRuleOpen = false
                    settingDialogs = settingDialogs.hide(NacSettingDialog.Response)
                },
                rules = rspRules,
                availableBits = availableBits,
                ruleDataNameById = ruleDataNameById,
                onAdd = {
                    val pid = profileId
                    if (pid == null) {
                        onLog(LogLevel.ERROR, "RspRule add: no active profile")
                        return@SetRuleModal
                    }
                    // Refuse a second blank row — the (msg, proc, bit, crit,
                    // offset) key is identical, so the DAO would silently
                    // collapse it into an UPDATE and the operator would
                    // see the list size stay flat with no error.
                    if (rspRules.any { it.msg.isBlank() && it.proc.isBlank() }) {
                        onLog(LogLevel.WARN, "RspRule add: blank row already exists; fill it first")
                        return@SetRuleModal
                    }
                    val blank = ResponseRule(msg = "", proc = "")
                    runCatching { services.rspRuleDao.upsert(blank.toStorage(pid)) }
                        .onSuccess {
                            rspRulesVersion++
                            onLog(LogLevel.INFO, "RspRule added (blank)")
                        }
                        .onFailure { onLog(LogLevel.ERROR, "RspRule add failed: ${it.message}") }
                },
                onUpdate = { idx, r ->
                    if (idx !in rspRules.indices) return@SetRuleModal
                    val pid = profileId
                    if (pid == null) {
                        onLog(LogLevel.ERROR, "RspRule update: no active profile")
                        return@SetRuleModal
                    }
                    val old = rspRules[idx]
                    runCatching {
                        // Whole delete+upsert runs as one transaction so
                        // we never observe an intermediate "old gone, new
                        // not yet in" state on a concurrent matcher read.
                        services.database.withTransaction {
                            if (rowKeyChanged(old, r)) {
                                services.rspRuleDao.delete(
                                    paramId = pid,
                                    msgCode = old.msg,
                                    procCode = old.proc,
                                    bitNo = parseBitNo(old.bit),
                                    criteria = criteriaLabelToCode(old.crit),
                                    offset = old.off.toIntOrNull() ?: 0,
                                )
                            }
                            services.rspRuleDao.upsert(r.toStorage(pid))
                        }
                    }.onSuccess {
                        // Bump version so a subsequent reopen reflects any
                        // DAO-side normalisation (trim, type coercion); the
                        // in-memory write keeps the editor responsive in
                        // the meantime.
                        rspRules[idx] = r
                        rspRulesVersion++
                    }.onFailure {
                        // Force a reload so the UI cannot drift from DB
                        // state when the transaction rolled back mid-way.
                        rspRulesVersion++
                        onLog(LogLevel.ERROR, "RspRule update failed: ${it.message}")
                    }
                },
                onDelete = { idx ->
                    if (idx !in rspRules.indices) return@SetRuleModal
                    val pid = profileId
                    if (pid == null) {
                        onLog(LogLevel.ERROR, "RspRule delete: no active profile")
                        return@SetRuleModal
                    }
                    val old = rspRules[idx]
                    runCatching {
                        services.rspRuleDao.delete(
                            paramId = pid,
                            msgCode = old.msg,
                            procCode = old.proc,
                            bitNo = parseBitNo(old.bit),
                            criteria = criteriaLabelToCode(old.crit),
                            offset = old.off.toIntOrNull() ?: 0,
                        )
                    }.onSuccess { deleted ->
                        if (deleted) {
                            rspRules.removeAt(idx)
                            onLog(LogLevel.INFO, "RspRule deleted")
                        } else {
                            // DB and UI disagreed; resync rather than
                            // silently popping a row that wasn't there.
                            onLog(LogLevel.WARN, "RspRule delete: row not in DB, refreshing")
                            rspRulesVersion++
                        }
                    }.onFailure {
                        onLog(LogLevel.ERROR, "RspRule delete failed: ${it.message}")
                        rspRulesVersion++
                    }
                },
                onPick = { idx ->
                    // Hide SetRuleModal but keep its surrounding state alive,
                    // open SetDataModal in picker mode for the chosen row.
                    dataPickerForRuleIdx = idx
                    setRuleOpen = false
                    setDataOpen = true
                },
            )
        }
        if (setDataOpen) {
            SetDataModal(
                onDismiss = {
                    // If we got here from the rule modal (picker mode),
                    // bounce back instead of just closing — the operator
                    // expects the rule list to still be on screen.
                    if (dataPickerForRuleIdx != null) {
                        dataPickerForRuleIdx = null
                        setDataOpen = false
                        setRuleOpen = true
                    } else {
                        setDataOpen = false
                    }
                },
                rules = ruleDatas,
                pickerMode = dataPickerForRuleIdx != null,
                onPickEntry = { id ->
                    val ruleIdx = dataPickerForRuleIdx ?: return@SetDataModal
                    val pid = profileId
                    if (pid == null) {
                        onLog(LogLevel.ERROR, "RspRule pick: no active profile")
                    } else {
                        val updated = pickRuleDataForResponseRule(rspRules, ruleIdx, id)
                        if (updated == null) {
                            onLog(LogLevel.WARN, "RspRule pick: stale rule index, refreshing")
                            rspRulesVersion++
                        } else {
                            runCatching { services.rspRuleDao.upsert(updated.toStorage(pid)) }
                                .onSuccess {
                                    rspRules[ruleIdx] = updated
                                    rspRulesVersion++
                                    onLog(LogLevel.INFO, "RspRule rsp set to dataset #$id")
                                }
                                .onFailure {
                                    rspRulesVersion++
                                    onLog(LogLevel.ERROR, "RspRule pick failed: ${it.message}")
                                }
                        }
                    }
                    dataPickerForRuleIdx = null
                    setDataOpen = false
                    setRuleOpen = true
                },
                onNew = {
                    val pid = profileId
                    if (pid == null) {
                        onLog(LogLevel.ERROR, "RuleData new: no active profile")
                        return@SetDataModal
                    }
                    runCatching {
                        // Single locked allocate-then-insert; without it
                        // two near-simultaneous "New" clicks could both
                        // see the same MAX(id) and produce a phantom row.
                        // A non-empty default name lets the operator tell
                        // multiple new rows apart before they're renamed.
                        services.ruleDataDao.allocateAndInsert(pid, name = "Dataset")
                    }.onSuccess { newId ->
                        ruleDatasVersion++
                        onLog(LogLevel.INFO, "RuleData created (id=$newId)")
                    }.onFailure { onLog(LogLevel.ERROR, "RuleData new failed: ${it.message}") }
                },
                onSelect = { /* highlight only — no persistence */ },
                onOpen = { id ->
                    setDataOpen = false
                    bitDataOpenForDataId = id
                    bitDataOpenForName = ruleDatas.firstOrNull { it.id == id }?.name ?: ""
                    // Populate the bit-data list for this dataset on first open.
                    profileId?.let { pid ->
                        runCatching { services.bitDataDao.listForDataset(pid, id) }
                            .onSuccess { rows ->
                                bitDataRowsByDataId[id] = rows.map { it.toUi() }.toMutableStateList()
                            }
                            .onFailure { onLog(LogLevel.ERROR, "BitData load failed: ${it.message}") }
                    }
                },
                onDelete = { id ->
                    val pid = profileId
                    if (pid == null) {
                        onLog(LogLevel.ERROR, "RuleData delete: no active profile")
                        return@SetDataModal
                    }
                    runCatching {
                        // One transaction over three writes so deleting a
                        // dataset never leaves orphan rules pointing to a
                        // missing dataid (which the matcher silently turns
                        // into empty-body responses) or orphan bit-data
                        // rows that come back to haunt the next id reuse.
                        services.database.withTransaction {
                            services.rspRuleDao.retargetDataId(pid, oldDataId = id, newDataId = 0)
                            services.bitDataDao.deleteDataset(pid, id)
                            services.ruleDataDao.delete(pid, id)
                        }
                    }.onSuccess {
                        ruleDatasVersion++
                        // Refresh the rule list too — retargetDataId may
                        // have cleared the `rsp` cell of one or more rows.
                        rspRulesVersion++
                        bitDataRowsByDataId.remove(id)
                        onLog(LogLevel.INFO, "RuleData deleted (id=$id)")
                    }.onFailure {
                        ruleDatasVersion++
                        rspRulesVersion++
                        onLog(LogLevel.ERROR, "RuleData delete failed: ${it.message}")
                    }
                },
                onRename = { id, newName ->
                    val pid = profileId
                    if (pid == null) {
                        onLog(LogLevel.ERROR, "RuleData rename: no active profile")
                        return@SetDataModal
                    }
                    runCatching {
                        services.ruleDataDao.upsert(StorageRuleData(paramId = pid, id = id, name = newName))
                    }.onSuccess { ruleDatasVersion++ }
                        .onFailure {
                            ruleDatasVersion++
                            onLog(LogLevel.ERROR, "RuleData rename failed: ${it.message}")
                        }
                },
            )
        }
        if (setAcKeyOpen) {
            // Snapshot the keys at modal-open time. Save replaces the
            // whole table (delete-then-insert) so editing here is fully
            // self-contained — no per-row dirty tracking.
            val snapshot = remember(setAcKeyOpen) { services.acKeyDao.listAll() }
            cross.pda.app.ui.dialogs.SetAcKeyModal(
                profileName = profileId?.let { id ->
                    services.sysParamDao.listAll().firstOrNull { it.id == id }?.name
                } ?: "",
                initial = snapshot,
                onDismiss = {
                    setAcKeyOpen = false
                    settingDialogs = settingDialogs.hide(NacSettingDialog.AcKey)
                },
                onSave = { rows ->
                    runCatching {
                        services.acKeyDao.listAll().forEach { services.acKeyDao.delete(it.pan) }
                        rows.forEach { services.acKeyDao.upsert(it) }
                    }.onSuccess {
                        onLog(LogLevel.INFO, "Nac AcKey saved: ${rows.size} keys")
                    }.onFailure {
                        onLog(LogLevel.ERROR, "Nac AcKey save failed: ${it.message}")
                    }
                    setAcKeyOpen = false
                    settingDialogs = settingDialogs.hide(NacSettingDialog.AcKey)
                },
            )
        }
        if (setFactorOpen) {
            // Same delete-then-insert convention as SetAcKey: the modal
            // edits a self-contained list and the Save callback rewrites
            // the whole `t_arqc_factor` slice for this profile.
            val pid = profileId
            val snapshot = remember(setFactorOpen, pid) {
                pid?.let { services.arqcFactorDao.listForParam(it) } ?: emptyList()
            }
            cross.pda.app.ui.dialogs.SetFactorModal(
                profileName = pid?.let { id ->
                    services.sysParamDao.listAll().firstOrNull { it.id == id }?.name
                } ?: "",
                initial = snapshot,
                onDismiss = {
                    setFactorOpen = false
                    settingDialogs = settingDialogs.hide(NacSettingDialog.Factor)
                },
                onSave = { rows ->
                    val id = pid
                    if (id == null) {
                        onLog(LogLevel.ERROR, "Nac ArqcFactor save: no active profile")
                    } else {
                        runCatching {
                            services.database.withTransaction {
                                services.arqcFactorDao.deleteAllForParam(id)
                                rows.forEach { services.arqcFactorDao.upsert(it.copy(paramId = id)) }
                            }
                        }.onSuccess {
                            onLog(LogLevel.INFO, "Nac ArqcFactor saved: ${rows.size} factors")
                        }.onFailure {
                            onLog(LogLevel.ERROR, "Nac ArqcFactor save failed: ${it.message}")
                        }
                    }
                    setFactorOpen = false
                    settingDialogs = settingDialogs.hide(NacSettingDialog.Factor)
                },
            )
        }
        if (setPluginOpen) {
            // Read-only browse + select. The modal does not insert/delete
            // t_plugin rows — adding a row that the deferred plugin SPI
            // (handoff §2 κ) cannot dispatch to is meaningless. Selection
            // persists immediately so when the SPI lands, the active
            // plugin name is already on the profile.
            val pid = profileId
            val snapshot = remember(setPluginOpen) {
                runCatching { services.pluginDao.listAll() }
                    .onFailure { onLog(LogLevel.ERROR, "Plugin list failed: ${it.message}") }
                    .getOrDefault(emptyList())
            }
            cross.pda.app.ui.dialogs.SetPluginModal(
                profileName = pid?.let { id ->
                    services.sysParamDao.listAll().firstOrNull { it.id == id }?.name
                } ?: "",
                plugins = snapshot,
                initialSelectedName = pluginId,
                onDismiss = {
                    setPluginOpen = false
                    settingDialogs = settingDialogs.hide(NacSettingDialog.Plugin)
                },
                onSave = { name ->
                    pluginId = name
                    persistSingle(NacPageParam.Key.PLUGIN_ID, name)
                    onLog(
                        LogLevel.INFO,
                        if (name.isBlank()) "Nac Plugin cleared" else "Nac Plugin set: $name",
                    )
                    setPluginOpen = false
                    settingDialogs = settingDialogs.hide(NacSettingDialog.Plugin)
                },
            )
        }
        bitDataOpenForDataId?.let { dataId ->
            val rows = bitDataRowsByDataId.getOrPut(dataId) { mutableStateListOf() }
            // Persist on every per-action callback so a request that
            // arrives mid-edit applies the row the operator just added /
            // changed / deleted, instead of the snapshot last seen at
            // open time. saveDataset is itself transactional.
            val persist: () -> Unit = persist@{
                val pid = profileId ?: run {
                    onLog(LogLevel.ERROR, "BitData save: no active profile")
                    return@persist
                }
                runCatching {
                    services.bitDataDao.saveDataset(
                        pid, dataId,
                        rows.map { it.toStorage(pid, dataId) },
                    )
                }.onFailure { onLog(LogLevel.ERROR, "BitData save failed: ${it.message}") }
            }
            BitDataModal(
                onDismiss = {
                    // Add / Update / Delete each persist on commit, so a
                    // dismiss does not need to write again — the row set
                    // is already in DB.
                    bitDataOpenForDataId = null
                    bitDataOpenForName = ""
                    // Pop back to the SetData list rather than dropping
                    // the operator straight onto the page — they almost
                    // always opened BitData by clicking "···" inside it.
                    setDataOpen = true
                },
                name = bitDataOpenForName,
                rows = rows,
                availableBits = availableBits,
                onAdd = {
                    rows.add(BitDataRow(bit = "", rule = ""))
                    persist()
                },
                onUpdate = { idx, r ->
                    if (idx in rows.indices) {
                        rows[idx] = r
                        persist()
                    }
                },
                onDelete = { idx ->
                    if (idx in rows.indices) {
                        rows.removeAt(idx)
                        persist()
                    }
                },
            )
        }
        if (selectParamOpen) {
            SelectParamModal(
                onDismiss = { selectParamOpen = false },
                profiles = profiles,
                activeId = profileId,
                onAccept = { selectedIds ->
                    selectedIds.firstOrNull()?.let { newId ->
                        if (newId != profileId) {
                            activateProfile(newId)
                            onLog(LogLevel.INFO, "Switched active profile to id=$newId")
                        }
                    }
                    selectParamOpen = false
                },
                onNew = {
                    runCatching {
                        val newId = services.sysParamDao.allocateId()
                        services.sysParamDao.upsert(newId, "New Parameter")
                        profilesVersion++
                        onLog(LogLevel.INFO, "Param New: created blank profile id=$newId")
                    }.onFailure {
                        onLog(LogLevel.ERROR, "Param New failed: ${it.message}")
                    }
                },
                onDelete = { id ->
                    runCatching {
                        // If the operator deletes the profile that the listener is
                        // actively bound to, stop the listener first. Otherwise there's
                        // a race window where requests arriving between the table wipes
                        // and the activateProfile() rebind would parse against an empty
                        // profile and crash. The hot-reload in commit 5fbeb3a recovers
                        // after the dust settles, but stopping cleanly is better UX.
                        if (nacController.isRunning && profileId == id) {
                            runCatching { nacController.stop() }
                                .onSuccess {
                                    listening = false
                                    onLog(LogLevel.INFO, "Nac: stopped listener before deleting active profile $id")
                                }
                                .onFailure {
                                    onLog(LogLevel.WARN, "Nac: stop before delete failed: ${it.message}")
                                }
                        }
                        // Delete every table that keys on `paramid` so we
                        // never leave dangling rows after t_sysparam.delete.
                        services.iso8583FieldDao.deleteProfile(id)
                        services.rspRuleDao.deleteAllForParam(id)
                        services.bitDataDao.deleteAllForParam(id)
                        services.ruleDataDao.listForParam(id).forEach {
                            services.ruleDataDao.delete(id, it.id)
                        }
                        services.sysParamDao.delete(id)
                        profilesVersion++
                        if (profileId == id) {
                            activateProfile(services.activeProfileId())
                        }
                        onLog(LogLevel.INFO, "Param Delete: removed profile id=$id")
                    }.onFailure {
                        onLog(LogLevel.ERROR, "Param Delete failed: ${it.message}")
                    }
                },
                onImport = {
                    val picked = pickOpenDmpFile()
                    if (picked != null) {
                        runCatching {
                            val report = DmpImporter(services.database).import(picked.readBytes())
                            if (!report.success) {
                                error(report.errorMessage ?: "import failed")
                            }
                            val newId = report.profileId ?: error("import produced no profileId")
                            profilesVersion++
                            activateProfile(newId)
                            onLog(LogLevel.INFO, "Imported ${picked.name} as profile $newId")
                        }.onFailure {
                            onLog(LogLevel.ERROR, "Param Import failed: ${it.message}")
                        }
                    }
                },
                onExport = { id ->
                    val defaultName = profiles.firstOrNull { it.id == id }?.name
                        ?.let { "$it.dmp" }
                        ?: "profile-$id.dmp"
                    val target = pickSaveDmpFile(defaultName = defaultName)
                    if (target != null) {
                        runCatching {
                            val content = DmpExporter(services.database).export(id)
                            target.writeText(content)
                            onLog(LogLevel.INFO, "Exported profile $id to ${target.name}")
                        }.onFailure {
                            onLog(LogLevel.ERROR, "Param Export failed: ${it.message}")
                        }
                    }
                },
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Top toolbar
// ---------------------------------------------------------------------------

@Composable
private fun TopToolbarRow(
    header: String,
    onHeaderChange: (String) -> Unit,
    keyHex: String,
    onKeyHexChange: (String) -> Unit,
    onLoadParam: () -> Unit,
) {
    val c = pdaColors()
    // Bottom-align the row so the title, the two label+input fields and the
    // Load Param button share a single baseline at the input's bottom edge —
    // CenterVertically here would float the single-line title and button to
    // the row centre while the taller PdaField (label-on-top) clipped its
    // bottom inputs below them, breaking visual alignment.
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Nac · 8583 Message Console",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.ink,
            // Nudge the title baseline down so it sits flush with the input
            // bottoms instead of the descender of the label text above them.
            modifier = Modifier.padding(bottom = 4.dp),
        )
        // TODO: replace with active profile name once profile system is wired
        Box(Modifier.weight(1f))
        PdaField(label = "Header") {
            PdaTextField(
                value = header,
                onValueChange = onHeaderChange,
                placeholder = "(none)",
                mono = true,
                modifier = Modifier.width(200.dp),
                height = 26.dp,
            )
        }
        PdaField(label = "Key (hex)") {
            PdaTextField(
                value = keyHex,
                onValueChange = onKeyHexChange,
                placeholder = "MAK key value",
                mono = true,
                modifier = Modifier.width(200.dp),
                height = 26.dp,
            )
        }
        PdaBtn(
            label = "Load Param",
            onClick = onLoadParam,
            size = PdaBtnSize.Small,
            leadingIcon = { Icon(Icons.Outlined.Save, null, Modifier.size(12.dp)) },
        )
    }
}

// ---------------------------------------------------------------------------
// Recv pane header
// ---------------------------------------------------------------------------

@Composable
private fun RecvHeaderRow(
    unpack: Boolean, onUnpackToggle: () -> Unit,
    mode: RecvLengthMode, onModeSelect: (RecvLengthMode) -> Unit,
    hexLlVarBits: Boolean, onHexToggle: () -> Unit,
    displayMode: String, onDisplayModeChange: (String) -> Unit,
    onCopy: () -> Unit,
    onClear: () -> Unit,
    onIso8583: () -> Unit,
    onUnPack: () -> Unit,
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
        StatusDotInline(c.green)
        Text("Recv", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.ink2)
        Text(
            "· received from peer",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = c.ink4,
        )
        VerticalDivider()
        PdaCheckChip("Unpack", unpack, onUnpackToggle)
        // Outer length chips collapse to a 4-state model where "no chip
        // selected" means implicit binary length. Hex is independent.
        PdaCheckChip("BCD Len", mode == RecvLengthMode.BCD, { onModeSelect(RecvLengthMode.BCD) })
        PdaCheckChip("Ascii", mode == RecvLengthMode.ASCII, { onModeSelect(RecvLengthMode.ASCII) })
        PdaCheckChip("Hex", hexLlVarBits, onHexToggle)
        PdaCheckChip("No Len", mode == RecvLengthMode.NONE, { onModeSelect(RecvLengthMode.NONE) })
        Box(Modifier.weight(1f))
        PdaSeg(
            selected = displayMode,
            options = listOf(
                PdaSegOption.of("ascii", "ASCII"),
                PdaSegOption.of("hex", "Hex"),
            ),
            onSelect = onDisplayModeChange,
            height = 26.dp,
        )
        PdaBtn(
            label = "Copy",
            onClick = onCopy,
            size = PdaBtnSize.Small,
            leadingIcon = { Icon(Icons.Outlined.ContentCopy, null, Modifier.size(12.dp)) },
        )
        PdaBtn(
            label = "Clear",
            onClick = onClear,
            size = PdaBtnSize.Small,
            leadingIcon = { Icon(Icons.Outlined.Delete, null, Modifier.size(12.dp)) },
        )
        PdaBtn(
            label = "ISO 8583",
            onClick = onIso8583,
            size = PdaBtnSize.Small,
            leadingIcon = { Icon(Icons.Outlined.GridView, null, Modifier.size(12.dp)) },
        )
        PdaBtn(
            label = "UnPack",
            onClick = onUnPack,
            size = PdaBtnSize.Small,
            variant = PdaBtnVariant.Primary,
            leadingIcon = { Icon(Icons.Outlined.Bolt, null, Modifier.size(12.dp)) },
        )
    }
    HorizontalDivider(color = c.hairline, thickness = 1.dp)
}

// ---------------------------------------------------------------------------
// Send pane header
// ---------------------------------------------------------------------------

@Composable
private fun SendHeaderRow(
    auto: Boolean, onAutoToggle: () -> Unit,
    pack: Boolean, onPackToggle: () -> Unit,
    plugin: Boolean, onPluginToggle: () -> Unit,
    arqc: Boolean, onArqcToggle: () -> Unit,
    diag: Boolean, onDiagToggle: () -> Unit,
    delay: String, onDelayChange: (String) -> Unit,
    idle: String, onIdleChange: (String) -> Unit,
    onRspData: () -> Unit,
    rspMenuExpanded: Boolean,
    onRspMenuDismiss: () -> Unit,
    onPickSetRule: () -> Unit,
    onPickSetAcKey: () -> Unit,
    onPickSetFactor: () -> Unit,
    onPickSetData: () -> Unit,
    onPickSetPlugin: () -> Unit,
    enabledSend: Boolean,
    onSend: () -> Unit,
    onClear: () -> Unit,
    onCopy: () -> Unit,
) {
    val c = pdaColors()
    Row(
        Modifier
            .fillMaxWidth()
            .height(38.dp)
            .background(c.surface)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusDotInline(c.accent)
        Text("Send", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.ink2)
        Text(
            "· next outgoing message",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = c.ink4,
        )
        VerticalDivider()
        PdaCheckChip("Auto", auto, onAutoToggle)
        PdaCheckChip("Pack", pack, onPackToggle)
        VerticalDivider()
        Text("Delay", fontSize = 11.sp, color = c.ink3, fontWeight = FontWeight.Medium)
        PdaTextField(
            value = delay,
            onValueChange = onDelayChange,
            modifier = Modifier.width(56.dp),
            mono = true,
            height = 24.dp,
        )
        Text("Idle", fontSize = 11.sp, color = c.ink3, fontWeight = FontWeight.Medium)
        PdaTextField(
            value = idle,
            onValueChange = onIdleChange,
            modifier = Modifier.width(56.dp),
            mono = true,
            height = 24.dp,
        )
        VerticalDivider()
        PdaCheckChip("Plugin", plugin, onPluginToggle)
        PdaCheckChip("ARQC", arqc, onArqcToggle)
        PdaCheckChip("Diag", diag, onDiagToggle)
        Box(Modifier.weight(1f))
        // Copy mirrors the Recv-pane button: pull the currently viewed
        // Send entry's wire bytes (auto-pack hex) onto the system
        // clipboard so the operator can paste a response into capture
        // tools or diff against an expected payload.
        PdaBtn(
            label = "Copy",
            onClick = onCopy,
            size = PdaBtnSize.Small,
            leadingIcon = { Icon(Icons.Outlined.ContentCopy, null, Modifier.size(12.dp)) },
        )
        // Clear mirrors the Recv-pane button: drop every accumulated
        // outgoing entry plus the in-progress draft, leaving the pane
        // back at its empty state.
        PdaBtn(
            label = "Clear",
            onClick = onClear,
            size = PdaBtnSize.Small,
            leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(12.dp)) },
        )
        Box {
            PdaBtn(
                label = "Rsp Data",
                onClick = onRspData,
                size = PdaBtnSize.Small,
                leadingIcon = { Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(12.dp)) },
                trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(12.dp)) },
            )
            DropdownMenu(
                expanded = rspMenuExpanded,
                onDismissRequest = onRspMenuDismiss,
            ) {
                DropdownMenuItem(text = { Text("Set Rule") }, onClick = onPickSetRule)
                DropdownMenuItem(text = { Text("Set AcKey") }, onClick = onPickSetAcKey)
                DropdownMenuItem(text = { Text("Set Factor") }, onClick = onPickSetFactor)
                DropdownMenuItem(text = { Text("Set Data") }, onClick = onPickSetData)
                DropdownMenuItem(text = { Text("Set Plugin") }, onClick = onPickSetPlugin)
            }
        }
        PdaBtn(
            label = "Send",
            onClick = onSend,
            size = PdaBtnSize.Small,
            variant = PdaBtnVariant.Primary,
            enabled = enabledSend,
            leadingIcon = { Icon(Icons.Outlined.Send, null, Modifier.size(12.dp)) },
        )
    }
    HorizontalDivider(color = c.hairline, thickness = 1.dp)
}

// ---------------------------------------------------------------------------
// Sub-header strip used inside split-panel halves
// ---------------------------------------------------------------------------

@Composable
private fun SubHeaderStrip(
    title: String,
    pillText: String?,
    pillKind: PdaPillKind = PdaPillKind.Default,
    pillDot: Boolean = false,
    details: String? = null,
    secondaryPill: String? = null,
    secondaryPillKind: PdaPillKind = PdaPillKind.Default,
    secondaryPillDot: Boolean = false,
    trailing: String? = null,
    trailingSlot: (@Composable () -> Unit)? = null,
    background: androidx.compose.ui.graphics.Color,
) {
    val c = pdaColors()
    Row(
        Modifier
            .fillMaxWidth()
            .height(34.dp)
            .background(background)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = c.ink2)
        if (pillText != null) PdaPill(pillText, kind = pillKind, showDot = pillDot)
        if (secondaryPill != null) PdaPill(secondaryPill, kind = secondaryPillKind, showDot = secondaryPillDot)
        if (details != null) {
            Text(
                "· $details",
                fontSize = 11.sp,
                color = c.ink4,
                maxLines = 1,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        Box(Modifier.weight(1f))
        if (trailing != null) {
            Text(
                trailing,
                fontSize = 11.sp,
                color = c.ink3,
                fontFamily = pdaFonts().mono,
            )
        }
        if (trailingSlot != null) trailingSlot()
    }
    HorizontalDivider(color = c.hairline2, thickness = 1.dp)
}

// ---------------------------------------------------------------------------
// Entry-history column (left side of Recv & Send panes)
// ---------------------------------------------------------------------------

/**
 * Render-side projection of a single accumulated entry. The component
 * stays storage-agnostic — `body` carries whatever pre-rendered text the
 * caller wants to show inside the card (raw hex for Recv, structured
 * field list for Send).
 */
private data class HistoryCard(
    val seq: Int,
    val title: String,
    val body: String,
)

/**
 * Unified card-stack layout for the Recv / Send panes: every completed
 * entry renders as a read-only card, with a permanent editable "#new"
 * card pinned at the bottom. UnPack / Pack consume the draft slot and
 * append a fresh card above; TCP receive (Recv) and auto-response (Send)
 * push their cards above the draft slot too.
 *
 * Auto-scroll rule: when [entries] grows, if the operator was already
 * looking at the bottom (the `#new` card was visible) the list smooth-
 * scrolls to keep `#new` in view; otherwise the scroll position is left
 * alone so somebody browsing history is not yanked back to the bottom.
 */
@Composable
private fun EntryStack(
    entries: List<HistoryCard>,
    draft: String,
    onDraftChange: (String) -> Unit,
    draftPlaceholder: String,
    selectedSeq: Int?,
    onSelect: (Int?) -> Unit,
) {
    val c = pdaColors()
    val mono = pdaFonts().mono
    val listState = rememberLazyListState()

    // Snap to the `#new` card whenever a new entry is appended AND the
    // user was already pinned to the bottom. Keying on the latest seq
    // (rather than entries.size) makes this also fire on FIFO eviction
    // — when capacity is reached, size stays at HISTORY_MAX but the
    // last seq still bumps, so the scroll behavior is consistent.
    LaunchedEffect(entries.lastOrNull()?.seq) {
        if (entries.isEmpty()) return@LaunchedEffect
        val draftVisible = listState.layoutInfo.visibleItemsInfo
            .any { it.key == DRAFT_CARD_KEY }
        if (draftVisible) {
            // Index of the #new card == entries.size (after the
            // completed cards, which occupy 0..entries.size-1).
            listState.animateScrollToItem(entries.size)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(c.surface),
    ) {
        items(items = entries, key = { it.seq }) { card ->
            val isSelected = card.seq == selectedSeq
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(if (isSelected) c.accentSoft else c.surface)
                    .clickable { onSelect(card.seq) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    card.title,
                    fontSize = 11.sp,
                    color = if (isSelected) c.accentText else c.ink3,
                    fontWeight = FontWeight.Medium,
                )
                SelectionContainer {
                    Text(
                        card.body,
                        modifier = Modifier.padding(top = 4.dp).fillMaxWidth(),
                        fontSize = 11.sp,
                        color = c.ink,
                        fontFamily = mono,
                        lineHeight = (11 * 1.6f).sp,
                    )
                }
            }
            HorizontalDivider(color = c.hairline2, thickness = 1.dp)
        }
        // The #new card never leaves the list. Keying it with a constant
        // string keeps its TextArea state (cursor, focus) across appends.
        item(key = DRAFT_CARD_KEY) {
            val isSelected = selectedSeq == null
            val draftBytes = draft.replace(Regex("\\s+"), "").length / 2
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(if (isSelected) c.accentSoft else c.surface)
                    .clickable { onSelect(null) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    "#new · — · $draftBytes bytes",
                    fontSize = 11.sp,
                    color = if (isSelected) c.accentText else c.ink3,
                    fontWeight = FontWeight.Medium,
                )
                PdaTextArea(
                    value = draft,
                    onValueChange = onDraftChange,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 96.dp),
                    mono = true,
                    code = false,
                    placeholder = draftPlaceholder,
                )
            }
        }
    }
}

private const val DRAFT_CARD_KEY = "DRAFT"

/**
 * Format a continuous hex string as 16-byte rows separated by spaces.
 * Used by the Recv card body so the operator can read the bytes the
 * same way `xxd` would render them — minus the offset / ASCII columns,
 * because select-and-copy from the card should yield a clean
 * paste-friendly hex string.
 */
private fun formatHexBlock(hex: String): String {
    val clean = hex.replace(Regex("\\s+"), "").uppercase()
    if (clean.isEmpty()) return ""
    return clean.chunked(2).chunked(16).joinToString("\n") { it.joinToString(" ") }
}

// ---------------------------------------------------------------------------
// Parsed bits list (right side of Recv pane)
// ---------------------------------------------------------------------------

@Composable
private fun ParsedBitsList(structured: String) {
    val c = pdaColors()
    val scroll = rememberScrollState()
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(vertical = 4.dp),
    ) {
        if (structured.isBlank()) {
            Box(
                Modifier.fillMaxWidth().padding(14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Press UnPack to decode the wire bytes",
                    fontSize = 11.5f.sp,
                    color = c.ink4,
                )
            }
            return@Column
        }
        var renderedAny = false
        for (line in structured.lines()) {
            val parsed = parseStructuredLine(line) ?: continue
            BitRow(
                bitNo = parsed.bitNo,
                name = parsed.name,
                value = parsed.value,
                isMtiOrBitmap = parsed.isMtiOrBitmap,
            )
            renderedAny = true
        }
        if (!renderedAny) {
            SelectionContainer {
                Text(
                    text = structured,
                    fontSize = 11.5f.sp,
                    color = if (structured.trimStart().startsWith("// ERROR")) c.red else c.ink2,
                    fontFamily = pdaFonts().mono,
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                )
            }
        }
    }
}

@Composable
private fun BitRow(
    bitNo: Int?,
    name: String,
    value: String,
    isMtiOrBitmap: Boolean,
) {
    val c = pdaColors()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (bitNo != null) {
            PdaTag(
                text = "Bit ${bitNo.toString().padStart(2, '0')}",
                kind = PdaTagKind.Emv,
                modifier = Modifier.width(54.dp),
            )
        } else {
            PdaTag(
                text = name.uppercase(),
                kind = if (isMtiOrBitmap) PdaTagKind.Template else PdaTagKind.Emv,
                modifier = Modifier.width(54.dp),
            )
        }
        SelectionContainer(modifier = Modifier.width(150.dp)) {
            Text(
                text = name,
                fontSize = 12.sp,
                color = c.ink2,
                maxLines = 1,
            )
        }
        SelectionContainer(modifier = Modifier.weight(1f)) {
            Text(
                text = value,
                fontSize = 11.5f.sp,
                color = c.ink,
                fontFamily = pdaFonts().mono,
                lineHeight = (11.5f * 1.45f).sp,
            )
        }
    }
    HorizontalDivider(color = c.hairline2, thickness = 1.dp)
}

// ---------------------------------------------------------------------------
// Connection footer
// ---------------------------------------------------------------------------

@Composable
private fun ConnectionFooter(
    transport: String,
    onTransportChange: (String) -> Unit,
    host: String, onHostChange: (String) -> Unit,
    port: String, onPortChange: (String) -> Unit,
    client: String, onClientChange: (String) -> Unit,
    /**
     * Resolved remote peer address ("ip:port") when a POS is connected
     * over TCP. `null` when no peer is connected or transport is RS232.
     * Drives the read-only "Peer" display next to the Client input so the
     * operator can tell which device dialed in.
     */
    peerAddress: String?,
    oneTxn: Boolean, onOneTxnToggle: () -> Unit,
    useSsl: Boolean, onSslToggle: () -> Unit,
    clientAuth: Boolean, onClientAuthToggle: () -> Unit,
    connected: Boolean,
    listening: Boolean,
    listenEnabled: Boolean,
    onListen: () -> Unit,
    onCloseClick: () -> Unit,
) {
    val c = pdaColors()
    PdaPanel(
        modifier = Modifier.fillMaxWidth(),
        bodyPadding = PaddingValues(0.dp),
        bodyFillHeight = false,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PdaSeg(
                selected = transport,
                options = listOf(
                    PdaSegOption.of("tcp", "TCP/IP"),
                    PdaSegOption.of("rs232", "RS232"),
                ),
                onSelect = onTransportChange,
                height = 26.dp,
            )
            VerticalDivider()
            Text("Host", fontSize = 11.sp, color = c.ink3, fontWeight = FontWeight.Medium)
            // Read-only: HOST is auto-detected and shown so the operator
            // can read off the LAN IP for the POS. The listen socket binds
            // 0.0.0.0 regardless, so editing this would just mislead.
            PdaTextField(
                value = host,
                onValueChange = onHostChange,
                modifier = Modifier.width(130.dp),
                mono = true,
                height = 26.dp,
                readOnly = true,
            )
            Text("Port", fontSize = 11.sp, color = c.ink3, fontWeight = FontWeight.Medium)
            PdaTextField(
                value = port,
                onValueChange = onPortChange,
                modifier = Modifier.width(70.dp),
                mono = true,
                height = 26.dp,
            )
            Text("Client", fontSize = 11.sp, color = c.ink3, fontWeight = FontWeight.Medium)
            PdaTextField(
                value = client,
                onValueChange = onClientChange,
                modifier = Modifier.width(130.dp),
                mono = true,
                height = 26.dp,
            )
            // Read-only peer (POS remote IP:port) shown only in TCP mode.
            // We're a passive host simulator — without this the operator
            // can't tell which device dialed in. RS232 reuses the writable
            // Client input above for the device's serial-port nickname,
            // so we hide the Peer field when transport != "tcp".
            if (transport == "tcp" && peerAddress != null) {
                Text("Peer", fontSize = 11.sp, color = c.ink3, fontWeight = FontWeight.Medium)
                PdaTextField(
                    value = peerAddress,
                    onValueChange = {},
                    modifier = Modifier.width(160.dp),
                    mono = true,
                    height = 26.dp,
                    enabled = false,
                )
            }
            PdaBtn(
                label = if (listening) "Stop" else "Listen",
                onClick = onListen,
                size = PdaBtnSize.Small,
                variant = if (listening) PdaBtnVariant.Primary else PdaBtnVariant.Default,
                enabled = listenEnabled,
                leadingIcon = {
                    if (listening) Icon(Icons.Outlined.Stop, null, Modifier.size(12.dp))
                    else Icon(Icons.Outlined.Power, null, Modifier.size(12.dp))
                },
            )
            PdaBtn(
                label = "Close",
                onClick = onCloseClick,
                size = PdaBtnSize.Small,
                variant = PdaBtnVariant.Primary,
                enabled = connected,
                leadingIcon = { Icon(Icons.Outlined.Stop, null, Modifier.size(12.dp)) },
            )
            VerticalDivider()
            PdaCheckChip("One Txn", oneTxn, onOneTxnToggle)
            PdaCheckChip("SSL", useSsl, onSslToggle)
            PdaCheckChip("ClientAuth", clientAuth, onClientAuthToggle)
            Box(Modifier.weight(1f))
            // Three-state pill so the operator can tell apart:
            //   - Stopped: listen socket isn't bound (red)
            //   - Listening: bound, waiting for a POS to dial in (amber)
            //   - Connected: a peer is on the wire (green, shows peer addr)
            // Without the Listening state, the pill stayed red after a
            // successful Listen and read "Disconnected", which made the
            // operator think Listen had failed.
            val endpoint = if (host.isNotBlank() && port.isNotBlank()) "$host:$port" else null
            val pillText = when {
                connected -> "Connected · ${peerAddress ?: endpoint ?: ""}".trimEnd(' ', '·')
                listening -> listOfNotNull("Listening", endpoint).joinToString(" · ")
                else -> listOfNotNull("Stopped", endpoint).joinToString(" · ")
            }
            val pillKind = when {
                connected -> PdaPillKind.Green
                listening -> PdaPillKind.Amber
                else -> PdaPillKind.Red
            }
            PdaPill(
                text = pillText,
                kind = pillKind,
                showDot = true,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Small UI primitives
// ---------------------------------------------------------------------------

@Composable
private fun StatusDotInline(color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.size(6.dp).clip(CircleShape).background(color))
}

@Composable
private fun VerticalDivider() {
    val c = pdaColors()
    Box(Modifier.width(1.dp).height(18.dp).background(c.hairline))
}

// ---------------------------------------------------------------------------
// Helpers — parse/rebuild structured "Bit N = value" lines for display
// ---------------------------------------------------------------------------

private data class StructuredLine(
    val bitNo: Int?,
    val name: String,
    val value: String,
    val isMtiOrBitmap: Boolean,
)

private val MESSAGE_LINE = Regex("""^Message\s*=\s*(\S.*?)\s*$""", RegexOption.IGNORE_CASE)
private val BITMAP_LINE = Regex("""^Bitmap\s*=\s*(.*?)\s*$""", RegexOption.IGNORE_CASE)
private val BIT_LINE = Regex("""^Bit\s+(\d+)\s*=\s*(.*?)\s*$""", RegexOption.IGNORE_CASE)

private fun parseStructuredLine(line: String): StructuredLine? {
    val trimmed = line.trim()
    if (trimmed.isEmpty()) return null
    MESSAGE_LINE.matchEntire(trimmed)?.let {
        return StructuredLine(null, "Message", it.groupValues[1], isMtiOrBitmap = true)
    }
    BITMAP_LINE.matchEntire(trimmed)?.let {
        return StructuredLine(null, "Bitmap", it.groupValues[1], isMtiOrBitmap = true)
    }
    BIT_LINE.matchEntire(trimmed)?.let {
        val bit = it.groupValues[1].toInt()
        return StructuredLine(bit, bitFriendlyName(bit), it.groupValues[2], isMtiOrBitmap = false)
    }
    return null
}

private fun parsedBitsCount(structured: String): Int {
    if (structured.isBlank()) return 0
    return structured.lines().count { BIT_LINE.matches(it.trim()) }
}

private fun extractMti(structured: String): String {
    if (structured.isBlank()) return "----"
    for (line in structured.lines()) {
        MESSAGE_LINE.matchEntire(line.trim())?.let { return it.groupValues[1] }
    }
    return "----"
}

/** Shorthand human names for the bits we're likely to render. */
private fun bitFriendlyName(bit: Int): String = when (bit) {
    2 -> "PAN"
    3 -> "Processing Code"
    4 -> "Amount, Transaction"
    11 -> "STAN"
    12 -> "Time, Local"
    13 -> "Date, Local"
    14 -> "Date, Expiration"
    22 -> "POS Entry Mode"
    24 -> "Function Code"
    25 -> "POS Cond. Code"
    37 -> "Retrieval Reference"
    38 -> "Authorization ID"
    39 -> "Response Code"
    41 -> "Terminal ID"
    42 -> "Card Acceptor ID"
    49 -> "Currency Code"
    54 -> "Additional Amounts"
    55 -> "ICC Data"
    57 -> "Reserved (national)"
    64 -> "MAC"
    else -> "Bit $bit"
}

private fun errorMessageOf(t: Throwable): String = t.message ?: t.javaClass.simpleName

/**
 * True when any column in the `t_rsprule` UPSERT key
 * `(msg, proc, bit, criteria, offset)` differs between [old] and [new].
 * Length / value / dataId / response data are non-key fields that the
 * DAO updates in-place via UPDATE, so they do not trigger a delete.
 *
 * Whitespace is trimmed before comparison so a stray trailing space from
 * an inline edit does not look like a key change (which would otherwise
 * trigger an extra delete + insert and split one row into two near-
 * duplicates the operator can't distinguish).
 */
private fun rowKeyChanged(old: ResponseRule, new: ResponseRule): Boolean =
    old.msg.trim() != new.msg.trim() ||
        old.proc.trim() != new.proc.trim() ||
        old.bit.trim() != new.bit.trim() ||
        old.crit.trim() != new.crit.trim() ||
        old.off.trim() != new.off.trim()

// ---------------------------------------------------------------------------
// FieldRow ↔ Iso8583FieldProfile translation (mirrors FieldEditorState's
// lossy projection: t_iso8583 doesn't store wire encodings, so save/load
// re-derives them from datatype).
// ---------------------------------------------------------------------------

private fun profileToRows(profile: Iso8583FieldProfile): List<FieldRow> {
    val out = ArrayList<FieldRow>(profile.fields.size + 1)
    profile.mtiSpec?.let { out.add(rowOf(0, it)) }
    for ((bit, spec) in profile.fields.toSortedMap(compareBy { kotlin.math.abs(it) })) {
        out.add(rowOf(bit, spec))
    }
    return out
}

private fun rowsToProfile(rows: List<FieldRow>): Iso8583FieldProfile {
    val mtiSpec = rows.firstOrNull { it.bit == 0 }?.let { specOf(it) }
    val fields = LinkedHashMap<Int, BitSpec>()
    for (row in rows.filter { it.bit != 0 }) fields[row.bit] = specOf(row)
    return Iso8583FieldProfile(mtiSpec = mtiSpec, fields = fields)
}

private fun rowOf(bit: Int, spec: BitSpec): FieldRow = FieldRow(
    bit = bit,
    name = spec.name,
    dataType = spec.dataType,
    lengthType = spec.lengthType,
    maxLength = spec.maxLength,
    alignment = spec.alignment,
    padding = spec.padding,
)

private fun specOf(row: FieldRow): BitSpec = BitSpec(
    dataType = row.dataType,
    lengthType = row.lengthType,
    maxLength = row.maxLength,
    dataEncoding = defaultDataEncoding(row.dataType),
    lengthEncoding = defaultLengthEncoding(row.dataType),
    name = row.name,
    alignment = row.alignment,
    padding = row.padding,
)

private fun defaultDataEncoding(t: DataType): Encoding = when (t) {
    DataType.A, DataType.AN, DataType.ANS -> Encoding.ASCII
    DataType.B -> Encoding.BINARY
    DataType.N, DataType.Z -> Encoding.BCD
}

private fun defaultLengthEncoding(t: DataType): Encoding = when (t) {
    DataType.A, DataType.AN, DataType.ANS -> Encoding.ASCII
    DataType.B, DataType.N, DataType.Z -> Encoding.BCD
}

// ---------------------------------------------------------------------------
// AWT file dialogs for the Select Parameter modal's Import / Export menu.
// Mirrors `FieldEditorDialog.kt :: pickOpenFile / pickSaveFile`.
// ---------------------------------------------------------------------------

private fun pickOpenDmpFile(): File? {
    val fd = FileDialog(null as Frame?, "Import .dmp", FileDialog.LOAD).apply {
        setFilenameFilter { _, name -> name.endsWith(".dmp", ignoreCase = true) }
        isVisible = true
    }
    val dir = fd.directory ?: return null
    val name = fd.file ?: return null
    return File(dir, name)
}

private fun pickSaveDmpFile(defaultName: String): File? {
    val fd = FileDialog(null as Frame?, "Export .dmp", FileDialog.SAVE).apply {
        file = defaultName
        isVisible = true
    }
    val dir = fd.directory ?: return null
    val name = fd.file ?: return null
    return File(dir, name)
}

// ---------------------------------------------------------------------------
// V11 NAC setting-dialog button row.
// Five small PdaBtn instances mapped 1:1 onto the modals already mounted
// in the NacPage modal stack (Iso8583BitsModal / SetRuleModal /
// SetFactorModal / SetAcKeyModal / SetPluginModal). The Composable owns
// no state; each callback is wired by the caller to flip both the V11
// `NacSettingDialogsState` holder and the legacy per-modal boolean.
// ---------------------------------------------------------------------------
@Composable
private fun SettingDialogsRow(
    enabled: Boolean,
    onProtocol: () -> Unit,
    onResponse: () -> Unit,
    onFactor: () -> Unit,
    onAcKey: () -> Unit,
    onPlugin: () -> Unit,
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
        Text(
            "Settings",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.ink2,
        )
        Text(
            text = if (enabled) "· edit profile" else "· no active profile",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) c.ink4 else c.red,
        )
        VerticalDivider()
        PdaBtn(label = "Protocol", onClick = onProtocol, size = PdaBtnSize.Small, enabled = enabled)
        PdaBtn(label = "Response", onClick = onResponse, size = PdaBtnSize.Small, enabled = enabled)
        PdaBtn(label = "Factor", onClick = onFactor, size = PdaBtnSize.Small, enabled = enabled)
        PdaBtn(label = "AcKey", onClick = onAcKey, size = PdaBtnSize.Small, enabled = enabled)
        PdaBtn(label = "Plugin", onClick = onPlugin, size = PdaBtnSize.Small, enabled = enabled)
        Box(Modifier.weight(1f))
    }
}
