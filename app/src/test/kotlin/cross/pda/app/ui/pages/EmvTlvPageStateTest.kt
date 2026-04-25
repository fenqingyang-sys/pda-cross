package cross.pda.app.ui.pages

import cross.pda.storage.Database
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

    fun newState(): EmvTlvPageState {
        val db = Database.inMemory()
        val dao = EmvTagDao(db)
        EmvTagSeed.seedIfEmpty(dao)
        return EmvTlvPageState(tagLookup = TagLookup.fromDao(dao))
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
})
