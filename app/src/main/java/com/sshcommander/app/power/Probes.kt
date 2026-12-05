package com.sshcommander.app.power

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

/** Host reachability check. Replaceable: tests substitute a fake. */
interface HostProber {
    /** ICMP check: whether the host answers at all. Should take about a second. */
    suspend fun ping(host: String): Probe

    /** Whether a TCP port is open (for "SSH available"). */
    suspend fun tcpOpen(host: String, port: Int): Boolean
}

/**
 * Real check through the system `ping` utility (ProcessBuilder).
 *
 * Why this and not InetAddress.isReachable():
 *  - without root, isReachable on many firmwares cannot send ICMP and silently falls back
 *    to a TCP connection to port 7 (echo). Then "unreachable" only means "port 7 is closed",
 *    and a powered-off host is indistinguishable from a powered-on one with a firewall, which is unacceptable here;
 *  - it cannot tell "no reply" from "the phone has no network": both give false;
 *  - the system /system/bin/ping (iputils) exists on all Android versions, works without root
 *    (via ICMP datagram sockets / setuid) and has unambiguous exit codes:
 *      0: reply received (UP), 1: no reply (DOWN), other: error (UNKNOWN: no network, etc.).
 *    UNKNOWN is not counted as "did not answer", so losing Wi-Fi on the phone
 *    never turns into a false "server is off".
 */
class SystemPingProber(
    private val pingBinary: String = "ping",
    private val pingTimeoutSec: Int = 1,
    private val tcpTimeoutMs: Int = 1000,
) : HostProber {

    override suspend fun ping(host: String): Probe = runInterruptible(Dispatchers.IO) {
        val process = try {
            ProcessBuilder(pingBinary, "-c", "1", "-W", pingTimeoutSec.toString(), host)
                .redirectErrorStream(true)
                .start()
        } catch (e: Exception) {
            return@runInterruptible Probe.UNKNOWN
        }
        try {
            // the output is not needed, but the buffer must be drained so the process does not block on write
            Thread { runCatching { process.inputStream.use { it.readBytes() } } }.start()
            if (!process.waitFor(pingTimeoutSec + 2L, TimeUnit.SECONDS)) return@runInterruptible Probe.UNKNOWN
            when (process.exitValue()) {
                0 -> Probe.UP
                1 -> Probe.DOWN
                else -> Probe.UNKNOWN
            }
        } finally {
            process.destroy()
        }
    }

    override suspend fun tcpOpen(host: String, port: Int): Boolean = runInterruptible(Dispatchers.IO) {
        try {
            Socket().use { it.connect(InetSocketAddress(host, port), tcpTimeoutMs) }
            true
        } catch (e: Exception) {
            false
        }
    }
}
