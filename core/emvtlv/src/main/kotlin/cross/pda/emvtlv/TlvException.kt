package cross.pda.emvtlv

/**
 * All structural errors raised by [TlvParser]. Callers that want a single catch
 * can `catch (e: TlvException)`; subclasses expose the byte offset and a short
 * reason so a UI layer can highlight the broken segment.
 */
sealed class TlvException(message: String) : RuntimeException(message) {

    /** A tag read failed — either ran out of bytes or exceeded the continuation cap. */
    class MalformedTag(val offset: Int, val reason: String) :
        TlvException("Malformed tag at byte $offset: $reason")

    /** A length field was structurally invalid (e.g. first byte >= 0x85). */
    class MalformedLength(val offset: Int, val reason: String) :
        TlvException("Malformed length at byte $offset: $reason")

    /** Declared value length overruns the buffer. */
    class Truncated(val expected: Int, val actual: Int, val offset: Int) :
        TlvException("Truncated TLV at byte $offset: need $expected bytes, have $actual")

    /** BER indefinite length form (0x80) is not supported. */
    class IndefiniteLength(val offset: Int) :
        TlvException("Indefinite length (0x80) not supported at byte $offset")
}
