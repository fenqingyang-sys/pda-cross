package cross.pda.app.navigation

/**
 * The 12 top-level feature tabs of the Mac rewrite.
 *
 * Order and labels are the single source of truth consumed by the UI,
 * and are also asserted in `TabSpec` to prevent accidental changes.
 * Register and About are intentionally absent (see
 * reports/04_target_mac_ui_scope.md in PDA_V10_outputs).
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
    File("File"),
    SerMon("SerMon"),
    EmvFlow("EmvFlow"),
    EmvTLV("EmvTLV"),
}
