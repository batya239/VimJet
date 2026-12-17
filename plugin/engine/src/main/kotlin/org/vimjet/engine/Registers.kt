package org.vimjet.engine

enum class RegType { CHAR, LINE, BLOCK }

/** Register contents: the lines, how they were yanked and, for blocks, the block width. */
class Register(val lines: List<String>, val type: RegType, val width: Int = 0) {
    val isEmpty: Boolean get() = lines.isEmpty() || (lines.size == 1 && lines[0].isEmpty() && type != RegType.LINE)

    /** Contents as one string: lines joined with '\n', linewise registers end in '\n'. */
    fun asText(): String {
        val s = lines.joinToString("\n")
        return if (type == RegType.LINE) s + "\n" else s
    }

    companion object {
        fun fromText(text: String): Register =
            if (text.endsWith("\n")) Register(text.substring(0, text.length - 1).split('\n'), RegType.LINE)
            else Register(text.split('\n'), RegType.CHAR)
    }
}

class Registers(private val host: () -> Host, private val options: Options) {
    private val regs = HashMap<Char, Register>()

    /** Name of the register the unnamed register points to. */
    var unnamedTarget: Char = '0'
        private set
    private var unnamedSet = false

    var lastSearch: String? = null
    var lastInsert: String? = null
    var lastCommand: String? = null

    companion object {
        fun isValidName(c: Char, writing: Boolean): Boolean =
            c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '"' || c == '-' || c == '_' || c == '*' || c == '+' ||
                (!writing && (c == '.' || c == ':' || c == '/' || c == '%' || c == '#' || c == '=')) || (writing && c == '/')
    }

    private fun clipboardDefault(): Char? = when {
        options.clipboard.contains("unnamedplus") -> '+'
        options.clipboard.contains("unnamed") -> '*'
        else -> null
    }

    fun get(name: Char?): Register? {
        val n = name ?: clipboardDefault() ?: '"'
        return when (n) {
            '"' -> if (unnamedSet) regs[unnamedTarget] else null
            '*', '+' -> host().clipboardGet()?.let { Register.fromText(it) }
            '.' -> lastInsert?.let { Register(it.split('\n'), RegType.CHAR) }
            ':' -> lastCommand?.let { Register(listOf(it), RegType.CHAR) }
            '/' -> lastSearch?.let { Register(listOf(it), RegType.CHAR) }
            '_', '%', '#', '=' -> null
            in 'A'..'Z' -> regs[n.lowercaseChar()]
            else -> regs[n]
        }
    }

    /** Stores into a register by name, appending for uppercase names. */
    fun put(name: Char, value: Register, pointUnnamed: Boolean = true) {
        when (name) {
            '_' -> return
            '*', '+' -> { host().clipboardSet(value.asText()); return }
            '/' -> { lastSearch = value.lines.joinToString("\n"); return }
            '"' -> { regs['0'] = value; unnamedTarget = '0'; unnamedSet = true; return }
        }
        val key = name.lowercaseChar()
        if (name in 'A'..'Z') {
            val old = regs[key]
            if (old != null) {
                val merged: Register = if (old.type == RegType.LINE || value.type == RegType.LINE) {
                    Register(old.lines + value.lines, RegType.LINE)
                } else {
                    val l = ArrayList(old.lines)
                    l[l.size - 1] = l[l.size - 1] + value.lines[0]
                    for (i in 1 until value.lines.size) l.add(value.lines[i])
                    Register(l, if (old.type == RegType.BLOCK && value.type == RegType.BLOCK) RegType.BLOCK else RegType.CHAR, maxOf(old.width, value.width))
                }
                regs[key] = merged
            } else regs[key] = value
        } else regs[key] = value
        if (pointUnnamed) { unnamedTarget = key; unnamedSet = true }
    }

    /** A yank: into [name] if given, else register 0 (and the clipboard when 'clipboard' says so). */
    fun yank(name: Char?, value: Register) {
        if (name == '_') return
        if (name == null || name == '"') {
            regs['0'] = value; unnamedTarget = '0'; unnamedSet = true
            clipboardDefault()?.let { host().clipboardSet(value.asText()) }
        } else put(name, value)
    }

    /** A delete or change: the named register, the numbered registers and/or the small delete register. */
    fun delete(name: Char?, value: Register, multiLine: Boolean, forceReg1: Boolean) {
        if (name == '_') return
        if (name != null && name != '"') put(name, value)
        if (multiLine || forceReg1) {
            for (i in 9 downTo 2) {
                val prev = regs[('0' + i - 1)]
                if (prev != null) regs['0' + i] = prev else regs.remove('0' + i)
            }
            regs['1'] = value
            // when appending to a named register the unnamed register keeps pointing to it
            if (!(name != null && name in 'A'..'Z')) unnamedTarget = '1'
            unnamedSet = true
        }
        if ((name == null || name == '"') && !multiLine) {
            regs['-'] = value
            unnamedTarget = '-'; unnamedSet = true
        }
        if (name == null) clipboardDefault()?.let { host().clipboardSet(value.asText()) }
    }

    /**
     * The `.` register as Vim's getreg('.') returns it: the raw redo buffer, in which a byte 0x80 (K_SPECIAL) inside a
     * multi-byte character is escaped as 0x80 0xFE 0x58. The result is not valid UTF-8 there; invalid bytes show up
     * as U+FFFD, one per byte.
     */
    private fun vimRedoText(s: String): String {
        var needs = false
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            if (cp >= 0x80 && cp != Keys.SPECIAL_MARK.code && String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).any { it == 0x80.toByte() }) { needs = true; break }
            i += Character.charCount(cp)
        }
        if (!needs) return s
        val out = java.io.ByteArrayOutputStream()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            out.write(b.toInt())
            if (b == 0x80.toByte()) { out.write(0xfe); out.write(0x58) }
        }
        val bytes = out.toByteArray()
        val sb = StringBuilder()
        var p = 0
        while (p < bytes.size) {
            val b = bytes[p].toInt() and 0xff
            val len = if (b < 0x80) 1 else if (b in 0xc2..0xdf) 2 else if (b in 0xe0..0xef) 3 else if (b in 0xf0..0xf4) 4 else 0
            var ok = len > 0 && p + len <= bytes.size
            if (ok) for (q in 1 until len) if ((bytes[p + q].toInt() and 0xc0) != 0x80) ok = false
            if (ok) { sb.append(String(bytes, p, len, Charsets.UTF_8)); p += len } else { sb.append('\ufffd'); p++ }
        }
        return sb.toString()
    }

    fun snapshot(): Map<String, RegisterSnapshot> {
        val out = LinkedHashMap<String, RegisterSnapshot>()
        fun add(n: Char, r: Register?) {
            if (r == null || r.lines.isEmpty() || (r.lines.size == 1 && r.lines[0].isEmpty())) return
            out[n.toString()] = RegisterSnapshot(r.lines, when (r.type) {
                RegType.CHAR -> "v"; RegType.LINE -> "V"; RegType.BLOCK -> "b" + r.width
            })
        }
        add('"', get('"'))
        for (c in '0'..'9') add(c, regs[c])
        for (c in 'a'..'z') add(c, regs[c])
        add('-', regs['-']); add('/', get('/'))
        // the inserted text is reported as one string; a line break typed in it is a NL character
        lastInsert?.let { if (it.isNotEmpty()) out["."] = RegisterSnapshot(listOf(vimRedoText(it)), "v") }
        add(':', get(':'))
        return out
    }
}
