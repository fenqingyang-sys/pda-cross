package cross.pda.app.ui.pages

import cross.pda.storage.EmvSpec
import cross.pda.storage.PageParam
import cross.pda.storage.PageParamDao

/**
 * The 6 user-configurable parameters that drive the EmvTLV analyser
 * tab. Mirrors `t_paramitem.page = 9` in the original PDA database.
 *
 * `emvSpec` selects which (tag, spec) pair the [InterpreterRegistry]
 * dispatcher matches against. The legacy database stores `0` as a
 * "not set" sentinel; on load we promote that to [EmvSpec.GENERAL]
 * (`code = 1`) so the registry always has a valid spec to dispatch on.
 *
 * The remaining 5 parameters drive small toggles in the UI:
 *
 * - `ffAsNull`: passed through to [TlvParser.parse]; when true, trailing
 *   `FF` bytes are skipped as ISO/IEC 7816 padding.
 * - `isoMode`, `isoLen`, `bcdLen`: future-feature placeholders. The
 *   parser only handles ISO/BER-TLV mode today, but the UI reserves
 *   the controls so the feature map matches the reverse-engineering
 *   docs. Non-default values trigger a TODO log.
 * - `showComment`: when true the Graph view labels each tag with its
 *   `t_emvtlv.comment` (always on today via [EmvTlvPageState.lookupTagName],
 *   gated here for future fidelity with PDA's checkbox).
 */
data class EmvTlvParamSet(
    val emvSpec: EmvSpec = EmvSpec.GENERAL,
    val ffAsNull: Boolean = false,
    val isoMode: Int = 0,
    val isoLen: Int = 0,
    val bcdLen: Boolean = false,
    val showComment: Boolean = true,
)

/**
 * Backing-store abstraction for the EmvTLV tab parameters. Concrete
 * implementations persist to `t_paramitem` (production) or to memory
 * (tests).
 */
interface EmvTlvParams {
    fun load(): EmvTlvParamSet
    fun save(set: EmvTlvParamSet)
}

/**
 * Persists [EmvTlvParamSet] as 6 rows under `(page = 9, paramId)` in
 * `t_paramitem` via [PageParamDao].
 *
 * The default `paramId = 34` corresponds to the BMI profile in the real
 * PDA `t_sysparam` table. A future profile-selector will wire the
 * caller's currently-selected profile id; for now the EmvTLV page
 * pins to BMI.
 *
 * Missing rows fall back to the defaults declared on [EmvTlvParamSet].
 * Malformed integer values fall back to defaults too — the UI must
 * never crash because the EXE wrote something unexpected.
 */
class PageParamEmvTlvParams(
    private val dao: PageParamDao,
    private val paramId: Int = BMI_PARAM_ID,
) : EmvTlvParams {

    override fun load(): EmvTlvParamSet {
        val defaults = EmvTlvParamSet()
        return EmvTlvParamSet(
            emvSpec = readEmvSpec() ?: defaults.emvSpec,
            ffAsNull = readBool(PARAM_FF_AS_NULL) ?: defaults.ffAsNull,
            isoMode = readInt(PARAM_ISO_MODE) ?: defaults.isoMode,
            isoLen = readInt(PARAM_ISO_LEN) ?: defaults.isoLen,
            bcdLen = readBool(PARAM_BCD_LEN) ?: defaults.bcdLen,
            showComment = readBool(PARAM_SHOW_COMMENT) ?: defaults.showComment,
        )
    }

    override fun save(set: EmvTlvParamSet) {
        write(PARAM_EMV_SPEC, set.emvSpec.code.toString())
        write(PARAM_FF_AS_NULL, boolToInt(set.ffAsNull))
        write(PARAM_ISO_MODE, set.isoMode.toString())
        write(PARAM_ISO_LEN, set.isoLen.toString())
        write(PARAM_BCD_LEN, boolToInt(set.bcdLen))
        write(PARAM_SHOW_COMMENT, boolToInt(set.showComment))
    }

    /**
     * Read [PARAM_EMV_SPEC] and decode it. The legacy "not set"
     * sentinel `0` is promoted to [EmvSpec.GENERAL]. Unknown codes
     * fall through to null so the caller substitutes the default.
     */
    private fun readEmvSpec(): EmvSpec? {
        val raw = readInt(PARAM_EMV_SPEC) ?: return null
        if (raw == 0) return EmvSpec.GENERAL
        return runCatching { EmvSpec.fromCode(raw) }.getOrNull()
    }

    private fun readInt(name: String): Int? {
        val raw = dao.findValue(PAGE_ID, paramId, name) ?: return null
        return raw.toIntOrNull()
    }

    private fun readBool(name: String): Boolean? {
        val v = readInt(name) ?: return null
        return v != 0
    }

    private fun boolToInt(b: Boolean): String = if (b) "1" else "0"

    private fun write(name: String, value: String) {
        dao.upsert(PageParam(page = PAGE_ID, paramId = paramId, name = name, value = value))
    }

    companion object {
        /** `t_pages.id = 9` is "EmvTLV" in the real PDA database. */
        const val PAGE_ID: Int = 9

        /**
         * BMI profile id from `t_sysparam`. Hardcoded until a profile
         * selector is wired up across the app; flagged in EV3-Wire
         * for follow-up.
         */
        const val BMI_PARAM_ID: Int = 34

        const val PARAM_EMV_SPEC: String = "EmvSpec"
        const val PARAM_FF_AS_NULL: String = "FFAsNull"
        const val PARAM_ISO_MODE: String = "IsoMode"
        const val PARAM_ISO_LEN: String = "IsoLen"
        const val PARAM_BCD_LEN: String = "BcdLen"
        const val PARAM_SHOW_COMMENT: String = "ShowComment"
    }
}
