package com.sshcommander.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.sshcommander.app.data.Command

/**
 * App shortcuts:
 *  - dynamic (appear on a long press on the app icon);
 *  - pinned (a separate icon on the home screen, one-tap launch).
 */
object Shortcuts {
    const val ACTION_RUN = "com.sshcommander.app.RUN"
    const val EXTRA_ID = "command_id"

    fun runIntent(ctx: Context, id: String): Intent =
        Intent(ctx, QuickMenuActivity::class.java)
            .setAction(ACTION_RUN)
            .putExtra(EXTRA_ID, id)

    private fun info(ctx: Context, c: Command, rank: Int = 0) =
        ShortcutInfoCompat.Builder(ctx, c.id)
            .setShortLabel(c.name.take(24).ifEmpty { tr("Команда", "Command") })
            .setLongLabel(c.name.take(48).ifEmpty { tr("Команда", "Command") })
            .setIcon(IconCompat.createWithAdaptiveBitmap(iconBitmap(ctx, c)))
            .setIntent(runIntent(ctx, c.id))
            .setRank(rank)
            .build()

    fun update(ctx: Context, list: List<Command>) {
        try {
            val max = ShortcutManagerCompat.getMaxShortcutCountPerActivity(ctx).coerceAtMost(4)
            ShortcutManagerCompat.setDynamicShortcuts(
                ctx, list.take(max).mapIndexed { i, c -> info(ctx, c, i) }
            )
            // update already pinned shortcuts (name/icon) and disable deleted ones
            val ids = list.map { it.id }.toSet()
            val pinned = ShortcutManagerCompat.getShortcuts(ctx, ShortcutManagerCompat.FLAG_MATCH_PINNED)
            val stale = pinned.map { it.id }.filter { it !in ids }
            if (stale.isNotEmpty()) ShortcutManagerCompat.disableShortcuts(ctx, stale, tr("Команда удалена", "Command deleted"))
            val alive = list.filter { c -> pinned.any { it.id == c.id } }
            if (alive.isNotEmpty()) ShortcutManagerCompat.updateShortcuts(ctx, alive.map { info(ctx, it) })
        } catch (_: Exception) {
        }
    }

    fun canPin(ctx: Context) = ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)

    fun pin(ctx: Context, c: Command) {
        ShortcutManagerCompat.requestPinShortcut(ctx, info(ctx, c), null)
    }

    /** 108dp icon for an adaptive icon: colored background + white glyph in the safe zone. */
    private fun iconBitmap(ctx: Context, c: Command): Bitmap {
        val density = ctx.resources.displayMetrics.density
        val size = (108 * density).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(c.icon.color.toInt())
        val d = ContextCompat.getDrawable(ctx, c.icon.res)!!.mutate()
        d.colorFilter = PorterDuffColorFilter(0xFFFFFFFF.toInt(), PorterDuff.Mode.SRC_IN)
        val iconSize = (44 * density).toInt()
        val off = (size - iconSize) / 2
        d.setBounds(off, off, off + iconSize, off + iconSize)
        d.draw(canvas)
        return bmp
    }
}
