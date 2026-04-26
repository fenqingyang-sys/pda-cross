package cross.pda.app.nac

import cross.pda.app.AppServices
import cross.pda.nac.FrameSpec
import cross.pda.nac.LengthFormat
import cross.pda.nac.NacAutoResponder
import cross.pda.nac.NacResponderEvent
import cross.pda.nac.generation.CryptoMacProvider
import cross.pda.transport.DevKeystore
import cross.pda.transport.NacServerConfig
import cross.pda.transport.NacTcpServer
import cross.pda.transport.SslConfig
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
    )

    private val subscribers = CopyOnWriteArrayList<(NacResponderEvent) -> Unit>()

    @Volatile
    private var server: NacTcpServer? = null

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
        val responder = NacAutoResponder(
            paramId = config.paramId,
            fieldDao = services.iso8583FieldDao,
            rspRuleDao = services.rspRuleDao,
            bitDataDao = services.bitDataDao,
            macProvider = CryptoMacProvider(),
            onEvent = { event -> dispatch(event) },
            delaySeconds = config.responseDelaySeconds,
        )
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
     */
    fun stop() {
        val srv = server ?: return
        server = null
        srv.stop()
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
