package com.sshcommander.app.power

import com.sshcommander.app.data.HostState
import com.sshcommander.app.data.probeHostState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RebootFlowTest {

    private class Fake(
        val now: () -> Long,
        val tcp: (Long) -> Boolean = { false },
        val ping: (Long) -> Probe,
    ) : HostProber {
        override suspend fun ping(host: String) = ping(now())
        override suspend fun tcpOpen(host: String, port: Int) = tcp(now())
    }

    @Test
    fun reboot_success_downThenUp() = runTest {
        // гаснет на 5 с, ping снова на 40 с, SSH на 50 с
        val prober = Fake({ currentTime }, tcp = { it >= 50_000 }) { t -> if (t in 5_000 until 40_000) Probe.DOWN else Probe.UP }
        val states = mutableListOf<PowerState>()
        val r = PowerFlows.reboot(RebootConfig("h", missesRequired = 5), prober, { currentTime }, send = { SendOutcome.Sent() }) { states += it }

        assertEquals(PowerState.Succeeded(50_000), r)
        val phases = states.filterIsInstance<PowerState.Waiting>().map { it.phase }.distinct()
        assertEquals(listOf(WaitPhase.HOST_GOING_DOWN, WaitPhase.WAIT_PING, WaitPhase.WAIT_PORT), phases)
        assertEquals("Сервер перезагружен, SSH доступен (за 50 с)", PowerTexts.long(PowerAction.REBOOT, r))
    }

    @Test
    fun reboot_neverGoesDown_timesOutInDownPhase() = runTest {
        val prober = Fake({ currentTime }) { Probe.UP }
        val r = PowerFlows.reboot(
            RebootConfig("h", downTimeoutMs = 30_000), prober, { currentTime }, send = { SendOutcome.Sent() },
        ) {}
        assertTrue(r is PowerState.TimedOut)
        assertEquals(WaitPhase.HOST_GOING_DOWN, (r as PowerState.TimedOut).phase)
        assertTrue(PowerTexts.long(PowerAction.REBOOT, r).startsWith("Не ушёл в перезагрузку за 30 с"))
        assertEquals("✗ Не перезагрузился", PowerTexts.short(PowerAction.REBOOT, r))
    }

    @Test
    fun reboot_downButNeverUp_timesOutInUpPhase() = runTest {
        val prober = Fake({ currentTime }) { t -> if (t < 3_000) Probe.UP else Probe.DOWN }
        val r = PowerFlows.reboot(
            RebootConfig("h", upTimeoutMs = 60_000), prober, { currentTime }, send = { SendOutcome.Sent() },
        ) {}
        assertTrue(r is PowerState.TimedOut)
        assertEquals(WaitPhase.WAIT_PING, (r as PowerState.TimedOut).phase)
        assertTrue(PowerTexts.long(PowerAction.REBOOT, r).startsWith("Выключился, но не загрузился за 60 с"))
    }

    @Test
    fun reboot_cancel() = runTest {
        val prober = Fake({ currentTime }) { Probe.UP }
        val states = mutableListOf<PowerState>()
        val job = async { PowerFlows.reboot(RebootConfig("h"), prober, { currentTime }, send = { SendOutcome.Sent() }) { states += it } }
        advanceTimeBy(3_500)
        job.cancel()
        advanceTimeBy(10_000)
        assertEquals(PowerState.Cancelled(commandSent = true), states.last())
    }

    // ───── быстрая проверка «в сети ли сервер» ─────

    @Test
    fun probeHostState_cases() = runTest {
        assertEquals(HostState.ONLINE, probeHostState(Fake({ 0 }) { Probe.UP }, "h", 22))
        // ICMP закрыт файрволом, но SSH открыт — сервер в сети
        assertEquals(HostState.ONLINE, probeHostState(Fake({ 0 }, tcp = { true }) { Probe.DOWN }, "h", 22))
        assertEquals(HostState.OFFLINE, probeHostState(Fake({ 0 }) { Probe.DOWN }, "h", 22))
        // у телефона нет сети — не «выключен», а «неизвестно»
        assertEquals(HostState.UNKNOWN, probeHostState(Fake({ 0 }) { Probe.UNKNOWN }, "h", 22))
    }
}
