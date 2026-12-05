package com.sshcommander.app.exec

import com.sshcommander.app.tr
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.KeyPair
import com.jcraft.jsch.Session
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import com.sshcommander.app.data.AuthType
import com.sshcommander.app.data.Command
import com.sshcommander.app.data.KnownHosts
import com.sshcommander.app.data.RunResult
import com.sshcommander.app.data.SshKey
import com.sshcommander.app.power.SendOutcome
import java.io.ByteArrayOutputStream
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

object SshRunner {
    private const val WAIT_MS = 60_000L
    private val SUDO_REGEX = Regex("(^|[\\s;&|(])sudo(?=\\s)")

    /**
     * Shutdown phase 1: connect, send the command and wait for it no longer than [graceMs].
     *  - connection/authentication error → exception (a real error, it is shown);
     *  - non-zero exit code within [graceMs] (e.g. sudo wants a password) → Error;
     *  - exit code 0, dropped connection or "still running" after sending → Sent:
     *    sshd on a server that is shutting down drops the connection; that is success, not an error.
     */
    fun sendAndDetach(cmd: Command, key: SshKey?, graceMs: Long = 2_000): SendOutcome {
        val session = connect(cmd, key)
        try {
            val useSudoPw = cmd.sudoWithPassword && cmd.sudoPassword.isNotEmpty()
            val script = if (useSudoPw) cmd.script.replace(SUDO_REGEX, "$1sudo -S -p ''") else cmd.script
            val channel = session.openChannel("exec") as ChannelExec
            channel.setCommand(script)
            val stdin = channel.outputStream
            val stdout = channel.inputStream
            val stderr = channel.errStream
            channel.connect(10_000)
            // from here on the command is sent: any drop after this is expected shutdown behavior
            val out = ByteArrayOutputStream()
            try {
                if (useSudoPw) {
                    stdin.write((cmd.sudoPassword + "\n").toByteArray())
                    stdin.flush()
                }
                stdin.close()
                val buf = ByteArray(4096)
                val deadline = System.currentTimeMillis() + graceMs
                while (System.currentTimeMillis() < deadline) {
                    while (stdout.available() > 0) { val n = stdout.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                    while (stderr.available() > 0) { val n = stderr.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                    if (channel.isClosed || !session.isConnected) break
                    Thread.sleep(50)
                }
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                return SendOutcome.Sent(tr("соединение разорвано сервером", "connection dropped by the server"))
            }
            val output = out.toString(Charsets.UTF_8.name()).trim().takeLast(2000)
            return when {
                !channel.isClosed && session.isConnected -> SendOutcome.Sent(tr("команда отправлена", "command sent"))
                !session.isConnected -> SendOutcome.Sent(tr("соединение разорвано сервером", "connection dropped by the server"))
                channel.exitStatus == 0 -> SendOutcome.Sent(tr("команда принята", "command accepted"))
                channel.exitStatus == -1 -> SendOutcome.Sent(tr("соединение закрыто сервером", "connection closed by the server"))
                else -> SendOutcome.Error(tr("код выхода ${channel.exitStatus}", "exit code ${channel.exitStatus}") + suffix(output) + sudoHint(output))
            }
        } finally {
            runCatching { session.disconnect() }
        }
    }

    private fun connect(cmd: Command, key: SshKey?): Session {
        val jsch = JSch()
        if (cmd.authType == AuthType.KEY) {
            requireNotNull(key) { tr("SSH-ключ не создан. Откройте экран «SSH-ключ» в приложении.", "No SSH key yet. Open the \"SSH key\" screen in the app.") }
            jsch.addIdentity("ssh-commander", key.privateKey.toByteArray(), key.publicKey.toByteArray(), null)
        }
        val session = jsch.getSession(cmd.user, cmd.host, cmd.sshPort)
        session.setConfig("StrictHostKeyChecking", "no")
        if (cmd.authType == AuthType.PASSWORD) {
            session.setPassword(cmd.password)
            session.userInfo = PasswordInfo(cmd.password)
            session.setConfig("PreferredAuthentications", "password,keyboard-interactive")
        } else {
            session.setConfig("PreferredAuthentications", "publickey")
        }
        session.timeout = 15_000
        session.connect(10_000)
        // TOFU: the server key is remembered on the first connection and compared on the following ones
        try {
            val hk = session.hostKey
            KnownHosts.verify(cmd.host, cmd.sshPort, hk.type, hk.key, hk.getFingerPrint(jsch))
        } catch (e: KnownHosts.ChangedException) {
            session.disconnect()
            throw e
        }
        return session
    }

    /** Run a helper command and return its output (stdout+stderr). A non-zero exit code throws. */
    fun capture(cmd: Command, key: SshKey?, script: String, timeoutMs: Long = 20_000): String {
        val session = connect(cmd, key)
        try {
            val channel = session.openChannel("exec") as ChannelExec
            channel.setCommand(script)
            val stdout = channel.inputStream
            val stderr = channel.errStream
            channel.connect(10_000)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (true) {
                while (stdout.available() > 0) { val n = stdout.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                while (stderr.available() > 0) { val n = stderr.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                if (channel.isClosed && stdout.available() == 0 && stderr.available() == 0) break
                if (System.currentTimeMillis() > deadline) throw java.io.IOException(tr("команда не завершилась за ${timeoutMs / 1000} с", "the command did not finish in ${timeoutMs / 1000} s"))
                Thread.sleep(50)
            }
            val text = out.toString(Charsets.UTF_8.name())
            val exit = channel.exitStatus
            channel.disconnect()
            if (exit != 0) throw java.io.IOException(tr("код выхода $exit", "exit code $exit") + suffix(text.trim().takeLast(1000)))
            return text
        } finally {
            session.disconnect()
        }
    }

    /**
     * Install the app's public key on the server (like ssh-copy-id) using password login
     * and check that key login works. Throws an exception with the reason on failure.
     */
    fun installKey(cmd: Command, key: SshKey) {
        require(cmd.authType == AuthType.PASSWORD) { tr("Нужен вход по паролю", "Password login is required") }
        val pub = key.publicKey.trim()
        require(!pub.contains('\'') && !pub.contains('\n')) { tr("Некорректный открытый ключ", "Invalid public key") }
        capture(
            cmd, null,
            "umask 077; mkdir -p ~/.ssh && touch ~/.ssh/authorized_keys && chmod 700 ~/.ssh && " +
                "chmod 600 ~/.ssh/authorized_keys && " +
                "(grep -qxF '$pub' ~/.ssh/authorized_keys || echo '$pub' >> ~/.ssh/authorized_keys)",
        )
        try {
            capture(cmd.copy(authType = AuthType.KEY, password = ""), key, "true")
        } catch (e: Exception) {
            throw java.io.IOException(
                tr("Ключ добавлен, но вход по нему не удался: ${describe(e)}. ", "The key was added, but logging in with it failed: ${describe(e)}. ") +
                    tr("Проверьте, что на сервере разрешён вход по ключу (PubkeyAuthentication yes).", "Check that key login is allowed on the server (PubkeyAuthentication yes)."), e,
            )
        }
    }

    fun run(cmd: Command, key: SshKey?): RunResult {
        val session = connect(cmd, key)

        try {
            val useSudoPw = cmd.sudoWithPassword && cmd.sudoPassword.isNotEmpty()
            // sudo -S reads the password from stdin, -p '' removes the prompt from the output
            val script = if (useSudoPw) cmd.script.replace(SUDO_REGEX, "$1sudo -S -p ''") else cmd.script

            val channel = session.openChannel("exec") as ChannelExec
            channel.setCommand(script)
            val stdin = channel.outputStream
            val stdout = channel.inputStream
            val stderr = channel.errStream
            channel.connect(10_000)

            if (useSudoPw) {
                stdin.write((cmd.sudoPassword + "\n").toByteArray())
                stdin.flush()
            }
            stdin.close()

            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            val deadline = System.currentTimeMillis() + WAIT_MS
            var timedOut = false
            while (true) {
                while (stdout.available() > 0) {
                    val n = stdout.read(buf); if (n < 0) break; out.write(buf, 0, n)
                }
                while (stderr.available() > 0) {
                    val n = stderr.read(buf); if (n < 0) break; out.write(buf, 0, n)
                }
                if (channel.isClosed) {
                    if (stdout.available() > 0 || stderr.available() > 0) continue
                    break
                }
                if (!session.isConnected) break
                if (System.currentTimeMillis() > deadline) { timedOut = true; break }
                Thread.sleep(80)
            }
            val exit = channel.exitStatus
            channel.disconnect()

            val output = out.toString(Charsets.UTF_8.name()).trim().takeLast(3000)
            return when {
                timedOut -> RunResult(true, tr("Команда запущена, но не завершилась за ${WAIT_MS / 1000} с", "The command started but did not finish in ${WAIT_MS / 1000} s") + suffix(output))
                exit == 0 -> RunResult(true, tr("Выполнено", "Done") + suffix(output))
                exit == -1 -> RunResult(true, tr("Соединение закрыто сервером (похоже, он выключается или перезагружается)", "Connection closed by the server (it seems to be shutting down or rebooting)") + suffix(output))
                else -> RunResult(false, tr("Код выхода $exit", "Exit code $exit") + suffix(output) + sudoHint(output))
            }
        } finally {
            session.disconnect()
        }
    }

    private fun suffix(output: String) = if (output.isEmpty()) "" else "\n\n$output"

    private fun sudoHint(output: String) =
        if (output.contains("terminal is required") || output.contains("password is required") ||
            output.contains("no tty present") || output.contains("incorrect password")
        ) tr("\n\nsudo требует пароль: включите «sudo запрашивает пароль» в настройках сервера или настройте NOPASSWD на сервере.", "\n\nsudo wants a password: turn on \"sudo asks for a password\" in the server settings or set up NOPASSWD on the server.")
        else ""

    fun generateKey(): SshKey {
        val kp = KeyPair.genKeyPair(JSch(), KeyPair.RSA, 3072)
        try {
            val priv = ByteArrayOutputStream().also { kp.writePrivateKey(it) }.toString("UTF-8")
            val pub = ByteArrayOutputStream().also { kp.writePublicKey(it, "ssh-commander") }.toString("UTF-8").trim()
            return SshKey(priv, pub)
        } finally {
            kp.dispose()
        }
    }

    /** Turns exceptions into readable messages. */
    fun describe(e: Throwable): String {
        val msg = e.message ?: e.javaClass.simpleName
        val cause = e.cause
        return when {
            e is JSchException && (msg.contains("Auth fail", true) || msg.contains("Auth cancel", true)) ->
                tr("Ошибка авторизации: неверный логин/пароль или ключ не добавлен на сервер", "Authentication failed: wrong login/password, or the key is not added on the server")
            e is UnknownHostException || cause is UnknownHostException -> tr("Не удалось найти хост: $msg", "Host not found: $msg")
            e is SocketTimeoutException || cause is SocketTimeoutException || msg.contains("timeout", true) ->
                tr("Сервер не отвечает (таймаут). Он включён и доступен из этой сети?", "The server does not respond (timeout). Is it on and reachable from this network?")
            e is ConnectException || cause is ConnectException || msg.contains("refused", true) ->
                tr("Подключение отклонено: сервер недоступен или SSH не запущен", "Connection refused: the server is unreachable or SSH is not running")
            e is NoRouteToHostException || cause is NoRouteToHostException || msg.contains("unreachable", true) ->
                tr("Нет маршрута до сервера (проверьте Wi-Fi / VPN)", "No route to the server (check Wi-Fi / VPN)")
            else -> msg
        }
    }

    private class PasswordInfo(private val pw: String) : UserInfo, UIKeyboardInteractive {
        override fun getPassphrase(): String? = null
        override fun getPassword(): String = pw
        override fun promptPassword(message: String?) = true
        override fun promptPassphrase(message: String?) = false
        override fun promptYesNo(message: String?) = true
        override fun showMessage(message: String?) {}
        override fun promptKeyboardInteractive(
            destination: String?, name: String?, instruction: String?,
            prompt: Array<String>?, echo: BooleanArray?,
        ): Array<String> = Array(prompt?.size ?: 0) { pw }
    }
}
