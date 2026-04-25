package cross.pda.emvtlv.interpreter

/**
 * Decoded TVR (Terminal Verification Results, tag 95).
 *
 * A thin wrapper over [ActionCodeBits] to give the type a domain name. The
 * bit layout is identical to the IACs — both delegate to
 * [ActionCodeInterpreter].
 */
data class Tvr(val raw: ByteArray, val flags: List<BitFlag>) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Tvr) return false
        if (!raw.contentEquals(other.raw)) return false
        if (flags != other.flags) return false
        return true
    }

    override fun hashCode(): Int {
        var result = raw.contentHashCode()
        result = 31 * result + flags.hashCode()
        return result
    }
}

object TvrInterpreter {
    fun decode(value: ByteArray): Tvr {
        val bits = ActionCodeInterpreter.decode(value)
        return Tvr(raw = bits.raw, flags = bits.flags)
    }
}
