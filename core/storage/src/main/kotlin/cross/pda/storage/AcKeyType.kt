package cross.pda.storage

/**
 * Maps directly to `t_ackey.type`. Mirrors PDA "AC MDK/UDK Value" radio
 * in the Set PBOC/EMV Key for AC dialog.
 *
 * - [PREFIX] (code=0): the [AcKey.pan] field is a PAN prefix and the
 *   [AcKey.keyHex] field is an ACMDK (master derivation key) — the
 *   matching code derives a per-card UDK at use time.
 * - [EXACT] (code=1): the [AcKey.pan] is a full PAN and [AcKey.keyHex]
 *   is an already-derived UDK that is used directly.
 */
enum class AcKeyType(val code: Int) {
    PREFIX(0),
    EXACT(1);

    companion object {
        fun fromCode(code: Int): AcKeyType =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("unknown AcKey type code=$code")
    }
}
