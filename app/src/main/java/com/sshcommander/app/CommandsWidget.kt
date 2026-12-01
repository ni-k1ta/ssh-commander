package com.sshcommander.app

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import com.sshcommander.app.widget.Widgets

/**
 * Виджет: меню всех команд или одна команда с живым статусом.
 * Только отрисовка — долгая работа идёт в PowerService, а не здесь.
 */
class CommandsWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        Widgets.update(ctx, manager, ids)
    }

    override fun onDeleted(ctx: Context, ids: IntArray) {
        Widgets.unbind(ctx, ids)
    }
}
