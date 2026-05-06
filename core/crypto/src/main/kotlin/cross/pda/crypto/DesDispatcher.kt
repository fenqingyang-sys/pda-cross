package cross.pda.crypto

/**
 * 6-mode DES / 3DES dispatcher mirroring V11's `pda_algorithm.dll`
 * `sub_1800023e0`. Each call processes exactly one 8-byte block under
 * ECB / NO_PADDING — the V11 helper is a pure block primitive; CBC and
 * padding are built on top by callers.
 *
 * Mode codes are pinned to the V11 ABI so callers that drive the
 * dispatcher from a config file or the legacy template DLL contract
 * (e.g. the `DesPage` form's "mode" combo) can pass the integer
 * straight through via [process] (`Int`).
 *
 * | code | enum             | semantics                        | key length |
 * |------|------------------|----------------------------------|------------|
 * |  1   | DES_ENC_1KEY     | single-key DES encrypt           | 8          |
 * |  2   | DES_DEC_1KEY     | single-key DES decrypt           | 8          |
 * |  3   | TDES_EDE_2KEY    | 2-key 3DES encrypt (E-D-E)       | 16         |
 * |  4   | TDES_DED_2KEY    | 2-key 3DES decrypt (D-E-D)       | 16         |
 * |  5   | TDES_ENC_3KEY    | 3-key 3DES encrypt               | 24         |
 * |  6   | TDES_DEC_3KEY    | 3-key 3DES decrypt               | 24         |
 *
 * 2-key 3DES is implemented by [Tdes], which auto-expands K1||K2 into
 * the K1||K2||K1 form expected by JCA's `DESede` (NIST SP 800-67 keying
 * option 2), so 16-byte input is accepted directly.
 */
@Suppress("DEPRECATION")
object DesDispatcher {

    enum class Mode(val code: Int) {
        DES_ENC_1KEY(1),
        DES_DEC_1KEY(2),
        TDES_EDE_2KEY(3),
        TDES_DED_2KEY(4),
        TDES_ENC_3KEY(5),
        TDES_DEC_3KEY(6),
    }

    /**
     * Process a single 8-byte [block] under the chosen [mode] / [key].
     * Always returns 8 bytes — ECB / NO_PADDING.
     *
     * Key-length validation is deferred to the underlying [Des] / [Tdes]
     * primitives, which throw [IllegalArgumentException] on a mismatch.
     */
    fun process(mode: Mode, key: ByteArray, block: ByteArray): ByteArray = when (mode) {
        Mode.DES_ENC_1KEY -> Des.encrypt(key, block, CipherMode.ECB, Padding.NO_PADDING)
        Mode.DES_DEC_1KEY -> Des.decrypt(key, block, CipherMode.ECB, Padding.NO_PADDING)
        Mode.TDES_EDE_2KEY,
        Mode.TDES_ENC_3KEY,
        -> Tdes.encrypt(key, block, CipherMode.ECB, Padding.NO_PADDING)
        Mode.TDES_DED_2KEY,
        Mode.TDES_DEC_3KEY,
        -> Tdes.decrypt(key, block, CipherMode.ECB, Padding.NO_PADDING)
    }

    /**
     * Convenience overload that takes the V11 integer code directly.
     * Throws [NoSuchElementException] when [modeCode] is outside `1..6`.
     */
    fun process(modeCode: Int, key: ByteArray, block: ByteArray): ByteArray =
        process(Mode.entries.first { it.code == modeCode }, key, block)
}
