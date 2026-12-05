package com.sshcommander.app.data

import com.sshcommander.app.power.HostProber
import com.sshcommander.app.power.PowerAction
import com.sshcommander.app.power.Probe

/** Server state for the indicator and the toggle. */
enum class HostState { ONLINE, OFFLINE, UNKNOWN }

/**
 * Server "toggle": a pair of commands, "power on" (WoL with waiting) and "shut down", for one address.
 * A tap on the widget/tile checks whether the server is online and offers the right action.
 */
data class ServerToggle(val host: String, val wake: Command?, val shutdown: Command?, val port: Int) {
    val label: String get() = host

    /** Which action to offer for the current state. */
    fun actionFor(state: HostState): Command? = when (state) {
        HostState.ONLINE -> shutdown
        HostState.OFFLINE -> wake
        HostState.UNKNOWN -> null
    }

    companion object {
        /** All servers that have at least a power-on or a shutdown, in command list order. */
        fun collect(commands: List<Command>): List<ServerToggle> {
            val hosts = LinkedHashMap<String, MutableList<Command>>()
            commands.forEach { c -> c.statusHost?.let { hosts.getOrPut(it.lowercase()) { mutableListOf() }.add(c) } }
            return hosts.values.mapNotNull { list ->
                val wake = list.firstOrNull { it.powerAction == PowerAction.WAKE }
                val off = list.firstOrNull { it.powerAction == PowerAction.SHUTDOWN }
                if (wake == null && off == null) return@mapNotNull null
                val port = (off ?: list.firstOrNull { it.type == CommandType.SSH } ?: wake!!).sshPort
                ServerToggle(list.first().statusHost!!, wake, off, port)
            }
        }

        fun find(commands: List<Command>, host: String) = collect(commands).firstOrNull { it.host.equals(host, true) }
    }
}

/**
 * Quick "is the server online" check (~1–3 s): ping, if no reply, whether the SSH port is open
 * (ICMP may be blocked by a firewall), then one more ping. No network on the phone → UNKNOWN.
 */
suspend fun probeHostState(prober: HostProber, host: String, port: Int): HostState {
    val first = prober.ping(host)
    if (first == Probe.UP) return HostState.ONLINE
    if (prober.tcpOpen(host, port)) return HostState.ONLINE
    return when (val second = prober.ping(host)) {
        Probe.UP -> HostState.ONLINE
        Probe.DOWN -> if (first == Probe.DOWN) HostState.OFFLINE else HostState.UNKNOWN
        Probe.UNKNOWN -> HostState.UNKNOWN
    }
}
