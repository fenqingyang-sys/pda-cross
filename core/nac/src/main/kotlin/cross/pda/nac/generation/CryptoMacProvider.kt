package cross.pda.nac.generation

import cross.pda.crypto.CbcMac
import cross.pda.crypto.CupMac
import cross.pda.crypto.FastMac
import cross.pda.crypto.MacCipher
import cross.pda.crypto.MacPadding
import cross.pda.crypto.RetailMac
import cross.pda.crypto.XorMac

/**
 * Bridges [BitDataGenerator]'s parsed [MacRequest] onto `core/crypto`'s
 * MAC primitives, so the NAC `Gen Mac` (genrule=7) handler produces a
 * real ANSI X9.19 / X9.52 / CUP / CBC / Fast / Xor MAC instead of a
 * stub.
 *
 * ## Mode mapping
 *
 * The `mode` integer is what PDA stores in `t_bitdata.bitdata`'s second
 * `|`-segment (and in `t_paramitem.MacMode` for the Mac Calculator
 * page). PDA's Mac Calculator dialog 137 enumerates the modes in this
 * order, and the NAC handler at `0x42a8f0` shares the same decoder:
 *
 * ```
 * mode = 1 → X9.19 Retail MAC      → RetailMac.compute
 * mode = 2 → Pure Xor (no encrypt) → XorMac.compute
 * mode = 3 → CUP / UnionPay MAC    → CupMac.compute
 * mode = 4 → CBC-MAC               → CbcMac.compute
 * else     → Fast / None mode      → FastMac.compute
 * ```
 *
 * BMI's 457 production MAC rows are all `1|1|3333333333333333|…` —
 * mode=1 with a 16-hex (8-byte) key, i.e. single-DES X9.19.
 *
 * ## Key length → cipher
 *
 * For modes that need a keyed block cipher (every mode except XOR),
 * the key length picks the DES variant — exactly as PDA's
 * `0x41f7f0` selector does:
 *
 * ```
 *   8 bytes → single DES        (Mac Calculator: Type=DES)
 *  16 bytes → 2-key 3DES        (Type=3DES, X9.52 unchecked)
 *  24 bytes → 3-key 3DES        (Type=3DES, X9.52 checked)
 * ```
 *
 * SM4 / AES variants are reachable by the same `MacCipher` enum but
 * are not exposed through `t_bitdata` — those live on the Mac
 * Calculator page only. If you need them in NAC, extend
 * [resolveCipher] to read a separate flag from the parameter store.
 *
 * ## Padding
 *
 * Defaults to ISO/IEC 9797-1 Method 1 (zero-pad to block boundary,
 * no-op when already aligned), which matches PDA's stable behaviour
 * across most flows. Pass a different [defaultPadding] to override
 * (e.g. `NONE` if the caller guarantees aligned input).
 */
class CryptoMacProvider(
    private val defaultPadding: MacPadding = MacPadding.ISO9797_METHOD_1,
) : MacProvider {

    override fun compute(request: MacRequest): ByteArray {
        if (request.data.isEmpty()) {
            throw GenerateException(
                "MAC input data is empty (mode=${request.mode}, keyId=${request.keyId})"
            )
        }
        return try {
            when (request.mode) {
                1 -> RetailMac.compute(
                    key = request.key,
                    data = request.data,
                    padding = defaultPadding,
                    iv = request.iv,
                    iccMacPadding = request.iccMacPadding,
                )
                2 -> XorMac.compute(
                    data = request.data,
                    blockSize = blockSizeForKey(request.key.size),
                    padding = defaultPadding,
                    iv = request.iv,
                )
                3 -> CupMac.compute(
                    cipher = resolveCipher(request.key.size),
                    key = request.key,
                    data = request.data,
                    padding = defaultPadding,
                    iv = request.iv,
                    bcd2Asc = request.bcd2Asc,
                )
                4 -> CbcMac.compute(
                    cipher = resolveCipher(request.key.size),
                    key = request.key,
                    data = request.data,
                    padding = defaultPadding,
                    iv = request.iv,
                )
                else -> FastMac.compute(
                    cipher = resolveCipher(request.key.size),
                    key = request.key,
                    data = request.data,
                    padding = defaultPadding,
                )
            }
        } catch (t: IllegalArgumentException) {
            // core/crypto throws IAE for invalid key sizes / IV lengths /
            // unaligned NoPadding input. Re-wrap as GenerateException so
            // the NAC layer surfaces a single error type to its caller.
            throw GenerateException(
                "MAC computation failed (mode=${request.mode}, keyBytes=${request.key.size}): ${t.message}",
                t,
            )
        }
    }

    /**
     * Map DES key length to the right [MacCipher]. PDA's wrapper at
     * `0x41f7f0` makes the same decision via `selector` 1 / 3 / 5.
     */
    private fun resolveCipher(keyBytes: Int): MacCipher = when (keyBytes) {
        8 -> MacCipher.DES
        16, 24 -> MacCipher.TDES
        else -> throw GenerateException(
            "Unsupported MAC key length $keyBytes (expected 8 / 16 / 24 bytes)"
        )
    }

    private fun blockSizeForKey(keyBytes: Int): Int = when (keyBytes) {
        8, 16, 24 -> 8 // DES family
        else -> throw GenerateException(
            "Unsupported MAC key length $keyBytes (expected 8 / 16 / 24 bytes)"
        )
    }
}
