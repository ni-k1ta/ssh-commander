package com.sshcommander.app.ui

import com.sshcommander.app.tr
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.sshcommander.app.data.Backup
import com.sshcommander.app.data.Command
import com.sshcommander.app.data.Server
import com.sshcommander.app.data.CommandStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class BackupAction { EXPORT, IMPORT }

/** Export to a file / import from a file (through the system file picker, no permissions needed). */
@Composable
fun BackupFlow(
    action: BackupAction,
    commands: List<Command>,
    servers: List<Server>,
    onImport: (Backup.Content) -> Unit,
    onDone: () -> Unit,
) {
    when (action) {
        BackupAction.EXPORT -> ExportFlow(commands, servers, onDone)
        BackupAction.IMPORT -> ImportFlow(commands, onImport, onDone)
    }
}

@Composable
private fun ExportFlow(commands: List<Command>, servers: List<Server>, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) { onDone(); return@rememberLauncherForActivityResult }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val text = Backup.export(Backup.Content(commands, CommandStore.loadKey(ctx), servers), password.ifEmpty { null })
                    ctx.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                }.isSuccess
            }
            Toast.makeText(ctx, if (ok) tr("Сохранено: серверов ${servers.size}, команд ${commands.size}", "Saved: ${servers.size} servers, ${commands.size} commands") else tr("Не удалось сохранить файл", "Could not save the file"), Toast.LENGTH_LONG).show()
            onDone()
        }
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(tr("Экспорт команд", "Export commands")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("В файл попадут все команды (с паролями) и SSH-ключ приложения. Задайте пароль, чтобы файл был зашифрован.", "The file will contain all commands (with passwords) and the app's SSH key. Set a password to encrypt the file."))
                OutlinedTextField(
                    password, { password = it },
                    label = { Text(tr("Пароль файла (необязательно)", "File password (optional)")) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (password.isEmpty()) {
                    Text(
                        tr("Без пароля файл не зашифрован — храните его в надёжном месте.", "Without a password the file is not encrypted: keep it in a safe place."),
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                create.launch("ssh-commander-$date.json")
            }) { Text(tr("Сохранить файл", "Save file")) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(tr("Отмена", "Cancel")) } },
    )
}

@Composable
private fun ImportFlow(current: List<Command>, onImport: (Backup.Content) -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf<String?>(null) }
    var password by remember { mutableStateOf("") }
    var askPassword by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var content by remember { mutableStateOf<Backup.Content?>(null) }

    fun tryParse() {
        val t = text ?: return
        try {
            content = Backup.import(t, password.ifEmpty { null })
            askPassword = false
            error = null
        } catch (e: Backup.NeedPasswordException) {
            askPassword = true
        } catch (e: Backup.WrongPasswordException) {
            askPassword = true; error = e.message
        } catch (e: Exception) {
            Toast.makeText(ctx, e.message ?: tr("Не удалось прочитать файл", "Could not read the file"), Toast.LENGTH_LONG).show()
            onDone()
        }
    }

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) { onDone(); return@rememberLauncherForActivityResult }
        text = runCatching {
            ctx.contentResolver.openInputStream(uri)!!.use { String(it.readBytes(), Charsets.UTF_8) }
        }.getOrNull()
        if (text == null) { Toast.makeText(ctx, tr("Не удалось открыть файл", "Could not open the file"), Toast.LENGTH_LONG).show(); onDone() } else tryParse()
    }
    LaunchedEffect(Unit) { open.launch(arrayOf("application/json", "text/plain", "*/*")) }

    if (askPassword) {
        AlertDialog(
            onDismissRequest = onDone,
            title = { Text(tr("Файл зашифрован", "The file is encrypted")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        password, { password = it },
                        label = { Text(tr("Пароль файла", "File password")) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = ::tryParse, enabled = password.isNotEmpty()) { Text(tr("Открыть", "Open")) } },
            dismissButton = { TextButton(onClick = onDone) { Text(tr("Отмена", "Cancel")) } },
        )
    }

    content?.let { c ->
        val updated = c.commands.count { i -> current.any { it.id == i.id } }
        AlertDialog(
            onDismissRequest = onDone,
            title = { Text(tr("Импортировать?", "Import?")) },
            text = {
                Text(
                    (if (c.servers.isNotEmpty()) tr("Серверов в файле: ${c.servers.size}.\n", "Servers in the file: ${c.servers.size}.\n") else "") +
                    tr("Команд в файле: ${c.commands.size} (новых ${c.commands.size - updated}, заменят существующие: $updated).", "Commands in the file: ${c.commands.size} (new ${c.commands.size - updated}, replacing existing: $updated).") +
                        if (c.key != null) tr("\n\nВ файле есть SSH-ключ — он заменит текущий ключ приложения.", "\n\nThe file contains an SSH key: it will replace the app's current key.") else ""
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onImport(c)
                    Toast.makeText(ctx, tr("Импортировано команд: ${c.commands.size}", "Commands imported: ${c.commands.size}"), Toast.LENGTH_LONG).show()
                    onDone()
                }) { Text(tr("Импортировать", "Import")) }
            },
            dismissButton = { TextButton(onClick = onDone) { Text(tr("Отмена", "Cancel")) } },
        )
    }
}
