package cross.pda.app.ui.pages

/**
 * Visibility flags for the five Nac setting dialogs surfaced by V11's
 * dedicated button row (Protocol / Response / Factor / AcKey / Plugin).
 *
 * Held as an immutable [data class]; the Compose layer keeps a single
 * `mutableStateOf<NacSettingDialogsState>` and replaces the whole value
 * via [show] / [hide] so each transition reads as one explicit
 * intent rather than five independent boolean toggles.
 *
 * Why a holder and not five `mutableStateOf<Boolean>` calls inside the
 * Composable: the holder makes the visibility contract testable without
 * a Compose runtime — `state.show(NacSettingDialog.Protocol)` is a
 * plain function call we can assert on from a JVM unit test.
 *
 * Backwards-compat: NacPage still uses individual `mutableStateOf` flags
 * for the existing dropdown-menu wiring (legacy "Rsp Data" path). The
 * holder lives alongside that and is read by the new top-row buttons.
 * Keeping both avoids rewriting the modal stack in the same change.
 */
enum class NacSettingDialog {
    /**
     * Edits `t_iso8583` field definitions for the active profile.
     * Currently rendered by [cross.pda.app.ui.dialogs.Iso8583BitsModal].
     */
    Protocol,

    /**
     * Edits `t_rsprule` (response rule) entries; the underlying modal
     * is [cross.pda.app.ui.dialogs.SetRuleModal] which can chain into
     * `SetDataModal` for the response-data picker.
     */
    Response,

    /**
     * Edits `t_def_arqc_factor` rows used by the ARQC engine.
     * Rendered by [cross.pda.app.ui.dialogs.SetFactorModal].
     */
    Factor,

    /**
     * Edits `t_ackey` (Application Cryptogram key) entries.
     * Rendered by [cross.pda.app.ui.dialogs.SetAcKeyModal].
     */
    AcKey,

    /**
     * Edits `t_plugin` rows (plugin name → SPI class).
     * Rendered by [cross.pda.app.ui.dialogs.SetPluginModal].
     */
    Plugin,
}

/**
 * Snapshot of which of the five Nac setting dialogs is currently open.
 *
 * Default is [hiddenAll]: every flag is false. The Compose layer stores
 * this in `mutableStateOf` and replaces the whole instance via [show]
 * or [hide] so a single state read gives a complete picture of dialog
 * visibility for the current frame.
 *
 * The current UI policy is "at most one setting dialog open at a time"
 * — [show] enforces it by clearing every other flag. Multi-open is not
 * needed (every modal occupies the full overlay area) and would add
 * z-order / focus management we have no use for.
 */
data class NacSettingDialogsState(
    val showProtocolDialog: Boolean = false,
    val showResponseDialog: Boolean = false,
    val showFactorDialog: Boolean = false,
    val showAcKeyDialog: Boolean = false,
    val showPluginDialog: Boolean = false,
) {
    /**
     * Return a new state with [dialog] visible and every other dialog
     * hidden. Replaces the whole value rather than mutating in place so
     * Compose's snapshot system observes a single transition.
     */
    fun show(dialog: NacSettingDialog): NacSettingDialogsState =
        hiddenAll().copy(
            showProtocolDialog = dialog == NacSettingDialog.Protocol,
            showResponseDialog = dialog == NacSettingDialog.Response,
            showFactorDialog = dialog == NacSettingDialog.Factor,
            showAcKeyDialog = dialog == NacSettingDialog.AcKey,
            showPluginDialog = dialog == NacSettingDialog.Plugin,
        )

    /**
     * Return a new state with [dialog] hidden. Other flags are
     * preserved unchanged so a future "two dialogs open at once"
     * relaxation does not need this method to change.
     */
    fun hide(dialog: NacSettingDialog): NacSettingDialogsState = when (dialog) {
        NacSettingDialog.Protocol -> copy(showProtocolDialog = false)
        NacSettingDialog.Response -> copy(showResponseDialog = false)
        NacSettingDialog.Factor -> copy(showFactorDialog = false)
        NacSettingDialog.AcKey -> copy(showAcKeyDialog = false)
        NacSettingDialog.Plugin -> copy(showPluginDialog = false)
    }

    /** True iff none of the five dialogs is visible. */
    fun isAllHidden(): Boolean =
        !showProtocolDialog &&
            !showResponseDialog &&
            !showFactorDialog &&
            !showAcKeyDialog &&
            !showPluginDialog

    companion object {
        /** Convenience factory matching the NacPage's "no dialog open" default. */
        fun hiddenAll(): NacSettingDialogsState = NacSettingDialogsState()
    }
}
