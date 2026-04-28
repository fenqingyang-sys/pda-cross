package cross.pda.app.nac

import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Best-effort detection of the machine's primary LAN IPv4 address.
 *
 * Used by the NAC page to populate the HOST footer field so the operator
 * can read off the address and dial the POS terminal at it. The value is
 * informational only — the listen socket binds to 0.0.0.0 regardless.
 *
 * Why not [java.net.InetAddress.getLocalHost]? On macOS / Linux it
 * commonly resolves the configured hostname to 127.0.0.1.
 *
 * Why not the "UDP-connect to 8.8.8.8" trick? Proxy / VPN tools
 * (ClashX, Surge, Tailscale, corporate VPNs) install a `utun*` interface
 * that becomes the default route. The trick then returns the tunnel IP
 * (e.g. 198.18.0.1) instead of the user's actual Wi-Fi address.
 *
 * Strategy: enumerate live interfaces, drop ones whose names match known
 * virtual / tunnel / bridge / wireless-helper prefixes, keep only those
 * whose names look like physical NICs (`en*`, `eth*`, `wlan*`), then
 * prefer RFC1918 site-local IPv4. Falls back to a relaxed pass (any
 * non-skipped interface) and finally to `"0.0.0.0"`.
 */
internal fun detectLocalIpv4(): String =
    runCatching {
        val candidates = collectIpv4Candidates()
        candidates.firstOrNull { it.isPhysicalNic && it.isSiteLocal }?.address
            ?: candidates.firstOrNull { it.isPhysicalNic }?.address
            ?: candidates.firstOrNull { it.isSiteLocal }?.address
            ?: candidates.firstOrNull()?.address
            ?: FALLBACK_IPV4
    }.getOrDefault(FALLBACK_IPV4)

private data class Candidate(
    val interfaceName: String,
    val address: String,
    val isPhysicalNic: Boolean,
    val isSiteLocal: Boolean,
)

private fun collectIpv4Candidates(): List<Candidate> {
    val ifaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
    val out = mutableListOf<Candidate>()
    for (iface in ifaces) {
        val up = runCatching { iface.isUp && !iface.isLoopback && !iface.isVirtual }
            .getOrDefault(false)
        if (!up) continue
        val name = iface.name.lowercase()
        if (SKIP_PREFIXES.any { name.startsWith(it) }) continue
        val isPhysical = PHYSICAL_PREFIXES.any { name.startsWith(it) }
        for (addr in iface.inetAddresses) {
            if (addr !is Inet4Address) continue
            if (addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isAnyLocalAddress) continue
            out += Candidate(
                interfaceName = name,
                address = addr.hostAddress,
                isPhysicalNic = isPhysical,
                isSiteLocal = addr.isSiteLocalAddress,
            )
        }
    }
    return out
}

private const val FALLBACK_IPV4 = "0.0.0.0"

// macOS / Linux virtual interface name prefixes that should never be
// reported as the machine's "current network IP". Keep ordering loose;
// `startsWith` makes membership cheap.
//
// - utun*    : VPN / proxy tunnels (Cisco, Tailscale, ClashX, Surge, …)
// - bridge*  : VM host-only / shared networks (Parallels, Docker, UTM)
// - vmnet* / vmenet* : VMware / Parallels host networks
// - awdl*    : Apple Wireless Direct Link (AirDrop, Continuity)
// - llw*     : Low-latency Wi-Fi peer service
// - anpi*    : Apple Network Privacy Interface
// - ap*      : SoftAP (personal hotspot)
// - gif* / stf* : IPv6-over-IPv4 transition tunnels
// - tun* / tap* : Generic Linux VPN tunnels
// - docker* / br-* / virbr* : Linux container / libvirt bridges
private val SKIP_PREFIXES = listOf(
    "utun", "bridge", "vmnet", "vmenet", "awdl", "llw", "anpi", "ap",
    "gif", "stf", "tun", "tap", "docker", "br-", "virbr",
)

// Physical-NIC name prefixes across BSD/macOS (en*) and Linux:
//   - eth*  : legacy Linux Ethernet (eth0)
//   - en*   : macOS / FreeBSD Ethernet+Wi-Fi, plus Linux predictable
//             names (enp0s3, eno1, ens33, …)
//   - wl*   : Linux Wi-Fi predictable names (wlp3s0, wlx*, wls*); also
//             matches any future "wlan*" variants. No known virtual
//             interface uses this prefix.
private val PHYSICAL_PREFIXES = listOf("en", "eth", "wl")
