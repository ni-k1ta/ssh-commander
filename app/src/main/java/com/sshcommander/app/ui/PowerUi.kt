package com.sshcommander.app.ui

import com.sshcommander.app.tr
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import com.sshcommander.app.data.Command
import com.sshcommander.app.data.HostState
import com.sshcommander.app.data.HostStatus
import com.sshcommander.app.power.PowerAction
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.sshcommander.app.power.PowerJobs
import com.sshcommander.app.power.PowerService

/** Current/last action state by command id (live, from the shared registry). */
@Composable
fun rememberPowerEntries(): Map<String, PowerJobs.Entry> {
    val ctx = LocalContext.current
    PowerJobs.restore(ctx)
    val entries by PowerJobs.entries.collectAsState()
    return entries
}

/**
 * Starting an action with waiting: through PowerService (the same path as widgets).
 * On Android 13+ it also asks once for the notification permission: progress and results go there.
 */
@Composable
fun rememberPowerStarter(): (Command) -> Boolean {
    val ctx = LocalContext.current
    val askNotif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return { c ->
        if (Build.VERSION.SDK_INT >= 33 && !PowerService.canNotify(ctx)) {
            val p = ctx.getSharedPreferences("store", 0)
            if (!p.getBoolean("notif_asked", false)) {
                p.edit().putBoolean("notif_asked", true).apply()
                askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        PowerService.start(ctx, c)
    }
}

/** "Run?" for commands with the confirmation flag (guard against an accidental tap). */
@Composable
fun ConfirmRunDialog(c: Command, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val text = when (c.powerAction) {
        PowerAction.SHUTDOWN -> tr("Сервер ${c.host} будет выключен.", "Server ${c.host} will be shut down.")
        PowerAction.REBOOT -> tr("Сервер ${c.host} будет перезагружен.", "Server ${c.host} will be rebooted.")
        PowerAction.WAKE -> tr("На ${c.mac.uppercase()} будет отправлен пакет пробуждения.", "A wake-up packet will be sent to ${c.mac.uppercase()}.")
        else -> tr("Будет выполнено на ${c.host}:\n${c.script}", "Will run on ${c.host}:\n${c.script}")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${c.name}?") },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(tr("Выполнить", "Run")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена", "Cancel")) } },
    )
}

/** "● online / ● off" indicator with the time of the last check. */
@Composable
fun HostStateText(info: HostStatus.Info?, long: Boolean = false) {
    val (text, color) = when (info?.state) {
        HostState.ONLINE -> tr("● в сети", "● online") to Color(0xFF30A46C)
        HostState.OFFLINE -> tr("● выключен", "● off") to MaterialTheme.colorScheme.onSurfaceVariant
        HostState.UNKNOWN -> tr("● состояние неизвестно", "● state unknown") to Color(0xFFD97706)
        null -> (if (long) tr("состояние ещё не проверялось", "not checked yet") else "") to MaterialTheme.colorScheme.onSurfaceVariant
    }
    if (text.isEmpty()) return
    val at = info?.let { " · " + SimpleDateFormat("HH:mm", com.sshcommander.app.L.locale).format(Date(it.at)) }.orEmpty()
    Text(
        text + at,
        color = color,
        style = if (long) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
    )
}

/** Status card: text, waiting progress and a "Cancel waiting" button. */
@Composable
fun PowerStatusCard(e: PowerJobs.Entry, modifier: Modifier = Modifier, title: String? = null, onCancel: () -> Unit) {
    val color = when {
        e.active -> MaterialTheme.colorScheme.secondaryContainer
        e.ok == true -> MaterialTheme.colorScheme.primaryContainer
        e.ok == false -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    Surface(color = color, shape = RoundedCornerShape(16.dp), modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val mark = when {
                e.active -> ""
                e.ok == true -> "✓ "
                e.ok == false -> "✗ "
                else -> ""
            }
            Text(
                mark + (title?.let { "$it\n" } ?: "") + e.longText,
                fontSize = 13.sp,
                style = MaterialTheme.typography.bodySmall,
            )
            if (e.active) {
                val p = e.progress
                if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = onCancel) { Text(tr("Отменить ожидание", "Cancel waiting")) }
                }
            }
        }
    }
}
