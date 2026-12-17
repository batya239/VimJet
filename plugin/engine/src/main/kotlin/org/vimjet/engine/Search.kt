package org.vimjet.engine

internal class Match(val startLine: Int, val startCol: Int, val endLine: Int, val endCol: Int)

/**
 * Columns of line [lnum] where the walk over the matches of [re] continued ("the next match is looked for from
 * here"), a sparse ascending list. A later search in the same unchanged line can start at any of them.
 */
internal class ChainCache(val re: VimRegex, val lnum: Int, val tick: Long, val cpoC: Boolean) {
    var cols = IntArray(16)
    var n = 0
    private val step = TextUtil.LONG_STEP

    fun add(c: Int) {
        if (n > 0 && c < cols[n - 1] + step) return
        if (n == 0 && c < step) return
        if (n == cols.size) cols = cols.copyOf(n * 2)
        cols[n++] = c
    }

    /** Index of the last remembered column that is not behind [limit]; -1 when there is none. */
    fun floorIndex(limit: Int): Int {
        var lo = -1; var hi = n - 1
        while (lo < hi) { val mid = (lo + hi + 1) ushr 1; if (cols[mid] <= limit) lo = mid else hi = mid - 1 }
        return lo
    }

    fun floor(limit: Int): Int { val i = floorIndex(limit); return if (i < 0) 0 else cols[i] }
}

internal class EnumCache(val re: VimRegex, val tick: Long, val list: ArrayList<Match>)

/** Lines joined with '\n' (plus a final '\n') for patterns that can match a line break. Rebuilt after changes. */
internal class JoinedText(val tick: Long, val text: String, val offsets: IntArray) {
    fun offset(l: Int, c: Int) = offsets[l] + c
    fun lineAt(off: Int): Int {
        var lo = 0; var hi = offsets.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (offsets[mid] <= off) lo = mid else hi = mid - 1
        }
        return lo
    }
}

internal fun Engine.joinedText(): JoinedText {
    val c = joinedCache
    if (c != null && c.tick == changeTick) return c
    val n = buffer.lineCount
    val offs = IntArray(n)
    val sb = StringBuilder()
    for (i in 0 until n) { offs[i] = sb.length; sb.append(buffer.line(i)).append('\n') }
    val j = JoinedText(changeTick, sb.toString(), offs)
    joinedCache = j
    return j
}

internal fun Engine.compileSearch(pat: String, smartcase: Boolean): VimRegex {
    val ic = options.ignorecase && !(smartcase && options.smartcase && VimRegex.hasUppercase(pat))
    return VimRegex.compile(pat, ic, options.magic, options, shared.lastSubstReplacement)
}

/** Result of [searchit]: the cursor position and the start and end of the match. */
internal class SearchResult(val pos: Pos, val start: Pos, val end: Pos)

/**
 * Looks for a match that starts in line [l] at or after column [col] (Vim's vim_regexec_multi()). [hint] receives the
 * line of the next match when it starts in a later line (only for patterns that can match a line break).
 */
private fun Engine.regexecLine(re: VimRegex, l: Int, col: Int, hint: IntArray?): Match? {
    if (!re.multiLine) {
        val t = buffer.line(l)
        if (col > t.length) return null
        val m = quickMatcher(re, t)
        if (!m.find(col)) return null
        return Match(l, re.matchStart(m), l, re.matchEnd(m))
    }
    val j = joinedText()
    val text = j.text
    val base = j.offsets[l]
    val len = buffer.lineLength(l)
    if (col > len) return null
    val m = re.pattern.matcher(guarded(text))
    m.region(base + col, text.length)
    m.useTransparentBounds(true)
    m.useAnchoringBounds(false)
    if (!m.find()) { hint?.set(0, Int.MAX_VALUE); return null }
    val raw = m.start()
    val s = re.matchStart(m); val e = re.matchEnd(m)
    if (raw >= text.length && text.length > 1) { hint?.set(0, Int.MAX_VALUE); return null } // behind the last line break
    if (raw > base + len) { hint?.set(0, j.lineAt(raw)); return null }
    // with \zs the reported start may be in a later line
    var sl = l
    var scol = s - base
    if (s > base + len) { sl = minOf(j.lineAt(s), buffer.lineCount - 1); scol = minOf(s - j.offsets[sl], buffer.lineLength(sl)) }
    var el = j.lineAt(e)
    var ec = e - j.offsets[el]
    if (e >= text.length) { el = buffer.lineCount - 1; ec = buffer.lineLength(el) }
    return Match(sl, scol, el, ec)
}

/** For a backward search with a pattern that can match a line break: all matches in the order Vim finds them. */
private fun Engine.enumerateMatches(re: VimRegex): ArrayList<Match> {
    val out = ArrayList<Match>()
    val n = buffer.lineCount
    var l = 0
    var col = 0
    val hint = IntArray(1)
    var steps = 0
    while (l < n) {
        tick()
        hint[0] = -1
        val m = regexecLine(re, l, col, hint)
        if (m == null) {
            if (hint[0] == Int.MAX_VALUE) break
            l = if (hint[0] > l) hint[0] else l + 1
            col = 0
            continue
        }
        out.add(m)
        val len = buffer.lineLength(l)
        if (m.endLine > m.startLine) { l++; col = 0; continue }
        var next = m.endCol
        if (next == m.startCol && next < len) next += TextUtil.charLen(buffer.line(l), next)
        if (next >= len) { l++; col = 0 } else col = next
    }
    return out
}

/**
 * Vim's searchit(): the [count]th match of [re] from [startIn] ([startIn].line may be -1 for "before the first
 * line" and lineCount for "behind the last line"). With [searchEnd] the resulting position is the last character of
 * the match and a match counts when its end is behind the start; with [searchStart] a match at the start counts.
 */
internal fun Engine.searchit(re: VimRegex, startIn: Pos, forward: Boolean, count: Int, searchEnd: Boolean, searchStart: Boolean,
                             wrap: Boolean = options.wrapscan): SearchResult? {
    wrappedSearch = false
    val n = buffer.lineCount
    val cpoC = options.cpoptions.contains('c')
    val dir = if (forward) 1 else -1
    var pos = startIn
    var result: SearchResult? = null
    var firstMatch = true
    val hint = IntArray(1)
    var all: ArrayList<Match>? = null
    var allIdx = 0
    if (!forward && re.multiLine) {
        // the list only depends on the pattern and the text: keep it for the next "N" / "?"
        val c = enumCache
        if (c != null && c.re === re && c.tick == changeTick) all = c.list
        else { all = enumerateMatches(re); enumCache = EnumCache(re, changeTick, all) }
    }
    // matches starting in line l, in the order Vim finds them
    fun firstIn(l: Int, col: Int): Match? {
        val list = all ?: return regexecLine(re, l, col, hint)
        var lo = 0; var hi = list.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (list[mid].startLine < l) lo = mid + 1 else hi = mid }
        allIdx = lo
        return if (lo < list.size && list[lo].startLine == l) list[lo] else null
    }
    fun nextIn(l: Int, col: Int): Match? {
        val list = all ?: return regexecLine(re, l, col, hint)
        allIdx++
        return if (allIdx < list.size && list[allIdx].startLine == l) list[allIdx] else null
    }
    var remaining = count
    while (remaining-- > 0) {
        val startPos = pos
        var atFirstLine = true
        var found: SearchResult? = null
        var startCharLen = 1
        if (pos.col == MAXCOL) startCharLen = 0
        else if (pos.line in 0 until n) { val t = buffer.line(pos.line); startCharLen = if (t.length <= pos.col) 1 else TextUtil.charLen(t, pos.col) }
        val extraCol = if (forward) (if (searchStart) 0 else startCharLen) else (if (searchStart) startCharLen else 0)
        val startLimit = if (startPos.col >= MAXCOL - 1 && extraCol > 0) MAXCOL else startPos.col + extraCol
        var p = pos
        if (p.line < 0) { p = Pos(0, 0); atFirstLine = false }
        var lnum = if (!forward && startPos.col == 0 && !searchStart) p.line - 1 else p.line
        var loop = 0
        var steps = 0
        while (true) {
            while (lnum in 0 until n) {
                tick()
                hint[0] = -1
                // Vim walks over the matches of a line from its start to find the one behind (before) the start position.
                // In a long line the walk resumes at a remembered point of an earlier walk instead.
                var chain: ChainCache? = null
                var m: Match?
                if (all == null && !searchEnd && buffer.lineLength(lnum) >= TextUtil.LONG_LINE) {
                    chain = chainCache
                    if (chain == null || chain.re !== re || chain.lnum != lnum || chain.tick != changeTick || chain.cpoC != cpoC) {
                        chain = ChainCache(re, lnum, changeTick, cpoC); chainCache = chain
                    }
                    if (forward) m = firstIn(lnum, if (atFirstLine && startLimit != MAXCOL) chain.floor(startLimit) else 0)
                    else {
                        // the last match that starts before this column counts
                        val before = if (loop == 1 || lnum < startPos.line) Int.MAX_VALUE else if (lnum == startPos.line) startLimit else 0
                        var idx = chain.floorIndex(if (before == Int.MAX_VALUE) before else before - 1)
                        var back = 1
                        while (true) {
                            m = firstIn(lnum, if (idx < 0) 0 else chain.cols[idx])
                            if (idx < 0 || (m != null && m.startLine == lnum && m.startCol < before)) break
                            idx = maxOf(-1, idx - back); back *= 2
                        }
                    }
                } else m = firstIn(lnum, 0)
                var ok = m != null
                if (m != null && forward && atFirstLine) {
                    // the match must be behind the start position; if not, continue at the end of the match
                    while (m != null && m.startLine == lnum) {
                        val ptr = buffer.line(lnum)
                        val notOk = if (searchEnd && firstMatch) (m.endLine == m.startLine && m.endCol - 1 < startLimit)
                            else m.startCol - (if (m.startCol >= ptr.length) 1 else 0) < startLimit
                        if (!notOk) break
                        var matchcol: Int
                        if (cpoC) {
                            if (m.endLine > m.startLine) { ok = false; break }
                            matchcol = m.endCol
                            if (matchcol == m.startCol && matchcol < ptr.length) matchcol += TextUtil.charLen(ptr, matchcol)
                        } else {
                            matchcol = m.startCol
                            if (matchcol < ptr.length) matchcol += TextUtil.charLen(ptr, matchcol)
                        }
                        if (matchcol == 0 && searchStart) break
                        if (matchcol >= ptr.length) { ok = false; break }
                        chain?.add(matchcol)
                        m = nextIn(lnum, matchcol)
                        if (m == null) ok = false
                    }
                }
                if (m != null && ok && !forward) {
                    // the last match in the line, or the last one before the start position
                    ok = false
                    var best: Match? = null
                    var cur: Match = m
                    while (true) {
                        val accept = loop == 1 || (if (searchEnd) (cur.endLine < startPos.line || (cur.endLine == startPos.line && cur.endCol - 1 < startLimit))
                            else (cur.startLine < startPos.line || (cur.startLine == startPos.line && cur.startCol < startLimit)))
                        if (!accept) break
                        ok = true; best = cur
                        val ptr = buffer.line(cur.startLine)
                        var matchcol: Int
                        if (cpoC) {
                            if (cur.endLine > cur.startLine) break
                            matchcol = cur.endCol
                            if (matchcol == cur.startCol && matchcol < ptr.length) matchcol += TextUtil.charLen(ptr, matchcol)
                        } else {
                            matchcol = cur.startCol
                            if (matchcol < ptr.length) matchcol += TextUtil.charLen(ptr, matchcol)
                        }
                        if (matchcol >= ptr.length) break
                        chain?.add(matchcol)
                        cur = nextIn(lnum, matchcol) ?: break
                    }
                    m = best
                }
                if (m != null && ok) {
                    val start = Pos(m.startLine, m.startCol); val end = Pos(m.endLine, m.endCol)
                    var rp = start
                    if (searchEnd && !(m.startLine == m.endLine && m.startCol == m.endCol)) {
                        // the last character of the match; behind a match that ends at a line break: the end of that line
                        rp = if (m.endCol == 0) { if (m.endLine > 0) Pos(m.endLine - 1, buffer.lineLength(m.endLine - 1)) else end }
                             else Pos(m.endLine, TextUtil.prevCol(buffer.line(m.endLine), m.endCol))
                    }
                    found = SearchResult(rp, start, end)
                    firstMatch = false
                    break
                }
                if (loop == 1 && lnum == startPos.line) break
                // a pattern with a line break: skip to the line where the next match starts
                if (forward && m == null && hint[0] > lnum) {
                    if (hint[0] == Int.MAX_VALUE) { lnum = n; atFirstLine = false; break }
                    if (loop == 1 && startPos.line in (lnum + 1) until hint[0]) { lnum = startPos.line } else lnum = hint[0]
                } else lnum += dir
                atFirstLine = false
            }
            atFirstLine = false
            if (!wrap || found != null || loop == 1) break
            lnum = if (forward) 0 else n - 1
            wrappedSearch = true
            loop = 1
        }
        if (found == null) return null
        pos = found.pos
        result = found
    }
    return result
}

/**
 * Finds the next match of [re] after (or, backward, before) [from]. With [acceptAtStart] a match starting exactly at
 * [from] counts. Sets [wrappedSearch] when the search wrapped around the end of the buffer.
 */
internal fun Engine.findMatch(re: VimRegex, from: Pos, forward: Boolean, acceptAtStart: Boolean, wrap: Boolean): Match? {
    val r = searchit(re, from, forward, 1, false, acceptAtStart, wrap) ?: return null
    return Match(r.start.line, r.start.col, r.end.line, r.end.col)
}

internal fun Engine.setSearchPattern(pat: String, forward: Boolean, offset: String) {
    shared.lastSearchPattern = pat
    shared.lastSearchForward = forward
    shared.lastSearchOffset = offset
    registers.lastSearch = pat
    shared.hlActive = true
}

/** Splits `pattern/offset` at the first unescaped [delim]. */
internal fun splitPattern(s: String, delim: Char, from: Int = 0): Pair<String, Int> {
    var i = from
    var inBracket = false
    while (i < s.length) {
        val c = s[i]
        if (c == '\\' && i + 1 < s.length) { i += 2; continue }
        if (c == '[' && !inBracket) {
            // without a closing ] the rest of the text belongs to the pattern
            val close = s.indexOf(']', i + 2)
            if (close > 0) inBracket = true else return Pair(s.substring(from), -1)
        } else if (c == ']' && inBracket) inBracket = false
        else if (c == delim && !inBracket) return Pair(s.substring(from, i), i)
        i++
    }
    return Pair(s.substring(from), -1)
}

/**
 * Executes a search command line (the text typed after `/` or `?`), including offsets and `;` chains.
 * Moves the cursor and sets the motion flags. Returns false (after reporting) when nothing was found.
 */
internal fun Engine.searchCommand(textIn: String, forwardIn: Boolean, count: Int): Boolean {
    var text = textIn
    var forward = forwardIn
    var cnt = count
    while (true) {
        val delim = if (forward) '/' else '?'
        val (patRaw, end) = splitPattern(text, delim)
        var offset = if (end >= 0) text.substring(end + 1) else ""
        var chain: String? = null
        val semi = offset.indexOf(';')
        if (semi >= 0) { chain = offset.substring(semi + 1); offset = offset.substring(0, semi) }
        // "\?" in a backward search is a "?"; "\/" stays as typed (the pattern understands it)
        var pat = if (delim == '?') patRaw.replace("\\?", "?") else patRaw
        if (pat.isEmpty()) {
            pat = shared.lastSearchPattern ?: throw VimError("E35: No previous regular expression")
            if (end < 0) offset = shared.lastSearchOffset
        }
        setSearchPattern(pat, forward, offset)
        if (!runSearch(pat, forward, offset, cnt, true)) return false
        if (chain == null || chain.isEmpty()) return true
        if (chain[0] == '/' || chain[0] == '?') {
            forward = chain[0] == '/'
            text = chain.substring(1)
            cnt = 1
        } else return true
    }
}

internal class SearchOffset(val line: Boolean, val end: Boolean, val num: Int)

/**
 * Where a search with offset [off] starts, seen from the cursor: with a character offset that much earlier, so that
 * "?pat?e+2" and "/pat/s-2" do not get stuck.
 */
internal fun Engine.searchStartPos(off: SearchOffset): Pos {
    var pos = Pos(line, col)
    if (off.line || off.num == 0) return pos
    val sl = line; val sc = col
    var c = off.num
    if (c > 0) {
        while (c > 0) { if (declCursor() == -1) break; c-- }
        pos = if (c > 0) Pos(-1, MAXCOL) else Pos(line, col)
    } else {
        while (c < 0) { if (inclCursor() == -1) break; c++ }
        pos = if (c < 0) Pos(buffer.lineCount, 0) else Pos(line, col)
    }
    line = sl; col = sc
    return pos
}

/** Parses the offset behind a search pattern: a line offset ("+2"), or "e", "s" or "b" with an optional number. */
internal fun parseSearchOffset(offset: String): SearchOffset {
    var offLine = false; var offEnd = false; var offNum = 0
    var p = 0
    if (offset.isNotEmpty()) {
        val c0 = offset[0]
        if (c0 == '+' || c0 == '-' || c0.isDigit()) offLine = true
        else if (c0 == 'e' || c0 == 's' || c0 == 'b') { if (c0 == 'e') offEnd = true; p = 1 }
        if (p < offset.length && (offset[p].isDigit() || offset[p] == '+' || offset[p] == '-')) {
            var e = p + 1
            while (e < offset.length && offset[e].isDigit()) e++
            val digits = offset[p].isDigit() || e > p + 1
            offNum = if (digits) (offset.substring(if (offset[p] == '+') p + 1 else p, e).toIntOrNull() ?: 0) else if (offset[p] == '-') -1 else 1
        }
    }
    return SearchOffset(offLine, offEnd, offNum)
}

/** Vim's do_search() for one pattern: searches from the cursor and applies the offset ("e", "s+1", "+2", ...). */
internal fun Engine.runSearch(pat: String, forward: Boolean, offset: String, count: Int, smartcase: Boolean): Boolean {
    val re = compileSearch(pat, smartcase)
    val off = parseSearchOffset(offset)
    val offLine = off.line; val offEnd = off.end; val offNum = off.num
    val sl = line; val sc = col
    val pos = searchStartPos(off)
    val r = searchit(re, pos, forward, count, offEnd, false)
    if (r == null) {
        if (options.wrapscan) throw VimError("E486: Pattern not found: $pat")
        throw VimError(if (forward) "E385: Search hit BOTTOM without match for: $pat" else "E384: Search hit TOP without match for: $pat")
    }
    mt.linewise = false
    mt.inclusive = offEnd
    var l = r.pos.line
    var c = r.pos.col
    if (offLine) {
        l = (l + offNum).coerceIn(0, lastLine)
        c = 0
        mt.linewise = true
    } else if (offNum != 0) {
        line = l; col = c
        var k = offNum
        while (k > 0) { if (inclCursor() == -1) break; k-- }
        while (k < 0) { if (declCursor() == -1) break; k++ }
        l = line; c = col
        line = sl; col = sc
    }
    line = l
    col = c
    clampCursorForMotion()
    return true
}

internal fun Engine.searchNext(count: Int, reverse: Boolean): Boolean {
    val pat = shared.lastSearchPattern ?: throw VimError("E35: No previous regular expression")
    val forward = shared.lastSearchForward != reverse
    shared.hlActive = true
    return runSearch(pat, forward, shared.lastSearchOffset, count, true)
}

/** The keyword under or after the cursor, else the non-blank text; null when there is none. Also sets [wordStartCol]. */
internal fun Engine.wordUnderCursor(): String? {
    val t = curText()
    var c = col
    fun clsAt(i: Int) = charClass(t.codePointAt(i), false)
    var i = c
    while (i < t.length && clsAt(i) < 2) i += TextUtil.charLen(t, i)
    if (i >= t.length) {
        // no keyword: any non-blank text
        i = c
        while (i < t.length && clsAt(i) == 0) i += TextUtil.charLen(t, i)
        if (i >= t.length) return null
    }
    c = i
    val k = clsAt(c)
    var s = c
    while (s > 0 && clsAt(TextUtil.prevCol(t, s)) == k) s = TextUtil.prevCol(t, s)
    var e = c
    while (e < t.length && clsAt(e) == k) e += TextUtil.charLen(t, e)
    wordStartCol = s
    return t.substring(s, e)
}

internal fun Engine.searchWord(count: Int, forward: Boolean, whole: Boolean): Boolean {
    val w = wordUnderCursor() ?: throw VimError("E348: No string under cursor")
    val sb = StringBuilder()
    val kwStart = charClass(w.codePointAt(0), false) >= 2
    val kwEnd = charClass(w.codePointBefore(w.length), false) >= 2
    if (whole && kwStart) sb.append("\\<")
    for (ch in w) {
        if (ch in "\\/.*$^~[]" && (options.magic || ch in "\\/^$")) sb.append('\\')
        sb.append(ch)
    }
    if (whole && kwEnd) sb.append("\\>")
    val pat = sb.toString()
    setSearchPattern(pat, forward, "")
    col = wordStartCol
    return runSearch(pat, forward, "", count, false)
}

/** `gn` / `gN`: selects the match under the cursor or the next one (Vim's current_search()). */
internal fun Engine.selectMatch(count: Int, forward: Boolean): Boolean {
    val pat = shared.lastSearchPattern ?: throw VimError("E35: No previous regular expression")
    val re = compileSearch(pat, true)
    val visual = mode.isVisual
    // correct the cursor when 'selection' is exclusive
    if (visual && options.selExclusive && Pos(visualLine, visualCol) < Pos(line, col)) decCursor()
    // searching forward with the cursor at the start of the Visual area: skip the search backward
    val skipFirstBackward = forward && visual && Pos(line, col) < Pos(visualLine, visualCol)
    var pos = Pos(line, col)
    if (visual) {
        val sl = line; val sc = col
        if (forward) inclCursor() else declCursor()
        pos = Pos(line, col)
        line = sl; col = sc
    }
    // is the pattern zero-width? look at the first match in the buffer
    val first = searchit(re, Pos(-1, 0), true, 1, false, false) ?: return false
    val zeroWidth = first.start == first.end
    var endPos = pos
    for (i in 0 until 2) {
        val dirForward: Boolean
        if (forward) {
            if (i == 0 && skipFirstBackward) continue
            dirForward = i == 1
        } else dirForward = i == 0
        val searchEnd = !dirForward && !zeroWidth
        endPos = pos
        // the first search, against the direction, finds a match the cursor is in; it does not wrap
        val r = searchit(re, pos, dirForward, if (i == 1) count else 1, searchEnd, false, if (i == 0) false else options.wrapscan)
        if (r == null) {
            if (i != 0) return false
            // the cursor may be on the match: search again from the start (end) of the buffer
            pos = if (forward) Pos(-1, 0) else Pos(lastLine, buffer.lineLength(lastLine))
        } else {
            pos = r.pos
            endPos = if (searchEnd && !(r.start == r.end)) r.start else r.end
        }
    }
    val startPos = pos
    var vl = visualLine; var vc = visualCol
    if (!visual) { vl = startPos.line; vc = startPos.col }
    // put the cursor after the match
    line = endPos.line.coerceIn(0, lastLine); col = endPos.col
    if (Pos(vl, vc) < endPos && forward) {
        if (skipFirstBackward) { line = pos.line.coerceIn(0, lastLine); col = pos.col } // on the start of the match
        else decCursor() // on the last character of the match
    } else if (visual && Pos(line, col) < Pos(vl, vc) && forward) { line = pos.line.coerceIn(0, lastLine); col = pos.col }
    if (options.selExclusive) {
        if (forward && Pos(vl, vc) <= Pos(line, col)) { val t = curText(); if (col < t.length) col += TextUtil.charLen(t, col) }
        else if (!forward && Pos(line, col) <= Pos(vl, vc)) { val t = lineText(vl); if (vc < t.length) vc += TextUtil.charLen(t, vc) }
    }
    if (mt.opActive) {
        // the operator works on the Visual area: the '< and '> marks are set
        mt.start = Pos(vl, vc)
        mt.inclusive = true
        lastVisualMode = Mode.VISUAL; lastVisualStart = newMark(vl, vc); lastVisualEnd = newMark(line, col)
    } else {
        if (!visual) startVisual(Mode.VISUAL)
        mode = Mode.VISUAL
        visualLine = vl; visualCol = vc
    }
    return true
}
