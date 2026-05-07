package cross.pda.app.ui.pages

import cross.pda.codec.Hex
import cross.pda.emvtlv.TlvNode
import cross.pda.emvtlv.TlvParser
import cross.pda.emvtlv.engine.InterpreterRegistry
import cross.pda.storage.EmvSpec
import cross.pda.storage.EmvTag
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
 * In-memory [EmvTlvParams] used as a default when callers do not pass
 * a backing store (e.g. legacy tests). Holds a single [EmvTlvParamSet]
 * and never throws on save.
 */
internal class InMemoryEmvTlvParams(
    initial: EmvTlvParamSet = EmvTlvParamSet(),
) : EmvTlvParams {
    private var current: EmvTlvParamSet = initial
    override fun load(): EmvTlvParamSet = current
    override fun save(set: EmvTlvParamSet) {
        current = set
    }
}

/**
 * Read-only view of the EMV tag dictionary. Backed by [EmvTagDao] in
 * production; tests can substitute an in-memory list or a custom
 * counter via [EmvDictionary] override. Decouples
 * [EmvTlvPageState.searchDictionary] from the SQLite layer.
 *
 * Open class with overridable methods so tests can intercept calls
 * (the F23 Load test asserts on listAll being invoked).
 */
open class EmvDictionary protected constructor(
    private val all: () -> List<EmvTag>,
    private val byTag: (String) -> List<EmvTag>,
    private val byName: (String) -> List<EmvTag>,
) {
    open fun listAll(): List<EmvTag> = all()
    open fun findByTag(tag: String): List<EmvTag> = byTag(tag)
    open fun searchByName(keyword: String): List<EmvTag> = byName(keyword)

    companion object {
        fun fromDao(dao: EmvTagDao): EmvDictionary = EmvDictionary(
            all = { dao.listAll() },
            byTag = { dao.findByTag(it) },
            byName = { dao.searchByName(it) },
        )

        fun fromList(rows: List<EmvTag>): EmvDictionary = EmvDictionary(
            all = { rows },
            byTag = { needle ->
                rows.filter { it.tag.equals(needle, ignoreCase = true) }
            },
            byName = { needle ->
                if (needle.isEmpty()) rows
                else rows.filter { it.comment.contains(needle, ignoreCase = true) }
            },
        )

        /**
         * Build a dictionary directly from three lambdas. Intended for
         * tests that need to count or intercept calls; production code
         * should prefer [fromDao] or [fromList].
         */
        fun fromLambdas(
            listAll: () -> List<EmvTag>,
            findByTag: (String) -> List<EmvTag>,
            searchByName: (String) -> List<EmvTag>,
        ): EmvDictionary = EmvDictionary(listAll, findByTag, searchByName)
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
 * - ISO/BER-TLV parsing with FF-as-padding (gated by [ffAsNull]).
 * - Graph + Text output forms.
 * - Search by tag (first occurrence only).
 * - Interpret via [InterpreterRegistry] (data-driven; backed by JSON
 *   dumps from the real PDA reverse-engineering). Tags currently
 *   covered out of the box: TVR (95), TSI (9B), CID (9F27), IAC
 *   (9F0D/9F0E/9F0F), AFL (94), plus every other (tag, spec) entry
 *   present in the bundled bit-field, enum and direct dictionaries.
 *
 * EV3-Wire: 6 user-facing parameters now persist via [EmvTlvParams]
 * (mapped to `t_paramitem.page = 9` in production). Setters write
 * through immediately so the next `load()` picks up the change; no
 * debouncing because the controls are toggles/dropdowns, not free
 * text.
 *
 * NOT in MVP: non-ISO/DIY parsing, ASN.1, ICC log, Set Log Info dialog.
 * The DIY editor lives in a sibling `dialogs/` file owned by another
 * agent — no surface area here.
 */
class EmvTlvPageState(
    private val tagLookup: TagLookup,
    private val params: EmvTlvParams = InMemoryEmvTlvParams(),
    private val registry: InterpreterRegistry = InterpreterRegistry.bundled(),
    private val dictionary: EmvDictionary = EmvDictionary.fromList(emptyList()),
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
     * Last snapshot returned by [reload]. Empty until [reload] runs at
     * least once; the F22 search path reads through [searchDictionary]
     * directly instead of caching the snapshot.
     */
    var dictionarySnapshot: List<EmvTag> = emptyList()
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

    // ---- Page-9 parameters (EV3-Wire) ----------------------------------

    /** Currently selected interpretation spec. Default: [EmvSpec.GENERAL]. */
    var currentSpec: EmvSpec = EmvSpec.GENERAL
        private set

    /** Pass-through to [TlvParser.parse]. */
    var ffAsNull: Boolean = false
        private set

    /** ISO mode placeholder. Future feature; non-zero values are TODO. */
    var isoMode: Int = 0
        private set

    /** Length-mode placeholder. Future feature; non-zero values are TODO. */
    var isoLen: Int = 0
        private set

    /** BCD-length placeholder. Future feature. */
    var bcdLen: Boolean = false
        private set

    /** Whether the Graph view shows the dictionary comment per tag. */
    var showComment: Boolean = true
        private set

    init {
        val loaded = params.load()
        currentSpec = loaded.emvSpec
        ffAsNull = loaded.ffAsNull
        isoMode = loaded.isoMode
        isoLen = loaded.isoLen
        bcdLen = loaded.bcdLen
        showComment = loaded.showComment
    }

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
    // Dictionary search (F22)
    // ------------------------------------------------------------------

    /**
     * Search the EMV tag dictionary using the current [searchQuery].
     *
     *  - empty query → returns the full dictionary in DAO order
     *  - hex-shaped query → exact `findByTag` lookup (matches the V11
     *    "type a tag, get its row" workflow)
     *  - anything else → case-insensitive substring search on the
     *    `comment` column via [EmvTagDao.searchByName]
     *
     * The "hex-shaped" heuristic is `length > 0 && length is even &&
     * all chars are hex` so legitimate name fragments like `9F` or
     * `42abc` (mixed) still fall through to the name path. The DAO
     * layer is responsible for case-insensitive matching.
     */
    fun searchDictionary(): List<EmvTag> {
        val query = searchQuery
        if (query.isEmpty()) return dictionary.listAll()
        return if (looksLikeTag(query)) {
            dictionary.findByTag(query.uppercase())
        } else {
            dictionary.searchByName(query)
        }
    }

    private fun looksLikeTag(s: String): Boolean {
        if (s.isEmpty() || s.length % 2 != 0) return false
        return s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }

    // ------------------------------------------------------------------
    // Dictionary refresh (F23)
    // ------------------------------------------------------------------

    /**
     * Re-read the entire dictionary from the backing source and update
     * [dictionarySnapshot]. Resets [searchQuery] to empty so the UI
     * starts from a clean state — the V11 Load button is a "reset and
     * pull fresh data" action, not "filter again".
     *
     * The F25 DIY-tags dialog and any external `.dmp` import become
     * visible after this call without restarting the app.
     */
    fun reload() {
        searchQuery = ""
        dictionarySnapshot = dictionary.listAll()
    }

    // ------------------------------------------------------------------
    // Parameter setters — persist immediately
    // ------------------------------------------------------------------

    fun setSpec(spec: EmvSpec) {
        currentSpec = spec
        persist()
    }

    fun setFfAsNull(value: Boolean) {
        ffAsNull = value
        persist()
    }

    fun setIsoMode(value: Int) {
        isoMode = value
        persist()
    }

    fun setIsoLen(value: Int) {
        isoLen = value
        persist()
    }

    fun setBcdLen(value: Boolean) {
        bcdLen = value
        persist()
    }

    fun setShowComment(value: Boolean) {
        showComment = value
        persist()
    }

    private fun persist() {
        params.save(
            EmvTlvParamSet(
                emvSpec = currentSpec,
                ffAsNull = ffAsNull,
                isoMode = isoMode,
                isoLen = isoLen,
                bcdLen = bcdLen,
                showComment = showComment,
            )
        )
    }

    // ------------------------------------------------------------------
    // analyse()
    // ------------------------------------------------------------------

    /**
     * Parse [inputHex] as a sequence of top-level TLV entries. On
     * success, populates [parsedTree] and [textOutput] and clears
     * [errorMessage]. On failure, [parsedTree] and [textOutput] are
     * cleared and [errorMessage] carries a short, user-facing message.
     *
     * Honours [ffAsNull] verbatim — the parameter checkbox flips this
     * directly; no automatic FF-handling.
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
     * Run the registered interpreter for [tag] against the FIRST node
     * in the tree carrying that tag. Returns true on success and stores
     * a human-readable summary in [interpreterResult]. Returns false
     * (and sets [errorMessage] for tags we know about but cannot
     * decode) when the interpretation fails or when no interpreter is
     * registered for that tag.
     *
     * Dispatch is delegated to [InterpreterRegistry] which mirrors the
     * 4-step PDA dispatch: direct -> bit-field -> enum -> direct(spec
     * fallback). The selected [currentSpec] drives which (tag, spec)
     * pair the registry tries first.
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
            val rendered = registry.interpret(needle, currentSpec.code, node.value)
            if (rendered == null) {
                errorMessage = "no interpreter for tag $needle at spec ${currentSpec.name}"
                false
            } else {
                interpreterResult = rendered
                errorMessage = null
                true
            }
        } catch (e: RuntimeException) {
            errorMessage = e.message ?: e.javaClass.simpleName
            interpreterResult = null
            false
        }
    }

    /**
     * Pure-function variant of [interpret]: returns the interpreter
     * output (or `null` when none registered / no value) without
     * mutating any field. Drives per-row expand-on-demand in the UI:
     * each TlvNodeItem can call this when the user clicks its header
     * so the bit-field/enum text is computed for *that* tag only,
     * instead of pre-loading the first node's interpretation and
     * leaving the rest of a multi-TLV stream undecoded.
     */
    fun interpretFor(tag: String): String? {
        val tree = parsedTree ?: return null
        val needle = tag.uppercase()
        val node = findNode(tree, needle) ?: return null
        return try {
            registry.interpret(needle, currentSpec.code, node.value)
        } catch (_: RuntimeException) {
            null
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

    /**
     * Reset transient analyser state. Persisted parameters
     * (spec, ffAsNull, …) are intentionally preserved — Clear is the
     * UI's "fresh hex input" button, not a "reset preferences" button.
     */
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
}
