package org.vimjet.engine

// =====================================================================================================================
// Command-line mode
// =====================================================================================================================

internal fun Engine.startCmdline(type: Char, initial: String, callback: (String?) -> Unit) {
    cmdPrevMode = if (mode == Mode.CMDLINE) Mode.NORMAL else mode
    mode = Mode.CMDLINE
    cmdType = type
    cmdText.setLength(0)
    cmdText.append(initial)
    cmdPos = cmdText.length
    cmdCallback = callback
    cmdHistIdx = -1
    cmdPendingKey = null
    cmdOverstrike = false
    incSearchStart = null; incMatchStart = null; incOrigCursor = null
    if ((type == '/' || type == '?') && options.incsearch) { incSearchStart = Pos(line, col); incOrigCursor = incSearchStart }
}

/** 'incsearch': the pattern typed so far, or null when there is none that compiles. */
private fun Engine.incPattern(): VimRegex? {
    val (pat, _) = splitPattern(cmdText.toString(), cmdType)
    if (pat.isEmpty()) return null
    return try { compileSearch(if (cmdType == '?') pat.replace("\\?", "?") else pat, true) } catch (e: VimError) { null }
}

/** 'incsearch': finds the match for the text typed so far. */
private fun Engine.incUpdate() {
    val start = incSearchStart ?: return
    val re = incPattern()
    val text = cmdText.toString()
    val (_, end) = splitPattern(text, cmdType)
    val off = parseSearchOffset(if (end >= 0) text.substring(end + 1).substringBefore(';') else "")
    val sl = line; val sc = col
    line = start.line.coerceIn(0, lastLine); col = start.col
    val from = searchStartPos(off)
    line = sl; col = sc
    // like Vim, the preview search is given up after half a second
    val r = if (re == null) null else try { withTimeLimit(500) { searchit(re, from, cmdType == '/', 1, off.end, false) } } catch (e: VimError) { null }
    incMatchStart = r?.start
    incMatchEnd = r?.end
}

/** 'incsearch': CTRL-G / CTRL-T go to the next / previous match; the search then starts from there. */
private fun Engine.incAdvance(next: Boolean) {
    val re = incPattern() ?: return
    val ms = incMatchStart ?: return
    val me = incMatchEnd ?: ms
    val sl = line; val sc = col
    fun moved(p: Pos, f: () -> Unit): Pos { line = p.line.coerceIn(0, lastLine); col = p.col; f(); val r = Pos(line, col); line = sl; col = sc; return r }
    var from = ms
    if (next) { from = me; if (ms < me) from = moved(me) { declCursor() } }
    val r = (try { withTimeLimit(500) { searchit(re, from, next, 1, false, false) } } catch (e: VimError) { null }) ?: return
    val t = r.start
    // the search starts where the offset puts the cursor for the current match
    val text = cmdText.toString()
    val (_, end) = splitPattern(text, cmdType)
    val off = parseSearchOffset(if (end >= 0) text.substring(end + 1).substringBefore(';') else "")
    var start = ms
    if (!off.line && (off.end || off.num != 0)) {
        if (off.end) start = moved(me) { declCursor() }
        start = moved(start) {
            var k = off.num
            while (k > 0) { if (inclCursor() == -1) break; k-- }
            while (k < 0) { if (declCursor() == -1) break; k++ }
        }
    }
    if (!next && cmdType != '?') start = moved(t) { declCursor() }
    else if (next && cmdType == '?') start = moved(t) { inclCursor() }
    if (t < start && next) start = moved(t) { if (cmdType == '?') inclCursor() else declCursor() } // wrapped around
    incSearchStart = start
    incMatchStart = t
    incMatchEnd = r.end
}

private fun Engine.finishCmdline(text: String?) {
    val cb = cmdCallback
    cmdCallback = null
    // a search from Visual mode extends the selection; an Ex command ends Visual mode
    mode = if (cmdPrevMode.isVisual && cmdType == ':') Mode.NORMAL else cmdPrevMode
    cmdPendingKey = null
    if (text != null && text.isNotEmpty()) {
        val hist = if (cmdType == ':') shared.cmdHistory else shared.searchHistory
        hist.remove(text)
        hist.add(text)
        if (hist.size > 200) hist.removeAt(0)
    }
    // 'incsearch' with CTRL-G / CTRL-T: the search starts where they went; the jump is from the original position
    val inc = incSearchStart
    val orig = incOrigCursor
    incSearchStart = null; incMatchStart = null; incOrigCursor = null
    if (text != null && inc != null && orig != null && inc != orig && (cmdType == '/' || cmdType == '?')) {
        setPcMark()
        line = inc.line.coerceIn(0, lastLine); col = minOf(inc.col, buffer.lineLength(line))
        searchNoMark = true
    }
    try { cb?.invoke(text) } finally { searchNoMark = false }
}

internal fun Engine.cmdlineKey(k: Key) {
    if (incSearchStart != null && cmdPendingKey == null && (k.code == 7 || k.code == 20)) { incAdvance(k.code == 7); return }
    cmdlineKeyInner(k)
    if (mode == Mode.CMDLINE && incSearchStart != null) incUpdate()
}

private fun Engine.cmdlineKeyInner(k: Key) {
    val pend = cmdPendingKey
    if (pend != null) {
        cmdPendingKey = null
        if (pend.code == 18) {
            if (k.code == 18 || k.code == 15 || k.code == 16) { cmdPendingKey = pend; return }
            val text: String? = when {
                k.code == 23 -> wordUnderCursor()
                k.code == 1 || k.code == 6 -> { // CTRL-A: the WORD, CTRL-F: the file name under the cursor
                    val t = curText()
                    val isName = { ch: Char -> if (k.code == 1) !TextUtil.isBlank(ch) else (ch.isLetterOrDigit() || ch in "/.-_+,#$%~=" || ch.code > 255) }
                    var s = minOf(col, t.length)
                    while (s < t.length && !isName(t[s])) s++
                    var e = s
                    while (e < t.length && isName(t[e])) e++
                    while (s > 0 && isName(t[s - 1])) s--
                    if (e > s) t.substring(s, e) else null
                }
                k.code == 12 -> curText() // CTRL-L: the line under the cursor
                k.isChar -> registers.get(k.ch)?.asText()?.trimEnd('\n')?.replace('\n', '\r')
                else -> null
            }
            if (text != null) { cmdText.insert(cmdPos, text); cmdPos += text.length }
        } else if (k.isChar) {
            cmdText.insert(cmdPos, String(Character.toChars(k.code))); cmdPos += Character.charCount(k.code)
        }
        return
    }
    if (!k.isChar) {
        when (k.base) {
            Key.BS.code -> cmdBackspace()
            Key.DEL.code -> if (cmdPos < cmdText.length) cmdText.deleteCharAt(cmdPos) else cmdBackspace()
            Key.LEFT.code -> if (cmdPos > 0) cmdPos--
            Key.RIGHT.code -> if (cmdPos < cmdText.length) cmdPos++
            Key.HOME.code -> cmdPos = 0
            Key.END.code -> cmdPos = cmdText.length
            Key.INSERT.code -> cmdOverstrike = !cmdOverstrike
            Key.UP.code, Key.PAGEUP.code -> cmdHistory(true)
            Key.DOWN.code, Key.PAGEDOWN.code -> cmdHistory(false)
        }
        return
    }
    when (k.code) {
        13, 10 -> finishCmdline(cmdText.toString())
        27, 3 -> finishCmdline(null)
        8 -> cmdBackspace()
        23 -> {
            var p = cmdPos
            while (p > 0 && cmdText[p - 1] == ' ') p--
            if (p > 0) {
                val kw = charClass(cmdText[p - 1].code, false)
                while (p > 0 && cmdText[p - 1] != ' ' && charClass(cmdText[p - 1].code, false) == kw) p--
            }
            cmdText.delete(p, cmdPos); cmdPos = p
        }
        21 -> { cmdText.delete(0, cmdPos); cmdPos = 0 }
        2 -> cmdPos = 0
        5 -> cmdPos = cmdText.length
        18, 22, 17 -> cmdPendingKey = k
        16 -> cmdHistory(true)
        14 -> cmdHistory(false)
        // CTRL-A inserts all completion matches; there is nothing to complete from here: no match
        1 -> throw Beep
        // 'wildchar': without completion sources the Tab is inserted as text
        9 -> { cmdText.insert(cmdPos, '\t'); cmdPos++ }
        else -> if (k.code >= 32 && k.code != 127) {
            val s = String(Character.toChars(k.code))
            // <Insert> toggles overstrike: the typed character replaces the one under the cursor
            if (cmdOverstrike && cmdPos < cmdText.length) cmdText.delete(cmdPos, cmdPos + Character.charCount(cmdText.codePointAt(cmdPos)))
            cmdText.insert(cmdPos, s); cmdPos += s.length
        }
    }
}

private fun Engine.cmdBackspace() {
    if (cmdText.isEmpty()) { finishCmdline(null); return }
    if (cmdPos > 0) { cmdText.deleteCharAt(cmdPos - 1); cmdPos-- }
}

private fun Engine.cmdHistory(older: Boolean) {
    val hist = if (cmdType == ':') shared.cmdHistory else shared.searchHistory
    if (hist.isEmpty()) return
    if (cmdHistIdx < 0) { cmdHistPrefix = cmdText.toString(); cmdHistIdx = hist.size }
    var i = cmdHistIdx
    while (true) {
        i += if (older) -1 else 1
        if (i < 0) return
        if (i >= hist.size) { cmdHistIdx = hist.size; cmdText.setLength(0); cmdText.append(cmdHistPrefix); cmdPos = cmdText.length; return }
        if (hist[i].startsWith(cmdHistPrefix)) break
    }
    cmdHistIdx = i
    cmdText.setLength(0); cmdText.append(hist[i]); cmdPos = cmdText.length
}

// =====================================================================================================================
// Ex commands
// =====================================================================================================================

private class ExRange(var l1: Int, var l2: Int, var count: Int)

private val EX_NAMES: List<Pair<String, Int>> = listOf(
    "substitute" to 1, "global" to 1, "vglobal" to 1, "delete" to 1, "yank" to 1, "put" to 2, "move" to 1, "copy" to 2, "t" to 1,
    "join" to 1, "normal" to 4, "sort" to 3, "set" to 2, "setlocal" to 4, "setglobal" to 4, "nohlsearch" to 3, "retab" to 3,
    "left" to 2, "right" to 2, "center" to 2, "write" to 1, "quit" to 1, "wq" to 2, "xit" to 1, "exit" to 3, "wall" to 2,
    "qall" to 2, "xall" to 2, "wqall" to 3, "quitall" to 5, "update" to 2, "close" to 3, "k" to 1, "mark" to 2, "undo" to 1,
    "redo" to 3, "print" to 1, "number" to 2, "list" to 1, "delmarks" to 4, "startinsert" to 4, "stopinsert" to 5,
    "silent" to 3, "keepjumps" to 5, "keeppatterns" to 5, "keepmarks" to 3, "lockmarks" to 3, "noautocmd" to 3, "let" to 3,
    "startreplace" to 6, "startgreplace" to 6, "uniq" to 3, "registers" to 3, "display" to 2, "marks" to 5, "jumps" to 2, "changes" to 7, "messages" to 3, "echo" to 2, "version" to 2,
    "file" to 1, "history" to 3, "digraphs" to 3, "syntax" to 2, "filetype" to 5, "highlight" to 2, "redraw" to 4, "nohl" to 3,
    "undojoin" to 5, "Print" to 1, "smagic" to 2, "snomagic" to 3, "execute" to 3, "bdelete" to 2, "only" to 2, "cquit" to 2,
)

private val COMMENT_OK = setOf("delete", "yank", "move", "copy", "t", "join", ">", "<", "retab", "left", "right", "center",
    "undo", "redo", "print", "number", "list", "nohlsearch", "nohl", "uniq", "startinsert", "stopinsert")

private fun resolveExName(name: String): String? {
    for ((full, min) in EX_NAMES) if (name.length >= min && full.startsWith(name)) return full
    return null
}

/** Executes a whole command line (possibly several commands separated by `|`) as one undo step. */
internal fun Engine.exCommandLine(text: String, record: Boolean = true) {
    if (record && text.isNotEmpty()) registers.lastCommand = text
    undoGroup {
        var rest: String? = text
        while (rest != null) {
            rest = exOne(rest)
        }
    }
}

internal fun Engine.exCommand(text: String) { undoGroup { exOne(text) } }

private fun findBar(s: String, from: Int): Int {
    var i = from
    while (i < s.length) {
        val c = s[i]
        if (c == '\\' && i + 1 < s.length) { i += 2; continue }
        if (c == '\u0016' && i + 1 < s.length) { i += 2; continue }
        if (c == '|') return i
        i++
    }
    return -1
}

private fun Engine.parseAddress(s: String, start: Int, cur: Int, out: IntArray): Int {
    // out[0] = line (0-based, may be -1 for "line 0"), returns next index or -1 when there is no address
    var i = start
    var l: Int
    var have = true
    if (i >= s.length) return -1
    when (val c = s[i]) {
        '.' -> { l = cur; i++ }
        '$' -> { l = lastLine; i++ }
        '\'' -> {
            if (i + 1 >= s.length) throw VimError("E20: Mark not set")
            val p = getMark(s[i + 1]) ?: throw VimError("E20: Mark not set")
            l = p.line; i += 2
        }
        '/', '?' -> {
            val (pat, end) = splitPattern(s, c, i + 1)
            i = if (end < 0) s.length else end + 1
            var p = if (c == '?') pat.replace("\\?", "?") else pat
            if (p.isEmpty()) p = shared.lastSearchPattern ?: throw VimError("E35: No previous regular expression")
            else setSearchPattern(p, c == '/', "")
            val re = compileSearch(p, true)
            val m = if (c == '/') findMatch(re, Pos(cur, MAXCOL - 1), true, false, options.wrapscan)
            else findMatch(re, Pos(cur, 0), false, false, options.wrapscan)
            l = (m ?: throw VimError("E486: Pattern not found: $p")).startLine
        }
        '\\' -> {
            if (i + 1 >= s.length) throw VimError("E10: \\ should be followed by /, ? or &")
            val k = s[i + 1]
            val p = (if (k == '&') shared.lastSubstPattern else shared.lastSearchPattern) ?: throw VimError("E35: No previous regular expression")
            val re = compileSearch(p, true)
            val m = if (k == '?') findMatch(re, Pos(cur, 0), false, false, options.wrapscan) else findMatch(re, Pos(cur, MAXCOL - 1), true, false, options.wrapscan)
            l = (m ?: throw VimError("E486: Pattern not found: $p")).startLine
            i += 2
        }
        in '0'..'9' -> {
            var v = 0L
            while (i < s.length && s[i].isDigit()) { v = minOf(Int.MAX_VALUE.toLong(), v * 10 + (s[i] - '0')); i++ }
            l = (v - 1).toInt()
        }
        else -> { l = cur; have = false }
    }
    // offsets
    var any = false
    while (true) {
        while (i < s.length && s[i] == ' ') i++
        if (i < s.length && (s[i] == '+' || s[i] == '-' || (s[i].isDigit() && (have || any)))) {
            val sign = if (s[i] == '-') -1 else 1
            if (!s[i].isDigit()) i++
            var v = 0L
            var digits = false
            while (i < s.length && s[i].isDigit()) { v = minOf(Int.MAX_VALUE.toLong(), v * 10 + (s[i] - '0')); i++; digits = true }
            if (!digits) v = 1
            l = (l + sign * v).coerceIn(-1L, Int.MAX_VALUE.toLong()).toInt()
            any = true
        } else break
    }
    if (!have && !any) return -1
    out[0] = l
    return i
}

private fun Engine.parseRange(s: String, r: ExRange): Int {
    var i = 0
    val out = IntArray(1)
    var cur = line
    r.count = 0
    while (true) {
        while (i < s.length && (s[i] == ' ' || s[i] == ':')) i++
        if (i < s.length && s[i] == '%') { r.l1 = 0; r.l2 = lastLine; r.count = 2; i++ }
        else if (i < s.length && s[i] == '*') {
            val a = getMark('<') ?: throw VimError("E20: Mark not set"); val b = getMark('>') ?: throw VimError("E20: Mark not set")
            r.l1 = a.line; r.l2 = b.line; r.count = 2; i++
        } else {
            val n = parseAddress(s, i, cur, out)
            if (n >= 0) {
                i = n
                r.l1 = if (r.count == 0) out[0] else r.l2
                r.l2 = out[0]
                if (r.count == 0) r.l1 = out[0]
                r.count++
            } else if (i < s.length && (s[i] == ',' || s[i] == ';')) {
                // omitted address before a separator means the current line
                if (r.count == 0) { r.l1 = cur; r.l2 = cur; r.count = 1 }
            }
        }
        while (i < s.length && s[i] == ' ') i++
        if (i < s.length && (s[i] == ',' || s[i] == ';')) {
            if (s[i] == ';') { cur = r.l2.coerceIn(0, lastLine) }
            i++
            // an omitted address after the separator is the current line
            val save = i
            while (i < s.length && s[i] == ' ') i++
            val n = parseAddress(s, i, cur, out)
            if (n >= 0) { i = n; r.l1 = r.l2; r.l2 = out[0] } else { i = save; r.l1 = r.l2; r.l2 = cur }
            r.count = 2
            // further separators
            while (i < s.length && s[i] == ' ') i++
            if (i < s.length && (s[i] == ',' || s[i] == ';')) continue
        }
        break
    }
    return i
}

/** Executes the first command of [text]; returns the rest after a `|` separator, or null. */
private fun Engine.exOne(textIn: String): String? {
    var text = textIn
    val r = ExRange(line, line, 0)
    var i = parseRange(text, r)
    while (i < text.length && text[i] == ' ') i++
    // command name
    var j = i
    var name: String
    if (j < text.length && text[j].isLetter()) {
        while (j < text.length && text[j].isLetter()) j++
        name = text.substring(i, j)
        // :s with a letter-less delimiter is handled below; ":k{a}" and ":s#..." special forms
        if (name.length > 1 && name[0] == 'k' && resolveExName(name) == null) { j = i + 1; name = "k" }
        if (name[0] == 's' && resolveExName(name) == null && name.all { it in "sgciIner&pl#" }) { j = i + 1; name = "s" }
        if (name.startsWith("dl") || name.startsWith("dp")) { if (resolveExName(name) == null) { j = i + 1; name = "d" } }
    } else if (j < text.length && text[j] in "&~<>=!#@*") {
        j++
        name = text.substring(i, j)
        if (name == "&" && j < text.length && text[j] == '&') { j++; name = "&&" }
    } else name = ""
    if (name.isEmpty()) {
        val bar = findBar(text, j)
        val tail = (if (bar >= 0) text.substring(j, bar) else text.substring(j)).trim()
        if (tail.isNotEmpty() && !tail.startsWith("\"")) throw VimError("E492: Not an editor command: " + text.trim())
        if (r.count > 0) {
            if (r.l2 > lastLine && r.count > 1) throw VimError("E16: Invalid range")
            setPcMark()
            line = r.l2.coerceIn(0, lastLine)
            if (options.startofline) gotoFirstNonBlank() else applyCurswant()
            updateCurswant()
        }
        return if (bar >= 0) text.substring(bar + 1) else null
    }
    val full: String = when (name) {
        "&", "&&", "~", "<", ">", "=", "!", "#", "@", "*" -> name
        else -> resolveExName(name) ?: throw VimError("E492: Not an editor command: " + text.trim())
    }
    var bang = false
    if (j < text.length && text[j] == '!' && full != "!" ) { bang = true; j++ }
    // modifiers
    if (full == "silent" || full == "keepjumps" || full == "keeppatterns" || full == "keepmarks" || full == "lockmarks" || full == "noautocmd") {
        return exOne(text.substring(j).trimStart())
    }
    // range checks
    if (r.count > 0) {
        if (r.l1 > r.l2) { val t = r.l1; r.l1 = r.l2; r.l2 = t }
        if (r.l2 > lastLine || r.l1 > lastLine) throw VimError("E16: Invalid range")
    }
    val wholeLineArg = full == "global" || full == "vglobal" || full == "normal"
    val bar = if (wholeLineArg) -1 else if (full == "substitute" || full == "&" || full == "&&" || full == "~" || full == "smagic" || full == "snomagic") findBarAfterSubst(text, j) else findBar(text, j)
    var arg = if (bar >= 0) text.substring(j, bar) else text.substring(j)
    val rest = if (bar >= 0) text.substring(bar + 1) else null
    // a double quote starts a comment for commands whose argument cannot contain one
    if (full in COMMENT_OK) { val q = arg.indexOf('"'); if (q >= 0) arg = arg.substring(0, q) }
    // an address before the first line
    if (r.count > 0 && (r.l1 < -1 || r.l2 < -1)) throw VimError("E16: Invalid range")
    val big = full == "global" || full == "vglobal" || (r.count > 0 && r.l2 - r.l1 >= BULK_MIN - 1)
    bulk(big) { runEx(full, bang, r, arg) }
    return rest
}

private fun findBarAfterSubst(s: String, from: Int): Int {
    // a '|' inside the pattern or replacement must be escaped, so the plain scan is right
    return findBar(s, from)
}

private fun Engine.lineRange(r: ExRange, defaultAll: Boolean = false): IntRange {
    if (r.count == 0) return if (defaultAll) 0..lastLine else line..line
    return maxOf(0, r.l1)..maxOf(0, r.l2)
}

/** Parses "[x] [count]" as used by :d, :y. */
private fun Engine.regAndCount(argIn: String, r: ExRange): Pair<Char?, IntRange> {
    var arg = argIn.trim()
    var reg: Char? = null
    if (arg.isNotEmpty() && !arg[0].isDigit()) {
        reg = arg[0]
        if (!Registers.isValidName(reg, true) && reg != '"') throw VimError("E488: Trailing characters: $arg")
        arg = arg.substring(1).trim()
    }
    var range = lineRange(r)
    if (arg.isNotEmpty()) {
        val n = arg.toIntOrNull() ?: throw VimError("E488: Trailing characters: $arg")
        if (n <= 0) throw VimError("E939: Positive count required")
        range = range.last..minOf(lastLine, range.last + n - 1)
    }
    return Pair(reg, range)
}

private fun Engine.runEx(name: String, bang: Boolean, r: ExRange, argRaw: String) {
    val arg = argRaw.trim()
    when (name) {
        "substitute", "&", "&&", "~", "smagic", "snomagic" -> exSubstitute(name, r, argRaw)
        "global", "vglobal" -> exGlobal(name == "vglobal" || bang, r, argRaw)
        "delete" -> {
            val (reg, range) = regAndCount(arg, r)
            line = range.first; gotoFirstNonBlank()
            opDelete(Region(RegType.LINE, range.first, 0, range.last, 0), reg, false)
        }
        "yank" -> {
            val (reg, range) = regAndCount(arg, r)
            registers.yank(reg, regionRegister(Region(RegType.LINE, range.first, 0, range.last, 0)))
            setMark('[', range.first, 0); setMark(']', range.last, maxOf(0, buffer.lineLength(range.last) - 1))
        }
        "put" -> {
            val regName = if (arg.isEmpty()) null else arg[0]
            val reg = registers.get(regName) ?: throw VimError("E353: Nothing in register " + (regName ?: '"'))
            val lines = if (reg.type == RegType.LINE) reg else Register(reg.lines, RegType.LINE)
            if (r.count > 0 && r.l2 < 0) { line = 0; putRegister(lines, 1, true, false) }
            else { if (r.count > 0) line = r.l2; putRegister(lines, 1, bang, false) }
            // cursor on the last new line
            val last = getMark(']')
            if (last != null) { line = last.line.coerceIn(0, lastLine); gotoFirstNonBlank(); updateCurswant() }
        }
        "move", "copy", "t" -> {
            val range = lineRange(r)
            val out = IntArray(1)
            val n = parseAddress(arg, 0, line, out)
            if (n < 0) throw VimError("E14: Invalid address")
            val dest = out[0] // lines go below this (0-based; -1 = top)
            if (dest > lastLine) throw VimError("E16: Invalid range")
            val lines = ArrayList<String>()
            for (l in range) lines.add(lineText(l))
            val cnt = lines.size
            if (name == "move") {
                if (dest >= range.first && dest < range.last) throw VimError("E134: Cannot move a range of lines into itself")
                if (dest == range.last || dest == range.first - 1) { line = range.last; gotoFirstNonBlank(); updateCurswant(); return }
                line = range.first; col = 0
                // marks travel with the moved lines: lift them out while the lines are copied and deleted
                val lifted = ArrayList<Mark>()
                forEachMark { m -> if (m.line in range) { m.line = m.line - range.first - 1_000_000; lifted.add(m) } }
                if (dest > range.last) {
                    insertLines(dest + 1, lines)
                    deleteLines(range.first, range.last)
                    line = dest
                } else {
                    insertLines(dest + 1, lines)
                    deleteLines(range.first + cnt, range.last + cnt)
                    line = dest + cnt
                }
                for (m in lifted) m.line = m.line + 1_000_000 + (line - cnt + 1)
                setMark('[', line - cnt + 1, 0); setMark(']', line, 0)
            } else {
                line = range.last; col = 0
                insertLines(dest + 1, lines)
                line = dest + cnt
                setMark('[', dest + 1, 0); setMark(']', line, 0)
            }
            line = line.coerceIn(0, lastLine)
            uLine = -1
            gotoFirstNonBlank(); updateCurswant()
        }
        "join" -> {
            var range = lineRange(r)
            var a = arg
            if (a.isNotEmpty() && a.all { it.isDigit() }) {
                val n = a.toInt()
                range = range.last..minOf(lastLine, range.last + n - 1)
                a = ""
            } else if (r.count < 2) range = range.first..minOf(lastLine, range.first + 1)
            if (range.first >= lastLine || range.last <= range.first) { if (r.count >= 2 && range.last == range.first && range.first < lastLine) range = range.first..range.first + 1 else return }
            line = range.first
            joinLines(range.last - range.first + 1, !bang)
            gotoFirstNonBlank(); updateCurswant()
        }
        ">", "<" -> {
            var amount = 1
            var a = argRaw
            while (a.isNotEmpty() && a[0] == name[0]) { amount++; a = a.substring(1) }
            a = a.trim()
            var range = lineRange(r)
            if (a.isNotEmpty()) { val n = a.toIntOrNull() ?: throw VimError("E488: Trailing characters: $a"); range = range.last..minOf(lastLine, range.last + n - 1) }
            line = range.first
            opShift(Region(RegType.LINE, range.first, 0, range.last, 0), name == ">", amount)
            line = range.last; gotoFirstNonBlank(); updateCurswant()
        }
        "normal" -> {
            val keys = Keys.fromRegisterText(argRaw.trimStart())
            if (keys.isEmpty()) throw VimError("E471: Argument required")
            fun run() {
                runNested(keys)
                // an unfinished command is abandoned
                pending.clear(); opPending = false; insertPendingKey = null
                if (mode == Mode.CMDLINE) { cmdCallback = null; mode = Mode.NORMAL }
                if (mode.isInsert) processKey(Key.ESC)
                ctrlOMode = null
            }
            if (r.count == 0) run()
            else {
                val range = lineRange(r)
                val save = globalMarks
                val mine = LineMarkSet(IntArray(range.last - range.first + 1) { range.first + it })
                // track the lines through edits
                globalMarks = if (save == null) listOf(mine) else save + mine
                try {
                    for (i in 0 until mine.size) {
                        val ml = mine.lineAt(i)
                        if (ml < 0 || ml > lastLine) continue
                        checkTime()
                        line = ml; col = 0
                        run()
                    }
                } finally { globalMarks = save }
            }
            failed = false
        }
        "sort" -> exSort(bang, r, arg)
        "uniq" -> exUniq(bang, r, arg)
        "set", "setlocal", "setglobal" -> {
            val msg = options.set(arg)
            if (msg != null) message(msg)
        }
        "nohlsearch", "nohl" -> shared.hlActive = false
        "retab" -> exRetab(bang, r, arg)
        "left", "right", "center" -> exAlign(name, r, arg)
        "write", "update", "wall" -> { if (!host.save()) throw VimError("E212: Can't open file for writing") }
        "quit", "close", "qall", "quitall", "bdelete", "cquit", "only" -> { if (name != "only") host.close(bang) }
        "wq", "xit", "exit", "xall", "wqall" -> { if (host.save()) host.close(bang) else throw VimError("E212: Can't open file for writing") }
        "k", "mark" -> {
            if (arg.length != 1) throw VimError("E191: Argument must be a letter or forward/backward quote")
            val l = if (r.count > 0) r.l2.coerceIn(0, lastLine) else line
            val c = arg[0]
            if (c in 'a'..'z' || c in 'A'..'Z') setMark(c, l, 0)
            else if (c == '\'' || c == '`') setMark('\'', l, 0)
            else throw VimError("E191: Argument must be a letter or forward/backward quote")
        }
        "undo" -> {
            if (arg.isEmpty()) { if (!undo(1)) throw Beep }
            else {
                // :undo {N}: go to the text state after change number N
                val n = arg.toIntOrNull() ?: throw VimError("E474: Invalid argument")
                if (n < 0 || n > undoSeqLast) throw VimError("E830: Undo number $n not found")
                closeUndoStep()
                while (undoStack.isNotEmpty() && undoStack[undoStack.size - 1].seq > n) undo(1)
                while (redoStack.isNotEmpty() && redoStack[redoStack.size - 1].seq <= n) redo(1)
            }
        }
        "redo" -> { if (!redo(1)) throw Beep }
        "print", "number", "list", "#", "Print" -> {
            val range = lineRange(r)
            line = range.last.coerceIn(0, lastLine); gotoFirstNonBlank(); updateCurswant()
            message(lineText(line))
        }
        "=" -> message((if (r.count > 0) r.l2 + 1 else buffer.lineCount).toString())
        "delmarks" -> {
            if (bang) { val it = marks.keys.iterator(); while (it.hasNext()) if (it.next() in 'a'..'z') it.remove() }
            else {
                if (arg.isEmpty()) throw VimError("E471: Argument required")
                var p = 0
                while (p < arg.length) {
                    val c = arg[p]
                    if (c == ' ') { p++; continue }
                    if (p + 2 < arg.length && arg[p + 1] == '-') { for (m in c..arg[p + 2]) marks.remove(m); p += 3 }
                    else {
                        if (c == '<' || c == '>') lastVisualMode = null else marks.remove(c)
                        p++
                    }
                }
            }
        }
        "startinsert", "startreplace", "startgreplace" -> {
            if (bang) col = buffer.lineLength(line)
            startInsert(if (bang) 'A' else 'i', 1, replace = name != "startinsert", vreplace = name == "startgreplace")
            insertArrowUsed = true // typing starts a fresh insert, as after CTRL-O
            didRestartEdit = true
            dotInsertOpen = false
        }
        "stopinsert" -> {}
        "let" -> exLet(arg)
        "!" -> throw VimError("E485: Shell commands are not supported")
        "@", "*" -> {
            val reg = if (arg.isEmpty()) '@' else arg[0]
            val name2 = if (reg == '@') (shared.lastMacroReg ?: throw VimError("E748: No previously used register")) else reg
            val rg = (if (name2 == ':') registers.get(':') else registers.get(name2)) ?: throw VimError("E353: Nothing in register $name2")
            if (r.count > 0) { line = r.l2.coerceIn(0, lastLine); col = 0 }
            for (l in rg.lines) exCommandLine(l, record = false)
        }
        "execute" -> throw VimError("E492: Not an editor command: execute")
        else -> {}
    }
}

private fun Engine.exLet(arg: String) {
    val m = Regex("^@(.)\\s*(\\.?=)\\s*(.*)$").find(arg) ?: throw VimError("E121: Undefined variable")
    val reg = m.groupValues[1][0]
    val append = m.groupValues[2] == ".="
    val expr = m.groupValues[3].trim()
    val value: String = when {
        expr.length >= 2 && expr[0] == '\'' && expr.endsWith("'") -> expr.substring(1, expr.length - 1).replace("''", "'")
        expr.length >= 2 && expr[0] == '"' && expr.endsWith("\"") -> {
            val sb = StringBuilder()
            var i = 1
            val body = expr
            while (i < body.length - 1) {
                val c = body[i]
                if (c == '\\' && i + 1 < body.length - 1) {
                    i++
                    when (val d = body[i]) {
                        'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'e' -> sb.append('\u001b'); 'r' -> sb.append('\r')
                        '<' -> {
                            val close = body.indexOf('>', i)
                            if (close > 0) { for (k in Keys.parse(body.substring(i, close + 1))) Keys.appendRegisterText(sb, k); i = close }
                            else sb.append('<')
                        }
                        else -> sb.append(d)
                    }
                } else sb.append(c)
                i++
            }
            sb.toString()
        }
        expr.startsWith("@") && expr.length == 2 -> registers.get(expr[1])?.asText() ?: ""
        else -> throw VimError("E15: Invalid expression: $expr")
    }
    if (reg == '/') { shared.lastSearchPattern = value; registers.lastSearch = value; return }
    val newReg = Register.fromText(value)
    registers.put(if (append) reg.uppercaseChar() else reg, newReg)
}

// ---- :s -------------------------------------------------------------------------------------------------------------

private fun Engine.expandReplacement(rep: String, re: VimRegex, m: java.util.regex.Matcher, input: CharSequence, magic: Boolean): String {
    val sb = StringBuilder()
    var caseOne = 0.toChar()  // 'u' or 'l': next char
    var caseAll = 0.toChar()  // 'U' or 'L'
    fun emit(s: String) {
        for (ch in s) {
            var c = ch
            if (caseOne == 'u') { c = c.uppercaseChar(); caseOne = 0.toChar() }
            else if (caseOne == 'l') { c = c.lowercaseChar(); caseOne = 0.toChar() }
            else if (caseAll == 'U') c = c.uppercaseChar()
            else if (caseAll == 'L') c = c.lowercaseChar()
            sb.append(c)
        }
    }
    var i = 0
    while (i < rep.length) {
        val c = rep[i]
        if (c == '\\' && i + 1 < rep.length) {
            i++
            when (val d = rep[i]) {
                in '0'..'9' -> emit(re.group(m, d - '0', input))
                '&' -> if (magic) emit("&") else emit(re.group(m, 0, input))
                'n' -> emit("\u0000")
                'r' -> emit("\n")
                't' -> emit("\t")
                'u' -> caseOne = 'u'
                'l' -> caseOne = 'l'
                'U' -> caseAll = 'U'
                'L' -> caseAll = 'L'
                'e', 'E' -> { caseAll = 0.toChar(); caseOne = 0.toChar() }
                '\r' -> emit("\r")
                else -> emit(d.toString())
            }
        } else if (c == '&' && magic) emit(re.group(m, 0, input))
        else if (c == '\r') emit("\n")
        else emit(c.toString())
        i++
    }
    return sb.toString()
}

private fun Engine.exSubstitute(name: String, r: ExRange, argRaw: String) {
    var arg = argRaw
    var pat: String?
    var rep: String?
    var flags = ""
    var keepFlags = name == "&&"
    val magicOverride: Boolean? = if (name == "smagic") true else if (name == "snomagic") false else null
    val first = arg.trimStart()
    if (name == "substitute" || name == "smagic" || name == "snomagic") {
        if (first.isNotEmpty() && !first[0].isLetterOrDigit() && first[0] != '\\' && first[0] != '"' && first[0] != '|' && first[0] != '&' && first[0] != ' ') {
            val delim = first[0]
            val (p, e1) = splitPattern(first, delim, 1)
            pat = if (delim == '?') p.replace("\\?", "?") else p
            if (e1 < 0) { rep = ""; arg = "" }
            else {
                // replacement up to the next unescaped delimiter
                var k = e1 + 1
                val sb = StringBuilder()
                while (k < first.length) {
                    val c = first[k]
                    if (c == '\\' && k + 1 < first.length) {
                        if (first[k + 1] == delim) sb.append(delim) else sb.append(c).append(first[k + 1])
                        k += 2; continue
                    }
                    if (c == delim) break
                    sb.append(c); k++
                }
                rep = sb.toString()
                arg = if (k < first.length) first.substring(k + 1) else ""
            }
            if (pat.isEmpty()) pat = shared.lastSearchPattern ?: throw VimError("E35: No previous regular expression")
            // '~' in the replacement stands for the previous replacement string
            val prev = shared.lastSubstReplacement
            if (options.magic && rep.contains('~')) {
                val sb = StringBuilder()
                var k = 0
                while (k < rep.length) {
                    val c = rep[k]
                    if (c == '\\' && k + 1 < rep.length) { if (rep[k + 1] == '~') sb.append('~') else sb.append(c).append(rep[k + 1]); k += 2; continue }
                    if (c == '~') sb.append(prev ?: "") else sb.append(c)
                    k++
                }
                rep = sb.toString()
            }
        } else {
            pat = shared.lastSubstPattern ?: shared.lastSearchPattern ?: throw VimError("E35: No previous regular expression")
            rep = shared.lastSubstReplacement ?: ""
            arg = first
        }
    } else {
        pat = (if (name == "~") shared.lastSearchPattern else shared.lastSubstPattern ?: shared.lastSearchPattern) ?: throw VimError("E35: No previous regular expression")
        rep = shared.lastSubstReplacement ?: ""
        arg = first
    }
    // flags and count
    var k = 0
    arg = arg.trimStart()
    if (arg.startsWith("&")) { keepFlags = true; k = 1 }
    while (k < arg.length && arg[k] in "gciInep#lr&") { flags += arg[k]; k++ }
    var range = lineRange(r)
    val tail = arg.substring(k).trim()
    if (tail.isNotEmpty()) {
        val n = tail.toIntOrNull() ?: throw VimError("E488: Trailing characters: $tail")
        if (n <= 0) throw VimError("E939: Positive count required")
        range = range.last..minOf(lastLine, range.last + n - 1)
    }
    if (keepFlags) flags = shared.lastSubstFlags + flags
    if (flags.contains('r') && name != "substitute") pat = shared.lastSearchPattern ?: pat
    val prevRepl = shared.lastSubstReplacement
    shared.lastSubstPattern = pat
    shared.lastSubstReplacement = rep
    shared.lastSubstFlags = flags.filter { it != '&' && it != 'r' }
    setSearchPattern(pat!!, shared.lastSearchForward, shared.lastSearchOffset)
    shared.lastSearchOffset = ""
    var global = options.gdefault
    for (f in flags) if (f == 'g') global = !global
    val countOnly = flags.contains('n')
    var ic = options.ignorecase && !(options.smartcase && VimRegex.hasUppercase(pat))
    if (flags.contains('i')) ic = true
    if (flags.contains('I')) ic = false
    val re = VimRegex.compile(pat, ic, magicOverride ?: options.magic, options, prevRepl)
    if (rep!!.startsWith("\\=")) throw VimError("E15: Invalid expression: " + rep.substring(2))
    val magic = options.magic
    var subs = 0
    var lastSubLine = -1
    var firstSubLine = -1
    if (re.multiLine) {
        var l = range.first
        var end = range.last
        var resume = 0
        while (l <= end) {
            checkTime()
            // the line and everything after it that a match could reach
            val chunkEnd = lastLine
            val sb = StringBuilder()
            val offs = ArrayList<Int>()
            for (q in l..chunkEnd) { offs.add(sb.length); sb.append(lineText(q)).append('\n') }
            val text = sb.toString()
            val limit = if (l + 1 <= chunkEnd) offs[1] else text.length
            val m = re.pattern.matcher(guarded(text))
            val out = StringBuilder()
            var pos = resume
            resume = 0
            var copied = 0
            var did = false
            var lastEnd = -1
            var consumedTo = limit
            while (pos < limit && m.find(pos)) {
                val s = re.matchStart(m); val e = re.matchEnd(m)
                if (s >= limit) break
                if (e == s && s == lastEnd) { pos = s + 1; continue }
                did = true
                subs++
                if (!countOnly) {
                    out.append(text, copied, s)
                    out.append(expandReplacement(rep, re, m, text, magic))
                    copied = e
                }
                lastEnd = e
                if (e > consumedTo) consumedTo = e
                if (!global) break
                pos = if (e > s) e else s + 1
            }
            if (did && !countOnly) {
                // lines covered: from l to the line containing consumedTo - 1
                var lastCovered = l
                while (lastCovered - l + 1 < offs.size && offs[lastCovered - l + 1] < consumedTo) lastCovered++
                val coveredEnd = if (lastCovered - l + 1 < offs.size) offs[lastCovered - l + 1] else text.length
                out.append(text, copied, coveredEnd)
                var newText = out.toString()
                // drop the final line break of the chunk; if the match ate it, the next line was joined
                val hadNl = newText.endsWith("\n")
                if (hadNl) newText = newText.substring(0, newText.length - 1)
                line = l; col = 0
                val realLast = minOf(lastCovered, lastLine)
                val newLines = newText.count { it == '\n' } + 1
                if (firstSubLine < 0) firstSubLine = l
                if (!hadNl && realLast < lastLine) {
                    // the line break was replaced: the next line is now the tail of this one and is handled next
                    replaceText(l, 0, realLast + 1, buffer.lineLength(realLast + 1), newText + lineText(realLast + 1))
                    end += newLines - (realLast - l + 2)
                    l += newLines - 1
                    lastSubLine = minOf(l, lastLine)
                    resume = newText.length - (newText.lastIndexOf('\n') + 1)
                } else {
                    replaceText(l, 0, realLast, buffer.lineLength(realLast), newText)
                    end += newLines - (realLast - l + 1)
                    lastSubLine = minOf(l + newLines - 1, lastLine)
                    l += newLines
                }
            } else {
                if (did) { if (firstSubLine < 0) firstSubLine = l; lastSubLine = l }
                l++
            }
        }
    } else {
        var l = range.first
        var end = range.last
        val guard = GuardedText("", this)
        val m = re.pattern.matcher(guard)
        while (l <= end) {
            tick()
            val t = lineText(l)
            guard.text = t
            m.reset(guard)
            var pos = 0
            var sb: StringBuilder? = null
            var copied = 0
            var lastEnd = -1
            var did = false
            var firstTry = true
            // after a match that reaches the end of the line there is no further (empty) match
            while ((firstTry || pos < t.length) && m.find(pos)) {
                firstTry = false
                val s = re.matchStart(m); val e = re.matchEnd(m)
                if (e == s && s == lastEnd) { pos = s + 1; continue }
                did = true
                subs++
                if (!countOnly) {
                    if (sb == null) sb = StringBuilder(t.length + 16)
                    sb.append(t, copied, s)
                    sb.append(expandReplacement(rep, re, m, t, magic))
                    copied = e
                }
                lastEnd = e
                if (!global) break
                pos = if (e > s) e else s + 1
            }
            if (did) {
                if (firstSubLine < 0) firstSubLine = l
                if (sb != null) {
                    sb.append(t, copied, t.length)
                    val nt = sb.toString()
                    line = l; col = 0
                    if (nt.indexOf('\n') >= 0) {
                        replaceText(l, 0, l, t.length, nt)
                        val extra = nt.count { it == '\n' }
                        l += extra; end += extra
                    } else setLine(l, nt)
                }
                lastSubLine = l
            }
            l++
        }
    }
    if (subs == 0) {
        if (!flags.contains('e') && !globalBusy) throw VimError("E486: Pattern not found: $pat")
        return
    }
    if (countOnly) { message("$subs match" + (if (subs == 1) "" else "es")); return }
    line = lastSubLine.coerceIn(0, lastLine)
    setMark('[', firstSubLine.coerceIn(0, lastLine), 0); setMark(']', line, 0)
    recordChangePos(line, 0)
    if (!globalBusy) { gotoFirstNonBlank() } else col = 0
    updateCurswant()
}

// ---- :g -------------------------------------------------------------------------------------------------------------

private fun Engine.exGlobal(invert: Boolean, r: ExRange, argRaw: String) {
    if (globalBusy) throw VimError("E147: Cannot do :global recursive with a range")
    val arg = argRaw.trimStart()
    if (arg.isEmpty()) throw VimError("E35: No previous regular expression")
    val delim = arg[0]
    if (delim.isLetterOrDigit() || delim == '"' || delim == '|' || delim == '\\') throw VimError("E146: Regular expressions can't be delimited by letters")
    val (p, e) = splitPattern(arg, delim, 1)
    var pat = if (delim == '?') p.replace("\\?", "?") else p
    var cmd = if (e < 0) "" else arg.substring(e + 1)
    if (pat.isEmpty()) pat = shared.lastSearchPattern ?: throw VimError("E35: No previous regular expression")
    setSearchPattern(pat, shared.lastSearchForward, shared.lastSearchOffset)
    if (cmd.isBlank()) cmd = "p"
    val re = compileSearch(pat, true)
    val range = lineRange(r, defaultAll = true)
    var marked = IntArray(64)
    var nMarked = 0
    fun mark(l: Int) { if (nMarked == marked.size) marked = marked.copyOf(nMarked * 2); marked[nMarked++] = l }
    if (re.multiLine) {
        val j = joinedText()
        val m = re.pattern.matcher(guarded(j.text))
        for (l in range) {
            tick()
            val s = j.offsets[l]
            val e2 = if (l + 1 < j.offsets.size) j.offsets[l + 1] else j.text.length
            var hit = false
            var pos = s
            while (pos < e2 && m.find(pos)) {
                val ms = re.matchStart(m)
                if (ms < e2) hit = true
                break
            }
            if (hit != invert) mark(l)
        }
    } else {
        for (l in range) {
            tick()
            val hit = quickMatcher(re, lineText(l)).find()
            if (hit != invert) mark(l)
        }
    }
    if (nMarked == 0) {
        // Vim reports this as a plain message, not as an error
        message(if (invert) "Pattern found in every line: $pat" else "Pattern not found: $pat")
        return
    }
    val save = globalMarks
    val set = LineMarkSet(marked.copyOf(nMarked))
    globalMarks = listOf(set)
    globalBusy = true
    try {
        for (i in 0 until set.size) {
            val ml = set.lineAt(i)
            if (ml < 0 || ml > lastLine) continue
            checkTime()
            line = ml; col = 0
            try {
                var rest: String? = cmd
                while (rest != null) rest = exOne(rest)
            } catch (e: VimError) {
                emsg(e.msg)
                break
            }
        }
    } finally {
        globalBusy = false
        globalMarks = save
    }
    failed = false
    clampCursor()
    if (!mode.isInsert) { val t = curText(); if (col >= t.length) col = maxCol(t) }
    updateCurswant()
}

// ---- :sort ----------------------------------------------------------------------------------------------------------

private fun Engine.exSort(reverse: Boolean, r: ExRange, argIn: String) {
    var arg = argIn
    var numeric = 0.toChar()
    var ic = false; var unique = false; var useMatch = false
    var pat: String? = null
    var i = 0
    while (i < arg.length) {
        val c = arg[i]
        when {
            c == ' ' -> i++
            c == 'i' -> { ic = true; i++ }
            c == 'u' -> { unique = true; i++ }
            c == 'r' -> { useMatch = true; i++ }
            c == 'n' || c == 'x' || c == 'o' || c == 'b' || c == 'f' -> { numeric = c; i++ }
            c == 'l' -> i++
            !c.isLetterOrDigit() && c != '"' -> {
                val (p, e) = splitPattern(arg, c, i + 1)
                if (e < 0) throw VimError("E654: Missing delimiter after search pattern: $p")
                pat = if (p.isEmpty()) shared.lastSearchPattern else p
                i = e + 1
            }
            else -> throw VimError("E474: Invalid argument")
        }
    }
    val range = lineRange(r, defaultAll = true)
    if (range.last <= range.first) return
    val re = pat?.let { compileSearch(it, false) }
    class Item(val text: String, val key: String, val num: Double, val hasNum: Boolean)
    val items = ArrayList<Item>()
    for (l in range) {
        val t = lineText(l)
        var key = t
        if (re != null) {
            val m = quickMatcher(re, t)
            if (m.find()) key = if (useMatch) t.substring(re.matchStart(m), re.matchEnd(m)) else t.substring(re.matchEnd(m))
            else if (useMatch) key = ""
        }
        var num = 0.0
        var has = false
        if (numeric != 0.toChar()) {
            val rx = when (numeric) {
                'n' -> Regex("-?\\d+")
                'x' -> Regex("-?(?:0[xX])?[0-9a-fA-F]+")
                'o' -> Regex("[0-7]+")
                'b' -> Regex("[01]+")
                else -> Regex("[-+]?(?:\\d+\\.?\\d*(?:[eE][-+]?\\d+)?|inf|nan)", RegexOption.IGNORE_CASE)
            }
            val m = rx.find(key)
            if (m != null) {
                has = true
                val v = m.value
                num = try {
                    when (numeric) {
                        'n' -> java.math.BigInteger(v).toDouble()
                        'x' -> { val neg = v.startsWith("-"); val h = v.removePrefix("-").removePrefix("0x").removePrefix("0X"); val d = java.math.BigInteger(h, 16).toDouble(); if (neg) -d else d }
                        'o' -> java.math.BigInteger(v, 8).toDouble()
                        'b' -> java.math.BigInteger(v, 2).toDouble()
                        else -> v.toDouble()
                    }
                } catch (e: NumberFormatException) { 0.0 }
            }
        }
        items.add(Item(t, key, num, has))
    }
    val cmp: Comparator<Item> = if (numeric != 0.toChar()) Comparator { a, b ->
        if (a.hasNum != b.hasNum) (if (a.hasNum) 1 else -1) else a.num.compareTo(b.num)
    } else if (ic) Comparator { a, b -> a.key.compareTo(b.key, ignoreCase = true) }
    else Comparator { a, b -> compareBytes(a.key, b.key) }
    val sorted = items.sortedWith(if (reverse) cmp.reversed() else cmp).toMutableList()
    if (unique) {
        val out = ArrayList<Item>()
        for (it in sorted) { if (out.isEmpty() || cmp.compare(out.last(), it) != 0) out.add(it) }
        sorted.clear(); sorted.addAll(out)
    }
    val newLines = sorted.map { it.text }
    val changed = newLines != items.map { it.text }
    line = range.first; col = 0
    if (changed) {
        replaceText(range.first, 0, range.last, buffer.lineLength(range.last), newLines.joinToString("\n"))
    }
    line = range.first
    gotoFirstNonBlank(); updateCurswant()
}

/** `:uniq`: removes lines that repeat the line before them; [u] keeps only lines without a duplicate, `!` only duplicated ones. */
private fun Engine.exUniq(onlyDup: Boolean, r: ExRange, argIn: String) {
    var ic = false; var onlyUnique = false; var useMatch = false
    var pat: String? = null
    var i = 0
    while (i < argIn.length) {
        val c = argIn[i]
        when {
            c == ' ' -> i++
            c == '"' -> i = argIn.length // comment
            c == 'i' -> { ic = true; i++ }
            c == 'u' -> { onlyUnique = true; i++ }
            c == 'r' -> { useMatch = true; i++ }
            c == 'l' -> i++
            !c.isLetterOrDigit() -> {
                val (p, e) = splitPattern(argIn, c, i + 1)
                if (e < 0) throw VimError("E654: Missing delimiter after search pattern: $p")
                pat = if (p.isEmpty()) (shared.lastSearchPattern ?: throw VimError("E35: No previous regular expression")) else p
                i = e + 1
            }
            else -> throw VimError("E474: Invalid argument")
        }
    }
    val range = lineRange(r, defaultAll = true)
    val re = pat?.let { VimRegex.compile(it, options.ignorecase, options.magic, options, shared.lastSubstReplacement) }
    fun key(t: String): String {
        var k = t
        if (re != null) {
            val m = quickMatcher(re, t)
            if (m.find()) k = if (useMatch) t.substring(re.matchStart(m), re.matchEnd(m)) else t.substring(re.matchEnd(m))
            else if (useMatch) k = ""
        }
        return if (ic) k.lowercase() else k
    }
    // groups of equal neighbours, from the bottom so that line numbers stay valid while deleting
    val keys = ArrayList<String>()
    for (l in range) keys.add(key(lineText(l)))
    val drop = ArrayList<IntRange>()
    var s = 0
    while (s < keys.size) {
        var e = s
        while (e + 1 < keys.size && keys[e + 1] == keys[s]) e++
        val size = e - s + 1
        when {
            onlyDup -> if (size > 1) { if (e > s) drop.add(s + 1..e) } else drop.add(s..e)
            onlyUnique -> if (size > 1) drop.add(s..e)
            else -> if (e > s) drop.add(s + 1..e)
        }
        s = e + 1
    }
    line = range.first; col = 0
    for (d in drop.reversed()) deleteLines(range.first + d.first, range.first + d.last)
    uLine = -1
    line = range.first.coerceIn(0, lastLine)
    gotoFirstNonBlank(); updateCurswant()
}

private fun compareBytes(a: String, b: String): Int {
    // Vim compares bytes (UTF-8); for BMP text code unit order equals code point order except for surrogates
    val n = minOf(a.length, b.length)
    var i = 0
    while (i < n) {
        val ca = a.codePointAt(i); val cb = b.codePointAt(i)
        if (ca != cb) return ca.compareTo(cb)
        i += Character.charCount(ca)
    }
    return a.length.compareTo(b.length)
}

// ---- :retab, :left, :right, :center ---------------------------------------------------------------------------------

private fun Engine.exRetab(bang: Boolean, r: ExRange, argIn: String) {
    val oldTs = ts
    var arg = argIn.trim()
    // -indentonly: only the white space at the start of a line is changed
    var indentOnly = false
    if (arg.startsWith("-indentonly")) {
        if (arg.length > 11 && arg[11] != ' ') throw VimError("E475: Invalid argument: $arg")
        indentOnly = true; arg = arg.substring(11).trim()
    }
    // the argument is a new 'tabstop' or a new 'vartabstop' list
    val newStops = if (arg.isEmpty()) null else arg.split(',').map { it.trim().toIntOrNull() ?: throw VimError("E475: Invalid argument: $arg") }
    if (newStops != null && newStops.any { it <= 0 }) throw VimError("E487: Argument must be positive")
    if (newStops != null && newStops.any { it > 9999 }) throw VimError("E475: Invalid argument: $arg")
    val newTs = if (newStops == null) oldTs else if (newStops.size == 1) newStops[0] else TextUtil.vtsHandle(newStops.toIntArray())
    val range = lineRange(r, defaultAll = true)
    for (l in range) {
        val t = lineText(l)
        if (t.indexOf('\t') < 0 && !(bang && t.contains("  "))) continue
        val sb = StringBuilder()
        var v = 0
        var i = 0
        while (i < t.length) {
            val c = t[i]
            if ((c == ' ' || c == '\t') && !(indentOnly && i > 0)) {
                val startV = v
                var e = i
                var gotTab = false
                while (e < t.length && (t[e] == ' ' || t[e] == '\t')) {
                    if (t[e] == '\t') { gotTab = true; v += TextUtil.tabPad(v, oldTs) } else v++
                    e++
                }
                if (gotTab || (bang && e - i > 1)) {
                    if (options.expandtab) sb.append(" ".repeat(v - startV))
                    else sb.append(TextUtil.fillTo(startV, v, newTs))
                } else sb.append(t, i, e)
                i = e
            } else {
                v += TextUtil.cellWidth(t.codePointAt(i))
                sb.append(c)
                i++
            }
        }
        setLine(l, sb.toString())
    }
    if (newStops != null) {
        if (newStops.size == 1) options.set("vartabstop= tabstop=" + newStops[0]) else options.set("vartabstop=" + newStops.joinToString(","))
    }
    uLine = -1
    // the cursor stays in its display column
    if (curswant != MAXCOL) applyCurswant()
    clampCursor()
}

private fun Engine.exAlign(name: String, r: ExRange, arg: String) {
    val range = lineRange(r)
    var width = if (arg.isEmpty()) -1 else (arg.toIntOrNull() ?: throw VimError("E475: Invalid argument: $arg"))
    if (name != "left" && width <= 0) {
        width = options.textwidth
        if (width <= 0) { val wm = options.get("wrapmargin") as Int; width = if (wm > 0) viewport.width - wm else 80 }
    }
    for (l in range) {
        val t = lineText(l)
        val body = t.trim { it == ' ' || it == '\t' }
        val lead = t.substring(TextUtil.firstNonBlank(t))
        when (name) {
            "left" -> { if (lead.isEmpty() && t.isEmpty()) continue; setLine(l, TextUtil.makeIndent(maxOf(0, width), ts, options.expandtab) + lead) }
            "right" -> {
                if (body.isEmpty()) continue
                val len = TextUtil.displayWidth(body, ts)
                setLine(l, TextUtil.makeIndent(maxOf(0, width - len), ts, options.expandtab) + body)
            }
            else -> {
                if (body.isEmpty()) continue
                val len = TextUtil.displayWidth(body, ts)
                setLine(l, TextUtil.makeIndent(maxOf(0, (width - len) / 2), ts, options.expandtab) + body)
            }
        }
    }
    line = range.last
    gotoFirstNonBlank(); updateCurswant()
}
