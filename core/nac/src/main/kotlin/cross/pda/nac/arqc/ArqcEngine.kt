package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.emvtlv.TlvNode
import cross.pda.emvtlv.TlvParser
import cross.pda.iso8583.Iso8583Message
import cross.pda.storage.AcKeyDao
import cross.pda.storage.AcKeyType
import cross.pda.storage.ArqcFactor

/**
 * Result of a single ARQC verification attempt against an incoming
 * request and outgoing response. Drives both the wire-level Bit 55
 * mutation and the UI-facing log line.
 *
 *  - [Verified]      the incoming 9F26 matches the value computed from
 *                    PAN/PSN/CDOL1; ARPC was generated with the
 *                    successful ARC and written into Tag 91 + 8A.
 *  - [Failed]        9F26 differs; ARPC was generated using the
 *                    Failure ARC factor (default Bit 59) and still
 *                    written back so the issuer-script flow surfaces
 *                    the rejection on the POS side.
 *  - [NoKey]         no `t_ackey` row matched the request PAN. The
 *                    response Bit 55 is left untouched — the operator
 *                    has to add a key first.
 *  - [NoArqcInBit55] PAN/PSN/UDK all resolved but the request Bit 55
 *                    has no Tag 9F26. Either the POS sent a non-EMV
 *                    transaction or the field is missing; we leave the
 *                    response untouched.
 *  - [Skipped]       a precondition could not be met (factor missing,
 *                    PAN absent from the request, etc). The reason is
 *                    surfaced verbatim to the UI log.
 */
sealed class ArqcResult {
    data class Verified(val arc: ByteArray, val arpc: ByteArray) : ArqcResult()
    data class Failed(val arc: ByteArray, val arpc: ByteArray) : ArqcResult()
    data object NoKey : ArqcResult()
    data object NoArqcInBit55 : ArqcResult()
    data class Skipped(val reason: String) : ArqcResult()
}

/**
 * The two outputs of [ArqcEngine.process]: a verification status that
 * the responder can emit as a [cross.pda.nac.NacResponderEvent.Arqc]
 * event, and a (possibly mutated) response message ready to pack.
 *
 * The mutated response is always returned even on failure paths so
 * callers can substitute it into their flow without branching on
 * [verifyResult] every time. On [ArqcResult.NoKey] / [NoArqcInBit55] /
 * [Skipped] the response is byte-identical to the input.
 */
data class ArqcOutcome(
    val verifyResult: ArqcResult,
    val mutatedResponse: Iso8583Message,
)

/**
 * Hook point for [cross.pda.nac.NacAutoResponder] to plug in ARQC
 * verification + ARPC generation. Implementations decide where the
 * keys come from (default: [AcKeyDao]) but the ISO 8583 / TLV /
 * crypto plumbing is locked down by the interface so swapping the
 * key source out doesn't risk touching wire bytes.
 */
interface ArqcEngine {
    fun process(
        request: Iso8583Message,
        response: Iso8583Message,
        factors: Map<String, ArqcFactor>,
    ): ArqcOutcome
}

/**
 * Default [ArqcEngine] backed by [AcKeyDao].
 *
 * Per request:
 *
 *   1. Read PAN (default Bit 2), PSN (default Bit 23), Bit 55 from
 *      [request]; ARC (default Bit 39) and Failure ARC (default Bit 59)
 *      from [response]. The factor map decides which bits actually
 *      hold each value — any of them missing in the factor map
 *      short-circuits to [ArqcResult.Skipped].
 *   2. Look up `t_ackey` by longest PAN prefix.
 *      - [AcKeyType.PREFIX]: derive UDK from MDK via [UdkDeriver]
 *        (Visa CVN 10 / Method A).
 *      - [AcKeyType.EXACT]: use `keyHex` directly as the UDK.
 *   3. Compute the expected ARQC over CDOL1 ([Cdol1Builder] +
 *      [ArqcVerifier.compute]).
 *   4. Compare against incoming Tag 9F26.
 *      - Match → use response ARC, generate ARPC, mutate Bit 55 with
 *        Tag 91/8A → [ArqcResult.Verified].
 *      - No match → use Failure ARC, generate ARPC, mutate Bit 55 →
 *        [ArqcResult.Failed]. We still mutate so the issuer-script
 *        contract on the POS side gets a well-formed Tag 91.
 *
 * Algorithm details live in [UdkDeriver], [ArqcVerifier],
 * [ArpcGenerator], [Bit55Mutator]. This class only orchestrates and
 * translates between Iso8583 fields and byte buffers.
 */
class ArqcEngineImpl(private val acKeyDao: AcKeyDao) : ArqcEngine {

    override fun process(
        request: Iso8583Message,
        response: Iso8583Message,
        factors: Map<String, ArqcFactor>,
    ): ArqcOutcome {
        val panBit = factorBit(factors, "PAN") ?: return skip("PAN factor missing", response)
        val psnBit = factorBit(factors, "PAN Seq No")
        val iccBit = factorBit(factors, "ICC Data") ?: return skip("ICC Data factor missing", response)
        val arcBit = factorBit(factors, "ARC") ?: return skip("ARC factor missing", response)
        val failureArcBit = factorBit(factors, "Failure ARC") ?: arcBit

        val pan = bytesToAscii(request.fields[panBit])
            ?: return skip("PAN absent from Bit$panBit", response)
        val psn = psnBit?.let { bytesToAscii(request.fields[it]) } ?: "00"
        val bit55 = request.fields[iccBit]
            ?: return skip("Bit$iccBit absent from request", response)
        val rspArc = bytesToAscii(response.fields[arcBit])?.toByteArray(Charsets.US_ASCII)
            ?: return skip("response ARC missing from Bit$arcBit", response)
        val failArc = bytesToAscii(response.fields[failureArcBit])?.toByteArray(Charsets.US_ASCII)
            ?: rspArc

        val acKey = acKeyDao.findByPanLongestPrefix(pan)
            ?: return ArqcOutcome(ArqcResult.NoKey, response)

        val udk = when (acKey.type) {
            AcKeyType.PREFIX -> UdkDeriver.derive(acKey.keyHex, pan, psn)
            AcKeyType.EXACT -> Hex.decode(acKey.keyHex)
        }

        val nodes = TlvParser.parse(bit55, ffAsNull = false)
        val expected = try {
            ArqcVerifier.compute(udk, nodes)
        } catch (t: Exception) {
            return ArqcOutcome(ArqcResult.Skipped("compute failed: ${t.message}"), response)
        }
        val incoming = findTag(nodes, "9F26")
            ?: return ArqcOutcome(ArqcResult.NoArqcInBit55, response)

        val matched = incoming.contentEquals(expected)
        val arcUsed = if (matched) rspArc else failArc
        val arpc = ArpcGenerator.generate(udk, expected, arcUsed)
        val newBit55 = Bit55Mutator.writeIssuerAuth(bit55, arpc, arcUsed)
        val mutatedFields = response.fields.toMutableMap().apply { put(iccBit, newBit55) }
        val mutated = response.copy(fields = mutatedFields)

        val verify = if (matched) {
            ArqcResult.Verified(arcUsed, arpc)
        } else {
            ArqcResult.Failed(arcUsed, arpc)
        }
        return ArqcOutcome(verify, mutated)
    }

    private fun skip(reason: String, response: Iso8583Message): ArqcOutcome =
        ArqcOutcome(ArqcResult.Skipped(reason), response)

    private fun factorBit(factors: Map<String, ArqcFactor>, item: String): Int? =
        factors[item]?.value?.toIntOrNull()

    private fun bytesToAscii(b: ByteArray?): String? =
        b?.let { String(it, Charsets.US_ASCII).trim() }

    private fun findTag(nodes: List<TlvNode>, tag: String): ByteArray? {
        for (n in nodes) {
            if (n.tag.equals(tag, ignoreCase = true)) return n.value
            findTag(n.children, tag)?.let { return it }
        }
        return null
    }
}
