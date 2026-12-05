package com.sshcommander.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerTest {
    // commands in the pre-v3.0 format: server data stored in the commands themselves, no serverId
    private val wol = Command(
        name = "Включить", type = CommandType.WOL, mac = "AA:BB:CC:DD:EE:FF",
        broadcast = "192.168.1.255", host = "192.168.1.11", waitForBoot = true,
    )
    private val off = Command(
        name = "Выключить", type = CommandType.SSH, host = "192.168.1.11", user = "admin",
        authType = AuthType.KEY, script = "sudo poweroff", waitMode = WaitMode.SHUTDOWN,
    )

    @Test
    fun migration_wolAndSshForSameHost_becomeOneServer() {
        val (servers, commands) = Server.link(emptyList(), listOf(wol, off))
        val s = servers.single()
        assertEquals("192.168.1.11", s.host)
        assertEquals("admin", s.user)
        assertEquals(AuthType.KEY, s.authType)
        assertEquals("AA:BB:CC:DD:EE:FF", s.mac)
        assertEquals("192.168.1.255", s.broadcast)
        assertTrue(commands.all { it.serverId == s.id })
        // server data is copied into the commands; the commands' own fields are untouched
        assertEquals("AA:BB:CC:DD:EE:FF", commands[1].mac)
        assertEquals("sudo poweroff", commands[1].script)
        assertEquals(WaitMode.SHUTDOWN, commands[1].waitMode)
    }

    @Test
    fun migration_wolIpIsKept_evenWithoutWaiting() {
        val (servers, _) = Server.link(emptyList(), listOf(wol.copy(waitForBoot = false)))
        assertEquals("192.168.1.11", servers.single().host)
    }

    @Test
    fun migration_wolWithoutIp_mergesWithTheOnlyServerWithoutMac() {
        val (servers, commands) = Server.link(emptyList(), listOf(wol.copy(host = "", waitForBoot = false), off))
        val s = servers.single()
        assertEquals("192.168.1.11", s.host)
        assertEquals("AA:BB:CC:DD:EE:FF", s.mac)
        assertEquals("admin", s.user)
        assertEquals("192.168.1.11", commands[0].host)
    }

    @Test
    fun migration_differentUsersOnOneHost_areDifferentServers() {
        val other = off.copy(id = "x", user = "root")
        val (servers, commands) = Server.link(emptyList(), listOf(off, other))
        assertEquals(2, servers.size)
        assertNotEquals(commands[0].serverId, commands[1].serverId)
        assertEquals("root", commands[1].user)
    }

    @Test
    fun migration_differentHosts_areDifferentServers() {
        val (servers, _) = Server.link(emptyList(), listOf(off, off.copy(id = "x", host = "10.0.0.5")))
        assertEquals(2, servers.size)
    }

    @Test
    fun link_serverChangesArePropagatedToItsCommands() {
        val (servers, commands) = Server.link(emptyList(), listOf(wol, off))
        val changed = servers.single().copy(host = "192.168.1.50", user = "nik")
        val (s2, c2) = Server.link(listOf(changed), commands)
        assertEquals(listOf(changed), s2)
        assertTrue(c2.all { it.host == "192.168.1.50" && it.user == "nik" })
    }

    @Test
    fun link_isStable() {
        val first = Server.link(emptyList(), listOf(wol, off))
        assertEquals(first, Server.link(first.first, first.second))
    }

    @Test
    fun link_oldBackupCommand_joinsExistingServer() {
        val (servers, _) = Server.link(emptyList(), listOf(off))
        val imported = off.copy(id = "new", name = "Перезагрузить", script = "sudo reboot")
        val (s2, c2) = Server.link(servers, listOf(imported))
        assertEquals(servers, s2)
        assertEquals(servers.single().id, c2.single().serverId)
    }

    @Test
    fun link_commandOfDeletedServer_withoutAddress_staysUnlinked() {
        val c = Command(name = "x", type = CommandType.SSH, serverId = "gone")
        val (servers, commands) = Server.link(emptyList(), listOf(c))
        assertTrue(servers.isEmpty())
        assertEquals("", commands.single().serverId)
    }

    @Test
    fun json_roundTrip() {
        val s = Server(name = "Дом", host = "192.168.1.11", user = "a", mac = "AA:BB:CC:DD:EE:FF", sudoWithPassword = true, sudoPassword = "p")
        assertEquals(s, Server.fromJson(s.toJson()))
        val c = s.applyTo(Command(name = "x"))
        assertEquals(c, Command.fromJson(c.toJson()))
    }
}
