package com.sshcommander.app.exec

import android.content.Context
import com.sshcommander.app.data.Command
import com.sshcommander.app.data.CommandStore
import com.sshcommander.app.data.CommandType
import com.sshcommander.app.data.RunResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

/** Скоуп уровня процесса: команда доработает, даже если окно закрыли. */
val AppScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

object Executor {
    suspend fun run(ctx: Context, cmd: Command): RunResult = withContext(Dispatchers.IO) {
        try {
            when (cmd.type) {
                CommandType.WOL -> {
                    WakeOnLan.send(cmd.mac, cmd.broadcast, cmd.wolPort)
                    RunResult(true, "Пакет пробуждения отправлен на ${cmd.mac.uppercase()}")
                }
                CommandType.SSH -> SshRunner.run(cmd, CommandStore.loadKey(ctx))
            }
        } catch (e: Exception) {
            RunResult(false, SshRunner.describe(e))
        }
    }
}
