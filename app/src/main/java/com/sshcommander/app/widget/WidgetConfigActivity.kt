package com.sshcommander.app.widget

import com.sshcommander.app.tr
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.sshcommander.app.data.CommandIcon
import com.sshcommander.app.data.CommandStore
import com.sshcommander.app.ui.AppTheme
import com.sshcommander.app.ui.IconBadge

/** Choosing what the widget shows: one command (with status) or a menu of all commands. */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }

        val commands = CommandStore.load(this)
        val toggles = com.sshcommander.app.data.ServerToggle.collect(commands)
        fun choose(b: Widgets.Binding) {
            Widgets.bind(this, widgetId, b)
            Widgets.update(this, AppWidgetManager.getInstance(this), intArrayOf(widgetId))
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
            finish()
        }

        setContent {
            AppTheme {
                Dialog(onDismissRequest = ::finish) {
                    Surface(shape = RoundedCornerShape(28.dp), tonalElevation = 6.dp) {
                        Column(Modifier.padding(vertical = 16.dp).width(300.dp)) {
                            Text(
                                tr("Что показывать на виджете?", "What should the widget show?"),
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
                            )
                            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                                Option(CommandIcon.POWER, tr("Меню всех команд", "Menu of all commands"), tr("Тап открывает список", "Tap opens the list")) { choose(Widgets.Binding.Menu) }
                                toggles.forEach { t ->
                                    Option(
                                        CommandIcon.WAKE, tr("Переключатель: ${t.label}", "Toggle: ${t.label}"),
                                        tr("В сети / выключен; тап — включить или выключить", "Online / off; tap to power on or shut down"),
                                    ) { choose(Widgets.Binding.Toggle(t.host)) }
                                }
                                commands.forEach { c ->
                                    Option(
                                        c.icon, c.name,
                                        if (c.powerAction != null) tr("Тап — запуск, статус на виджете", "Tap runs it, status on the widget") else tr("Тап — выполнить", "Tap runs it"),
                                    ) { choose(Widgets.Binding.One(c.id)) }
                                }
                            }
                            if (commands.isEmpty()) {
                                Text(
                                    tr("Команд пока нет — добавьте их в приложении, затем настройте виджет заново.", "No commands yet: add them in the app, then set up the widget again."),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                                )
                            }
                            TextButton(onClick = ::finish, modifier = Modifier.align(Alignment.End).padding(end = 12.dp)) {
                                Text(tr("Отмена", "Cancel"))
                            }
                        }
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun Option(icon: CommandIcon, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconBadge(icon, 40)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
