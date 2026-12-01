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
    /** Повторная отправка magic packet: раз в [resendIntervalMs] в течение первых [resendWindowMs]. */
    val resendIntervalMs: Long = 10_000,
    val resendWindowMs: Long = 60_000,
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

        val start = clock()
        var misses = 0
        var checks = 0
        var last: Probe? = null
        emit(PowerState.Waiting(WaitPhase.HOST_GOING_DOWN, 0, cfg.timeoutMs, 0, cfg.missesRequired))

        withTimeoutOrNull<PowerState?>(cfg.timeoutMs) {
            while (true) {
                val tick = clock()
                val p = prober.ping(cfg.host)
                checks++
                last = p
                // UNKNOWN (нет сети у телефона и т. п.) не доказывает, что хост выключен — серия прерывается
                misses = if (p == Probe.DOWN) misses + 1 else 0
                val elapsed = clock() - start
                emit(
                    PowerState.Waiting(
                        WaitPhase.HOST_GOING_DOWN, elapsed, cfg.timeoutMs,
                        missesInRow = misses, missesRequired = cfg.missesRequired,
                        checks = checks, lastProbe = p,
                    )
                )
                if (misses >= cfg.missesRequired) return@withTimeoutOrNull PowerState.Succeeded(elapsed)
                sleepRest(cfg.intervalMs, tick, clock)
            }
            null
        } ?: PowerState.TimedOut(
            cfg.timeoutMs, WaitPhase.HOST_GOING_DOWN, last,
            missesInRow = misses, missesRequired = cfg.missesRequired,
        )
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

        val start = clock()
        var packets = 1
        var nextResend = cfg.resendIntervalMs
        var phase = WaitPhase.WAIT_PING
        var last: Probe? = null
        var checks = 0
        emit(PowerState.Waiting(phase, 0, cfg.timeoutMs, packetsSent = packets, port = cfg.port))

        withTimeoutOrNull<PowerState?>(cfg.timeoutMs) {
            while (true) {
                val tick = clock()
                val sinceStart = tick - start
                if (phase == WaitPhase.WAIT_PING) {
                    val p = prober.ping(cfg.host)
                    last = p
                    checks++
                    if (p == Probe.UP) phase = WaitPhase.WAIT_PORT
                }
                // хост ещё не ответил — повторяем пакет (раз в resendInterval в пределах resendWindow)
                if (phase == WaitPhase.WAIT_PING && sinceStart >= nextResend && sinceStart < cfg.resendWindowMs) {
                    // ошибки повторной отправки не фатальны: первый пакет уже ушёл
                    try { sendPacket(); packets++ } catch (e: CancellationException) { throw e } catch (_: Exception) {}
                    while (nextResend <= sinceStart) nextResend += cfg.resendIntervalMs
                }
                if (phase == WaitPhase.WAIT_PORT) {
                    checks++
                    if (prober.tcpOpen(cfg.host, cfg.port)) return@withTimeoutOrNull PowerState.Succeeded(clock() - start)
                }
                emit(
                    PowerState.Waiting(
                        phase, clock() - start, cfg.timeoutMs,
                        checks = checks, lastProbe = last, packetsSent = packets, port = cfg.port,
                    )
                )
                sleepRest(cfg.intervalMs, tick, clock)
            }
            null
        } ?: PowerState.TimedOut(cfg.timeoutMs, phase, last, port = cfg.port)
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
