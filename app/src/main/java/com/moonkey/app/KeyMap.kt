package com.moonkey.app

/** One key press: modifier bits + HID usage code. */
data class Stroke(val mods: Int, val key: Int)

object KeyMap {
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
    const val DELETE = 0x4C
    const val RIGHT = 0x4F
    const val LEFT = 0x50
    const val DOWN = 0x51
    const val UP = 0x52
    const val F4 = 0x3D

    private fun s(key: Int, mods: Int = 0) = listOf(Stroke(mods, key))
    private fun dead(key: Int, mods: Int = 0) = listOf(Stroke(mods, key), Stroke(0, SPACE))

    /** Returns the key strokes that produce [c] on a PC using the given layout, or null if unknown. */
    fun strokes(c: Char, german: Boolean): List<Stroke>? {
        val ch = when (c) {
            '\u2018', '\u2019' -> '\''
            '\u201C', '\u201D', '\u201E' -> '"'
            '\u00A0' -> ' '
            else -> c
        }
        when (ch) {
            '\n' -> return s(ENTER)
            '\t' -> return s(TAB)
            ' ' -> return s(SPACE)
        }
        if (ch in 'a'..'z' || ch in 'A'..'Z') {
            val lower = ch.lowercaseChar()
            var key = 0x04 + (lower - 'a')
            if (german && lower == 'y') key = 0x1D
            else if (german && lower == 'z') key = 0x1C
            return s(key, if (ch.isUpperCase()) SHIFT else 0)
        }
        if (ch in '1'..'9') return s(0x1E + (ch - '1'))
        if (ch == '0') return s(0x27)
        return if (german) german(ch) else us(ch)
    }

    private fun us(c: Char): List<Stroke>? = when (c) {
        '-' -> s(0x2D); '_' -> s(0x2D, SHIFT)
        '=' -> s(0x2E); '+' -> s(0x2E, SHIFT)
        '[' -> s(0x2F); '{' -> s(0x2F, SHIFT)
        ']' -> s(0x30); '}' -> s(0x30, SHIFT)
        '\\' -> s(0x31); '|' -> s(0x31, SHIFT)
        ';' -> s(0x33); ':' -> s(0x33, SHIFT)
        '\'' -> s(0x34); '"' -> s(0x34, SHIFT)
        '`' -> s(0x35); '~' -> s(0x35, SHIFT)
        ',' -> s(0x36); '<' -> s(0x36, SHIFT)
        '.' -> s(0x37); '>' -> s(0x37, SHIFT)
        '/' -> s(0x38); '?' -> s(0x38, SHIFT)
        '!' -> s(0x1E, SHIFT); '@' -> s(0x1F, SHIFT); '#' -> s(0x20, SHIFT)
        '$' -> s(0x21, SHIFT); '%' -> s(0x22, SHIFT); '^' -> s(0x23, SHIFT)
        '&' -> s(0x24, SHIFT); '*' -> s(0x25, SHIFT); '(' -> s(0x26, SHIFT)
        ')' -> s(0x27, SHIFT)
        else -> null
    }

    private fun german(c: Char): List<Stroke>? = when (c) {
        'ü' -> s(0x2F); 'Ü' -> s(0x2F, SHIFT)
        'ö' -> s(0x33); 'Ö' -> s(0x33, SHIFT)
        'ä' -> s(0x34); 'Ä' -> s(0x34, SHIFT)
        'ß' -> s(0x2D); '?' -> s(0x2D, SHIFT); '\\' -> s(0x2D, ALTGR)
        '!' -> s(0x1E, SHIFT); '"' -> s(0x1F, SHIFT); '§' -> s(0x20, SHIFT)
        '$' -> s(0x21, SHIFT); '%' -> s(0x22, SHIFT); '&' -> s(0x23, SHIFT)
        '/' -> s(0x24, SHIFT); '(' -> s(0x25, SHIFT); ')' -> s(0x26, SHIFT)
        '=' -> s(0x27, SHIFT)
        '²' -> s(0x1F, ALTGR); '³' -> s(0x20, ALTGR)
        '{' -> s(0x24, ALTGR); '[' -> s(0x25, ALTGR); ']' -> s(0x26, ALTGR); '}' -> s(0x27, ALTGR)
        '+' -> s(0x30); '*' -> s(0x30, SHIFT); '~' -> s(0x30, ALTGR)
        '#' -> s(0x32); '\'' -> s(0x32, SHIFT)
        ',' -> s(0x36); ';' -> s(0x36, SHIFT)
        '.' -> s(0x37); ':' -> s(0x37, SHIFT)
        '-' -> s(0x38); '_' -> s(0x38, SHIFT)
        '<' -> s(0x64); '>' -> s(0x64, SHIFT); '|' -> s(0x64, ALTGR)
        '@' -> s(0x14, ALTGR); '€' -> s(0x08, ALTGR); 'µ' -> s(0x10, ALTGR)
        '^' -> dead(0x35); '°' -> s(0x35, SHIFT)
        '´' -> dead(0x2E); '`' -> dead(0x2E, SHIFT)
        else -> null
    }
}
