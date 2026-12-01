package com.sshcommander.app.data

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import com.sshcommander.app.tile.ServerTileService
import com.sshcommander.app.widget.Widgets

/** Когда проверять, в сети ли сервер. */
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

    /** Проверять из приложения (список команд). */
    val inApp: Boolean get() = this != OFF
    /** Проверять с рабочего стола и в фоне (переключатель, плитка, WorkManager). */
    val outsideApp: Boolean get() = this == ALWAYS
    /** Показывать последний известный статус. */
    val show: Boolean get() = this != OFF
}

/** Общие настройки приложения. */
object AppSettings {
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun statusMode(ctx: Context): StatusMode {
        val p = prefs(ctx)
        p.getString("status_mode", null)?.let { s -> StatusMode.entries.firstOrNull { it.name == s }?.let { return it } }
        // ранняя версия настройки была булевой
        return if (p.getBoolean("status_checks", true)) StatusMode.ALWAYS else StatusMode.OFF
    }

    fun setStatusMode(ctx: Context, mode: StatusMode) {
        prefs(ctx).edit().putString("status_mode", mode.name).apply()
        // фоновая проверка, вид виджетов и плитки зависят от режима
        Widgets.syncStatusWork(ctx)
        Widgets.updateAll(ctx)
        runCatching { TileService.requestListeningState(ctx, ComponentName(ctx, ServerTileService::class.java)) }
    }

    /** Общий выключатель подтверждений. */
    fun confirmEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("confirm", true)

    fun setConfirmEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("confirm", on).apply()
        Widgets.updateAll(ctx) // виджет команды: запуск сразу или через окно подтверждения
    }

    /**
     * Нужно ли подтверждение при запуске в одно касание (виджет команды, ярлык, переключатель, плитка).
     * В меню виджета и в списке приложения не спрашиваем: там команду и так выбирают осознанно.
     */
    fun needsConfirm(ctx: Context, c: Command): Boolean = c.confirmRun && confirmEnabled(ctx)
}
