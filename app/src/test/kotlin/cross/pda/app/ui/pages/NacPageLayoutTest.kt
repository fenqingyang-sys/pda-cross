package cross.pda.app.ui.pages

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import java.io.File

class NacPageLayoutTest : StringSpec({

    "Nac message panes keep scrollable Recv and Send history stacks" {
        val sourceFile = listOf(
            File("src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt"),
            File("app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt"),
        ).first { it.isFile }
        val source = sourceFile.readText()

        Regex("""MessageHistoryStack\(""").findAll(source).count() shouldBe 3
        source shouldContain "HistoryCardRow("
        source shouldContain "items(items = entries, key = { it.seq })"
        source shouldContain "Box(Modifier.width(3.dp).heightIn(min = HISTORY_CARD_RAIL_MIN_HEIGHT).background"
        source shouldContain "border(1.dp, if (isSelected) c.accent else c.hairline"
        source shouldContain "contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)"
        source shouldContain "formatRecvHistoryBody(e)"
        source shouldContain "formatSendHistoryBody(e)"
        source shouldContain "entry.source == RecvSource.MANUAL"
        source shouldContain "formatHexBlock(entry.hex)"
        source shouldContain "val draft = selectedRecv"
        source shouldContain "takeIf { it.source == RecvSource.MANUAL }"
        source shouldContain "?.hex"
        source shouldContain "BasicTextField("
        source shouldContain "onEntryBodyChange(card.seq, it)"
        source shouldContain "CONNECTION_FOOTER_HEIGHT"
        source shouldContain "modifier = Modifier.fillMaxWidth().height(CONNECTION_FOOTER_HEIGHT)"
        source shouldContain "sendDraftStructured = it"
        source shouldContain "sendSelectedSeq = null"
        source shouldNotContain "SelectionContainer"
        source shouldNotContain "#new"
        source shouldNotContain "DRAFT_CARD_KEY"
        source shouldNotContain "draftTitle"
        source shouldNotContain "draftPlaceholder"
        source shouldNotContain "recvDraftHex = parsed"
        source shouldNotContain "sendDraftStructured = structured"
        source shouldNotContain "latestOnly = true"
        source shouldNotContain "height = 24.dp"
        source shouldNotContain "height = 26.dp"
        source shouldNotContain """title = if (showingParsedRecv) "Recv fields" else "Raw bytes""""
    }
})
