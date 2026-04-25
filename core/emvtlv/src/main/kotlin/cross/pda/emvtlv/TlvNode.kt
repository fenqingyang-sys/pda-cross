package cross.pda.emvtlv

/**
 * A single TLV entry.
 *
 * - [tag] is the uppercase hex string of the raw tag bytes ("4F", "5F24",
 *   "9F33", "DF8301"). The string preserves all tag bytes, so callers can
 *   reproduce the original encoding.
 * - [tagClass] indicates whether the value is opaque bytes (PRIMITIVE) or
 *   a nested TLV template (CONSTRUCTED).
 * - [value] is the raw value bytes. For CONSTRUCTED nodes this is the full
 *   template body, byte-for-byte identical to the original input slice, so
 *   downstream code can hash, MAC, or re-emit the template without having to
 *   re-serialise the children.
 * - [children] holds the parsed inner TLV for CONSTRUCTED nodes and is empty
 *   for PRIMITIVE nodes.
 *
 * Kotlin data classes synthesise `equals`/`hashCode` that use `ByteArray`
 * reference equality. Both are overridden here so tests and callers can
 * compare nodes structurally with `==` / `shouldBe`.
 */
data class TlvNode(
    val tag: String,
    val tagClass: TlvClass,
    val value: ByteArray,
    val children: List<TlvNode>,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TlvNode) return false
        if (tag != other.tag) return false
        if (tagClass != other.tagClass) return false
        if (!value.contentEquals(other.value)) return false
        if (children != other.children) return false
        return true
    }

    override fun hashCode(): Int {
        var result = tag.hashCode()
        result = 31 * result + tagClass.hashCode()
        result = 31 * result + value.contentHashCode()
        result = 31 * result + children.hashCode()
        return result
    }
}
