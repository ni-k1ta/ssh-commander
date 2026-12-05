package com.sshcommander.app.ui

import com.sshcommander.app.tr
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.sshcommander.app.net.NetScanner
import com.sshcommander.app.net.Subnet

/**
 * Field with on-the-fly formatting ([InputFormat]): separators are inserted automatically,
 * the cursor ends up at the end after formatting.
 */
@Composable
private fun FormattedField(
    value: String,
    onChange: (String) -> Unit,
    format: (prev: String, input: String) -> String,
    label: String,
    placeholder: String,
    keyboard: KeyboardOptions,
    modifier: Modifier,
    supporting: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    var tfv by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (tfv.text != value) tfv = TextFieldValue(value, TextRange(value.length)) // changed from outside
    OutlinedTextField(
        tfv,
        { input ->
            val formatted = format(tfv.text, input.text)
            tfv = if (formatted == input.text) input else TextFieldValue(formatted, TextRange(formatted.length))
            if (formatted != value) onChange(formatted)
        },
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        keyboardOptions = keyboard,
        supportingText = supporting?.let { { Text(it) } },
        trailingIcon = trailing,
        modifier = modifier,
    )
}

@Composable
fun MacField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) =
    FormattedField(
        value, onChange, InputFormat::mac,
        label = tr("MAC-адрес сетевой карты сервера", "MAC address of the server's network card"),
        placeholder = "AA:BB:CC:DD:EE:FF",
        keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
        modifier = modifier,
        supporting = tr("Двоеточия ставятся сами. Можно получить с сервера по SSH", "Colons are added automatically. Can be read from the server over SSH"),
        trailing = trailing,
    )

@Composable
fun IpField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "192.168.1.10",
    trailing: (@Composable () -> Unit)? = null,
) = FormattedField(
    value, onChange, InputFormat::ip,
    label = label, placeholder = placeholder,
    keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri),
    modifier = modifier,
    trailing = trailing,
)

/** Finding SSH servers on the local network. [onPick] receives the found server and the subnet (for broadcast). */
@Composable
fun ScanDialog(onPick: (NetScanner.Found, Subnet) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val subnet = remember { NetScanner.currentSubnet(ctx) }
    var done by remember { mutableStateOf(0) }
    var total by remember { mutableStateOf(0) }
    var finished by remember { mutableStateOf(false) }
    val found = remember { mutableStateListOf<NetScanner.Found>() }

    if (subnet != null) LaunchedEffect(subnet) {
        NetScanner.scan(
            subnet,
            onProgress = { d, t -> done = d; total = t },
            onFound = { f -> synchronized(found) { found.add(f); found.sortBy { com.sshcommander.app.net.ipToInt(it.ip) } } },
        )
        finished = true
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Серверы в сети", "Servers on the network")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (subnet == null) {
                    Text(tr("Телефон не подключён к Wi-Fi. Поиск работает только в локальной сети.", "The phone is not on Wi-Fi. The search works only on the local network."))
                    return@Column
                }
                if (!finished) {
                    LinearProgressIndicator(
                        progress = { if (total == 0) 0f else done.toFloat() / total },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(tr("Проверяем SSH (порт 22): $done из $total", "Checking SSH (port 22): $done of $total"), style = MaterialTheme.typography.bodySmall)
                } else if (found.isEmpty()) {
                    Text(tr("SSH-серверов не найдено. Сервер включён и подключён к той же сети?", "No SSH servers found. Is the server on and connected to the same network?"))
                }
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(found, key = { it.ip }) { f ->
                        Column(
                            Modifier.fillMaxWidth().clickable { onPick(f, subnet) }.padding(vertical = 10.dp),
                        ) {
                            Text(f.ip + (f.hostname?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodyLarge)
                            f.banner?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(if (finished) tr("Закрыть", "Close") else tr("Отмена", "Cancel")) } },
    )
}
