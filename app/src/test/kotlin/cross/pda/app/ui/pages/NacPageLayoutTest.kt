package cross.pda.app.ui.pages

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import java.io.File

class NacPageLayoutTest : StringSpec({

    "Nac message panes use direct Recv and Send text areas without new-entry cards" {
        val sourceFile = listOf(
            File("src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt"),
            File("app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt"),
        ).first { it.isFile }
        val source = sourceFile.readText()

        Regex("""DirectMessageTextArea\(""").findAll(source).count() shouldBe 3
        source shouldContain "recvDraftHex = parsed"
        source shouldContain """title = if (showingParsedRecv) "Recv fields" else "Raw bytes""""
        source shouldContain "sendDraftStructured = it"
        source shouldContain "sendDraftStructured = structured"
        source shouldContain "autoStripTpdu = true,\n                            hexLlVarBits = recvHexLlVarBits,\n                        ).fold"
        source shouldNotContain "recvDraftHex = formatHexBlock(hex)"
        source shouldNotContain "recvDisplayMode"
        source shouldNotContain "PdaSegOption.of(\"ascii\", \"ASCII\")"
        source shouldNotContain "PdaSegOption.of(\"hex\", \"Hex\")"
        source shouldNotContain "EntryStack("
        source shouldNotContain "DRAFT_CARD_KEY"
        source shouldNotContain "#new"
        source shouldNotContain "latestOnly = true"
        source shouldNotContain "// Raw bytes — left half"
        source shouldNotContain "// Parsed bits — right half"
        source shouldNotContain "// Structured-edit card stack — left half"
        source shouldNotContain "// Parsed bits for the SELECTED Send entry — right"
    }
})
