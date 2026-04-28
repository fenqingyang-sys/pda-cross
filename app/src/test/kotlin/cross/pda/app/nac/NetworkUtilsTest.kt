package cross.pda.app.nac

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldMatch
import java.net.NetworkInterface

/**
 * `detectLocalIpv4()` walks live OS network interfaces, so we can't pin
 * an exact value in CI. Instead we assert it returns a syntactically
 * valid IPv4 dotted-quad — either a real LAN address or the documented
 * `"0.0.0.0"` fallback.
 *
 * The `addressFromPhysicalNic` test cross-checks against the live
 * interface table to catch the historical regression where a Parallels
 * `bridge101` IP (10.37.x.x) or a `utun*` proxy tunnel IP shadowed the
 * Wi-Fi `en0` address.
 */
class NetworkUtilsTest : StringSpec({

    val ipv4Pattern = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

    "returns a dotted-quad IPv4 string" {
        val ip = detectLocalIpv4()
        ip shouldMatch ipv4Pattern
    }

    "each octet is in 0..255" {
        val ip = detectLocalIpv4()
        val match = ipv4Pattern.matchEntire(ip)!!
        match.groupValues.drop(1).forEach { octet ->
            (octet.toInt() in 0..255) shouldBe true
        }
    }

    "result is not loopback (or is the documented fallback)" {
        val ip = detectLocalIpv4()
        val isLoopback = ip.startsWith("127.")
        isLoopback shouldBe false
    }

    "result, when not the fallback, comes from a non-virtual physical NIC" {
        val ip = detectLocalIpv4()
        // Skip the assertion on environments where we deliberately
        // returned the fallback (no usable interface in sandboxed CI).
        if (ip != "0.0.0.0") {
            val sourceName = NetworkInterface.getNetworkInterfaces()?.toList()
                .orEmpty()
                .firstOrNull { iface ->
                    iface.inetAddresses.toList().any { it.hostAddress == ip }
                }
                ?.name
                ?.lowercase()

            // Whichever interface owns the chosen IP must NOT be one of
            // the virtual / tunnel / bridge prefixes. Guards the
            // bridge101-vs-en0 regression.
            val virtualPrefixes = listOf(
                "utun", "bridge", "vmnet", "vmenet", "awdl", "llw", "anpi",
                "ap", "gif", "stf", "tun", "tap", "docker", "br-", "virbr",
            )
            val isVirtual = sourceName != null &&
                virtualPrefixes.any { sourceName.startsWith(it) }
            isVirtual shouldBe false
        }
    }
})
