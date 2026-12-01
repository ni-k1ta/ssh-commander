package com.sshcommander.app.data

import android.content.Context
import com.sshcommander.app.Shortcuts
import com.sshcommander.app.widget.Widgets
import org.json.JSONArray

/** Хранение команд и SSH-ключа в приватных SharedPreferences приложения. */
object CommandStore {
    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("store", Context.MODE_PRIVATE)

    fun load(ctx: Context): List<Command> {
        val raw = prefs(ctx).getString("commands", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { Command.fromJson(arr.getJSONObject(it)) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(ctx: Context, list: List<Command>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(ctx).edit().putString("commands", arr.toString()).apply()
        Shortcuts.update(ctx, list)
        Widgets.updateAll(ctx) // название/иконка команды на виджетах
    }

    fun loadKey(ctx: Context): SshKey? {
        val p = prefs(ctx)
        val priv = p.getString("key_priv", null) ?: return null
        val pub = p.getString("key_pub", null) ?: return null
        return SshKey(priv, pub)
    }

    fun saveKey(ctx: Context, key: SshKey) {
        prefs(ctx).edit()
            .putString("key_priv", key.privateKey)
            .putString("key_pub", key.publicKey)
            .apply()
    }
}
