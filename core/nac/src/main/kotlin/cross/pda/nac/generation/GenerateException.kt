package cross.pda.nac.generation

/**
 * Thrown by [BitDataGenerator] when a `t_bitdata` row cannot be turned
 * into a response bit value — for example an ECHO rule whose bit is
 * missing from the request, malformed FIXED hex, or an unrecognised
 * [BitDataType] code.
 *
 * The wording intentionally mirrors the log strings recovered from the
 * Windows PDA V10 reference tool (reports/12 §5.1): "Generate Bit %d
 * data failed." — so UI banners stay consistent across the two
 * implementations.
 */
class GenerateException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)
