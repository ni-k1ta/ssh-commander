package com.sshcommander.app.power

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Конечный автомат ожидания с фейковым «пингером» на виртуальном времени:
 * 180 секунд ожидания проходят мгновенно.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PowerFlowsTest {

    /** Фейк: ответ ping задаётся функцией от виртуального времени (мс). */
    private class FakeProber(
        private val now: () -> Long,
        private val pingDelayMs: Long = 0,
        private val tcp: (Long) -> Boolean = { false },
        private val ping: (Long) -> Probe,
    ) : HostProber {
        var pings = 0
        var tcpChecks = 0
        override suspend fun ping(host: String): Probe {
            pings++
            if (pingDelayMs > 0) delay(pingDelayMs)
            return ping(now())
        }
        override suspend fun tcpOpen(host: String, port: Int): Boolean { tcpChecks++; return tcp(now()) }
    }

    private fun TestScope.clock(): () -> Long = { currentTime }

    // ───────────── Выключение ─────────────

    @Test
    fun shutdown_success_whenHostStopsAnswering() = runTest {
        // хост гаснет через 10 с после команды
        val prober = FakeProber(clock()) { t -> if (t < 10_000) Probe.UP else Probe.DOWN }
        val states = mutableListOf<PowerState>()
        var sends = 0
        val r = PowerFlows.shutdown(
            ShutdownConfig("h", timeoutMs = 180_000, missesRequired = 5), prober, clock(),
            send = { sends++; SendOutcome.Sent() },
        ) { states += it }

        assertTrue(r is PowerState.Succeeded)
        // 5 проверок подряд без ответа: на 10, 11, 12, 13, 14 с
        assertEquals(14_000, (r as PowerState.Succeeded).elapsedMs)
        assertEquals(1, sends)
        assertEquals(PowerState.Sending, states.first())
        assertEquals(r, states.last())
        val waits = states.filterIsInstance<PowerState.Waiting>()
        assertEquals(listOf(1, 2, 3, 4, 5), waits.map { it.missesInRow }.dropWhile { it == 0 })
        assertEquals("Сервер выключен (за 14 с)", PowerTexts.long(PowerAction.SHUTDOWN, r))
    }

    @Test
    fun shutdown_timeout_whenHostKeepsAnswering() = runTest {
        // сервер «завис при выключении»: продолжает отвечать на ping
        val prober = FakeProber(clock()) { Probe.UP }
        val states = mutableListOf<PowerState>()
        val r = PowerFlows.shutdown(
            ShutdownConfig("h", timeoutMs = 180_000, missesRequired = 5), prober, clock(),
            send = { SendOutcome.Sent() },
        ) { states += it }

        assertTrue(r is PowerState.TimedOut)
        r as PowerState.TimedOut
        assertEquals(Probe.UP, r.lastProbe)
        assertEquals(180_000, currentTime)
        assertEquals(r, states.last())
        val text = PowerTexts.long(PowerAction.SHUTDOWN, r)
        assertTrue(text, text.startsWith("Не выключился за 180 с"))
        assertFalse(states.any { it is PowerState.Succeeded })
    }

    @Test
    fun shutdown_hostAnswersAgainAfterCommand_resetsStreak_thenTimesOut() = runTest {
        // после команды хост пропал на 3 с и снова отвечает (например, перезагрузился/команда не сработала)
        val prober = FakeProber(clock()) { t -> if (t in 2_000 until 5_000) Probe.DOWN else Probe.UP }
        val states = mutableListOf<PowerState>()
        val r = PowerFlows.shutdown(
            ShutdownConfig("h", timeoutMs = 30_000, missesRequired = 5), prober, clock(),
            send = { SendOutcome.Sent() },
        ) { states += it }

        assertTrue(r is PowerState.TimedOut)
        val misses = states.filterIsInstance<PowerState.Waiting>().map { it.missesInRow }
        assertEquals(3, misses.max())
        assertEquals(0, misses.last())
    }

    @Test
    fun shutdown_unknownProbe_doesNotCountAsDown() = runTest {
        // у телефона пропала сеть: проверки неудачны, но это не «хост выключен»
        val prober = FakeProber(clock()) { t -> if (t < 3_000) Probe.UP else Probe.UNKNOWN }
        val r = PowerFlows.shutdown(
            ShutdownConfig("h", timeoutMs = 20_000, missesRequired = 5), prober, clock(),
            send = { SendOutcome.Sent() },
        ) {}
        assertTrue(r is PowerState.TimedOut)
        assertEquals(Probe.UNKNOWN, (r as PowerState.TimedOut).lastProbe)
    }

    @Test
    fun shutdown_slowPing_stillHonoursTimeout() = runTest {
        // ping «висит» по 1 с (таймаут -W 1) — проверка раз в секунду, общий таймаут соблюдается
        val prober = FakeProber(clock(), pingDelayMs = 1_000) { Probe.UP }
        val r = PowerFlows.shutdown(
            ShutdownConfig("h", timeoutMs = 10_000, missesRequired = 5), prober, clock(),
            send = { SendOutcome.Sent() },
        ) {}
        assertTrue(r is PowerState.TimedOut)
        assertEquals(10_000, currentTime)
        assertEquals(10, prober.pings)
    }

    @Test
    fun shutdown_sendError_isFailure_andNoWaiting() = runTest {
        val prober = FakeProber(clock()) { Probe.DOWN }
        val states = mutableListOf<PowerState>()
        val r = PowerFlows.shutdown(
            ShutdownConfig("h"), prober, clock(),
            send = { SendOutcome.Error("Ошибка авторизации") },
        ) { states += it }
        assertEquals(PowerState.Failed("Ошибка авторизации"), r)
        assertEquals(0, prober.pings)
        assertEquals(listOf(PowerState.Sending, r), states)
    }

    @Test
    fun shutdown_sendThrows_isFailure() = runTest {
        val r = PowerFlows.shutdown(
            ShutdownConfig("h"), FakeProber(clock()) { Probe.DOWN }, clock(),
            send = { throw java.net.ConnectException("refused") },
        ) {}
        assertTrue(r is PowerState.Failed)
    }

    @Test
    fun shutdown_cancel_stopsWaiting_withoutResendingOrUndo() = runTest {
        val prober = FakeProber(clock()) { Probe.UP }
        val states = mutableListOf<PowerState>()
        var sends = 0
        val job = async {
            PowerFlows.shutdown(ShutdownConfig("h"), prober, clock(), send = { sends++; SendOutcome.Sent() }) { states += it }
        }
        advanceTimeBy(5_500)
        runCurrent()
        val pingsAtCancel = prober.pings
        job.cancel()
        advanceTimeBy(60_000)

        assertTrue(job.isCancelled)
        assertEquals(PowerState.Cancelled(commandSent = true), states.last())
        assertEquals(pingsAtCancel, prober.pings) // после отмены проверок нет
        assertEquals(1, sends) // команда не отправлялась повторно и не «откатывалась»
        assertTrue(PowerTexts.long(PowerAction.SHUTDOWN, states.last()).contains("уже была отправлена"))
    }

    @Test
    fun shutdown_cancelDuringSending_reportsNotSent() = runTest {
        val states = mutableListOf<PowerState>()
        val job = async {
            PowerFlows.shutdown(
                ShutdownConfig("h"), FakeProber(clock()) { Probe.UP }, clock(),
                send = { delay(10_000); SendOutcome.Sent() },
            ) { states += it }
        }
        advanceTimeBy(1_000)
        job.cancel()
        runCurrent()
        assertEquals(PowerState.Cancelled(commandSent = false), states.last())
    }

    // ───────────── Включение (WoL) ─────────────

    @Test
    fun wake_success_afterPingThenPort() = runTest {
        // ping появляется на 30 с, SSH открывается на 45 с
        val prober = FakeProber(clock(), tcp = { t -> t >= 45_000 }) { t -> if (t >= 30_000) Probe.UP else Probe.DOWN }
        val states = mutableListOf<PowerState>()
        var packets = 0
        val r = PowerFlows.wake(
            WakeConfig("h", timeoutMs = 240_000), prober, clock(),
            sendPacket = { packets++ },
        ) { states += it }

        assertTrue(r is PowerState.Succeeded)
        assertEquals(45_000, (r as PowerState.Succeeded).elapsedMs)
        // повтор раз в 10 с, пока нет ping: 0, 10, 20 с → 3 пакета (на 30 с хост уже ответил)
        assertEquals(3, packets)
        val phases = states.filterIsInstance<PowerState.Waiting>().map { it.phase }.distinct()
        assertEquals(listOf(WaitPhase.WAIT_PING, WaitPhase.WAIT_PORT), phases)
        // порт проверяется только после ответа на ping: с 30 по 45 с включительно
        assertEquals(16, prober.tcpChecks)
    }

    @Test
    fun wake_pingAloneIsNotSuccess() = runTest {
        // ping есть, но SSH так и не открылся → таймаут в фазе ожидания порта
        val prober = FakeProber(clock(), tcp = { false }) { Probe.UP }
        val r = PowerFlows.wake(WakeConfig("h", timeoutMs = 60_000), prober, clock(), sendPacket = {}) {}
        assertTrue(r is PowerState.TimedOut)
        assertEquals(WaitPhase.WAIT_PORT, (r as PowerState.TimedOut).phase)
        assertTrue(PowerTexts.long(PowerAction.WAKE, r).startsWith("Не включился за 60 с"))
    }

    @Test
    fun wake_timeout_resendsOnlyDuringFirstMinute() = runTest {
        val prober = FakeProber(clock()) { Probe.DOWN }
        var packets = 0
        val r = PowerFlows.wake(
            WakeConfig("h", timeoutMs = 240_000, resendIntervalMs = 10_000, resendWindowMs = 60_000),
            prober, clock(), sendPacket = { packets++ },
        ) {}
        assertTrue(r is PowerState.TimedOut)
        assertEquals(240_000, currentTime)
        assertEquals(6, packets) // 0, 10, 20, 30, 40, 50 с
        assertEquals(0, prober.tcpChecks)
    }

    @Test
    fun wake_zeroInterval_orZeroWindow_sendsOnlyOnce() = runTest {
        listOf(
            WakeConfig("h", timeoutMs = 60_000, resendIntervalMs = 0, resendWindowMs = 60_000),
            WakeConfig("h", timeoutMs = 60_000, resendIntervalMs = 10_000, resendWindowMs = 0),
        ).forEach { cfg ->
            var packets = 0
            val r = PowerFlows.wake(cfg, FakeProber(clock()) { Probe.DOWN }, clock(), sendPacket = { packets++ }) {}
            assertTrue(r is PowerState.TimedOut)
            assertEquals(1, packets)
        }
    }

    @Test
    fun wake_sendError_isFailure() = runTest {
        val r = PowerFlows.wake(
            WakeConfig("h"), FakeProber(clock()) { Probe.UP }, clock(),
            sendPacket = { throw IllegalArgumentException("Неверный MAC-адрес") },
        ) {}
        assertTrue(r is PowerState.Failed)
        assertTrue((r as PowerState.Failed).reason.contains("Неверный MAC"))
    }

    @Test
    fun wake_cancel() = runTest {
        val prober = FakeProber(clock()) { Probe.DOWN }
        val states = mutableListOf<PowerState>()
        var packets = 0
        val job = async { PowerFlows.wake(WakeConfig("h"), prober, clock(), sendPacket = { packets++ }) { states += it } }
        advanceTimeBy(15_500)
        job.cancel()
        advanceTimeBy(120_000)
        assertEquals(PowerState.Cancelled(commandSent = true), states.last())
        assertEquals(2, packets) // 0 и 10 с; после отмены повторов нет
    }
}

