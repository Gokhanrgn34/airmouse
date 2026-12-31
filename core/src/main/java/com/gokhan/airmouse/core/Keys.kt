package com.gokhan.airmouse.core

/** HID tuş kodları. Karşı cihazın klavye düzeni Türkçe Q veya US olabilir. */
object Keys {
    const val CTRL = 0x01
    const val SHIFT = 0x02
    const val ALT = 0x04
    const val WIN = 0x08
    const val ALTGR = 0x40

    const val ENTER = 0x28
    const val ESC = 0x29
    const val BACKSPACE = 0x2A
    const val TAB = 0x2B
    const val SPACE = 0x2C
    const val F4 = 0x3D
    const val F5 = 0x3E
    const val F11 = 0x44
    const val HOME = 0x4A
    const val PAGE_UP = 0x4B
    const val DELETE = 0x4C
    const val END = 0x4D
    const val PAGE_DOWN = 0x4E
    const val RIGHT = 0x4F
    const val LEFT = 0x50
    const val DOWN = 0x51
    const val UP = 0x52

    fun letter(c: Char) = 0x04 + (c - 'a')
    private fun digit(c: Char) = if (c == '0') 0x27 else 0x1E + (c - '1')

    /** (değiştirici, tuş) döner; karakter yazılamıyorsa null. */
    fun of(c: Char, turkish: Boolean): Pair<Int, Int>? {
        if (c == '\n') return 0 to ENTER
        if (c == ' ') return 0 to SPACE
        if (c == '\t') return 0 to TAB
        if (c in '0'..'9') return 0 to digit(c)
        return if (turkish) tr(c) else us(c)
    }

    private fun tr(c: Char): Pair<Int, Int>? {
        when (c) {
            'i' -> return 0 to 0x34
            'İ' -> return SHIFT to 0x34
            'ı' -> return 0 to 0x0C
            'I' -> return SHIFT to 0x0C
        }
        if (c in 'a'..'z') return 0 to letter(c)
        if (c in 'A'..'Z') return SHIFT to letter(c + 32)
        val plain = mapOf('ğ' to 0x2F, 'ü' to 0x30, 'ş' to 0x33, 'ö' to 0x36, 'ç' to 0x37,
            ',' to 0x31, '.' to 0x38, '*' to 0x2D, '-' to 0x2E, '"' to 0x35, '<' to 0x64)
        plain[c]?.let { return 0 to it }
        val shifted = mapOf('Ğ' to 0x2F, 'Ü' to 0x30, 'Ş' to 0x33, 'Ö' to 0x36, 'Ç' to 0x37,
            ';' to 0x31, ':' to 0x38, '?' to 0x2D, '_' to 0x2E, '>' to 0x64,
            '!' to 0x1E, '\'' to 0x1F, '^' to 0x20, '+' to 0x21, '%' to 0x22, '&' to 0x23,
            '/' to 0x24, '(' to 0x25, ')' to 0x26, '=' to 0x27)
        shifted[c]?.let { return SHIFT to it }
        val altgr = mapOf('@' to 0x14, '#' to 0x20, '$' to 0x21, '{' to 0x24, '[' to 0x25,
            ']' to 0x26, '}' to 0x27, '\\' to 0x2D, '|' to 0x64)
        return altgr[c]?.let { ALTGR to it }
    }

    private fun us(c: Char): Pair<Int, Int>? {
        if (c in 'a'..'z') return 0 to letter(c)
        if (c in 'A'..'Z') return SHIFT to letter(c + 32)
        val keys = intArrayOf(0x2D, 0x2E, 0x2F, 0x30, 0x31, 0x33, 0x34, 0x35, 0x36, 0x37, 0x38)
        "-=[]\\;'`,./".indexOf(c).let { if (it >= 0) return 0 to keys[it] }
        "_+{}|:\"~<>?".indexOf(c).let { if (it >= 0) return SHIFT to keys[it] }
        ")!@#$%^&*(".indexOf(c).let { if (it >= 0) return SHIFT to digit('0' + it) }
        return null
    }

    fun type(text: CharSequence, turkish: Boolean) {
        for (c in text) of(c, turkish)?.let { Hid.key(it.second, it.first) }
    }
}
