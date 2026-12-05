package com.sshcommander.app.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetInfoTest {

    @Test
    fun subnet_24() {
        val s = Subnet.parse("192.168.0.42", 24)!!
        assertEquals("192.168.0.255", s.broadcastText)
        val t = s.scanTargets()
        assertEquals(253, t.size) // 254 addresses minus our own
        assertEquals("192.168.0.1", t.first())
        assertEquals("192.168.0.254", t.last())
        assertTrue("192.168.0.42" !in t)
    }

    @Test
    fun subnet_hugeNetwork_scansOnly24AroundPhone() {
        val s = Subnet.parse("10.1.2.3", 8)!!
        assertEquals("10.255.255.255", s.broadcastText)
        val t = s.scanTargets()
        assertEquals(253, t.size)
        assertTrue(t.all { it.startsWith("10.1.2.") })
    }

    @Test
    fun subnet_23() {
        assertEquals(509, Subnet.parse("192.168.0.42", 23)!!.scanTargets().size)
    }

    private val ubuntu = """
        1: lo    inet 127.0.0.1/8 scope host lo\       valid_lft forever preferred_lft forever
        2: enp3s0    inet 192.168.0.11/24 brd 192.168.0.255 scope global dynamic noprefixroute enp3s0\       valid_lft 80000sec
        3: docker0    inet 172.17.0.1/16 brd 172.17.255.255 scope global docker0\       valid_lft forever
        ---
        1: lo: <LOOPBACK,UP,LOWER_UP> mtu 65536 qdisc noqueue state UNKNOWN mode DEFAULT group default qlen 1000\    link/loopback 00:00:00:00:00:00 brd 00:00:00:00:00:00
        2: enp3s0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500 qdisc fq_codel state UP mode DEFAULT group default qlen 1000\    link/ether 00:1c:c0:ed:29:04 brd ff:ff:ff:ff:ff:ff
        3: docker0: <NO-CARRIER,BROADCAST,MULTICAST,UP> mtu 1500 qdisc noqueue state DOWN mode DEFAULT group default \    link/ether 02:42:ab:cd:ef:01 brd ff:ff:ff:ff:ff:ff
        ---
        default via 192.168.0.1 dev enp3s0 proto dhcp metric 100
    """.trimIndent()

    @Test
    fun serverNet_byConnectedIp() {
        val n = ServerNetParser.parse(ubuntu, "192.168.0.11")!!
        assertEquals("enp3s0", n.iface)
        assertEquals("00:1C:C0:ED:29:04", n.mac)
        assertEquals("192.168.0.255", n.broadcast)
    }

    @Test
    fun serverNet_hostnameFallsBackToDefaultRoute() {
        val n = ServerNetParser.parse(ubuntu, "server.local")!!
        assertEquals("enp3s0", n.iface)
        assertEquals("00:1C:C0:ED:29:04", n.mac)
    }

    @Test
    fun serverNet_noBrd_computedFromPrefix() {
        val out = """
            2: eth0    inet 10.0.0.7/24 scope global eth0
            ---
            2: eth0@if5: <BROADCAST,UP> mtu 1500\    link/ether aa:bb:cc:dd:ee:ff brd ff:ff:ff:ff:ff:ff
            ---
        """.trimIndent()
        val n = ServerNetParser.parse(out, "10.0.0.7")!!
        assertEquals("eth0", n.iface)
        assertEquals("AA:BB:CC:DD:EE:FF", n.mac)
        assertEquals("10.0.0.255", n.broadcast)
    }

    @Test
    fun localIp_ranges() {
        listOf("192.168.1.11", "10.0.0.5", "172.16.0.1", "172.31.255.1", "100.100.1.2", "169.254.3.4")
            .forEach { assertEquals(it, true, isLocalIp(it)) }
        listOf("192.169.1.11", "172.32.0.1", "8.8.8.8", "100.128.0.1")
            .forEach { assertEquals(it, false, isLocalIp(it)) }
        assertNull(isLocalIp("nas.local"))
        assertNull(isLocalIp("192.168.1"))
    }

    @Test
    fun serverNet_garbage() {
        assertNull(ServerNetParser.parse("ip: command not found", "1.2.3.4"))
    }
}
