package com.sshcommander.app.power

import com.sshcommander.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

data class ShutdownConfig(
    val host: String,
    val timeoutMs: Long = 180_000,
    /** How many unanswered checks in a row count as "off". */
    val missesRequired: Int = 5,
    val intervalMs: Long = 1_000,
)

data class WakeConfig(
    val host: String,
    val port: Int = 22,
    val timeoutMs: Long = 240_000,
    /** Magic packet resend: every [resendIntervalMs] during the first [resendWindowMs]. 0 disables resending. */
    val resendIntervalMs: Long = 10_000,
    val resendWindowMs: Long = 60_000,
    val intervalMs: Long = 1_000,
)

/** Reboot = wait for shutdown, then for boot (ping → SSH). Each phase has its own timeout. */
data class RebootConfig(
    val host: String,
    val port: Int = 22,
    val downTimeoutMs: Long = 180_000,
    val missesRequired: Int = 5,
    val upTimeoutMs: Long = 240_000,
    val intervalMs: Long = 1_000,
)

/** Outcome of phase 1 (sending the command). */
sealed interface SendOutcome {
    data class Sent(val note: String = "") : SendOutcome
    data class Error(val reason: String) : SendOutcome
}

/**
 * Waiting state machines. All work runs in the calling coroutine:
 * cancelling the coroutine = "Cancelled" (the command itself is not undone).
 * [clock]: monotonic time in ms (in tests, the scheduler's virtual time).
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
            return@guarded PowerState.Failed(tr("пакет пробуждения не отправлен: ${e.message ?: e.javaClass.simpleName}", "wake-up packet not sent: ${e.message ?: e.javaClass.simpleName}"))
        }
        markSent()
        val resend = Resend(sendPacket, cfg.resendIntervalMs, cfg.resendWindowMs)
        when (val r = waitUp(cfg.host, cfg.port, cfg.timeoutMs, cfg.intervalMs, prober, clock, emit, resend)) {
            is Phase.Done -> PowerState.Succeeded(r.elapsedMs)
            is Phase.Timeout -> r.state
        }
    }

    // ───────────── phases ─────────────

    private sealed interface Phase {
        data class Done(val elapsedMs: Long) : Phase
        data class Timeout(val state: PowerState.TimedOut) : Phase
    }

    private class Resend(val send: suspend () -> Unit, val intervalMs: Long, val windowMs: Long) {
        var packets = 1
        private var next = intervalMs
        suspend fun maybe(sinceStart: Long) {
            if (intervalMs <= 0 || sinceStart < next || sinceStart >= windowMs) return
            // resend errors are not fatal: the first packet has already gone out
            try { send(); packets++ } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            while (next <= sinceStart) next += intervalMs
        }
    }

    /** Wait until the host fails to answer [missesRequired] times in a row. */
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
                // UNKNOWN (no network on the phone, etc.) does not prove the host is off: the streak is reset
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

    /** Wait for a ping reply, then for the TCP port to open. [resend]: WoL packet resend while there is no ping. */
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
                // the host has not answered yet: resend the packet (once per interval within the window)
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

    /** Cancelling at any moment → Cancelled; the final state is also published through [emit]. */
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
