package org.vimjet.engine

internal class Cmd(val reg: Char?, val count: Int, val hasCount: Boolean) {
    val count1: Int get() = if (hasCount) count else 1
}

/** The next key of a command that takes more characters; Esc there cancels the command. */
internal fun Engine.next(): Key {
    val k = nextLiteral()
    if (k == Key.ESC) throw Cancel
    return k
}

internal fun Engine.nextLiteral(): Key {
    if (pidx >= pending.size) throw NeedMoreKeys
    val k = pending[pidx++]
    recKeys.add(k)
    return k
}

private fun Engine.nextRaw(): Key {
    if (pidx >= pending.size) throw NeedMoreKeys
    return pending[pidx++]
}

/** Select mode: printable characters replace the selection; CTRL-O runs one Visual mode command. */
private fun Engine.selectModeKey(k: Key): Boolean {
    if (selectRegPending) {
        // CTRL-R {reg}: the selection goes to this register when it is replaced
        selectRegPending = false
        selectReg = if (k.isChar && k.ch != '"' && Registers.isValidName(k.ch, true)) k.ch else null
        return true
    }
    if (k.isChar && ((k.code >= 32 && k.code != 127) || k.code == 13 || k.code == 10)) {
        val c = Cmd(selectReg, 0, false)
        selectReg = null
        recKeys.clear(); recKeys.add(Key('c'.code))
        if (mode == Mode.VISUAL_LINE) {
            // a linewise selection is replaced like a characterwise one
            if (Pos(visualLine, visualCol) < Pos(line, col)) { visualCol = 0; col = buffer.lineLength(line) }
            else { col = 0; visualCol = buffer.lineLength(visualLine) }
            mode = Mode.VISUAL
        }
        visualOperator(Op.CHANGE, c)
        if (mode.isInsert) insertKey(k)
        return true
    }
    if (k.code == 15) { selectMode = false; selectRestart = 2; return true }
    if (k.code == 18) { selectRegPending = true; return true }
    return false
}

internal fun Engine.normalKey(k: Key) {
    if (mode.isVisual && selectMode && pending.isEmpty() && selectModeKey(k)) return
    pending.add(k)
    pidx = 0
    recKeys.clear()
    opPending = false
    opForced = 0.toChar()
    nestedDirty = false
    try {
        normalCommand()
    } catch (e: NeedMoreKeys) {
        return
    }
    if (!nestedDirty) { pending.clear(); opPending = false }
}

/** Runs keys from inside a command (macro, dot repeat, :normal). */
internal fun Engine.runNested(keys: List<Key>): Boolean {
    pending.clear(); pidx = 0; opPending = false
    val ok = executeKeys(keys)
    nestedDirty = true
    return ok
}

private fun Engine.normalCommand() {
    var reg: Char? = null
    var count = 0
    var hasCount = false
    var k: Key
    while (true) {
        k = nextRaw()
        if (k.isCh('"')) {
            val r = nextRaw()
            if (!r.isChar || !Registers.isValidName(r.ch, false)) throw Beep
            reg = r.ch
            continue
        }
        if (k.isChar && (k.ch in '1'..'9' || (k.ch == '0' && hasCount))) {
            count = minOf(99999999L, count.toLong() * 10 + (k.ch - '0')).toInt()
            hasCount = true
            continue
        }
        break
    }
    recKeys.add(k)
    val c = Cmd(reg, count, hasCount)
    if (mode.isVisual) visualCommand(k, c) else plainCommand(k, c)
}

internal fun Engine.setDot(c: Cmd, countOverride: Int = -1, visual: VisualRepeat? = null) {
    if (replayingDot) return
    val cnt = if (countOverride >= 0) countOverride else if (c.hasCount) c.count else 0
    shared.dot = DotRecord(c.reg, cnt, ArrayList(recKeys), visual)
    dotInsertOpen = mode.isInsert
}

internal fun Engine.runMotion(m: Motion, count: Int, hasCount: Boolean): Boolean {
    mt.linewise = m.linewise; mt.inclusive = m.inclusive; mt.start = null
    keepCurswant = false
    val bl = line; val bc = col
    mt.keepPos = false
    val ok = try { m.run(this, count, hasCount) } catch (e: RuntimeException) { line = bl; col = bc; throw e }
    if (!ok) {
        // word motions that hit the end of the buffer stay where they got; an operator then works on that text
        if (mt.keepPos && (line != bl || col != bc)) { if (mt.opActive) return true; clampCursor(); updateCurswant(); return false }
        line = bl; col = bc; return false
    }
    if (m.jump) {
        val nl = line; val nc = col
        line = bl; col = bc
        setPcMark()
        line = nl; col = nc
    }
    return true
}

private fun Engine.moveWith(m: Motion, c: Cmd) {
    if (m.search != 0.toChar()) {
        val forward = m.search == '/'
        val cnt = c.count1
        startCmdline(m.search, "") { text ->
            if (text != null) {
                val bl = line; val bc = col
                val noMark = searchNoMark
                if (searchCommand(text, forward, cnt)) {
                    val nl = line; val nc = col
                    if (!noMark) { line = bl; col = bc; setPcMark(); line = nl; col = nc }
                    if (!mode.isVisual) clampCursor()
                    updateCurswant()
                }
            }
        }
        return
    }
    // 'selection' exclusive: a repeated f/t first takes back the extra step of the previous one
    var undone = false
    if (m.isFind && mode == Mode.VISUAL && options.selExclusive && visualExcluAdj) { selUnadjust(); undone = true }
    if (!runMotion(m, c.count1, c.hasCount)) {
        if (undone) selAdjust()
        throw Beep
    }
    if (!mode.isVisual) clampCursor() else { val t = curText(); if (col > t.length) col = t.length }
    if (m.selAdj && mt.inclusive) selAdjust()
    if (!keepCurswant) updateCurswant()
}

/** Vim's adjust_for_sel(): with 'selection' exclusive an inclusive motion in Visual mode goes one character further. */
private fun Engine.selAdjust() {
    if (!mode.isVisual || !options.selExclusive) return
    val t = curText()
    if (col < t.length && Pos(visualLine, visualCol) < Pos(line, col)) {
        col += TextUtil.charLen(t, col)
        visualExcluAdj = true
    }
}

/** Vim's unadjust_for_sel(): moves the later end of the Visual area one character back. */
private fun Engine.selUnadjust() {
    visualExcluAdj = false
    if (visualLine == line && visualCol == col) return
    if (Pos(visualLine, visualCol) < Pos(line, col)) {
        if (col > 0) col = TextUtil.prevCol(curText(), col) else if (line > 0) { line--; col = buffer.lineLength(line) }
    } else {
        if (visualCol > 0) visualCol = TextUtil.prevCol(lineText(visualLine), visualCol)
        else if (visualLine > 0) { visualLine--; visualCol = buffer.lineLength(visualLine) }
    }
}

// =====================================================================================================================
// Normal mode
// =====================================================================================================================

private fun Engine.plainCommand(k: Key, c: Cmd) {
    if (!k.isChar) {
        when (k.base) {
            Key.DEL.code -> { shortcutOp(Op.DELETE, Motions.L_RIGHT, c); return }
            Key.INSERT.code -> { beginInsertCommand('i', c); return }
            Key.PAGEDOWN.code -> { scrollPages(c.count1, true); return }
            Key.PAGEUP.code -> { scrollPages(c.count1, false); return }
            Key.DOWN.code -> if (k.mods and Key.SHIFT != 0) { scrollPages(c.count1, true); return }
            Key.UP.code -> if (k.mods and Key.SHIFT != 0) { scrollPages(c.count1, false); return }
        }
        val m = parseMotion(k) ?: return
        moveWith(m, c)
        return
    }
    when (k.code) {
        27, 3 -> { if (!c.hasCount && c.reg == null) softBeep(); return }
        'd'.code -> operatorCommand(Op.DELETE, c)
        'c'.code -> operatorCommand(Op.CHANGE, c)
        'y'.code -> operatorCommand(Op.YANK, c)
        '<'.code -> operatorCommand(Op.SHIFT_LEFT, c)
        '>'.code -> operatorCommand(Op.SHIFT_RIGHT, c)
        '='.code -> operatorCommand(Op.INDENT, c)
        '!'.code -> operatorCommand(Op.FILTER, c)
        'x'.code -> shortcutOp(Op.DELETE, Motions.L_RIGHT, c)
        'X'.code -> shortcutOp(Op.DELETE, Motions.H_LEFT, c)
        'D'.code -> shortcutOp(Op.DELETE, Motions.DOLLAR, c)
        'C'.code -> shortcutOp(Op.CHANGE, Motions.DOLLAR, c)
        's'.code -> shortcutOp(Op.CHANGE, Motions.L_RIGHT, c)
        'S'.code -> shortcutOp(Op.CHANGE, LINES_MOTION, c)
        'Y'.code -> shortcutOp(Op.YANK, LINES_MOTION, c)
        'p'.code -> { putCommand(c.reg, c.count1, before = false, cursorAfter = false, indent = false); setDot(c) }
        'P'.code -> { putCommand(c.reg, c.count1, before = true, cursorAfter = false, indent = false); setDot(c) }
        '['.code, ']'.code -> {
            val a = next()
            if (a.isCh('p') || a.isCh('P')) {
                putCommand(c.reg, c.count1, before = k.ch == '[' || a.ch == 'P', cursorAfter = false, indent = true); setDot(c)
            } else {
                val m = bracketMotion(k, a) ?: throw Beep
                moveWith(m, c)
            }
        }
        'r'.code -> { replaceCommand(c, false); setDot(c) }
        'R'.code -> beginInsertCommand('R', c)
        'i'.code, 'a'.code, 'I'.code, 'A'.code, 'o'.code, 'O'.code -> beginInsertCommand(k.ch, c)
        'J'.code -> { joinCommand(c.count1, true); setDot(c) }
        '~'.code -> if (options.tildeop) operatorCommand(Op.TILDE, c) else { tildeCommand(c.count1); setDot(c) }
        'u'.code -> { if (!undo(c.count1)) throw Beep }
        18 -> { if (!redo(c.count1)) throw Beep }
        'U'.code -> lineUndo()
        '.'.code -> dotRepeat(c)
        '&'.code -> { registers.lastCommand = "s"; exCommand("s"); setDot(c) }
        1 -> { incrementCommand(c.count1, false); setDot(c) }
        24 -> { incrementCommand(-c.count1, false); setDot(c) }
        'v'.code -> startVisual(Mode.VISUAL, c)
        'V'.code -> startVisual(Mode.VISUAL_LINE, c)
        22 -> startVisual(Mode.VISUAL_BLOCK, c)
        'q'.code -> recordCommand()
        '@'.code -> {
            val a = next()
            if (!a.isChar) throw Beep
            executeRegister(a.ch, c.count1)
        }
        'Q'.code -> {}
        'm'.code -> {
            val a = next()
            if (!a.isChar) throw Beep
            setMarkCommand(a.ch)
        }
        'Z'.code -> {
            val a = next()
            if (a.isCh('Z')) { if (host.save()) host.close(false) } else if (a.isCh('Q')) host.close(true) else throw Beep
        }
        ':'.code -> startCmdline(':', if (c.hasCount) (if (c.count == 1) "." else ".,.+" + (c.count - 1)) else "") { text -> if (text != null) exCommandLine(text) }
        'z'.code -> zCommand(c)
        5 -> scrollLines(c.count1, true)
        25 -> scrollLines(c.count1, false)
        4 -> scrollHalf(c, true)
        21 -> scrollHalf(c, false)
        6 -> scrollPages(c.count1, true)
        2 -> scrollPages(c.count1, false)
        15 -> jumpOlder(c.count1)
        9 -> jumpNewer(c.count1)
        7, 12, 'K'.code, 26, 20, 29, 30 -> {}
        23 -> { next() }
        'g'.code -> gCommand(c)
        else -> {
            val m = parseMotion(k) ?: throw Beep
            moveWith(m, c)
        }
    }
}

private fun Engine.gCommand(c: Cmd) {
    val a = next()
    if (a.isChar) {
        when (a.code) {
            '~'.code -> { operatorCommand(Op.TILDE, c); return }
            'u'.code -> { operatorCommand(Op.LOWER, c); return }
            'U'.code -> { operatorCommand(Op.UPPER, c); return }
            '?'.code -> { operatorCommand(Op.ROT13, c); return }
            'q'.code -> { operatorCommand(Op.FORMAT, c); return }
            'w'.code -> { operatorCommand(Op.FORMAT_KEEP, c); return }
            '@'.code -> throw Beep
            'J'.code -> { joinCommand(c.count1, false); setDot(c); return }
            'v'.code -> { reselectVisual(); return }
            'i'.code -> { beginInsertCommand('g', c); return }
            'I'.code -> { beginInsertCommand('G', c); return }
            'p'.code -> { putCommand(c.reg, c.count1, before = false, cursorAfter = true, indent = false); setDot(c); return }
            'P'.code -> { putCommand(c.reg, c.count1, before = true, cursorAfter = true, indent = false); setDot(c); return }
            '&'.code -> { exCommand("%s//~/&"); setDot(c); return }
            '-'.code -> { undo(c.count1); return }
            '+'.code -> { redo(c.count1); return }
            ';'.code -> { changeListJump(c.count1, true); return }
            ','.code -> { changeListJump(c.count1, false); return }
            'R'.code -> { beginInsertCommand('V', c); return }
            'r'.code -> { replaceCommand(c, true); setDot(c); return }
            'a'.code, '8'.code, 's'.code, 'f'.code, 'F'.code, 't'.code, 'T'.code, 7, 'Q'.code, '<'.code -> return
            'h'.code, 'H'.code, 8 -> {
                startVisual(if (a.code == 'h'.code) Mode.VISUAL else if (a.code == 'H'.code) Mode.VISUAL_LINE else Mode.VISUAL_BLOCK, c)
                selectMode = true
                return
            }
        }
    }
    val m = parseGMotion(a) ?: throw Beep
    if ((a.isCh('n') || a.isCh('N')) ) {
        // gn / gN select the match; the wanted column is not touched
        if (!runMotion(m, c.count1, c.hasCount)) throw Beep
        return
    }
    moveWith(m, c)
}

internal val LINES_MOTION = Motion(linewise = true) { count, _ ->
    val n = count - 1
    if (n > 0 && line >= lastLine) false else {
        line = minOf(lastLine, line + n)
        if (mt.op != 'y') gotoFirstNonBlank()
        true
    }
}

private fun Engine.shortcutOp(op: Op, m: Motion, c: Cmd) {
    val start = Pos(line, col)
    execOperatorWithMotion(op, c, m, c.count1, c.hasCount, 0.toChar(), start)
    setDot(c)
}

private fun isOpChar(op: Op, ch: Char): Boolean = when (op) {
    Op.DELETE -> ch == 'd'
    Op.CHANGE -> ch == 'c'
    Op.YANK -> ch == 'y'
    Op.SHIFT_LEFT -> ch == '<'
    Op.SHIFT_RIGHT -> ch == '>'
    Op.INDENT -> ch == '='
    Op.FILTER -> ch == '!'
    Op.TILDE -> ch == '~'
    Op.LOWER -> ch == 'u'
    Op.UPPER -> ch == 'U'
    Op.ROT13 -> ch == '?'
    Op.FORMAT -> ch == 'q'
    Op.FORMAT_KEEP -> ch == 'w'
    else -> false
}

private fun Engine.operatorCommand(op: Op, c: Cmd) {
    opPending = true
    var count2 = 0
    var has2 = false
    var forced = 0.toChar()
    var k: Key
    while (true) {
        k = nextRaw()
        if (k.isChar && (k.ch in '1'..'9' || (k.ch == '0' && has2))) {
            count2 = minOf(99999999L, count2.toLong() * 10 + (k.ch - '0')).toInt(); has2 = true
            continue
        }
        if (k.isCh('v') || k.isCh('V') || k.code == 22) {
            forced = k.ch; opForced = forced; recKeys.add(k)
            continue
        }
        break
    }
    recKeys.add(k)
    if (k == Key.ESC || k.code == 3) { opPending = false; return }
    val hasCount = c.hasCount || has2
    val count = when {
        c.hasCount && has2 -> (c.count.toLong() * count2).coerceAtMost(99999999L).toInt()
        c.hasCount -> c.count
        has2 -> count2
        else -> 1
    }
    val start = Pos(line, col)
    var m: Motion? = null
    val gOp = op == Op.TILDE || op == Op.LOWER || op == Op.UPPER || op == Op.ROT13 || op == Op.FORMAT || op == Op.FORMAT_KEEP
    if (k.isChar) {
        val ch = k.ch
        if (isOpChar(op, ch) && !(op == Op.FORMAT_KEEP && false)) {
            // 'w' after gw is the doubled operator; for other operators a plain motion with the same char never clashes
            m = LINES_MOTION
        } else if (ch == 'g' && gOp) {
            val k2 = next()
            m = if (k2.isChar && isOpChar(op, k2.ch)) LINES_MOTION else parseGMotion(k2)
            if (m == null) throw Beep
        } else if (ch == 'i' || ch == 'a') {
            val o = next()
            if (!o.isChar || o == Key.ESC) throw Beep
            val include = ch == 'a'
            val oc = o.ch
            m = Motion { cnt, _ -> textObject(include, oc, cnt) }
        }
    }
    if (m == null) m = parseMotion(k) ?: throw Beep
    opPending = false
    val total = if (hasCount) count else 0
    if (m.search != 0.toChar()) {
        val forward = m.search == '/'
        val keys = ArrayList(recKeys)
        val mm = m
        startCmdline(m.search, "") { text ->
            if (text != null) {
                val sm = Motion(jump = true, reg1 = true) { cnt, _ -> searchCommand(text, forward, cnt) }
                recKeys.clear(); recKeys.addAll(keys)
                for (ch in text) recKeys.add(Key(ch.code))
                recKeys.add(Key.CR)
                execOperatorWithMotion(op, c, sm, count, hasCount, forced, start, mm.reg1)
                if (op != Op.YANK) setDot(c, total)
            }
        }
        return
    }
    execOperatorWithMotion(op, c, m, count, hasCount, forced, start)
    if (op != Op.YANK) setDot(c, total)
}

internal fun Engine.execOperatorWithMotion(op: Op, c: Cmd, m: Motion, count: Int, hasCount: Boolean, forced: Char, start: Pos, reg1: Boolean = m.reg1) {
    opCursorStart = start
    mt.opActive = true
    mt.op = op.letter
    val ok: Boolean
    try { ok = runMotion(m, count, hasCount) } finally { mt.opActive = false }
    if (!ok) throw Beep
    var s = mt.start ?: start
    var e = Pos(line, col)
    var linewise = mt.linewise
    var inclusive = mt.inclusive
    when (forced) {
        'v' -> if (linewise) { linewise = false; inclusive = false } else inclusive = !inclusive
        'V' -> linewise = true
    }
    if (forced == '\u0016') {
        // o_CTRL-V: the operator works on the block between the start and the end of the motion, as if selected
        mode = Mode.VISUAL_BLOCK
        visualLine = s.line; visualCol = s.col
        val ct = curText()
        if (col >= ct.length && col > 0) col = TextUtil.prevCol(ct, col) // the motion ended on the end of the line
        if (!keepCurswant) updateCurswant()
        visualOperator(op, c)
        return
    }
    if (e < s) { val t = s; s = e; e = t }
    val region: Region
    if (linewise) {
        region = Region(RegType.LINE, s.line, s.col, e.line, 0)
    } else {
        var el = e.line; var ec = e.col
        var lw = false
        var endAdjusted = false
        if (!inclusive && forced == 0.toChar() && ec == 0 && el > s.line) {
            endAdjusted = true
            el--
            ec = buffer.lineLength(el)
            // start at or before the first non-blank: the motion becomes linewise
            val st = lineText(s.line)
            var inIndent = true
            for (i in 0 until minOf(s.col, st.length)) if (!TextUtil.isBlank(st[i])) { inIndent = false; break }
            if (inIndent) lw = true
        } else if (inclusive) {
            val t = lineText(el)
            if (ec < t.length) ec += TextUtil.charLen(t, ec)
        }
        if (!lw && op == Op.DELETE && forced == 0.toChar() && el > s.line) {
            // d{motion} over several lines with only blanks before and after: delete whole lines
            val st = lineText(s.line); val et = lineText(el)
            var blank = true
            for (i in 0 until minOf(s.col, st.length)) if (!TextUtil.isBlank(st[i])) { blank = false; break }
            if (blank) for (i in ec until et.length) if (!TextUtil.isBlank(et[i])) { blank = false; break }
            if (blank) lw = true
        }
        region = if (lw) Region(RegType.LINE, s.line, s.col, el, 0, endAdjusted = endAdjusted) else Region(RegType.CHAR, s.line, s.col, el, ec, endAdjusted = endAdjusted)
    }
    line = s.line; col = s.col
    applyOperator(op, region, c.reg, count, reg1, false)
}

// =====================================================================================================================
// Visual mode
// =====================================================================================================================

internal fun Engine.startVisual(m: Mode, c: Cmd? = null) {
    mode = m
    selectMode = (options.get("selectmode") as String).contains("cmd")
    selectReg = null
    visualLine = line; visualCol = col
    if (c != null && c.hasCount && lastVisualMode != null) {
        // {count}v: reselect the same amount of text as last time
        val lines = kotlin.math.abs(lastVisualEnd.line - lastVisualStart.line)
        line = minOf(lastLine, line + lines * c.count)
        if (m == Mode.VISUAL && lines == 0) col = minOf(buffer.lineLength(line), col + (kotlin.math.abs(markCol(lastVisualEnd) - markCol(lastVisualStart)) + 1) * c.count - 1)
        updateCurswant()
    } else if (c != null && c.hasCount && m == Mode.VISUAL) {
        col = minOf(maxOf(0, buffer.lineLength(line) - 0), col + c.count - 1)
        updateCurswant()
    }
}

internal fun Engine.exitVisual() {
    if (!mode.isVisual) return
    if (!replayingVisual) {
        lastVisualMode = mode
        lastVisualStart = newMark(visualLine, visualCol)
        val t = curText()
        lastVisualEnd = newMark(line, minOf(col, t.length))
        lastVisualCurswant = curswant
    }
    selectMode = false
    mode = Mode.NORMAL
    clampCursor()
}

private fun Engine.reselectVisual() {
    val m = lastVisualMode ?: throw Beep
    val s = lastVisualStart; val e = lastVisualEnd
    val wasVisual = mode.isVisual
    val curS = newMark(visualLine, visualCol); val curE = newMark(line, col); val curMode = mode; val curWant = curswant
    mode = m
    visualLine = s.line.coerceIn(0, lastLine); visualCol = minOf(markCol(s), buffer.lineLength(visualLine))
    line = e.line.coerceIn(0, lastLine)
    col = minOf(markCol(e), buffer.lineLength(line))
    curswant = lastVisualCurswant
    if (curswant != MAXCOL) { val t = curText(); if (col >= t.length && t.isNotEmpty()) col = TextUtil.prevCol(t, t.length); updateCurswant() }
    keepCurswant = true
    if (wasVisual) {
        lastVisualMode = curMode; lastVisualStart = curS; lastVisualEnd = curE; lastVisualCurswant = curWant
    }
}

private fun Engine.visualRegion(forceLine: Boolean = false, toEolBlock: Boolean = false, linesInBlock: Boolean = false): Region {
    var s = Pos(visualLine, visualCol)
    var e = Pos(line, col)
    if (e < s) { val t = s; s = e; e = t }
    return when {
        mode == Mode.VISUAL_LINE || (forceLine && (mode != Mode.VISUAL_BLOCK || linesInBlock)) -> Region(RegType.LINE, s.line, s.col, e.line, 0)
        mode == Mode.VISUAL_BLOCK -> {
            val t1 = lineText(visualLine); val t2 = curText()
            val v1 = TextUtil.vcol(t1, visualCol, ts); val v2 = TextUtil.vcol(t2, col, ts)
            val w1 = TextUtil.widthAt(t1, visualCol, v1, ts); val w2 = TextUtil.widthAt(t2, col, v2, ts)
            val vs = minOf(v1, v2)
            var ve = maxOf(v1 + w1 - 1, v2 + w2 - 1)
            if (options.selExclusive && ve > vs) ve = maxOf(v1, v2) - 1
            val eol = curswant == MAXCOL || toEolBlock
            Region(RegType.BLOCK, s.line, 0, e.line, 0, vs, if (eol) MAXCOL else maxOf(ve, vs), eol)
        }
        else -> {
            var el = e.line; var ec = e.col
            val t = lineText(el)
            if (!options.selExclusive || s == e) {
                if (ec < t.length) ec += TextUtil.charLen(t, ec)
                else if (options.selection != "old" && el < lastLine) { el++; ec = 0 }
            }
            Region(RegType.CHAR, s.line, s.col, el, ec)
        }
    }
}

private fun Engine.visualRepeatInfo(): VisualRepeat {
    val lines = kotlin.math.abs(line - visualLine) + 1
    val cols = when {
        mode == Mode.VISUAL_BLOCK -> {
            val v1 = TextUtil.vcol(lineText(visualLine), visualCol, ts); val v2 = TextUtil.vcol(curText(), col, ts)
            kotlin.math.abs(v1 - v2) + 1
        }
        lines == 1 -> kotlin.math.abs(col - visualCol) + 1
        else -> (if (Pos(line, col) > Pos(visualLine, visualCol)) col else visualCol) + 1
    }
    return VisualRepeat(mode, lines, cols, curswant == MAXCOL)
}

private fun Engine.visualOperator(op: Op, c: Cmd, forceLine: Boolean = false, toEol: Boolean = false, linesInBlock: Boolean = false) {
    val rep = visualRepeatInfo()
    val region = visualRegion(forceLine, toEol, linesInBlock)
    opCursorStart = Pos(line, col)
    val startCol = if (Pos(visualLine, visualCol) < Pos(line, col)) visualCol else col
    exitVisual()
    line = region.sl
    col = when (region.type) {
        RegType.LINE -> if (forceLine) minOf(startCol, maxCol(curText())) else 0
        RegType.BLOCK -> TextUtil.colAtVcol(curText(), region.vs, ts)
        else -> region.sc
    }
    if (region.type == RegType.LINE && forceLine && op == Op.YANK) col = 0
    applyOperator(op, region, c.reg, c.count1, false, true)
    if (op != Op.YANK) setDot(c, visual = rep)
}

private fun Engine.visualCommand(k: Key, c: Cmd) {
    if (!k.isChar) {
        when (k.base) {
            Key.DEL.code -> { visualOperator(Op.DELETE, c); return }
            Key.PAGEDOWN.code -> { scrollPages(c.count1, true); return }
            Key.PAGEUP.code -> { scrollPages(c.count1, false); return }
            Key.BS.code -> if (selectMode) { visualOperator(Op.DELETE, c); return }
        }
        val m = parseMotion(k) ?: return
        moveWith(m, c)
        return
    }
    val block = mode == Mode.VISUAL_BLOCK
    if (selectMode && k.code == 8) { visualOperator(Op.DELETE, c); return } // <BS> deletes the selection
    when (k.code) {
        27, 3 -> { exitVisual(); updateCurswant() }
        'v'.code -> if (mode == Mode.VISUAL) exitVisual() else { mode = Mode.VISUAL; selectMode = false }
        'V'.code -> if (mode == Mode.VISUAL_LINE) exitVisual() else { mode = Mode.VISUAL_LINE; selectMode = false }
        22 -> if (mode == Mode.VISUAL_BLOCK) exitVisual() else { mode = Mode.VISUAL_BLOCK; selectMode = false }
        7 -> selectMode = !selectMode
        'o'.code -> swapVisualEnds()
        'O'.code -> if (block) {
            val t1 = lineText(visualLine); val t2 = curText()
            val v1 = TextUtil.vcol(t1, visualCol, ts); val v2 = TextUtil.vcol(t2, col, ts)
            visualCol = minOf(TextUtil.colAtVcol(t1, v2, ts), t1.length)
            col = minOf(TextUtil.colAtVcol(t2, v1, ts), t2.length)
            updateCurswant()
        } else swapVisualEnds()
        'd'.code, 'x'.code -> visualOperator(Op.DELETE, c)
        'X'.code -> visualOperator(Op.DELETE, c, forceLine = true)
        'D'.code -> visualOperator(Op.DELETE, c, forceLine = true, toEol = true)
        'y'.code -> visualOperator(Op.YANK, c)
        'Y'.code -> visualOperator(Op.YANK, c, forceLine = true)
        'c'.code, 's'.code -> visualOperator(Op.CHANGE, c)
        'C'.code -> visualOperator(Op.CHANGE, c, forceLine = true, toEol = true)
        'S'.code, 'R'.code -> visualOperator(Op.CHANGE, c, forceLine = true, linesInBlock = true)
        '<'.code -> visualOperator(Op.SHIFT_LEFT, c)
        '>'.code -> visualOperator(Op.SHIFT_RIGHT, c)
        '='.code -> visualOperator(Op.INDENT, c)
        '!'.code -> visualOperator(Op.FILTER, c)
        '~'.code -> visualOperator(Op.TILDE, c)
        'u'.code -> visualOperator(Op.LOWER, c)
        'U'.code -> visualOperator(Op.UPPER, c)
        'J'.code -> visualOperator(Op.JOIN, c)
        'r'.code -> {
            val a = next()
            if (!a.isChar || a == Key.ESC) { exitVisual(); return }
            val rep = visualRepeatInfo()
            val region = visualRegion()
            exitVisual()
            visualReplace(region, a)
            setDot(c, visual = rep)
        }
        'p'.code, 'P'.code -> {
            val rep = visualRepeatInfo()
            val region = visualRegion()
            val wasLine = mode == Mode.VISUAL_LINE
            exitVisual()
            visualPut(region, c.reg, c.count1, wasLine, keepRegister = k.ch == 'P')
            setDot(c, visual = rep)
        }
        'I'.code, 'A'.code -> {
            val rep = visualRepeatInfo()
            val region = visualRegion(forceLine = !block)
            exitVisual()
            visualInsert(region, k.ch == 'A', c)
            setDot(c, visual = rep)
        }
        ':'.code -> {
            exitVisual()
            startCmdline(':', "'<,'>") { text -> if (text != null) exCommandLine(text) }
        }
        1, 24 -> {
            val rep = visualRepeatInfo()
            val region = visualRegion()
            exitVisual()
            visualIncrement(region, if (k.code == 1) c.count1 else -c.count1, false)
            setDot(c, visual = rep)
        }
        'i'.code, 'a'.code -> {
            val o = next()
            if (!o.isChar || o == Key.ESC) throw Beep
            val bl = line; val bc = col; val vl = visualLine; val vc = visualCol; val md = mode
            keepCurswant = false
            if (!textObject(k.ch == 'a', o.ch, c.count1)) { line = bl; col = bc; visualLine = vl; visualCol = vc; mode = md; throw Beep }
            if (!keepCurswant) updateCurswant()
        }
        'z'.code -> zCommand(c)
        5 -> scrollLines(c.count1, true)
        25 -> scrollLines(c.count1, false)
        4 -> scrollHalf(c, true)
        21 -> scrollHalf(c, false)
        6 -> scrollPages(c.count1, true)
        2 -> scrollPages(c.count1, false)
        12, 'K'.code -> {}
        'g'.code -> {
            val a = next()
            if (a.isChar) when (a.code) {
                'h'.code, 'H'.code, 8 -> { selectMode = true; return }
                '~'.code -> { visualOperator(Op.TILDE, c); return }
                'u'.code -> { visualOperator(Op.LOWER, c); return }
                'U'.code -> { visualOperator(Op.UPPER, c); return }
                '?'.code -> { visualOperator(Op.ROT13, c); return }
                'q'.code -> { visualOperator(Op.FORMAT, c); return }
                'w'.code -> { visualOperator(Op.FORMAT_KEEP, c); return }
                'J'.code -> { visualOperator(Op.JOIN_NOSPACE, c); return }
                'v'.code -> { reselectVisual(); return }
                1, 24 -> {
                    val rep = visualRepeatInfo()
                    val region = visualRegion()
                    exitVisual()
                    visualIncrement(region, if (a.code == 1) c.count1 else -c.count1, true)
                    setDot(c, visual = rep)
                    return
                }
            }
            val m = parseGMotion(a) ?: throw Beep
            moveWith(m, c)
        }
        else -> {
            val m = parseMotion(k) ?: throw Beep
            moveWith(m, c)
        }
    }
}

private fun Engine.swapVisualEnds() {
    val l = line; val cc = col
    line = visualLine; col = visualCol
    visualLine = l; visualCol = cc
    updateCurswant()
}

// =====================================================================================================================
// Misc commands
// =====================================================================================================================

private fun Engine.setMarkCommand(name: Char) {
    when {
        name in 'a'..'z' || name in 'A'..'Z' || name == '[' || name == ']' -> setMark(name, line, col)
        name == '\'' || name == '`' -> setPcMark()
        name == '<' -> { lastVisualStart = newMark(line, col); if (lastVisualMode == null) { lastVisualMode = Mode.VISUAL; lastVisualEnd = newMark(line, col) } }
        name == '>' -> { lastVisualEnd = newMark(line, col); if (lastVisualMode == null) { lastVisualMode = Mode.VISUAL; lastVisualStart = newMark(line, col) } }
        else -> throw Beep
    }
}

private fun Engine.recordCommand() {
    val rec = recording
    if (rec != null) {
        if (recordBuf.isNotEmpty()) recordBuf.removeAt(recordBuf.size - 1)
        recording = null
        val text = Keys.toRegisterText(recordBuf)
        if (rec != '_') registers.put(rec, Register(text.split('\n'), RegType.CHAR), pointUnnamed = rec in 'A'..'Z' && false)
        recordBuf.clear()
        return
    }
    val a = next()
    if (!a.isChar || !(a.ch in 'a'..'z' || a.ch in 'A'..'Z' || a.ch in '0'..'9' || a.ch == '"' || a.ch == '_')) throw Beep
    if (execDepth > 0) return
    recording = a.ch
    recordBuf.clear()
}

internal fun Engine.executeRegister(nameIn: Char, count: Int) {
    var name = nameIn
    if (name == '@') name = shared.lastMacroReg ?: throw VimError("E748: No previously used register")
    if (name == ':') {
        val cmd = registers.lastCommand ?: throw VimError("E30: No previous command line")
        shared.lastMacroReg = ':'
        bulk(count >= BULK_MIN / 4) {
            for (i in 0 until count) { checkTime(); exCommandLine(cmd, record = false); if (failed) break }
        }
        return
    }
    if (!Registers.isValidName(name, false) || name == '_') throw Beep
    val r = registers.get(name) ?: throw Beep
    shared.lastMacroReg = name
    val keys = Keys.fromRegisterText(r.asText())
    bulk(count >= BULK_MIN / 4) {
        for (i in 0 until count) { checkTime(); if (!runNested(keys)) break }
    }
}

private fun Engine.dotRepeat(c: Cmd) {
    val d = shared.dot ?: throw Beep
    val keys = ArrayList<Key>()
    var reg = d.register
    if (reg != null) { keys.add(Key('"'.code)); keys.add(Key(reg.code)) }
    val count = if (c.hasCount) c.count else d.count
    val rec = DotRecord(if (reg != null && reg in '1'..'8') reg + 1 else reg, count, d.keys, d.visual)
    val v = d.visual
    if (v != null) {
        // operate on the same amount of text as the Visual selection had; the '< and '> marks stay as they are
        replayingVisual = true
        mode = v.mode
        visualLine = line; visualCol = col
        val endLine = minOf(lastLine, line + v.lines - 1)
        when (v.mode) {
            Mode.VISUAL_LINE -> { line = endLine }
            Mode.VISUAL_BLOCK -> {
                val vc = TextUtil.vcol(curText(), col, ts)
                line = endLine
                val t = curText()
                col = minOf(TextUtil.colAtVcol(t, vc + v.cols - 1, ts), t.length)
                if (v.toEol) curswant = MAXCOL else curswant = vc + v.cols - 1
            }
            else -> {
                if (v.lines == 1) { val t = curText(); col = minOf(col + v.cols - 1, maxOf(0, t.length - 1)) }
                else { line = endLine; val t = curText(); col = minOf(v.cols - 1, t.length) }
                if (v.toEol) { curswant = MAXCOL; col = curText().length } else updateCurswant()
            }
        }
    }
    if (count > 0) for (ch in count.toString()) keys.add(Key(ch.code))
    keys.addAll(d.keys)
    replayingDot = true
    try {
        bulk(count >= BULK_MIN / 4) { undoGroup { runNested(keys) } }
    } finally {
        replayingDot = false
        replayingVisual = false
        shared.dot = rec
        if (mode.isVisual && v != null) exitVisual()
    }
}

private fun Engine.lineUndo() {
    if (uLine < 0 || uLine > lastLine) throw Beep
    val l = uLine
    val cur = lineText(l)
    val old = uLineText
    val t = uCol
    if (line == l) uCol = col
    setLine(l, old)
    saveForUndo()
    uLine = l; uLineText = cur
    line = l
    col = t
    clampCursor(); updateCurswant()
}

private fun Engine.jumpTo(m: Mark) {
    line = m.line.coerceIn(0, lastLine)
    col = markCol(m)
    clampCursor(); updateCurswant()
}

private fun Engine.jumpOlder(count: Int) {
    if (jumpList.isEmpty()) throw Beep
    if (jumpIdx >= jumpList.size) {
        // remember where we are so that CTRL-I can come back
        val it = jumpList.iterator()
        while (it.hasNext()) if (it.next().line == line) it.remove()
        jumpList.add(newMark(line, col))
        jumpIdx = jumpList.size - 1
    }
    val target = jumpIdx - count
    if (target < 0) throw Beep
    jumpIdx = target
    jumpTo(jumpList[target])
}

private fun Engine.jumpNewer(count: Int) {
    val target = jumpIdx + count
    if (target >= jumpList.size) throw Beep
    jumpIdx = target
    jumpTo(jumpList[target])
}

private fun Engine.changeListJump(count: Int, older: Boolean) {
    if (changeList.isEmpty()) throw VimError("E664: Changelist is empty")
    val target = if (older) changeIdx - count else changeIdx + count
    if (target < 0) throw VimError("E662: At start of changelist")
    if (target >= changeList.size) throw VimError("E663: At end of changelist")
    changeIdx = target
    jumpTo(changeList[target])
}

// ---- scrolling commands ---------------------------------------------------------------------------------------------

private fun Engine.afterScrollCursor() {
    if (options.startofline) gotoFirstNonBlank() else applyCurswant()
    if (options.startofline) updateCurswant()
}

private fun Engine.scrollLines(count: Int, down: Boolean) {
    val top = viewport.topLine.coerceIn(0, lastLine)
    val so = minOf(options.scrolloff, (winHeight - 1) / 2)
    if (down) {
        val nt = minOf(lastLine, top + count)
        setTop(nt)
        if (line < nt + so) { line = minOf(lastLine, nt + so); applyCurswant() }
    } else {
        val nt = maxOf(0, top - count)
        setTop(nt)
        val bottom = bottomLineFor(nt)
        if (line > bottom - so) { line = maxOf(0, bottom - so); applyCurswant() }
    }
    keepCurswant = true
}

private fun Engine.scrollHalf(c: Cmd, down: Boolean) {
    if (c.hasCount) options.set("scroll=" + c.count)
    val amt = if (options.scroll > 0) options.scroll else maxOf(1, winHeight / 2)
    val top = viewport.topLine.coerceIn(0, lastLine)
    if (down) {
        if (line >= lastLine) throw Beep
        val maxTop = maxOf(top, topLineForBottom(lastLine))
        val nt = minOf(top + amt, maxTop)
        setTop(nt)
        line = minOf(lastLine, line + amt)
    } else {
        if (line <= 0) throw Beep
        val nt = maxOf(0, top - amt)
        setTop(nt)
        line = maxOf(0, line - amt)
    }
    afterScrollCursor()
}

private fun Engine.scrollPages(count: Int, down: Boolean) {
    val h = winHeight
    var top = viewport.topLine.coerceIn(0, lastLine)
    val so = minOf(options.scrolloff, (h - 1) / 2)
    repeat(count) {
        if (down) {
            if (top >= lastLine) { if (line >= lastLine) throw Beep; line = lastLine; afterScrollCursor(); return }
            val bottom = bottomLineFor(top)
            top = if (bottom >= lastLine) lastLine else maxOf(top + 1, bottom - 1)
        } else {
            if (top <= 0) { if (line <= 0 && it == 0) throw Beep; return@repeat }
            top = maxOf(0, top - maxOf(1, h - 2))
        }
    }
    setTop(top)
    if (down) { if (line < top + so) line = minOf(lastLine, top + so) }
    else { val bottom = bottomLineFor(top); if (line > bottom - so) line = maxOf(top, bottom - so) }
    afterScrollCursor()
}

internal fun Engine.insertPageScroll(down: Boolean): Boolean =
    try { scrollPages(1, down); true } catch (e: Beep) { false }

/** `r{char}` and `gr{char}`: reads the character (CTRL-V literal, CTRL-K digraph, CTRL-E/CTRL-Y copy) and replaces. */
private fun Engine.replaceCommand(c: Cmd, virtual: Boolean) {
    var a = next()
    var literal = false
    if (a.code == 22 || a.code == 17) { a = nextLiteral(); literal = true }
    else if (a.code == 11) {
        val d1 = next()
        if (!d1.isChar || d1 == Key.ESC) return
        val d2 = next()
        if (!d2.isChar || d2 == Key.ESC) return
        a = Key(Digraphs.get(d1.code, d2.code))
    }
    if (virtual) {
        if (!a.isChar) throw Beep
        if (a == Key.ESC && !literal) return
        // gr: one character typed in Virtual Replace mode
        val keys = ArrayList<Key>()
        if (a.code < 32) keys.add(Key(22))
        keys.add(a); keys.add(Key.ESC)
        startInsert('v', c.count1, replace = true, vreplace = true)
        dotInsertOpen = false
        for (k in keys) insertKey(k)
        return
    }
    replaceChars(a, c.count1, literal)
}

private fun Engine.zCommand(c: Cmd) {
    val a = next()
    val h = winHeight
    val so = minOf(options.scrolloff, (h - 1) / 2)
    fun gotoCountLine() { if (c.hasCount) { line = (c.count - 1).coerceIn(0, lastLine) } }
    if (a.isCh('p') || a.isCh('P')) {
        // like p / P, but a block is put without trailing white space
        putCommand(c.reg, c.count1, before = a.isCh('P'), cursorAfter = false, indent = false, noTrail = true)
        setDot(c)
        return
    }
    when {
        a == Key.CR || a.isCh('t') -> { gotoCountLine(); setTop(maxOf(0, line - so)); if (a == Key.CR) { gotoFirstNonBlank(); updateCurswant() } }
        a.isCh('.') || a.isCh('z') -> { gotoCountLine(); setTop(centerTop(line, (h - 1) / 2)); if (a.isCh('.')) { gotoFirstNonBlank(); updateCurswant() } }
        a.isCh('-') || a.isCh('b') -> { gotoCountLine(); setTop(topLineForBottom(minOf(lastLine, line + so))); if (a.isCh('-')) { gotoFirstNonBlank(); updateCurswant() } }
        a.isCh('+') -> {
            val bottom = bottomLineFor(viewport.topLine.coerceIn(0, lastLine))
            line = if (c.hasCount) (c.count - 1).coerceIn(0, lastLine) else minOf(lastLine, bottom + 1)
            setTop(line); gotoFirstNonBlank(); updateCurswant()
        }
        a.isCh('^') -> {
            val top = viewport.topLine.coerceIn(0, lastLine)
            line = if (c.hasCount) (c.count - 1).coerceIn(0, lastLine) else maxOf(0, top - 1)
            setTop(topLineForBottom(line)); gotoFirstNonBlank(); updateCurswant()
        }
        else -> {}
    }
    keepCurswant = true
}
