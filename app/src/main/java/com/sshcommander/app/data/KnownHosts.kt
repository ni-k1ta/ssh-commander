package com.sshcommander.app.data

import com.sshcommander.app.tr
import android.content.Context
import org.json.JSONObject

/**
 * Server key verification, TOFU (trust on first use), like OpenSSH known_hosts:
 * the key is remembered on the first connection and compared on the following ones.
 * If the key changed (OS reinstall… or spoofing), the connection is aborted with a clear error,
 * and the key can be "forgotten" on the "SSH key" screen.
 */
object KnownHosts {
    data class Entry(val hostPort: String, val type: String, val key: String, val fingerprint: String, val at: Long)

    class ChangedException(hostPort: String, old: String, new: String) : Exception(
        tr("Ключ сервера $hostPort изменился!\nБыл: $old\nСтал: $new\n\n", "The key of server $hostPort has changed!\nWas: $old\nNow: $new\n\n") +
            tr("Если сервер переустанавливали — откройте «SSH-ключ → Известные серверы» и забудьте старый ключ. ", "If the server was reinstalled, open \"SSH key → Known servers\" and forget the old key. ") +
            tr("Если нет — возможно, кто-то подменяет сервер.", "If not, someone may be impersonating the server.")
    )

    @Volatile private var appCtx: Context? = null

    fun init(ctx: Context) { appCtx = ctx.applicationContext }

    private fun prefs(): android.content.SharedPreferences? =
        appCtx?.getSharedPreferences("known_hosts", Context.MODE_PRIVATE)

    /** Remember on the first connection, compare on the following ones. */
    fun verify(host: String, port: Int, type: String, key: String, fingerprint: String) {
        val p = prefs() ?: return
        val id = "${host.lowercase()}:$port"
        val known = p.getString(id, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (known == null) {
            p.edit().putString(
                id,
                JSONObject().put("type", type).put("key", key).put("fp", fingerprint).put("at", System.currentTimeMillis()).toString(),
            ).apply()
            return
        }
        if (known.optString("key") != key) throw ChangedException(id, known.optString("fp"), fingerprint)
    }

    fun list(ctx: Context): List<Entry> =
        ctx.getSharedPreferences("known_hosts", Context.MODE_PRIVATE).all.mapNotNull { (k, v) ->
            runCatching {
                val o = JSONObject(v as String)
                Entry(k, o.optString("type"), o.optString("key"), o.optString("fp"), o.optLong("at"))
            }.getOrNull()
        }.sortedBy { it.hostPort }

    fun forget(ctx: Context, hostPort: String) {
        ctx.getSharedPreferences("known_hosts", Context.MODE_PRIVATE).edit().remove(hostPort).apply()
    }
}
