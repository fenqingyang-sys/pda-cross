package cross.pda.emvtlv.engine

import cross.pda.emvtlv.dict.InternalLookupDict

/**
 * A tag-specific interpreter that knows the structure of a particular tag's
 * value (e.g. 9F27 has multiple sub-fields).
 *
 * Direct handlers are the EmvTLV equivalent of the table at PDA's `0x416da0`
 * (39 entries). They run **first** in the dispatch chain — before the
 * generic bit-field and enum handlers — and may consult [InternalLookupDict]
 * for sub-field labels (CVM Code, Cryptogram Type, etc.) instead of
 * embedding magic strings.
 *
 * Implementations should produce a multi-line string ready for display.
 * Throwing is allowed for malformed input but [InterpreterRegistry] will
 * surface the exception's message via the caller's error path; consider
 * returning a "Length error: …" string instead for length issues so the UI
 * stays in "Inter result" mode.
 */
fun interface DirectHandler {
    fun interpret(value: ByteArray, lookups: InternalLookupDict): String
}

/**
 * Registration record for a [DirectHandler]: the (tag, spec) pair it
 * services. Tag is uppercase hex (e.g. "9F27"). Spec is the PDA spec id.
 */
data class DirectHandlerEntry(
    val tag: String,
    val spec: Int,
    val handler: DirectHandler,
)
