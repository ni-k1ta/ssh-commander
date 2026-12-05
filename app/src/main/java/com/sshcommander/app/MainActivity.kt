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
import com.sshcommander.app.data.Backup
import com.sshcommander.app.data.Command
import com.sshcommander.app.data.CommandStore
import com.sshcommander.app.data.Server
import com.sshcommander.app.ui.AppTheme
import com.sshcommander.app.ui.EditScreen
import com.sshcommander.app.ui.KeyScreen
import com.sshcommander.app.ui.ListScreen
import com.sshcommander.app.ui.ServerEditScreen
import com.sshcommander.app.ui.ServersScreen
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
    data object Servers : Screen
    /** [from]: the command editor the server was opened from (we return there). */
    data class ServerEdit(val server: Server, val isNew: Boolean, val from: Edit? = null) : Screen
}

@Composable
private fun App() {
    val ctx = LocalContext.current
    val initial = remember { CommandStore.loadAll(ctx) }
    var servers by remember { mutableStateOf(initial.first) }
    var commands by remember { mutableStateOf(initial.second) }
    var screen by remember { mutableStateOf<Screen>(Screen.List) }

    fun save(newServers: List<Server>, newCommands: List<Command>) {
        val (s, c) = CommandStore.saveAll(ctx, newServers, newCommands)
        servers = s
        commands = c
    }

    fun saveServer(srv: Server) = save(
        if (servers.any { it.id == srv.id }) servers.map { if (it.id == srv.id) srv else it } else servers + srv,
        commands,
    )

    when (val s = screen) {
        Screen.List -> ListScreen(
            commands = commands,
            servers = servers,
            onAdd = { template ->
                // a single server is selected right away; with several, the user chooses
                val c = template ?: Command()
                screen = Screen.Edit(servers.singleOrNull()?.applyTo(c) ?: c, isNew = true)
            },
            onEdit = { screen = Screen.Edit(it, isNew = false) },
            onKey = { screen = Screen.Key() },
            onReorder = { ids ->
                val byId = commands.associateBy { it.id }
                save(servers, ids.mapNotNull { byId[it] } + commands.filter { it.id !in ids })
            },
            onSettings = { screen = Screen.Settings },
            onServers = { screen = Screen.Servers },
            onImport = { content ->
                content.key?.let { CommandStore.saveKey(ctx, it) }
                save(Backup.merge(servers, content.servers) { it.id }, Backup.merge(commands, content.commands))
            },
        )
        is Screen.Edit -> {
            BackHandler { screen = Screen.List }
            EditScreen(
                initial = s.command,
                isNew = s.isNew,
                servers = servers,
                onSave = { c ->
                    save(servers, if (commands.any { it.id == c.id }) commands.map { if (it.id == c.id) c else it } else commands + c)
                    screen = Screen.List
                },
                onDelete = {
                    save(servers, commands.filter { it.id != s.command.id })
                    screen = Screen.List
                },
                onNewServer = { draft -> screen = Screen.ServerEdit(Server(), isNew = true, from = s.copy(command = draft)) },
                onEditServer = { draft, srv -> screen = Screen.ServerEdit(srv, isNew = false, from = s.copy(command = draft)) },
                onBack = { screen = Screen.List },
            )
        }
        Screen.Servers -> {
            BackHandler { screen = Screen.List }
            ServersScreen(
                servers = servers,
                commands = commands,
                onAdd = { screen = Screen.ServerEdit(Server(), isNew = true) },
                onEdit = { screen = Screen.ServerEdit(it, isNew = false) },
                onBack = { screen = Screen.List },
            )
        }
        is Screen.ServerEdit -> {
            val back: Screen = s.from ?: Screen.Servers
            BackHandler { screen = back }
            ServerEditScreen(
                initial = s.server,
                isNew = s.isNew,
                usedBy = commands.filter { it.serverId == s.server.id },
                onSave = { srv ->
                    saveServer(srv)
                    // back in the command editor: the server is selected there and its data filled in
                    screen = s.from?.let { it.copy(command = srv.applyTo(it.command)) } ?: Screen.Servers
                },
                onDelete = {
                    save(servers.filter { it.id != s.server.id }, commands.filter { it.serverId != s.server.id })
                    screen = when {
                        s.from == null -> Screen.Servers
                        // a new command stays without a server; an existing one was deleted together with it
                        s.from.isNew -> s.from.copy(command = s.from.command.copy(serverId = ""))
                        else -> Screen.List
                    }
                },
                onOpenKey = { draft -> screen = Screen.Key(back = s.copy(server = draft)) },
                // the key is installed on the server and the password no longer works there, so save right away
                onKeyInstalled = { srv -> if (!s.isNew) saveServer(srv) },
                onBack = { screen = back },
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
