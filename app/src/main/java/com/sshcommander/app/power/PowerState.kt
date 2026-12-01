package com.sshcommander.app.power

/**
 * Общая модель состояний для «выключить» и «включить» (и для обычных команд, запущенных из виджета).
 *
 *   Sending → Waiting → Succeeded | Failed | TimedOut | Cancelled
 *
 * Чистый Kotlin без Android — используется и приложением, и виджетами, и тестами.
 */
enum class PowerAction { SHUTDOWN, REBOOT, WAKE, PLAIN }

/** Результат одной проверки хоста. UNKNOWN — проверить не удалось (нет сети, ping не запустился). */
enum class Probe { UP, DOWN, UNKNOWN }

enum class WaitPhase {
    /** Выключение: ждём, пока хост перестанет отвечать на ping. */
    HOST_GOING_DOWN,
    /** Включение: ждём первого ответа на ping. */
    WAIT_PING,
    /** Включение: ping есть, ждём открытия TCP-порта SSH. */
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
        /** Сколько проверок подряд хост не ответил (для выключения). */
        val missesInRow: Int = 0,
        val missesRequired: Int = 0,
        val checks: Int = 0,
        val lastProbe: Probe? = null,
        /** Сколько magic-пакетов отправлено (для включения). */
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

    /** [commandSent] — команда/пакет уже ушли; отмена их не откатывает. */
    data class Cancelled(val commandSent: Boolean) : PowerState
}

/** Тексты для UI, виджета и уведомлений — в одном месте. */
object PowerTexts {
    private fun sec(ms: Long) = ms / 1000

    /** Подробный текст (приложение, уведомление). */
    fun long(action: PowerAction, s: PowerState): String = when (s) {
        PowerState.Sending -> when (action) {
            PowerAction.SHUTDOWN -> "Отправка команды выключения…"
            PowerAction.REBOOT -> "Отправка команды перезагрузки…"
            PowerAction.WAKE -> "Отправка пакета пробуждения…"
            PowerAction.PLAIN -> "Выполнение…"
        }
        is PowerState.Waiting -> waitingLong(action, s)
        is PowerState.Succeeded -> when (action) {
            PowerAction.SHUTDOWN -> "Сервер выключен (за ${sec(s.elapsedMs)} с)"
            PowerAction.REBOOT -> "Сервер перезагружен, SSH доступен (за ${sec(s.elapsedMs)} с)"
            PowerAction.WAKE -> "Сервер включён, SSH доступен (за ${sec(s.elapsedMs)} с)"
            PowerAction.PLAIN -> s.detail.ifEmpty { "Выполнено" }
        }
        is PowerState.Failed -> "Не удалось: ${s.reason}"
        is PowerState.TimedOut -> timedOutLong(action, s)
        is PowerState.Cancelled ->
            if (s.commandSent) "Ожидание отменено. Команда уже была отправлена и не отменяется."
            else "Отменено"
    }

    /** Короткий текст для маленького виджета. */
    fun short(action: PowerAction, s: PowerState): String = when (s) {
        PowerState.Sending -> "Отправка…"
        is PowerState.Waiting -> when (s.phase) {
            WaitPhase.HOST_GOING_DOWN -> "${sec(s.elapsedMs)} с · ${s.missesInRow}/${s.missesRequired}"
            WaitPhase.WAIT_PING -> "${sec(s.elapsedMs)} с · ping…"
            WaitPhase.WAIT_PORT -> "${sec(s.elapsedMs)} с · SSH…"
        }
        is PowerState.Succeeded -> when (action) {
            PowerAction.SHUTDOWN -> "✓ Выключен"
            PowerAction.REBOOT -> "✓ Перезагружен"
            PowerAction.WAKE -> "✓ Включён"
            PowerAction.PLAIN -> "✓ Готово"
        }
        is PowerState.Failed -> "✗ Ошибка"
        is PowerState.TimedOut -> when (action) {
            PowerAction.WAKE -> "✗ Не включился"
            PowerAction.REBOOT ->
                if (s.phase == WaitPhase.HOST_GOING_DOWN) "✗ Не перезагрузился" else "✗ Не загрузился"
            else -> "✗ Не выключился"
        }
        is PowerState.Cancelled -> "Отменено"
    }

    private fun downProbeText(s: PowerState.Waiting) = when (s.lastProbe) {
        Probe.UP -> "хост ещё отвечает"
        Probe.DOWN -> "без ответа ${s.missesInRow} из ${s.missesRequired} подряд"
        Probe.UNKNOWN -> "проверка не удалась (нет сети?)"
        null -> "первая проверка…"
    }

    private fun waitingLong(action: PowerAction, s: PowerState.Waiting): String {
        val time = "${sec(s.elapsedMs)} с из ${sec(s.timeoutMs)}"
        val reboot = action == PowerAction.REBOOT
        return when (s.phase) {
            WaitPhase.HOST_GOING_DOWN ->
                (if (reboot) "Перезагрузка — ждём выключения: $time" else "Ожидание выключения: $time") +
                    "\n" + downProbeText(s)
            WaitPhase.WAIT_PING ->
                if (reboot) "Перезагрузка — сервер выключился, ждём загрузки: $time\nждём ответа на ping"
                else "Ожидание включения: $time\nждём ответа на ping · пакетов отправлено: ${s.packetsSent}" +
                    if (s.lastProbe == Probe.UNKNOWN) " · проверка не удалась (нет сети?)" else ""
            WaitPhase.WAIT_PORT -> "Хост отвечает на ping, ждём SSH (порт ${s.port}): $time"
        }
    }

    private fun timedOutLong(action: PowerAction, s: PowerState.TimedOut): String {
        val n = sec(s.timeoutMs)
        val upReason = when (s.phase) {
            WaitPhase.WAIT_PORT -> "Хост отвечает на ping, но SSH (порт ${s.port}) так и не открылся."
            else -> if (s.lastProbe == Probe.UNKNOWN) "Состояние неясно: проверка не удалась (нет сети?)."
            else "Хост не ответил на ping."
        }
        val downReason = when (s.lastProbe) {
            Probe.UP -> "Хост всё ещё отвечает на ping — возможно, завис при выключении."
            Probe.DOWN -> "Без ответа только ${s.missesInRow} из ${s.missesRequired} проверок подряд — состояние неясно."
            Probe.UNKNOWN, null -> "Состояние неясно: проверка не удалась (нет сети?)."
        }
        return when (action) {
            PowerAction.WAKE -> "Не включился за $n с\n$upReason"
            PowerAction.REBOOT ->
                if (s.phase == WaitPhase.HOST_GOING_DOWN) "Не ушёл в перезагрузку за $n с\n$downReason"
                else "Выключился, но не загрузился за $n с\n$upReason"
            else -> "Не выключился за $n с\n$downReason"
        }
    }
}
