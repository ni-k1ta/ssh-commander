package com.sshcommander.app.data

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import com.sshcommander.app.power.HostProber
import com.sshcommander.app.power.SystemPingProber
import com.sshcommander.app.tile.ServerTileService
import com.sshcommander.app.widget.Widgets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/**
 * Последнее известное состояние серверов (в сети / выключен) по адресу.
 * Обновляется: проверками в приложении, по тапу на переключатель, фоновой проверкой
 * виджетов (раз в ~15 мин) и итогами выключения/включения.
 */
object HostStatus {
    data class Info(val state: HostState, val at: Long)

    private val _flow = MutableStateFlow<Map<String, Info>>(emptyMap())
    val flow: StateFlow<Map<String, Info>> = _flow
    @Volatile private var loaded = false

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("host_status", Context.MODE_PRIVATE)
    private fun key(host: String) = host.trim().lowercase()

    fun get(ctx: Context, host: String): Info? { load(ctx); return _flow.value[key(host)] }

    fun set(ctx: Context, host: String, state: HostState) {
        load(ctx)
        val info = Info(state, System.currentTimeMillis())
        val old = _flow.value[key(host)]
        _flow.update { it + (key(host) to info) }
        prefs(ctx).edit().putString(key(host), JSONObject().put("s", state.name).put("t", info.at).toString()).apply()
        if (old?.state != state) {
            Widgets.updateAll(ctx)
            runCatching { TileService.requestListeningState(ctx, ComponentName(ctx, ServerTileService::class.java)) }
        }
    }

    suspend fun refresh(ctx: Context, host: String, port: Int, prober: HostProber = SystemPingProber()): HostState {
        val s = probeHostState(prober, host, port)
        set(ctx, host, s)
        return s
    }

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val m = prefs(ctx).all.mapNotNull { (k, v) ->
            runCatching {
                val o = JSONObject(v as String)
                k to Info(HostState.valueOf(o.getString("s")), o.getLong("t"))
            }.getOrNull()
        }.toMap()
        _flow.update { m + it }
    }
}
