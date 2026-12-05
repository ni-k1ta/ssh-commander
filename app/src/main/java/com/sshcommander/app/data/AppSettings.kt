package com.sshcommander.app.data

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import com.sshcommander.app.tile.ServerTileService
import com.sshcommander.app.widget.Widgets

/** When to check whether the server is online. */
enum class StatusMode(val title: String, val description: String) {
    ALWAYS(
        "Всегда",
        "В приложении, в фоне для виджетов-переключателей (примерно раз в 15 минут), " +
            "при нажатии на переключатель и при открытии шторки с плиткой.",
    ),
    APP_ONLY(
        "Только в приложении",
        "Проверка — только пока открыт список команд. Виджеты и плитка показывают последний известный статус " +
            "со временем проверки, сами ничего не проверяют; переключатель предлагает выбрать действие.",
    ),
    OFF(
        "Выключено",
        "Ничего не проверяется и статус нигде не показывается; переключатель предлагает выбрать действие.",
    );

    /** Check from the app (command list). */
    val inApp: Boolean get() = this != OFF
    /** Check from the home screen and in the background (toggle, tile, WorkManager). */
    val outsideApp: Boolean get() = this == ALWAYS
    /** Show the last known status. */
    val show: Boolean get() = this != OFF
}

/** App-wide settings. */
object AppSettings {
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun statusMode(ctx: Context): StatusMode {
        val p = prefs(ctx)
        p.getString("status_mode", null)?.let { s -> StatusMode.entries.firstOrNull { it.name == s }?.let { return it } }
        // an early version stored this setting as a boolean
        return if (p.getBoolean("status_checks", true)) StatusMode.ALWAYS else StatusMode.OFF
    }

    fun setStatusMode(ctx: Context, mode: StatusMode) {
        prefs(ctx).edit().putString("status_mode", mode.name).apply()
        // background checks and the look of widgets and the tile depend on the mode
        Widgets.syncStatusWork(ctx)
        Widgets.updateAll(ctx)
        runCatching { TileService.requestListeningState(ctx, ComponentName(ctx, ServerTileService::class.java)) }
    }

    /**
     * Whether a one-tap launch needs confirmation (command widget, shortcut, toggle, tile).
     * The widget menu and the app list never ask: the command is picked deliberately there.
     */
    fun needsConfirm(c: Command): Boolean = c.confirmRun
}
