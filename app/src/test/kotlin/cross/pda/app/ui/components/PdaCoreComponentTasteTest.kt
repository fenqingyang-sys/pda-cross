package cross.pda.app.ui.components

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.io.File

class PdaCoreComponentTasteTest : StringSpec({

    "Pda text inputs use Android-readable default height and medium radius" {
        val source = componentSource("PdaField.kt")

        source shouldContain "height: Dp = 34.dp"
        Regex("""RoundedCornerShape\(6\.dp\)""").findAll(source).count() shouldBe 0
        Regex("""RoundedCornerShape\(8\.dp\)""").findAll(source).count() shouldBe 6
    }

    "Pda modal close control keeps a touchable hit area" {
        val source = componentSource("PdaModal.kt")

        source shouldContain "PdaIconButton(onClick = onDismiss, size = 36.dp)"
        source shouldContain ".clip(RoundedCornerShape(16.dp))"
        source shouldContain ".border(1.dp, c.hairline, RoundedCornerShape(16.dp))"
    }

    "Pda switch and checkbox separate hit area from tiny visuals" {
        val source = componentSource("PdaSwitch.kt")

        source shouldContain ".defaultMinSize(minWidth = 44.dp, minHeight = 32.dp)"
        source shouldContain ".defaultMinSize(minWidth = 32.dp, minHeight = 32.dp)"
        source shouldContain ".defaultMinSize(minHeight = 32.dp)"
        source shouldContain ".clip(RoundedCornerShape(8.dp))"
    }
})

private fun componentSource(fileName: String): String {
    val sourceFile = listOf(
        File("src/main/kotlin/cross/pda/app/ui/components/$fileName"),
        File("app/src/main/kotlin/cross/pda/app/ui/components/$fileName"),
    ).first { it.isFile }
    return sourceFile.readText()
}
