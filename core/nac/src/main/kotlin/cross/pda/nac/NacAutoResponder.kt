package cross.pda.nac

import cross.pda.iso8583.Encoding
import cross.pda.iso8583.Iso8583Message
import cross.pda.iso8583.Iso8583Packer
import cross.pda.iso8583.Iso8583Unpacker
import cross.pda.nac.arqc.ArqcEngine
import cross.pda.nac.arqc.ArqcResult
import cross.pda.nac.generation.BitDataGenerator
import cross.pda.nac.generation.MacProvider
import cross.pda.nac.log.NacDiag
import cross.pda.nac.rules.MatchInput
import cross.pda.nac.rules.MatchResult
import cross.pda.nac.rules.RspRuleMatcher
import cross.pda.storage.ArqcFactor
import cross.pda.storage.BitDataDao
import cross.pda.storage.Iso8583FieldDao
import cross.pda.storage.Iso8583FieldProfile
import cross.pda.storage.RspRuleDao

/**
 * Production [NacResponder] that wires the rule matcher and bit-data
 * generator together for `NacTcpServer`. Each `respond(bytes)` call:
 *
 *   1. **Reloads** the active profile via [Iso8583FieldDao.loadProfile]
 *      and decodes the request via [Iso8583Unpacker].
 *   2. Picks a winning [t_rsprule] row via [RspRuleMatcher].
 *   3. Generates the response message via [BitDataGenerator] using the
 *      matched rule's `dataId`.
 *   4. Re-encodes the response via [Iso8583Packer].
 *
 * ## No-match policy (silent drop)
 *
 * When [RspRuleMatcher.match] returns `null` we throw [NoMatchException]
 * (a [NacResponderException] subclass) and emit
 * [NacResponderEvent.NoMatch]. The transport layer catches the subclass
 * specifically: it logs `"No response rule defined, skipping process."`
 * (mirrors PDA, reports/16 §8 / reports/12 §5.1) and **does not** write
 * a reply or close the connection. Other [NacResponderException]s still
 * close the connection so malformed wire bytes can't leave a worker in
 * a wedged state.
 *
 * Each phase emits a typed [NacResponderEvent] before any throw, giving
 * the UI a chance to render the failure mode.
 *
 * ## Profile hot-reload
 *
 * The profile is fetched **per call** rather than snapshotted at
 * construction. The cost (a single SELECT against `t_iso8583`) is tiny
 * relative to a wire round-trip and the alternative — having
 * [cross.pda.app.nac.NacServerController] tear down and rebuild the
 * responder on every Iso8583 BMI edit — leaks ordering bugs and creates
 * a window where in-flight requests see a half-updated DB. Reloading
 * per call keeps the contract dead simple: whatever's in `t_iso8583`
 * right now decides how the next request unpacks.
 *
 * ## Thread-safety
 *
 * A single instance is bound to one TCP worker by the server's design
 * (see `NacTcpServer.handleClient`). Multiple workers each run their own
 * [BitDataGenerator]; the DAOs are stateless wrappers around a shared
 * [Database], so they share the underlying SQLite connection.
 *
 * SQLite's serialized threading mode (the default in `sqlite-jdbc`) makes
 * a single connection safe to share across worker threads — every JDBC
 * call serialises through one mutex. Connection pooling is intentionally
 * **not** done here: for the simulator's typical workload (one-to-two
 * POS terminals against one host instance) the pool would be pure
 * over-engineering. If you ever need to scale to many concurrent clients
 * on one DB, swap [Database] for a pooled wrapper without touching this
 * class — the DAO interfaces stay identical.
 */
class NacAutoResponder(
    /**
     * Resolved on every [respond] call so the UI can hot-swap the active
     * profile (delete + re-import, profile-picker change) without
     * tearing down the listener. Capture the value once at the top of
     * `respond` so a single transaction sees a consistent paramId even
     * if the lambda changes mid-call.
     */
    private val paramId: () -> Int,
    private val fieldDao: Iso8583FieldDao,
    rspRuleDao: RspRuleDao,
    private val bitDataDao: BitDataDao,
    private val macProvider: MacProvider,
    private val onEvent: (NacResponderEvent) -> Unit = {},
    private val delaySeconds: Int = 0,
    private val sleeper: (Long) -> Unit = Thread::sleep,
    /**
     * Returns whether Auto is currently enabled. Read on **every**
     * `respond` call — the lambda lets the UI flip Auto without
     * tearing down and rebuilding the responder. Defaults to always-on
     * to preserve the pre-feature behaviour and keep test wiring small.
     */
    private val autoEnabled: () -> Boolean = { true },
    /**
     * Optional ARQC verification + ARPC generation hook. When non-null
     * and [arqcFactors] returns a non-empty map, the responder will
     * verify the incoming Tag 9F26 and mutate the response Bit 55 to
     * carry the generated ARPC (Tag 91 + 8A). When null the response
     * passes through unchanged — preserves pre-ARQC wire behaviour.
     */
    private val arqcEngine: ArqcEngine? = null,
    /**
     * Loader for the per-paramid ARQC factor map. Read on every
     * request so the UI can hot-toggle the engine without restarting
     * the responder. Empty map disables the engine even when
     * [arqcEngine] is non-null (matches the UI "ARQC = off" case).
     */
    private val arqcFactors: () -> Map<String, ArqcFactor> = { emptyMap() },
) : NacResponder {

    private val matcher: RspRuleMatcher = RspRuleMatcher(rspRuleDao)

    override fun respond(request: ByteArray): ByteArray {
        // Capture paramId once per request so a single transaction sees a
        // consistent value even if the UI hot-swaps the active profile
        // mid-call. Subsequent reads in this scope use `pid`.
        val pid = paramId()
        // Wire framing reaching us is `[TPDU?][ISO 8583]`. NacTcpServer's
        // BINARY auto-strip only fires when the wire skipped the length
        // prefix entirely (`buf[0] == 0x60`); for `[length][TPDU][8583]`
        // packets the length-strip leaves the 5-byte TPDU attached and the
        // unpacker would mis-read it as MTI + bitmap. Detect and drop the
        // legacy TPDU here so both wire shapes converge before unpack.
        val (requestTpdu, effective) = stripLegacyTpdu(request)
        NacDiag.log(
            "Responder",
            "ENTER paramId=$pid rawSize=${request.size} effSize=${effective.size} " +
                "tpdu=${requestTpdu?.let { NacDiag.hex(it) } ?: "<none>"} " +
                "hex=${NacDiag.hex(effective)}",
        )
        emit(NacResponderEvent.Request(effective))

        val auto = autoEnabled()
        NacDiag.log("Responder", "autoEnabled=$auto")
        if (!auto) {
            emit(NacResponderEvent.Skipped(effective, NacResponderEvent.Skipped.SkipReason.AUTO_DISABLED))
            throw AutoDisabledException(extractMtiHint(effective))
        }

        // Hot-reload: pick up any in-flight `t_iso8583` edits made by the
        // UI between requests. See class KDoc "Profile hot-reload".
        val profile: Iso8583FieldProfile = fieldDao.loadProfile(pid)
        val generator = BitDataGenerator(bitDataDao, macProvider, fieldProfile = profile)

        val parsed = try {
            Iso8583Unpacker.unpack(effective, profile.fields, mtiEncoding = MTI_ENCODING)
        } catch (t: Exception) {
            NacDiag.log("Responder", "PARSE-FAIL ${t.javaClass.simpleName}: ${t.message}")
            val ex = NacResponderException("Failed to parse request: ${t.message}", t)
            emit(NacResponderEvent.Error(ex))
            throw ex
        }
        val bit3Hex = parsed[3]?.let { NacDiag.hex(it, 16) } ?: "<absent>"
        val bit3Ascii = parsed[3]?.let { runCatching { String(it, Charsets.US_ASCII) }.getOrDefault("?") } ?: "<absent>"
        NacDiag.log(
            "Responder",
            "PARSED mti=${parsed.mti} bit3.hex=$bit3Hex bit3.ascii='$bit3Ascii' bitsPresent=${parsed.fields.keys.sorted()}",
        )

        val match: MatchResult = matcher.match(MatchInput(parsed, pid))
            ?: run {
                NacDiag.log("Responder", "NO-MATCH mti=${parsed.mti}")
                val ex = NoMatchException(parsed.mti)
                emit(NacResponderEvent.NoMatch(parsed))
                throw ex
            }
        NacDiag.log(
            "Responder",
            "MATCH dataId=${match.rule.dataId} criteria=${match.criteria} specificity=${match.specificity}",
        )
        emit(NacResponderEvent.MatchedRule(parsed, match))

        val response: Iso8583Message = try {
            generator.generate(parsed, pid, match.rule.dataId)
        } catch (t: Exception) {
            NacDiag.log("Responder", "GEN-FAIL dataId=${match.rule.dataId} ${t.javaClass.simpleName}: ${t.message}")
            val ex = NacResponderException(
                "Failed to generate response (dataId=${match.rule.dataId}): ${t.message}",
                t,
            )
            emit(NacResponderEvent.Error(ex))
            throw ex
        }
        NacDiag.log("Responder", "GENERATED responseMti=${response.mti}")

        val (responseAfterArqc, arqcResult) = runArqc(parsed, response)

        val bytes = try {
            Iso8583Packer.pack(responseAfterArqc, profile.fields, mtiEncoding = MTI_ENCODING)
        } catch (t: Exception) {
            NacDiag.log("Responder", "PACK-FAIL mti=${responseAfterArqc.mti} ${t.javaClass.simpleName}: ${t.message}")
            val ex = NacResponderException(
                "Failed to pack response (mti=${responseAfterArqc.mti}): ${t.message}",
                t,
            )
            emit(NacResponderEvent.Error(ex))
            throw ex
        }
        // Re-prepend a reversed TPDU when the request carried one. PDA echoes
        // the legacy 5-byte TPDU back with the source/destination address
        // fields swapped (`60 SS SS DD DD` request → `60 DD DD SS SS` reply).
        // Without this the terminal cannot route the response and triggers
        // the reversal flow even though the ISO 8583 payload is correct.
        val finalBytes = if (requestTpdu != null) {
            val withTpdu = ByteArray(TPDU_LENGTH_BYTES + bytes.size)
            withTpdu[0] = requestTpdu[0]              // tag (0x60)
            withTpdu[1] = requestTpdu[3]              // resp src = req dst hi
            withTpdu[2] = requestTpdu[4]              // resp src = req dst lo
            withTpdu[3] = requestTpdu[1]              // resp dst = req src hi
            withTpdu[4] = requestTpdu[2]              // resp dst = req src lo
            System.arraycopy(bytes, 0, withTpdu, TPDU_LENGTH_BYTES, bytes.size)
            withTpdu
        } else {
            bytes
        }
        NacDiag.log(
            "Responder",
            "PACKED size=${bytes.size} totalSize=${finalBytes.size} " +
                "respTpdu=${if (requestTpdu != null) NacDiag.hex(finalBytes.copyOfRange(0, TPDU_LENGTH_BYTES)) else "<none>"} " +
                "hex=${NacDiag.hex(finalBytes)} arqc=${arqcResult?.javaClass?.simpleName ?: "off"}",
        )
        arqcResult?.let { emit(NacResponderEvent.Arqc(it)) }
        emit(NacResponderEvent.Response(parsed, responseAfterArqc, finalBytes, match))
        if (delaySeconds > 0) {
            sleeper(delaySeconds * MILLIS_PER_SECOND)
        }
        return finalBytes
    }

    /**
     * Run the optional ARQC engine. Returns the (possibly mutated)
     * response paired with the verification status (or null if the
     * engine was disabled / no factors loaded).
     */
    private fun runArqc(
        request: Iso8583Message,
        response: Iso8583Message,
    ): Pair<Iso8583Message, ArqcResult?> {
        val engine = arqcEngine ?: return response to null
        val factors = arqcFactors()
        if (factors.isEmpty()) return response to null
        val outcome = engine.process(request, response, factors)
        return outcome.mutatedResponse to outcome.verifyResult
    }

    private fun emit(event: NacResponderEvent) {
        // Callback runs synchronously on the responder thread (the TCP
        // worker). UI subscribers must marshal to their own event loop.
        // Swallow listener errors so a buggy subscriber cannot crash the
        // responder pipeline; they are not part of the wire-level contract.
        try {
            onEvent(event)
        } catch (_: Throwable) {
            // best-effort: subscribers should never break the responder.
        }
    }

    /**
     * Best-effort MTI extractor for the Skipped event hint. We avoid
     * running the full Iso8583Unpacker here — Auto-off should be near-zero
     * cost and we don't want to throw on garbage frames before the user
     * even sees the request. Returns "?" when the bytes are too short or
     * the MTI nibbles aren't valid BCD.
     */
    private fun extractMtiHint(bytes: ByteArray): String {
        if (bytes.size < 2) return "?"
        fun nibblesValid(b: Byte): Boolean {
            val hi = (b.toInt() ushr 4) and 0x0F
            val lo = b.toInt() and 0x0F
            return hi <= 9 && lo <= 9
        }
        if (!nibblesValid(bytes[0]) || !nibblesValid(bytes[1])) return "?"
        return "%02X%02X".format(bytes[0].toInt() and 0xFF, bytes[1].toInt() and 0xFF)
    }

    /**
     * Drop a 5-byte legacy BMI TPDU prefix when the heuristic matches.
     * Mirrors `NacTcpServer.looksLikeLegacyTpduPrefixed` but operates on
     * the post-length-strip payload so the `[length][TPDU][8583]` wire
     * shape converges with the bare-TPDU shape that the transport layer
     * already handles. Conservative checks (`bytes[0] == 0x60`,
     * BCD-valid MTI nibbles right after the TPDU, plus a minimum length
     * for MTI + primary bitmap) keep the false-positive rate low — a
     * legitimate ISO 8583 message that begins with byte 0x60 would need
     * an MTI like "60xx" which the BMI catalogue does not use.
     */
    /**
     * Detect and split a 5-byte legacy BMI TPDU prefix.
     *
     * Returns `(tpdu, payload)` when the heuristic matches: the first byte
     * is `0x60` and the two bytes immediately after the TPDU are valid BCD
     * nibbles (i.e. start of the ISO 8583 MTI). Otherwise returns
     * `(null, bytes)` unchanged.
     *
     * Capturing the TPDU (vs. the previous strip-and-discard behaviour) is
     * required so [respond] can echo it back with the source/destination
     * fields reversed — PDA's wire-level convention. Without that echo the
     * peer terminal cannot route the response and falls back to reversal
     * retries, which is the bug we hit on the SBI link.
     */
    private fun stripLegacyTpdu(bytes: ByteArray): Pair<ByteArray?, ByteArray> {
        if (bytes.size < TPDU_LENGTH_BYTES + MIN_AFTER_TPDU) return null to bytes
        if ((bytes[0].toInt() and 0xFF) != TPDU_TAG) return null to bytes
        if (!isBcdNibbles(bytes[TPDU_LENGTH_BYTES])) return null to bytes
        if (!isBcdNibbles(bytes[TPDU_LENGTH_BYTES + 1])) return null to bytes
        return bytes.copyOfRange(0, TPDU_LENGTH_BYTES) to
            bytes.copyOfRange(TPDU_LENGTH_BYTES, bytes.size)
    }

    private fun isBcdNibbles(b: Byte): Boolean {
        val v = b.toInt() and 0xFF
        return ((v ushr 4) and 0x0F) <= 9 && (v and 0x0F) <= 9
    }

    private companion object {
        // Profiles imported from real PDA `.dmp` files use BCD MTI, matching
        // the rest of the project (see `Iso8583Packer.pack` defaults).
        val MTI_ENCODING: Encoding = Encoding.BCD
        const val MILLIS_PER_SECOND: Long = 1_000L
        const val TPDU_LENGTH_BYTES = 5
        const val TPDU_TAG = 0x60
        const val MIN_AFTER_TPDU = 2 + 8 // MTI + primary bitmap
    }
}

/**
 * Base error type surfaced by [NacAutoResponder]. The wrapped [cause]
 * (when non-null) is the original parsing / generation / packing
 * exception. The transport layer catches this and **closes** the
 * connection. To distinguish "no rule matched, drop silently" from real
 * failures, callers must catch [NoMatchException] separately.
 */
open class NacResponderException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

/**
 * Thrown by [NacAutoResponder] when [RspRuleMatcher] returns `null` for
 * the request: there is no `t_rsprule` row that matches the incoming MTI
 * / proc-code / bit predicate. The transport layer treats this specifically
 * — it logs and continues the read loop without writing a reply or
 * closing the connection (mirrors PDA's "No response rule defined,
 * skipping process." behaviour, reports/16 §8 / reports/12 §5.1).
 *
 * Carries the request MTI so callers can render an actionable message
 * without re-parsing the bytes.
 */
class NoMatchException(val mti: String) :
    NacResponderException("No matching rule for MTI=$mti")

/**
 * Thrown by [NacAutoResponder.respond] when `autoEnabled()` returns
 * false. The transport layer catches it the same way as
 * [NoMatchException]: no reply is written, the connection is left
 * open (or closed when `oneTxn = true`). Carries an MTI hint so the
 * UI can show "Auto off — ignored 0100" without re-parsing.
 */
class AutoDisabledException(val mti: String) :
    NacResponderException("Auto disabled, ignored MTI=$mti")

/**
 * Lifecycle events emitted as a request flows through [NacAutoResponder].
 * UI pages subscribe via the constructor's `onEvent` callback.
 *
 *  - [Request] — raw bytes received before any decoding.
 *  - [MatchedRule] — request decoded and a matching rule was selected.
 *  - [Response] — response generated, packed, and ready to send.
 *  - [NoMatch] — request decoded but no `t_rsprule` matched. The
 *               transport drops the request silently; this event lets
 *               the UI surface the skip without showing a red error.
 *  - [Error] — a phase failed; the responder is about to throw.
 *
 * Events are delivered synchronously on the responder's worker thread.
 */
sealed class NacResponderEvent {
    data class Request(val bytes: ByteArray) : NacResponderEvent() {
        override fun equals(other: Any?): Boolean =
            this === other || (other is Request && bytes.contentEquals(other.bytes))

        override fun hashCode(): Int = bytes.contentHashCode()
    }

    data class MatchedRule(
        val request: Iso8583Message,
        val match: MatchResult,
    ) : NacResponderEvent()

    data class Response(
        val request: Iso8583Message,
        val response: Iso8583Message,
        val bytes: ByteArray,
        val match: MatchResult,
    ) : NacResponderEvent() {
        override fun equals(other: Any?): Boolean = this === other ||
            (other is Response &&
                request == other.request &&
                response == other.response &&
                bytes.contentEquals(other.bytes) &&
                match == other.match)

        override fun hashCode(): Int {
            var result = request.hashCode()
            result = 31 * result + response.hashCode()
            result = 31 * result + bytes.contentHashCode()
            result = 31 * result + match.hashCode()
            return result
        }
    }

    data class NoMatch(val request: Iso8583Message) : NacResponderEvent()

    data class Error(val cause: NacResponderException) : NacResponderEvent()

    /**
     * Emitted after ARQC verification + ARPC generation has run for a
     * request that produced a regular Auto response. Carries the typed
     * [ArqcResult] so subscribers can render Verified / Failed / NoKey
     * / NoArqcInBit55 / Skipped distinctly. Not emitted when the ARQC
     * engine was disabled or no factor map was loaded.
     */
    data class Arqc(val result: ArqcResult) : NacResponderEvent()

    /**
     * Emitted when the responder is short-circuited because the user has
     * Auto disabled. The transport layer treats this like [NoMatch]:
     * no reply is written and the connection stays open. Lets the UI
     * surface "request received but Auto is off" without showing a red
     * error.
     */
    data class Skipped(val request: ByteArray, val reason: SkipReason) : NacResponderEvent() {
        enum class SkipReason { AUTO_DISABLED }

        override fun equals(other: Any?): Boolean = this === other ||
            (other is Skipped && reason == other.reason && request.contentEquals(other.request))

        override fun hashCode(): Int = 31 * reason.hashCode() + request.contentHashCode()
    }

    /**
     * Emitted when the active client connection has been closed — either
     * by an operator pressing Close on the UI or by the listener being
     * stopped while a peer was connected. Lets the UI's `Connected` pill
     * derive entirely from controller events instead of manually writing
     * `connected = false` in the click handler.
     */
    data object ClientClosed : NacResponderEvent()

    /**
     * Emitted once per accepted peer right after the TCP socket is
     * registered as the active client. Carries the resolved remote
     * address ([host] is the IP literal — no reverse-DNS) and remote
     * [port]. The UI uses this to show "who connected" in the Client
     * field of the connection bar; without it operators cannot tell
     * which device dialed in.
     */
    data class PeerConnected(val host: String, val port: Int) : NacResponderEvent()
}
