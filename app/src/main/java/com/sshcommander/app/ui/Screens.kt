@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.sshcommander.app.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sshcommander.app.R
import com.sshcommander.app.Shortcuts
import com.sshcommander.app.data.AuthType
import com.sshcommander.app.data.Command
import com.sshcommander.app.data.CommandIcon
import com.sshcommander.app.data.CommandStore
import com.sshcommander.app.data.CommandType
import com.sshcommander.app.data.RunResult
import com.sshcommander.app.data.AppSettings
import com.sshcommander.app.data.StatusMode
import com.sshcommander.app.data.Backup
import com.sshcommander.app.data.HostStatus
import com.sshcommander.app.data.KnownHosts
import com.sshcommander.app.data.WaitMode
import com.sshcommander.app.net.ServerNetParser
import com.sshcommander.app.data.ServerInfo
import com.sshcommander.app.exec.Executor
import com.sshcommander.app.exec.SshRunner
import com.sshcommander.app.exec.WakeOnLan
import com.sshcommander.app.power.PowerJobs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ───────────────────────────── Список команд ─────────────────────────────

@Composable
fun ListScreen(
    commands: List<Command>,
    onAdd: (Command?) -> Unit,
    onEdit: (Command) -> Unit,
    onKey: () -> Unit,
    onMove: (Int, Int) -> Unit,
    onImport: (Backup.Content) -> Unit,
    onSettings: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(setOf<String>()) }
    var result by remember { mutableStateOf<Pair<String, RunResult>?>(null) }
    var topMenu by remember { mutableStateOf(false) }
    var backup by remember { mutableStateOf<BackupAction?>(null) }
    val entries = rememberPowerEntries()
    val startPower = rememberPowerStarter()
    val statuses by HostStatus.flow.collectAsState()
    val statusMode = remember { AppSettings.statusMode(ctx) }

    // пока список на экране — проверяем, в сети ли серверы (раз в 15 с)
    val hosts = commands.mapNotNull { c -> c.statusHost?.let { it to c.sshPort } }
        .distinctBy { it.first.lowercase() }
    if (statusMode.inApp) LaunchedEffect(hosts) {
        HostStatus.load(ctx)
        while (true) {
            hosts.forEach { (h, port) ->
                val busy = commands.any { it.statusHost.equals(h, true) && entries[it.id]?.active == true }
                if (!busy) launch { HostStatus.refresh(ctx, h, port) }
            }
            kotlinx.coroutines.delay(15_000)
        }
    }

    // действие с ожиданием завершилось, пока экран открыт, — показываем итог диалогом
    var prevActive by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(entries) {
        val nowActive = entries.values.filter { it.active }.map { it.commandId }.toSet()
        (prevActive - nowActive).forEach { id ->
            entries[id]?.let { e -> result = e.name to RunResult(e.ok == true, e.longText) }
        }
        prevActive = nowActive
    }

    // в приложении команду выбирают осознанно — подтверждение не спрашиваем (оно для запуска в одно касание)
    fun run(c: Command) {
        if (c.id in running || entries[c.id]?.active == true) return
        if (c.powerAction != null) {
            if (!startPower(c)) result = c.name to RunResult(false, "Не удалось запустить фоновое выполнение")
            return
        }
        running = running + c.id
        scope.launch {
            val r = Executor.run(ctx, c)
            running = running - c.id
            result = c.name to r
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("SSH Commander") },
                actions = {
                    IconButton(onClick = onKey) { Icon(painterResource(R.drawable.ic_key), "SSH-ключ") }
                    Box {
                        IconButton(onClick = { topMenu = true }) { Icon(Icons.Default.MoreVert, "Ещё") }
                        DropdownMenu(expanded = topMenu, onDismissRequest = { topMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Экспорт в файл") },
                                enabled = commands.isNotEmpty(),
                                onClick = { topMenu = false; backup = BackupAction.EXPORT },
                            )
                            DropdownMenuItem(
                                text = { Text("Импорт из файла") },
                                onClick = { topMenu = false; backup = BackupAction.IMPORT },
                            )
                            DropdownMenuItem(
                                text = { Text("Настройки") },
                                onClick = { topMenu = false; onSettings() },
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onAdd(null) },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Добавить") },
            )
        },
    ) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = pad.calculateTopPadding() + 8.dp,
                bottom = pad.calculateBottomPadding() + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (commands.isEmpty()) item { EmptyState(onAdd) }
            itemsIndexed(commands, key = { _, c -> c.id }) { i, c ->
                CommandCard(
                    c = c,
                    isRunning = c.id in running || entries[c.id]?.active == true,
                    power = entries[c.id]?.takeIf { c.powerAction != null },
                    hostState = if (statusMode.show) c.statusHost?.let { statuses[it.lowercase()] } else null,
                    onRun = { run(c) },
                    onClick = { onEdit(c) },
                    onUp = if (i > 0) ({ onMove(i, i - 1) }) else null,
                    onDown = if (i < commands.lastIndex) ({ onMove(i, i + 1) }) else null,
                )
            }
            if (commands.isNotEmpty()) item { HintCard() }
        }
    }

    result?.let { (name, r) -> ResultDialog(name, r) { result = null } }
    backup?.let { a -> BackupFlow(a, commands, onImport = onImport, onDone = { backup = null }) }
}

@Composable
fun IconBadge(icon: CommandIcon, size: Int = 44) {
    Box(
        Modifier.size(size.dp).background(Color(icon.color), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon.res), null, tint = Color.White, modifier = Modifier.size((size * 0.52f).dp))
    }
}

@Composable
private fun CommandCard(
    c: Command,
    isRunning: Boolean,
    power: PowerJobs.Entry?,
    hostState: HostStatus.Info?,
    onRun: () -> Unit,
    onClick: () -> Unit,
    onUp: (() -> Unit)?,
    onDown: (() -> Unit)?,
) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
      Column {
        Row(
            Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(c.icon)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    c.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (hostState != null) HostStateText(hostState)
            }
            if (isRunning) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
                }
            } else {
                IconButton(onClick = onRun) {
                    Icon(Icons.Default.PlayArrow, "Выполнить", tint = MaterialTheme.colorScheme.primary)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Ещё") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (Shortcuts.canPin(ctx)) DropdownMenuItem(
                        text = { Text("Ярлык на рабочий стол") },
                        onClick = { menu = false; Shortcuts.pin(ctx, c) },
                    )
                    if (onUp != null) DropdownMenuItem(text = { Text("Переместить выше") }, onClick = { menu = false; onUp() })
                    if (onDown != null) DropdownMenuItem(text = { Text("Переместить ниже") }, onClick = { menu = false; onDown() })
                }
            }
        }
        when {
            power == null -> {}
            power.active -> PowerStatusCard(
                power,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                onCancel = { PowerJobs.cancel(c.id) },
            )
            else -> Text(
                "Последний запуск: ${power.shortText} · " +
                    java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(power.updatedAt)),
                style = MaterialTheme.typography.bodySmall,
                color = when (power.ok) {
                    true -> MaterialTheme.colorScheme.primary
                    false -> MaterialTheme.colorScheme.error
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(start = 72.dp, end = 16.dp, bottom = 12.dp),
            )
        }
      }
    }
}

@Composable
private fun EmptyState(onAdd: (Command?) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Команд пока нет", style = MaterialTheme.typography.titleMedium)
            Text("Начните с готовых шаблонов — останется вписать адрес вашего сервера.")
            FilledTonalButton(
                onClick = {
                    onAdd(Command(name = "Включить сервер", type = CommandType.WOL, icon = CommandIcon.WAKE))
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Включение (Wake-on-LAN)") }
            FilledTonalButton(
                onClick = {
                    onAdd(
                        Command(
                            name = "Выключить сервер", type = CommandType.SSH, icon = CommandIcon.POWER,
                            script = "sudo systemctl poweroff", waitMode = WaitMode.SHUTDOWN, confirmRun = true,
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Выключение (SSH)") }
        }
    }
}

@Composable
private fun HintCard() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Быстрый запуск", style = MaterialTheme.typography.titleSmall)
            Text(
                "• Виджет «SSH Commander» на рабочем столе: одна команда со статусом выполнения или меню всех команд.\n" +
                    "• Зажмите иконку приложения: первые 4 команды появятся в меню.\n" +
                    "• «⋮ → Ярлык на рабочий стол»: команда в один тап.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ResultDialog(name: String, r: RunResult, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        title = { Text((if (r.ok) "✓ " else "✗ ") + name) },
        text = {
            SelectionContainer {
                Text(
                    r.message,
                    fontFamily = if (r.message.contains('\n')) FontFamily.Monospace else FontFamily.Default,
                    fontSize = 13.sp,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            }
        },
    )
}

@Composable
private fun ResultCard(r: RunResult) {
    Surface(
        color = if (r.ok) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        SelectionContainer {
            Text(
                (if (r.ok) "✓ " else "✗ ") + r.message,
                fontSize = 13.sp,
                modifier = Modifier.padding(14.dp),
            )
        }
    }
}

// ───────────────────────────── Редактор ─────────────────────────────

private fun validate(d: Command): String? = when {
    d.name.isBlank() -> "Укажите название"
    d.type == CommandType.WOL && !WakeOnLan.isValidMac(d.mac) -> "Укажите MAC-адрес в формате AA:BB:CC:DD:EE:FF"
    d.type == CommandType.WOL && d.wolPort !in 1..65535 -> "Неверный порт"
    d.type == CommandType.SSH && d.host.isBlank() -> "Укажите адрес сервера"
    d.type == CommandType.SSH && d.sshPort !in 1..65535 -> "Неверный порт"
    d.type == CommandType.SSH && d.user.isBlank() -> "Укажите пользователя"
    d.type == CommandType.SSH && d.script.isBlank() -> "Укажите команду"
    d.type == CommandType.WOL && d.waitForBoot && d.host.isBlank() -> "Укажите IP сервера, чтобы дождаться включения"
    d.type == CommandType.WOL && d.waitForBoot && d.sshPort !in 1..65535 -> "Неверный порт SSH"
    d.type == CommandType.WOL && d.waitForBoot && d.bootTimeoutSec !in 10..3600 -> "Таймаут включения: от 10 до 3600 с"
    d.type == CommandType.WOL && d.waitForBoot && d.wolResendIntervalSec !in 1..600 -> "Интервал повтора пакета: от 1 до 600 с"
    d.type == CommandType.SSH && d.waitMode != WaitMode.NONE && d.shutdownTimeoutSec !in 10..3600 -> "Таймаут выключения: от 10 до 3600 с"
    d.type == CommandType.SSH && d.waitMode != WaitMode.NONE && d.shutdownMisses !in 1..60 -> "Проверок подряд без ответа: от 1 до 60"
    d.type == CommandType.SSH && d.waitMode == WaitMode.REBOOT && d.bootTimeoutSec !in 10..3600 -> "Таймаут загрузки: от 10 до 3600 с"
    else -> null
}

@Composable
fun EditScreen(
    initial: Command,
    isNew: Boolean,
    servers: List<ServerInfo>,
    onSave: (Command) -> Unit,
    onDelete: () -> Unit,
    onOpenKey: (Command) -> Unit,
    onKeyInstalled: (Command) -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var d by remember(initial) { mutableStateOf(initial) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<RunResult?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    val entries = rememberPowerEntries()
    val startPower = rememberPowerStarter()
    var powerSince by remember { mutableStateOf<Long?>(if (entries[initial.id]?.active == true) 0L else null) }
    val error = validate(d.normalized())

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "Новая команда" else "Редактирование") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
                },
                actions = {
                    if (!isNew) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Удалить") }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                d.name, { d = d.copy(name = it) },
                label = { Text("Название") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )

            ServerSuggestions(
                servers = servers,
                draft = d,
                prefilled = isNew && servers.any { it.matches(initial) },
                onApply = { d = it.applyTo(d) },
            )

            Text("Иконка", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CommandIcon.entries.forEach { icon ->
                    val selected = d.icon == icon
                    Box(
                        Modifier
                            .border(
                                if (selected) 3.dp else 0.dp,
                                if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                CircleShape,
                            )
                            .padding(4.dp)
                            .clickable { d = d.copy(icon = icon) },
                    ) { IconBadge(icon, 40) }
                }
            }

            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val types = listOf(CommandType.WOL to "Wake-on-LAN", CommandType.SSH to "SSH-скрипт")
                types.forEachIndexed { i, (t, label) ->
                    SegmentedButton(
                        selected = d.type == t,
                        onClick = { d = d.copy(type = t) },
                        shape = SegmentedButtonDefaults.itemShape(i, types.size),
                    ) { Text(label) }
                }
            }

            when (d.type) {
                CommandType.WOL -> WolFields(d, onChange = { d = it }, onScan = { scanning = true })
                CommandType.SSH -> SshFields(
                    d, onChange = { d = it }, onOpenKey = { onOpenKey(d) }, onScan = { scanning = true },
                    onKeyInstalled = { updated -> d = updated; onKeyInstalled(updated) },
                )
            }

            CheckRow("Подтверждение при запуске в одно касание", d.confirmRun) { d = d.copy(confirmRun = it) }
            Hint(
                if (AppSettings.confirmEnabled(ctx))
                    "Защита от случайного нажатия: виджет этой команды, ярлык на рабочем столе, переключатель и плитка в шторке. " +
                        "В меню виджета и в приложении не спрашивается."
                else "Подтверждения сейчас отключены для всех команд в настройках приложения."
            )

            if (error != null) {
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            testResult?.let { ResultCard(it) }
            val power = powerSince?.let { since -> entries[d.id]?.takeIf { it.active || it.startedAt >= since } }
            power?.let { PowerStatusCard(it, onCancel = { PowerJobs.cancel(d.id) }) }
            val powerActive = entries[d.id]?.active == true

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        testResult = null
                        val cmd = d.normalized()
                        if (cmd.powerAction != null) {
                            powerSince = System.currentTimeMillis() - 500
                            if (!startPower(cmd)) testResult = RunResult(false, "Не удалось запустить фоновое выполнение")
                            return@OutlinedButton
                        }
                        testing = true
                        scope.launch {
                            testResult = Executor.run(ctx, cmd)
                            testing = false
                        }
                    },
                    enabled = error == null && !testing && !powerActive,
                    modifier = Modifier.weight(1f),
                ) {
                    if (testing || powerActive) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text("Выполнить сейчас")
                }
                Button(
                    onClick = { onSave(d.normalized()) },
                    enabled = error == null,
                    modifier = Modifier.weight(1f),
                ) { Text("Сохранить") }
            }
            Spacer(Modifier.navigationBarsPadding().height(8.dp))
        }
    }

    if (scanning) {
        ScanDialog(
            onPick = { f, subnet ->
                scanning = false
                d = d.copy(
                    host = f.ip,
                    sshPort = f.port,
                    // broadcast по умолчанию заменяем на broadcast своей подсети — надёжнее для WoL
                    broadcast = if (d.broadcast.isBlank() || d.broadcast == "255.255.255.255") subnet.broadcastText else d.broadcast,
                )
            },
            onDismiss = { scanning = false },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить «${initial.name}»?") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun PortField(value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier, label: String = "Порт") {
    var text by remember { mutableStateOf(value.toString()) }
    // значение поменяли снаружи (например, подставили данные сервера) — обновляем текст
    if ((text.toIntOrNull() ?: 0) != value) text = value.toString()
    OutlinedTextField(
        text,
        { t ->
            val digits = t.filter { it.isDigit() }.take(5)
            text = digits
            onChange(digits.toIntOrNull() ?: 0)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ScanButton(onScan: () -> Unit) {
    IconButton(onClick = onScan) { Icon(Icons.Default.Search, "Найти сервер в сети") }
}

@Composable
private fun WolFields(d: Command, onChange: (Command) -> Unit, onScan: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var fetching by remember { mutableStateOf(false) }
    var fetchMsg by remember { mutableStateOf<String?>(null) }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        IpField(
            d.host, { onChange(d.copy(host = it)) }, label = "IP сервера",
            modifier = Modifier.weight(1f), trailing = { ScanButton(onScan) },
        )
        PortField(d.sshPort, { onChange(d.copy(sshPort = it)) }, Modifier.width(100.dp), label = "Порт SSH")
    }
    Hint("🔍 — найти сервер в локальной сети. IP нужен, чтобы дождаться включения и получить MAC с сервера.")

    MacField(d.mac, { onChange(d.copy(mac = it)) }, Modifier.fillMaxWidth())
    OutlinedButton(
        enabled = !fetching && d.host.isNotBlank(),
        onClick = {
            if (d.user.isBlank()) {
                fetchMsg = "Нужны данные для входа по SSH: выберите сервер в «Данные сервера» выше " +
                    "или сначала создайте SSH-команду для этого сервера."
                return@OutlinedButton
            }
            fetching = true; fetchMsg = null
            scope.launch {
                fetchMsg = try {
                    val ssh = d.normalized().copy(type = CommandType.SSH)
                    val out = withContext(Dispatchers.IO) {
                        SshRunner.capture(ssh, CommandStore.loadKey(ctx), ServerNetParser.SERVER_NET_SCRIPT)
                    }
                    val net = ServerNetParser.parse(out, ssh.host) ?: error("не удалось разобрать вывод `ip` на сервере")
                    onChange(d.copy(mac = net.mac, broadcast = net.broadcast ?: d.broadcast))
                    "✓ Интерфейс ${net.iface}: MAC ${net.mac}" + (net.broadcast?.let { ", broadcast $it" } ?: "")
                } catch (e: Exception) {
                    "✗ " + SshRunner.describe(e)
                }
                fetching = false
            }
        },
    ) {
        if (fetching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        else Text("Получить MAC и broadcast с сервера")
    }
    fetchMsg?.let { Hint(it) }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        IpField(
            d.broadcast, { onChange(d.copy(broadcast = it)) }, label = "Broadcast-адрес",
            placeholder = "192.168.1.255", modifier = Modifier.weight(1f),
        )
        PortField(d.wolPort, { onChange(d.copy(wolPort = it)) }, Modifier.width(100.dp))
    }
    Hint(
        "Пакет пробуждения доходит, только когда телефон в той же сети, что и сервер (домашний Wi-Fi). " +
            "На сервере WoL должен быть включён в BIOS и в системе (ethtool -s <интерфейс> wol g)."
    )

    CheckRow("Ждать включения (ping, затем SSH)", d.waitForBoot) { onChange(d.copy(waitForBoot = it)) }
    if (d.waitForBoot) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PortField(d.bootTimeoutSec, { onChange(d.copy(bootTimeoutSec = it)) }, Modifier.weight(1f), label = "Таймаут, с")
            PortField(d.wolResendIntervalSec, { onChange(d.copy(wolResendIntervalSec = it)) }, Modifier.weight(1f), label = "Повтор, с")
            PortField(d.wolResendWindowSec, { onChange(d.copy(wolResendWindowSec = it)) }, Modifier.weight(1f), label = "Повторять, с")
        }
        Hint(
            "Пакет повторяется каждые «Повтор» секунд в течение первых «Повторять» секунд, пока сервер не ответит на ping. " +
                "«Включён» — только когда открылся порт SSH."
        )
    }
}

/** Подсказки «данные сервера» из других команд: чип подставляет IP, порт, пользователя, MAC и т. д. */
@Composable
private fun ServerSuggestions(servers: List<ServerInfo>, draft: Command, prefilled: Boolean, onApply: (ServerInfo) -> Unit) {
    val others = servers.filter { !it.matches(draft) }
    if (others.isEmpty()) {
        if (prefilled) Hint("Данные сервера подставлены из сохранённых команд — проверьте их ниже.")
        return
    }
    Text("Данные сервера", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        others.forEach { s -> AssistChip(onClick = { onApply(s) }, label = { Text(s.label) }) }
    }
    Hint("Подставить адрес, порт, пользователя, способ входа и MAC из уже сохранённых команд.")
}

@Composable
private fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) },
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(12.dp))
        Text(text)
    }
}

/** Перевести команду на вход по ключу (пароль больше не нужен; для sudo он остаётся отдельно). */
fun Command.switchedToKey(): Command = copy(
    authType = AuthType.KEY,
    password = "",
    sudoPassword = if (sudoWithPassword && sudoPassword.isEmpty()) password else sudoPassword,
)

@Composable
private fun SshFields(
    d: Command,
    onChange: (Command) -> Unit,
    onOpenKey: () -> Unit,
    onScan: () -> Unit,
    onKeyInstalled: (Command) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var showPw by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var installMsg by remember { mutableStateOf<String?>(null) }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        IpField(
            d.host, { onChange(d.copy(host = it)) }, label = "Адрес сервера",
            modifier = Modifier.weight(1f), trailing = { ScanButton(onScan) },
        )
        PortField(d.sshPort, { onChange(d.copy(sshPort = it)) }, Modifier.width(100.dp))
    }
    OutlinedTextField(
        d.user, { onChange(d.copy(user = it)) },
        label = { Text("Пользователь") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        modifier = Modifier.fillMaxWidth(),
    )

    Text("Вход", style = MaterialTheme.typography.labelLarge)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        val auths = listOf(AuthType.PASSWORD to "Пароль", AuthType.KEY to "Ключ приложения")
        auths.forEachIndexed { i, (a, label) ->
            SegmentedButton(
                selected = d.authType == a,
                onClick = { onChange(d.copy(authType = a)) },
                shape = SegmentedButtonDefaults.itemShape(i, auths.size),
            ) { Text(label) }
        }
    }
    when (d.authType) {
        AuthType.PASSWORD -> {
            OutlinedTextField(
                d.password, { onChange(d.copy(password = it)) },
                label = { Text("Пароль SSH") }, singleLine = true,
                visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = { TextButton(onClick = { showPw = !showPw }) { Text(if (showPw) "Скрыть" else "Показать") } },
                modifier = Modifier.fillMaxWidth(),
            )
            // как ssh-copy-id: один раз входим по паролю, ставим ключ, проверяем вход по ключу
            OutlinedButton(
                enabled = !installing && d.host.isNotBlank() && d.user.isNotBlank() && d.password.isNotEmpty(),
                onClick = {
                    installing = true; installMsg = null
                    scope.launch {
                        installMsg = try {
                            val cmd = d.normalized()
                            withContext(Dispatchers.IO) {
                                val key = CommandStore.loadKey(ctx) ?: SshRunner.generateKey().also { CommandStore.saveKey(ctx, it) }
                                SshRunner.installKey(cmd, key)
                            }
                            onKeyInstalled(d.switchedToKey())
                            "✓ Ключ установлен, вход по ключу работает. Пароль SSH больше не хранится; " +
                                "другие команды этого сервера тоже переведены на ключ."
                        } catch (e: Exception) {
                            "✗ " + SshRunner.describe(e)
                        }
                        installing = false
                    }
                },
            ) {
                if (installing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text("Перейти на вход по ключу")
            }
        }
        AuthType.KEY -> {
            val hasKey = remember { CommandStore.loadKey(ctx) != null }
            Hint(
                if (hasKey) "Используется SSH-ключ приложения. Его публичная часть должна быть добавлена в ~/.ssh/authorized_keys на сервере."
                else "Ключ ещё не создан."
            )
            OutlinedButton(onClick = onOpenKey) { Text(if (hasKey) "Показать ключ" else "Создать ключ") }
        }
    }
    installMsg?.let { Hint(it) }

    OutlinedTextField(
        d.script, { onChange(d.copy(script = it)) },
        label = { Text("Команда / скрипт") },
        minLines = 3,
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        modifier = Modifier.fillMaxWidth(),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            "Выключить" to "sudo systemctl poweroff",
            "Перезагрузить" to "sudo systemctl reboot",
            "Сон" to "sudo systemctl suspend",
            "Аптайм" to "uptime",
        ).forEach { (label, script) ->
            AssistChip(
                onClick = {
                    val mode = Command.suggestedWaitMode(script)
                    onChange(d.copy(script = script, waitMode = mode, confirmRun = d.confirmRun || mode != WaitMode.NONE))
                },
                label = { Text(label) },
            )
        }
    }

    Text("Ждать после команды", style = MaterialTheme.typography.labelLarge)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        val modes = listOf(WaitMode.NONE to "Не ждать", WaitMode.SHUTDOWN to "Выключения", WaitMode.REBOOT to "Перезагрузки")
        modes.forEachIndexed { i, (m, label) ->
            SegmentedButton(
                selected = d.waitMode == m,
                onClick = { onChange(d.copy(waitMode = m)) },
                shape = SegmentedButtonDefaults.itemShape(i, modes.size),
            ) { Text(label, maxLines = 1) }
        }
    }
    if (d.waitMode != WaitMode.NONE) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PortField(
                d.shutdownTimeoutSec, { onChange(d.copy(shutdownTimeoutSec = it)) }, Modifier.weight(1f),
                label = if (d.waitMode == WaitMode.REBOOT) "Выкл., с" else "Таймаут, с",
            )
            PortField(d.shutdownMisses, { onChange(d.copy(shutdownMisses = it)) }, Modifier.weight(1f), label = "Без ответа подряд")
            if (d.waitMode == WaitMode.REBOOT) {
                PortField(d.bootTimeoutSec, { onChange(d.copy(bootTimeoutSec = it)) }, Modifier.weight(1f), label = "Загрузка, с")
            }
        }
        Hint(
            "После отправки команды разрыв SSH-соединения считается нормой. Затем хост пингуется раз в секунду; " +
                "«выключен» — когда он не ответил заданное число раз подряд. " +
                if (d.waitMode == WaitMode.REBOOT) "Потом ждём ответа на ping и открытия SSH — тогда «Перезагружен»."
                else "Если за таймаут этого не случилось — «Не выключился» (например, сервер завис при выключении)."
        )
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable {
            val on = !d.sudoWithPassword
            onChange(
                d.copy(
                    sudoWithPassword = on,
                    sudoPassword = if (on && d.sudoPassword.isEmpty()) d.password else d.sudoPassword,
                )
            )
        },
    ) {
        Checkbox(checked = d.sudoWithPassword, onCheckedChange = null, modifier = Modifier.padding(12.dp))
        Text("sudo запрашивает пароль")
    }
    if (d.sudoWithPassword) {
        OutlinedTextField(
            d.sudoPassword, { onChange(d.copy(sudoPassword = it)) },
            label = { Text("Пароль для sudo") }, singleLine = true,
            visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            supportingText = { Text("Обычно совпадает с паролем пользователя") },
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        Hint(
            "Если sudo на сервере просит пароль — отметьте галочку выше или разрешите выключение без пароля:\n" +
                "sudo visudo -f /etc/sudoers.d/poweroff\n" +
                "${d.user.ifBlank { "user" }} ALL=(ALL) NOPASSWD: /usr/bin/systemctl poweroff, /usr/bin/systemctl reboot, /usr/bin/systemctl suspend"
        )
    }
}

// ───────────────────────────── SSH-ключ ─────────────────────────────

@Composable
fun KeyScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(CommandStore.loadKey(ctx)) }
    var generating by remember { mutableStateOf(false) }
    var confirmRegen by remember { mutableStateOf(false) }

    fun generate() {
        generating = true
        scope.launch {
            val k = withContext(Dispatchers.Default) { SshRunner.generateKey() }
            CommandStore.saveKey(ctx, k)
            key = k
            generating = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("SSH-ключ") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Вход по ключу удобнее и безопаснее пароля. Приложение создаёт собственный ключ: " +
                    "закрытая часть остаётся в телефоне, а открытую нужно добавить на сервер.",
            )
            val k = key
            if (k == null) {
                Button(onClick = ::generate, enabled = !generating) {
                    if (generating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text("Создать ключ")
                }
            } else {
                Text("Открытый ключ", style = MaterialTheme.typography.titleSmall)
                CodeBox(k.publicKey)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { clipboard.setText(AnnotatedString(k.publicKey)) }) { Text("Копировать") }
                    OutlinedButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, k.publicKey)
                        ctx.startActivity(Intent.createChooser(send, "Отправить ключ"))
                    }) { Text("Поделиться") }
                }

                Text("Как добавить на сервер", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                Text("Выполните на сервере под нужным пользователем:", style = MaterialTheme.typography.bodyMedium)
                val install = "mkdir -p ~/.ssh && echo '${k.publicKey}' >> ~/.ssh/authorized_keys && chmod 700 ~/.ssh && chmod 600 ~/.ssh/authorized_keys"
                CodeBox(install)
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(install)) }) { Text("Копировать команду") }
                Hint(
                    "Совет: можно сделать это прямо из приложения — создайте SSH-команду со входом по паролю, " +
                        "вставьте в неё эту строку и выполните один раз. После этого переключите команды на «Ключ приложения»."
                )

                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { confirmRegen = true }, enabled = !generating) {
                    Text("Создать новый ключ", color = MaterialTheme.colorScheme.error)
                }
            }

            KnownHostsSection()
        }
    }

    if (confirmRegen) {
        AlertDialog(
            onDismissRequest = { confirmRegen = false },
            title = { Text("Заменить ключ?") },
            text = { Text("Старый ключ перестанет работать — новый придётся заново добавить на сервер.") },
            confirmButton = { TextButton(onClick = { confirmRegen = false; generate() }) { Text("Заменить") } },
            dismissButton = { TextButton(onClick = { confirmRegen = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun CodeBox(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        SelectionContainer {
            Text(text, fontFamily = FontFamily.Monospace, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
        }
    }
}

/** Ключи серверов, запомненные при первом подключении (TOFU). «Забыть» — после переустановки сервера. */
@Composable
private fun KnownHostsSection() {
    val ctx = LocalContext.current
    var list by remember { mutableStateOf(KnownHosts.list(ctx)) }
    var forget by remember { mutableStateOf<KnownHosts.Entry?>(null) }
    Spacer(Modifier.height(8.dp))
    Text("Известные серверы", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
    Hint(
        "Ключ сервера запоминается при первом подключении и проверяется при следующих — как known_hosts в OpenSSH. " +
            "Если ключ изменится, приложение не подключится и предупредит."
    )
    if (list.isEmpty()) Hint("Пока ни одного подключения.")
    list.forEach { e ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(e.hostPort, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${e.type} · ${e.fingerprint}",
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { forget = e }) { Text("Забыть") }
        }
    }
    forget?.let { e ->
        AlertDialog(
            onDismissRequest = { forget = null },
            title = { Text("Забыть ключ ${e.hostPort}?") },
            text = { Text("При следующем подключении будет запомнен новый ключ сервера. Делайте так, только если сервер переустанавливали.") },
            confirmButton = {
                TextButton(onClick = { KnownHosts.forget(ctx, e.hostPort); list = KnownHosts.list(ctx); forget = null }) { Text("Забыть") }
            },
            dismissButton = { TextButton(onClick = { forget = null }) { Text("Отмена") } },
        )
    }
}

// ───────────────────────────── Настройки ─────────────────────────────

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var status by remember { mutableStateOf(AppSettings.statusMode(ctx)) }
    var confirm by remember { mutableStateOf(AppSettings.confirmEnabled(ctx)) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Настройки") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") } },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Проверять, в сети ли сервер", style = MaterialTheme.typography.titleMedium)
                Hint(
                    "Индикатор «в сети / выключен»: ping (или порт SSH). В приложении — раз в 15 с, пока открыт список команд. " +
                        "Ожидание результата у самих команд выключения/включения от этой настройки не зависит."
                )
                StatusMode.entries.forEach { mode ->
                    Row(
                        Modifier.fillMaxWidth().clickable { status = mode; AppSettings.setStatusMode(ctx, mode) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        RadioButton(selected = status == mode, onClick = null, modifier = Modifier.padding(end = 12.dp, top = 2.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(mode.title, style = MaterialTheme.typography.bodyLarge)
                            Hint(mode.description)
                        }
                    }
                }
            }
            SettingSwitch(
                title = "Подтверждение перед запуском",
                text = "Общий выключатель. Когда включён, команды с отмеченным «Подтверждение при запуске в одно касание» " +
                    "спрашивают «Выполнить?» при запуске с виджета команды, ярлыка, переключателя или плитки. " +
                    "В меню виджета и в приложении подтверждение не спрашивается никогда.",
                checked = confirm,
                onChange = { confirm = it; AppSettings.setConfirmEnabled(ctx, it) },
            )
        }
    }
}

@Composable
private fun SettingSwitch(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) },
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Hint(text)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
