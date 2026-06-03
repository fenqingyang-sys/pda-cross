package cross.pda.app.ui.theme

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.doubles.shouldBeGreaterThanOrEqual
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import java.io.File
import kotlin.collections.getValue

class PdaTasteTokensTest : StringSpec({

    "Pda tokens keep button and status text contrast above AA" {
        val colors = readTokenColors()

        contrast(colors.getValue("accentFg"), colors.getValue("accent")) shouldBeGreaterThanOrEqual 4.5
        contrast(colors.getValue("accentFg"), colors.getValue("accentStrong")) shouldBeGreaterThanOrEqual 4.5
        contrast(colors.getValue("accentText"), colors.getValue("accentSoft")) shouldBeGreaterThanOrEqual 4.5
        contrast(colors.getValue("green"), colors.getValue("greenSoft")) shouldBeGreaterThanOrEqual 4.5
        contrast(colors.getValue("amber"), colors.getValue("amberSoft")) shouldBeGreaterThanOrEqual 4.5
        contrast(colors.getValue("red"), colors.getValue("redSoft")) shouldBeGreaterThanOrEqual 4.5
        contrast(colors.getValue("blue"), colors.getValue("blueSoft")) shouldBeGreaterThanOrEqual 4.5
    }

    "Pda touch targets are not desktop-micro sized" {
        val dims = readTokenDims()

        dims.getValue("buttonHeight") shouldBeGreaterThanOrEqual 36
        dims.getValue("buttonHeightLg") shouldBeGreaterThanOrEqual 40
        dims.getValue("buttonHeightSm") shouldBeGreaterThanOrEqual 32
    }

    "Pda shape scale uses one documented card-input-pill system" {
        val shapes = readTokenShapes()

        shapes.getValue("small") shouldBe 4
        shapes.getValue("medium") shouldBe 8
        shapes.getValue("large") shouldBe 12
        shapes.getValue("xlarge") shouldBe 16
        shapes.getValue("window") shouldBe 16
    }
})

private fun tokenSource(): String {
    val sourceFile = listOf(
        File("src/main/kotlin/cross/pda/app/ui/theme/Tokens.kt"),
        File("app/src/main/kotlin/cross/pda/app/ui/theme/Tokens.kt"),
    ).first { it.isFile }
    return sourceFile.readText()
}

private fun readTokenColors(): Map<String, Int> =
    Regex("""(\w+)\s*=\s*Color\(0xFF([0-9A-Fa-f]{6})\)""")
        .findAll(tokenSource())
        .associate { it.groupValues[1] to it.groupValues[2].toInt(16) }

private fun readTokenDims(): Map<String, Int> =
    Regex("""val\s+(\w+):\s*Dp\s*=\s*(\d+)\.dp""")
        .findAll(tokenSource())
        .associate { it.groupValues[1] to it.groupValues[2].toInt() }

private fun readTokenShapes(): Map<String, Int> =
    Regex("""val\s+(\w+):\s*RoundedCornerShape\s*=\s*RoundedCornerShape\((\d+)\.dp\)""")
        .findAll(tokenSource())
        .associate { it.groupValues[1] to it.groupValues[2].toInt() }

private fun contrast(foreground: Int, background: Int): Double {
    val a = luminance(foreground)
    val b = luminance(background)
    val lighter = maxOf(a, b)
    val darker = minOf(a, b)
    return (lighter + 0.05) / (darker + 0.05)
}

private fun luminance(rgb: Int): Double {
    val r = srgb((rgb shr 16) and 0xFF)
    val g = srgb((rgb shr 8) and 0xFF)
    val b = srgb(rgb and 0xFF)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

private fun srgb(channel: Int): Double {
    val value = channel / 255.0
    return if (value <= 0.03928) {
        value / 12.92
    } else {
        Math.pow((value + 0.055) / 1.055, 2.4)
    }
}
