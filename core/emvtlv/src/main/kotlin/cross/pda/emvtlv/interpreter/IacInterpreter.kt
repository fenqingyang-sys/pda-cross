package cross.pda.emvtlv.interpreter

/**
 * Which Issuer Action Code is being decoded. Only affects the UI label; the
 * bit layout is identical across all three and matches TVR.
 */
enum class IacKind { DENIAL, ONLINE, DEFAULT }

/**
 * Decoded Issuer Action Code. Tag mapping:
 * - [IacKind.DENIAL]  -> 9F0E
 * - [IacKind.ONLINE]  -> 9F0F
 * - [IacKind.DEFAULT] -> 9F0D
 */
data class Iac(
    val kind: IacKind,
    val raw: ByteArray,
    val flags: List<BitFlag>,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Iac) return false
        if (kind != other.kind) return false
        if (!raw.contentEquals(other.raw)) return false
        if (flags != other.flags) return false
        return true
    }

    override fun hashCode(): Int {
        var result = kind.hashCode()
        result = 31 * result + raw.contentHashCode()
        result = 31 * result + flags.hashCode()
        return result
    }
}

object IacInterpreter {
    fun decode(value: ByteArray, kind: IacKind): Iac {
        val bits = ActionCodeInterpreter.decode(value)
        return Iac(kind = kind, raw = bits.raw, flags = bits.flags)
    }
}
