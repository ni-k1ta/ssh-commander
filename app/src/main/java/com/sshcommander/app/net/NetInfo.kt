package com.sshcommander.app.net

/** The phone's IPv4 subnet: which addresses to scan and what its broadcast is. */
data class Subnet(val address: Int, val prefix: Int) {
    private val mask: Int get() = if (prefix == 0) 0 else (-1 shl (32 - prefix))
    val network: Int get() = address and mask
    val broadcast: Int get() = network or mask.inv()

    val broadcastText: String get() = intToIp(broadcast)

    /**
     * Addresses to scan (excluding our own, the network and broadcast).
     * Networks that are too large (< /22) are not scanned entirely, only the /24 around the phone.
     */
    fun scanTargets(): List<String> {
        val s = if (prefix < 22) Subnet(address, 24) else this
        if (s.prefix >= 31) return emptyList()
        return ((s.network + 1) until s.broadcast).filter { it != address }.map(::intToIp)
    }

    companion object {
        fun parse(ip: String, prefix: Int): Subnet? = ipToInt(ip)?.let { Subnet(it, prefix.coerceIn(0, 32)) }
    }
}

fun ipToInt(ip: String): Int? {
    val p = ip.trim().split('.')
    if (p.size != 4) return null
    var r = 0
    for (x in p) {
        val v = x.toIntOrNull() ?: return null
        if (v !in 0..255) return null
        r = (r shl 8) or v
    }
    return r
}

/**
 * Whether an IPv4 address belongs to a local/private range (RFC 1918, link-local, loopback,
 * CGNAT 100.64/10 used by Tailscale and similar VPNs). Null for hostnames and incomplete input.
 */
fun isLocalIp(ip: String): Boolean? {
    val v = ipToInt(ip) ?: return null
    fun inNet(net: String, prefix: Int): Boolean {
        val mask = if (prefix == 0) 0 else -1 shl (32 - prefix)
        return (v and mask) == (ipToInt(net)!! and mask)
    }
    return inNet("10.0.0.0", 8) || inNet("172.16.0.0", 12) || inNet("192.168.0.0", 16) ||
        inNet("169.254.0.0", 16) || inNet("127.0.0.0", 8) || inNet("100.64.0.0", 10)
}

fun intToIp(v: Int): String = "${v ushr 24 and 255}.${v ushr 16 and 255}.${v ushr 8 and 255}.${v and 255}"

/** Server network data fetched over SSH: interface, MAC, broadcast. */
data class ServerNet(val iface: String, val mac: String, val broadcast: String?)

/**
 * Parses the output of [SERVER_NET_SCRIPT]: `ip -o -4 addr`, `ip -o link`, `ip -o -4 route show default`,
 * separated by a "---" line. The interface is found by the IP we connected to; if it is not found
 * (connected by name or through NAT), the default route's interface is used.
 */
object ServerNetParser {
    const val SERVER_NET_SCRIPT =
        "PATH=\$PATH:/sbin:/usr/sbin; ip -o -4 addr show; echo ---; ip -o link show; echo ---; ip -o -4 route show default"

    private val ADDR = Regex("^\\d+:\\s+(\\S+)\\s+inet\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)/(\\d+)(?:\\s+brd\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+))?")
    private val LINK = Regex("^\\d+:\\s+([^:@\\s]+)(?:@\\S+)?:.*link/ether\\s+([0-9a-fA-F:]{17})")
    private val ROUTE_DEV = Regex("\\bdev\\s+(\\S+)")

    fun parse(output: String, host: String): ServerNet? {
        val parts = output.split(Regex("^---\\s*$", RegexOption.MULTILINE))
        if (parts.size < 2) return null
        val addrs = parts[0].lines().mapNotNull { ADDR.find(it.trim())?.groupValues }
        val links = parts[1].lines().mapNotNull { LINK.find(it.trim())?.groupValues }
            .associate { it[1] to it[2].uppercase() }
        val defaultDev = parts.getOrNull(2)?.let { ROUTE_DEV.find(it)?.groupValues?.get(1) }

        val byIp = addrs.firstOrNull { it[2] == host.trim() }
        val iface = byIp?.get(1) ?: defaultDev ?: addrs.firstOrNull { it[1] in links }?.get(1) ?: return null
        val mac = links[iface] ?: return null
        val addr = byIp ?: addrs.firstOrNull { it[1] == iface }
        val brd = addr?.get(4)?.takeIf { it.isNotEmpty() }
            ?: addr?.let { Subnet.parse(it[2], it[3].toInt())?.broadcastText }
        return ServerNet(iface, mac, brd)
    }
}
