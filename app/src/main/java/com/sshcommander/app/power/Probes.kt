package com.sshcommander.app.power

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

/** Проверка доступности хоста. Заменяемая — в тестах подставляется фейк. */
interface HostProber {
    /** ICMP-проверка: отвечает ли хост вообще. Должна укладываться примерно в секунду. */
    suspend fun ping(host: String): Probe

    /** Открыт ли TCP-порт (для «SSH доступен»). */
    suspend fun tcpOpen(host: String, port: Int): Boolean
}

/**
 * Реальная проверка через системную утилиту `ping` (ProcessBuilder).
 *
 * Почему так, а не InetAddress.isReachable():
 *  - isReachable без root на многих прошивках не может отправить ICMP и молча откатывается
 *    на TCP-соединение с портом 7 (echo). Тогда «недоступен» значит лишь «порт 7 закрыт»,
 *    и выключенный хост неотличим от включённого с файрволом — для нас это неприемлемо;
 *  - она не различает «нет ответа» и «у телефона нет сети» — обе ситуации дают false;
 *  - системный /system/bin/ping (iputils) есть на всех версиях Android, работает без root
 *    (через ICMP datagram-сокеты / setuid) и даёт однозначные коды выхода:
 *      0 — ответ получен (UP), 1 — ответа нет (DOWN), иное — ошибка (UNKNOWN: нет сети и т. п.).
 *    UNKNOWN не засчитывается как «не ответил», поэтому потеря Wi-Fi на телефоне
 *    не превратится в ложное «сервер выключен».
 */
class SystemPingProber(
    private val pingBinary: String = "ping",
    private val pingTimeoutSec: Int = 1,
    private val tcpTimeoutMs: Int = 1000,
) : HostProber {

    override suspend fun ping(host: String): Probe = runInterruptible(Dispatchers.IO) {
        val process = try {
            ProcessBuilder(pingBinary, "-c", "1", "-W", pingTimeoutSec.toString(), host)
                .redirectErrorStream(true)
                .start()
        } catch (e: Exception) {
            return@runInterruptible Probe.UNKNOWN
        }
        try {
            // вывод не нужен, но буфер надо вычитать, чтобы процесс не повис на записи
            Thread { runCatching { process.inputStream.use { it.readBytes() } } }.start()
            if (!process.waitFor(pingTimeoutSec + 2L, TimeUnit.SECONDS)) return@runInterruptible Probe.UNKNOWN
            when (process.exitValue()) {
                0 -> Probe.UP
                1 -> Probe.DOWN
                else -> Probe.UNKNOWN
            }
        } finally {
            process.destroy()
        }
    }

    override suspend fun tcpOpen(host: String, port: Int): Boolean = runInterruptible(Dispatchers.IO) {
        try {
            Socket().use { it.connect(InetSocketAddress(host, port), tcpTimeoutMs) }
            true
        } catch (e: Exception) {
            false
        }
    }
}
