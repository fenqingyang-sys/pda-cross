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
open class GenerateException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

/**
 * Specialisation thrown by ECHO when the source bit is absent from the
 * request. PDA.exe tolerates this case by dropping the row and continuing
 * with the rest of the dataset, so [BitDataGenerator.generate] catches
 * this subclass specifically and skips the field. Other generator
 * failures (malformed FIXED hex, missing PAN delimiter, etc.) keep
 * surfacing through the base [GenerateException] and abort the response,
 * because they almost always indicate a misconfigured rule rather than
 * normal data drift.
 */
class MissingEchoSourceException(val sourceBit: Int, val targetBit: Int) :
    GenerateException("Echo requested for missing bit $sourceBit (target bit $targetBit)")
