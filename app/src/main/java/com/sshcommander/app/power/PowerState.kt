package com.sshcommander.app.power
import com.sshcommander.app.tr

/**
 * Shared state model for "shut down" and "power on" (and for plain commands started from a widget).
 *
 *   Sending → Waiting → Succeeded | Failed | TimedOut | Cancelled
 *
 * Pure Kotlin without Android: used by the app, the widgets and the tests.
 */
enum class PowerAction { SHUTDOWN, REBOOT, WAKE, PLAIN }

/** Result of one host check. UNKNOWN: the check failed (no network, ping did not start). */
enum class Probe { UP, DOWN, UNKNOWN }

enum class WaitPhase {
    /** Shutdown: waiting for the host to stop answering ping. */
    HOST_GOING_DOWN,
    /** Power-on: waiting for the first ping reply. */
    WAIT_PING,
    /** Power-on: ping works, waiting for the SSH TCP port to open. */
    WAIT_PORT,
}

sealed interface PowerState {
    val isActive: Boolean get() = this is Sending || this is Waiting
    val isTerminal: Boolean get() = !isActive

    data object Sending : PowerState

    data class Waiting(
        val phase: WaitPhase,
        val elapsedMs: Long,
        val timeoutMs: Long,
        /** How many checks in a row the host did not answer (for shutdown). */
        val missesInRow: Int = 0,
        val missesRequired: Int = 0,
        val checks: Int = 0,
        val lastProbe: Probe? = null,
        /** How many magic packets were sent (for power-on). */
        val packetsSent: Int = 0,
        val port: Int = 22,
    ) : PowerState

    data class Succeeded(val elapsedMs: Long, val detail: String = "") : PowerState

    data class Failed(val reason: String) : PowerState

    data class TimedOut(
        val timeoutMs: Long,
        val phase: WaitPhase,
        val lastProbe: Probe?,
        val missesInRow: Int = 0,
        val missesRequired: Int = 0,
        val port: Int = 22,
    ) : PowerState

    /** [commandSent]: the command/packet has already gone out; cancelling does not undo it. */
    data class Cancelled(val commandSent: Boolean) : PowerState
}

/** Texts for the UI, the widget and notifications, in one place. */
object PowerTexts {
    private fun sec(ms: Long) = ms / 1000

    /** Detailed text (app, notification). */
    fun long(action: PowerAction, s: PowerState): String = when (s) {
        PowerState.Sending -> when (action) {
            PowerAction.SHUTDOWN -> tr("Отправка команды выключения…", "Sending the shutdown command…")
            PowerAction.REBOOT -> tr("Отправка команды перезагрузки…", "Sending the reboot command…")
            PowerAction.WAKE -> tr("Отправка пакета пробуждения…", "Sending the wake-up packet…")
            PowerAction.PLAIN -> tr("Выполнение…", "Running…")
        }
        is PowerState.Waiting -> waitingLong(action, s)
        is PowerState.Succeeded -> when (action) {
            PowerAction.SHUTDOWN -> tr("Сервер выключен (за ${sec(s.elapsedMs)} с)", "Server powered off (in ${sec(s.elapsedMs)} s)")
            PowerAction.REBOOT -> tr("Сервер перезагружен, SSH доступен (за ${sec(s.elapsedMs)} с)", "Server rebooted, SSH is available (in ${sec(s.elapsedMs)} s)")
            PowerAction.WAKE -> tr("Сервер включён, SSH доступен (за ${sec(s.elapsedMs)} с)", "Server powered on, SSH is available (in ${sec(s.elapsedMs)} s)")
            PowerAction.PLAIN -> s.detail.ifEmpty { tr("Выполнено", "Done") }
        }
        is PowerState.Failed -> tr("Не удалось: ${s.reason}", "Failed: ${s.reason}")
        is PowerState.TimedOut -> timedOutLong(action, s)
        is PowerState.Cancelled ->
            if (s.commandSent) tr("Ожидание отменено. Команда уже была отправлена и не отменяется.", "Waiting cancelled. The command was already sent and is not undone.")
            else tr("Отменено", "Cancelled")
    }

    /** Short text for a small widget. */
    fun short(action: PowerAction, s: PowerState): String = when (s) {
        PowerState.Sending -> tr("Отправка…", "Sending…")
        is PowerState.Waiting -> when (s.phase) {
            WaitPhase.HOST_GOING_DOWN -> tr("${sec(s.elapsedMs)} с · ${s.missesInRow}/${s.missesRequired}", "${sec(s.elapsedMs)} s · ${s.missesInRow}/${s.missesRequired}")
            WaitPhase.WAIT_PING -> tr("${sec(s.elapsedMs)} с · ping…", "${sec(s.elapsedMs)} s · ping…")
            WaitPhase.WAIT_PORT -> tr("${sec(s.elapsedMs)} с · SSH…", "${sec(s.elapsedMs)} s · SSH…")
        }
        is PowerState.Succeeded -> when (action) {
            PowerAction.SHUTDOWN -> tr("✓ Выключен", "✓ Powered off")
            PowerAction.REBOOT -> tr("✓ Перезагружен", "✓ Rebooted")
            PowerAction.WAKE -> tr("✓ Включён", "✓ Powered on")
            PowerAction.PLAIN -> tr("✓ Готово", "✓ Done")
        }
        is PowerState.Failed -> tr("✗ Ошибка", "✗ Error")
        is PowerState.TimedOut -> when (action) {
            PowerAction.WAKE -> tr("✗ Не включился", "✗ Did not power on")
            PowerAction.REBOOT ->
                if (s.phase == WaitPhase.HOST_GOING_DOWN) tr("✗ Не перезагрузился", "✗ Did not reboot") else tr("✗ Не загрузился", "✗ Did not boot")
            else -> tr("✗ Не выключился", "✗ Did not power off")
        }
        is PowerState.Cancelled -> tr("Отменено", "Cancelled")
    }

    private fun downProbeText(s: PowerState.Waiting) = when (s.lastProbe) {
        Probe.UP -> tr("хост ещё отвечает", "the host still answers")
        Probe.DOWN -> tr("без ответа ${s.missesInRow} из ${s.missesRequired} подряд", "no reply ${s.missesInRow} of ${s.missesRequired} in a row")
        Probe.UNKNOWN -> tr("проверка не удалась (нет сети?)", "check failed (no network?)")
        null -> tr("первая проверка…", "first check…")
    }

    private fun waitingLong(action: PowerAction, s: PowerState.Waiting): String {
        val time = tr("${sec(s.elapsedMs)} с из ${sec(s.timeoutMs)}", "${sec(s.elapsedMs)} s of ${sec(s.timeoutMs)}")
        val reboot = action == PowerAction.REBOOT
        return when (s.phase) {
            WaitPhase.HOST_GOING_DOWN ->
                (if (reboot) tr("Перезагрузка — ждём выключения: $time", "Reboot, waiting for shutdown: $time") else tr("Ожидание выключения: $time", "Waiting for shutdown: $time")) +
                    "\n" + downProbeText(s)
            WaitPhase.WAIT_PING ->
                if (reboot) tr("Перезагрузка — сервер выключился, ждём загрузки: $time\nждём ответа на ping", "Reboot, the server went down, waiting for boot: $time\nwaiting for a ping reply")
                else tr("Ожидание включения: $time\nждём ответа на ping · пакетов отправлено: ${s.packetsSent}", "Waiting for power-on: $time\nwaiting for a ping reply · packets sent: ${s.packetsSent}") +
                    if (s.lastProbe == Probe.UNKNOWN) tr(" · проверка не удалась (нет сети?)", " · check failed (no network?)") else ""
            WaitPhase.WAIT_PORT -> tr("Хост отвечает на ping, ждём SSH (порт ${s.port}): $time", "The host answers ping, waiting for SSH (port ${s.port}): $time")
        }
    }

    private fun timedOutLong(action: PowerAction, s: PowerState.TimedOut): String {
        val n = sec(s.timeoutMs)
        val upReason = when (s.phase) {
            WaitPhase.WAIT_PORT -> tr("Хост отвечает на ping, но SSH (порт ${s.port}) так и не открылся.", "The host answers ping, but SSH (port ${s.port}) never opened.")
            else -> if (s.lastProbe == Probe.UNKNOWN) tr("Состояние неясно: проверка не удалась (нет сети?).", "State unclear: the check failed (no network?).")
            else tr("Хост не ответил на ping.", "The host did not answer ping.")
        }
        val downReason = when (s.lastProbe) {
            Probe.UP -> tr("Хост всё ещё отвечает на ping — возможно, завис при выключении.", "The host still answers ping: it may have hung while shutting down.")
            Probe.DOWN -> tr("Без ответа только ${s.missesInRow} из ${s.missesRequired} проверок подряд — состояние неясно.", "Only ${s.missesInRow} of ${s.missesRequired} checks in a row got no reply: state unclear.")
            Probe.UNKNOWN, null -> tr("Состояние неясно: проверка не удалась (нет сети?).", "State unclear: the check failed (no network?).")
        }
        return when (action) {
            PowerAction.WAKE -> tr("Не включился за $n с\n$upReason", "Did not power on in $n s\n$upReason")
            PowerAction.REBOOT ->
                if (s.phase == WaitPhase.HOST_GOING_DOWN) tr("Не ушёл в перезагрузку за $n с\n$downReason", "Did not go into reboot in $n s\n$downReason")
                else tr("Выключился, но не загрузился за $n с\n$upReason", "Powered off, but did not boot in $n s\n$upReason")
            else -> tr("Не выключился за $n с\n$downReason", "Did not power off in $n s\n$downReason")
        }
    }
}
