package com.sshcommander.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputFormatTest {

    /** Typing one character at a time, as from a keyboard. */
    private fun type(chars: String, f: (String, String) -> String): String =
        chars.fold("") { acc, c -> f(acc, acc + c) }

    @Test
    fun mac_typing_insertsColons() {
        assertEquals("00:", type("00", InputFormat::mac))
        assertEquals("00:1C:C0:ED:29:04", type("001cc0ed2904", InputFormat::mac))
    }

    @Test
    fun mac_paste_anyFormat() {
        assertEquals("00:1C:C0:ED:29:04", InputFormat.mac("", "00-1c-c0-ed-29-04"))
        assertEquals("00:1C:C0:ED:29:04", InputFormat.mac("", "001C.C0ED.2904"))
        assertEquals("00:1C:C0:ED:29:04", InputFormat.mac("", "001cc0ed2904ff")) // the excess is cut off
    }

    @Test
    fun mac_backspace_removesColonWithoutReAdding() {
        assertEquals("00", InputFormat.mac("00:", "00"))
        assertEquals("00:1", InputFormat.mac("00:1C", "00:1"))
    }

    @Test
    fun ip_typing_autoDots() {
        assertEquals("192.168.0.11", type("192168011", InputFormat::ip))
        assertEquals("10.0.0.5", type("10.0.0.5", InputFormat::ip))
        // "26" cannot continue (>255): the dot is inserted automatically
        assertEquals("26.", type("26", InputFormat::ip))
        // "25" + "6" = 256 > 255 → "6" goes to the next section
        assertEquals("25.6", type("256", InputFormat::ip))
        assertEquals("0.", type("0", InputFormat::ip))
    }

    @Test
    fun ip_commaAsDot_andDuplicateDotsIgnored() {
        assertEquals("10.1", type("10,1", InputFormat::ip))
        assertEquals("192.", type("192.", InputFormat::ip)) // a dot after an auto-dot is not doubled
    }

    @Test
    fun ip_backspaceAndLimits() {
        assertEquals("192", InputFormat.ip("192.", "192"))
        assertEquals("1.2.3.45", type("1.2.3.4.5", InputFormat::ip)) // there is no fifth section
        assertEquals("255.255.255.255", type("255255255255", InputFormat::ip))
    }

    @Test
    fun ip_hostnameLeftAsIs() {
        assertEquals("server.local", InputFormat.ip("server.loca", "server.local"))
    }

    @Test
    fun validIpv4() {
        assertTrue(InputFormat.isValidIpv4("192.168.0.11"))
        assertFalse(InputFormat.isValidIpv4("192.168.0"))
        assertFalse(InputFormat.isValidIpv4("192.168.0.256"))
    }
}
