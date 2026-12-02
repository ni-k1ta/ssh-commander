package com.sshcommander.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerInfoTest {
    private val wol = Command(
        name = "Включить", type = CommandType.WOL, mac = "AA:BB:CC:DD:EE:FF",
        broadcast = "192.168.1.255", host = "192.168.1.11", waitForBoot = true,
    )
    private val off = Command(
        name = "Выключить", type = CommandType.SSH, host = "192.168.1.11", user = "admin",
        authType = AuthType.KEY, script = "sudo poweroff", waitMode = WaitMode.SHUTDOWN,
    )

    @Test
    fun wolAndSshForSameHost_mergeIntoOneServer() {
        val s = ServerInfo.collect(listOf(wol, off)).single()
        assertEquals("192.168.1.11", s.host)
        assertEquals("admin", s.user)
        assertEquals(AuthType.KEY, s.authType)
        assertEquals("AA:BB:CC:DD:EE:FF", s.mac)
        assertEquals("192.168.1.255", s.broadcast)
        assertEquals("admin@192.168.1.11", s.label)
    }

    @Test
    fun prefill_singleServer_fillsServerFieldsOnly() {
        val template = Command(name = "Перезагрузить", type = CommandType.SSH, script = "sudo reboot")
        val c = ServerInfo.prefill(template, listOf(wol))
        assertEquals("192.168.1.11", c.host)
        assertEquals("AA:BB:CC:DD:EE:FF", c.mac)
        assertEquals("192.168.1.255", c.broadcast)
        assertEquals("Перезагрузить", c.name)
        assertEquals("sudo reboot", c.script)
        assertEquals(template.id, c.id)
        assertEquals(CommandType.SSH, c.type)
    }

    @Test
    fun prefill_severalServers_leavesTemplateAsIs() {
        val other = off.copy(id = "x", host = "10.0.0.5")
        val template = Command()
        assertEquals(template, ServerInfo.prefill(template, listOf(off, other)))
        assertEquals(2, ServerInfo.collect(listOf(off, other)).size)
    }

    @Test
    fun prefill_noCommands_leavesTemplateAsIs() {
        val template = Command()
        assertEquals(template, ServerInfo.prefill(template, emptyList()))
    }

    @Test
    fun wolWithoutIp_mergesWithTheOnlyServerWithoutMac() {
        val legacyWol = wol.copy(host = "", waitForBoot = false)
        val s = ServerInfo.collect(listOf(legacyWol, off)).single()
        assertEquals("192.168.1.11", s.host)
        assertEquals("AA:BB:CC:DD:EE:FF", s.mac)
        assertEquals("admin", s.user)
    }

    @Test
    fun matches_hidesSuggestionWhenAlreadyFilled() {
        val s = ServerInfo.collect(listOf(wol, off)).single()
        assertFalse(s.matches(Command()))
        assertTrue(s.matches(s.applyTo(Command(type = CommandType.SSH, script = "uptime"))))
    }

    @Test
    fun wolIpIsRemembered_evenWithoutWaitingOrMac() {
        val noWait = wol.copy(waitForBoot = false)
        assertEquals("192.168.1.11", ServerInfo.collect(listOf(noWait)).single().host)
        val noMac = wol.copy(mac = "", waitForBoot = false)
        val c = ServerInfo.prefill(Command(type = CommandType.SSH), listOf(noMac))
        assertEquals("192.168.1.11", c.host)
    }
}
