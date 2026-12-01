package com.sshcommander.app.data

import com.sshcommander.app.power.PowerAction
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DataTest {
    private val wake = Command(id = "w", name = "Вкл", type = CommandType.WOL, mac = "AA:BB:CC:DD:EE:FF", host = "192.168.1.11")
    private val off = Command(
        id = "o", name = "Выкл", host = "192.168.1.11", user = "admin", password = "secret",
        script = "sudo poweroff", waitMode = WaitMode.SHUTDOWN, confirmRun = true,
    )

    // ───── миграция формата ─────

    @Test
    fun migration_v10_poweroffGetsShutdownWaitAndConfirm() {
        val c = Command.fromJson(JSONObject().put("type", "SSH").put("script", "sudo systemctl poweroff"))
        assertEquals(WaitMode.SHUTDOWN, c.waitMode)
        assertTrue(c.confirmRun)
        assertEquals(PowerAction.SHUTDOWN, c.powerAction)
    }

    @Test
    fun migration_v11_booleanFlag() {
        val on = Command.fromJson(JSONObject().put("type", "SSH").put("script", "x").put("waitForShutdown", true))
        assertEquals(WaitMode.SHUTDOWN, on.waitMode)
        val offFlag = Command.fromJson(JSONObject().put("type", "SSH").put("script", "sudo poweroff").put("waitForShutdown", false))
        assertEquals(WaitMode.NONE, offFlag.waitMode)
        assertFalse(offFlag.confirmRun)
    }

    @Test
    fun migration_otherCommandsUnchanged() {
        val c = Command.fromJson(JSONObject().put("type", "SSH").put("script", "uptime"))
        assertEquals(WaitMode.NONE, c.waitMode)
        assertFalse(c.confirmRun)
        assertNull(c.powerAction)
    }

    @Test
    fun json_roundTrip() {
        val c = off.copy(waitMode = WaitMode.REBOOT, bootTimeoutSec = 300)
        assertEquals(c, Command.fromJson(c.toJson()))
        assertEquals(PowerAction.REBOOT, c.powerAction)
    }

    @Test
    fun suggestedWaitMode() {
        assertEquals(WaitMode.SHUTDOWN, Command.suggestedWaitMode("sudo systemctl poweroff"))
        assertEquals(WaitMode.SHUTDOWN, Command.suggestedWaitMode("sudo shutdown -h now"))
        assertEquals(WaitMode.REBOOT, Command.suggestedWaitMode("sudo systemctl reboot"))
        assertEquals(WaitMode.REBOOT, Command.suggestedWaitMode("sudo shutdown -r now"))
        assertEquals(WaitMode.NONE, Command.suggestedWaitMode("uptime"))
    }

    // ───── переключатель ─────

    @Test
    fun toggle_pairsWakeAndShutdownByHost() {
        val t = ServerToggle.collect(listOf(wake, off, Command(id = "u", host = "192.168.1.11", script = "uptime"))).single()
        assertEquals("192.168.1.11", t.host)
        assertEquals(off, t.actionFor(HostState.ONLINE))
        assertEquals(wake, t.actionFor(HostState.OFFLINE))
        assertNull(t.actionFor(HostState.UNKNOWN))
    }

    @Test
    fun toggle_ignoresHostsWithoutPowerCommands() {
        assertTrue(ServerToggle.collect(listOf(Command(host = "10.0.0.1", script = "uptime"))).isEmpty())
    }

    // ───── резервная копия ─────

    private val content = Backup.Content(listOf(wake, off), SshKey("PRIVATE", "ssh-rsa AAA test"))

    @Test
    fun backup_plain_roundTrip() {
        val text = Backup.export(content, null)
        assertFalse(Backup.isEncrypted(text))
        assertEquals(content, Backup.import(text, null))
    }

    @Test
    fun backup_encrypted_roundTrip_andHidesSecrets() {
        val text = Backup.export(content, "pa55")
        assertTrue(Backup.isEncrypted(text))
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("PRIVATE"))
        assertEquals(content, Backup.import(text, "pa55"))
    }

    @Test
    fun backup_encrypted_needsCorrectPassword() {
        val text = Backup.export(content, "pa55")
        try { Backup.import(text, null); fail() } catch (_: Backup.NeedPasswordException) {}
        try { Backup.import(text, "wrong"); fail() } catch (_: Backup.WrongPasswordException) {}
    }

    @Test
    fun backup_rejectsForeignFiles() {
        try { Backup.import("{\"a\":1}", null); fail() } catch (_: Backup.BadFileException) {}
        try { Backup.import("not json", null); fail() } catch (_: Backup.BadFileException) {}
    }

    @Test
    fun backup_merge_replacesById_appendsNew() {
        val current = listOf(wake, off)
        val renamed = off.copy(name = "Выключить")
        val extra = Command(id = "n", name = "Новая", host = "x", script = "y")
        assertEquals(listOf(wake, renamed, extra), Backup.merge(current, listOf(renamed, extra)))
    }
}
