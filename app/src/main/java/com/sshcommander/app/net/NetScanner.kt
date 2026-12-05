package com.sshcommander.app.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

/**
 * Finding SSH servers on the local network: tries every address of the phone's subnet
 * on port 22. It looks for SSH specifically (not "all devices") so that the list shows
 * machines that can be controlled. Along with the address it reads the SSH banner
 * (e.g. "OpenSSH_9.6p1 Ubuntu") and the host name from reverse DNS.
 *
 * The scanner cannot learn the MAC: since Android 10 the ARP table is closed to apps. The MAC is read
 * from the server itself over SSH (the "Get from the server" button).
 */
object NetScanner {
    data class Found(val ip: String, val port: Int, val banner: String?, val hostname: String?)

    /** Subnet of the phone's current (Wi-Fi/Ethernet) network. */
    fun currentSubnet(ctx: Context): Subnet? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
        val net = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(net)
        if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        ) return null
        val la = cm.getLinkProperties(net)?.linkAddresses?.firstOrNull { it.address is Inet4Address } ?: return null
        return Subnet.parse(la.address.hostAddress ?: return null, la.prefixLength)
    }

    suspend fun scan(
        subnet: Subnet,
        port: Int = 22,
        timeoutMs: Int = 400,
        parallel: Int = 64,
        onProgress: (done: Int, total: Int) -> Unit,
        onFound: (Found) -> Unit,
    ) = coroutineScope {
        val targets = subnet.scanTargets()
        val done = AtomicInteger()
        val sem = Semaphore(parallel)
        targets.map { ip ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    val banner = probe(ip, port, timeoutMs)
                    onProgress(done.incrementAndGet(), targets.size)
                    if (banner != null) {
                        val name = withTimeoutOrNull(1500) { reverseName(ip) }
                        onFound(Found(ip, port, banner.ifEmpty { null }, name))
                    }
                }
            }
        }.awaitAll()
    }

    /** null: the port is closed; "": open, but no banner arrived. */
    private fun probe(ip: String, port: Int, timeoutMs: Int): String? = try {
        Socket().use { s ->
            s.connect(InetSocketAddress(ip, port), timeoutMs)
            s.soTimeout = 800
            try {
                val buf = ByteArray(256)
                val n = s.getInputStream().read(buf)
                if (n > 0) String(buf, 0, n, Charsets.US_ASCII).lineSequence().first().trim()
                    .removePrefix("SSH-2.0-").take(60) else ""
            } catch (_: Exception) { "" }
        }
    } catch (_: Exception) {
        null
    }

    private suspend fun reverseName(ip: String): String? = withContext(Dispatchers.IO) {
        runCatching { InetAddress.getByName(ip).canonicalHostName }.getOrNull()?.takeIf { it != ip }
    }
}
