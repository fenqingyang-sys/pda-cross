package cross.pda.app.navigation

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe

class TabSpec : StringSpec({

    "has exactly 10 tabs in the agreed order" {
        Tab.entries.map { it.label } shouldContainExactly listOf(
            "Des", "Mac", "Xor", "Nac", "Proxy", "Socket",
            "Bitmap", "Icc", "SerMon", "EmvTLV",
        )
    }

    "size is 10" {
        Tab.entries.size shouldBe 10
    }

    "does not include Register or About" {
        val labels = Tab.entries.map { it.label.lowercase() }
        labels.any { it.contains("register") } shouldBe false
        labels.any { it.contains("about") } shouldBe false
    }
})
