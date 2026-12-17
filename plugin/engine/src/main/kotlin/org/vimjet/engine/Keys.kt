package org.vimjet.engine

/**
 * One key press. Plain characters (including control characters such as Esc = 27, CR = 13, Tab = 9,
 * Ctrl-V = 22) are their code point. Other keys are `SPECIAL + n`, optionally combined with modifier bits.
 */
@JvmInline
value class Key(val code: Int) {
    val isChar: Boolean get() = code in 0 until SPECIAL
    val isSpecial: Boolean get() = code >= SPECIAL

    /** The key as a UTF-16 char, or '￿' when it is not a BMP character. */
    val ch: Char get() = if (code in 0..0xFFFE) code.toChar() else '￿'
    val base: Int get() = code and MOD_MASK.inv()
    val mods: Int get() = code and MOD_MASK
    fun isCh(c: Char): Boolean = code == c.code

    override fun toString(): String = Keys.toNotation(this)

    companion object {
        const val SPECIAL = 0x200000
        const val SHIFT = 1 shl 24
        const val CTRL = 1 shl 25
        const val ALT = 1 shl 26
        const val MOD_MASK = SHIFT or CTRL or ALT

        val ESC = Key(27)
        val CR = Key(13)
        val NL = Key(10)
        val TAB = Key(9)
        val BS = Key(SPECIAL + 1)
        val DEL = Key(SPECIAL + 2)
        val UP = Key(SPECIAL + 3)
        val DOWN = Key(SPECIAL + 4)
        val LEFT = Key(SPECIAL + 5)
        val RIGHT = Key(SPECIAL + 6)
        val HOME = Key(SPECIAL + 7)
        val END = Key(SPECIAL + 8)
        val PAGEUP = Key(SPECIAL + 9)
        val PAGEDOWN = Key(SPECIAL + 10)
        val INSERT = Key(SPECIAL + 11)
        const val F_BASE = SPECIAL + 100 // F1 = F_BASE + 1

        fun of(c: Char) = Key(c.code)
        fun ctrl(c: Char) = Key(c.uppercaseChar().code and 0x1f)
    }
}

object Keys {
    private val named: Map<String, Key> = HashMap<String, Key>().apply {
        put("esc", Key.ESC); put("cr", Key.CR); put("return", Key.CR); put("enter", Key.CR)
        put("nl", Key.NL); put("tab", Key.TAB); put("bs", Key.BS); put("del", Key.DEL); put("delete", Key.DEL)
        put("space", Key(' '.code)); put("lt", Key('<'.code)); put("bar", Key('|'.code)); put("bslash", Key('\\'.code))
        put("nul", Key(0)); put("up", Key.UP); put("down", Key.DOWN); put("left", Key.LEFT); put("right", Key.RIGHT)
        put("home", Key.HOME); put("end", Key.END); put("pageup", Key.PAGEUP); put("pagedown", Key.PAGEDOWN)
        put("insert", Key.INSERT); put("ff", Key(12)); put("help", Key(Key.F_BASE + 1)); put("undo", Key('u'.code))
        put("khome", Key.HOME); put("kend", Key.END); put("kpageup", Key.PAGEUP); put("kpagedown", Key.PAGEDOWN)
        put("kenter", Key.CR); put("kplus", Key('+'.code)); put("kminus", Key('-'.code))
        put("kmultiply", Key('*'.code)); put("kdivide", Key('/'.code)); put("kpoint", Key('.'.code)); put("kdel", Key.DEL)
        for (i in 0..9) put("k$i", Key('0'.code + i))
        for (i in 1..36) put("f$i", Key(Key.F_BASE + i))
    }
    private val names: Map<Int, String> = mapOf(
        Key.BS.code to "BS", Key.DEL.code to "Del", Key.UP.code to "Up", Key.DOWN.code to "Down",
        Key.LEFT.code to "Left", Key.RIGHT.code to "Right", Key.HOME.code to "Home", Key.END.code to "End",
        Key.PAGEUP.code to "PageUp", Key.PAGEDOWN.code to "PageDown", Key.INSERT.code to "Insert",
    )

    /** Parses Vim key notation (`dw`, `<Esc>`, `<C-v>`, `<lt>`, `<S-Left>`) into keys. */
    fun parse(s: String): List<Key> {
        val out = ArrayList<Key>(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '<') {
                val end = s.indexOf('>', i + 1)
                if (end > i + 1) {
                    val k = parseNamed(s.substring(i + 1, end))
                    if (k != null) {
                        out.add(k); i = end + 1; continue
                    }
                }
            }
            val cp = s.codePointAt(i)
            out.add(Key(cp))
            i += Character.charCount(cp)
        }
        return out
    }

    private fun parseNamed(body: String): Key? {
        if (body.isEmpty() || body.any { it == ' ' || it == '<' }) return null
        var rest = body
        var mods = 0
        while (rest.length > 2 && rest[1] == '-') {
            when (rest[0].lowercaseChar()) {
                's' -> mods = mods or Key.SHIFT
                'c' -> mods = mods or Key.CTRL
                'm', 'a' -> mods = mods or Key.ALT
                'd', 't' -> {}
                else -> return null
            }
            rest = rest.substring(2)
        }
        val lower = rest.lowercase()
        var key: Key? = named[lower]
        if (key == null && lower.startsWith("char-")) {
            val num = lower.substring(5)
            val v = try {
                when {
                    num.startsWith("0x") -> num.substring(2).toInt(16)
                    num.startsWith("0") && num.length > 1 -> num.toInt(8)
                    else -> num.toInt()
                }
            } catch (e: NumberFormatException) { return null }
            key = Key(v)
        }
        if (key == null) {
            if (rest.codePointCount(0, rest.length) != 1) return null
            if (mods == 0) return null
            key = Key(rest.codePointAt(0))
        }
        if (mods == 0) return key
        var code = key.code
        if (key.isChar) {
            if (mods and Key.CTRL != 0) {
                val u = if (code in 'a'.code..'z'.code) code - 32 else code
                if (u in 0x40..0x5f) { code = u and 0x1f; mods = mods and Key.CTRL.inv() and Key.SHIFT.inv() }
                else if (u == '?'.code) { code = 127; mods = mods and Key.CTRL.inv() }
                else if (u == '6'.code) { code = 0x1e; mods = mods and Key.CTRL.inv() }
                else if (u == '2'.code || u == ' '.code) { code = 0; mods = mods and Key.CTRL.inv() }
                else if (u == '-'.code) { code = 0x1f; mods = mods and Key.CTRL.inv() }
            }
            if (mods and Key.SHIFT != 0 && code < 0x110000) {
                if (Character.isLetter(code)) code = Character.toUpperCase(code)
                mods = mods and Key.SHIFT.inv()
            }
            if (mods and Key.ALT != 0 && code < 0x80) { code = code or 0x80; mods = mods and Key.ALT.inv() }
        }
        return Key(code or mods)
    }

    fun toNotation(k: Key): String {
        val base = k.base
        val sb = StringBuilder()
        val mods = k.mods
        val name: String = when {
            base == 27 -> "Esc"
            base == 13 -> "CR"
            base == 9 -> "Tab"
            base == 10 -> "NL"
            base == 0 -> "Nul"
            base == '<'.code -> "lt"
            base == ' '.code && mods != 0 -> "Space"
            base < 32 -> return "<C-" + (base + 0x40).toChar() + ">"
            base < Key.SPECIAL -> if (mods == 0) return String(Character.toChars(base)) else String(Character.toChars(base))
            base > Key.F_BASE -> "F" + (base - Key.F_BASE)
            else -> names[base] ?: "Unknown"
        }
        sb.append('<')
        if (mods and Key.CTRL != 0) sb.append("C-")
        if (mods and Key.SHIFT != 0) sb.append("S-")
        if (mods and Key.ALT != 0) sb.append("M-")
        sb.append(name).append('>')
        return sb.toString()
    }

    /** Marker that introduces a special key inside register text (Vim uses the byte 0x80 there). */
    const val SPECIAL_MARK = '�'
    private val termCodes: Map<Int, String> = mapOf(
        Key.BS.code to "kb", Key.DEL.code to "kD", Key.UP.code to "ku", Key.DOWN.code to "kd",
        Key.LEFT.code to "kl", Key.RIGHT.code to "kr", Key.HOME.code to "kh", Key.END.code to "@7",
        Key.PAGEUP.code to "kP", Key.PAGEDOWN.code to "kN", Key.INSERT.code to "kI",
    )
    private val fromTermCode: Map<String, Int> = termCodes.entries.associate { it.value to it.key }

    /** Keys as they are stored in a register (recording, the `.` register). */
    fun toRegisterText(keys: List<Key>): String {
        val sb = StringBuilder(keys.size)
        for (k in keys) appendRegisterText(sb, k)
        return sb.toString()
    }

    fun appendRegisterText(sb: StringBuilder, k: Key) {
        if (k.isChar) sb.appendCodePoint(k.code)
        else {
            val code = termCodes[k.base]
            if (code != null) sb.append(SPECIAL_MARK).append(code)
        }
    }

    /** Inverse of [toRegisterText]: register text executed as keys (`@a`, `:normal`). */
    fun fromRegisterText(s: String): List<Key> {
        val out = ArrayList<Key>(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == SPECIAL_MARK && i + 2 < s.length) {
                val code = fromTermCode[s.substring(i + 1, i + 3)]
                if (code != null) { out.add(Key(code)); i += 3; continue }
            }
            val cp = s.codePointAt(i)
            out.add(Key(cp))
            i += Character.charCount(cp)
        }
        return out
    }
}
