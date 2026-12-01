package com.sshcommander.app.data

import com.sshcommander.app.power.HostProber
import com.sshcommander.app.power.PowerAction
import com.sshcommander.app.power.Probe

/** Состояние сервера для индикатора и переключателя. */
enum class HostState { ONLINE, OFFLINE, UNKNOWN }

/**
 * «Переключатель» сервера: пара команд «включить» (WoL с ожиданием) и «выключить» для одного адреса.
 * Тап по виджету/плитке проверяет, в сети ли сервер, и предлагает нужное действие.
 */
data class ServerToggle(val host: String, val wake: Command?, val shutdown: Command?, val port: Int) {
    val label: String get() = host

    /** Какое действие предложить для текущего состояния. */
    fun actionFor(state: HostState): Command? = when (state) {
        HostState.ONLINE -> shutdown
        HostState.OFFLINE -> wake
        HostState.UNKNOWN -> null
    }

    companion object {
        /** Все серверы, у которых есть хотя бы включение или выключение — в порядке списка команд. */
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
 * Быстрая проверка «в сети ли сервер» (~1–3 с): ping, при его отсутствии — открыт ли SSH-порт
 * (ICMP может быть закрыт файрволом), затем ещё один ping. Нет сети у телефона → UNKNOWN.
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
