package com.sshcommander.app.exec

import com.sshcommander.app.tr
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

object WakeOnLan {
    private val MAC_REGEX = Regex("^[0-9A-Fa-f]{2}([:\\-.]?[0-9A-Fa-f]{2}){5}$")

    fun isValidMac(mac: String) = MAC_REGEX.matches(mac.trim())

    private fun parseMac(mac: String): ByteArray {
        require(isValidMac(mac)) { tr("Неверный MAC-адрес: $mac", "Invalid MAC address: $mac") }
        val hex = mac.replace(Regex("[^0-9A-Fa-f]"), "")
        return ByteArray(6) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    /** Sends a magic packet: 6 bytes of 0xFF + 16 repeats of the MAC. */
    fun send(mac: String, broadcast: String, port: Int) {
        val macBytes = parseMac(mac)
        val data = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) data[i] = 0xFF.toByte()
        for (i in 1..16) System.arraycopy(macBytes, 0, data, i * 6, 6)

        val targets = linkedSetOf(broadcast.ifBlank { "255.255.255.255" }, "255.255.255.255")
            .map { InetAddress.getByName(it) }
        DatagramSocket().use { socket ->
            socket.broadcast = true
            repeat(3) {
                for (addr in targets) socket.send(DatagramPacket(data, data.size, addr, port))
                Thread.sleep(60)
            }
        }
    }
}
