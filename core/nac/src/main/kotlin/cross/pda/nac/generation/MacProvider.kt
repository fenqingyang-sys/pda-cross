package cross.pda.nac.generation

/**
 * Abstracts MAC computation so [BitDataGenerator] stays free of any
 * crypto dependency. Wave 4 will supply a real implementation wired
 * to `t_ackey` / the MAC pages (reports/07); tests supply a
 * deterministic fake.
 */
fun interface MacProvider {
    /**
     * Compute a MAC over [data] and return the MAC bytes that should be
     * placed into the corresponding ISO 8583 bit (conventionally bit 64
     * or 128 — see reports/12 §5.8 / §7).
     */
    fun compute(data: ByteArray): ByteArray
}
