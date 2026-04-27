package cross.pda.app.nac

import cross.pda.app.AppServices
import cross.pda.nac.FrameSpec
import cross.pda.nac.LengthFormat
import cross.pda.nac.NacAutoResponder
import cross.pda.nac.NacResponderEvent
import cross.pda.nac.arqc.ArqcEngine
import cross.pda.nac.arqc.ArqcEngineImpl
import cross.pda.nac.generation.CryptoMacProvider
import cross.pda.nac.log.NacLogger
import cross.pda.storage.ArqcFactor
import cross.pda.transport.DevKeystore
import cross.pda.transport.NacServerConfig
import cross.pda.transport.NacTcpServer
import cross.pda.transport.SendOutcome
import cross.pda.transport.SslConfig
import java.nio.file.Paths
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Lifecycle owner for the NAC `Listen` workflow used by the Compose UI.
 *
 * Holds a single [NacTcpServer] reference at a time; the UI calls
 * [start] / [stop] from the AWT/Compose dispatcher when the user toggles
 * the `Listen` button. Events from the underlying responder fan out via
 * [subscribe] — implemented as a copy-on-write list of callbacks rather
 * than a `SharedFlow` because:
 *
 *   1. there is no other coroutine pipeline to chain with — Compose page
 *      state mutates via plain `mutableStateOf`;
 *   2. the responder runs on a `nac-tcp-worker` thread; subscribers
 *      already need to marshal back to the UI thread, so a synchronous
 *      callback is the smallest contract that does the job;
 *   3. callbacks add zero coroutine machinery to the test surface — the
 *      controller test is plain JVM threads + a `CountDownLatch`.
 *
 * Subscriptions added before [start] persist across start/stop cycles.
 *
 * Thread-safety: [start] / [stop] are not safe to call concurrently.
 * The UI calls them only from the Compose dispatcher, so a mutex would
 * be over-engineering. [subscribe] / [unsubscribe] are safe from any
 * thread (the backing list is `CopyOnWriteArrayList`).
 */
class NacServerController(private val services: AppServices) {

    /**
     * Mapping of UI fields onto the underlying [NacServerConfig].
     *
     * @property paramId   active profile id; the responder loads its
     *                     `t_iso8583` rows + `t_rsprule` / `t_bitdata` for
     *                     this id.
     * @property port      TCP port to listen on; `0` lets the OS pick.
     * @property idleTimeoutSeconds idle close-after seconds. Mirrors the
     *                     `Idle(s)` input on the Send pane.
     * @property oneTxn    close after first txn — `One Txn?` checkbox.
     * @property frameSpec outer NAC frame format (BCD/ASCII/NONE +
     *                     optional header). Defaults to `BCD` with no
     *                     header to match `NacTcpServer` defaults.
     * @property useSsl    when true, the controller synthesises a self-
     *                     signed dev keystore (cached under
     *                     `~/.pda-cross/`) via [DevKeystore.loadOrCreate].
     *                     Mirrors the NAC `SSL` checkbox (reports/12 §3.1).
     * @property clientAuth when true together with [useSsl], the SSL
     *                     server requires client cert authentication
     *                     (mTLS). Mirrors the NAC `ClientAuth` checkbox.
     *                     Ignored when [useSsl] is false.
     * @property ssl       direct TLS override. When non-null, takes
     *                     precedence over [useSsl] / [clientAuth] — used
     *                     by callers that ship their own enterprise
     *                     KeyStore. Tests pass `null` to leave the listener
     *                     plain-TCP.
     * @property responseDelaySeconds seconds to wait after packing the
     *                     response before returning it to the transport.
     *                     Mirrors the Send pane `Delay` input. Values
     *                     `<= 0` disable the delay.
     */
    data class Config(
        val paramId: Int,
        val port: Int,
        val idleTimeoutSeconds: Int = 60,
        val oneTxn: Boolean = false,
        val frameSpec: FrameSpec = FrameSpec(LengthFormat.BCD),
        val useSsl: Boolean = false,
        val clientAuth: Boolean = false,
        val ssl: SslConfig? = null,
        val responseDelaySeconds: Int = 0,
        /**
         * Whether Auto-response is currently enabled. Mirrors the Send pane's
         * `Auto` checkbox (Dialog 134 control 1040). Held as a snapshot at
         * [start] time and as a live `@Volatile` after that — see
         * [updateResponderConfig].
         */
        val autoEnabled: Boolean = true,
        /**
         * When `true` AND a `t_ackey` row matches the request PAN, the
         * responder verifies the incoming Tag 9F26 and rewrites the
         * response Bit 55 with Tag 91 (ARPC) + 8A (ARC). Mirrors the
         * Send pane's `ARQC` checkbox (Dialog 134 control 1510).
         *
         * Held as a `@Volatile` after [start] so the UI can hot-toggle
         * via [updateResponderConfig] without restarting the server.
         */
        val enableArqc: Boolean = false,
        /**
         * When `true`, every Request / Response event is appended to a
         * binary log under `~/.pda-cross/logs/nac_<sysparam-name>.log`.
         * Mirrors the Send pane's `SaveLog` chip (Dialog 134 control
         * 1410). Read once at [start] time — toggling at runtime is
         * out of scope for this slice (see spec §3 / handoff §3.A).
         */
        val saveLog: Boolean = false,
    )

    private val subscribers = CopyOnWriteArrayList<(NacResponderEvent) -> Unit>()

    /**
     * Live Auto switch. Read by the [NacAutoResponder] lambda on every
     * incoming request, so flipping this field via [updateResponderConfig]
     * takes effect on the very next packet without restarting the server.
     */
    @Volatile
    private var autoEnabled: Boolean = true

    /**
     * Live ARQC switch. Same hot-toggle contract as [autoEnabled]:
     * the responder reads this on every request via the `arqcFactors`
     * lambda — empty map disables the engine for that request.
     */
    @Volatile
    private var arqcEnabled: Boolean = false

    /**
     * Cached paramId from the most recent [start]. Used by the ARQC
     * factors lambda to look up the correct `t_arqc_factor` rows.
     */
    @Volatile
    private var activeParamId: Int = -1

    @Volatile
    private var server: NacTcpServer? = null

    /**
     * Active SaveLog sink, or `null` when [Config.saveLog] is false or
     * we are between [stop] and the next [start]. Held so [stop] can
     * close the underlying [java.nio.channels.FileChannel].
     */
    private var nacLogger: NacLogger? = null

    /**
     * Unsubscribe handle for the SaveLog listener registered via
     * [subscribe] in [start]. Invoked from [stop] so successive
     * start/stop cycles do not stack stale listeners on [subscribers].
     */
    private var nacLoggerUnsub: (() -> Unit)? = null

    /** True between [start] and [stop]. UI uses this to flip the Listen ↔ Stop button label. */
    val isRunning: Boolean
        get() = server != null

    /** Currently bound port, or `-1` if not running. */
    fun boundPort(): Int = server?.boundPort ?: -1

    /**
     * Bind a new [NacTcpServer] using [config] and a fresh
     * [NacAutoResponder]. Idempotent in the "already started" sense:
     * calling [start] twice raises [IllegalStateException] (matches the
     * server's own contract).
     */
    fun start(config: Config) {
        check(server == null) {
            "NacServerController already running on port ${boundPort()}; call stop() first."
        }
        this.autoEnabled = config.autoEnabled
        this.arqcEnabled = config.enableArqc
        this.activeParamId = config.paramId
        val arqcEngine: ArqcEngine? = if (config.enableArqc) {
            ArqcEngineImpl(services.acKeyDao)
        } else {
            null
        }
        val factorsLoader: () -> Map<String, ArqcFactor> = {
            if (this.arqcEnabled) {
                services.arqcFactorDao.listForParam(this.activeParamId)
                    .associateBy { it.item }
            } else {
                emptyMap()
            }
        }
        val responder = NacAutoResponder(
            paramId = config.paramId,
            fieldDao = services.iso8583FieldDao,
            rspRuleDao = services.rspRuleDao,
            bitDataDao = services.bitDataDao,
            macProvider = CryptoMacProvider(),
            onEvent = { event -> dispatch(event) },
            delaySeconds = config.responseDelaySeconds,
            autoEnabled = { this.autoEnabled },
            arqcEngine = arqcEngine,
            arqcFactors = factorsLoader,
        )
        if (config.saveLog) {
            // Derive a filesystem-safe suffix from the active sysparam
            // name (PDA's OemFnGetSysParamName8 takes the first 8 bytes;
            // anything that is not [A-Za-z0-9_-] is mapped to '_'). Fall
            // back to the raw paramId when the registry has no row or
            // when sanitisation strips the name to nothing.
            val rawName = services.sysParamDao.findById(config.paramId)?.name.orEmpty()
            val safeName = rawName.take(SYSPARAM_NAME_MAX)
                .replace(SYSPARAM_NAME_FORBIDDEN, "_")
            val suffix = if (safeName.isBlank()) config.paramId.toString() else safeName
            val logDir = Paths.get(System.getProperty("user.home"), LOG_DIR_HOME, LOG_DIR_LOGS)
            val logger = NacLogger(logDir = logDir, fileName = "nac_${suffix}.log")
            nacLogger = logger
            // Wire as a regular subscriber — keeps the responder pipeline
            // unchanged and lets the logger ride the same fan-out the UI
            // already uses. Capture the unsubscribe handle so [stop] can
            // detach this listener; otherwise restart cycles would
            // accumulate orphan lambdas pointing at closed channels.
            nacLoggerUnsub = subscribe { event -> logger.onEvent(event) }
        }

        val resolvedSsl: SslConfig? = resolveSsl(config)
        val srv = NacTcpServer(
            config = NacServerConfig(
                port = config.port,
                idleTimeoutSeconds = config.idleTimeoutSeconds,
                oneTxn = config.oneTxn,
                frameSpec = config.frameSpec,
                ssl = resolvedSsl,
            ),
            responder = responder,
            // Surface the remote peer address as a NacResponderEvent so the
            // UI can show "who connected" in the connection bar. Fan-out
            // rides the same dispatch path the responder events already
            // use — keeps the UI subscriber API single-shaped.
            onPeerConnected = { host, port ->
                dispatch(NacResponderEvent.PeerConnected(host, port))
            },
        )
        srv.start()
        server = srv
    }

    /**
     * Pick the [SslConfig] that wraps the TCP listener.
     *
     * Precedence:
     *   1. Caller-supplied [Config.ssl] wins (tests and enterprise
     *      deployments override everything else).
     *   2. Otherwise, if [Config.useSsl] is set, synthesise a dev
     *      keystore via [DevKeystore.loadOrCreate]. The clientAuth
     *      flag flows through unchanged.
     *   3. Otherwise plain TCP (`null`).
     */
    private fun resolveSsl(config: Config): SslConfig? {
        if (config.ssl != null) return config.ssl
        if (!config.useSsl) return null
        return DevKeystore.loadOrCreate(clientAuth = config.clientAuth)
    }

    /**
     * Close the listener. Safe to call from any thread; idempotent (a
     * second call is a no-op, including before any [start]).
     *
     * Emits a single [NacResponderEvent.ClientClosed] before tearing the
     * server down so UI subscribers can drop the `Connected` pill in the
     * same code path that handles operator-driven Close clicks.
     */
    fun stop() {
        val srv = server ?: return
        // Fire ClientClosed before unsubscribing the logger so the SaveLog
        // file records the lifecycle event too. Subscribers that fail
        // here are swallowed by [dispatch] — same contract as every other
        // event hand-off.
        dispatch(NacResponderEvent.ClientClosed)
        server = null
        srv.stop()
        nacLoggerUnsub?.invoke()
        nacLoggerUnsub = null
        nacLogger?.close()
        nacLogger = null
    }

    /**
     * Register [listener] for every [NacResponderEvent] surfaced by the
     * active responder. Returns a function that, when invoked, removes
     * the subscription — a small ergonomic improvement over a separate
     * [unsubscribe] call (callers can stash the return value in a
     * `DisposableEffect`).
     */
    fun subscribe(listener: (NacResponderEvent) -> Unit): () -> Unit {
        subscribers.add(listener)
        return { subscribers.remove(listener) }
    }

    /** Remove a previously-registered listener. No-op if absent. */
    fun unsubscribe(listener: (NacResponderEvent) -> Unit) {
        subscribers.remove(listener)
    }

    /**
     * Push [bytes] to the currently connected client. Returns
     * [SendOutcome.NoActiveClient] when the controller is stopped or
     * no peer has connected. Forwards to [NacTcpServer.sendToActiveClient].
     *
     * Wire format follows [Config.frameSpec] — same length prefix the
     * Listen path uses for replies.
     */
    fun sendNow(bytes: ByteArray): SendOutcome =
        server?.sendToActiveClient(bytes) ?: SendOutcome.NoActiveClient

    /**
     * Drop the currently connected peer; the listen socket stays bound
     * and the next POS connection is accepted normally. Mirrors PDA
     * Close button (Dialog 134 control 1020). Returns `true` when a peer
     * was actually closed, `false` when none was connected.
     *
     * On a successful close, emits [NacResponderEvent.ClientClosed] so
     * the UI's `Connected` pill flips off via the same subscriber path
     * that flips it on (Request / Skipped). The UI click handler does
     * not have to mutate `connected` itself — handoff §2 ε.
     */
    fun closeCurrentClient(): Boolean {
        val closed = server?.closeActiveClient() ?: false
        if (closed) dispatch(NacResponderEvent.ClientClosed)
        return closed
    }

    /**
     * Flip the Auto / ARQC switches without restarting the server.
     * Both lambdas inside the active responder read these fields on
     * every `respond` call, so the change takes effect on the next
     * incoming packet.
     *
     * The UI calls this when the user toggles the `Auto` or `ARQC`
     * chip while a Listen session is already running. Defaults preserve
     * each switch's current value so callers can flip just one.
     */
    fun updateResponderConfig(
        autoEnabled: Boolean = this.autoEnabled,
        arqcEnabled: Boolean = this.arqcEnabled,
    ) {
        this.autoEnabled = autoEnabled
        this.arqcEnabled = arqcEnabled
    }

    private fun dispatch(event: NacResponderEvent) {
        // Fan-out: every subscriber receives every event. We swallow
        // listener errors so a buggy UI subscriber cannot break the
        // responder loop — the worker thread will keep serving.
        for (listener in subscribers) {
            try {
                listener(event)
            } catch (_: Throwable) {
                // best-effort; subscriber bugs are not the responder's problem.
            }
        }
    }

    private companion object {
        // PDA `OemFnGetSysParamName8` truncates the sysparam name to 8 bytes
        // before deriving the log file suffix; we mirror that for layout
        // parity with logs the original tool produces.
        const val SYSPARAM_NAME_MAX = 8
        val SYSPARAM_NAME_FORBIDDEN = Regex("[^A-Za-z0-9_-]")
        const val LOG_DIR_HOME = ".pda-cross"
        const val LOG_DIR_LOGS = "logs"
    }
}
