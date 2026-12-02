package com.sshcommander.app.data

import android.content.Context
import com.sshcommander.app.Shortcuts
import com.sshcommander.app.widget.Widgets
import org.json.JSONArray

/**
 * Хранение команд и SSH-ключа в приватных SharedPreferences приложения.
 * Команды (с паролями) и закрытый ключ шифруются ключом Android Keystore ([SecureBox]);
 * данные старых версий читаются как есть и при первом чтении перешифровываются.
 */
object CommandStore {
    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("store", Context.MODE_PRIVATE)

    // load() зовётся часто (виджеты раз в секунду во время ожидания) — кэшируем расшифровку
    @Volatile private var cache: Pair<String, List<Command>>? = null

    fun load(ctx: Context): List<Command> {
        val raw = prefs(ctx).getString("commands", null) ?: return emptyList()
        cache?.let { (r, list) -> if (r == raw) return list }
        val list = try {
            val arr = JSONArray(SecureBox.decrypt(raw))
            (0 until arr.length()).map { Command.fromJson(arr.getJSONObject(it)) }
        } catch (e: Exception) {
            return emptyList()
        }
        cache = raw to list
        if (!SecureBox.isEncrypted(raw)) writeCommands(ctx, list) // миграция в зашифрованный вид
        return list
    }

    fun save(ctx: Context, list: List<Command>) {
        writeCommands(ctx, list)
        Shortcuts.update(ctx, list)
        Widgets.updateAll(ctx) // название/иконка команды на виджетах
    }

    private fun writeCommands(ctx: Context, list: List<Command>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        val plain = arr.toString()
        val stored = SecureBox.encrypt(plain) ?: plain
        prefs(ctx).edit().putString("commands", stored).apply()
        cache = stored to list
    }

    fun loadServers(ctx: Context): List<Server> {
        val raw = prefs(ctx).getString("servers", null) ?: return emptyList()
        return try {
            val arr = JSONArray(SecureBox.decrypt(raw))
            (0 until arr.length()).map { Server.fromJson(arr.getJSONObject(it)) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun writeServers(ctx: Context, list: List<Server>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        val plain = arr.toString()
        prefs(ctx).edit().putString("servers", SecureBox.encrypt(plain) ?: plain).apply()
    }

    /** Сохраняет серверы и команды, предварительно связав их ([Server.link]). Возвращает сохранённое. */
    fun saveAll(ctx: Context, servers: List<Server>, commands: List<Command>): Pair<List<Server>, List<Command>> {
        val linked = Server.link(servers, commands)
        writeServers(ctx, linked.first)
        save(ctx, linked.second)
        return linked
    }

    /** Серверы и команды. При первом запуске v3.0 серверы создаются из данных команд. */
    fun loadAll(ctx: Context): Pair<List<Server>, List<Command>> {
        val servers = loadServers(ctx)
        val commands = load(ctx)
        val linked = Server.link(servers, commands)
        if (linked.first != servers || linked.second != commands) saveAll(ctx, linked.first, linked.second)
        return linked
    }

    fun loadKey(ctx: Context): SshKey? {
        val p = prefs(ctx)
        val priv = p.getString("key_priv", null) ?: return null
        val pub = p.getString("key_pub", null) ?: return null
        val key = try { SshKey(SecureBox.decrypt(priv), pub) } catch (e: Exception) { return null }
        if (!SecureBox.isEncrypted(priv)) saveKey(ctx, key)
        return key
    }

    fun saveKey(ctx: Context, key: SshKey) {
        prefs(ctx).edit()
            .putString("key_priv", SecureBox.encrypt(key.privateKey) ?: key.privateKey)
            .putString("key_pub", key.publicKey)
            .apply()
    }
}
