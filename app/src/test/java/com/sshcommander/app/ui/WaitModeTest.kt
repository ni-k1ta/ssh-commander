package com.sshcommander.app.ui

import com.sshcommander.app.data.Command
import com.sshcommander.app.data.CommandType
import com.sshcommander.app.data.WaitMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaitModeTest {
    private val ssh = Command(type = CommandType.SSH)

    @Test
    fun typingScript_switchesWaitMode() {
        var c = ssh
        "sudo systemctl poweroff".forEachIndexed { i, _ -> c = c.withScript("sudo systemctl poweroff".substring(0, i + 1)) }
        assertEquals(WaitMode.SHUTDOWN, c.waitMode)
        assertTrue(c.confirmRun)
        c = c.withScript("sudo reboot")
        assertEquals(WaitMode.REBOOT, c.waitMode)
        c = c.withScript("")
        assertEquals(WaitMode.NONE, c.waitMode)
    }

    @Test
    fun manualChoiceForCustomScript_isKept() {
        val c = ssh.copy(script = "/opt/off.sh", waitMode = WaitMode.SHUTDOWN).withScript("/opt/off.sh now")
        assertEquals(WaitMode.SHUTDOWN, c.waitMode)
    }

    @Test
    fun availableModes_matchScript() {
        assertEquals(listOf(WaitMode.NONE, WaitMode.SHUTDOWN), availableWaitModes(ssh.copy(script = "sudo poweroff")))
        assertEquals(listOf(WaitMode.NONE, WaitMode.REBOOT), availableWaitModes(ssh.copy(script = "sudo shutdown -r now")))
        assertEquals(WaitMode.entries, availableWaitModes(ssh.copy(script = "/opt/x.sh")))
        // сохранённый режим не прячется
        assertEquals(WaitMode.entries, availableWaitModes(ssh.copy(script = "sudo poweroff", waitMode = WaitMode.REBOOT)))
    }
}
