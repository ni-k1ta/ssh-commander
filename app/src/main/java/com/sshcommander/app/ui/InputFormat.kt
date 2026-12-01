package com.sshcommander.app.ui

/**
 * Помощники ввода: MAC и IP форматируются на лету, разделители ставятся сами,
 * и ввод «перескакивает» в следующую секцию. Чистые функции — покрыты тестами.
 */
object InputFormat {
    private val HEX = Regex("[^0-9A-Fa-f]")

    /** MAC: только hex, двоеточия сами, верхний регистр; вставка в любом формате приводится к AA:BB:… */
    fun mac(prev: String, input: String): String {
        val hex = input.replace(HEX, "").take(12).uppercase()
        var s = hex.chunked(2).joinToString(":")
        val deleting = input.length < prev.length
        if (!deleting && hex.length % 2 == 0 && hex.length in 2..10) s += ":"
        return s
    }

    /**
     * IP: цифры по секциям, точка ставится сама, когда секция заполнена (3 цифры или дальше уже >255);
     * запятая = точка (на цифровых клавиатурах Android точки часто нет).
     * Если введены буквы — это имя хоста, его не трогаем.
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

    /** Секцию дальше не продолжить: 3 цифры, «0» или следующая цифра даст >255. */
    private fun complete(seg: CharSequence): Boolean =
        seg.length >= 3 || seg.toString() == "0" || seg.toString().toInt() * 10 > 255

    fun isValidIpv4(s: String): Boolean {
        val parts = s.split('.')
        return parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all(Char::isDigit) && p.toInt() <= 255 }
    }
}
