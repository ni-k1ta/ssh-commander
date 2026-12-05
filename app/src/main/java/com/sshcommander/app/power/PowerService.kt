package com.sshcommander.app.power

import com.sshcommander.app.tr
import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.sshcommander.app.MainActivity
import com.sshcommander.app.R
import com.sshcommander.app.data.Command
import com.sshcommander.app.data.CommandStore
import com.sshcommander.app.widget.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Foreground service in which waiting for shutdown/power-on runs.
 *
 * Why a service: waiting lasts up to several minutes and is also started from a widget
 * when the app is not on screen. AppWidgetProvider/BroadcastReceiver live ~10 s,
 * and WorkManager does not guarantee an immediate start and does not suit live progress every second.
 * A short foreground service with a notification (progress + "Cancel") is the standard way
 * for work started by the user; starting it from a widget is allowed by the system on Android 12+ too
 * (a widget tap is an exemption from the background FGS start restriction).
 */
class PowerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var foreground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels(this)
        scope.launch {
            PowerJobs.entries.collect {
                if (foreground && PowerJobs.anyRunning()) notifyProgress()
                Widgets.updateAll(this@PowerService)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForeground is required after every startForegroundService, so call it right away
        goForeground()
        val cmd = intent?.let { resolve(it) }
        if (cmd != null && PowerJobs.launch(scope, this, cmd, ::onFinished)) {
            NotificationManagerCompat.from(this).cancel(resultId(cmd.id))
        }
        if (!PowerJobs.anyRunning()) stopIfIdle()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        PowerJobs.cancelAll()
        scope.cancel()
        Widgets.updateAll(this)
        super.onDestroy()
    }

    private fun resolve(intent: Intent): Command? {
        intent.getStringExtra(EXTRA_JSON)?.let { return runCatching { Command.fromJson(JSONObject(it)) }.getOrNull() }
        val id = intent.getStringExtra(EXTRA_ID) ?: return null
        return CommandStore.load(this).firstOrNull { it.id == id }
    }

    private fun onFinished(e: PowerJobs.Entry) {
        postResult(e)
        Widgets.updateAll(this)
        if (!PowerJobs.anyRunning()) stopIfIdle()
    }

    private fun stopIfIdle() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        foreground = false
        stopSelf()
    }

    private fun goForeground() {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIF_PROGRESS, buildProgress(), type)
        foreground = true
    }

    private fun notifyProgress() {
        if (canNotify(this)) runCatching { NotificationManagerCompat.from(this).notify(NOTIF_PROGRESS, buildProgress()) }
    }

    private fun buildProgress(): Notification {
        val active = PowerJobs.entries.value.values.filter { it.active }.sortedBy { it.startedAt }
        val b = NotificationCompat.Builder(this, CH_PROGRESS)
            .setSmallIcon(R.drawable.ic_power)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent(this))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        val first = active.firstOrNull()
        if (first == null) return b.setContentTitle("SSH Commander").setContentText(tr("Запуск…", "Starting…")).build()
        b.setContentTitle(first.name)
            .setContentText(first.longText.lineSequence().joinToString(" · "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(active.joinToString("\n\n") { "${it.name}: ${it.longText}" }))
        val p = first.progress
        if (p != null) b.setProgress(1000, (p * 1000).toInt(), false) else b.setProgress(0, 0, true)
        active.take(2).forEach {
            b.addAction(0, if (active.size == 1) tr("Отменить", "Cancel") else tr("Отменить: ${it.name}", "Cancel: ${it.name}"), cancelIntent(this, it.commandId))
        }
        return b.build()
    }

    private fun postResult(e: PowerJobs.Entry) {
        if (!canNotify(this)) return
        val n = NotificationCompat.Builder(this, CH_RESULT)
            .setSmallIcon(R.drawable.ic_power)
            .setContentTitle(e.name + "  " + e.shortText)
            .setContentText(e.longText.lineSequence().joinToString(" · "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(e.longText))
            .setContentIntent(openAppIntent(this))
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(resultId(e.commandId), n) }
    }

    companion object {
        const val EXTRA_ID = "command_id"
        const val EXTRA_JSON = "command_json"
        private const val CH_PROGRESS = "power_progress"
        private const val CH_RESULT = "power_result"
        private const val NOTIF_PROGRESS = 1

        private fun resultId(id: String) = 1000 + (id.hashCode() and 0xFFFF)

        /** Start from the app (the command itself is passed, including an unsaved draft). */
        fun start(ctx: Context, cmd: Command): Boolean = startIntent(
            ctx, Intent(ctx, PowerService::class.java).putExtra(EXTRA_ID, cmd.id).putExtra(EXTRA_JSON, cmd.toJson().toString())
        )

        fun startIntentForId(ctx: Context, id: String): Intent =
            Intent(ctx, PowerService::class.java).setAction("run:$id").putExtra(EXTRA_ID, id)

        private fun startIntent(ctx: Context, intent: Intent): Boolean = try {
            ContextCompat.startForegroundService(ctx, intent)
            true
        } catch (e: Exception) {
            false
        }

        fun cancelIntent(ctx: Context, id: String): PendingIntent = PendingIntent.getBroadcast(
            ctx, id.hashCode(),
            Intent(ctx, PowerCancelReceiver::class.java).setAction("cancel:$id").putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun openAppIntent(ctx: Context): PendingIntent = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun canNotify(ctx: Context) =
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        private fun createChannels(ctx: Context) {
            val nm = NotificationManagerCompat.from(ctx)
            nm.createNotificationChannel(
                NotificationChannelCompat.Builder(CH_PROGRESS, NotificationManagerCompat.IMPORTANCE_LOW)
                    .setName(tr("Ход выполнения", "Progress")).setDescription(tr("Ожидание выключения / включения сервера", "Waiting for the server to shut down / power on")).build()
            )
            nm.createNotificationChannel(
                NotificationChannelCompat.Builder(CH_RESULT, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(tr("Результаты", "Results")).setDescription(tr("Итог выключения / включения сервера", "Result of shutting down / powering on the server")).build()
            )
        }
    }
}

/** "Cancel" from the notification and the widget: stops waiting, does not undo the command. */
class PowerCancelReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra(PowerService.EXTRA_ID) ?: return
        if (!PowerJobs.cancel(id)) Widgets.updateAll(ctx) // the process was restarted: just refresh the views
    }
}
