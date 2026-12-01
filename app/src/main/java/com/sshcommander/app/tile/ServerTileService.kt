package com.sshcommander.app.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.sshcommander.app.QuickMenuActivity
import com.sshcommander.app.R
import com.sshcommander.app.data.AppSettings
import com.sshcommander.app.data.CommandStore
import com.sshcommander.app.data.HostState
import com.sshcommander.app.data.HostStatus
import com.sshcommander.app.data.ServerToggle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Плитка «Сервер» в шторке быстрых настроек. Показывает «в сети / выключен» для первого сервера,
 * у которого есть включение или выключение; тап — то же окно, что у виджета-переключателя
 * (свежая проверка и нужное действие). Если таких серверов нет — открывает меню команд.
 */
class ServerTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var refresh: Job? = null

    private fun toggle(): ServerToggle? = ServerToggle.collect(CommandStore.load(this)).firstOrNull()

    override fun onStartListening() {
        super.onStartListening()
        render()
        if (!AppSettings.statusMode(this).outsideApp) return
        val t = toggle() ?: return
        val info = HostStatus.get(this, t.host)
        // шторку открыли — обновим статус, если он старше минуты
        if (refresh?.isActive != true && (info == null || System.currentTimeMillis() - info.at > 60_000)) {
            refresh = scope.launch { HostStatus.refresh(this@ServerTileService, t.host, t.port); render() }
        }
    }

    override fun onStopListening() {
        refresh?.cancel()
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun render() {
        val tile = qsTile ?: return
        val t = toggle()
        val state = if (AppSettings.statusMode(this).show) t?.let { HostStatus.get(this, it.host)?.state } else null
        tile.label = "Сервер"
        tile.icon = Icon.createWithResource(this, if (state == HostState.OFFLINE) R.drawable.ic_wake else R.drawable.ic_power)
        tile.state = when (state) {
            HostState.ONLINE -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = when {
                t == null -> "Меню команд"
                state == HostState.ONLINE -> "В сети"
                state == HostState.OFFLINE -> "Выключен"
                else -> t.host
            }
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val t = toggle()
        val intent = (if (t != null) QuickMenuActivity.toggleIntent(this, t.host) else Intent(this, QuickMenuActivity::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
