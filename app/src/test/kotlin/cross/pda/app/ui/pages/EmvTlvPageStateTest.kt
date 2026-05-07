package cross.pda.app.ui.pages

import cross.pda.storage.Database
import cross.pda.storage.EmvSpec
import cross.pda.storage.EmvTagDao
import cross.pda.storage.EmvTagSeed
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldContainIgnoringCase

/**
 * Pure-logic tests for [EmvTlvPageState] — the state holder behind the
 * EmvTLV analyser tab.
 *
 * Each test seeds a fresh in-memory [Database] with the bundled tag
 * dictionary so dictionary lookups exercise the same path the UI takes
 * at runtime.
 */
class EmvTlvPageStateTest : StringSpec({

    // A small constructed FCI fragment that contains the canonical tags
    // we test against:
    //   6F 1A  = FCI Template (constructed, 26 bytes inside)
    //     84 07 A0000000031010    = DF Name (9 bytes total)
    //     A5 0F  = FCI Proprietary Template (constructed, 15 bytes inside)
    //       50 04 56495341          = Application Label "VISA" (6 bytes)
    //       9F38 06 9F02069F1A02    = PDOL (primitive, 9 bytes total)
    val FCI_HEX =
        "6F1A" +
            "8407A0000000031010" +
            "A50F" +
            "5004" + "56495341" +
            "9F3806" + "9F02069F1A02"

    /**
     * Build a fresh state holder for each test. We seed the dictionary
     * so name lookups exercise the production path, and pin
     * `ffAsNull = true` via an in-memory params store to preserve the
     * behaviour the original test suite was written against
     * (the production default is `false`, matching the EXE's
     * `t_paramitem` default of 0).
     */
    fun newState(
        params: EmvTlvParams = InMemoryEmvTlvParams(EmvTlvParamSet(ffAsNull = true)),
    ): EmvTlvPageState {
        val db = Database.inMemory()
        val dao = EmvTagDao(db)
        EmvTagSeed.seedIfEmpty(dao)
        return EmvTlvPageState(tagLookup = TagLookup.fromDao(dao), params = params)
    }

    // ---------------------------------------------------------------
    // analyse()
    // ---------------------------------------------------------------

    "analyse populates parsedTree with the top-level TLV nodes" {
        val state = newState()
        state.setInputHex(FCI_HEX)
        state.analyse()

        state.parsedTree shouldNotBe null
        val tree = state.parsedTree!!
        tree.size shouldBe 1
        tree[0].tag shouldBe "6F"
        tree[0].children.size shouldBe 2
    }

    "analyse populates textOutput with one line per tag including Name" {
        val state = newState()
        state.setInputHex(FCI_HEX)
        state.analyse()

        val text = state.textOutput
        // Every TLV line should follow the documented format.
        text shouldContain "Tag = 6F"
        text shouldContain "Length = "
        text shouldContain "Value = "
        // Name lookup must reach the dictionary.
        text shouldContain "Name = "
        text shouldContainIgnoringCase "FCI"
    }

    "analyse tolerates leading/trailing whitespace and FF padding by default" {
        val state = newState()
        // Trailing FF is padding when ffAsNull (the default) is true.
        state.setInputHex("  6F\n0484\n02A0\n00FFFF  ")
        state.analyse()

        state.parsedTree shouldNotBe null
        state.parsedTree!!.size shouldBe 1
        state.parsedTree!![0].tag shouldBe "6F"
        state.errorMessage shouldBe null
    }

    "analyse on malformed hex sets errorMessage and clears parsedTree" {
        val state = newState()
        state.setInputHex("ZZ")
        state.analyse()

        state.parsedTree shouldBe null
        state.textOutput shouldBe ""
        state.errorMessage shouldNotBe null
    }

    "analyse on a structurally truncated TLV reports a TLV error" {
        val state = newState()
        // Tag 6F declares length 10 but only one value byte is present.
        state.setInputHex("6F0AAA")
        state.analyse()

        state.parsedTree shouldBe null
        state.errorMessage shouldNotBe null
    }

    "analyse on empty input produces an empty tree and no error" {
        val state = newState()
        state.setInputHex("")
        state.analyse()

        state.parsedTree shouldNotBe null
        state.parsedTree!! shouldBe emptyList()
        state.textOutput shouldBe ""
        state.errorMessage shouldBe null
    }

    // ---------------------------------------------------------------
    // search() — locate first occurrence in tree, return path
    // ---------------------------------------------------------------

    "search locates a top-level tag and sets its path" {
        val state = newState()
        state.setInputHex(FCI_HEX)
        state.analyse()
        state.search("6F") shouldBe true
        state.highlightedTagPath shouldBe listOf(0)
    }

    "search locates a nested tag and sets its full path" {
        val state = newState()
        state.setInputHex(FCI_HEX)
        state.analyse()
        // 9F38 (PDOL) is the second child of A5, which is the second child of 6F.
        state.search("9F38") shouldBe true
        state.highlightedTagPath shouldBe listOf(0, 1, 1)
    }

    "search is case-insensitive and tolerates lowercase input" {
        val state = newState()
        state.setInputHex(FCI_HEX)
        state.analyse()
        state.search("9f38") shouldBe true
        state.highlightedTagPath shouldBe listOf(0, 1, 1)
    }

    "search for an absent tag returns false and clears the highlight" {
        val state = newState()
        state.setInputHex(FCI_HEX)
        state.analyse()
        state.search("9F38") shouldBe true
        state.search("DEADBEEF") shouldBe false
        state.highlightedTagPath shouldBe null
    }

    "search before analyse returns false" {
        val state = newState()
        state.search("6F") shouldBe false
        state.highlightedTagPath shouldBe null
    }

    // ---------------------------------------------------------------
    // findFirst() — concatenated streams; finds the FIRST occurrence
    // ---------------------------------------------------------------

    "findFirst locates the first occurrence in a multi-stream input" {
        val state = newState()
        // Two concatenated TLV streams; both contain 9F02 but only the
        // first should be returned.
        val first = "9F0206" + "000000010000"
        val second = "9F0206" + "000000020000"
        state.setInputHex(first + second)
        state.analyse()

        state.findFirst("9F02") shouldBe true
        val path = state.highlightedTagPath!!
        path shouldBe listOf(0)
        // The matched node's value should be the FIRST stream's value.
        val node = state.parsedTree!![0]
        node.tag shouldBe "9F02"
        node.value[5].toInt() and 0xFF shouldBe 0x00 // first stream amount=1 (low nibble), not 2
    }

    // ---------------------------------------------------------------
    // interpret() — TVR / TSI / CID / IAC / AFL
    // ---------------------------------------------------------------

    "interpret on tag 95 (TVR) goes through bit-field registry path" {
        val state = newState()
        // TVR=8000048000 (5 bytes): bit 8 of byte 1 set, bit 3 of byte 4 set.
        // The data-driven bit-field handler renders "Byte X Bit Y: <label>"
        // lines per set bit (no leading "TVR" header — that label lived in
        // the old hand-rolled renderer and is not in the JSON dump).
        state.setInputHex("9505" + "8000048000")
        state.analyse()
        state.interpret("95") shouldBe true

        val out = state.interpreterResult!!
        out shouldContain "Byte 1 Bit 8"
        out shouldContainIgnoringCase "Offline data authentication"
    }

    "interpret on tag 9B (TSI) goes through bit-field registry path" {
        val state = newState()
        // 0xE0 = bits 8/7/6 of byte 1 set.
        state.setInputHex("9B02" + "E000")
        state.analyse()
        state.interpret("9B") shouldBe true

        val out = state.interpreterResult!!
        out shouldContain "Byte 1 Bit 8"
        out shouldContainIgnoringCase "Offline data authentication was performed"
    }

    "interpret on tag 9F27 (CID) reports cryptogram type" {
        val state = newState()
        // CID = 0x40 -> bits 8-7 = 01 -> TC
        state.setInputHex("9F2701" + "40")
        state.analyse()
        state.interpret("9F27") shouldBe true

        val out = state.interpreterResult!!
        out shouldContainIgnoringCase "CID"
        out shouldContainIgnoringCase "TC"
    }

    "interpret on tag 9F0E (IAC-Denial) renders bit-field rows" {
        val state = newState()
        // 0x10 in byte 4 = bit 5 = "Transaction selected randomly for online"
        state.setInputHex("9F0E05" + "0000001000")
        state.analyse()
        state.interpret("9F0E") shouldBe true

        val out = state.interpreterResult!!
        out shouldContain "Byte 4 Bit 5"
    }

    "interpret on tag 9F0D (IAC-Default) handles all-zero values" {
        val state = newState()
        state.setInputHex("9F0D05" + "0000000000")
        state.analyse()
        state.interpret("9F0D") shouldBe true
        // No bits set -> bit-field handler reports the no-bits sentinel.
        state.interpreterResult!! shouldContainIgnoringCase "no defined bits set"
    }

    "interpret on tag 9F0F (IAC-Online) handles set bits" {
        val state = newState()
        // 0x80 in byte 1 = bit 8 = "Offline data authentication was not performed"
        state.setInputHex("9F0F05" + "8000000000")
        state.analyse()
        state.interpret("9F0F") shouldBe true
        state.interpreterResult!! shouldContain "Byte 1 Bit 8"
    }

    "interpret on tag 94 (AFL) reports decoded entries" {
        val state = newState()
        // AFL 4 bytes: SFI=1 (0x08), records 1..1, offlineAuth=0
        state.setInputHex("9404" + "08010100")
        state.analyse()
        state.interpret("94") shouldBe true

        val out = state.interpreterResult!!
        out shouldContainIgnoringCase "AFL"
        out shouldContain "SFI"
    }

    "interpret on tag 9C (Transaction Type) goes through enum registry path" {
        val state = newState()
        // 9C value 0x00 = "Goods/Service" per the bundled enum dict.
        state.setInputHex("9C01" + "00")
        state.analyse()
        state.interpret("9C") shouldBe true

        val out = state.interpreterResult!!
        out shouldContain "0x00"
        out shouldContainIgnoringCase "Goods"
    }

    "interpret on a tag without a registered interpreter sets a clear error" {
        val state = newState()
        state.setInputHex("9F0206" + "000000010000")
        state.analyse()
        state.interpret("9F02") shouldBe false
        state.interpreterResult shouldBe null
        state.errorMessage shouldNotBe null
    }

    "interpret without a prior analyse returns false" {
        val state = newState()
        state.interpret("95") shouldBe false
        state.interpreterResult shouldBe null
    }

    "interpret on a tag absent from the parsed tree returns false" {
        val state = newState()
        state.setInputHex("9F0206" + "000000010000")
        state.analyse()
        state.interpret("95") shouldBe false
    }

    // ---------------------------------------------------------------
    // clear()
    // ---------------------------------------------------------------

    "clear resets all state to defaults" {
        val state = newState()
        state.setInputHex(FCI_HEX)
        state.analyse()
        state.search("6F")
        state.interpret("95") // ignored, just to have errorMessage
        state.clear()

        state.inputHex shouldBe ""
        state.parsedTree shouldBe null
        state.textOutput shouldBe ""
        state.searchQuery shouldBe ""
        state.highlightedTagPath shouldBe null
        state.interpreterResult shouldBe null
        state.errorMessage shouldBe null
    }

    // ---------------------------------------------------------------
    // Tag dictionary lookup integration
    // ---------------------------------------------------------------

    "tag dictionary lookup uses EmvTagDao via TagLookup.fromDao" {
        val db = Database.inMemory()
        val dao = EmvTagDao(db)
        EmvTagSeed.seedIfEmpty(dao)
        val lookup = TagLookup.fromDao(dao)

        // 9F02 is a well-known canonical tag — must resolve from the seed.
        val name = lookup.lookup("9F02")
        name shouldNotBe null
        name!! shouldContainIgnoringCase "amount"
    }

    "tag dictionary lookup returns null for an unknown tag" {
        val db = Database.inMemory()
        val dao = EmvTagDao(db)
        EmvTagSeed.seedIfEmpty(dao)
        val lookup = TagLookup.fromDao(dao)
        lookup.lookup("DEADBEEF") shouldBe null
    }

    "TagLookup.fromMap supports test injection without a database" {
        val lookup = TagLookup.fromMap(mapOf("6F" to "FCI Template"))
        lookup.lookup("6F") shouldBe "FCI Template"
        lookup.lookup("9F02") shouldBe null
    }

    "textOutput includes (unknown) when a tag has no dictionary entry" {
        // Use an empty dictionary so no tag resolves; format must still be valid.
        val state = EmvTlvPageState(tagLookup = TagLookup.fromMap(emptyMap()))
        state.setInputHex("9F0206" + "000000010000")
        state.analyse()
        state.textOutput shouldContainIgnoringCase "unknown"
    }

    // ---------------------------------------------------------------
    // setInputHex + setSearchQuery — sanity
    // ---------------------------------------------------------------

    "setInputHex stores the raw input verbatim" {
        val state = newState()
        state.setInputHex("  6F 04 84 02 A0 00  ")
        state.inputHex shouldBe "  6F 04 84 02 A0 00  "
    }

    "setSearchQuery stores the raw query" {
        val state = newState()
        state.setSearchQuery("9F02")
        state.searchQuery shouldBe "9F02"
    }

    // ---------------------------------------------------------------
    // EV3-Wire: page-9 parameters
    // ---------------------------------------------------------------

    "interpret with spec=GENERAL still resolves TVR through bit-field handler" {
        val state = newState()
        state.setSpec(EmvSpec.GENERAL)
        state.setInputHex("9505" + "8000048000")
        state.analyse()
        state.interpret("95") shouldBe true

        val out = state.interpreterResult!!
        out shouldContain "Byte 1 Bit 8"
    }

    "interpret on tag 9F71 dispatches via spec=AMEX direct handler" {
        val state = newState()
        state.setSpec(EmvSpec.AMEX)
        // Mobile CVM Results: 3-byte AMEX direct handler (PDA EV3-Easy).
        state.setInputHex("9F7103" + "000000")
        state.analyse()
        state.interpret("9F71") shouldBe true

        val out = state.interpreterResult!!
        out shouldContainIgnoringCase "Mobile CVM"
    }

    "interpret on tag 9F10 (IAD) returns BOTH VSDC and PBOC views" {
        val state = newState()
        state.setSpec(EmvSpec.GENERAL)
        // 7-byte VSDC-shaped IAD: byte 1 length=06, then 6 bytes.
        state.setInputHex("9F1007" + "06010A0300000F")
        state.analyse()
        state.interpret("9F10") shouldBe true

        val out = state.interpreterResult!!
        // The hard handler's output contains both the VSDC and PBOC
        // section headers.
        out shouldContainIgnoringCase "VSDC"
        out shouldContainIgnoringCase "PBOC"
    }

    "setSpec persists immediately via the params backing store" {
        val backing = RecordingParams()
        val state = newState(params = backing)
        state.setSpec(EmvSpec.MASTERCARD)

        state.currentSpec shouldBe EmvSpec.MASTERCARD
        backing.lastSaved shouldNotBe null
        backing.lastSaved!!.emvSpec shouldBe EmvSpec.MASTERCARD
        backing.saveCalls shouldBe 1
    }

    "setFfAsNull persists immediately and changes parser behaviour" {
        val backing = RecordingParams(initial = EmvTlvParamSet(ffAsNull = true))
        val state = newState(params = backing)

        // Default loaded state honours ffAsNull=true: trailing FF is padding.
        state.setInputHex("9F0206" + "000000010000" + "FFFF")
        state.analyse()
        state.errorMessage shouldBe null

        // Flip to false -> trailing FF triggers a parse error.
        state.setFfAsNull(false)
        backing.lastSaved!!.ffAsNull shouldBe false
        state.analyse()
        state.errorMessage shouldNotBe null
    }

    "setShowComment persists" {
        val backing = RecordingParams()
        val state = newState(params = backing)
        state.setShowComment(false)

        state.showComment shouldBe false
        backing.lastSaved!!.showComment shouldBe false
    }

    "setIsoMode / setIsoLen / setBcdLen persist (placeholders for future feature)" {
        val backing = RecordingParams()
        val state = newState(params = backing)
        state.setIsoMode(2)
        state.setIsoLen(3)
        state.setBcdLen(true)

        state.isoMode shouldBe 2
        state.isoLen shouldBe 3
        state.bcdLen shouldBe true

        val saved = backing.lastSaved!!
        saved.isoMode shouldBe 2
        saved.isoLen shouldBe 3
        saved.bcdLen shouldBe true
    }

    "constructor honours the params.load() values for every field" {
        val initial = EmvTlvParamSet(
            emvSpec = EmvSpec.JCB,
            ffAsNull = true,
            isoMode = 1,
            isoLen = 2,
            bcdLen = true,
            showComment = false,
        )
        val state = newState(params = InMemoryEmvTlvParams(initial))
        state.currentSpec shouldBe EmvSpec.JCB
        state.ffAsNull shouldBe true
        state.isoMode shouldBe 1
        state.isoLen shouldBe 2
        state.bcdLen shouldBe true
        state.showComment shouldBe false
    }

    "clear preserves persisted parameters" {
        val backing = RecordingParams(
            initial = EmvTlvParamSet(emvSpec = EmvSpec.VISA, ffAsNull = true),
        )
        val state = newState(params = backing)
        state.setInputHex("9F0206000000010000")
        state.analyse()
        state.clear()

        state.currentSpec shouldBe EmvSpec.VISA
        state.ffAsNull shouldBe true
    }

    "interpret error message names the current spec for diagnosis" {
        val state = newState()
        state.setSpec(EmvSpec.AMEX)
        // 9F02 has no registered interpreter at any spec; expect the
        // error to mention the selected spec by name so the user can
        // course-correct.
        state.setInputHex("9F0206" + "000000010000")
        state.analyse()
        state.interpret("9F02") shouldBe false
        state.errorMessage!! shouldContain "AMEX"
    }

    // ---------------------------------------------------------------
    // interpretFor() — multi-TLV regression
    //
    // Reported on 2026-05-07: pasting `9505FFFFFFFFFF9F3303FFFFFF`
    // (TVR + Terminal Capabilities, two top-level tags) appeared to
    // "only parse the first one". Root cause was a UI-level pre-load
    // of `interpret(firstTag)` that flooded row #0 with ~40 rows of
    // bit-field text, pushing row #1 below the visible scroll. Parser
    // and state already produce two nodes — the regression suite now
    // pins both `parsedTree.size == 2` and the new `interpretFor`
    // pure function (which the per-row collapsible header calls on
    // expand) so row #1 can decode independently.
    // ---------------------------------------------------------------

    "analyse() yields two top-level nodes for 95-then-9F33 stream" {
        val state = newState()
        state.setInputHex("9505FFFFFFFFFF9F3303FFFFFF")
        state.analyse()
        state.errorMessage shouldBe null
        val tree = state.parsedTree!!
        tree.size shouldBe 2
        tree[0].tag shouldBe "95"
        tree[0].value.size shouldBe 5
        tree[1].tag shouldBe "9F33"
        tree[1].value.size shouldBe 3
    }

    "interpretFor returns the bit-field text for any tag in the tree (not just the first)" {
        val state = newState()
        state.setInputHex("9505FFFFFFFFFF9F3303FFFFFF")
        state.analyse()
        // Row #0 (TVR)
        val tvr = state.interpretFor("95")
        tvr shouldNotBe null
        tvr!! shouldContain "Byte 1 Bit 8"
        // Row #1 (Terminal Capabilities) — used to be unreachable
        // because the UI never asked for its interpretation.
        val cap = state.interpretFor("9F33")
        cap shouldNotBe null
        cap!! shouldContainIgnoringCase "Manual"
    }

    "interpretFor does NOT mutate interpreterResult or errorMessage" {
        val state = newState()
        state.setInputHex("9505FFFFFFFFFF9F3303FFFFFF")
        state.analyse()
        // Pre-condition: a clean analyse() leaves both fields null.
        state.interpreterResult shouldBe null
        state.errorMessage shouldBe null
        // Pure call — no side effects on the holder.
        state.interpretFor("9F33") shouldNotBe null
        state.interpreterResult shouldBe null
        state.errorMessage shouldBe null
    }

    "interpretFor returns null for tags absent from the parsed tree" {
        val state = newState()
        state.setInputHex("9505FFFFFFFFFF")
        state.analyse()
        state.interpretFor("9F33") shouldBe null
    }

    "interpretFor returns null when no input has been analysed yet" {
        val state = newState()
        state.interpretFor("95") shouldBe null
    }
})

/**
 * Test double for [EmvTlvParams] that records every save() and
 * surfaces the latest snapshot. Initial state is configurable so a
 * test can verify both the load-time and save-time contracts.
 */
private class RecordingParams(
    private val initial: EmvTlvParamSet = EmvTlvParamSet(),
) : EmvTlvParams {
    var saveCalls: Int = 0
        private set
    var lastSaved: EmvTlvParamSet? = null
        private set

    override fun load(): EmvTlvParamSet = lastSaved ?: initial

    override fun save(set: EmvTlvParamSet) {
        saveCalls++
        lastSaved = set
    }
}
