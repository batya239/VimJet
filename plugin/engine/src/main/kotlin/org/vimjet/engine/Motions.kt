package org.vimjet.engine

/**
 * A cursor motion. [run] moves the engine cursor and returns false when the motion is not possible.
 * The static flags are copied to the engine's `mt*` fields before running; [run] may override them.
 */
internal class Motion(
    val linewise: Boolean = false,
    val inclusive: Boolean = false,
    val jump: Boolean = false,
    val reg1: Boolean = false,
    /** '/' or '?': the motion needs a pattern typed on the command line first. */
    val search: Char = 0.toChar(),
    /** With 'selection' exclusive the cursor goes one further in Visual mode when the motion is inclusive (e, f, %). */
    val selAdj: Boolean = false,
    /** f/t/F/T/;/,: undo that adjustment first when repeating. */
    val isFind: Boolean = false,
    val run: Engine.(count: Int, hasCount: Boolean) -> Boolean,
)

/** Result flags of the motion being executed. */
internal class MotionState {
    var linewise = false
    var inclusive = false
    var start: Pos? = null // set by text objects: the other end of the object
    var opActive = false   // running as the target of an operator
    var op = 0.toChar()    // 'd', 'c', 'y', ... when opActive
    var noAdjust = false
    var keepPos = false    // the motion failed part-way: the cursor stays where it got (word motions)
}

// ---- stepping primitives (operate on the engine cursor; column may be the line length = "on the NUL") -------------

internal fun Engine.gchar(): Int {
    val t = curText()
    return if (col < t.length) t.codePointAt(col) else 0
}

/** Moves one character forward. 0 = moved inside the line, 2 = moved onto the end of line, 1 = moved to next line, -1 = at end of buffer. */
internal fun Engine.incCursor(): Int {
    val t = curText()
    if (col < t.length) {
        col += TextUtil.charLen(t, col)
        return if (col < t.length) 0 else 2
    }
    if (line < lastLine) { line++; col = 0; return 1 }
    return -1
}

/** Moves one character back. 0 = inside line, 1 = moved to the end (NUL) of the previous line, -1 = at start of buffer. */
internal fun Engine.decCursor(): Int {
    if (col > 0) {
        val t = curText()
        col = if (col > t.length) t.length else TextUtil.prevCol(t, col)
        return 0
    }
    if (line > 0) { line--; col = buffer.lineLength(line); return 1 }
    return -1
}

/** Like [incCursor] but skips the end-of-line position of non-empty lines. */
internal fun Engine.inclCursor(): Int {
    var r = incCursor()
    if (r >= 1 && col > 0) r = incCursor()
    return r
}

internal fun Engine.declCursor(): Int {
    var r = decCursor()
    if (r == 1 && col > 0) r = decCursor()
    return r
}

/** Character class for word motions: 0 blank/end of line, 1 punctuation, 2+ word characters. */
internal fun Engine.charClass(cp: Int, bigword: Boolean): Int {
    if (cp == ' '.code || cp == '\t'.code || cp == 0) return 0
    if (bigword) return 1
    if (cp < 256) return if (options.keywordTable[cp]) 2 else 1
    return when {
        cp == 0x3000 || cp == 0xa0 || cp in 0x2000..0x200b || cp == 0x202f || cp == 0x205f -> 0
        cp in 0x2010..0x2027 || cp in 0x2030..0x205e || cp in 0x3001..0x3020 || cp in 0xff01..0xff0f ||
            cp in 0xff1a..0xff20 || cp in 0xff3b..0xff40 || cp in 0xff5b..0xff65 || cp in 0x2190..0x23ff || cp in 0x2500..0x2bff -> 1
        cp in 0x2070..0x209f -> 0x2070
        cp in 0x2800..0x28ff -> 0x2800
        cp in 0x3040..0x309f -> 0x3040
        cp in 0x30a0..0x30ff -> 0x30a0
        cp in 0x3300..0x9fff -> 0x4e00
        cp in 0xac00..0xd7a3 -> 0xac00
        cp in 0xf900..0xfaff -> 0x4e00
        cp in 0x1f000..0x1faff -> 3
        cp in 0x20000..0x2fa1f -> 0x4e00
        else -> 2
    }
}

internal fun Engine.cls(bigword: Boolean): Int = charClass(gchar(), bigword)

private fun Engine.skipChars(c: Int, forward: Boolean, big: Boolean): Boolean {
    while (cls(big) == c) if ((if (forward) incCursor() else decCursor()) == -1) return true
    return false
}

internal fun Engine.fwdWord(count: Int, big: Boolean, eol: Boolean): Boolean {
    var n = count
    while (n-- > 0) {
        val sclass = cls(big)
        val lastLineAtStart = line == lastLine
        var i = incCursor()
        if (i == -1 || (i >= 1 && lastLineAtStart)) return false
        if (i >= 1 && eol && n == 0) return true
        if (sclass != 0) {
            while (cls(big) == sclass) {
                i = incCursor()
                if (i == -1 || (i >= 1 && eol && n == 0)) return true
            }
        }
        while (cls(big) == 0) {
            if (col == 0 && curText().isEmpty()) break
            i = incCursor()
            if (i == -1 || (i >= 1 && lastLineAtStart)) return true
        }
    }
    return true
}

internal fun Engine.bckWord(count: Int, big: Boolean, stopInit: Boolean): Boolean {
    var stop = stopInit
    var n = count
    while (n-- > 0) {
        val sclass = cls(big)
        if (decCursor() == -1) return false
        var finished = false
        if (!stop || sclass == cls(big) || sclass == 0) {
            while (cls(big) == 0) {
                if (col == 0 && curText().isEmpty()) { finished = true; break }
                if (decCursor() == -1) return true
            }
            if (!finished && skipChars(cls(big), false, big)) return true
        }
        if (!finished) incCursor()
        stop = false
    }
    return true
}

internal fun Engine.endWord(count: Int, big: Boolean, stopInit: Boolean, empty: Boolean): Boolean {
    var stop = stopInit
    var n = count
    while (n-- > 0) {
        val sclass = cls(big)
        if (incCursor() == -1) return false
        var finished = false
        if (cls(big) == sclass && sclass != 0) {
            if (skipChars(sclass, true, big)) return false
        } else if (!stop || sclass == 0) {
            while (cls(big) == 0) {
                if (empty && col == 0 && curText().isEmpty()) { finished = true; break }
                if (incCursor() == -1) return false
            }
            if (!finished && skipChars(cls(big), true, big)) return false
        }
        if (!finished) decCursor()
        stop = false
    }
    return true
}

internal fun Engine.bckEndWord(count: Int, big: Boolean, eol: Boolean): Boolean {
    var n = count
    while (n-- > 0) {
        val sclass = cls(big)
        var i = decCursor()
        if (i == -1) return false
        if (eol && i == 1) return true
        if (sclass != 0) {
            while (cls(big) == sclass) {
                i = decCursor()
                if (i == -1 || (eol && i == 1)) return true
            }
        }
        while (cls(big) == 0) {
            if (col == 0 && curText().isEmpty()) break
            i = decCursor()
            if (i == -1 || (eol && i == 1)) return true
        }
    }
    return true
}

// ---- paragraphs, sections, sentences ------------------------------------------------------------------------------

private fun inMacro(list: String, s: String, from: Int): Boolean {
    var i = 0
    val a = if (from < s.length) s[from] else ' '
    val b = if (from + 1 < s.length) s[from + 1] else ' '
    while (i + 1 < list.length || i < list.length) {
        val m0 = list[i]
        val m1 = if (i + 1 < list.length) list[i + 1] else ' '
        if (m0 == a && (m1 == b || (m1 == ' ' && (b == ' ' || from + 1 >= s.length)))) return true
        i += 2
    }
    return false
}

/** True when line [l] starts a paragraph ([para] = 0) or a section ([para] = '{' or '}'). */
internal fun Engine.startsParagraph(l: Int, para: Char, both: Boolean): Boolean {
    val s = lineText(l)
    val c = if (s.isEmpty()) 0.toChar() else s[0]
    if (c == para || c == '\u000c' || (both && c == '}')) return true
    if (c == '.' && (inMacro(options.get("sections") as String, s, 1) || (para == 0.toChar() && inMacro(options.get("paragraphs") as String, s, 1)))) return true
    return false
}

/** `{`/`}` and the section motions. Returns false when the buffer edge was hit with counts left. */
internal fun Engine.findParagraph(forward: Boolean, count: Int, what: Char, both: Boolean, st: MotionState): Boolean {
    var curr = line
    val dir = if (forward) 1 else -1
    var n = count
    while (n-- > 0) {
        var didSkip = false
        var first = true
        while (true) {
            if (lineText(curr).isNotEmpty()) didSkip = true
            if (!first && didSkip && startsParagraph(curr, what, both)) break
            curr += dir
            if (curr < 0 || curr > lastLine) {
                if (n > 0) return false
                curr -= dir
                break
            }
            first = false
        }
    }
    if (both && lineText(curr).startsWith("}")) curr++
    line = minOf(curr, lastLine)
    col = 0
    if (curr >= lastLine && what != '}' && forward) {
        val t = curText()
        if (t.isNotEmpty()) { col = TextUtil.prevCol(t, t.length); st.inclusive = true }
    }
    return true
}

internal fun Engine.findSentence(forward: Boolean, count: Int): Boolean {
    val sl = line; val sc = col
    var n = count
    fun isWhite(c: Int) = c == ' '.code || c == '\t'.code
    fun inSet(c: Int, set: String) = c != 0 && c < 128 && set.indexOf(c.toChar()) >= 0
    while (n-- > 0) {
        var noskip = false
        var found = false
        if (gchar() == 0) {
            do { if ((if (forward) inclCursor() else declCursor()) == -1) break } while (gchar() == 0)
            if (forward) found = true
        } else if (forward && col == 0 && startsParagraph(line, 0.toChar(), false)) {
            if (line == lastLine) { line = sl; col = sc; return false }
            line++
            found = true
        } else if (!forward) declCursor()

        if (!found) {
            var foundDot = false
            while (true) {
                val c = gchar()
                if (!(isWhite(c) || inSet(c, ".!?)]\"'"))) break
                val pl = line; val pc = col
                val r = declCursor()
                val tl = line; val tc = col
                val tEmpty = curText().isEmpty()
                val tchar = gchar()
                line = pl; col = pc
                if (r == -1 || (tEmpty && forward)) break
                if (foundDot) break
                if (inSet(c, ".!?")) foundDot = true
                if (inSet(c, ")]\"'") && !inSet(tchar, ".!?)]\"'")) break
                line = tl; col = tc
            }
            val startLine = line
            while (true) {
                val c = gchar()
                if (c == 0 || (col == 0 && startsParagraph(line, 0.toChar(), false))) {
                    if (!forward && line != startLine) line++
                    break
                }
                if (c == '.'.code || c == '!'.code || c == '?'.code) {
                    val pl = line; val pc = col
                    var r: Int
                    var c2: Int
                    do {
                        r = incCursor()
                        if (r == -1) break
                        c2 = gchar()
                    } while (inSet(c2, ")]\"'"))
                    c2 = if (r == -1) -1 else gchar()
                    if (c2 == -1 || isWhite(c2) || c2 == 0) {
                        if (gchar() == 0) incCursor()
                        break
                    }
                    line = pl; col = pc
                }
                val r = if (forward) inclCursor() else declCursor()
                if (r == -1) {
                    if (n > 0) { line = sl; col = sc; return false }
                    noskip = true
                    break
                }
            }
        }
        while (!noskip && isWhite(gchar())) if (inclCursor() == -1) break
    }
    return true
}

// ---- brackets ------------------------------------------------------------------------------------------------------

/** Finds the bracket matching the one at (l, c). Returns null when there is none. */
internal fun Engine.findMatchingBracket(l: Int, c: Int): Pos? {
    val t = lineText(l)
    if (c >= t.length) return null
    val ch = t[c]
    var open = 0.toChar(); var close = 0.toChar(); var forward = true
    for (pair in options.matchpairs.split(',')) {
        if (pair.length == 3 && pair[1] == ':') {
            if (pair[0] == ch) { open = pair[0]; close = pair[2]; forward = true }
            else if (pair[2] == ch) { open = pair[0]; close = pair[2]; forward = false }
        }
    }
    if (open == 0.toChar()) return null
    return scanBracket(l, c, open, close, forward, 1)
}

/** Scans from (l, c) (exclusive) for the bracket that brings the nesting depth [depth] to zero. */
internal fun Engine.scanBracket(l: Int, c: Int, open: Char, close: Char, forward: Boolean, depth: Int): Pos? {
    var d = depth
    var ln = l
    var t = lineText(ln)
    var i = c
    var steps = 0
    if (forward) {
        while (true) {
            i++
            while (i >= t.length) {
                ln++
                if (ln > lastLine) return null
                t = lineText(ln); i = 0
                tick()
            }
            val ch = t[i]
            if (ch == open) d++ else if (ch == close) { d--; if (d == 0) return Pos(ln, i) }
        }
    } else {
        while (true) {
            i--
            while (i < 0) {
                ln--
                if (ln < 0) return null
                t = lineText(ln); i = t.length - 1
                tick()
            }
            val ch = t[i]
            if (ch == close) d++ else if (ch == open) { d--; if (d == 0) return Pos(ln, i) }
        }
    }
}

/**
 * The double quote count of a long line as `%` needs it: the count before every scan position, kept as checkpoints.
 * (The scan skips the character behind a backslash, so not every column is a scan position.)
 */
internal class QuoteIndex(val line: String) {
    private val STEP = TextUtil.LONG_STEP
    private val pos: IntArray
    private val cnt: IntArray
    val total: Int

    private fun isQuote(t: String, i: Int): Boolean =
        t[i] == '"' && (i == 0 || t[i - 1] != '\'' || (if (i + 1 < t.length) t[i + 1] else 0.toChar()) != '\'')

    init {
        val n = line.length
        val k = n / STEP + 1
        pos = IntArray(k); cnt = IntArray(k)
        var q = -1; var i = 0; var next = 0
        while (i < n) {
            while (next < k && i >= next * STEP) { pos[next] = i; cnt[next] = q; next++ }
            if (isQuote(line, i)) q++
            if (line[i] == '\\' && i + 1 < n) i++
            i++
        }
        while (next < k) { pos[next] = n; cnt[next] = q; next++ }
        total = q
    }

    /** The count before scan position [target], or Int.MIN_VALUE when the scan does not stop there. */
    fun at(t: String, target: Int): Int {
        if (target < 0 || target >= t.length) return Int.MIN_VALUE
        var k = target / STEP
        if (pos[k] > target) k--
        var i = pos[k]; var q = cnt[k]
        while (i < target) {
            if (isQuote(t, i)) q++
            if (t[i] == '\\' && i + 1 < t.length) i++
            i++
        }
        return if (i == target) q else Int.MIN_VALUE
    }
}

private fun Engine.quoteIndex(t: String): QuoteIndex {
    val c = quoteCache
    if (c != null && c.line === t) return c
    return QuoteIndex(t).also { quoteCache = it }
}

private fun Engine.percentMatch(): Boolean {
    val m = findMatchLimit() ?: return false
    line = m.line; col = m.col
    return true
}

/**
 * Vim's findmatchlimit() for `%`: the match of the bracket under or after the cursor (skipping brackets in strings
 * and escaped ones), the other end of a C comment, or the matching #if / #else / #endif.
 */
private fun Engine.findMatchLimit(): Pos? {
    var ln = line
    var linep = lineText(ln)
    var pc = col
    val cpo = options.cpoptions
    val cpoMatch = cpo.contains('%')
    val cpoBsl = cpo.contains('M')
    var initc = 0.toChar(); var findc = 0.toChar()
    var backwards = false
    var commentDir = 0
    var hashDir = 0
    var matchEscaped = 0
    val pairs = options.matchpairs.split(',').filter { it.length == 3 && it[1] == ':' }
    fun mps(ch: Char): Boolean {
        for (p in pairs) {
            if (p[0] == ch) { initc = p[0]; findc = p[2]; backwards = false; return true }
            if (p[2] == ch) { initc = p[2]; findc = p[0]; backwards = true; return true }
        }
        return false
    }
    fun at(i: Int): Char = if (i >= 0 && i < linep.length) linep[i] else 0.toChar()
    val fnb = TextUtil.firstNonBlank(linep)
    if (!cpoMatch && at(fnb) == '#' && pc <= fnb) {
        val rest = linep.substring(fnb + 1).trimStart(' ', '\t')
        if (rest.startsWith("if") || rest.startsWith("endif") || rest.startsWith("el")) hashDir = 1
    } else if (!cpoMatch && at(pc) == '/') {
        if (at(pc + 1) == '*') { commentDir = 1; pc++ }
        else if (pc > 0 && at(pc - 1) == '*') { commentDir = -1; pc-- }
    } else if (!cpoMatch && at(pc) == '*') {
        if (at(pc + 1) == '/') commentDir = -1
        else if (pc > 0 && at(pc - 1) == '/') commentDir = 1
    }
    if (commentDir == 0 && hashDir == 0) {
        // the bracket under or after the cursor
        if (pc >= linep.length && pc > 0) pc = TextUtil.prevCol(linep, linep.length)
        var found = false
        while (pc < linep.length) {
            if (mps(linep[pc])) { found = true; break }
            pc += TextUtil.charLen(linep, pc)
        }
        if (!found) {
            // no bracket in the line: maybe "  #if"
            if (!cpoMatch && at(fnb) == '#') hashDir = 1 else return null
        } else if (!cpoBsl) {
            var bs = 0
            var c = pc
            while (c > 0 && linep[c - 1] == '\\') { bs++; c-- }
            matchEscaped = bs and 1
        }
    }
    if (hashDir != 0) {
        // matching #if, #else, #elif or #endif; the motion is linewise
        mt.linewise = true
        val rest = linep.substring(minOf(linep.length, fnb + 1)).trimStart(' ', '\t')
        hashDir = if (rest.startsWith("if") || rest.startsWith("el")) 1 else if (rest.startsWith("endif")) -1 else return null
        var count = 0
        while (true) {
            if (hashDir > 0) { if (ln >= lastLine) break } else if (ln <= 0) break
            ln += hashDir
            val t = lineText(ln)
            val f = TextUtil.firstNonBlank(t)
            if (f >= t.length || t[f] != '#') continue
            val r = t.substring(f + 1).trimStart(' ', '\t')
            if (hashDir > 0) {
                if (r.startsWith("if")) count++
                else if (r.startsWith("el")) { if (count == 0) return Pos(ln, f) }
                else if (r.startsWith("endif")) { if (count == 0) return Pos(ln, f); count-- }
            } else {
                if (r.startsWith("if")) { if (count == 0) return Pos(ln, f); count-- }
                else if (r.startsWith("endif")) count++
            }
        }
        return null
    }
    if (commentDir < 0) backwards = true
    if (commentDir > 0) backwards = false
    var count = 0
    var doQuotes = -1
    var startInQuotes = -1 // MAYBE
    var inquote = false
    var matchPos: Pos? = null
    var steps = 0
    while (true) {
        tick()
        // go to the next position
        if (backwards) {
            if (pc == 0) {
                if (ln == 0) break
                ln--
                linep = lineText(ln)
                pc = linep.length
                doQuotes = -1
            } else pc = TextUtil.prevCol(linep, pc)
        } else {
            if (pc >= linep.length) {
                if (ln >= lastLine) break
                ln++
                linep = lineText(ln)
                pc = 0
                doQuotes = -1
            } else pc += TextUtil.charLen(linep, pc)
        }
        if (commentDir != 0) {
            // comments do not nest; quotes in them are ignored
            if (commentDir > 0) {
                if (at(pc) == '*' && at(pc + 1) == '/') return Pos(ln, pc + 1)
            } else {
                if (pc == 0) continue
                if (linep[pc - 1] == '/' && at(pc) == '*' && (pc == 1 || linep[pc - 2] != '*')) { count++; matchPos = Pos(ln, pc - 1) }
                else if (linep[pc - 1] == '*' && at(pc) == '/') {
                    if (count > 0) return matchPos
                    if (pc > 1 && linep[pc - 2] == '/') return Pos(ln, pc - 2)
                    return null
                }
            }
            continue
        }
        // quote processing: is the starting position inside quotes?
        var atStart: Int
        if (cpoMatch) doQuotes = 0
        else if (doQuotes == -1) {
            atStart = doQuotes
            val target = pc + (if (backwards) 1 else 0)
            val q: Int
            if (linep.length >= TextUtil.LONG_LINE) {
                // a long line: the quotes are counted once and remembered with checkpoints
                val qi = quoteIndex(linep)
                q = qi.total
                val a = qi.at(linep, target)
                if (a != Int.MIN_VALUE) atStart = a and 1
            } else {
                var qq = -1
                var i = 0
                while (i < linep.length) {
                    if (i == target) atStart = qq and 1
                    if (linep[i] == '"' && (i == 0 || linep[i - 1] != '\'' || at(i + 1) != '\'')) qq++
                    if (linep[i] == '\\' && i + 1 < linep.length) i++
                    i++
                }
                q = qq
            }
            doQuotes = q and 1 // 1 with an even number of quotes
            if (doQuotes == 0) {
                inquote = false
                if (linep.isNotEmpty() && linep[linep.length - 1] == '\\') {
                    doQuotes = 1
                    if (startInQuotes == -1) { inquote = atStart != 0; if (inquote) startInQuotes = 1 } else if (backwards) inquote = true
                }
                if (ln > 0) {
                    val prev = lineText(ln - 1)
                    if (prev.isNotEmpty() && prev[prev.length - 1] == '\\') {
                        doQuotes = 1
                        if (startInQuotes == -1) { inquote = atStart != 0; if (inquote) startInQuotes = 1 } else if (!backwards) inquote = true
                    }
                }
            }
        }
        if (startInQuotes == -1) startInQuotes = 0
        val c = at(pc)
        when (c) {
            0.toChar() -> {
                // at the end of a line without a trailing backslash a string ends
                if (pc == 0 || linep[pc - 1] != '\\') { inquote = false; startInQuotes = 0 }
            }
            '"' -> {
                // a quote preceded by an odd number of backslashes is ignored
                if (doQuotes != 0) {
                    var k = pc - 1
                    while (k >= 0 && linep[k] == '\\') k--
                    if (((pc - 1 - k) and 1) == 0) { inquote = !inquote; startInQuotes = 0 }
                }
            }
            else -> {
                var skipped = false
                if (c == '\'' && !cpoMatch && initc != '\'' && findc != '\'') {
                    // skip things in single quotes: 'x' or '\x'
                    if (backwards) {
                        if (pc > 1) {
                            if (linep[pc - 2] == '\'') { pc -= 2; skipped = true }
                            else if (linep[pc - 2] == '\\' && pc > 2 && linep[pc - 3] == '\'') { pc -= 3; skipped = true }
                        }
                    } else if (pc + 1 < linep.length) {
                        if (linep[pc + 1] == '\\' && pc + 3 < linep.length && linep[pc + 3] == '\'') { pc += 3; skipped = true }
                        else if (at(pc + 2) == '\'') { pc += 2; skipped = true }
                    }
                }
                // a match outside of quotes, or inside quotes that start at the cursor position
                if (!skipped && (!inquote || startInQuotes == 1) && (c == initc || c == findc)) {
                    var bs = 0
                    if (!cpoBsl) { var k = pc; while (k > 0 && linep[k - 1] == '\\') { bs++; k-- } }
                    if (cpoBsl || (bs and 1) == matchEscaped) {
                        if (c == initc) count++
                        else { if (count == 0) return Pos(ln, pc); count-- }
                    }
                }
            }
        }
    }
    if (commentDir < 0 && count > 0) return matchPos
    return null
}

private fun Engine.unmatched(count: Int, open: Char, close: Char, forward: Boolean): Boolean {
    var l = line; var c = col
    repeat(count) {
        val p = scanBracket(l, c, open, close, forward, 1) ?: return false
        l = p.line; c = p.col
    }
    line = l; col = c
    return true
}

// ---- f/t -----------------------------------------------------------------------------------------------------------

internal fun Engine.findChar(count: Int, cp: Int, forward: Boolean, till: Boolean, repeat: Boolean, st: MotionState): Boolean {
    val t = curText()
    var idx = col
    var n = count
    if (repeat && till && n == 1 && !options.cpoptions.contains(';')) {
        // ';' after 't' would not move: skip the adjacent match
        if (forward) { if (idx + 1 < t.length && t.codePointAt(idx + TextUtil.charLen(t, idx)) == cp) idx += TextUtil.charLen(t, idx) }
        else { if (idx > 0 && t.codePointAt(TextUtil.prevCol(t, idx)) == cp) idx = TextUtil.prevCol(t, idx) }
    }
    while (n-- > 0) {
        idx = if (forward) { if (idx + 1 > t.length) -1 else t.indexOf(String(Character.toChars(cp)), idx + (if (idx < t.length) TextUtil.charLen(t, idx) else 1)) }
        else { if (idx <= 0) -1 else t.lastIndexOf(String(Character.toChars(cp)), idx - 1) }
        if (idx < 0) return false
    }
    if (till) idx = if (forward) TextUtil.prevCol(t, idx) else idx + TextUtil.charLen(t, idx)
    col = idx
    st.inclusive = forward
    return true
}

// ---- screen line helpers -------------------------------------------------------------------------------------------

private fun Engine.screenWidth(): Int = if (options.wrap && viewport.width > 0) viewport.width else Int.MAX_VALUE / 4

private fun Engine.screenLineMove(count: Int, down: Boolean): Boolean {
    val w = screenWidth()
    if (w >= Int.MAX_VALUE / 4) {
        if (down) { if (line >= lastLine) return false; line = minOf(lastLine, line + count) }
        else { if (line <= 0) return false; line = maxOf(0, line - count) }
        applyCurswant()
        return true
    }
    var v = TextUtil.vcol(curText(), col, ts)
    val wantInRow = if (curswant == MAXCOL) w - 1 else curswant % w
    var row = v / w
    var moved = false
    var n = count
    while (n-- > 0) {
        if (down) {
            val rows = maxOf(1, (TextUtil.displayWidth(curText(), ts) + w - 1) / w)
            if (row < rows - 1) row++
            else if (line < lastLine) { line++; row = 0 }
            else break
        } else {
            if (row > 0) row--
            else if (line > 0) { line--; row = maxOf(1, (TextUtil.displayWidth(curText(), ts) + w - 1) / w) - 1 }
            else break
        }
        moved = true
    }
    if (!moved) return false
    v = row * w + wantInRow
    val t = curText()
    col = minOf(TextUtil.colAtVcol(t, v, ts), maxCol(t))
    if (curswant != MAXCOL) curswant = v
    return true
}

// ---- the motion table ----------------------------------------------------------------------------------------------

internal object Motions {
    private fun whichwrap(e: Engine, c: Char) = e.options.whichwrap.split(',').contains(c.toString())

    private fun left(wrapFlag: Char) = Motion { count, _ ->
        var n = count
        var moved = false
        while (n-- > 0) {
            if (col > 0) { col = TextUtil.prevCol(curText(), col); moved = true }
            else if (whichwrap(this, wrapFlag) && line > 0) {
                line--
                val t = curText()
                col = maxCol(t)
                if (mt.opActive && (mt.op == 'd' || mt.op == 'c') && t.isNotEmpty()) col = t.length
                moved = true
            } else break
        }
        // with an operator pending a failed move is not an error: the operator gets an empty region
        moved || mt.opActive
    }

    private fun right(wrapFlag: Char) = Motion { count, _ ->
        var n = count
        var ok = true
        while (n > 0) {
            val t = curText()
            val pastOk = options.veOnemore || (mode.isVisual && options.selection != "old")
            val canRight = col < t.length && (col + TextUtil.charLen(t, col) < t.length || pastOk)
            if (canRight) col += TextUtil.charLen(t, col)
            else {
                if (whichwrap(this, wrapFlag) && line < lastLine) {
                    if (mt.opActive && !mt.inclusive && col >= t.length) mt.inclusive = true
                    else { line++; col = 0; mt.inclusive = false }
                    n--
                    continue
                }
                if (!mt.opActive) { if (n == count) ok = false }
                else if (t.isNotEmpty()) mt.inclusive = true
                break
            }
            n--
        }
        ok
    }

    val H_LEFT = left('h'); val BS_LEFT = left('b'); val ARROW_LEFT = left('<')
    val L_RIGHT = right('l'); val SPACE_RIGHT = right('s'); val ARROW_RIGHT = right('>')

    val DOWN = Motion(linewise = true) { count, _ ->
        if (line >= lastLine) false else { line = minOf(lastLine, line + count); applyCurswant(); keepCurswant = true; true }
    }
    val UP = Motion(linewise = true) { count, _ ->
        if (line <= 0) false else { line = maxOf(0, line - count); applyCurswant(); keepCurswant = true; true }
    }
    val ZERO = Motion { _, _ -> col = 0; true }
    val CARET = Motion { _, _ -> gotoFirstNonBlank(); true }
    val DOLLAR = Motion(inclusive = true) { count, _ ->
        curswant = MAXCOL; keepCurswant = true // also when the count is too big
        if (count - 1 > lastLine - line) false else {
            line += count - 1
            val t = curText()
            col = if (mode.isVisual && options.selection != "old") t.length else maxCol(t)
            if (mt.opActive) col = if (t.isEmpty()) 0 else TextUtil.prevCol(t, t.length)
            true
        }
    }
    val G_UNDERSCORE = Motion(inclusive = true, selAdj = true) { count, _ ->
        if (count - 1 > lastLine - line) false else {
            line += count - 1
            val t = curText()
            var c = t.length - 1
            while (c > 0 && TextUtil.isBlank(t[c])) c--
            col = maxOf(0, c)
            true
        }
    }
    val BAR = Motion { count, _ ->
        val t = curText()
        col = minOf(TextUtil.colAtVcol(t, count - 1, ts), maxCol(t))
        curswant = count - 1; keepCurswant = true
        true
    }
    val PLUS = Motion(linewise = true) { count, _ ->
        if (line >= lastLine) false else { line = minOf(lastLine, line + count); gotoFirstNonBlank(); true }
    }
    val MINUS = Motion(linewise = true) { count, _ ->
        if (line <= 0) false else { line = maxOf(0, line - count); gotoFirstNonBlank(); true }
    }
    val UNDERSCORE = Motion(linewise = true) { count, _ ->
        if (count > 1 && line >= lastLine) false else {
            val l = minOf(lastLine, line + count - 1)
            // as the target of a yank the cursor column stays
            if (mt.opActive && mt.op == 'y') { if (l != line) { line = l; applyCurswant() } } else { line = l; gotoFirstNonBlank() }
            true
        }
    }

    private fun Engine.afterLineJump() {
        if (options.startofline) gotoFirstNonBlank() else { applyCurswant(); keepCurswant = true }
    }

    val BIG_G = Motion(linewise = true, jump = true) { count, has ->
        line = if (has) minOf(count - 1, lastLine) else lastLine
        afterLineJump(); true
    }
    val GG = Motion(linewise = true, jump = true) { count, has ->
        line = if (has) minOf(count - 1, lastLine) else 0
        afterLineJump(); true
    }
    val PERCENT = Motion(inclusive = true, jump = true, reg1 = true, selAdj = true) { count, has ->
        if (has) {
            if (count > 100) false else {
                line = ((count.toLong() * buffer.lineCount + 99) / 100).toInt().coerceIn(1, buffer.lineCount) - 1
                mt.linewise = true
                afterLineJump(); true
            }
        } else percentMatch()
    }

    private fun word(big: Boolean) = Motion { count, _ ->
        if (mt.opActive && mt.op == 'c' && cls(true) != 0) {
            mt.inclusive = true
            endWord(count, big, true, false)
            true
        } else {
            mt.keepPos = true
            val ok = fwdWord(count, big, mt.opActive)
            ok || mt.opActive
        }
    }
    val W = word(false); val BIG_W = word(true)
    val B = Motion { count, _ -> mt.keepPos = true; bckWord(count, false, false) }
    val BIG_B = Motion { count, _ -> mt.keepPos = true; bckWord(count, true, false) }
    val E = Motion(inclusive = true, selAdj = true) { count, _ -> mt.keepPos = true; endWord(count, false, false, false) }
    val BIG_E = Motion(inclusive = true, selAdj = true) { count, _ -> mt.keepPos = true; endWord(count, true, false, false) }
    val GE = Motion(inclusive = true) { count, _ -> mt.keepPos = true; bckEndWord(count, false, false) }
    val BIG_GE = Motion(inclusive = true) { count, _ -> mt.keepPos = true; bckEndWord(count, true, false) }

    val PARA_FWD = Motion(jump = true, reg1 = true) { count, _ -> findParagraph(true, count, 0.toChar(), false, mt) }
    val PARA_BACK = Motion(jump = true, reg1 = true) { count, _ -> findParagraph(false, count, 0.toChar(), false, mt) }
    val SENT_FWD = Motion(jump = true, reg1 = true) { count, _ -> findSentence(true, count) }
    val SENT_BACK = Motion(jump = true, reg1 = true) { count, _ -> findSentence(false, count) }

    fun section(forward: Boolean, what: Char) = Motion(jump = true) { count, _ ->
        val ok = findParagraph(forward, count, what, mt.opActive && forward && what == '{', mt)
        if (ok && !mt.opActive) gotoFirstNonBlank()
        ok
    }

    fun find(cp: Int, forward: Boolean, till: Boolean) = Motion(selAdj = true, isFind = true) { count, _ ->
        shared.lastFindChar = cp; shared.lastFindForward = forward; shared.lastFindTill = till
        findChar(count, cp, forward, till, false, mt)
    }
    val SEMICOLON = Motion(selAdj = true, isFind = true) { count, _ ->
        if (shared.lastFindChar == 0) false else findChar(count, shared.lastFindChar, shared.lastFindForward, shared.lastFindTill, true, mt)
    }
    val COMMA = Motion(selAdj = true, isFind = true) { count, _ ->
        if (shared.lastFindChar == 0) false else findChar(count, shared.lastFindChar, !shared.lastFindForward, shared.lastFindTill, true, mt)
    }

    fun unmatchedBracket(open: Char, close: Char, forward: Boolean) = Motion(jump = true) { count, _ ->
        mt.inclusive = false
        unmatched(count, open, close, forward)
    }

    val BIG_H = Motion(linewise = true, jump = true) { count, _ ->
        val top = viewport.topLine.coerceIn(0, lastLine)
        val bottom = bottomLineFor(top)
        val so = minOf(options.scrolloff, (winHeight - 1) / 2)
        var l = top + count - 1
        if (top > 0) l = maxOf(l, top + so)
        line = l.coerceIn(top, bottom)
        afterLineJump(); true
    }
    val BIG_L = Motion(linewise = true, jump = true) { count, _ ->
        val top = viewport.topLine.coerceIn(0, lastLine)
        val bottom = bottomLineFor(top)
        val so = minOf(options.scrolloff, (winHeight - 1) / 2)
        var l = bottom - (count - 1)
        if (bottom < lastLine) l = minOf(l, bottom - so)
        line = l.coerceIn(top, bottom)
        afterLineJump(); true
    }
    val BIG_M = Motion(linewise = true, jump = true) { _, _ ->
        val top = viewport.topLine.coerceIn(0, lastLine)
        val bottom = bottomLineFor(top)
        var rows = 0
        for (l in top..bottom) rows += rowsOf(l)
        rows = minOf(rows, winHeight)
        val half = (rows - 1) / 2
        var l = top
        var used = 0
        while (l < bottom && used + rowsOf(l) <= half) { used += rowsOf(l); l++ }
        line = l
        afterLineJump(); true
    }

    fun mark(name: Char, linewise: Boolean) = Motion(linewise = linewise, jump = true, reg1 = !linewise) { _, _ ->
        val p = getMark(name) ?: throw VimError("E20: Mark not set")
        if (p.line > lastLine) throw VimError("E20: Mark not set")
        line = p.line
        if (linewise) gotoFirstNonBlank() else { col = p.col; clampCursorForMotion() }
        true
    }

    val GJ = Motion { count, _ -> keepCurswant = true; screenLineMove(count, true) }
    val GK = Motion { count, _ -> keepCurswant = true; screenLineMove(count, false) }
    val G0 = Motion { _, _ ->
        val w = if (options.wrap && viewport.width > 0) viewport.width else 0
        if (w == 0) col = 0 else { val t = curText(); val v = TextUtil.vcol(t, col, ts); col = TextUtil.colAtVcol(t, v / w * w, ts) }
        true
    }
    val G_CARET = Motion { _, _ ->
        val w = if (options.wrap && viewport.width > 0) viewport.width else 0
        val t = curText()
        if (w == 0) gotoFirstNonBlank() else {
            val v = TextUtil.vcol(t, col, ts)
            var c = TextUtil.colAtVcol(t, v / w * w, ts)
            while (c < t.length - 1 && TextUtil.isBlank(t[c])) c++
            col = minOf(c, maxCol(t))
        }
        true
    }
    val G_DOLLAR = Motion(inclusive = true) { count, _ ->
        val w = if (options.wrap && viewport.width > 0) viewport.width else 0
        if (w == 0) {
            if (count - 1 > lastLine - line) false else { line += count - 1; col = maxCol(curText()); curswant = MAXCOL; keepCurswant = true; true }
        } else {
            var ok = true
            if (count > 1) ok = screenLineMove(count - 1, true)
            val t = curText()
            val v = TextUtil.vcol(t, col, ts)
            val target = v / w * w + w - 1
            col = minOf(TextUtil.colAtVcol(t, target, ts), maxCol(t))
            curswant = target; keepCurswant = true
            ok
        }
    }
    val GM = Motion { _, _ ->
        val w = if (viewport.width > 0) viewport.width else 80
        val t = curText()
        val v = TextUtil.vcol(t, col, ts)
        val base = if (options.wrap) v / w * w else 0
        col = minOf(TextUtil.colAtVcol(t, base + w / 2, ts), maxCol(t))
        true
    }
    val G_BIG_M = Motion { count, has ->
        val t = curText()
        val dw = TextUtil.displayWidth(t, ts)
        val target = if (has) dw * minOf(count, 100) / 100 else dw / 2
        col = minOf(TextUtil.colAtVcol(t, target, ts), maxCol(t))
        true
    }
    val GO = Motion(jump = true) { count, _ ->
        var remaining = count - 1
        var l = 0
        var found = false
        while (l <= lastLine) {
            val t = lineText(l)
            var bytes = 0
            for (ch in t) bytes += if (ch.code < 0x80) 1 else if (ch.code < 0x800) 2 else if (Character.isSurrogate(ch)) 2 else 3
            if (remaining <= bytes) {
                var c = 0
                var b = 0
                while (c < t.length) {
                    val ch = t[c]
                    val w = if (ch.code < 0x80) 1 else if (ch.code < 0x800) 2 else if (Character.isSurrogate(ch)) 2 else 3
                    if (b + w > remaining) break
                    b += w; c++
                }
                line = l; col = minOf(c, maxCol(t)); found = true
                break
            }
            remaining -= bytes + 1
            l++
        }
        if (!found) { line = lastLine; col = maxCol(curText()) }
        true
    }
}

internal fun Engine.clampCursorForMotion() {
    val t = curText()
    if (col > t.length) col = t.length
    if (!mt.opActive) { val m = maxCol(t); if (col > m) col = m }
}

/** Reads the rest of a motion command starting with key [k]. Returns null when [k] does not start a motion. */
internal fun Engine.parseMotion(k: Key): Motion? {
    if (!k.isChar) {
        return when (k.base) {
            Key.LEFT.code -> if (k.mods and Key.SHIFT != 0) Motions.B else if (k.mods and Key.CTRL != 0) Motions.BIG_B else Motions.ARROW_LEFT
            Key.RIGHT.code -> if (k.mods and Key.SHIFT != 0) Motions.W else if (k.mods and Key.CTRL != 0) Motions.BIG_W else Motions.ARROW_RIGHT
            Key.UP.code -> if (k.mods and Key.SHIFT != 0) null else Motions.UP
            Key.DOWN.code -> if (k.mods and Key.SHIFT != 0) null else Motions.DOWN
            Key.BS.code -> Motions.BS_LEFT
            Key.HOME.code -> if (k.mods and Key.CTRL != 0) Motions.GG else Motions.ZERO
            Key.END.code -> if (k.mods and Key.CTRL != 0) Motion(linewise = true, jump = true, inclusive = true) { c, h ->
                line = if (h) minOf(c - 1, lastLine) else lastLine
                col = maxCol(curText()); curswant = MAXCOL; keepCurswant = true; true
            } else Motions.DOLLAR
            else -> null
        }
    }
    return when (k.code) {
        'h'.code -> Motions.H_LEFT
        8 -> Motions.BS_LEFT
        'l'.code -> Motions.L_RIGHT
        ' '.code -> Motions.SPACE_RIGHT
        'j'.code, 10, 14 -> Motions.DOWN
        'k'.code, 16 -> Motions.UP
        '0'.code -> Motions.ZERO
        '^'.code -> Motions.CARET
        '$'.code -> Motions.DOLLAR
        '|'.code -> Motions.BAR
        '+'.code, 13 -> Motions.PLUS
        '-'.code -> Motions.MINUS
        '_'.code -> Motions.UNDERSCORE
        'G'.code -> Motions.BIG_G
        '%'.code -> Motions.PERCENT
        'w'.code -> Motions.W
        'W'.code -> Motions.BIG_W
        'b'.code -> Motions.B
        'B'.code -> Motions.BIG_B
        'e'.code -> Motions.E
        'E'.code -> Motions.BIG_E
        '}'.code -> Motions.PARA_FWD
        '{'.code -> Motions.PARA_BACK
        ')'.code -> Motions.SENT_FWD
        '('.code -> Motions.SENT_BACK
        ';'.code -> Motions.SEMICOLON
        ','.code -> Motions.COMMA
        'H'.code -> Motions.BIG_H
        'L'.code -> Motions.BIG_L
        'M'.code -> Motions.BIG_M
        'f'.code, 'F'.code, 't'.code, 'T'.code -> {
            val a = next()
            if (!a.isChar || a == Key.ESC) throw Beep
            Motions.find(a.code, k.ch == 'f' || k.ch == 't', k.ch == 't' || k.ch == 'T')
        }
        '\''.code, '`'.code -> {
            val a = next()
            if (!a.isChar || a == Key.ESC) throw Beep
            Motions.mark(a.ch, k.ch == '\'')
        }
        '/'.code -> Motion(search = '/', jump = true, reg1 = true) { _, _ -> false }
        '?'.code -> Motion(search = '?', jump = true, reg1 = true) { _, _ -> false }
        'n'.code -> Motion(jump = true, reg1 = true) { count, _ -> searchNext(count, false) }
        'N'.code -> Motion(jump = true, reg1 = true) { count, _ -> searchNext(count, true) }
        '*'.code -> Motion(jump = true, reg1 = true) { count, _ -> searchWord(count, true, true) }
        '#'.code -> Motion(jump = true, reg1 = true) { count, _ -> searchWord(count, false, true) }
        '['.code, ']'.code -> bracketMotion(k, next())
        'g'.code -> {
            val a = next()
            parseGMotion(a)
        }
        else -> null
    }
}

internal fun Engine.bracketMotion(k: Key, a: Key): Motion? {
    val fwd = k.ch == ']'
    return when {
        a.isCh('[') -> Motions.section(fwd, if (fwd) '}' else '{')
        a.isCh(']') -> Motions.section(fwd, if (fwd) '{' else '}')
        a.isCh('(') && !fwd -> Motions.unmatchedBracket('(', ')', false)
        a.isCh('{') && !fwd -> Motions.unmatchedBracket('{', '}', false)
        a.isCh(')') && fwd -> Motions.unmatchedBracket('(', ')', true)
        a.isCh('}') && fwd -> Motions.unmatchedBracket('{', '}', true)
        a.isCh('\'') -> Motion(linewise = true) { count, _ -> nextMark(count, fwd, true) }
        a.isCh('`') -> Motion { count, _ -> nextMark(count, fwd, false) }
        else -> null
    }
}

internal fun Engine.parseGMotion(a: Key): Motion? {
    if (!a.isChar) {
        return when (a.base) {
            Key.DOWN.code -> Motions.GJ
            Key.UP.code -> Motions.GK
            Key.HOME.code -> Motions.G0
            Key.END.code -> Motions.G_DOLLAR
            else -> null
        }
    }
    return when (a.ch) {
        'g' -> Motions.GG
        'e' -> Motions.GE
        'E' -> Motions.BIG_GE
        'j' -> Motions.GJ
        'k' -> Motions.GK
        '0' -> Motions.G0
        '^' -> Motions.G_CARET
        '$' -> Motions.G_DOLLAR
        '_' -> Motions.G_UNDERSCORE
        'm' -> Motions.GM
        'M' -> Motions.G_BIG_M
        'o' -> Motions.GO
        '*' -> Motion(jump = true, reg1 = true) { count, _ -> searchWord(count, true, false) }
        '#' -> Motion(jump = true, reg1 = true) { count, _ -> searchWord(count, false, false) }
        '\'', '`' -> {
            val b = next()
            if (!b.isChar) throw Beep
            val m = Motions.mark(b.ch, a.ch == '\'')
            Motion(linewise = m.linewise, inclusive = false, jump = false, run = m.run)
        }
        'n', 'N' -> Motion(inclusive = true) { count, _ -> selectMatch(count, a.ch == 'n') }
        'd', 'D' -> Motion(jump = true) { _, _ -> gotoDeclaration(a.ch == 'D') }
        else -> null
    }
}

private fun Engine.nextMark(count: Int, forward: Boolean, linewise: Boolean): Boolean {
    var l = line; var c = col
    repeat(count) {
        var best: Pos? = null
        for ((name, m) in marks) {
            if (name !in 'a'..'z') continue
            val p = Pos(m.line, markCol(m))
            val after = if (linewise) p.line > l else p > Pos(l, c)
            val before = if (linewise) p.line < l else p < Pos(l, c)
            if (forward && after && (best == null || p < best!!)) best = p
            if (!forward && before && (best == null || p > best!!)) best = p
        }
        val b = best ?: return@repeat
        l = b.line; c = b.col
    }
    if (l == line && c == col) return false
    line = l
    if (linewise) gotoFirstNonBlank() else { col = c; clampCursorForMotion() }
    return true
}

private fun Engine.gotoDeclaration(global: Boolean): Boolean {
    val w = wordUnderCursor() ?: return false
    val isKw = w.isNotEmpty() && charClass(w.codePointAt(0), false) >= 2
    val pat = if (isKw) "\\V\\<" + w.replace("\\", "\\\\") + "\\>" else "\\V" + w.replace("\\", "\\\\")
    setSearchPattern(pat, true, "")
    val save = Pos(line, col)
    if (global) { line = 0; col = 0 }
    else {
        // start of the current function: previous '{' in the first column, else top
        var l = line
        while (l > 0 && !lineText(l).startsWith("{")) l--
        if (l > 0) { var p = l; while (p > 0 && lineText(p - 1).isNotEmpty()) p--; l = p }
        line = l; col = 0
    }
    val re = compileSearch(pat, false)
    val m = findMatch(re, Pos(line, col), true, true, wrap = false)
    if (m == null || Pos(m.startLine, m.startCol) > save) { line = save.line; col = save.col; return true }
    line = m.startLine; col = m.startCol
    return true
}
