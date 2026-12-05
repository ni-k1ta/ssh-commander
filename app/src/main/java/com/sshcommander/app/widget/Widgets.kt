package com.sshcommander.app.widget

import com.sshcommander.app.tr
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sshcommander.app.CommandsWidget
import com.sshcommander.app.QuickMenuActivity
import com.sshcommander.app.R
import com.sshcommander.app.Shortcuts
import com.sshcommander.app.data.AppSettings
import com.sshcommander.app.data.Command
import com.sshcommander.app.data.CommandStore
import com.sshcommander.app.data.HostState
import com.sshcommander.app.data.HostStatus
import com.sshcommander.app.data.ServerToggle
import com.sshcommander.app.power.PowerJobs
import com.sshcommander.app.power.PowerService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Widget rendering. Modes:
 *  - single command: a tap runs it through [PowerService] (or the confirmation window), status and ✕ on the widget;
 *  - server toggle: shows "online / off", a tap does a fresh check and offers the right action;
 *  - menu of all commands (as in v1.0).
 * The widget itself does no work, it only shows state.
 */
object Widgets {
    private const val MENU = ""
    private const val TOGGLE = "toggle:"

    sealed interface Binding {
        data object Menu : Binding
        data class One(val commandId: String) : Binding
        data class Toggle(val host: String) : Binding
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    fun binding(ctx: Context, widgetId: Int): Binding {
        val v = prefs(ctx).getString("w_$widgetId", MENU).orEmpty()
        return when {
            v.isEmpty() -> Binding.Menu
            v.startsWith(TOGGLE) -> Binding.Toggle(v.removePrefix(TOGGLE))
            else -> Binding.One(v)
        }
    }

    fun bind(ctx: Context, widgetId: Int, b: Binding) {
        val v = when (b) {
            Binding.Menu -> MENU
            is Binding.One -> b.commandId
            is Binding.Toggle -> TOGGLE + b.host
        }
        prefs(ctx).edit().putString("w_$widgetId", v).apply()
        syncStatusWork(ctx)
    }

    fun unbind(ctx: Context, widgetIds: IntArray) {
        prefs(ctx).edit().apply { widgetIds.forEach { remove("w_$it") } }.apply()
        syncStatusWork(ctx)
    }

    private fun ids(ctx: Context): IntArray =
        AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, CommandsWidget::class.java))

    /** Addresses of servers shown by toggles (for the background check). */
    fun toggleHosts(ctx: Context): Set<String> =
        ids(ctx).toList().mapNotNull { (binding(ctx, it) as? Binding.Toggle)?.host }.toSet()

    fun updateAll(ctx: Context) {
        val ids = ids(ctx)
        if (ids.isNotEmpty()) update(ctx, AppWidgetManager.getInstance(ctx), ids)
    }

    fun update(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        PowerJobs.restore(ctx)
        HostStatus.load(ctx)
        val commands = CommandStore.load(ctx)
        for (widgetId in ids) {
            val views = RemoteViews(ctx.packageName, R.layout.widget_commands)
            when (val b = binding(ctx, widgetId)) {
                is Binding.One -> commands.firstOrNull { it.id == b.commandId }
                    ?.let { renderCommand(ctx, views, widgetId, it) } ?: renderMenu(ctx, views, widgetId)
                is Binding.Toggle -> renderToggle(ctx, views, widgetId, b.host, commands)
                Binding.Menu -> renderMenu(ctx, views, widgetId)
            }
            mgr.updateAppWidget(widgetId, views)
        }
    }

    private fun renderMenu(ctx: Context, views: RemoteViews, widgetId: Int) {
        val entries = PowerJobs.entries.value
        views.setImageViewResource(R.id.widget_icon, R.drawable.ic_power)
        views.setInt(R.id.widget_icon, "setColorFilter", 0xFF4ADE80.toInt())
        views.setTextViewText(R.id.widget_label, tr("Сервер", "Server"))
        val active = entries.values.filter { it.active }.minByOrNull { it.startedAt }
        setStatus(views, active?.shortText, null, active != null)
        views.setViewVisibility(R.id.widget_cancel, View.GONE)
        views.setOnClickPendingIntent(
            R.id.widget_root,
            activityIntent(ctx, widgetId, Intent(ctx, QuickMenuActivity::class.java)),
        )
    }

    private fun renderCommand(ctx: Context, views: RemoteViews, widgetId: Int, cmd: Command) {
        val e = PowerJobs.entries.value[cmd.id]
        views.setImageViewResource(R.id.widget_icon, cmd.icon.res)
        views.setInt(R.id.widget_icon, "setColorFilter", cmd.icon.color.toInt())
        views.setTextViewText(R.id.widget_label, cmd.name)
        val status = when {
            e == null -> null
            e.active -> e.shortText
            else -> e.shortText + " · " + time(e.updatedAt)
        }
        setStatus(views, status, e?.ok, e?.active == true)
        when {
            e?.active == true -> {
                // running: a tap shows details, ✕ cancels waiting
                views.setViewVisibility(R.id.widget_cancel, View.VISIBLE)
                views.setOnClickPendingIntent(R.id.widget_cancel, PowerService.cancelIntent(ctx, cmd.id))
                views.setOnClickPendingIntent(R.id.widget_root, activityIntent(ctx, widgetId, Shortcuts.runIntent(ctx, cmd.id)))
            }
            AppSettings.needsConfirm(cmd) -> {
                // with confirmation: the window asks "Run?"
                views.setViewVisibility(R.id.widget_cancel, View.GONE)
                views.setOnClickPendingIntent(R.id.widget_root, activityIntent(ctx, widgetId, Shortcuts.runIntent(ctx, cmd.id)))
            }
            else -> {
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
    }

    private fun renderToggle(ctx: Context, views: RemoteViews, widgetId: Int, host: String, commands: List<Command>) {
        val toggle = ServerToggle.find(commands, host)
        // status checks are off: do not show the state
        val status = if (AppSettings.statusMode(ctx).show) HostStatus.get(ctx, host) else null
        val entries = PowerJobs.entries.value
        val active = listOfNotNull(toggle?.wake, toggle?.shutdown).mapNotNull { entries[it.id] }.firstOrNull { it.active }
        val state = status?.state ?: HostState.UNKNOWN
        val (icon, color, label) = when {
            active != null -> Triple(R.drawable.ic_power, 0xFFFBBF24, active.name)
            state == HostState.ONLINE -> Triple(R.drawable.ic_power, 0xFF4ADE80, tr("В сети", "Online"))
            state == HostState.OFFLINE -> Triple(R.drawable.ic_wake, 0xFF94A3B8, tr("Выключен", "Off"))
            else -> Triple(R.drawable.ic_power, 0xFF94A3B8, tr("Сервер", "Server"))
        }
        views.setImageViewResource(R.id.widget_icon, icon)
        views.setInt(R.id.widget_icon, "setColorFilter", color.toInt())
        views.setTextViewText(R.id.widget_label, label)
        val text = when {
            toggle == null -> tr("нет команд", "no commands")
            active != null -> active.shortText
            status != null -> host + " · " + time(status.at)
            else -> host
        }
        setStatus(views, text, null, active != null)
        if (active != null) {
            views.setViewVisibility(R.id.widget_cancel, View.VISIBLE)
            views.setOnClickPendingIntent(R.id.widget_cancel, PowerService.cancelIntent(ctx, active.commandId))
        } else {
            views.setViewVisibility(R.id.widget_cancel, View.GONE)
        }
        views.setOnClickPendingIntent(
            R.id.widget_root,
            activityIntent(ctx, widgetId, QuickMenuActivity.toggleIntent(ctx, host)),
        )
    }

    private fun time(at: Long) = SimpleDateFormat("HH:mm", com.sshcommander.app.L.locale).format(Date(at))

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

    private fun activityIntent(ctx: Context, widgetId: Int, intent: Intent) = PendingIntent.getActivity(
        ctx, widgetId,
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    // ── Background status check for toggles: Android allows it at most every ~15 minutes ──

    private const val WORK = "host_status"

    fun syncStatusWork(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        if (!AppSettings.statusMode(ctx).outsideApp || toggleHosts(ctx).isEmpty()) {
            wm.cancelUniqueWork(WORK)
            return
        }
        val req = PeriodicWorkRequestBuilder<StatusWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class StatusWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!AppSettings.statusMode(ctx).outsideApp) return Result.success()
        val commands = CommandStore.load(ctx)
        for (host in Widgets.toggleHosts(ctx)) {
            val t = ServerToggle.find(commands, host) ?: continue
            if (PowerJobs.isRunning(t.wake?.id ?: "") || PowerJobs.isRunning(t.shutdown?.id ?: "")) continue
            HostStatus.refresh(ctx, host, t.port)
        }
        Widgets.updateAll(ctx)
        return Result.success()
    }
}
