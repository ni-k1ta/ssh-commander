package com.sshcommander.app.data

import androidx.annotation.DrawableRes
import com.sshcommander.app.R
import com.sshcommander.app.power.PowerAction
import org.json.JSONObject
import java.util.UUID

enum class CommandType { WOL, SSH }

enum class AuthType { PASSWORD, KEY }

/** What to wait for after an SSH command. */
enum class WaitMode { NONE, SHUTDOWN, REBOOT }

enum class CommandIcon(@DrawableRes val res: Int, val color: Long) {
    POWER(R.drawable.ic_power, 0xFFE5484D),
    WAKE(R.drawable.ic_wake, 0xFF30A46C),
    RESTART(R.drawable.ic_restart, 0xFF3E63DD),
    SLEEP(R.drawable.ic_sleep, 0xFF8E4EC6),
    TERMINAL(R.drawable.ic_terminal, 0xFF5B6B7F),
}

data class Command(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val type: CommandType = CommandType.SSH,
    val icon: CommandIcon = CommandIcon.TERMINAL,
    /** Server ([Server]); the connection fields below are its copy. */
    val serverId: String = "",
    // Wake-on-LAN
    val mac: String = "",
    val broadcast: String = "255.255.255.255",
    val wolPort: Int = 9,
    // SSH
    val host: String = "",
    val sshPort: Int = 22,
    val user: String = "",
    val authType: AuthType = AuthType.PASSWORD,
    val password: String = "",
    val script: String = "",
    val sudoWithPassword: Boolean = false,
    val sudoPassword: String = "",
    // Waiting for the result
    /** SSH: after sending, wait for the host to shut down (or shut down and boot). */
    val waitMode: WaitMode = WaitMode.NONE,
    /** WoL: wait for a ping reply, then for the SSH port to open (host + sshPort). */
    val waitForBoot: Boolean = true,
    val shutdownTimeoutSec: Int = DEFAULT_SHUTDOWN_TIMEOUT,
    val shutdownMisses: Int = DEFAULT_SHUTDOWN_MISSES,
    val bootTimeoutSec: Int = DEFAULT_BOOT_TIMEOUT,
    val wolResendIntervalSec: Int = DEFAULT_WOL_RESEND_INTERVAL,
    val wolResendWindowSec: Int = DEFAULT_WOL_RESEND_WINDOW,
    /** Ask for confirmation when launched from the home screen / menu / shade. */
    val confirmRun: Boolean = false,
) {
    /** Which action with result waiting the command performs; null for a plain command. */
    val powerAction: PowerAction?
        get() = when {
            type == CommandType.SSH && waitMode == WaitMode.SHUTDOWN -> PowerAction.SHUTDOWN
            type == CommandType.SSH && waitMode == WaitMode.REBOOT -> PowerAction.REBOOT
            waitsForBoot -> PowerAction.WAKE
            else -> null
        }

    val waitsForBoot: Boolean get() = type == CommandType.WOL && waitForBoot && host.isNotBlank()

    /** Server address that can be pinged (for the "online" status). */
    val statusHost: String?
        get() = host.trim().takeIf { it.isNotEmpty() && (type == CommandType.SSH || waitsForBoot) }

    val subtitle: String
        get() = when (type) {
            CommandType.WOL -> "Wake-on-LAN · ${mac.uppercase()}" + if (waitsForBoot) " · $host" else ""
            CommandType.SSH -> "SSH · $user@$host" + if (sshPort != 22) ":$sshPort" else ""
        }

    fun normalized() = copy(
        name = name.trim(),
        mac = mac.trim(),
        broadcast = broadcast.trim().ifEmpty { "255.255.255.255" },
        host = host.trim(),
        user = user.trim(),
        script = script.trim(),
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("type", type.name)
        put("icon", icon.name)
        put("serverId", serverId)
        put("mac", mac)
        put("broadcast", broadcast)
        put("wolPort", wolPort)
        put("host", host)
        put("sshPort", sshPort)
        put("user", user)
        put("authType", authType.name)
        put("password", password)
        put("script", script)
        put("sudoWithPassword", sudoWithPassword)
        put("sudoPassword", sudoPassword)
        put("waitMode", waitMode.name)
        put("waitForBoot", waitForBoot)
        put("shutdownTimeoutSec", shutdownTimeoutSec)
        put("shutdownMisses", shutdownMisses)
        put("bootTimeoutSec", bootTimeoutSec)
        put("wolResendIntervalSec", wolResendIntervalSec)
        put("wolResendWindowSec", wolResendWindowSec)
        put("confirmRun", confirmRun)
    }

    companion object {
        const val DEFAULT_SHUTDOWN_TIMEOUT = 180
        const val DEFAULT_SHUTDOWN_MISSES = 5
        const val DEFAULT_BOOT_TIMEOUT = 240
        const val DEFAULT_WOL_RESEND_INTERVAL = 10
        const val DEFAULT_WOL_RESEND_WINDOW = 60

        private val POWEROFF_REGEX = Regex("\\b(poweroff|halt)\\b|\\bshutdown\\b(?!.*\\s-r\\b)")
        private val REBOOT_REGEX = Regex("\\breboot\\b|\\bshutdown\\b.*\\s-r\\b")

        /** Whether the command looks like a shutdown (migration of old commands that have no flag yet). */
        fun looksLikePoweroff(script: String) = POWEROFF_REGEX.containsMatchIn(script)

        fun looksLikeReboot(script: String) = REBOOT_REGEX.containsMatchIn(script)

        /** Wait mode that makes sense to suggest for the script. */
        fun suggestedWaitMode(script: String) = when {
            looksLikeReboot(script) -> WaitMode.REBOOT
            looksLikePoweroff(script) -> WaitMode.SHUTDOWN
            else -> WaitMode.NONE
        }

        fun fromJson(o: JSONObject): Command {
            val isSsh = o.optString("type") == CommandType.SSH.name
            val waitMode = when {
                o.has("waitMode") -> parseEnum(o.optString("waitMode"), WaitMode.NONE)
                // v1.1: boolean flag
                o.has("waitForShutdown") -> if (o.optBoolean("waitForShutdown")) WaitMode.SHUTDOWN else WaitMode.NONE
                // v1.0: old shutdown commands get waiting automatically
                isSsh && looksLikePoweroff(o.optString("script")) -> WaitMode.SHUTDOWN
                else -> WaitMode.NONE
            }
            return Command(
                id = o.optString("id").ifEmpty { UUID.randomUUID().toString() },
                name = o.optString("name"),
                type = parseEnum(o.optString("type"), CommandType.SSH),
                icon = parseEnum(o.optString("icon"), CommandIcon.TERMINAL),
                serverId = o.optString("serverId"),
                mac = o.optString("mac"),
                broadcast = o.optString("broadcast", "255.255.255.255"),
                wolPort = o.optInt("wolPort", 9),
                host = o.optString("host"),
                sshPort = o.optInt("sshPort", 22),
                user = o.optString("user"),
                authType = parseEnum(o.optString("authType"), AuthType.PASSWORD),
                password = o.optString("password"),
                script = o.optString("script"),
                sudoWithPassword = o.optBoolean("sudoWithPassword", false),
                sudoPassword = o.optString("sudoPassword"),
                waitMode = waitMode,
                waitForBoot = o.optBoolean("waitForBoot", true),
                shutdownTimeoutSec = o.optInt("shutdownTimeoutSec", DEFAULT_SHUTDOWN_TIMEOUT),
                shutdownMisses = o.optInt("shutdownMisses", DEFAULT_SHUTDOWN_MISSES),
                bootTimeoutSec = o.optInt("bootTimeoutSec", DEFAULT_BOOT_TIMEOUT),
                wolResendIntervalSec = o.optInt("wolResendIntervalSec", DEFAULT_WOL_RESEND_INTERVAL),
                wolResendWindowSec = o.optInt("wolResendWindowSec", DEFAULT_WOL_RESEND_WINDOW),
                // before v2.0 there was no confirmation: enable it for shutdown to guard against an accidental tap
                confirmRun = if (o.has("confirmRun")) o.optBoolean("confirmRun") else waitMode == WaitMode.SHUTDOWN,
            )
        }
    }
}

data class SshKey(val privateKey: String, val publicKey: String)

data class RunResult(val ok: Boolean, val message: String)

private inline fun <reified T : Enum<T>> parseEnum(s: String, default: T): T =
    enumValues<T>().firstOrNull { it.name == s } ?: default
