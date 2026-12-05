package com.sshcommander.app.data

import com.sshcommander.app.tr
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Export/import of commands and the SSH key to a file. With a password the file is encrypted
 * (PBKDF2-HMAC-SHA256 → AES-256-GCM), without one it is plain JSON.
 */
object Backup {
    private const val FORMAT = "ssh-commander-backup"
    private const val ITERATIONS = 120_000

    class NeedPasswordException : Exception(tr("Файл зашифрован — введите пароль", "The file is encrypted: enter the password"))
    class WrongPasswordException : Exception(tr("Неверный пароль", "Wrong password"))
    class BadFileException(msg: String) : Exception(msg)

    data class Content(val commands: List<Command>, val key: SshKey?, val servers: List<Server> = emptyList())

    fun export(content: Content, password: String?): String {
        val payload = JSONObject()
            .put("servers", JSONArray().apply { content.servers.forEach { put(it.toJson()) } })
            .put("commands", JSONArray().apply { content.commands.forEach { put(it.toJson()) } })
        content.key?.let { payload.put("key", JSONObject().put("private", it.privateKey).put("public", it.publicKey)) }

        val root = JSONObject().put("format", FORMAT).put("version", 1)
        if (password.isNullOrEmpty()) {
            root.put("data", payload)
        } else {
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, derive(password, salt), GCMParameterSpec(128, iv))
            val ct = c.doFinal(payload.toString().toByteArray(Charsets.UTF_8))
            root.put(
                "encrypted",
                JSONObject().put("kdf", "PBKDF2WithHmacSHA256").put("iterations", ITERATIONS)
                    .put("salt", b64(salt)).put("iv", b64(iv)).put("data", b64(ct)),
            )
        }
        return root.toString(2)
    }

    fun isEncrypted(text: String): Boolean = runCatching { JSONObject(text).has("encrypted") }.getOrDefault(false)

    fun import(text: String, password: String?): Content {
        val root = try { JSONObject(text) } catch (e: Exception) { throw BadFileException(tr("Это не файл резервной копии", "This is not a backup file")) }
        if (root.optString("format") != FORMAT) throw BadFileException(tr("Это не файл резервной копии SSH Commander", "This is not an SSH Commander backup file"))
        val payload = if (root.has("encrypted")) {
            if (password.isNullOrEmpty()) throw NeedPasswordException()
            val e = root.getJSONObject("encrypted")
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(
                Cipher.DECRYPT_MODE,
                derive(password, unb64(e.getString("salt")), e.optInt("iterations", ITERATIONS)),
                GCMParameterSpec(128, unb64(e.getString("iv"))),
            )
            val plain = try { c.doFinal(unb64(e.getString("data"))) } catch (_: AEADBadTagException) { throw WrongPasswordException() }
            JSONObject(String(plain, Charsets.UTF_8))
        } else {
            root.optJSONObject("data") ?: throw BadFileException(tr("В файле нет данных", "The file contains no data"))
        }
        val arr = payload.optJSONArray("commands") ?: JSONArray()
        val commands = (0 until arr.length()).map { Command.fromJson(arr.getJSONObject(it)) }
        val key = payload.optJSONObject("key")?.let { SshKey(it.getString("private"), it.getString("public")) }
        // backups made before v3.0 have no servers: Server.link builds them from command data
        val srv = payload.optJSONArray("servers") ?: JSONArray()
        val servers = (0 until srv.length()).map { Server.fromJson(srv.getJSONObject(it)) }
        return Content(commands, key, servers)
    }

    /** Merge by id: matching items are replaced, new ones are appended. */
    fun <T> merge(current: List<T>, imported: List<T>, id: (T) -> String): List<T> {
        val byId = imported.associateBy(id)
        val have = current.map(id).toSet()
        return current.map { byId[id(it)] ?: it } + imported.filter { id(it) !in have }
    }

    fun merge(current: List<Command>, imported: List<Command>): List<Command> = merge(current, imported) { it.id }

    private fun derive(password: String, salt: ByteArray, iterations: Int = ITERATIONS): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val bytes = f.generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256)).encoded
        return SecretKeySpec(bytes, "AES")
    }

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String) = Base64.getDecoder().decode(s)
}
