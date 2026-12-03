package com.sshcommander.app.power

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

data class ShutdownConfig(
    val host: String,
    val timeoutMs: Long = 180_000,
    /** Сколько проверок подряд без ответа считать «выключен». */
    val missesRequired: Int = 5,
    val intervalMs: Long = 1_000,
)

data class WakeConfig(
    val host: String,
    val port: Int = 22,
    val timeoutMs: Long = 240_000,
    /** Повторная отправка magic packet: раз в [resendIntervalMs] в течение первых [resendWindowMs]. 0 — не повторять. */
    val resendIntervalMs: Long = 10_000,
    val resendWindowMs: Long = 60_000,
    val intervalMs: Long = 1_000,
)

/** Перезагрузка = дождаться выключения, затем загрузки (ping → SSH). Таймауты у фаз свои. */
data class RebootConfig(
    val host: String,
    val port: Int = 22,
    val downTimeoutMs: Long = 180_000,
    val missesRequired: Int = 5,
    val upTimeoutMs: Long = 240_000,
    val intervalMs: Long = 1_000,
)

/** Итог фазы 1 (отправки команды). */
sealed interface SendOutcome {
    data class Sent(val note: String = "") : SendOutcome
    data class Error(val reason: String) : SendOutcome
}

/**
 * Конечные автоматы ожидания. Вся работа — в вызывающей корутине:
 * отмена корутины = «Отменено» (команда при этом не откатывается).
 * [clock] — монотонное время в мс (в тестах — виртуальное время планировщика).
 */
object PowerFlows {

    suspend fun shutdown(
        cfg: ShutdownConfig,
        prober: HostProber,
        clock: () -> Long,
        send: suspend () -> SendOutcome,
        emit: (PowerState) -> Unit,
    ): PowerState = guarded(emit) { markSent ->
        emit(PowerState.Sending)
        when (val r = sendSafely(send)) {
            is SendOutcome.Error -> return@guarded PowerState.Failed(r.reason)
            is SendOutcome.Sent -> markSent()
        }
        when (val r = waitDown(cfg.host, cfg.timeoutMs, cfg.missesRequired, cfg.intervalMs, prober, clock, emit)) {
            is Phase.Done -> PowerState.Succeeded(r.elapsedMs)
            is Phase.Timeout -> r.state
        }
    }

    suspend fun reboot(
        cfg: RebootConfig,
        prober: HostProber,
        clock: () -> Long,
        send: suspend () -> SendOutcome,
        emit: (PowerState) -> Unit,
    ): PowerState = guarded(emit) { markSent ->
        emit(PowerState.Sending)
        when (val r = sendSafely(send)) {
            is SendOutcome.Error -> return@guarded PowerState.Failed(r.reason)
            is SendOutcome.Sent -> markSent()
        }
        val start = clock()
        val down = waitDown(cfg.host, cfg.downTimeoutMs, cfg.missesRequired, cfg.intervalMs, prober, clock, emit)
        if (down is Phase.Timeout) return@guarded down.state
        when (val up = waitUp(cfg.host, cfg.port, cfg.upTimeoutMs, cfg.intervalMs, prober, clock, emit, resend = null)) {
            is Phase.Done -> PowerState.Succeeded(clock() - start)
            is Phase.Timeout -> up.state
        }
    }

    suspend fun wake(
        cfg: WakeConfig,
        prober: HostProber,
        clock: () -> Long,
        sendPacket: suspend () -> Unit,
        emit: (PowerState) -> Unit,
    ): PowerState = guarded(emit) { markSent ->
        emit(PowerState.Sending)
        try {
            sendPacket()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@guarded PowerState.Failed("пакет пробуждения не отправлен: ${e.message ?: e.javaClass.simpleName}")
        }
        markSent()
        val resend = Resend(sendPacket, cfg.resendIntervalMs, cfg.resendWindowMs)
        when (val r = waitUp(cfg.host, cfg.port, cfg.timeoutMs, cfg.intervalMs, prober, clock, emit, resend)) {
            is Phase.Done -> PowerState.Succeeded(r.elapsedMs)
            is Phase.Timeout -> r.state
        }
    }

    // ───────────── фазы ─────────────

    private sealed interface Phase {
        data class Done(val elapsedMs: Long) : Phase
        data class Timeout(val state: PowerState.TimedOut) : Phase
    }

    private class Resend(val send: suspend () -> Unit, val intervalMs: Long, val windowMs: Long) {
        var packets = 1
        private var next = intervalMs
        suspend fun maybe(sinceStart: Long) {
            if (intervalMs <= 0 || sinceStart < next || sinceStart >= windowMs) return
            // ошибки повторной отправки не фатальны: первый пакет уже ушёл
            try { send(); packets++ } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            while (next <= sinceStart) next += intervalMs
        }
    }

    /** Ждём, пока хост не ответит [missesRequired] раз подряд. */
    private suspend fun waitDown(
        host: String, timeoutMs: Long, missesRequired: Int, intervalMs: Long,
        prober: HostProber, clock: () -> Long, emit: (PowerState) -> Unit,
    ): Phase {
        val start = clock()
        var misses = 0
        var checks = 0
        var last: Probe? = null
        emit(PowerState.Waiting(WaitPhase.HOST_GOING_DOWN, 0, timeoutMs, 0, missesRequired))
        return withTimeoutOrNull<Phase?>(timeoutMs) {
            while (true) {
                val tick = clock()
                val p = prober.ping(host)
                checks++
                last = p
                // UNKNOWN (нет сети у телефона и т. п.) не доказывает, что хост выключен — серия прерывается
                misses = if (p == Probe.DOWN) misses + 1 else 0
                val elapsed = clock() - start
                emit(
                    PowerState.Waiting(
                        WaitPhase.HOST_GOING_DOWN, elapsed, timeoutMs,
                        missesInRow = misses, missesRequired = missesRequired, checks = checks, lastProbe = p,
                    )
                )
                if (misses >= missesRequired) return@withTimeoutOrNull Phase.Done(elapsed)
                sleepRest(intervalMs, tick, clock)
            }
            null
        } ?: Phase.Timeout(
            PowerState.TimedOut(timeoutMs, WaitPhase.HOST_GOING_DOWN, last, misses, missesRequired)
        )
    }

    /** Ждём ответа на ping, затем открытия TCP-порта. [resend] — повтор WoL-пакета, пока нет ping. */
    private suspend fun waitUp(
        host: String, port: Int, timeoutMs: Long, intervalMs: Long,
        prober: HostProber, clock: () -> Long, emit: (PowerState) -> Unit, resend: Resend?,
    ): Phase {
        val start = clock()
        var phase = WaitPhase.WAIT_PING
        var last: Probe? = null
        var checks = 0
        emit(PowerState.Waiting(phase, 0, timeoutMs, packetsSent = resend?.packets ?: 0, port = port))
        return withTimeoutOrNull<Phase?>(timeoutMs) {
            while (true) {
                val tick = clock()
                if (phase == WaitPhase.WAIT_PING) {
                    val p = prober.ping(host)
                    last = p
                    checks++
                    if (p == Probe.UP) phase = WaitPhase.WAIT_PORT
                }
                // хост ещё не ответил — повторяем пакет (раз в интервал в пределах окна)
                if (phase == WaitPhase.WAIT_PING) resend?.maybe(tick - start)
                if (phase == WaitPhase.WAIT_PORT) {
                    checks++
                    if (prober.tcpOpen(host, port)) return@withTimeoutOrNull Phase.Done(clock() - start)
                }
                emit(
                    PowerState.Waiting(
                        phase, clock() - start, timeoutMs,
                        checks = checks, lastProbe = last, packetsSent = resend?.packets ?: 0, port = port,
                    )
                )
                sleepRest(intervalMs, tick, clock)
            }
            null
        } ?: Phase.Timeout(PowerState.TimedOut(timeoutMs, phase, last, port = port))
    }

    /** Отмена в любой момент → Cancelled; итоговое состояние тоже публикуется через [emit]. */
    private suspend fun guarded(
        emit: (PowerState) -> Unit,
        body: suspend (markSent: () -> Unit) -> PowerState,
    ): PowerState {
        var sent = false
        val result = try {
            body { sent = true }
        } catch (e: CancellationException) {
            emit(PowerState.Cancelled(sent))
            throw e
        }
        emit(result)
        return result
    }

    private suspend fun sendSafely(send: suspend () -> SendOutcome): SendOutcome = try {
        send()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        SendOutcome.Error(e.message ?: e.javaClass.simpleName)
    }

    private suspend fun sleepRest(intervalMs: Long, tickStart: Long, clock: () -> Long) {
        val rest = intervalMs - (clock() - tickStart)
        if (rest > 0) delay(rest)
    }
}
