package cross.pda.app.ui.pages

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.string.shouldContain
import java.io.File

class NacSetDataScrollStateTest : StringSpec({

    "SetDataModal uses a caller-owned LazyListState so returning from BitData keeps position" {
        val modalsSource = sourceFile("src/main/kotlin/cross/pda/app/ui/dialogs/NacModals.kt").readText()
        val pageSource = sourceFile("src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt").readText()

        modalsSource shouldContain "listState: LazyListState = rememberLazyListState()"
        modalsSource shouldContain "LazyColumn(Modifier.fillMaxSize(), state = listState)"
        pageSource shouldContain "val setDataListState = rememberLazyListState()"
        pageSource shouldContain "listState = setDataListState"
    }
})

private fun sourceFile(path: String): File = listOf(
    File(path),
    File("app/$path"),
).first { it.isFile }
