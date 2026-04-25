package cross.pda.emvtlv.handler

import cross.pda.emvtlv.dict.InternalLookupDict
import cross.pda.emvtlv.engine.DirectHandler

/**
 * Direct handler for tag 8A (Authorisation Response Code), spec=1.
 *
 * Mirrors PDA's `0x41ab30`: the value is exactly two ASCII bytes; we render
 * them verbatim and append the description from the bundled `arc_8a_dict.tsv`
 * when the code matches one of the offline-only entries (Y1/Y3/Z1/Z3).
 * Other ARCs (issuer-supplied) have no built-in label and render as the
 * raw 2-char code only.
 */
object ArcDirectHandler : DirectHandler {

    private const val EXPECTED_LENGTH = 2

    override fun interpret(value: ByteArray, lookups: InternalLookupDict): String {
        if (value.size != EXPECTED_LENGTH) {
            return "Length error: ARC expects 2 bytes, got ${value.size}"
        }
        val code = String(value, Charsets.US_ASCII)
        val label = lookups.arc(code)
        return if (label != null) {
            "Inter = \"$code\" ($label)"
        } else {
            "Inter = \"$code\""
        }
    }
}
