@file:OptIn(ExperimentalMaterial3Api::class)

package com.sshcommander.app.ui

import com.sshcommander.app.tr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sshcommander.app.data.AuthType
import com.sshcommander.app.data.Command
import com.sshcommander.app.data.CommandStore
import com.sshcommander.app.data.Server
import com.sshcommander.app.exec.SshRunner
import com.sshcommander.app.exec.WakeOnLan
import com.sshcommander.app.net.ServerNetParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ───────────────────────────── Server list ─────────────────────────────

@Composable
fun ServersScreen(
    servers: List<Server>,
    commands: List<Command>,
    onAdd: () -> Unit,
    onEdit: (Server) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Серверы", "Servers")) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад", "Back")) } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onAdd, icon = { Icon(Icons.Default.Add, null) }, text = { Text(tr("Добавить", "Add")) })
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
            if (servers.isEmpty()) item {
                Hint(
                    tr("Серверов пока нет. Сервер — это адрес, вход по SSH и MAC для Wake-on-LAN. ", "No servers yet. A server is an address, an SSH login and a MAC for Wake-on-LAN. ") +
                        tr("Их указывают один раз, а команды только выбирают сервер.", "You enter them once, and commands just pick the server.")
                )
            }
            items(servers, key = { it.id }) { s ->
                val used = commands.count { it.serverId == s.id }
                Card(onClick = { onEdit(s) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(s.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            s.details, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (used == 0) tr("Не используется в командах", "Not used in commands") else tr("Команд: $used", "Commands: $used"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

// ───────────────────────────── Server picker in a command ─────────────────────────────

/** "Server" field in the command editor: the selected server, a list to change it, "Edit" and "New server". */
@Composable
fun ServerPicker(
    servers: List<Server>,
    selected: Server?,
    onSelect: (Server) -> Unit,
    onNew: () -> Unit,
    onEdit: (Server) -> Unit,
) {
    Text(tr("Сервер", "Server"), style = MaterialTheme.typography.labelLarge)
    if (servers.isEmpty()) {
        OutlinedButton(onClick = onNew, modifier = Modifier.fillMaxWidth()) { Text(tr("Добавить сервер", "Add server")) }
        Hint(tr("Адрес, вход по SSH и MAC указываются в сервере один раз — все его команды используют эти данные.", "The address, SSH login and MAC are entered once in the server: all its commands use them."))
        return
    }
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            OutlinedCard(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        if (selected != null) {
                            Text(selected.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                selected.details, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text(tr("Выберите сервер", "Choose a server"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Icon(Icons.Default.ArrowDropDown, null)
                }
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                servers.forEach { s ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(s.title)
                                Text(s.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        },
                        onClick = { open = false; onSelect(s) },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(tr("Новый сервер…", "New server…")) },
                    leadingIcon = { Icon(Icons.Default.Add, null) },
                    onClick = { open = false; onNew() },
                )
            }
        }
        if (selected != null) TextButton(onClick = { onEdit(selected) }) { Text(tr("Изменить", "Edit")) }
    }
}

/** Warning about missing server data with a link to its settings. */
@Composable
fun ServerWarning(text: String, onEditServer: () -> Unit) {
    Column {
        Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onEditServer, contentPadding = PaddingValues(0.dp)) { Text(tr("Указать в настройках сервера", "Set in server settings")) }
    }
}

// ───────────────────────────── Server editor ─────────────────────────────

private fun validateServer(s: Server): String? = when {
    s.host.isBlank() && s.mac.isBlank() -> tr("Укажите IP-адрес или MAC-адрес сервера", "Enter the server's IP or MAC address")
    s.sshPort !in 1..65535 -> tr("Неверный порт SSH", "Invalid SSH port")
    s.mac.isNotBlank() && !WakeOnLan.isValidMac(s.mac) -> tr("MAC-адрес — в формате AA:BB:CC:DD:EE:FF", "MAC address in the AA:BB:CC:DD:EE:FF format")
    s.wolPort !in 1..65535 -> tr("Неверный порт Wake-on-LAN", "Invalid Wake-on-LAN port")
    else -> null
}

@Composable
fun ServerEditScreen(
    initial: Server,
    isNew: Boolean,
    usedBy: List<Command>,
    onSave: (Server) -> Unit,
    onDelete: () -> Unit,
    onOpenKey: (Server) -> Unit,
    onKeyInstalled: (Server) -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var d by remember(initial) { mutableStateOf(initial) }
    var scanning by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showPw by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) } // which SSH operation is running
    var sshMsg by remember { mutableStateOf<String?>(null) }
    var macMsg by remember { mutableStateOf<String?>(null) }
    val error = validateServer(d.normalized())
    val canSsh = d.host.isNotBlank() && d.user.isNotBlank()

    fun ssh(op: String, onMsg: (String) -> Unit, block: suspend () -> String) {
        busy = op
        scope.launch {
            onMsg(try { block() } catch (e: Exception) { "✗ " + SshRunner.describe(e) })
            busy = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) tr("Новый сервер", "New server") else tr("Сервер", "Server")) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад", "Back")) } },
                actions = { if (!isNew) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, tr("Удалить", "Delete")) } },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                d.name, { d = d.copy(name = it) },
                label = { Text(tr("Название", "Name")) }, placeholder = { Text(tr("Например, Домашний сервер", "For example, Home server")) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )

            // ── address
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IpField(
                    d.host, { d = d.copy(host = it) }, label = tr("IP сервера", "Server IP"),
                    modifier = Modifier.weight(1f), trailing = { ScanButton { scanning = true } },
                )
                PortField(d.sshPort, { d = d.copy(sshPort = it) }, Modifier.width(100.dp), label = tr("Порт SSH", "SSH port"))
            }
            if (com.sshcommander.app.net.isLocalIp(d.host) == false) {
                Text(
                    tr("${d.host.trim()} — не адрес домашней сети (обычно 192.168.x.x, 10.x.x.x или 172.16–31.x.x). ", "${d.host.trim()} is not a home network address (usually 192.168.x.x, 10.x.x.x or 172.16–31.x.x). ") +
                        tr("Проверьте, нет ли опечатки: адрес в интернете может отвечать на ping, и сервер будет казаться «в сети».", "Check for a typo: an address on the internet may answer ping, and the server will look \"online\"."),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                )
            }
            Hint(tr("🔍 — найти сервер в локальной сети. IP нужен для SSH-команд, для проверки «в сети» и чтобы дождаться включения.", "🔍 finds the server on the local network. The IP is needed for SSH commands, for the \"online\" check and to wait for power-on."))

            // ── SSH login
            SectionTitle(tr("Вход по SSH", "SSH login"))
            Hint(tr("Нужен для SSH-команд и чтобы получить MAC с сервера. Если сервер только включаете по Wake-on-LAN — можно не заполнять.", "Needed for SSH commands and to read the MAC from the server. If you only power the server on with Wake-on-LAN, you can leave it empty."))
            OutlinedTextField(
                d.user, { d = d.copy(user = it) },
                label = { Text(tr("Пользователь", "User")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                modifier = Modifier.fillMaxWidth(),
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val auths = listOf(AuthType.PASSWORD to tr("Пароль", "Password"), AuthType.KEY to tr("Ключ приложения", "App key"))
                auths.forEachIndexed { i, (a, label) ->
                    SegmentedButton(
                        selected = d.authType == a,
                        onClick = { d = d.copy(authType = a) },
                        shape = SegmentedButtonDefaults.itemShape(i, auths.size),
                    ) { Text(label) }
                }
            }
            when (d.authType) {
                AuthType.PASSWORD -> {
                    OutlinedTextField(
                        d.password, { d = d.copy(password = it) },
                        label = { Text(tr("Пароль SSH", "SSH password")) }, singleLine = true,
                        visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = { TextButton(onClick = { showPw = !showPw }) { Text(if (showPw) tr("Скрыть", "Hide") else tr("Показать", "Show")) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // like ssh-copy-id: log in with the password once, install the key, check key login
                    OutlinedButton(
                        enabled = busy == null && canSsh && d.password.isNotEmpty(),
                        onClick = {
                            ssh("key", { sshMsg = it }) {
                                withContext(Dispatchers.IO) {
                                    val key = CommandStore.loadKey(ctx) ?: SshRunner.generateKey().also { CommandStore.saveKey(ctx, it) }
                                    SshRunner.installKey(d.normalized().asSshCommand(), key)
                                }
                                d = d.switchedToKey()
                                onKeyInstalled(d.normalized())
                                tr("✓ Ключ установлен, вход по ключу работает. Пароль SSH больше не хранится.", "✓ Key installed, key login works. The SSH password is no longer stored.")
                            }
                        },
                    ) {
                        if (busy == "key") CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Text(tr("Перейти на вход по ключу", "Switch to key login"))
                    }
                }
                AuthType.KEY -> {
                    val hasKey = remember { CommandStore.loadKey(ctx) != null }
                    Hint(
                        if (hasKey) tr("Используется SSH-ключ приложения. Его публичная часть должна быть добавлена в ~/.ssh/authorized_keys на сервере.", "The app's SSH key is used. Its public part must be added to ~/.ssh/authorized_keys on the server.")
                        else tr("Ключ ещё не создан.", "No key yet.")
                    )
                    OutlinedButton(onClick = { onOpenKey(d) }) { Text(if (hasKey) tr("Показать ключ", "Show key") else tr("Создать ключ", "Create key")) }
                }
            }
            CheckRow(tr("sudo запрашивает пароль", "sudo asks for a password"), d.sudoWithPassword) { on ->
                d = d.copy(sudoWithPassword = on, sudoPassword = if (on && d.sudoPassword.isEmpty()) d.password else d.sudoPassword)
            }
            if (d.sudoWithPassword) {
                OutlinedTextField(
                    d.sudoPassword, { d = d.copy(sudoPassword = it) },
                    label = { Text(tr("Пароль для sudo", "sudo password")) }, singleLine = true,
                    visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    supportingText = { Text(tr("Обычно совпадает с паролем пользователя", "Usually the same as the user's password")) },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Hint(
                    tr("Если sudo на сервере просит пароль — отметьте галочку выше или разрешите выключение без пароля:\n", "If sudo on the server asks for a password, check the box above or allow shutdown without a password:\n") +
                        "sudo visudo -f /etc/sudoers.d/poweroff\n" +
                        "${d.user.ifBlank { "user" }} ALL=(ALL) NOPASSWD: /usr/bin/systemctl poweroff, /usr/bin/systemctl reboot, /usr/bin/systemctl suspend"
                )
            }
            OutlinedButton(
                enabled = busy == null && canSsh,
                onClick = {
                    ssh("test", { sshMsg = it }) {
                        withContext(Dispatchers.IO) { SshRunner.capture(d.normalized().asSshCommand(), CommandStore.loadKey(ctx), "true") }
                        tr("✓ Подключение по SSH работает", "✓ SSH connection works")
                    }
                },
            ) {
                if (busy == "test") CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(tr("Проверить подключение", "Check connection"))
            }
            sshMsg?.let { Hint(it) }

            // ── Wake-on-LAN
            SectionTitle("Wake-on-LAN")
            MacField(d.mac, { d = d.copy(mac = it) }, Modifier.fillMaxWidth())
            OutlinedButton(
                enabled = busy == null && canSsh,
                onClick = {
                    ssh("mac", { macMsg = it }) {
                        val cmd = d.normalized().asSshCommand()
                        val out = withContext(Dispatchers.IO) {
                            SshRunner.capture(cmd, CommandStore.loadKey(ctx), ServerNetParser.SERVER_NET_SCRIPT)
                        }
                        val net = ServerNetParser.parse(out, cmd.host) ?: error(tr("не удалось разобрать вывод `ip` на сервере", "could not parse the `ip` output on the server"))
                        d = d.copy(mac = net.mac, broadcast = net.broadcast ?: d.broadcast)
                        tr("✓ Интерфейс ${net.iface}: MAC ${net.mac}", "✓ Interface ${net.iface}: MAC ${net.mac}") + (net.broadcast?.let { ", broadcast $it" } ?: "")
                    }
                },
            ) {
                if (busy == "mac") CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(tr("Получить MAC и broadcast с сервера", "Get MAC and broadcast from the server"))
            }
            Hint(macMsg ?: if (canSsh) tr("Сервер должен быть включён.", "The server must be on.") else tr("Чтобы получить MAC с сервера, укажите выше IP и вход по SSH.", "To read the MAC from the server, enter the IP and SSH login above."))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IpField(
                    d.broadcast, { d = d.copy(broadcast = it) }, label = tr("Broadcast-адрес", "Broadcast address"),
                    placeholder = "192.168.1.255", modifier = Modifier.weight(1f),
                )
                PortField(d.wolPort, { d = d.copy(wolPort = it) }, Modifier.width(100.dp))
            }
            Hint(
                tr("Пакет пробуждения доходит, только когда телефон в той же сети, что и сервер (домашний Wi-Fi). ", "The wake-up packet only arrives when the phone is on the same network as the server (home Wi-Fi). ") +
                    tr("На сервере WoL должен быть включён в BIOS и в системе (ethtool -s <интерфейс> wol g).", "On the server, WoL must be enabled in the BIOS and in the system (ethtool -s <iface> wol g).")
            )

            if (usedBy.isNotEmpty()) {
                Hint(tr("Используется в командах: ", "Used in commands: ") + usedBy.joinToString { "«${it.name}»" } + tr(". Изменения применятся ко всем.", ". Changes apply to all of them."))
            }
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Button(onClick = { onSave(d.normalized()) }, enabled = error == null, modifier = Modifier.fillMaxWidth()) { Text(tr("Сохранить", "Save")) }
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
                    // replace the default broadcast with our subnet's broadcast: more reliable for WoL
                    broadcast = if (d.broadcast.isBlank() || d.broadcast == "255.255.255.255") subnet.broadcastText else d.broadcast,
                )
            },
            onDismiss = { scanning = false },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(tr("Удалить сервер «${initial.title}»?", "Delete server \"${initial.title}\"?")) },
            text = {
                Text(
                    if (usedBy.isEmpty()) tr("Сервер не используется в командах.", "The server is not used in commands.")
                    else tr("Вместе с сервером будут удалены его команды (${usedBy.size}): ", "Its commands will be deleted together with the server (${usedBy.size}): ") +
                        usedBy.joinToString { "«${it.name}»" } + "."
                )
            },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(tr("Удалить", "Delete")) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(tr("Отмена", "Cancel")) } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
}
