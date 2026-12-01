package com.sshcommander.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.sshcommander.app.data.Command
import com.sshcommander.app.data.CommandStore
import com.sshcommander.app.data.ServerInfo
import com.sshcommander.app.data.AuthType
import com.sshcommander.app.data.Backup
import com.sshcommander.app.ui.switchedToKey
import com.sshcommander.app.ui.AppTheme
import com.sshcommander.app.ui.EditScreen
import com.sshcommander.app.ui.KeyScreen
import com.sshcommander.app.ui.ListScreen
import com.sshcommander.app.ui.SettingsScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { AppTheme { App() } }
    }
}

private sealed interface Screen {
    data object List : Screen
    data class Edit(val command: Command, val isNew: Boolean) : Screen
    data class Key(val back: Screen = List) : Screen
    data object Settings : Screen
}

@Composable
private fun App() {
    val ctx = LocalContext.current
    var commands by remember { mutableStateOf(CommandStore.load(ctx)) }
    var screen by remember { mutableStateOf<Screen>(Screen.List) }

    fun save(list: List<Command>) {
        commands = list
        CommandStore.save(ctx, list)
    }

    when (val s = screen) {
        Screen.List -> ListScreen(
            commands = commands,
            onAdd = { template ->
                // данные сервера (IP, пользователь, MAC…) из уже сохранённых команд
                screen = Screen.Edit(ServerInfo.prefill(template ?: Command(), commands), isNew = true)
            },
            onEdit = { screen = Screen.Edit(it, isNew = false) },
            onKey = { screen = Screen.Key() },
            onMove = { from, to ->
                if (to in commands.indices) save(commands.toMutableList().apply { add(to, removeAt(from)) })
            },
            onSettings = { screen = Screen.Settings },
            onImport = { content ->
                content.key?.let { CommandStore.saveKey(ctx, it) }
                save(Backup.merge(commands, content.commands))
            },
        )
        is Screen.Edit -> {
            BackHandler { screen = Screen.List }
            EditScreen(
                initial = s.command,
                isNew = s.isNew,
                servers = ServerInfo.collect(commands.filter { it.id != s.command.id }),
                onSave = { c ->
                    save(if (commands.any { it.id == c.id }) commands.map { if (it.id == c.id) c else it } else commands + c)
                    screen = Screen.List
                },
                onDelete = {
                    save(commands.filter { it.id != s.command.id })
                    screen = Screen.List
                },
                onOpenKey = { draft -> screen = Screen.Key(back = Screen.Edit(draft, s.isNew)) },
                onKeyInstalled = { draft ->
                    // ключ работает — переводим на него и остальные команды этого сервера и пользователя
                    save(commands.map { c ->
                        if (c.authType == AuthType.PASSWORD && c.host.equals(draft.host, true) && c.user == draft.user) {
                            c.switchedToKey()
                        } else c
                    })
                },
                onBack = { screen = Screen.List },
            )
        }
        is Screen.Key -> {
            BackHandler { screen = s.back }
            KeyScreen(onBack = { screen = s.back })
        }
        Screen.Settings -> {
            BackHandler { screen = Screen.List }
            SettingsScreen(onBack = { screen = Screen.List })
        }
    }
}
