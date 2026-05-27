package cross.pda.app.nac

import cross.pda.app.AppServices
import cross.pda.app.serial.NacRs232Transport
import cross.pda.app.serial.SerialConfig
import cross.pda.app.serial.SerialDriver
import cross.pda.nac.FrameSpec
import cross.pda.nac.LengthFormat
import cross.pda.nac.NacAutoResponder
import cross.pda.nac.NacResponder
import cross.pda.nac.NacResponderEvent
import cross.pda.nac.NacResponderException
import cross.pda.nac.arqc.ArqcEngine
import cross.pda.nac.arqc.ArqcEngineImpl
import cross.pda.nac.generation.CryptoMacProvider
import cross.pda.storage.ArqcFactor
import cross.pda.transport.DevKeystore
import cross.pda.transport.NacServerConfig
import cross.pda.transport.NacTcpServer
import cross.pda.transport.SendOutcome
import cross.pda.transport.SslConfig
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Selects whether [NacServerController] listens on a TCP socket or a
 * physical RS232 serial port. The two transports share the same
 * `NacAutoResponder` pipeline; only the byte-on-the-wire path differs.
 *
 * RS232 needs a length-prefixed [FrameSpec] (BCD/ASCII/BINARY) because
 * a serial line has no message boundaries — see
 * [NacRs232Transport] for the framing contract.
 */
enum class NacTransport { TCP, RS232 }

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
         * Wire transport — TCP socket (default, existing PDA behavior) or
         * RS232 serial port. RS232 mode requires [serialConfig] to be
         * non-null; the [port] / [useSsl] / [clientAuth] fields are
         * ignored in RS232 mode (the serial line has no notion of TCP
         * port or TLS).
         */
        val transport: NacTransport = NacTransport.TCP,
        /**
         * Serial port settings used when [transport] is [NacTransport.RS232].
         * Ignored for TCP. When `transport == RS232` and this is `null`,
         * [start] dispatches an [NacResponderEvent.Error] and leaves the
         * controller stopped — the UI surfaces this as a Listen failure.
         */
        val serialConfig: SerialConfig? = null,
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
     * Active RS232 transport when [Config.transport] == [NacTransport.RS232].
     * Mutually exclusive with [server] — only one is non-null between
     * start() and stop().
     */
    @Volatile
    private var rs232: NacRs232Transport? = null

    /** True between [start] and [stop]. UI uses this to flip the Listen ↔ Stop button label. */
    val isRunning: Boolean
        get() = server != null || rs232 != null

    /**
     * Currently bound TCP port, or `-1` if not running over TCP. RS232
     * mode always returns `-1` because a serial line has no port number.
     */
    fun boundPort(): Int = server?.boundPort ?: -1

    /**
     * Bind a new transport using [config] and a fresh [NacAutoResponder].
     * Idempotent in the "already started" sense: calling [start] twice
     * raises [IllegalStateException] (matches the server's own contract).
     *
     * For [NacTransport.TCP] this binds a [NacTcpServer]. For
     * [NacTransport.RS232] this opens [NacRs232Transport] over the
     * configured serial port. RS232 open failures are reported via
     * [NacResponderEvent.Error] and leave the controller stopped — the
     * caller does not need to catch a thrown exception for the common
     * "wrong COM port name" case.
     */
    fun start(config: Config) {
        check(server == null && rs232 == null) {
            "NacServerController already running; call stop() first."
        }
        this.autoEnabled = config.autoEnabled
        this.arqcEnabled = config.enableArqc
        this.activeParamId = config.paramId
        val responder = buildResponder(config)
        when (config.transport) {
            NacTransport.TCP -> startTcp(config, responder)
            NacTransport.RS232 -> startRs232(config, responder)
        }
    }

    private fun buildResponder(config: Config): NacAutoResponder {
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
        return NacAutoResponder(
            // Read the live activeParamId on every request so a UI
            // profile-switch (delete + re-import, profile picker change)
            // is picked up without restarting the listener — see
            // updateParamId for the hot-swap entrypoint. Without this,
            // a deleted profile would surface as "no BitSpec supplied for
            // bit X" because the listener's cached paramId no longer has
            // any t_iso8583 rows.
            paramId = { this.activeParamId },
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
    }

    private fun startTcp(config: Config, responder: NacAutoResponder) {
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
            onClientClosed = {
                dispatch(NacResponderEvent.ClientClosed)
            },
        )
        srv.start()
        server = srv
    }

    /**
     * Open the serial port and stream framed requests through [responder].
     * Open failures (missing COM port, NONE-length spec, missing config)
     * are surfaced as [NacResponderEvent.Error] events so the UI can flip
     * the Listen button back without catching exceptions.
     */
    private fun startRs232(config: Config, responder: NacAutoResponder) {
        val serial = config.serialConfig
        if (serial == null) {
            dispatch(
                NacResponderEvent.Error(
                    NacResponderException(
                        "RS232 transport selected but no serialConfig was supplied",
                    ),
                ),
            )
            return
        }
        if (config.frameSpec.lengthFormat == LengthFormat.NONE) {
            dispatch(
                NacResponderEvent.Error(
                    NacResponderException(
                        "RS232 transport requires a length-prefixed FrameSpec; " +
                            "RS232 has no message boundaries",
                    ),
                ),
            )
            return
        }
        val driver = SerialDriver(serial)
        val transport = NacRs232Transport(
            driver = driver,
            frameSpec = config.frameSpec,
            responder = NacResponder { request -> responder.respond(request) },
            onError = { msg ->
                dispatch(NacResponderEvent.Error(NacResponderException("RS232: $msg")))
            },
        )
        val opened = try {
            transport.start()
        } catch (t: Throwable) {
            dispatch(
                NacResponderEvent.Error(
                    NacResponderException(
                        "RS232 start threw: ${t.message ?: t.javaClass.simpleName}",
                        t,
                    ),
                ),
            )
            runCatching { transport.shutdown() }
            return
        }
        if (!opened) {
            // SerialDriver already emitted its own Error to its own flow.
            // Mirror it onto the NAC event bus so subscribers (NacPage) see
            // the failure on the same channel they consume for everything
            // else. The driver's "port not found" message is the most
            // common cause — surface it explicitly so the operator can
            // tell apart "wrong port" from "port busy".
            dispatch(
                NacResponderEvent.Error(
                    NacResponderException(
                        "RS232 open failed for port '${serial.portName}'",
                    ),
                ),
            )
            runCatching { transport.shutdown() }
            return
        }
        rs232 = transport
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
     * same code path that handles operator-driven Close clicks. RS232
     * mode never had a "client", but ClientClosed is still useful to the
     * UI as a generic "transport went away" signal.
     */
    fun stop() {
        val srv = server
        val ser = rs232
        if (srv == null && ser == null) return
        // Subscribers that fail here are swallowed by [dispatch] — same
        // contract as every other event hand-off.
        dispatch(NacResponderEvent.ClientClosed)
        server = null
        rs232 = null
        srv?.stop()
        ser?.shutdown()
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
     *
     * RS232 mode has no notion of "an active client" — there is only the
     * always-on serial line — so this returns [SendOutcome.NoActiveClient]
     * for now. Operator-driven push over RS232 is tracked separately
     * (the SerMonPage's Send button); wiring it through here would just
     * duplicate the path.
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

    /**
     * Hot-swap the active profile id used by the running responder.
     * Called by the UI's `activateProfile` after a profile picker change
     * or delete-and-reimport flow so the next request resolves to the
     * new paramId without dropping the TCP connection. No-op if the
     * server isn't running.
     */
    fun updateParamId(newParamId: Int) {
        this.activeParamId = newParamId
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

}
