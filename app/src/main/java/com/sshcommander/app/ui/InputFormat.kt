package com.sshcommander.app.ui

/**
 * Input helpers: MAC and IP are formatted on the fly, separators are inserted automatically,
 * and input "jumps" to the next section. Pure functions, covered by tests.
 */
object InputFormat {
    private val HEX = Regex("[^0-9A-Fa-f]")

    /** MAC: hex only, colons inserted automatically, upper case; a paste in any format becomes AA:BB:… */
    fun mac(prev: String, input: String): String {
        val hex = input.replace(HEX, "").take(12).uppercase()
        var s = hex.chunked(2).joinToString(":")
        val deleting = input.length < prev.length
        if (!deleting && hex.length % 2 == 0 && hex.length in 2..10) s += ":"
        return s
    }

    /**
     * IP: digits by section, the dot is inserted when a section is full (3 digits or the next one would be >255);
     * a comma = a dot (Android numeric keyboards often have no dot).
     * If letters are typed, it is a host name and is left alone.
     */
    fun ip(prev: String, input: String): String {
        if (input.any { it.isLetter() }) return input.trim()
        val deleting = input.length < prev.length
        val segs = mutableListOf(StringBuilder())
        for (ch in input) {
            val c = if (ch == ',') '.' else ch
            val cur = segs.last()
            when {
                c == '.' -> if (cur.isNotEmpty() && segs.size < 4) segs.add(StringBuilder())
                c.isDigit() -> when {
                    cur.isNotEmpty() && !complete(cur) && "$cur$c".toInt() <= 255 -> cur.append(c)
                    cur.isEmpty() -> cur.append(c)
                    segs.size < 4 -> segs.add(StringBuilder().append(c))
                }
            }
        }
        var s = segs.joinToString(".")
        val last = segs.last()
        if (!deleting && segs.size < 4 && last.isNotEmpty() && complete(last)) s += "."
        return s
    }

    /** The section cannot continue: 3 digits, "0", or the next digit would give >255. */
    private fun complete(seg: CharSequence): Boolean =
        seg.length >= 3 || seg.toString() == "0" || seg.toString().toInt() * 10 > 255

    fun isValidIpv4(s: String): Boolean {
        val parts = s.split('.')
        return parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all(Char::isDigit) && p.toInt() <= 255 }
    }
}
