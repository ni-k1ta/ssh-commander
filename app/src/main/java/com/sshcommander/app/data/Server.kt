package com.sshcommander.app.data

import com.sshcommander.app.tr
import org.json.JSONObject
import java.util.UUID

/**
 * Server: address, SSH login and Wake-on-LAN data. Commands refer to it by [Command.serverId]
 * and keep a copy of these fields (used by execution, widgets and the tile); when the server is saved,
 * the copy is updated in all its commands ([link]).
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
    /** Name for lists: the name if set, otherwise the IP or MAC. */
    val title: String get() = name.ifBlank { host.ifBlank { mac.uppercase().ifBlank { tr("Без адреса", "No address") } } }

    /** Line with the address and MAC under the name. */
    val details: String
        get() = listOfNotNull(
            host.takeIf { it.isNotBlank() }?.let { h ->
                (if (user.isNotBlank()) "$user@$h" else h) + if (sshPort != 22) ":$sshPort" else ""
            },
            mac.takeIf { it.isNotBlank() }?.uppercase(),
        ).joinToString(" · ").ifEmpty { tr("адрес не указан", "no address") }

    fun normalized() = copy(
        name = name.trim(),
        host = host.trim(),
        user = user.trim(),
        mac = mac.trim(),
        broadcast = broadcast.trim().ifEmpty { "255.255.255.255" },
    )

    /** Copies server data into a command. Leaves the command's name, type, script and waiting untouched. */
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

    /** A command that carries the server data, for SSH calls from the server editor. */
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

        /** Server data stored in the command itself (commands before v3.0 kept it themselves). */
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

        /** A group of commands of one server during migration. */
        private class Group(var server: Server, val existing: Boolean) {
            val members = mutableListOf<Int>()

            /** Same machine and same login (different users on one IP are different servers). */
            fun accepts(s: Server): Boolean = when {
                s.host.isNotBlank() -> server.host.equals(s.host, true) &&
                    (server.user.isBlank() || s.user.isBlank() || server.user == s.user)
                else -> s.mac.isNotBlank() && normMac(server.mac) == normMac(s.mac)
            }

            /** Fills a new group with missing data; an already saved server is never changed. */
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
         * Links commands to servers and updates the copy of their server's data in the commands.
         * Commands without a server (pre-v3.0 data, an old backup) get one:
         * a matching existing server or a new one built from their fields. Commands with one address
         * are merged: WoL gives the MAC and broadcast, SSH gives the user and login method.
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
            // a new WoL without an IP: if a server with an IP already has its MAC, it is the same machine
            groups.filter { !it.existing && it.server.host.isBlank() }.forEach { m ->
                groups.firstOrNull {
                    it !== m && it.server.host.isNotBlank() && it.server.mac.isNotBlank() &&
                        normMac(it.server.mac) == normMac(m.server.mac)
                }?.let { it.takeAll(m); groups.remove(m) }
            }
            // on first migration: a single WoL without an IP and a single server without a MAC are almost surely one machine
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
