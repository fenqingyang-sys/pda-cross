package cross.pda.app.ui.pages

import cross.pda.codec.Hex
import cross.pda.crypto.Aes
import cross.pda.crypto.CipherMode
import cross.pda.crypto.Des
import cross.pda.crypto.Padding
import cross.pda.crypto.Sm4
import cross.pda.crypto.Tdes

/**
 * Pure logic backing the Des tab.
 *
 * The UI labels mirror the legacy PDA `Dialog 129` (a symmetric crypto
 * calculator), where the on-screen group labels are confusingly inverted:
 *  * "Mode"      group selects the *algorithm* (`DesAlgo`: Single/Triple/SM4/AES)
 *  * "Algorithm" group selects the *cipher mode* (`DesMode`: None/CBC/ECB)
 *  * "Operation" group selects encrypt vs decrypt (`DesOper`)
 *  * "X9.52"     toggles 2-key (16-byte) vs 3-key (24-byte) Triple-DES (`DesX952`)
 *
 * The new design keeps those labels verbatim for parity with the legacy tool,
 * so the public [run] entry point takes the UI strings directly. Internally we
 * dispatch to the per-algorithm `object`s in `:core:crypto`. No Compose
 * dependencies, so this is unit-testable without the UI runtime.
 *
 * Padding is intentionally not exposed — like the legacy tool, the user is
 * expected to feed block-aligned hex, and `NO_PADDING` is hard-wired so we
 * don't silently mutate the ciphertext length.
 *
 * The legacy `None` cipher-mode option does not have a confirmed semantic in
 * the reverse-engineered binary (see `reports/07_mac_algorithm_deep_reverse.md`).
 * The most common interpretation is "raw single-block / ECB without padding",
 * which is byte-identical to [CipherMode.ECB] for aligned inputs. We map it
 * that way here; once golden vectors land we can split the two paths if the
 * legacy actually does something different.
 */
object DesPageState {

    enum class Algorithm { AES, DES, TDES, SM4 }

    /** UI Group "Mode" labels — these select the algorithm. */
    val ALGO_LABELS: List<String> = listOf("Single", "Triple", "SM4", "AES")

    /** UI Group "Operation" labels. */
    val OPER_LABELS: List<String> = listOf("Encrypt", "Decrypt")

    /** UI Group "Algorithm" labels — these select the cipher mode. */
    val MODE_LABELS: List<String> = listOf("None", "CBC", "ECB")

    /**
     * One-shot run keyed by the new UI's verbatim labels. The IV is currently
     * not user-exposed in the design — CBC defaults to an all-zero IV of the
     * algorithm's block size, matching the legacy tool's behaviour when no IV
     * field is shown.
     */
    fun run(
        algoLabel: String,
        modeLabel: String,
        operLabel: String,
        x952: Boolean,
        dataHex: String,
        keyHex: String,
    ): Result<String> {
        // Label parsing throws — fold into a Result.failure so callers see a
        // single failure surface instead of a thrown exception for bad labels
        // and a Result for everything else.
        val algorithm = runCatching { parseAlgorithm(algoLabel) }
            .getOrElse { return Result.failure(it) }
        val cipherMode = runCatching { parseCipherMode(modeLabel) }
            .getOrElse { return Result.failure(it) }
        val isEncrypt = runCatching { parseOperation(operLabel) }
            .getOrElse { return Result.failure(it) }
        val ivHex = if (cipherMode == CipherMode.CBC) zeroIvHex(algorithm) else ""
        // encrypt/decrypt already return Result — return their value directly
        // rather than re-wrapping in another runCatching, which would double-
        // catch (and previously also caught CancellationException, a coroutine
        // hazard if any caller wraps `run` in a `launch { }`).
        return if (isEncrypt) {
            encrypt(algorithm, keyHex, ivHex, dataHex, cipherMode, Padding.NO_PADDING, x952)
        } else {
            decrypt(algorithm, keyHex, ivHex, dataHex, cipherMode, Padding.NO_PADDING, x952)
        }
    }

    internal fun encrypt(
        algorithm: Algorithm,
        keyHex: String,
        ivHex: String,
        dataHex: String,
        mode: CipherMode,
        padding: Padding,
        x952: Boolean = false,
    ): Result<String> = runCatching {
        val key = parseHex(keyHex, "key")
        requireKeyMatchesTdesVariant(algorithm, key, x952)
        val data = parseHex(dataHex, "data")
        val iv = parseIv(ivHex)
        val ct = encryptBytes(algorithm, key, data, mode, padding, iv)
        Hex.encode(ct, uppercase = true)
    }

    internal fun decrypt(
        algorithm: Algorithm,
        keyHex: String,
        ivHex: String,
        dataHex: String,
        mode: CipherMode,
        padding: Padding,
        x952: Boolean = false,
    ): Result<String> = runCatching {
        val key = parseHex(keyHex, "key")
        requireKeyMatchesTdesVariant(algorithm, key, x952)
        val data = parseHex(dataHex, "data")
        val iv = parseIv(ivHex)
        val pt = decryptBytes(algorithm, key, data, mode, padding, iv)
        Hex.encode(pt, uppercase = true)
    }

    internal fun parseAlgorithm(label: String): Algorithm = when (label) {
        "Single" -> Algorithm.DES
        "Triple" -> Algorithm.TDES
        "SM4" -> Algorithm.SM4
        "AES" -> Algorithm.AES
        else -> throw IllegalArgumentException("Unknown algorithm label: $label")
    }

    internal fun parseCipherMode(label: String): CipherMode = when (label) {
        // None is treated as raw single-block / ECB-no-padding pending
        // golden-vector verification against the legacy binary.
        "None", "ECB" -> CipherMode.ECB
        "CBC" -> CipherMode.CBC
        else -> throw IllegalArgumentException("Unknown cipher-mode label: $label")
    }

    internal fun parseOperation(label: String): Boolean = when (label) {
        "Encrypt" -> true
        "Decrypt" -> false
        else -> throw IllegalArgumentException("Unknown operation label: $label")
    }

    internal fun blockSizeBytes(algorithm: Algorithm): Int = when (algorithm) {
        Algorithm.DES, Algorithm.TDES -> 8
        Algorithm.AES, Algorithm.SM4 -> 16
    }

    private fun zeroIvHex(algorithm: Algorithm): String =
        "00".repeat(blockSizeBytes(algorithm))

    // The X9.52 checkbox is an explicit user assertion about the TDES keying
    // variant. Silently accepting a 16-byte key under X9.52 would let the
    // underlying `Tdes.encrypt` fall through to 2-key X9.19 semantics, which
    // is a correctness trap for a crypto tool.
    private fun requireKeyMatchesTdesVariant(algorithm: Algorithm, key: ByteArray, x952: Boolean) {
        if (algorithm != Algorithm.TDES) return
        if (x952) {
            require(key.size == 24) {
                "X9.52 requires a 24-byte (3-key) TDES key, got ${key.size}"
            }
        } else {
            require(key.size == 16) {
                "2-key TDES (X9.19) requires a 16-byte key — tick X9.52 for a 24-byte key"
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun encryptBytes(
        algorithm: Algorithm,
        key: ByteArray,
        data: ByteArray,
        mode: CipherMode,
        padding: Padding,
        iv: ByteArray?,
    ): ByteArray = when (algorithm) {
        Algorithm.AES -> Aes.encrypt(key, data, mode, padding, iv)
        Algorithm.DES -> Des.encrypt(key, data, mode, padding, iv)
        Algorithm.TDES -> Tdes.encrypt(key, data, mode, padding, iv)
        Algorithm.SM4 -> Sm4.encrypt(key, data, mode, padding, iv)
    }

    @Suppress("DEPRECATION")
    private fun decryptBytes(
        algorithm: Algorithm,
        key: ByteArray,
        data: ByteArray,
        mode: CipherMode,
        padding: Padding,
        iv: ByteArray?,
    ): ByteArray = when (algorithm) {
        Algorithm.AES -> Aes.decrypt(key, data, mode, padding, iv)
        Algorithm.DES -> Des.decrypt(key, data, mode, padding, iv)
        Algorithm.TDES -> Tdes.decrypt(key, data, mode, padding, iv)
        Algorithm.SM4 -> Sm4.decrypt(key, data, mode, padding, iv)
    }

    private fun parseHex(raw: String, field: String): ByteArray = try {
        Hex.decode(raw)
    } catch (e: IllegalArgumentException) {
        throw IllegalArgumentException("$field: ${e.message}", e)
    }

    private fun parseIv(raw: String): ByteArray? =
        if (raw.isBlank()) null else parseHex(raw, "IV")
}
