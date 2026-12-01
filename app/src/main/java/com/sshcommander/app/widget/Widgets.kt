package com.sshcommander.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.sshcommander.app.CommandsWidget
import com.sshcommander.app.QuickMenuActivity
import com.sshcommander.app.R
import com.sshcommander.app.Shortcuts
import com.sshcommander.app.data.CommandStore
import com.sshcommander.app.power.PowerJobs
import com.sshcommander.app.power.PowerService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Отрисовка виджетов. Виджет либо привязан к одной команде (тап — запуск через [PowerService],
 * статус и «✕ отменить» прямо на виджете), либо открывает меню всех команд (как раньше).
 * Сам виджет никакой работы не делает — только показывает состояние из [PowerJobs].
 */
object Widgets {
    private const val MENU = ""

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    /** id команды, к которой привязан виджет; null — меню всех команд. */
    fun boundCommand(ctx: Context, widgetId: Int): String? =
        prefs(ctx).getString("w_$widgetId", MENU).takeUnless { it.isNullOrEmpty() }

    fun bind(ctx: Context, widgetId: Int, commandId: String?) {
        prefs(ctx).edit().putString("w_$widgetId", commandId ?: MENU).apply()
    }

    fun unbind(ctx: Context, widgetIds: IntArray) {
        prefs(ctx).edit().apply { widgetIds.forEach { remove("w_$it") } }.apply()
    }

    fun updateAll(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val ids = mgr.getAppWidgetIds(ComponentName(ctx, CommandsWidget::class.java))
        if (ids.isNotEmpty()) update(ctx, mgr, ids)
    }

    fun update(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        PowerJobs.restore(ctx)
        val commands = CommandStore.load(ctx)
        val entries = PowerJobs.entries.value
        for (widgetId in ids) {
            val views = RemoteViews(ctx.packageName, R.layout.widget_commands)
            val cmd = boundCommand(ctx, widgetId)?.let { id -> commands.firstOrNull { it.id == id } }
            if (cmd == null) {
                // меню всех команд
                views.setImageViewResource(R.id.widget_icon, R.drawable.ic_power)
                views.setInt(R.id.widget_icon, "setColorFilter", 0xFF4ADE80.toInt())
                views.setTextViewText(R.id.widget_label, ctx.getString(R.string.widget_label))
                val active = entries.values.filter { it.active }.minByOrNull { it.startedAt }
                setStatus(views, active?.shortText, null, active != null)
                views.setViewVisibility(R.id.widget_cancel, View.GONE)
                views.setOnClickPendingIntent(R.id.widget_root, menuIntent(ctx, widgetId))
            } else {
                val e = entries[cmd.id]
                views.setImageViewResource(R.id.widget_icon, cmd.icon.res)
                views.setInt(R.id.widget_icon, "setColorFilter", cmd.icon.color.toInt())
                views.setTextViewText(R.id.widget_label, cmd.name)
                val status = when {
                    e == null -> null
                    e.active -> e.shortText
                    else -> e.shortText + " · " + TIME.format(Date(e.updatedAt))
                }
                setStatus(views, status, e?.ok, e?.active == true)
                if (e?.active == true) {
                    // идёт выполнение: тап — подробности, ✕ — отменить ожидание
                    views.setViewVisibility(R.id.widget_cancel, View.VISIBLE)
                    views.setOnClickPendingIntent(R.id.widget_cancel, PowerService.cancelIntent(ctx, cmd.id))
                    views.setOnClickPendingIntent(
                        R.id.widget_root,
                        PendingIntent.getActivity(
                            ctx, widgetId,
                            Shortcuts.runIntent(ctx, cmd.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        ),
                    )
                } else {
                    views.setViewVisibility(R.id.widget_cancel, View.GONE)
                    views.setOnClickPendingIntent(
                        R.id.widget_root,
                        PendingIntent.getForegroundService(
                            ctx, widgetId, PowerService.startIntentForId(ctx, cmd.id),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        ),
                    )
                }
            }
            mgr.updateAppWidget(widgetId, views)
        }
    }

    private val TIME = SimpleDateFormat("HH:mm", Locale.getDefault())

    private fun setStatus(views: RemoteViews, text: String?, ok: Boolean?, active: Boolean) {
        if (text.isNullOrEmpty()) {
            views.setViewVisibility(R.id.widget_status, View.GONE)
            return
        }
        views.setViewVisibility(R.id.widget_status, View.VISIBLE)
        views.setTextViewText(R.id.widget_status, text)
        val color = when {
            active -> 0xFFFBBF24
            ok == true -> 0xFF4ADE80
            ok == false -> 0xFFF87171
            else -> 0xFFCBD5E1
        }
        views.setTextColor(R.id.widget_status, color.toInt())
    }

    private fun menuIntent(ctx: Context, widgetId: Int) = PendingIntent.getActivity(
        ctx, widgetId,
        Intent(ctx, QuickMenuActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
