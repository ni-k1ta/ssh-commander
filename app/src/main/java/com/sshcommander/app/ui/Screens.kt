@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.sshcommander.app.ui

import com.sshcommander.app.tr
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
import com.sshcommander.app.AppLanguage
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
            if (!startPower(c)) result = c.name to RunResult(false, tr("Не удалось запустить фоновое выполнение", "Could not start the background task"))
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
                    IconButton(onClick = onKey) { Icon(painterResource(R.drawable.ic_key), tr("SSH-ключ", "SSH key")) }
                    Box {
                        IconButton(onClick = { topMenu = true }) { Icon(Icons.Default.MoreVert, tr("Ещё", "More")) }
                        DropdownMenu(expanded = topMenu, onDismissRequest = { topMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(tr("Серверы", "Servers")) },
                                onClick = { topMenu = false; onServers() },
                            )
                            DropdownMenuItem(
                                text = { Text(tr("Экспорт в файл", "Export to file")) },
                                enabled = commands.isNotEmpty(),
                                onClick = { topMenu = false; backup = BackupAction.EXPORT },
                            )
                            DropdownMenuItem(
                                text = { Text(tr("Импорт из файла", "Import from file")) },
                                onClick = { topMenu = false; backup = BackupAction.IMPORT },
                            )
                            DropdownMenuItem(
                                text = { Text(tr("Настройки", "Settings")) },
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
                text = { Text(tr("Добавить", "Add")) },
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
                    Icons.Default.Menu, tr("Перетащить", "Drag"),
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
                    Icon(Icons.Default.PlayArrow, tr("Выполнить", "Run"), tint = MaterialTheme.colorScheme.primary)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, tr("Ещё", "More")) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (Shortcuts.canPin(ctx)) DropdownMenuItem(
                        text = { Text(tr("Ярлык на рабочий стол", "Shortcut on home screen")) },
                        onClick = { menu = false; Shortcuts.pin(ctx, c) },
                    )
                    if (onUp != null) DropdownMenuItem(text = { Text(tr("Переместить выше", "Move up")) }, onClick = { menu = false; onUp() })
                    if (onDown != null) DropdownMenuItem(text = { Text(tr("Переместить ниже", "Move down")) }, onClick = { menu = false; onDown() })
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
                tr("Последний запуск: ${power.shortText} · ", "Last run: ${power.shortText} · ") +
                    java.text.SimpleDateFormat("d MMM HH:mm", com.sshcommander.app.L.locale).format(java.util.Date(power.updatedAt)),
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
            Text(tr("Команд пока нет", "No commands yet"), style = MaterialTheme.typography.titleMedium)
            Text(tr("Начните с готовых шаблонов — останется выбрать или добавить сервер.", "Start with a ready template: then just pick or add a server."))
            FilledTonalButton(
                onClick = {
                    onAdd(Command(name = tr("Включить сервер", "Power on server"), type = CommandType.WOL, icon = CommandIcon.WAKE))
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(tr("Включение (Wake-on-LAN)", "Power on (Wake-on-LAN)")) }
            FilledTonalButton(
                onClick = {
                    onAdd(
                        Command(
                            name = tr("Выключить сервер", "Shut down server"), type = CommandType.SSH, icon = CommandIcon.POWER,
                            script = "sudo systemctl poweroff", waitMode = WaitMode.SHUTDOWN, confirmRun = true,
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(tr("Выключение (SSH)", "Shutdown (SSH)")) }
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
            Text(tr("Быстрый запуск", "Quick launch"), style = MaterialTheme.typography.titleSmall)
            Text(
                tr("• Виджет «SSH Commander» на рабочем столе: одна команда со статусом выполнения или меню всех команд.\n", "• \"SSH Commander\" widget on the home screen: one command with its status, or a menu of all commands.\n") +
                    tr("• Зажмите иконку приложения: первые 4 команды появятся в меню.\n", "• Long-press the app icon: the first 4 commands appear in the menu.\n") +
                    tr("• «⋮ → Ярлык на рабочий стол»: команда в один тап.\n", "• \"⋮ → Shortcut on home screen\": a command in one tap.\n") +
                    tr("• Порядок команд меняется перетаскиванием за ≡ — так же они идут в меню виджета.", "• Drag commands by ≡ to change their order: the widget menu uses the same order."),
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
    d.name.isBlank() -> tr("Укажите название", "Enter a name")
    d.serverId.isBlank() -> tr("Выберите сервер", "Choose a server")
    d.type == CommandType.WOL && !WakeOnLan.isValidMac(d.mac) -> tr("У сервера не указан MAC-адрес", "The server has no MAC address")
    d.type == CommandType.WOL && d.waitForBoot && d.host.isBlank() -> tr("У сервера не указан IP — он нужен, чтобы дождаться включения", "The server has no IP: it is needed to wait for power-on")
    d.type == CommandType.WOL && d.waitForBoot && d.bootTimeoutSec !in 10..3600 -> tr("Таймаут включения: от 10 до 3600 с", "Power-on timeout: 10 to 3600 s")
    d.type == CommandType.WOL && d.waitForBoot && d.wolResendIntervalSec !in 0..600 -> tr("Интервал повтора пакета: от 0 до 600 с", "Packet repeat interval: 0 to 600 s")
    d.type == CommandType.WOL && d.waitForBoot && d.wolResendWindowSec !in 0..3600 -> tr("Повторять пакет: от 0 до 3600 с", "Repeat the packet for: 0 to 3600 s")
    d.type == CommandType.SSH && d.host.isBlank() -> tr("У сервера не указан IP", "The server has no IP")
    d.type == CommandType.SSH && d.user.isBlank() -> tr("У сервера не указан пользователь SSH", "The server has no SSH user")
    d.type == CommandType.SSH && d.script.isBlank() -> tr("Укажите команду", "Enter a command")
    d.type == CommandType.SSH && d.waitMode != WaitMode.NONE && d.shutdownTimeoutSec !in 10..3600 -> tr("Таймаут выключения: от 10 до 3600 с", "Shutdown timeout: 10 to 3600 s")
    d.type == CommandType.SSH && d.waitMode != WaitMode.NONE && d.shutdownMisses !in 1..60 -> tr("Проверок подряд без ответа: от 1 до 60", "Unanswered checks in a row: 1 to 60")
    d.type == CommandType.SSH && d.waitMode == WaitMode.REBOOT && d.bootTimeoutSec !in 10..3600 -> tr("Таймаут загрузки: от 10 до 3600 с", "Boot timeout: 10 to 3600 s")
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
                title = { Text(if (isNew) tr("Новая команда", "New command") else tr("Редактирование", "Edit")) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад", "Back")) }
                },
                actions = {
                    if (!isNew) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, tr("Удалить", "Delete")) }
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
                label = { Text(tr("Название", "Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )

            ServerPicker(
                servers = servers,
                selected = server,
                onSelect = { d = it.applyTo(d) },
                onNew = { onNewServer(d) },
                onEdit = { onEditServer(d, it) },
            )

            Text(tr("Иконка", "Icon"), style = MaterialTheme.typography.labelLarge)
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
                val types = listOf(CommandType.WOL to "Wake-on-LAN", CommandType.SSH to tr("SSH-скрипт", "SSH script"))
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

            CheckRow(tr("Подтверждение при запуске в одно касание", "Confirm one-tap launches"), d.confirmRun) { d = d.copy(confirmRun = it) }
            Hint(
                tr("Защита от случайного нажатия: виджет этой команды, ярлык на рабочем столе, переключатель и плитка в шторке. ", "Guards against an accidental tap: this command's widget, the home screen shortcut, the toggle and the tile in the shade. ") +
                    tr("В меню виджета и в приложении не спрашивается.", "The widget menu and the app never ask.")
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
                            if (!startPower(cmd)) testResult = RunResult(false, tr("Не удалось запустить фоновое выполнение", "Could not start the background task"))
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
                    else Text(tr("Выполнить сейчас", "Run now"))
                }
                Button(
                    onClick = { onSave(d.normalized()) },
                    enabled = error == null,
                    modifier = Modifier.weight(1f),
                ) { Text(tr("Сохранить", "Save")) }
            }
            Spacer(Modifier.navigationBarsPadding().height(8.dp))
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(tr("Удалить «${initial.name}»?", "Delete \"${initial.name}\"?")) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(tr("Удалить", "Delete")) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(tr("Отмена", "Cancel")) } },
        )
    }
}

@Composable
internal fun PortField(value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier, label: String = tr("Порт", "Port")) {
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
    IconButton(onClick = onScan) { Icon(Icons.Default.Search, tr("Найти сервер в сети", "Find a server on the network")) }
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
        ServerWarning(tr("У сервера не указан MAC-адрес — без него пакет пробуждения не отправить.", "The server has no MAC address: the wake-up packet cannot be sent without it."), onEditServer)
    }
    CheckRow(tr("Ждать включения (ping, затем SSH)", "Wait for power-on (ping, then SSH)"), d.waitForBoot) { onChange(d.copy(waitForBoot = it)) }
    if (d.waitForBoot) {
        if (server != null && server.host.isBlank()) {
            ServerWarning(tr("У сервера не указан IP — без него не дождаться включения.", "The server has no IP: power-on cannot be awaited without it."), onEditServer)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PortField(d.bootTimeoutSec, { onChange(d.copy(bootTimeoutSec = it)) }, Modifier.weight(1f), label = tr("Таймаут, с", "Timeout, s"))
            PortField(d.wolResendIntervalSec, { onChange(d.copy(wolResendIntervalSec = it)) }, Modifier.weight(1f), label = tr("Повтор, с", "Repeat, s"))
            PortField(d.wolResendWindowSec, { onChange(d.copy(wolResendWindowSec = it)) }, Modifier.weight(1f), label = tr("Повторять, с", "Repeat for, s"))
        }
        Hint(
            tr("Пакет повторяется каждые «Повтор» секунд в течение первых «Повторять» секунд, пока сервер не ответит на ping. ", "The packet is resent every \"Repeat\" seconds during the first \"Repeat for\" seconds, until the server answers ping. ") +
                tr("0 в любом из полей — пакет отправляется один раз, без повторов. ", "0 in either field sends the packet once, without repeats. ") +
                tr("«Включён» — только когда открылся порт SSH.", "\"Powered on\" only when the SSH port has opened.")
        )
    }
}

@Composable
private fun SshFields(d: Command, server: Server?, onChange: (Command) -> Unit, onEditServer: () -> Unit) {
    if (server != null && (server.host.isBlank() || server.user.isBlank())) {
        ServerWarning(
            if (server.host.isBlank()) tr("У сервера не указан IP — SSH-команде он нужен.", "The server has no IP: an SSH command needs it.")
            else tr("У сервера не указан пользователь SSH — без него команду не выполнить.", "The server has no SSH user: the command cannot run without it."),
            onEditServer,
        )
    }
    OutlinedTextField(
        d.script, { onChange(d.withScript(it)) },
        label = { Text(tr("Команда / скрипт", "Command / script")) },
        minLines = 3,
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        modifier = Modifier.fillMaxWidth(),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            tr("Выключить", "Shut down") to "sudo systemctl poweroff",
            tr("Перезагрузить", "Reboot") to "sudo systemctl reboot",
            tr("Сон", "Sleep") to "sudo systemctl suspend",
            tr("Аптайм", "Uptime") to "uptime",
        ).forEach { (label, script) ->
            AssistChip(
                onClick = { onChange(d.withScript(script)) },
                label = { Text(label) },
            )
        }
    }

    Text(tr("Ждать после команды", "Wait after the command"), style = MaterialTheme.typography.labelLarge)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        val modes = availableWaitModes(d).map { m ->
            m to when (m) { WaitMode.NONE -> tr("Не ждать", "Don't wait"); WaitMode.SHUTDOWN -> tr("Выключения", "Shutdown"); WaitMode.REBOOT -> tr("Перезагрузки", "Reboot") }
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
                label = if (d.waitMode == WaitMode.REBOOT) tr("Выкл., с", "Off, s") else tr("Таймаут, с", "Timeout, s"),
            )
            PortField(d.shutdownMisses, { onChange(d.copy(shutdownMisses = it)) }, Modifier.weight(1f), label = tr("Без ответа подряд", "Unanswered in a row"))
            if (d.waitMode == WaitMode.REBOOT) {
                PortField(d.bootTimeoutSec, { onChange(d.copy(bootTimeoutSec = it)) }, Modifier.weight(1f), label = tr("Загрузка, с", "Boot, s"))
            }
        }
        Hint(
            tr("После отправки команды разрыв SSH-соединения считается нормой. Затем хост пингуется раз в секунду; ", "After the command is sent, a dropped SSH connection is expected. Then the host is pinged every second; ") +
                tr("«выключен» — когда он не ответил заданное число раз подряд. ", "\"powered off\" when it has not answered the given number of times in a row. ") +
                if (d.waitMode == WaitMode.REBOOT) tr("Потом ждём ответа на ping и открытия SSH — тогда «Перезагружен».", "Then we wait for a ping reply and for SSH to open: then \"Rebooted\".")
                else tr("Если за таймаут этого не случилось — «Не выключился» (например, сервер завис при выключении).", "If that does not happen within the timeout: \"Did not power off\" (for example, the server hung while shutting down).")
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
                title = { Text(tr("SSH-ключ", "SSH key")) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад", "Back")) }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                tr("Вход по ключу удобнее и безопаснее пароля. Приложение создаёт собственный ключ: ", "Key login is more convenient and safer than a password. The app creates its own key: ") +
                    tr("закрытая часть остаётся в телефоне, а открытую нужно добавить на сервер.", "the private part stays on the phone, and the public part has to be added on the server."),
            )
            val k = key
            if (k == null) {
                Button(onClick = ::generate, enabled = !generating) {
                    if (generating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text(tr("Создать ключ", "Create key"))
                }
            } else {
                Text(tr("Открытый ключ", "Public key"), style = MaterialTheme.typography.titleSmall)
                CodeBox(k.publicKey)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { clipboard.setText(AnnotatedString(k.publicKey)) }) { Text(tr("Копировать", "Copy")) }
                    OutlinedButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, k.publicKey)
                        ctx.startActivity(Intent.createChooser(send, tr("Отправить ключ", "Send key")))
                    }) { Text(tr("Поделиться", "Share")) }
                }

                Text(tr("Как добавить на сервер", "How to add it on the server"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                Text(tr("Выполните на сервере под нужным пользователем:", "Run this on the server as the right user:"), style = MaterialTheme.typography.bodyMedium)
                val install = "mkdir -p ~/.ssh && echo '${k.publicKey}' >> ~/.ssh/authorized_keys && chmod 700 ~/.ssh && chmod 600 ~/.ssh/authorized_keys"
                CodeBox(install)
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(install)) }) { Text(tr("Копировать команду", "Copy command")) }
                Hint(
                    tr("Совет: это можно сделать прямо из приложения — откройте сервер со входом по паролю и нажмите «Перейти на вход по ключу»: ", "Tip: you can do it right from the app. Open the server with password login and tap \"Switch to key login\": ") +
                        tr("приложение само установит ключ и переключит сервер на него.", "the app installs the key itself and switches the server to it.")
                )

                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { confirmRegen = true }, enabled = !generating) {
                    Text(tr("Создать новый ключ", "Create a new key"), color = MaterialTheme.colorScheme.error)
                }
            }

            KnownHostsSection()
        }
    }

    if (confirmRegen) {
        AlertDialog(
            onDismissRequest = { confirmRegen = false },
            title = { Text(tr("Заменить ключ?", "Replace the key?")) },
            text = { Text(tr("Старый ключ перестанет работать — новый придётся заново добавить на сервер.", "The old key will stop working: the new one has to be added on the server again.")) },
            confirmButton = { TextButton(onClick = { confirmRegen = false; generate() }) { Text(tr("Заменить", "Replace")) } },
            dismissButton = { TextButton(onClick = { confirmRegen = false }) { Text(tr("Отмена", "Cancel")) } },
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
    Text(tr("Известные серверы", "Known servers"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
    Hint(
        tr("Ключ сервера запоминается при первом подключении и проверяется при следующих — как known_hosts в OpenSSH. ", "A server's key is remembered on the first connection and checked on the following ones, like known_hosts in OpenSSH. ") +
            tr("Если ключ изменится, приложение не подключится и предупредит.", "If the key changes, the app will not connect and will warn you.")
    )
    if (list.isEmpty()) Hint(tr("Пока ни одного подключения.", "No connections yet."))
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
            TextButton(onClick = { forget = e }) { Text(tr("Забыть", "Forget")) }
        }
    }
    forget?.let { e ->
        AlertDialog(
            onDismissRequest = { forget = null },
            title = { Text(tr("Забыть ключ ${e.hostPort}?", "Forget the key of ${e.hostPort}?")) },
            text = { Text(tr("При следующем подключении будет запомнен новый ключ сервера. Делайте так, только если сервер переустанавливали.", "A new server key will be remembered on the next connection. Do this only if the server was reinstalled.")) },
            confirmButton = {
                TextButton(onClick = { KnownHosts.forget(ctx, e.hostPort); list = KnownHosts.list(ctx); forget = null }) { Text(tr("Забыть", "Forget")) }
            },
            dismissButton = { TextButton(onClick = { forget = null }) { Text(tr("Отмена", "Cancel")) } },
        )
    }
}

// ───────────────────────────── Settings ─────────────────────────────

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var status by remember { mutableStateOf(AppSettings.statusMode(ctx)) }
    var language by remember { mutableStateOf(AppSettings.language(ctx)) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Настройки", "Settings")) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад", "Back")) } },
            )
        },
    ) { pad ->
      BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tr("Язык", "Language"), style = MaterialTheme.typography.titleMedium)
                listOf(
                    AppLanguage.SYSTEM to tr("Как в системе", "System default"),
                    AppLanguage.RU to "Русский",
                    AppLanguage.EN to "English",
                ).forEach { (lang, label) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { language = lang; AppSettings.setLanguage(ctx, lang) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = language == lang, onClick = null, modifier = Modifier.padding(end = 12.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tr("Проверять, в сети ли сервер", "Check whether the server is online"), style = MaterialTheme.typography.titleMedium)
                Hint(
                    tr("Индикатор «в сети / выключен»: ping (или порт SSH). В приложении — раз в 15 с, пока открыт список команд. ", "\"Online / off\" indicator: ping (or the SSH port). In the app, every 15 s while the command list is open. ") +
                        tr("Ожидание результата у самих команд выключения/включения от этой настройки не зависит.", "Waiting for the result of shutdown/power-on commands does not depend on this setting.")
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
            Text(tr("Поддержать автора", "Support the author"), style = MaterialTheme.typography.bodyLarge)
            Hint(tr("SSH Commander бесплатный. Если он вам пригодился, буду рад поддержке", "SSH Commander is free. If you find it useful, I'd appreciate your support"))
        }
    }
    if (showUrl) {
        AlertDialog(
            onDismissRequest = { showUrl = false },
            title = { Text(tr("Поддержать автора", "Support the author")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Не удалось открыть браузер. Откройте адрес вручную:", "Could not open the browser. Open the address manually:"))
                    SelectionContainer { Text(SUPPORT_URL, style = MaterialTheme.typography.bodyLarge) }
                }
            },
            confirmButton = { TextButton(onClick = { showUrl = false }) { Text(tr("Закрыть", "Close")) } },
        )
    }
}
