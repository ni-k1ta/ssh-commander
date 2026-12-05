@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.sshcommander.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Menu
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sshcommander.app.BuildConfig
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
import com.sshcommander.app.data.Server
import com.sshcommander.app.exec.Executor
import com.sshcommander.app.exec.SshRunner
import com.sshcommander.app.exec.WakeOnLan
import com.sshcommander.app.power.PowerJobs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ───────────────────────────── Command list ─────────────────────────────

@Composable
fun ListScreen(
    commands: List<Command>,
    servers: List<Server>,
    onAdd: (Command?) -> Unit,
    onEdit: (Command) -> Unit,
    onKey: () -> Unit,
    /** New command order (by id), after dragging or "Move up/down". */
    onReorder: (List<String>) -> Unit,
    onImport: (Backup.Content) -> Unit,
    onSettings: () -> Unit,
    onServers: () -> Unit,
    /** Periodic online checks while the list is shown; off for screenshots. */
    checkStatus: Boolean = true,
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

    // while the list is on screen, check whether the servers are online (every 15 s)
    val hosts = commands.mapNotNull { c -> c.statusHost?.let { it to c.sshPort } }
        .distinctBy { it.first.lowercase() }
    if (checkStatus && statusMode.inApp) LaunchedEffect(hosts) {
        HostStatus.load(ctx)
        while (true) {
            hosts.forEach { (h, port) ->
                val busy = commands.any { it.statusHost.equals(h, true) && entries[it.id]?.active == true }
                if (!busy) launch { HostStatus.refresh(ctx, h, port) }
            }
            kotlinx.coroutines.delay(15_000)
        }
    }

    // an action with waiting finished while the screen was open: show the result in a dialog
    var prevActive by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(entries) {
        val nowActive = entries.values.filter { it.active }.map { it.commandId }.toSet()
        (prevActive - nowActive).forEach { id ->
            entries[id]?.let { e -> result = e.name to RunResult(e.ok == true, e.longText) }
        }
        prevActive = nowActive
    }

    // in the app a command is picked deliberately: no confirmation (it is for one-tap launches)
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

    // dragging by the ≡ handle: the order changes on screen at once and is saved on release
    val listState = rememberLazyListState()
    var order by remember(commands) { mutableStateOf(commands) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    fun dragBy(dy: Float) {
        val id = dragId ?: return
        dragOffset += dy
        val visible = listState.layoutInfo.visibleItemsInfo
        val cur = visible.firstOrNull { it.key == id } ?: return
        val i = order.indexOfFirst { it.id == id }
        val top = cur.offset + dragOffset
        val next = order.getOrNull(i + 1)?.let { n -> visible.firstOrNull { it.key == n.id } }
        val prev = order.getOrNull(i - 1)?.let { p -> visible.firstOrNull { it.key == p.id } }
        val target = when {
            next != null && dragOffset > 0 && top + cur.size > next.offset + next.size / 2f -> next
            prev != null && dragOffset < 0 && top < prev.offset + prev.size / 2f -> prev
            else -> return
        }
        val to = order.indexOfFirst { it.id == target.key }
        order = order.toMutableList().apply { add(to, removeAt(i)) }
        // the card took its new place: the offset is now counted from there
        val newOffset = if (to > i) target.offset + target.size - cur.size else target.offset
        dragOffset -= newOffset - cur.offset
    }

    fun dragEnd() {
        dragId = null
        dragOffset = 0f
        if (order.map { it.id } != commands.map { it.id }) onReorder(order.map { it.id })
    }

    fun move(from: Int, to: Int) =
        onReorder(order.map { it.id }.toMutableList().apply { add(to, removeAt(from)) })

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
                                text = { Text("Серверы") },
                                onClick = { topMenu = false; onServers() },
                            )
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
            state = listState,
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = pad.calculateTopPadding() + 8.dp,
                bottom = pad.calculateBottomPadding() + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (commands.isEmpty()) item { EmptyState(onAdd) }
            itemsIndexed(order, key = { _, c -> c.id }) { i, c ->
                val dragged = dragId == c.id
                CommandCard(
                    modifier = if (dragged) {
                        Modifier.zIndex(1f).graphicsLayer { translationY = dragOffset }
                            .shadow(8.dp, CardDefaults.shape)
                    } else {
                        Modifier.animateItem()
                    },
                    handle = Modifier.pointerInput(c.id) {
                        detectDragGestures(
                            onDragStart = { dragId = c.id; dragOffset = 0f },
                            onDrag = { change, amount -> change.consume(); dragBy(amount.y) },
                            onDragEnd = ::dragEnd,
                            onDragCancel = ::dragEnd,
                        )
                    },
                    c = c,
                    isRunning = c.id in running || entries[c.id]?.active == true,
                    power = entries[c.id]?.takeIf { c.powerAction != null },
                    hostState = if (statusMode.show) c.statusHost?.let { statuses[it.lowercase()] } else null,
                    onRun = { run(c) },
                    onClick = { onEdit(c) },
                    onUp = if (i > 0) ({ move(i, i - 1) }) else null,
                    onDown = if (i < order.lastIndex) ({ move(i, i + 1) }) else null,
                )
            }
            if (commands.isNotEmpty()) item { HintCard() }
        }
    }

    result?.let { (name, r) -> ResultDialog(name, r) { result = null } }
    backup?.let { a -> BackupFlow(a, commands, servers, onImport = onImport, onDone = { backup = null }) }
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
    modifier: Modifier,
    handle: Modifier,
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
    Card(onClick = onClick, modifier = modifier.fillMaxWidth()) {
      Column {
        Row(
            Modifier.padding(start = 4.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(handle.size(width = 36.dp, height = 48.dp), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Default.Menu, "Перетащить",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp),
                )
            }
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
                modifier = Modifier.padding(start = 98.dp, end = 16.dp, bottom = 12.dp),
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
            Text("Начните с готовых шаблонов — останется выбрать или добавить сервер.")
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
                    "• «⋮ → Ярлык на рабочий стол»: команда в один тап.\n" +
                    "• Порядок команд меняется перетаскиванием за ≡ — так же они идут в меню виджета.",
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

// ───────────────────────────── Editor ─────────────────────────────

private fun validate(d: Command): String? = when {
    d.name.isBlank() -> "Укажите название"
    d.serverId.isBlank() -> "Выберите сервер"
    d.type == CommandType.WOL && !WakeOnLan.isValidMac(d.mac) -> "У сервера не указан MAC-адрес"
    d.type == CommandType.WOL && d.waitForBoot && d.host.isBlank() -> "У сервера не указан IP — он нужен, чтобы дождаться включения"
    d.type == CommandType.WOL && d.waitForBoot && d.bootTimeoutSec !in 10..3600 -> "Таймаут включения: от 10 до 3600 с"
    d.type == CommandType.WOL && d.waitForBoot && d.wolResendIntervalSec !in 0..600 -> "Интервал повтора пакета: от 0 до 600 с"
    d.type == CommandType.WOL && d.waitForBoot && d.wolResendWindowSec !in 0..3600 -> "Повторять пакет: от 0 до 3600 с"
    d.type == CommandType.SSH && d.host.isBlank() -> "У сервера не указан IP"
    d.type == CommandType.SSH && d.user.isBlank() -> "У сервера не указан пользователь SSH"
    d.type == CommandType.SSH && d.script.isBlank() -> "Укажите команду"
    d.type == CommandType.SSH && d.waitMode != WaitMode.NONE && d.shutdownTimeoutSec !in 10..3600 -> "Таймаут выключения: от 10 до 3600 с"
    d.type == CommandType.SSH && d.waitMode != WaitMode.NONE && d.shutdownMisses !in 1..60 -> "Проверок подряд без ответа: от 1 до 60"
    d.type == CommandType.SSH && d.waitMode == WaitMode.REBOOT && d.bootTimeoutSec !in 10..3600 -> "Таймаут загрузки: от 10 до 3600 с"
    else -> null
}

@Composable
fun EditScreen(
    initial: Command,
    isNew: Boolean,
    servers: List<Server>,
    onSave: (Command) -> Unit,
    onDelete: () -> Unit,
    onNewServer: (Command) -> Unit,
    onEditServer: (Command, Server) -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var d by remember(initial) { mutableStateOf(initial) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<RunResult?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val entries = rememberPowerEntries()
    val startPower = rememberPowerStarter()
    var powerSince by remember { mutableStateOf<Long?>(if (entries[initial.id]?.active == true) 0L else null) }
    val server = servers.firstOrNull { it.id == d.serverId }
    val error = validate(d.normalized())
    val editServer: () -> Unit = { if (server != null) onEditServer(d, server) else onNewServer(d) }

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

            ServerPicker(
                servers = servers,
                selected = server,
                onSelect = { d = it.applyTo(d) },
                onNew = { onNewServer(d) },
                onEdit = { onEditServer(d, it) },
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
                CommandType.WOL -> WolFields(d, server, onChange = { d = it }, onEditServer = editServer)
                CommandType.SSH -> SshFields(d, server, onChange = { d = it }, onEditServer = editServer)
            }

            CheckRow("Подтверждение при запуске в одно касание", d.confirmRun) { d = d.copy(confirmRun = it) }
            Hint(
                "Защита от случайного нажатия: виджет этой команды, ярлык на рабочем столе, переключатель и плитка в шторке. " +
                    "В меню виджета и в приложении не спрашивается."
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
internal fun PortField(value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier, label: String = "Порт") {
    var text by remember { mutableStateOf(value.toString()) }
    // the value was changed from outside: update the text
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
internal fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun ScanButton(onScan: () -> Unit) {
    IconButton(onClick = onScan) { Icon(Icons.Default.Search, "Найти сервер в сети") }
}

@Composable
internal fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) },
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(12.dp))
        Text(text)
    }
}

@Composable
private fun WolFields(d: Command, server: Server?, onChange: (Command) -> Unit, onEditServer: () -> Unit) {
    if (server != null && server.mac.isBlank()) {
        ServerWarning("У сервера не указан MAC-адрес — без него пакет пробуждения не отправить.", onEditServer)
    }
    CheckRow("Ждать включения (ping, затем SSH)", d.waitForBoot) { onChange(d.copy(waitForBoot = it)) }
    if (d.waitForBoot) {
        if (server != null && server.host.isBlank()) {
            ServerWarning("У сервера не указан IP — без него не дождаться включения.", onEditServer)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PortField(d.bootTimeoutSec, { onChange(d.copy(bootTimeoutSec = it)) }, Modifier.weight(1f), label = "Таймаут, с")
            PortField(d.wolResendIntervalSec, { onChange(d.copy(wolResendIntervalSec = it)) }, Modifier.weight(1f), label = "Повтор, с")
            PortField(d.wolResendWindowSec, { onChange(d.copy(wolResendWindowSec = it)) }, Modifier.weight(1f), label = "Повторять, с")
        }
        Hint(
            "Пакет повторяется каждые «Повтор» секунд в течение первых «Повторять» секунд, пока сервер не ответит на ping. " +
                "0 в любом из полей — пакет отправляется один раз, без повторов. " +
                "«Включён» — только когда открылся порт SSH."
        )
    }
}

@Composable
private fun SshFields(d: Command, server: Server?, onChange: (Command) -> Unit, onEditServer: () -> Unit) {
    if (server != null && (server.host.isBlank() || server.user.isBlank())) {
        ServerWarning(
            if (server.host.isBlank()) "У сервера не указан IP — SSH-команде он нужен."
            else "У сервера не указан пользователь SSH — без него команду не выполнить.",
            onEditServer,
        )
    }
    OutlinedTextField(
        d.script, { onChange(d.withScript(it)) },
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
                onClick = { onChange(d.withScript(script)) },
                label = { Text(label) },
            )
        }
    }

    Text("Ждать после команды", style = MaterialTheme.typography.labelLarge)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        val modes = availableWaitModes(d).map { m ->
            m to when (m) { WaitMode.NONE -> "Не ждать"; WaitMode.SHUTDOWN -> "Выключения"; WaitMode.REBOOT -> "Перезагрузки" }
        }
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
}

/**
 * New script text. If it changes the suggested wait mode (`poweroff` added,
 * replaced with `reboot`, erased), the mode is switched the same way as by the template chips.
 * The user's choice for an unrecognized script is kept until the recognized mode changes.
 */
fun Command.withScript(script: String): Command {
    val before = Command.suggestedWaitMode(this.script)
    val after = Command.suggestedWaitMode(script)
    if (before == after) return copy(script = script)
    return copy(script = script, waitMode = after, confirmRun = confirmRun || after != WaitMode.NONE)
}

/**
 * Which wait modes to offer: for a recognized shutdown only "Shutdown",
 * for a reboot only "Reboot"; for a custom script all of them.
 */
fun availableWaitModes(c: Command): List<WaitMode> {
    val all = WaitMode.entries
    val modes = when (Command.suggestedWaitMode(c.script)) {
        WaitMode.SHUTDOWN -> listOf(WaitMode.NONE, WaitMode.SHUTDOWN)
        WaitMode.REBOOT -> listOf(WaitMode.NONE, WaitMode.REBOOT)
        WaitMode.NONE -> all
    }
    // an already saved mode is not hidden, so it stays visible and can be changed
    return all.filter { it in modes || it == c.waitMode }
}

// ───────────────────────────── SSH key ─────────────────────────────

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

/** Server keys remembered on the first connection (TOFU). "Forget" after a server reinstall. */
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

// ───────────────────────────── Settings ─────────────────────────────

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var status by remember { mutableStateOf(AppSettings.statusMode(ctx)) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Настройки") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") } },
            )
        },
    ) { pad ->
      BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(16.dp),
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
            // Support link and version label stay at the very bottom, below all settings
            Spacer(Modifier.weight(1f))
            Column {
                SupportItem()
                Text(
                    "SSH Commander ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        }
      }
    }
}

private const val SUPPORT_URL = "https://ni-k1ta.github.io/support/"

/** "Support the author" row: opens the shared support page in an external browser. */
@Composable
private fun SupportItem() {
    val ctx = LocalContext.current
    var showUrl by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable {
                try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SUPPORT_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: ActivityNotFoundException) {
                    showUrl = true
                }
            }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Default.Favorite, null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, end = 16.dp).size(24.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Поддержать автора", style = MaterialTheme.typography.bodyLarge)
            Hint("SSH Commander бесплатный. Если он вам пригодился, буду рад поддержке")
        }
    }
    if (showUrl) {
        AlertDialog(
            onDismissRequest = { showUrl = false },
            title = { Text("Поддержать автора") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Не удалось открыть браузер. Откройте адрес вручную:")
                    SelectionContainer { Text(SUPPORT_URL, style = MaterialTheme.typography.bodyLarge) }
                }
            },
            confirmButton = { TextButton(onClick = { showUrl = false }) { Text("Закрыть") } },
        )
    }
}
