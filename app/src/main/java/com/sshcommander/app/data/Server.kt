package com.sshcommander.app.data

import org.json.JSONObject
import java.util.UUID

/**
 * Сервер: адрес, вход по SSH и данные для Wake-on-LAN. Команды ссылаются на него по [Command.serverId]
 * и хранят копию этих полей (её используют выполнение, виджеты и плитка) — при сохранении сервера
 * копия обновляется во всех его командах ([link]).
 */
data class Server(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val host: String = "",
    val sshPort: Int = 22,
    val user: String = "",
    val authType: AuthType = AuthType.PASSWORD,
    val password: String = "",
    val sudoWithPassword: Boolean = false,
    val sudoPassword: String = "",
    val mac: String = "",
    val broadcast: String = "255.255.255.255",
    val wolPort: Int = 9,
) {
    /** Название для списков: имя, если задано, иначе IP или MAC. */
    val title: String get() = name.ifBlank { host.ifBlank { mac.uppercase().ifBlank { "Без адреса" } } }

    /** Строка с адресом и MAC под названием. */
    val details: String
        get() = listOfNotNull(
            host.takeIf { it.isNotBlank() }?.let { h ->
                (if (user.isNotBlank()) "$user@$h" else h) + if (sshPort != 22) ":$sshPort" else ""
            },
            mac.takeIf { it.isNotBlank() }?.uppercase(),
        ).joinToString(" · ").ifEmpty { "адрес не указан" }

    fun normalized() = copy(
        name = name.trim(),
        host = host.trim(),
        user = user.trim(),
        mac = mac.trim(),
        broadcast = broadcast.trim().ifEmpty { "255.255.255.255" },
    )

    /** Копирует данные сервера в команду. Название, тип, скрипт и ожидание команды не трогает. */
    fun applyTo(c: Command): Command = c.copy(
        serverId = id,
        host = host, sshPort = sshPort,
        user = user, authType = authType, password = password,
        sudoWithPassword = sudoWithPassword, sudoPassword = sudoPassword,
        mac = mac, broadcast = broadcast, wolPort = wolPort,
    )

    fun switchedToKey() = copy(
        authType = AuthType.KEY,
        password = "",
        sudoPassword = if (sudoWithPassword && sudoPassword.isEmpty()) password else sudoPassword,
    )

    /** Команда-«носитель» данных сервера — для SSH-вызовов из редактора сервера. */
    fun asSshCommand(script: String = "") = applyTo(Command(type = CommandType.SSH, script = script))

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("host", host)
        put("sshPort", sshPort)
        put("user", user)
        put("authType", authType.name)
        put("password", password)
        put("sudoWithPassword", sudoWithPassword)
        put("sudoPassword", sudoPassword)
        put("mac", mac)
        put("broadcast", broadcast)
        put("wolPort", wolPort)
    }

    companion object {
        fun fromJson(o: JSONObject) = Server(
            id = o.optString("id").ifEmpty { UUID.randomUUID().toString() },
            name = o.optString("name"),
            host = o.optString("host"),
            sshPort = o.optInt("sshPort", 22),
            user = o.optString("user"),
            authType = AuthType.entries.firstOrNull { it.name == o.optString("authType") } ?: AuthType.PASSWORD,
            password = o.optString("password"),
            sudoWithPassword = o.optBoolean("sudoWithPassword", false),
            sudoPassword = o.optString("sudoPassword"),
            mac = o.optString("mac"),
            broadcast = o.optString("broadcast", "255.255.255.255"),
            wolPort = o.optInt("wolPort", 9),
        )

        /** Данные сервера, записанные в самой команде (команды до v3.0 хранили их сами). */
        private fun from(c: Command): Server? {
            val n = c.normalized()
            if (n.host.isBlank() && n.mac.isBlank()) return null
            val ssh = n.type == CommandType.SSH
            return Server(
                host = n.host, sshPort = n.sshPort,
                user = if (ssh) n.user else "",
                authType = if (ssh) n.authType else AuthType.PASSWORD,
                password = if (ssh) n.password else "",
                sudoWithPassword = ssh && n.sudoWithPassword,
                sudoPassword = if (ssh) n.sudoPassword else "",
                mac = if (ssh) "" else n.mac,
                broadcast = if (ssh) "255.255.255.255" else n.broadcast,
                wolPort = if (ssh) 9 else n.wolPort,
            )
        }

        private fun normMac(mac: String) = mac.filter { it.isLetterOrDigit() }.lowercase()

        /** Группа команд одного сервера при миграции. */
        private class Group(var server: Server, val existing: Boolean) {
            val members = mutableListOf<Int>()

            /** Та же машина и тот же вход (разные пользователи на одном IP — разные серверы). */
            fun accepts(s: Server): Boolean = when {
                s.host.isNotBlank() -> server.host.equals(s.host, true) &&
                    (server.user.isBlank() || s.user.isBlank() || server.user == s.user)
                else -> s.mac.isNotBlank() && normMac(server.mac) == normMac(s.mac)
            }

            /** Дополняет новую группу недостающими данными; уже сохранённый сервер не меняется. */
            fun absorb(s: Server) {
                if (existing) return
                val g = server
                val ssh = if (g.user.isBlank() && s.user.isNotBlank()) s else g
                val wol = if (g.mac.isBlank() && s.mac.isNotBlank()) s else g
                server = g.copy(
                    host = g.host.ifBlank { s.host },
                    sshPort = if (g.host.isBlank()) s.sshPort else ssh.sshPort,
                    user = ssh.user, authType = ssh.authType, password = ssh.password,
                    sudoWithPassword = ssh.sudoWithPassword, sudoPassword = ssh.sudoPassword,
                    mac = wol.mac, broadcast = wol.broadcast, wolPort = wol.wolPort,
                )
            }

            fun takeAll(o: Group) {
                absorb(o.server)
                members += o.members
            }
        }

        /**
         * Связывает команды с серверами и обновляет в командах копию данных их сервера.
         * Команды без сервера (данные до v3.0, старая резервная копия) получают сервер:
         * подходящий существующий или новый, собранный из их полей. Команды с одним адресом
         * объединяются: WoL даёт MAC и broadcast, SSH — пользователя и способ входа.
         */
        fun link(servers: List<Server>, commands: List<Command>): Pair<List<Server>, List<Command>> {
            val groups = servers.map { Group(it, existing = true) }.toMutableList()
            val byId = groups.associateBy { it.server.id }
            commands.forEachIndexed { i, c ->
                val linked = byId[c.serverId]
                if (linked != null) {
                    linked.members += i
                    return@forEachIndexed
                }
                val s = from(c) ?: return@forEachIndexed
                val g = groups.firstOrNull { it.accepts(s) } ?: Group(s, existing = false).also { groups += it }
                g.absorb(s)
                g.members += i
            }
            // новый WoL без IP: если его MAC уже есть у сервера с IP — это он же
            groups.filter { !it.existing && it.server.host.isBlank() }.forEach { m ->
                groups.firstOrNull {
                    it !== m && it.server.host.isNotBlank() && it.server.mac.isNotBlank() &&
                        normMac(it.server.mac) == normMac(m.server.mac)
                }?.let { it.takeAll(m); groups.remove(m) }
            }
            // при первом переходе: единственный WoL без IP и единственный сервер без MAC — почти наверняка одна машина
            if (servers.isEmpty()) {
                val macOnly = groups.filter { it.server.host.isBlank() }
                val noMac = groups.filter { it.server.host.isNotBlank() && it.server.mac.isBlank() }
                if (macOnly.size == 1 && noMac.size == 1) {
                    noMac[0].takeAll(macOnly[0])
                    groups.remove(macOnly[0])
                }
            }
            val owner = HashMap<Int, Server>()
            groups.forEach { g -> g.members.forEach { owner[it] = g.server } }
            return groups.map { it.server } to
                commands.mapIndexed { i, c -> owner[i]?.applyTo(c) ?: c.copy(serverId = "") }
        }
    }
}
