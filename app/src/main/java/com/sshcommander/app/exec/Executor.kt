package com.sshcommander.app.exec

import com.sshcommander.app.tr
import android.content.Context
import com.sshcommander.app.data.Command
import com.sshcommander.app.data.CommandStore
import com.sshcommander.app.data.CommandType
import com.sshcommander.app.data.RunResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

/** Process-wide scope: the command finishes even if the window was closed. */
val AppScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

object Executor {
    suspend fun run(ctx: Context, cmd: Command): RunResult = withContext(Dispatchers.IO) {
        try {
            when (cmd.type) {
                CommandType.WOL -> {
                    WakeOnLan.send(cmd.mac, cmd.broadcast, cmd.wolPort)
                    RunResult(true, tr("Пакет пробуждения отправлен на ${cmd.mac.uppercase()}", "Wake-up packet sent to ${cmd.mac.uppercase()}"))
                }
                CommandType.SSH -> SshRunner.run(cmd, CommandStore.loadKey(ctx))
            }
        } catch (e: Exception) {
            RunResult(false, SshRunner.describe(e))
        }
    }
}
