package com.sshcommander.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.sshcommander.app.data.AppSettings
import com.sshcommander.app.data.Command
import com.sshcommander.app.data.CommandStore
import com.sshcommander.app.data.HostState
import com.sshcommander.app.data.HostStatus
import com.sshcommander.app.data.RunResult
import com.sshcommander.app.data.ServerToggle
import com.sshcommander.app.exec.AppScope
import com.sshcommander.app.exec.Executor
import com.sshcommander.app.power.PowerJobs
import com.sshcommander.app.ui.AppTheme
import com.sshcommander.app.ui.ConfirmRunDialog
import com.sshcommander.app.ui.HostStateText
import com.sshcommander.app.ui.PowerStatusCard
import com.sshcommander.app.ui.rememberPowerEntries
import com.sshcommander.app.ui.rememberPowerStarter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Transparent window over the home screen.
 *  - from the menu widget: a menu of all commands;
 *  - from a shortcut / command widget (EXTRA_ID): runs one command (with confirmation if enabled);
 *  - from the toggle / tile (EXTRA_TOGGLE): checks whether the server is online and offers the right action.
 * Shutdown/power-on with waiting go through PowerService: the window can be closed,
 * the progress stays in the notification and on the widget.
 */
class QuickMenuActivity : ComponentActivity() {

    private var running by mutableStateOf<String?>(null)
    private var result by mutableStateOf<Pair<String, RunResult>?>(null)
    /** Actions started/opened in this window, whose status is shown (id → since when). */
    private var watched by mutableStateOf(mapOf<String, Long>())
    private var confirm by mutableStateOf<Command?>(null)
    private var checking by mutableStateOf(false)

    companion object {
        const val EXTRA_TOGGLE = "toggle_host"

        fun toggleIntent(ctx: Context, host: String): Intent =
            Intent(ctx, QuickMenuActivity::class.java).setAction("toggle:$host").putExtra(EXTRA_TOGGLE, host)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val all = CommandStore.load(this)
        val autoRunId = intent.getStringExtra(Shortcuts.EXTRA_ID)
        val toggle = intent.getStringExtra(EXTRA_TOGGLE)?.let { ServerToggle.find(all, it) }
        val commands = when {
            autoRunId != null -> all.filter { it.id == autoRunId }
            toggle != null -> listOfNotNull(toggle.wake, toggle.shutdown)
            else -> all
        }
        HostStatus.load(this)

        setContent {
            AppTheme {
                val entries = rememberPowerEntries()
                val statuses by HostStatus.flow.collectAsState()
                val startPower = rememberPowerStarter()
                val statusMode = remember { AppSettings.statusMode(this@QuickMenuActivity) }

                fun start(c: Command) {
                    if (PowerJobs.isRunning(c.id)) { watch(c.id); return } // already running: just show it
                    if (c.powerAction != null) {
                        watch(c.id)
                        if (!startPower(c)) Toast.makeText(this, tr("Не удалось запустить", "Could not start"), Toast.LENGTH_SHORT).show()
                    } else runPlain(c)
                }

                /** [oneTap]: a one-tap launch (shortcut, command widget, toggle); only here is confirmation asked. */
                fun request(c: Command, oneTap: Boolean) {
                    if (PowerJobs.isRunning(c.id)) { watch(c.id); return }
                    if (oneTap && AppSettings.needsConfirm(c)) confirm = c else start(c)
                }

                LaunchedEffect(Unit) {
                    when {
                        autoRunId != null -> {
                            val c = commands.firstOrNull()
                            if (c != null) request(c, oneTap = true) else {
                                Toast.makeText(this@QuickMenuActivity, tr("Команда не найдена", "Command not found"), Toast.LENGTH_SHORT).show()
                                finish()
                            }
                        }
                        intent.hasExtra(EXTRA_TOGGLE) && toggle == null -> {
                            Toast.makeText(this@QuickMenuActivity, tr("Для сервера нет команд включения/выключения", "The server has no power-on or shutdown commands"), Toast.LENGTH_LONG).show()
                            finish()
                        }
                        toggle != null -> {
                            // something is already running: show its progress, start nothing
                            val running = commands.firstOrNull { PowerJobs.isRunning(it.id) }
                            if (running != null) { watch(running.id); return@LaunchedEffect }
                            // checks from the home screen are off: the user picks the action
                            if (!statusMode.outsideApp) return@LaunchedEffect
                            checking = true
                            val state = HostStatus.refresh(this@QuickMenuActivity, toggle.host, toggle.port)
                            checking = false
                            toggle.actionFor(state)?.let { request(it, oneTap = true) }
                        }
                    }
                }
                // the action started here finished successfully: close the window, as before
                val watchedEntries = watched.mapNotNull { (id, since) -> entries[id]?.takeIf { it.active || it.startedAt >= since } }
                LaunchedEffect(watchedEntries.map { it.active to it.ok }) {
                    if (watchedEntries.isNotEmpty() && watchedEntries.all { !it.active && it.ok == true }) {
                        delay(2000)
                        if (!isFinishing) finish()
                    }
                }
                QuickMenu(
                    title = if (toggle != null) tr("Сервер ${toggle.label}", "Server ${toggle.label}") else tr("Сервер", "Server"),
                    header = if (toggle != null) ({
                        if (checking) Text(tr("Проверяем, в сети ли сервер…", "Checking whether the server is online…"), style = MaterialTheme.typography.bodyMedium)
                        else if (statusMode.outsideApp) HostStateText(statuses[toggle.host.lowercase()], long = true)
                        else if (statusMode.show) Column {
                            HostStateText(statuses[toggle.host.lowercase()], long = true)
                            Text(tr("Последняя проверка из приложения. Выберите действие.", "Last check from the app. Pick an action."), style = MaterialTheme.typography.bodySmall)
                        }
                        else Text(tr("Проверка статуса отключена в настройках — выберите действие.", "Status checks are off in the settings: pick an action."), style = MaterialTheme.typography.bodyMedium)
                    }) else null,
                    commands = commands,
                    statuses = if (statusMode.show) statuses else emptyMap(),
                    running = running,
                    result = result,
                    power = watchedEntries,
                    activeIds = entries.values.filter { it.active }.map { it.commandId }.toSet(),
                    onRun = { request(it, oneTap = false) }, // picked from the list deliberately, no confirmation
                    onCancel = { PowerJobs.cancel(it) },
                    onOpenApp = {
                        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        finish()
                    },
                    onClose = ::finish,
                )
                confirm?.let { c ->
                    ConfirmRunDialog(
                        c,
                        onConfirm = { confirm = null; start(c) },
                        onDismiss = {
                            confirm = null
                            if (autoRunId != null) finish() // changed their mind on the home screen: just close
                        },
                    )
                }
            }
        }
    }

    private fun watch(id: String) {
        if (id !in watched) watched = watched + (id to System.currentTimeMillis() - 500)
    }

    /** Plain commands: behavior as before. */
    private fun runPlain(c: Command) {
        if (running != null) return
        running = c.id
        result = null
        val appCtx = applicationContext
        AppScope.launch {
            val r = Executor.run(appCtx, c)
            if (isFinishing || isDestroyed) {
                // the window is already closed: report the result with a toast
                Toast.makeText(appCtx, "${c.name}: " + r.message.lineSequence().first(), Toast.LENGTH_LONG).show()
                return@launch
            }
            running = null
            result = c.name to r
            if (r.ok) {
                delay(1400)
                if (!isFinishing) finish()
            }
        }
    }
}

@Composable
private fun QuickMenu(
    title: String,
    header: (@Composable () -> Unit)?,
    commands: List<Command>,
    statuses: Map<String, HostStatus.Info>,
    running: String?,
    result: Pair<String, RunResult>?,
    power: List<PowerJobs.Entry>,
    activeIds: Set<String>,
    onRun: (Command) -> Unit,
    onCancel: (String) -> Unit,
    onOpenApp: () -> Unit,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(28.dp), tonalElevation = 6.dp) {
            Column(Modifier.padding(vertical = 16.dp).width(300.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
                )
                header?.let { Box(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp)) { it() } }
                if (commands.isEmpty()) {
                    Text(
                        tr("Команд пока нет. Добавьте их в приложении.", "No commands yet. Add them in the app."),
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
                commands.forEach { c ->
                    val busy = running == c.id || c.id in activeIds
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = running == null && !busy) { onRun(c) }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            Modifier.size(40.dp).background(Color(c.icon.color), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(painterResource(c.icon.res), null, tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                c.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (header == null) c.statusHost?.let { h -> HostStateText(statuses[h.lowercase()]) }
                        }
                        if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    }
                }
                power.forEach { e ->
                    PowerStatusCard(
                        e,
                        title = e.name,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        onCancel = { onCancel(e.commandId) },
                    )
                }
                result?.let { (name, r) ->
                    Surface(
                        color = if (r.ok) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                    ) {
                        Text(
                            (if (r.ok) "✓ " else "✗ ") + "$name\n" + r.message,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 8,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
                if (power.any { it.active }) {
                    Text(
                        tr("Окно можно закрыть — ход выполнения останется в уведомлении и на виджете.", "You can close this window: progress stays in the notification and on the widget."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                    )
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onOpenApp) { Text(tr("Настроить", "Set up")) }
                    TextButton(onClick = onClose) { Text(tr("Закрыть", "Close")) }
                }
            }
        }
    }
}
