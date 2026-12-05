package com.sshcommander.app.power

import android.content.Context
import android.os.SystemClock
import com.sshcommander.app.data.Command
import com.sshcommander.app.data.CommandStore
import com.sshcommander.app.exec.Executor
import com.sshcommander.app.exec.SshRunner
import com.sshcommander.app.exec.WakeOnLan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/** Single entry point for running a command with state tracking: for the app, menu, shortcuts and widgets. */
object PowerRunner {

    fun actionOf(cmd: Command): PowerAction = cmd.powerAction ?: PowerAction.PLAIN

    suspend fun run(
        ctx: Context,
        cmd: Command,
        prober: HostProber = SystemPingProber(),
        emit: (PowerState) -> Unit,
    ): PowerState {
        val clock = { SystemClock.elapsedRealtime() }
        val sendSsh: suspend () -> SendOutcome = {
            try {
                runInterruptible(Dispatchers.IO) { SshRunner.sendAndDetach(cmd, CommandStore.loadKey(ctx)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SendOutcome.Error(SshRunner.describe(e))
            }
        }
        return when (actionOf(cmd)) {
            PowerAction.SHUTDOWN -> PowerFlows.shutdown(
                ShutdownConfig(
                    host = cmd.host,
                    timeoutMs = cmd.shutdownTimeoutSec.coerceAtLeast(5) * 1000L,
                    missesRequired = cmd.shutdownMisses.coerceAtLeast(1),
                ),
                prober, clock, send = sendSsh, emit = emit,
            )
            PowerAction.REBOOT -> PowerFlows.reboot(
                RebootConfig(
                    host = cmd.host,
                    port = cmd.sshPort,
                    downTimeoutMs = cmd.shutdownTimeoutSec.coerceAtLeast(5) * 1000L,
                    missesRequired = cmd.shutdownMisses.coerceAtLeast(1),
                    upTimeoutMs = cmd.bootTimeoutSec.coerceAtLeast(5) * 1000L,
                ),
                prober, clock, send = sendSsh, emit = emit,
            )
            PowerAction.WAKE -> PowerFlows.wake(
                WakeConfig(
                    host = cmd.host,
                    port = cmd.sshPort,
                    timeoutMs = cmd.bootTimeoutSec.coerceAtLeast(5) * 1000L,
                    resendIntervalMs = cmd.wolResendIntervalSec.coerceAtLeast(0) * 1000L,
                    resendWindowMs = cmd.wolResendWindowSec.coerceAtLeast(0) * 1000L,
                ),
                prober, clock,
                sendPacket = { runInterruptible(Dispatchers.IO) { WakeOnLan.send(cmd.mac, cmd.broadcast, cmd.wolPort) } },
                emit = emit,
            )
            PowerAction.PLAIN -> {
                // plain command: same behavior as before (Executor.run), only with the shared state model
                emit(PowerState.Sending)
                val start = clock()
                val r = try {
                    Executor.run(ctx, cmd)
                } catch (e: CancellationException) {
                    emit(PowerState.Cancelled(commandSent = true)); throw e
                }
                val s = if (r.ok) PowerState.Succeeded(clock() - start, r.message) else PowerState.Failed(r.message)
                emit(s)
                s
            }
        }
    }
}
