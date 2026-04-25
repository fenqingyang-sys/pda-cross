package cross.pda.emvtlv.engine

import cross.pda.emvtlv.dict.BitFieldDict
import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.dict.TagEnumDict
import cross.pda.emvtlv.handler.AciAosaDirectHandler
import cross.pda.emvtlv.handler.AflDirectHandler
import cross.pda.emvtlv.handler.Amex9F71DirectHandler
import cross.pda.emvtlv.handler.AmexCardInterfaceDirectHandler
import cross.pda.emvtlv.handler.ArcDirectHandler
import cross.pda.emvtlv.handler.Card9F69DirectHandler
import cross.pda.emvtlv.handler.CidDirectHandler
import cross.pda.emvtlv.handler.CvmListDirectHandler
import cross.pda.emvtlv.handler.CvmResultsDirectHandler
import cross.pda.emvtlv.handler.IadDirectHandler
import cross.pda.emvtlv.handler.IssuerScriptResultsDirectHandler
import cross.pda.emvtlv.handler.Jcb9F50DirectHandler
import cross.pda.emvtlv.handler.Jcb9F60DirectHandler
import cross.pda.emvtlv.handler.KernelIdentifierDirectHandler
import cross.pda.emvtlv.handler.LogEntryDirectHandler
import cross.pda.emvtlv.handler.MagStripeCvmCapabilityDirectHandler
import cross.pda.emvtlv.handler.McDsAcTypeDirectHandler
import cross.pda.emvtlv.handler.McErrorIndicationDirectHandler
import cross.pda.emvtlv.handler.McOutcomeParameterSetDirectHandler
import cross.pda.emvtlv.handler.McReferenceControlParameterDirectHandler
import cross.pda.emvtlv.handler.McUiRequestDataDirectHandler
import cross.pda.emvtlv.handler.PbocCardProduct9F63DirectHandler
import cross.pda.emvtlv.handler.PciiDirectHandler
import cross.pda.emvtlv.handler.PhoneMessageTable9F8131DirectHandler
import cross.pda.emvtlv.handler.Tag87DirectHandler
import cross.pda.emvtlv.handler.ThirdPartyDataDirectHandler

/**
 * Built-in EMV TLV interpreter registry.
 *
 * Mirrors PDA's 4-step dispatch (`0x41c450`):
 *   1) direct handler at (tag, currentSpec)
 *   2) bit-field handler at (tag, currentSpec)
 *   3) enum handler at (tag, currentSpec)  — note: enum's own spec
 *      fallback chain is current -> 2 -> 1, applied internally
 *   4) direct handler at (tag, 2) then (tag, 1)
 * Returns null when nothing matches; the caller falls back to the generic
 * `t_emvtlv` display (numeric/binary/hex by `type` column).
 *
 * The bit-field handler intentionally does NOT participate in spec
 * fallback — PDA's dispatcher only falls back the direct-handler lookup,
 * not the generic bit-field probe, and our reverse-engineering notes
 * (`reverse_pages` docs) confirm that. Many bit-field entries live at
 * spec 4/16/32/64; the user must select the matching spec to surface them.
 */
class InterpreterRegistry(
    private val direct: List<DirectHandlerEntry>,
    private val bitField: BitFieldHandler,
    private val tagEnum: EnumHandler,
    private val lookups: InternalLookupDict,
) {

    private val directByKey: Map<Pair<String, Int>, DirectHandler> =
        direct.associate { it.tag.uppercase() to it.spec to it.handler }

    fun interpret(tag: String, spec: Int, value: ByteArray): String? {
        val tagU = tag.uppercase()

        // 1) direct[tag, currentSpec]
        directByKey[tagU to spec]?.let { return it.interpret(value, lookups) }

        // 2) bit-field[tag, currentSpec]
        bitField.interpret(tagU, spec, value)?.let { return it }

        // 3) enum[tag, currentSpec]  (with internal 2->1 fallback)
        tagEnum.interpret(tagU, spec, value)?.let { return it }

        // 4) direct fallback chain: spec=2 then spec=1.
        if (spec != 2) directByKey[tagU to 2]?.let { return it.interpret(value, lookups) }
        if (spec != 1) directByKey[tagU to 1]?.let { return it.interpret(value, lookups) }

        return null
    }

    companion object {
        /**
         * Build a registry from the bundled TSV resources, optionally
         * appending more direct handlers (later EV3 waves will register
         * ~25 more here without touching this class).
         *
         * The two seed direct handlers — CID (9F27) and AFL (94) — are
         * always installed at spec=1 so the legacy behaviour is preserved.
         */
        fun bundled(extraDirect: List<DirectHandlerEntry> = emptyList()): InterpreterRegistry {
            val bitFieldDict = BitFieldDict.loadBundled()
            val enumDict = TagEnumDict.loadBundled()
            val lookups = InternalLookupDict.loadBundled()
            val bitField = BitFieldHandler(bitFieldDict)

            val seed = listOf(
                DirectHandlerEntry("9F27", 1, CidDirectHandler),
                DirectHandlerEntry("94", 1, AflDirectHandler),
                // ---- EV3-Easy ----
                DirectHandlerEntry("87", 1, Tag87DirectHandler),
                DirectHandlerEntry("9F4D", 1, LogEntryDirectHandler),
                DirectHandlerEntry("DF4D", 1, LogEntryDirectHandler),
                DirectHandlerEntry("9F50", 16, Jcb9F50DirectHandler),
                DirectHandlerEntry("9F60", 16, Jcb9F60DirectHandler),
                DirectHandlerEntry("9F71", 32, Amex9F71DirectHandler),
                DirectHandlerEntry("DF8108", 4, McDsAcTypeDirectHandler),
                DirectHandlerEntry("DF8114", 4, McReferenceControlParameterDirectHandler),
                DirectHandlerEntry("DF811E", 4, MagStripeCvmCapabilityDirectHandler),
                DirectHandlerEntry("DF812C", 4, MagStripeCvmCapabilityDirectHandler),
                // ---- end EV3-Easy ----
                // ---- EV3-Medium ----
                DirectHandlerEntry("8A", 1, ArcDirectHandler),
                DirectHandlerEntry("8E", 1, CvmListDirectHandler),
                DirectHandlerEntry("9F34", 1, CvmResultsDirectHandler),
                DirectHandlerEntry("DF4B", 4, PciiDirectHandler),
                DirectHandlerEntry("DF31", 1, IssuerScriptResultsDirectHandler),
                DirectHandlerEntry("9F5B", 8, IssuerScriptResultsDirectHandler),
                DirectHandlerEntry("9F6E", 1, ThirdPartyDataDirectHandler),
                DirectHandlerEntry("9F5D", 1, AciAosaDirectHandler),
                DirectHandlerEntry("9F2A", 1, KernelIdentifierDirectHandler),
                DirectHandlerEntry("9F70", 32, AmexCardInterfaceDirectHandler),
                DirectHandlerEntry("DF8115", 4, McErrorIndicationDirectHandler),
                DirectHandlerEntry("DF8116", 4, McUiRequestDataDirectHandler),
                DirectHandlerEntry("DF8129", 4, McOutcomeParameterSetDirectHandler),
                // ---- end EV3-Medium ----
                // ---- EV3-Hard ----
                DirectHandlerEntry("9F10", 1, IadDirectHandler),
                DirectHandlerEntry("9F63", 2, PbocCardProduct9F63DirectHandler),
                DirectHandlerEntry("9F69", 2, Card9F69DirectHandler(bitField)),
                DirectHandlerEntry("DF8131", 4, PhoneMessageTable9F8131DirectHandler),
                // ---- end EV3-Hard ----
            )
            return InterpreterRegistry(
                direct = seed + extraDirect,
                bitField = bitField,
                tagEnum = EnumHandler(enumDict),
                lookups = lookups,
            )
        }
    }
}
