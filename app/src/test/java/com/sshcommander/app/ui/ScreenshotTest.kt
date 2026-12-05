package com.sshcommander.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.sshcommander.app.data.AuthType
import com.sshcommander.app.data.Command
import com.sshcommander.app.data.CommandIcon
import com.sshcommander.app.data.CommandType
import com.sshcommander.app.data.HostState
import com.sshcommander.app.data.HostStatus
import com.sshcommander.app.data.Server
import com.sshcommander.app.data.WaitMode
import com.sshcommander.app.power.PowerAction
import com.sshcommander.app.power.PowerJobs
import com.sshcommander.app.power.PowerState
import com.sshcommander.app.power.PowerTexts
import com.sshcommander.app.power.WaitPhase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Screenshots of the app screens on made-up data, so the UI can be reviewed without a device.
 * Record: ./gradlew :app:recordRoborazziDebug  → PNG files in app/screenshots
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w393dp-h852dp-xhdpi")
class ScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    init { com.sshcommander.app.L.apply(com.sshcommander.app.AppLanguage.EN) }

    private fun shot(name: String, dark: Boolean, content: @Composable () -> Unit) {
        // freeze animations on a readable frame (an indeterminate spinner at t=0 is just a dot)
        compose.mainClock.autoAdvance = false
        compose.setContent { AppTheme(dark = dark, dynamicColor = false) { content() } }
        compose.mainClock.advanceTimeBy(700)
        compose.onRoot().captureRoboImage("screenshots/$name.png")
    }

    private val server = Server(
        id = "srv", name = "Home server", host = "192.168.1.20", user = "admin",
        authType = AuthType.KEY, mac = "3C:7C:3F:1A:2B:4C", broadcast = "192.168.1.255",
    )

    private val commands = listOf(
        Command(id = "wake", name = "Power on", type = CommandType.WOL, icon = CommandIcon.WAKE),
        Command(
            id = "off", name = "Shut down", icon = CommandIcon.POWER,
            script = "sudo systemctl poweroff", waitMode = WaitMode.SHUTDOWN, confirmRun = true,
        ),
        Command(id = "reboot", name = "Reboot", icon = CommandIcon.RESTART, script = "sudo systemctl reboot", waitMode = WaitMode.REBOOT),
        Command(id = "backup", name = "Run backup", icon = CommandIcon.TERMINAL, script = "~/scripts/backup.sh"),
    ).map { server.applyTo(it) }

    private fun entry(id: String, name: String, action: PowerAction, s: PowerState, active: Boolean, ok: Boolean?, ago: Long) =
        System.currentTimeMillis().let { now ->
            PowerJobs.Entry(
                commandId = id, name = name, action = action, state = s,
                shortText = PowerTexts.short(action, s), longText = PowerTexts.long(action, s),
                active = active, ok = ok, startedAt = now - ago, updatedAt = now - ago,
            )
        }

    private fun listState() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        HostStatus.set(ctx, server.host, HostState.OFFLINE)
        PowerJobs.showForPreview(
            entry(
                "wake", "Power on", PowerAction.WAKE,
                PowerState.Waiting(WaitPhase.WAIT_PING, 23_000, 240_000, checks = 23, packetsSent = 3),
                active = true, ok = null, ago = 0,
            )
        )
        PowerJobs.showForPreview(
            entry("off", "Shut down", PowerAction.SHUTDOWN, PowerState.Succeeded(16_000), active = false, ok = true, ago = 3_600_000)
        )
    }

    @Composable
    private fun List() = ListScreen(
        commands = commands, servers = listOf(server),
        onAdd = {}, onEdit = {}, onKey = {}, onReorder = {}, onImport = {}, onSettings = {}, onServers = {},
        checkStatus = false,
    )

    @Test fun listLight() { listState(); shot("list_light", dark = false) { List() } }

    @Test fun listDark() { listState(); shot("list_dark", dark = true) { List() } }

    @Test fun editShutdownLight() = shot("edit_command_light", dark = false) {
        EditScreen(
            initial = commands[1], isNew = false, servers = listOf(server),
            onSave = {}, onDelete = {}, onNewServer = {}, onEditServer = { _, _ -> }, onBack = {},
        )
    }

    @Test fun serverDark() = shot("server_dark", dark = true) {
        ServerEditScreen(
            initial = server, isNew = false, usedBy = commands,
            onSave = {}, onDelete = {}, onOpenKey = {}, onKeyInstalled = {}, onBack = {},
        )
    }

    @Test fun settingsLight() = shot("settings_light", dark = false) { SettingsScreen(onBack = {}) }
}
