package cross.pda.app.ui.pages

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe

/**
 * Pure-state coverage for the V11 Nac setting-dialog button row.
 *
 * The visibility flags for the five dialogs (Protocol / Response /
 * Factor / AcKey / Plugin) live on [NacSettingDialogsState] so the
 * "click button → dialog opens", "dismiss → dialog closes", and
 * "only one open at a time" contracts can be exercised without spinning
 * up a Compose runtime.
 */
class NacPageSettingDialogsTest : StringSpec({

    "default state hides every dialog" {
        val state = NacSettingDialogsState()
        state.showProtocolDialog.shouldBeFalse()
        state.showResponseDialog.shouldBeFalse()
        state.showFactorDialog.shouldBeFalse()
        state.showAcKeyDialog.shouldBeFalse()
        state.showPluginDialog.shouldBeFalse()
        state.isAllHidden().shouldBeTrue()
    }

    "show(Protocol) flips only the Protocol flag on" {
        val state = NacSettingDialogsState().show(NacSettingDialog.Protocol)
        state.showProtocolDialog.shouldBeTrue()
        state.showResponseDialog.shouldBeFalse()
        state.showFactorDialog.shouldBeFalse()
        state.showAcKeyDialog.shouldBeFalse()
        state.showPluginDialog.shouldBeFalse()
    }

    "show(Response) flips only the Response flag on" {
        val state = NacSettingDialogsState().show(NacSettingDialog.Response)
        state.showResponseDialog.shouldBeTrue()
        state.showProtocolDialog.shouldBeFalse()
    }

    "show(Factor) flips only the Factor flag on" {
        val state = NacSettingDialogsState().show(NacSettingDialog.Factor)
        state.showFactorDialog.shouldBeTrue()
        state.showResponseDialog.shouldBeFalse()
    }

    "show(AcKey) flips only the AcKey flag on" {
        val state = NacSettingDialogsState().show(NacSettingDialog.AcKey)
        state.showAcKeyDialog.shouldBeTrue()
        state.showFactorDialog.shouldBeFalse()
    }

    "show(Plugin) flips only the Plugin flag on" {
        val state = NacSettingDialogsState().show(NacSettingDialog.Plugin)
        state.showPluginDialog.shouldBeTrue()
        state.showAcKeyDialog.shouldBeFalse()
    }

    "show is mutually exclusive — opening Response while Protocol is open closes Protocol" {
        val state = NacSettingDialogsState()
            .show(NacSettingDialog.Protocol)
            .show(NacSettingDialog.Response)
        state.showProtocolDialog.shouldBeFalse()
        state.showResponseDialog.shouldBeTrue()
    }

    "hide(Protocol) clears the Protocol flag" {
        val state = NacSettingDialogsState()
            .show(NacSettingDialog.Protocol)
            .hide(NacSettingDialog.Protocol)
        state.showProtocolDialog.shouldBeFalse()
        state.isAllHidden().shouldBeTrue()
    }

    "hide(Response) clears the Response flag" {
        val state = NacSettingDialogsState()
            .show(NacSettingDialog.Response)
            .hide(NacSettingDialog.Response)
        state.showResponseDialog.shouldBeFalse()
    }

    "hide(Factor) clears the Factor flag" {
        val state = NacSettingDialogsState()
            .show(NacSettingDialog.Factor)
            .hide(NacSettingDialog.Factor)
        state.showFactorDialog.shouldBeFalse()
    }

    "hide(AcKey) clears the AcKey flag" {
        val state = NacSettingDialogsState()
            .show(NacSettingDialog.AcKey)
            .hide(NacSettingDialog.AcKey)
        state.showAcKeyDialog.shouldBeFalse()
    }

    "hide(Plugin) clears the Plugin flag" {
        val state = NacSettingDialogsState()
            .show(NacSettingDialog.Plugin)
            .hide(NacSettingDialog.Plugin)
        state.showPluginDialog.shouldBeFalse()
    }

    "hide on a dialog that wasn't open is a no-op" {
        val open = NacSettingDialogsState().show(NacSettingDialog.Protocol)
        // Hide a different dialog — Protocol must still be visible.
        val after = open.hide(NacSettingDialog.AcKey)
        after.showProtocolDialog.shouldBeTrue()
        after.showAcKeyDialog.shouldBeFalse()
    }

    "hiddenAll factory equals the default constructor" {
        NacSettingDialogsState.hiddenAll() shouldBe NacSettingDialogsState()
    }
})
