package cross.pda.app.ui.pages

import cross.pda.emvtlv.TlvNode
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

/**
 * Pure-logic tests for the F24 Expand feature.
 *
 * The TLV parser already produces nested [TlvNode.children] for
 * constructed templates (70 / 77 / A5 / 6F …). The Compose renderer
 * must walk those children recursively so the user can drill into a
 * template without manually parsing each level.
 *
 * These tests pin the data contract the renderer relies on:
 *   1. parsedTree carries fully-nested children (parser layer).
 *   2. `flattenTlvTree` (the helper the renderer drives) emits one
 *      entry per node with its depth, in pre-order — so the UI can
 *      indent each row by `depth` and show the entire structure.
 *   3. textOutput already serialises the nested form with indentation.
 */
class EmvTlvPageExpandTest : StringSpec({

    // FCI fragment with two levels of nesting:
    //   6F 1A                          (template)
    //     84 07 A0000000031010         (DF Name)
    //     A5 0F                        (template)
    //       50 04 56495341             "VISA"
    //       9F38 06 9F02069F1A02       PDOL
    val FCI_HEX =
        "6F1A" +
            "8407A0000000031010" +
            "A50F" +
            "5004" + "56495341" +
            "9F3806" + "9F02069F1A02"

    fun newState(): EmvTlvPageState = EmvTlvPageState(
        tagLookup = TagLookup.fromMap(
            mapOf(
                "6F" to "FCI Template",
                "84" to "Dedicated File (DF) Name",
                "A5" to "FCI Proprietary Template",
                "50" to "Application Label",
                "9F38" to "Processing Options Data Object List (PDOL)",
            ),
        ),
        params = InMemoryEmvTlvParams(EmvTlvParamSet(ffAsNull = true)),
    )

    "parsedTree exposes fully nested children for constructed templates" {
        val state = newState()
        state.setInputHex(FCI_HEX)
        state.analyse()

        val tree = state.parsedTree!!
        tree.size shouldBe 1

        val outer = tree[0]
        outer.tag shouldBe "6F"
        outer.children.size shouldBe 2

        // 84 (DF Name) is primitive — no children.
        outer.children[0].tag shouldBe "84"
        outer.children[0].children shouldBe emptyList()

        // A5 (FCI Proprietary Template) carries 50 + 9F38 below it.
        val a5 = outer.children[1]
        a5.tag shouldBe "A5"
        a5.children.map { it.tag } shouldBe listOf("50", "9F38")
    }

    "flattenTlvTree emits pre-order rows with depth so the UI can indent" {
        val state = newState()
        state.setInputHex(FCI_HEX)
        state.analyse()

        val rows = flattenTlvTree(state.parsedTree!!)
        // Expected order: 6F (0), 84 (1), A5 (1), 50 (2), 9F38 (2)
        rows.map { it.node.tag to it.depth } shouldBe listOf(
            "6F" to 0,
            "84" to 1,
            "A5" to 1,
            "50" to 2,
            "9F38" to 2,
        )
    }

    "flattenTlvTree on a flat input yields one row at depth 0" {
        val state = newState()
        // Single primitive: 9F02 (Amount Authorised).
        state.setInputHex("9F0206" + "000000010000")
        state.analyse()

        val rows = flattenTlvTree(state.parsedTree!!)
        rows.map { it.depth } shouldBe listOf(0)
        rows.single().node.tag shouldBe "9F02"
    }

    "textOutput already serialises nested children with indentation" {
        val state = newState()
        state.setInputHex(FCI_HEX)
        state.analyse()

        val text = state.textOutput
        // Top-level row.
        text shouldNotBe ""
        // Nested rows are present and indented (renderText uses two
        // spaces per level).
        val lines = text.lines()
        val outerLine = lines.first { it.startsWith("Tag = 6F ") }
        val nestedLine = lines.first { it.contains("Tag = 9F38") }
        outerLine.startsWith(" ") shouldBe false
        nestedLine.startsWith("    ") shouldBe true // depth 2 → 4 spaces
    }
})

