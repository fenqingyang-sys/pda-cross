package cross.pda.nac.log

/**
 * Stderr diagnostic helper. Tagged with `[NAC-DIAG]` for easy grep.
 *
 * Off by default. Three ways to enable, listed by precedence:
 *  1. UI toggle — call [setEnabled] from the NAC page's "Diag" chip.
 *     This is the recommended path for operators since it does not
 *     require restarting the app.
 *  2. Env var `NAC_DIAG=1` — picked up at JVM start. Useful when
 *     launching from CI / a wrapper script.
 *  3. System property `-Dnac.diag=1` — same as env var, gradle-friendly.
 *
 * The runtime flag is volatile so toggling from the UI thread is
 * immediately visible to TCP worker threads emitting log lines.
 */
object NacDiag {
    @Volatile
    private var enabled: Boolean =
        System.getenv("NAC_DIAG") == "1" || System.getProperty("nac.diag") == "1"

    fun setEnabled(value: Boolean) {
        enabled = value
    }

    fun isEnabled(): Boolean = enabled

    fun log(area: String, message: String) {
        if (!enabled) return
        System.err.println("[NAC-DIAG] $area | $message")
    }

    fun hex(bytes: ByteArray, max: Int = 256): String {
        val n = minOf(bytes.size, max)
        val sb = StringBuilder(n * 2 + 8)
        for (i in 0 until n) sb.append("%02X".format(bytes[i].toInt() and 0xFF))
        if (bytes.size > max) sb.append("..(+${bytes.size - max}B)")
        return sb.toString()
    }
}
