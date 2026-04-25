package cross.pda.app.ui.pages

import cross.pda.codec.Hex
import cross.pda.emvtlv.TlvNode
import cross.pda.emvtlv.TlvParser
import cross.pda.emvtlv.interpreter.AflInterpreter
import cross.pda.emvtlv.interpreter.BitFlag
import cross.pda.emvtlv.interpreter.CidInterpreter
import cross.pda.emvtlv.interpreter.IacInterpreter
import cross.pda.emvtlv.interpreter.IacKind
import cross.pda.emvtlv.interpreter.TsiInterpreter
import cross.pda.emvtlv.interpreter.TvrInterpreter
import cross.pda.storage.EmvTagDao

/**
 * Resolves a TLV tag to its human-readable name. Backed by the
 * `t_emvtlv` dictionary at runtime; tests inject [fromMap] for
 * isolation.
 */
class TagLookup private constructor(
    private val resolver: (String) -> String?,
) {
    fun lookup(tag: String): String? = resolver(tag.uppercase())

    companion object {
        /**
         * Build a [TagLookup] backed by [dao]. The first row found by
         * [EmvTagDao.findByTag] wins; spec filtering is intentionally
         * out of MVP scope.
         */
        fun fromDao(dao: EmvTagDao): TagLookup = TagLookup { tag ->
            dao.findByTag(tag).firstOrNull()?.comment
        }

        /** In-memory lookup used by tests. */
        fun fromMap(map: Map<String, String>): TagLookup {
            val normalised = map.mapKeys { it.key.uppercase() }
            return TagLookup { tag -> normalised[tag] }
        }
    }
}

/**
 * Pure-logic state for the EmvTLV analyser tab.
 *
 * The page itself is a thin Compose shell; all parsing, search and
 * interpretation lives here so it can be unit-tested without a
 * Composable harness.
 *
 * Mutable fields are simple `var`s (the UI reads them inside
 * `remember(state)`); the contract with tests is "call a method, then
 * read the field". Each method documents its post-conditions.
 *
 * MVP scope (per reports/13 §2-7):
 * - ISO/BER-TLV parsing with FF-as-padding (default).
 * - Graph + Text output forms.
 * - Search by tag (first occurrence only).
 * - Interpret for TVR (95), TSI (9B), CID (9F27), IAC (9F0D/9F0E/9F0F),
 *   and AFL (94).
 * - Tag-name lookup via [TagLookup].
 *
 * NOT in MVP: non-ISO/DIY parsing, ASN.1, ICC log, spec filter,
 * Set Log Info dialog. The DIY editor lives in a sibling `dialogs/`
 * file owned by another agent — no surface area here.
 */
class EmvTlvPageState(
    private val tagLookup: TagLookup,
    private val ffAsNull: Boolean = true,
) {

    var inputHex: String = ""
        private set

    var parsedTree: List<TlvNode>? = null
        private set

    var textOutput: String = ""
        private set

    var searchQuery: String = ""
        private set

    /**
     * Path through [parsedTree] to the highlighted node, expressed as
     * a sequence of child indices. `null` when no node is highlighted.
     * Example: `[0, 1, 1]` means `parsedTree[0].children[1].children[1]`.
     */
    var highlightedTagPath: List<Int>? = null
        private set

    var interpreterResult: String? = null
        private set

    var errorMessage: String? = null
        private set

    // ------------------------------------------------------------------
    // Inputs
    // ------------------------------------------------------------------

    fun setInputHex(hex: String) {
        inputHex = hex
    }

    fun setSearchQuery(query: String) {
        searchQuery = query
    }

    /**
     * Resolve [tag] to its dictionary name. Public so the Composable
     * graph view can label rows without re-implementing the lookup.
     */
    fun lookupTagName(tag: String): String? = tagLookup.lookup(tag)

    // ------------------------------------------------------------------
    // analyse()
    // ------------------------------------------------------------------

    /**
     * Parse [inputHex] as a sequence of top-level TLV entries. On
     * success, populates [parsedTree] and [textOutput] and clears
     * [errorMessage]. On failure, [parsedTree] and [textOutput] are
     * cleared and [errorMessage] carries a short, user-facing message.
     */
    fun analyse() {
        // Reset outputs for both success and failure paths so callers
        // never see a stale tree alongside an error message.
        parsedTree = null
        textOutput = ""
        interpreterResult = null
        highlightedTagPath = null

        val bytes = try {
            Hex.decode(inputHex)
        } catch (e: IllegalArgumentException) {
            errorMessage = "hex: ${e.message ?: "invalid input"}"
            return
        }

        val tree = try {
            TlvParser.parse(bytes, ffAsNull = ffAsNull)
        } catch (e: RuntimeException) {
            errorMessage = e.message ?: e.javaClass.simpleName
            return
        }

        parsedTree = tree
        textOutput = renderText(tree)
        errorMessage = null
    }

    // ------------------------------------------------------------------
    // search() / findFirst()
    // ------------------------------------------------------------------

    /**
     * Find the first node with [tag] (case-insensitive) anywhere in the
     * parsed tree, depth-first. Returns true when a match is found and
     * sets [highlightedTagPath]; returns false otherwise and clears the
     * highlight.
     */
    fun search(tag: String): Boolean {
        searchQuery = tag
        val tree = parsedTree
        if (tree == null) {
            highlightedTagPath = null
            return false
        }
        val needle = tag.uppercase()
        val path = findPath(tree, needle, mutableListOf())
        highlightedTagPath = path
        return path != null
    }

    /**
     * Synonym for [search] — kept as a separate method to match the
     * "FF" (Find First) button in the original PDA dialog. The MVP
     * does not yet distinguish between multiple TLV streams; it
     * locates the first occurrence in the flat tree, which matches
     * the documented behaviour for both buttons (reports/13 §3, §4).
     */
    fun findFirst(tag: String): Boolean = search(tag)

    private fun findPath(
        nodes: List<TlvNode>,
        needle: String,
        prefix: MutableList<Int>,
    ): List<Int>? {
        for ((index, node) in nodes.withIndex()) {
            prefix.add(index)
            if (node.tag.equals(needle, ignoreCase = true)) {
                return prefix.toList()
            }
            if (node.children.isNotEmpty()) {
                val nested = findPath(node.children, needle, prefix)
                if (nested != null) return nested
            }
            prefix.removeAt(prefix.size - 1)
        }
        return null
    }

    // ------------------------------------------------------------------
    // interpret()
    // ------------------------------------------------------------------

    /**
     * Run the interpreter that matches [tag] against the FIRST node in
     * the tree carrying that tag. Returns true on success and stores a
     * human-readable summary in [interpreterResult]. Returns false (and
     * sets [errorMessage] for tags we know about but cannot decode)
     * when the interpretation fails.
     *
     * Supported tags: 95, 9B, 9F27, 9F0D, 9F0E, 9F0F, 94.
     */
    fun interpret(tag: String): Boolean {
        val tree = parsedTree
        interpreterResult = null
        if (tree == null) {
            // Don't write errorMessage here — callers haven't analysed yet.
            return false
        }
        val needle = tag.uppercase()
        val node = findNode(tree, needle)
        if (node == null) {
            // Silent miss: the tag isn't in the parsed input. The UI
            // already shows the parsed tree; no need to scream.
            return false
        }
        return try {
            val rendered = when (needle) {
                "95" -> renderActionCode("TVR", TvrInterpreter.decode(node.value).flags)
                "9B" -> renderActionCode("TSI", TsiInterpreter.decode(node.value).flags)
                "9F27" -> renderCid(CidInterpreter.decode(node.value))
                "9F0D" -> renderActionCode(
                    "IAC-Default",
                    IacInterpreter.decode(node.value, IacKind.DEFAULT).flags,
                )
                "9F0E" -> renderActionCode(
                    "IAC-Denial",
                    IacInterpreter.decode(node.value, IacKind.DENIAL).flags,
                )
                "9F0F" -> renderActionCode(
                    "IAC-Online",
                    IacInterpreter.decode(node.value, IacKind.ONLINE).flags,
                )
                "94" -> renderAfl(AflInterpreter.decode(node.value))
                else -> {
                    errorMessage = "No interpreter registered for tag $needle"
                    return false
                }
            }
            interpreterResult = rendered
            errorMessage = null
            true
        } catch (e: RuntimeException) {
            errorMessage = e.message ?: e.javaClass.simpleName
            interpreterResult = null
            false
        }
    }

    private fun findNode(nodes: List<TlvNode>, needle: String): TlvNode? {
        for (node in nodes) {
            if (node.tag.equals(needle, ignoreCase = true)) return node
            if (node.children.isNotEmpty()) {
                val nested = findNode(node.children, needle)
                if (nested != null) return nested
            }
        }
        return null
    }

    // ------------------------------------------------------------------
    // clear()
    // ------------------------------------------------------------------

    /** Reset every public field to its initial value. */
    fun clear() {
        inputHex = ""
        parsedTree = null
        textOutput = ""
        searchQuery = ""
        highlightedTagPath = null
        interpreterResult = null
        errorMessage = null
    }

    // ------------------------------------------------------------------
    // Rendering helpers — Text mode
    // ------------------------------------------------------------------

    private fun renderText(tree: List<TlvNode>): String {
        if (tree.isEmpty()) return ""
        val sb = StringBuilder()
        appendText(sb, tree, depth = 0)
        return sb.toString().trimEnd('\n')
    }

    private fun appendText(sb: StringBuilder, nodes: List<TlvNode>, depth: Int) {
        val indent = "  ".repeat(depth)
        for (node in nodes) {
            val name = tagLookup.lookup(node.tag) ?: "(unknown)"
            sb.append(indent)
                .append("Tag = ").append(node.tag)
                .append(" | Name = ").append(name)
                .append(" | Length = ").append(node.value.size)
                .append(" | Value = ").append(Hex.encode(node.value, uppercase = true))
                .append('\n')
            if (node.children.isNotEmpty()) {
                appendText(sb, node.children, depth + 1)
            }
        }
    }

    // ------------------------------------------------------------------
    // Rendering helpers — interpreter results
    // ------------------------------------------------------------------

    private fun renderActionCode(label: String, flags: List<BitFlag>): String {
        val sb = StringBuilder()
        sb.append(label).append('\n')
        if (flags.none { it.set }) {
            sb.append("  (no defined bits set)")
            return sb.toString()
        }
        for (flag in flags) {
            if (!flag.set) continue
            sb.append("  byte ").append(flag.byteIndex)
                .append(" bit ").append(flag.bitNumber)
                .append(": ").append(flag.name)
                .append('\n')
        }
        return sb.toString().trimEnd('\n')
    }

    private fun renderCid(cid: cross.pda.emvtlv.interpreter.Cid): String = buildString {
        append("CID\n")
        append("  Cryptogram type: ").append(cid.cryptogramType.name).append('\n')
        append("  Payment system bit: ").append(cid.paymentSystemBit).append('\n')
        append("  Advice required: ").append(cid.adviceRequired).append('\n')
        append("  Reason code: ").append(cid.reasonCode)
            .append(" (").append(cid.reasonDescription).append(")")
    }

    private fun renderAfl(afl: cross.pda.emvtlv.interpreter.Afl): String = buildString {
        append("AFL\n")
        for ((i, entry) in afl.entries.withIndex()) {
            append("  Entry ").append(i + 1)
                .append(": SFI=").append(entry.sfi)
                .append(", records ").append(entry.firstRecord)
                .append("..").append(entry.lastRecord)
                .append(", offlineAuth=").append(entry.offlineAuthRecords)
            if (i < afl.entries.size - 1) append('\n')
        }
    }
}
