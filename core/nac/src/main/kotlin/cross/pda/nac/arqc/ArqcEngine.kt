package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.crypto.CipherMode
import cross.pda.crypto.Padding
import cross.pda.crypto.Sm4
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

    private companion object {
        /** First nibble of CSU that selects the V11 GM (SM3 + SM4) ARPC path. */
        const val CSU_NIBBLE_SM3: Int = 4
        /** ARPC length in bytes — both DES and SM3 paths emit 8 bytes. */
        const val ARPC_LEN: Int = 8
    }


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
        val csuBit = factorBit(factors, "CSU") // optional — V11 GM ARPC routing

        val pan = bytesToAscii(request.fields[panBit])
            ?: return skip("PAN absent from Bit$panBit", response)
        val psn = psnBit?.let { bytesToAscii(request.fields[it]) } ?: "00"
        val bit55 = request.fields[iccBit]
            ?: return skip("Bit$iccBit absent from request", response)
        val rspArc = bytesToAscii(response.fields[arcBit])?.toByteArray(Charsets.US_ASCII)
            ?: return skip("response ARC missing from Bit$arcBit", response)
        val failArc = bytesToAscii(response.fields[failureArcBit])?.toByteArray(Charsets.US_ASCII)
            ?: rspArc
        if (!isValidArc(rspArc)) return skip("response ARC must be 1..8 bytes, got ${rspArc.size}", response)
        if (!isValidArc(failArc)) return skip("failure ARC must be 1..8 bytes, got ${failArc.size}", response)

        val acKey = acKeyDao.findByPanLongestPrefix(pan)
            ?: return ArqcOutcome(ArqcResult.NoKey, response)

        val udk = when (acKey.type) {
            AcKeyType.PREFIX -> UdkDeriver.derive(acKey.keyHex, pan, psn)
            AcKeyType.EXACT -> Hex.decode(acKey.keyHex)
        }

        val nodes = try {
            TlvParser.parse(bit55, ffAsNull = false)
        } catch (t: RuntimeException) {
            return skip("Bit$iccBit malformed TLV: ${t.message ?: t.javaClass.simpleName}", response)
        }

        // V11 GM ARPC routing: when the CSU first nibble is 4, SK_AC is
        // derived via SM3 and ARPC is encrypted with SM4-ECB instead of
        // 3DES. See `reports/05_pda_algorithm_dll_reverse.md §2.5`
        // (`r12b == 4` branch of `PdaAlgorithm_GenerateARPC`).
        if (csuBit != null && isSm3Path(request.fields[csuBit])) {
            return processSm3Path(udk, pan, psn, nodes, bit55, rspArc, failArc, iccBit, response)
        }

        val incoming = findTag(nodes, "9F26")
            ?: return ArqcOutcome(ArqcResult.NoArqcInBit55, response)
        if (incoming.size != ARPC_LEN) {
            return skip("Tag 9F26 must be $ARPC_LEN bytes, got ${incoming.size}", response)
        }

        val expected = try {
            ArqcVerifier.compute(udk, nodes)
        } catch (t: Exception) {
            return ArqcOutcome(ArqcResult.Skipped("compute failed: ${t.message}"), response)
        }

        val matched = incoming.contentEquals(expected)
        val arcUsed = if (matched) rspArc else failArc
        val arpc = ArpcGenerator.generate(udk, incoming, arcUsed)
        val newBit55 = try {
            Bit55Mutator.writeIssuerAuth(bit55, arpc, arcUsed)
        } catch (t: RuntimeException) {
            return skip("write issuer auth failed: ${t.message ?: t.javaClass.simpleName}", response)
        }
        val mutatedFields = response.fields.toMutableMap().apply { put(iccBit, newBit55) }
        val mutated = response.copy(fields = mutatedFields)

        val verify = if (matched) {
            ArqcResult.Verified(arcUsed, arpc)
        } else {
            ArqcResult.Failed(arcUsed, arpc)
        }
        return ArqcOutcome(verify, mutated)
    }

    /**
     * Returns true when [csuBytes] is non-null, non-empty, and its first
     * (most-significant) nibble equals 4 — the V11 GM cryptogram marker.
     */
    private fun isSm3Path(csuBytes: ByteArray?): Boolean {
        if (csuBytes == null || csuBytes.isEmpty()) return false
        return ((csuBytes[0].toInt() ushr 4) and 0x0F) == CSU_NIBBLE_SM3
    }

    /**
     * V11 GM ARPC path: SK_AC = SM3(IMK_AC || PAN_BCD || PSN || ATC)[0..15],
     * then ARPC = SM4_ECB(SK_AC, ARQC XOR pad8(ARC))[0..7].
     *
     * The card's ARQC (Tag 9F26) is verified by re-MACing CDOL1 with
     * SM4-CBC-MAC under SK_AC — match → [ArqcResult.Verified] uses the
     * response ARC; mismatch → [ArqcResult.Failed] uses the failure ARC
     * (passed in via [failArc]) so issuer-script semantics on the POS
     * still see a well-formed 91/8A pair.
     */
    @Suppress("LongParameterList")
    private fun processSm3Path(
        imkAc: ByteArray,
        pan: String,
        psn: String,
        nodes: List<TlvNode>,
        bit55: ByteArray,
        rspArc: ByteArray,
        failArc: ByteArray,
        iccBit: Int,
        response: Iso8583Message,
    ): ArqcOutcome {
        val cardArqc = findTag(nodes, "9F26")
            ?: return ArqcOutcome(ArqcResult.NoArqcInBit55, response)
        if (cardArqc.size != ARPC_LEN) {
            return skip("Tag 9F26 must be $ARPC_LEN bytes, got ${cardArqc.size}", response)
        }
        val atcBytes = findTag(nodes, "9F36")
            ?: return ArqcOutcome(ArqcResult.Skipped("Tag 9F36 (ATC) missing in Bit$iccBit"), response)
        if (atcBytes.size < 2) {
            return ArqcOutcome(ArqcResult.Skipped("Tag 9F36 must be 2 bytes, got ${atcBytes.size}"), response)
        }
        val psnInt = psn.toIntOrNull() ?: 0
        val atc = ((atcBytes[0].toInt() and 0xFF) shl 8) or (atcBytes[1].toInt() and 0xFF)

        val skAc = SkAcDeriver.derive(SkAcMode.Sm3, imkAc, pan, psnInt, atc)

        // SM4-CBC-MAC over CDOL1 → expected ARQC. Mismatch swaps to
        // failure ARC the same way the DES branch does.
        val expectedArqc = try {
            ArqcVerifier.computeSm4(skAc, nodes)
        } catch (t: Exception) {
            return ArqcOutcome(ArqcResult.Skipped("computeSm4 failed: ${t.message}"), response)
        }
        val matched = cardArqc.contentEquals(expectedArqc)
        val arcUsed = if (matched) rspArc else failArc

        // SM4 block is 16 bytes; the 8-byte ARQC ⊕ ARC8 pre-image is right-
        // padded with zeros to a single SM4 block, encrypted, and then
        // truncated back to 8 bytes as the ARPC (per the V11 spec).
        // ARPC is computed against the **card's own ARQC** so a matching
        // POS/issuer pair derives the same ARPC even when we override
        // the ARC slot for the failure path.
        val padded = ByteArray(8).also { arcUsed.copyInto(it, 0, 0, minOf(arcUsed.size, 8)) }
        val xored = ByteArray(Sm4.BLOCK_SIZE).also {
            for (i in 0 until ARPC_LEN) {
                it[i] = (cardArqc[i].toInt() xor padded[i].toInt()).toByte()
            }
        }
        val arpcBlock = Sm4.encrypt(skAc, xored, CipherMode.ECB, Padding.NO_PADDING)
        val arpc = arpcBlock.copyOf(ARPC_LEN)

        val newBit55 = try {
            Bit55Mutator.writeIssuerAuth(bit55, arpc, arcUsed)
        } catch (t: RuntimeException) {
            return skip("write issuer auth failed: ${t.message ?: t.javaClass.simpleName}", response)
        }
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

    private fun isValidArc(bytes: ByteArray): Boolean = bytes.size in 1..ARPC_LEN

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
