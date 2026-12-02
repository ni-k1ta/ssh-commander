package com.sshcommander.app.data

/**
 * Данные сервера, собранные из уже сохранённых команд, — чтобы не вводить IP, пользователя,
 * MAC и т. д. заново для каждой новой команды.
 *
 * Отдельно не хранится: источник правды — сами команды. Команды с одним адресом сервера
 * объединяются (WoL даёт MAC и broadcast, SSH — пользователя и способ входа).
 */
data class ServerInfo(
    val host: String = "",
    val sshPort: Int = 22,
    val user: String = "",
    val authType: AuthType = AuthType.PASSWORD,
    val password: String = "",
    val sudoWithPassword: Boolean = false,
    val sudoPassword: String = "",
    val mac: String = "",
    val broadcast: String = "",
    val wolPort: Int = 9,
) {
    val label: String
        get() = when {
            host.isNotBlank() && user.isNotBlank() -> "$user@$host" + if (sshPort != 22) ":$sshPort" else ""
            host.isNotBlank() -> host
            else -> mac.uppercase()
        }

    /** Подставляет данные сервера в команду; название, тип, скрипт и прочее не трогает. */
    fun applyTo(c: Command): Command = c.copy(
        host = host.ifBlank { c.host },
        sshPort = if (host.isNotBlank()) sshPort else c.sshPort,
        user = user.ifBlank { c.user },
        authType = if (user.isNotBlank()) authType else c.authType,
        password = if (user.isNotBlank()) password else c.password,
        sudoWithPassword = if (user.isNotBlank()) sudoWithPassword else c.sudoWithPassword,
        sudoPassword = if (user.isNotBlank()) sudoPassword else c.sudoPassword,
        mac = mac.ifBlank { c.mac },
        broadcast = broadcast.ifBlank { c.broadcast },
        wolPort = if (mac.isNotBlank()) wolPort else c.wolPort,
    )

    /** Совпадают ли уже данные сервера в команде (тогда подсказку не показываем). */
    fun matches(c: Command): Boolean = applyTo(c) == c

    private val hasSsh get() = user.isNotBlank()
    private val hasWol get() = mac.isNotBlank()

    private fun mergedWith(o: ServerInfo): ServerInfo {
        val ssh = if (hasSsh) this else o
        val wol = if (hasWol) this else o
        return ServerInfo(
            host = host.ifBlank { o.host },
            sshPort = if (host.isNotBlank()) sshPort else o.sshPort,
            user = ssh.user, authType = ssh.authType, password = ssh.password,
            sudoWithPassword = ssh.sudoWithPassword, sudoPassword = ssh.sudoPassword,
            mac = wol.mac, broadcast = wol.broadcast, wolPort = wol.wolPort,
        )
    }

    companion object {
        private fun of(c: Command): ServerInfo? {
            val n = c.normalized()
            return when (n.type) {
                CommandType.SSH -> if (n.host.isBlank()) null else ServerInfo(
                    host = n.host, sshPort = n.sshPort, user = n.user, authType = n.authType,
                    password = n.password, sudoWithPassword = n.sudoWithPassword, sudoPassword = n.sudoPassword,
                )
                // IP запоминаем, даже если ожидание включения выключено или MAC ещё не введён
                CommandType.WOL -> if (n.mac.isBlank() && n.host.isBlank()) null else ServerInfo(
                    host = n.host, sshPort = n.sshPort,
                    mac = n.mac, broadcast = n.broadcast, wolPort = n.wolPort,
                )
            }
        }

        private fun normMac(mac: String) = mac.filter { it.isLetterOrDigit() }.lowercase()

        /** Все известные серверы — в порядке команд в списке, без повторов. */
        fun collect(commands: List<Command>): List<ServerInfo> {
            val byHost = LinkedHashMap<String, ServerInfo>()
            val macOnly = LinkedHashMap<String, ServerInfo>()
            for (s in commands.mapNotNull(::of)) {
                if (s.host.isNotBlank()) {
                    val k = s.host.lowercase()
                    byHost[k] = byHost[k]?.mergedWith(s) ?: s
                } else {
                    val k = normMac(s.mac)
                    if (k !in macOnly) macOnly[k] = s
                }
            }
            // WoL без IP: если его MAC уже известен у какого-то сервера — это он же
            macOnly.keys.removeAll { k -> byHost.values.any { normMac(it.mac) == k } }
            // единственный WoL без IP и единственный сервер без MAC — почти наверняка одна машина
            val noMac = byHost.filterValues { !it.hasWol }
            if (macOnly.size == 1 && noMac.size == 1) {
                val (k, s) = noMac.entries.first()
                byHost[k] = s.mergedWith(macOnly.values.first())
                macOnly.clear()
            }
            return byHost.values + macOnly.values
        }

        /** Для новой команды: если сервер ровно один — сразу подставляем его данные. */
        fun prefill(template: Command, commands: List<Command>): Command =
            collect(commands).singleOrNull()?.applyTo(template) ?: template
    }
}
