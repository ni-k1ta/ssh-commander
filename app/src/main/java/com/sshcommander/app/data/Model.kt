package com.sshcommander.app.data

import androidx.annotation.DrawableRes
import com.sshcommander.app.R
import com.sshcommander.app.power.PowerAction
import org.json.JSONObject
import java.util.UUID

enum class CommandType { WOL, SSH }

enum class AuthType { PASSWORD, KEY }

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
    // Ожидание результата (выключение / включение)
    /** SSH: после отправки ждать, пока хост перестанет отвечать на ping. */
    val waitForShutdown: Boolean = false,
    /** WoL: ждать ответа на ping, затем открытия SSH-порта (host + sshPort). */
    val waitForBoot: Boolean = true,
    val shutdownTimeoutSec: Int = DEFAULT_SHUTDOWN_TIMEOUT,
    val shutdownMisses: Int = DEFAULT_SHUTDOWN_MISSES,
    val bootTimeoutSec: Int = DEFAULT_BOOT_TIMEOUT,
    val wolResendIntervalSec: Int = DEFAULT_WOL_RESEND_INTERVAL,
    val wolResendWindowSec: Int = DEFAULT_WOL_RESEND_WINDOW,
) {
    /** Какое действие с ожиданием результата выполняет команда; null — обычная команда. */
    val powerAction: PowerAction?
        get() = when {
            type == CommandType.SSH && waitForShutdown -> PowerAction.SHUTDOWN
            waitsForBoot -> PowerAction.WAKE
            else -> null
        }

    val waitsForBoot: Boolean get() = type == CommandType.WOL && waitForBoot && host.isNotBlank()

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
        put("waitForShutdown", waitForShutdown)
        put("waitForBoot", waitForBoot)
        put("shutdownTimeoutSec", shutdownTimeoutSec)
        put("shutdownMisses", shutdownMisses)
        put("bootTimeoutSec", bootTimeoutSec)
        put("wolResendIntervalSec", wolResendIntervalSec)
        put("wolResendWindowSec", wolResendWindowSec)
    }

    companion object {
        const val DEFAULT_SHUTDOWN_TIMEOUT = 180
        const val DEFAULT_SHUTDOWN_MISSES = 5
        const val DEFAULT_BOOT_TIMEOUT = 240
        const val DEFAULT_WOL_RESEND_INTERVAL = 10
        const val DEFAULT_WOL_RESEND_WINDOW = 60

        private val POWEROFF_REGEX = Regex("\\b(poweroff|halt)\\b|\\bshutdown\\b(?!.*\\s-r\\b)")

        /** Похожа ли команда на выключение (миграция старых команд, у которых ещё нет флага). */
        fun looksLikePoweroff(script: String) = POWEROFF_REGEX.containsMatchIn(script)

        fun fromJson(o: JSONObject) = Command(
            id = o.optString("id").ifEmpty { UUID.randomUUID().toString() },
            name = o.optString("name"),
            type = parseEnum(o.optString("type"), CommandType.SSH),
            icon = parseEnum(o.optString("icon"), CommandIcon.TERMINAL),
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
            // старые команды выключения (до появления флага) получают его автоматически
            waitForShutdown = if (o.has("waitForShutdown")) o.optBoolean("waitForShutdown")
            else o.optString("type") == CommandType.SSH.name && looksLikePoweroff(o.optString("script")),
            waitForBoot = o.optBoolean("waitForBoot", true),
            shutdownTimeoutSec = o.optInt("shutdownTimeoutSec", DEFAULT_SHUTDOWN_TIMEOUT),
            shutdownMisses = o.optInt("shutdownMisses", DEFAULT_SHUTDOWN_MISSES),
            bootTimeoutSec = o.optInt("bootTimeoutSec", DEFAULT_BOOT_TIMEOUT),
            wolResendIntervalSec = o.optInt("wolResendIntervalSec", DEFAULT_WOL_RESEND_INTERVAL),
            wolResendWindowSec = o.optInt("wolResendWindowSec", DEFAULT_WOL_RESEND_WINDOW),
        )
    }
}

data class SshKey(val privateKey: String, val publicKey: String)

data class RunResult(val ok: Boolean, val message: String)

private inline fun <reified T : Enum<T>> parseEnum(s: String, default: T): T =
    enumValues<T>().firstOrNull { it.name == s } ?: default
