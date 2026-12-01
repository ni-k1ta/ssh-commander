package com.sshcommander.app.ui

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
import com.sshcommander.app.data.Command
import com.sshcommander.app.power.PowerJobs
import com.sshcommander.app.power.PowerService

/** Текущее/последнее состояние действия по id команды (живое, из общего реестра). */
@Composable
fun rememberPowerEntries(): Map<String, PowerJobs.Entry> {
    val ctx = LocalContext.current
    PowerJobs.restore(ctx)
    val entries by PowerJobs.entries.collectAsState()
    return entries
}

/**
 * Запуск действия с ожиданием: через PowerService (общий путь с виджетами).
 * На Android 13+ заодно один раз спрашиваем разрешение на уведомления — в них прогресс и итог.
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

/** Карточка состояния: текст, прогресс ожидания и кнопка «Отменить ожидание». */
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
                    OutlinedButton(onClick = onCancel) { Text("Отменить ожидание") }
                }
            }
        }
    }
}
