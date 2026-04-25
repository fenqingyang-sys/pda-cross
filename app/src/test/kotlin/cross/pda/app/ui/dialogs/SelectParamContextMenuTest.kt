package cross.pda.app.ui.dialogs

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class SelectParamContextMenuTest : StringSpec({
    "opens for secondary click and macOS control primary click only" {
        shouldOpenSelectParamContextMenu(
            isSecondaryPressed = true,
            isPrimaryPressed = false,
            isCtrlPressed = false,
        ) shouldBe true

        shouldOpenSelectParamContextMenu(
            isSecondaryPressed = false,
            isPrimaryPressed = true,
            isCtrlPressed = true,
        ) shouldBe true

        shouldOpenSelectParamContextMenu(
            isSecondaryPressed = false,
            isPrimaryPressed = true,
            isCtrlPressed = false,
        ) shouldBe false
    }
})
