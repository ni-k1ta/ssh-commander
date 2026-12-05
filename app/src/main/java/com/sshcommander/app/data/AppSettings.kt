package com.sshcommander.app.data

import com.sshcommander.app.tr
import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import com.sshcommander.app.AppLanguage
import com.sshcommander.app.L
import com.sshcommander.app.tile.ServerTileService
import com.sshcommander.app.widget.Widgets

/** When to check whether the server is online. */
enum class StatusMode {
    ALWAYS, APP_ONLY, OFF;

    val title: String
        get() = when (this) {
            ALWAYS -> tr("Всегда", "Always")
            APP_ONLY -> tr("Только в приложении", "App only")
            OFF -> tr("Выключено", "Off")
        }

    val description: String
        get() = when (this) {
            ALWAYS -> tr("В приложении, в фоне для виджетов-переключателей (примерно раз в 15 минут), ", "In the app, in the background for toggle widgets (about every 15 minutes), ") +
                tr("при нажатии на переключатель и при открытии шторки с плиткой.", "when you tap a toggle and when you open the shade with the tile.")
            APP_ONLY -> tr("Проверка — только пока открыт список команд. Виджеты и плитка показывают последний известный статус ", "Checked only while the command list is open. Widgets and the tile show the last known status ") +
                tr("со временем проверки, сами ничего не проверяют; переключатель предлагает выбрать действие.", "with the check time and check nothing themselves; the toggle asks you to pick an action.")
            OFF -> tr("Ничего не проверяется и статус нигде не показывается; переключатель предлагает выбрать действие.", "Nothing is checked and the status is not shown anywhere; the toggle asks you to pick an action.")
        }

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

    fun language(ctx: Context): AppLanguage =
        prefs(ctx).getString("language", null)?.let { v -> AppLanguage.entries.firstOrNull { it.name == v } }
            ?: AppLanguage.SYSTEM

    fun setLanguage(ctx: Context, lang: AppLanguage) {
        prefs(ctx).edit().putString("language", lang.name).apply()
        L.apply(lang)
        // texts drawn outside the app follow the new language too
        Widgets.updateAll(ctx)
        runCatching { TileService.requestListeningState(ctx, ComponentName(ctx, ServerTileService::class.java)) }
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
