package cross.pda.app.navigation

/**
 * The 10 top-level feature tabs of the Mac rewrite.
 *
 * Order and labels are the single source of truth consumed by the UI,
 * and are also asserted in `TabSpec` to prevent accidental changes.
 * Register and About are intentionally absent (see
 * reports/04_target_mac_ui_scope.md in PDA_V10_outputs); the legacy
 * `File` tab was dropped because the new pDA delegates file IO to the
 * host OS picker dialogs invoked from each feature tab as needed.
 * `EmvFlow` was removed because V11 dropped the page (it was a 385-line
 * empty-list placeholder with no real logic).
 */
enum class Tab(val label: String) {
    Des("Des"),
    Mac("Mac"),
    Xor("Xor"),
    Nac("Nac"),
    Proxy("Proxy"),
    Socket("Socket"),
    Bitmap("Bitmap"),
    Icc("Icc"),
    SerMon("SerMon"),
    EmvTLV("EmvTLV"),
}
