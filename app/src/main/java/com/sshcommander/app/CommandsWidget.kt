package com.sshcommander.app

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import com.sshcommander.app.widget.Widgets

/**
 * Widget: a single command, a server toggle or a menu of all commands.
 * Rendering only: long work runs in PowerService, not here.
 */
class CommandsWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        Widgets.update(ctx, manager, ids)
        Widgets.syncStatusWork(ctx)
    }

    override fun onDeleted(ctx: Context, ids: IntArray) {
        Widgets.unbind(ctx, ids)
    }
}
