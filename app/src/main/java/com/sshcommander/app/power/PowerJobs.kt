package com.sshcommander.app.power

import android.content.Context
import com.sshcommander.app.data.Command
import com.sshcommander.app.data.HostState
import com.sshcommander.app.data.HostStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Реестр запущенных действий и их последних результатов (по id команды).
 * Его наблюдают приложение, всплывающее меню, уведомление и виджеты — логика одна.
 * Сама работа выполняется в [PowerService]; здесь только состояние и отмена.
 */
object PowerJobs {

    data class Entry(
        val commandId: String,
        val name: String,
        val action: PowerAction,
        /** null — запись восстановлена из хранилища после перезапуска процесса. */
        val state: PowerState?,
        val shortText: String,
        val longText: String,
        val active: Boolean,
        /** true — успех, false — ошибка/таймаут, null — отменено или ещё идёт. */
        val ok: Boolean?,
        val startedAt: Long,
        val updatedAt: Long,
    ) {
        /** Доля прошедшего времени ожидания (для прогресс-бара), если идёт ожидание. */
        val progress: Float?
            get() = (state as? PowerState.Waiting)?.let { (it.elapsedMs.toFloat() / it.timeoutMs).coerceIn(0f, 1f) }
    }

    private val _entries = MutableStateFlow<Map<String, Entry>>(emptyMap())
    val entries: StateFlow<Map<String, Entry>> = _entries
    private val jobs = ConcurrentHashMap<String, Job>()
    @Volatile private var restored = false

    fun isRunning(id: String) = jobs[id]?.isActive == true
    fun anyRunning() = jobs.values.any { it.isActive }
    fun entry(ctx: Context, id: String): Entry? { restore(ctx); return _entries.value[id] }

    /** Запускает действие в [scope] (скоуп сервиса). false — уже выполняется. */
    @Synchronized
    fun launch(scope: CoroutineScope, ctx: Context, cmd: Command, onFinished: (Entry) -> Unit): Boolean {
        restore(ctx)
        if (isRunning(cmd.id)) return false
        val action = PowerRunner.actionOf(cmd)
        val started = System.currentTimeMillis()
        val appCtx = ctx.applicationContext
        publish(appCtx, cmd, action, PowerState.Sending, started)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val r = PowerRunner.run(appCtx, cmd) { s -> publish(appCtx, cmd, action, s, started) }
                // итог подтверждён проверками — это и есть свежее состояние сервера
                if (r is PowerState.Succeeded) cmd.statusHost?.let { host ->
                    when (action) {
                        PowerAction.SHUTDOWN -> HostStatus.set(appCtx, host, HostState.OFFLINE)
                        PowerAction.WAKE, PowerAction.REBOOT -> HostStatus.set(appCtx, host, HostState.ONLINE)
                        PowerAction.PLAIN -> {}
                    }
                }
            } finally {
                jobs.remove(cmd.id)
                _entries.value[cmd.id]?.let(onFinished)
            }
        }
        jobs[cmd.id] = job
        job.start()
        return true
    }

    /** Прекращает ожидание. Уже отправленная команда не откатывается. */
    fun cancel(id: String): Boolean {
        val job = jobs[id] ?: return false
        job.cancel()
        return true
    }

    fun cancelAll() = jobs.values.forEach { it.cancel() }

    private fun publish(ctx: Context, cmd: Command, action: PowerAction, s: PowerState, started: Long) {
        val e = Entry(
            commandId = cmd.id,
            name = cmd.name,
            action = action,
            state = s,
            shortText = PowerTexts.short(action, s),
            longText = PowerTexts.long(action, s),
            active = s.isActive,
            ok = when (s) {
                is PowerState.Succeeded -> true
                is PowerState.Failed, is PowerState.TimedOut -> false
                else -> null
            },
            startedAt = started,
            updatedAt = System.currentTimeMillis(),
        )
        _entries.update { it + (cmd.id to e) }
        if (!e.active) persist(ctx, e)
    }

    // ── Последний результат переживает перезапуск процесса (виджет показывает его и потом) ──

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("power_last", Context.MODE_PRIVATE)

    private fun persist(ctx: Context, e: Entry) {
        val o = JSONObject()
            .put("name", e.name).put("action", e.action.name)
            .put("short", e.shortText).put("long", e.longText)
            .put("ok", e.ok ?: JSONObject.NULL)
            .put("started", e.startedAt).put("updated", e.updatedAt)
        prefs(ctx).edit().putString(e.commandId, o.toString()).apply()
    }

    fun forget(ctx: Context, id: String) {
        prefs(ctx).edit().remove(id).apply()
        _entries.update { it - id }
    }

    @Synchronized
    fun restore(ctx: Context) {
        if (restored) return
        restored = true
        val loaded = prefs(ctx).all.mapNotNull { (id, raw) ->
            try {
                val o = JSONObject(raw as String)
                id to Entry(
                    commandId = id,
                    name = o.optString("name"),
                    action = PowerAction.entries.firstOrNull { it.name == o.optString("action") } ?: PowerAction.PLAIN,
                    state = null,
                    shortText = o.optString("short"),
                    longText = o.optString("long"),
                    active = false,
                    ok = if (o.isNull("ok")) null else o.optBoolean("ok"),
                    startedAt = o.optLong("started"),
                    updatedAt = o.optLong("updated"),
                )
            } catch (_: Exception) {
                null
            }
        }.toMap()
        // уже идущие в памяти записи важнее сохранённых
        _entries.update { loaded + it }
    }
}
