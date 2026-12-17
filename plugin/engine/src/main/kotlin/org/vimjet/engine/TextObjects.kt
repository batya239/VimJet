package org.vimjet.engine

/**
 * Text objects (`iw`, `a(`, `ip`, ...). On success the cursor is at the end of the object and `mt.start` at its
 * start (in Visual mode the Visual start is moved instead); `mt.inclusive` / `mt.linewise` describe the range.
 */
internal fun Engine.textObject(include: Boolean, obj: Char, count: Int): Boolean {
    mt.inclusive = true
    mt.linewise = false
    mt.start = null
    return when (obj) {
        'w' -> wordObject(count, include, false)
        'W' -> wordObject(count, include, true)
        's' -> sentenceObject(count, include)
        'p' -> paragraphObject(count, include)
        '(', ')', 'b' -> blockObject(count, include, '(', ')')
        '[', ']' -> blockObject(count, include, '[', ']')
        '{', '}', 'B' -> blockObject(count, include, '{', '}')
        '<', '>' -> blockObject(count, include, '<', '>')
        '"', '\'', '`' -> quoteObject(count, include, obj)
        't' -> tagObject(count, include)
        else -> throw Beep
    }
}

private fun Engine.hasSelection() = mode.isVisual && (visualLine != line || visualCol != col)

private fun Engine.setObjStart(l: Int, c: Int) {
    if (mode.isVisual) { visualLine = l; visualCol = c } else mt.start = Pos(l, c)
}

private fun Engine.backInLine(big: Boolean) {
    val sclass = cls(big)
    while (true) {
        if (col == 0) break
        decCursor()
        if (cls(big) != sclass) { incCursor(); break }
    }
}

private fun Engine.oneLeft(): Boolean {
    if (col == 0) return false
    col = TextUtil.prevCol(curText(), col)
    return true
}

private fun Engine.wordObject(countIn: Int, include: Boolean, big: Boolean): Boolean {
    var count = countIn
    var inclusive = true
    var includeWhite = false
    var startL = line; var startC = col
    if (!hasSelection()) {
        backInLine(big)
        startL = line; startC = col
        if ((cls(big) == 0) == include) {
            if (!endWord(1, big, true, true)) return false
        } else {
            fwdWord(1, big, true)
            if (col == 0) declCursor() else oneLeft()
            if (include) includeWhite = true
        }
        setObjStart(startL, startC)
        count--
    } else { startL = visualLine; startC = visualCol }
    while (count > 0) {
        inclusive = true
        if (mode.isVisual && Pos(line, col) < Pos(visualLine, visualCol)) {
            if (declCursor() == -1) return false
            if (include != (cls(big) != 0)) {
                if (!bckWord(1, big, true)) return false
            } else {
                if (!bckEndWord(1, big, true)) return false
                inclCursor()
            }
        } else {
            if (inclCursor() == -1) return false
            if (include != (cls(big) == 0)) {
                if (!fwdWord(1, big, true) && count > 1) return false
                if (!oneLeft()) inclusive = false
            } else {
                if (!endWord(1, big, true, true)) return false
            }
        }
        count--
    }
    if (includeWhite && (cls(big) != 0 || (col == 0 && !inclusive))) {
        val pl = line; val pc = col
        line = startL; col = startC
        if (oneLeft()) {
            backInLine(big)
            if (cls(big) == 0 && col > 0) setObjStart(line, col)
        }
        line = pl; col = pc
    }
    if (mode.isVisual) {
        if (options.selExclusive && inclusive && Pos(visualLine, visualCol) <= Pos(line, col)) incCursor()
        if (mode == Mode.VISUAL_LINE) mode = Mode.VISUAL
    } else mt.inclusive = inclusive
    return true
}

/** Vim's inindent(): only white space before the cursor (and, with [extra], before column [extra] past it). */
private fun Engine.inIndentUpTo(): Boolean {
    val t = curText()
    var i = 0
    while (i < t.length && TextUtil.isBlank(t[i])) i++
    return i >= col + 1 || (i >= t.length && col >= t.length)
}

/** Vim's current_block(): `i(`, `a{` and friends. */
private fun Engine.blockObject(countIn: Int, include: Boolean, open: Char, close: Char): Boolean {
    val oldPos = Pos(line, col)
    var oldStart = oldPos; var oldEnd = oldPos
    val visual = mode.isVisual
    var count = countIn
    if (!visual || (visualLine == line && visualCol == col)) {
        if (open == '{') while (inIndentUpTo()) { if (incCursor() != 0) break } // ignore indent
        val t = curText()
        if (col < t.length && t[col] == open) col++ // on the opening bracket: just behind it
    } else if (Pos(visualLine, visualCol) < Pos(line, col)) {
        oldStart = Pos(visualLine, visualCol)
        line = visualLine; col = visualCol
    } else oldEnd = Pos(visualLine, visualCol)
    // search backwards for the unclosed opening bracket; when there is none, forwards for the next block
    var pos: Pos? = scanBracket(line, col, open, close, false, 1)
    var start = oldPos
    if (pos != null) {
        while (count-- > 0) {
            pos = scanBracket(line, col, open, close, false, 1)
            if (pos == null) break
            line = pos.line; col = pos.col
            start = pos
        }
    } else {
        while (count-- > 0) {
            pos = scanBracket(line, col, close, open, true, 1)
            if (pos == null) break
            line = pos.line; col = pos.col
            start = pos
        }
    }
    var end: Pos? = if (pos == null) null else scanBracket(line, col, open, close, true, 1)
    if (pos == null || end == null) { line = oldPos.line; col = oldPos.col; return false }
    line = end.line; col = end.col
    var sol = false
    // exclude the brackets; when the closing one is only preceded by indent, skip that indent too
    while (!include) {
        val sl = line; val sc = col
        line = start.line; col = start.col
        inclCursor()
        start = Pos(line, col)
        line = sl; col = sc
        sol = col == 0
        declCursor()
        while (inIndentUpTo()) {
            sol = true
            if (declCursor() != 0) break
        }
        // in Visual mode, when there is nothing inside the block: fail
        if (start == end && visual) { line = oldPos.line; col = oldPos.col; return false }
        // in Visual mode, when the area is not bigger than what was selected: take the next block
        if (start >= oldStart && Pos(line, col) <= oldEnd && start != Pos(line, col) && visual) {
            line = oldStart.line; col = oldStart.col
            declCursor()
            val p2 = scanBracket(line, col, open, close, false, 1)
            if (p2 == null) { line = oldPos.line; col = oldPos.col; return false }
            start = p2
            line = p2.line; col = p2.col
            val e2 = scanBracket(line, col, open, close, true, 1)
            if (e2 == null) { line = oldPos.line; col = oldPos.col; return false }
            end = e2
            line = e2.line; col = e2.col
        } else break
    }
    if (visual) {
        if (options.selExclusive) incCursor()
        if (sol && col < buffer.lineLength(line)) incCursor() // include the line break
        visualLine = start.line; visualCol = start.col
        mode = Mode.VISUAL
    } else {
        mt.start = start
        mt.linewise = false
        mt.inclusive = false
        if (sol) inclCursor()
        else if (start <= Pos(line, col)) mt.inclusive = true
        else { line = start.line; col = start.col } // nothing between the brackets
    }
    return true
}

private fun Engine.quoteObject(count: Int, include: Boolean, q: Char): Boolean {
    val t = curText()
    val esc = (options.get("quoteescape") as String)
    fun nextQuote(from: Int): Int {
        var i = from
        while (i < t.length) {
            val c = t[i]
            if (esc.indexOf(c) >= 0 && i + 1 < t.length) { i += 2; continue }
            if (c == q) return i
            i++
        }
        return -1
    }
    fun prevQuote(from: Int): Int {
        var i = from
        while (i > 0) {
            i--
            var escaped = 0
            var k = i
            while (k > 0 && esc.indexOf(t[k - 1]) >= 0) { escaped++; k-- }
            if (t[i] == q && escaped % 2 == 0) return i
            if (escaped > 0 && t[i] == q) { i = k + 0; continue }
        }
        return -1
    }
    val c = col
    var start: Int
    var end: Int
    if (hasSelection() && visualLine == line) {
        // extend an existing selection to the enclosing/next pair
        val lo = minOf(visualCol, col)
        start = prevQuote(lo)
        if (start < 0) return false
        end = nextQuote(maxOf(visualCol, col) + 1)
        if (end < 0) return false
    } else if (c < t.length && t[c] == q) {
        var first = nextQuote(0)
        while (true) {
            if (first < 0) return false
            end = nextQuote(first + 1)
            if (end < 0) return false
            if (c in first..end) break
            first = nextQuote(end + 1)
        }
        start = first
    } else {
        start = prevQuote(c)
        if (start < 0) { start = nextQuote(c); if (start < 0) return false }
        end = nextQuote(start + 1)
        if (end < 0) return false
    }
    var s: Int; var e: Int
    if (include) {
        s = start; e = end
        while (e + 1 < t.length && TextUtil.isBlank(t[e + 1])) e++
        if (e == end) while (s > 0 && TextUtil.isBlank(t[s - 1])) s--
    } else if (count >= 2) { s = start; e = end }
    else {
        s = start + 1; e = end - 1
        if (e < s) {
            if (mode.isVisual) { visualCol = start; visualLine = line; col = end; return true }
            mt.start = Pos(line, end); col = end; mt.inclusive = false
            return true
        }
    }
    if (mode.isVisual) {
        visualLine = line; visualCol = s; col = e
        if (mode == Mode.VISUAL_LINE) mode = Mode.VISUAL
        if (options.selExclusive) col++
    } else { mt.start = Pos(line, s); col = e; mt.inclusive = true }
    return true
}

private fun Engine.isBlankLine(l: Int) = TextUtil.isWhiteLine(lineText(l))

private fun Engine.paragraphObject(count: Int, include: Boolean): Boolean {
    val sel = hasSelection() && Pos(line, col) >= Pos(visualLine, visualCol)
    var s = if (sel) visualLine else line
    var e = line
    val last = lastLine
    var n = count
    var first = !sel
    if (sel) {
        if (e >= last) return false
    }
    var white: Boolean
    if (first) {
        white = isBlankLine(line)
        while (s > 0 && isBlankLine(s - 1) == white) s--
    }
    while (n-- > 0) {
        if (!first) {
            if (e >= last) return false
            e++
        }
        white = isBlankLine(e)
        while (e < last && isBlankLine(e + 1) == white) e++
        if (include) {
            if (!white) {
                if (e < last && isBlankLine(e + 1)) { e++; while (e < last && isBlankLine(e + 1)) e++ }
                else if (first && n == 0) { while (s > 0 && isBlankLine(s - 1)) s-- }
                else if (first && e >= last && s > 0 && isBlankLine(s - 1)) { while (s > 0 && isBlankLine(s - 1)) s-- }
            } else {
                if (e >= last) return false
                e++
                while (e < last && !isBlankLine(e + 1)) e++
            }
        }
        first = false
    }
    if (mode.isVisual) {
        if (!sel) { visualLine = s; visualCol = 0 }
        line = e; col = 0
        mode = Mode.VISUAL_LINE
        curswant = 0; keepCurswant = true
    } else {
        mt.start = Pos(s, 0); line = e; col = 0
        mt.linewise = true
    }
    return true
}

private fun Engine.sentenceObject(count: Int, include: Boolean): Boolean {
    val cur = Pos(line, col)
    fun fwd(from: Pos): Pos {
        line = from.line; col = from.col
        if (!findSentence(true, 1)) { line = lastLine; col = buffer.lineLength(lastLine) }
        if (line == lastLine && col >= buffer.lineLength(line) - 0 && Pos(line, col) > from) { /* end of buffer */ }
        return Pos(line, col)
    }
    fun back(from: Pos): Pos {
        line = from.line; col = from.col
        findSentence(false, 1)
        return Pos(line, col)
    }
    fun textEnd(e: Pos, s: Pos): Pos {
        if (e.col == 0 && e.line > s.line) {
            var l = e.line - 1
            while (l > s.line && lineText(l).isEmpty()) l--
            val t = lineText(l)
            var c = t.length
            while (c > 0 && TextUtil.isBlank(t[c - 1])) c--
            return Pos(l, c)
        }
        val t = lineText(e.line)
        var c = minOf(e.col, t.length)
        while (c > 0 && TextUtil.isBlank(t[c - 1])) c--
        return Pos(e.line, c)
    }
    var e = fwd(cur)
    if (e <= cur) e = Pos(lastLine, buffer.lineLength(lastLine))
    var s = back(e)
    if (s > cur) s = cur
    var t = textEnd(e, s)
    val inGap = cur >= t && cur < e
    var start: Pos
    var end: Pos
    if (inGap) {
        start = t
        if (include) {
            val e2 = fwd(e)
            end = textEnd(if (e2 <= e) Pos(lastLine, buffer.lineLength(lastLine)) else e2, e)
            e = e2
        } else end = e
    } else {
        start = s
        if (include) {
            if (t < e) end = e
            else {
                end = t
                val lt = lineText(s.line)
                var c = s.col
                while (c > 0 && TextUtil.isBlank(lt[c - 1])) c--
                start = Pos(s.line, c)
            }
        } else end = t
    }
    var n = count - 1
    while (n-- > 0) {
        val e2 = fwd(end)
        if (e2 <= end) break
        end = if (include) e2 else textEnd(e2, end).let { if (it <= end) e2 else it }
    }
    if (end <= start) { line = cur.line; col = cur.col; return false }
    // the range is [start, end): put the cursor on the last character
    line = end.line; col = end.col
    if (col > 0) { col = TextUtil.prevCol(curText(), col) } else if (line > start.line) { line--; col = maxOf(0, buffer.lineLength(line) - 1) }
    if (mode.isVisual) {
        visualLine = start.line; visualCol = start.col
        if (mode == Mode.VISUAL_LINE) mode = Mode.VISUAL
    } else { mt.start = start; mt.inclusive = true }
    return true
}

private val TAG_RE = Regex("<(/?)([A-Za-z_][^\\s>/]*)[^>]*?(/?)>")

private fun Engine.tagObject(count: Int, include: Boolean): Boolean {
    val j = joinedText()
    val text = j.text
    val curOff = j.offset(line, minOf(col, buffer.lineLength(line)))
    var selLo = curOff; var selHi = curOff
    val sel = hasSelection()
    if (sel) {
        val v = j.offset(visualLine, minOf(visualCol, buffer.lineLength(visualLine)))
        selLo = minOf(v, curOff); selHi = maxOf(v, curOff)
    }
    class Open(val name: String, val start: Int, val end: Int)
    val stack = ArrayList<Open>()
    val pairs = ArrayList<IntArray>() // openStart, openEnd, closeStart, closeEnd
    for (m in TAG_RE.findAll(text)) {
        val closing = m.groupValues[1] == "/"
        val name = m.groupValues[2]
        if (m.groupValues[3] == "/") continue
        if (!closing) stack.add(Open(name, m.range.first, m.range.last + 1))
        else {
            var k = stack.size - 1
            while (k >= 0 && stack[k].name != name) k--
            if (k >= 0) {
                val o = stack[k]
                while (stack.size > k) stack.removeAt(stack.size - 1)
                if (o.start <= selLo && m.range.last + 1 > selHi) pairs.add(intArrayOf(o.start, o.end, m.range.first, m.range.last + 1))
            }
        }
    }
    if (pairs.isEmpty()) return false
    pairs.sortBy { it[3] - it[0] }
    var s = -1; var e = -1
    if (!sel) {
        val p = pairs.getOrNull(count - 1) ?: return false
        if (include) { s = p[0]; e = p[3] } else { s = p[1]; e = p[2] }
    } else {
        var n = count
        for (p in pairs) {
            val cands = if (include) listOf(Pair(p[0], p[3])) else listOf(Pair(p[1], p[2]), Pair(p[0], p[3]))
            for ((a, b) in cands) {
                if (a <= selLo && b - 1 >= selHi && (a < selLo || b - 1 > selHi)) {
                    if (--n == 0) { s = a; e = b }
                    selLo = a; selHi = b - 1
                }
                if (s >= 0) break
            }
            if (s >= 0) break
        }
        if (s < 0) return false
    }
    fun toPos(off: Int): Pos { val l = j.lineAt(off); return Pos(l, off - j.offsets[l]) }
    if (e <= s) {
        if (mode.isVisual) return false
        val p = toPos(s)
        mt.start = p; line = p.line; col = p.col; mt.inclusive = false
        return true
    }
    val sp = toPos(s)
    val ep = toPos(e - 1)
    if (mode.isVisual) {
        visualLine = sp.line; visualCol = sp.col; line = ep.line; col = ep.col
        if (mode == Mode.VISUAL_LINE) mode = Mode.VISUAL
    } else { mt.start = sp; line = ep.line; col = ep.col; mt.inclusive = true }
    return true
}
