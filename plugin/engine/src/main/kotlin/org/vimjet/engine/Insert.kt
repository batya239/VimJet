package org.vimjet.engine

/** Marker on the Replace mode stack for a line break typed in Replace mode. */
private const val REPL_NL = "\n"

private const val BS_CHAR = 0
private const val BS_WORD = 1
private const val BS_LINE = 2

internal fun Engine.startInsert(cmd: Char, count: Int, replace: Boolean = false, vreplace: Boolean = false, keepIndentState: Boolean = false) {
    mode = if (replace) Mode.REPLACE else Mode.INSERT
    insVReplace = replace && vreplace
    insStartLine = line; insStartCol = col
    insOrigStartLine = line; insOrigStartCol = col
    insertKeys.clear()
    insertCount = count
    insertCmd = cmd
    insertArrowUsed = false
    if (!keepIndentState) { aiPending = false; aiCol = 0; didSi = false; canSi = false; canSiBack = false }
    oldIndent = 0
    insertedSpace = false
    insLastChar = 0
    insBatchOpen = false
    replacedChars.clear()
    blockInsert = null
    insertPendingKey = null
    didRestartEdit = false
    insUpdateOrig = true
    insStartTextLen = TextUtil.displayWidth(curText(), ts)
    insStartBlankVcol = MAXCOL
    digraphBackspaced = -1; digraphLast = -1
}

// ---- indent helpers ---------------------------------------------------------------------------------------------------

private fun Engine.doSi(): Boolean = options.smartindent && options.get("cindent") != true

private fun Engine.inIndent(): Boolean {
    val t = curText()
    for (i in 0 until minOf(col, t.length)) if (!TextUtil.isBlank(t[i])) return false
    return true
}

/** Replaces the indent of line [l] with one of [width] cells; returns the length of the new indent text. */
internal fun Engine.setIndent(l: Int, width: Int): Int {
    val t = lineText(l)
    val fnb = TextUtil.firstNonBlank(t)
    val ind = TextUtil.makeIndent(maxOf(0, width), ts, options.expandtab)
    if (ind != t.substring(0, fnb)) replaceText(l, 0, l, fnb, ind)
    return ind.length
}

/** `o` / `O`: opens a line and puts the cursor on it. Returns true when automatic indent was inserted. */
internal fun Engine.openLine(below: Boolean): Boolean {
    aiPending = false; canSi = false; canSiBack = false
    oldIndent = 0
    openLineFull(below, if (options.formatoptions.contains('o')) OL_DO_COM else 0, 0, false)
    return aiPending
}

internal fun Engine.beginInsertCommand(ch: Char, c: Cmd) {
    val t = curText()
    var keep = false
    when (ch) {
        'a' -> if (col < t.length) col += TextUtil.charLen(t, col)
        'I' -> col = TextUtil.firstNonBlank(t)
        'G' -> col = 0
        'A' -> col = t.length
        'g' -> {
            val p = lastInsertPos
            if (p != null) { line = p.line.coerceIn(0, lastLine); col = minOf(markCol(p), buffer.lineLength(line)) }
        }
        'o' -> { openLine(true); keep = true }
        'O' -> { openLine(false); keep = true }
    }
    startInsert(ch, c.count1, replace = ch == 'R' || ch == 'V', vreplace = ch == 'V', keepIndentState = keep)
    if (keep) aiCol = col
    setDot(c)
    updateCurswant()
}

internal fun Engine.visualInsert(r: Region, append: Boolean, c: Cmd) {
    if (r.type == RegType.BLOCK) {
        line = r.sl
        var t = curText()
        val vcol: Int
        if (append) {
            if (r.toEol) { col = t.length; vcol = MAXCOL }
            else {
                vcol = r.ve + 1
                val dw = TextUtil.displayWidth(t, ts)
                if (dw < vcol) { insertText(line, t.length, " ".repeat(vcol - dw)); t = curText() }
                col = minOf(TextUtil.colAtVcol(t, vcol, ts), t.length)
            }
        } else {
            vcol = r.vs
            col = minOf(TextUtil.colAtVcol(t, vcol, ts), t.length)
        }
        startInsert(if (append) 'A' else 'I', 1)
        blockInsert = Engine.BlockInsert(r.sl, r.el, vcol, append, r.toEol, curText(), col, r.vs)
    } else {
        if (append) { line = r.el; col = buffer.lineLength(line) } else { line = r.sl; col = 0 }
        startInsert(if (append) 'A' else 'I', 1)
    }
    updateCurswant()
}

internal fun Engine.resumeInsertAfterCtrlO(back: Mode) {
    closeUndoStep()
    if (mode != Mode.NORMAL) return
    val t = curText()
    // After "CTRL-O $" and the like the cursor goes behind the last character again.
    if (t.isNotEmpty() && col == TextUtil.prevCol(t, t.length) && col < t.length &&
        ((ctrlOAtEol && line == ctrlOLine) || curswant > cursorVcol())) col = t.length
    val vr = ctrlOVReplace
    startInsert('i', 1, replace = back == Mode.REPLACE, vreplace = vr)
    insertArrowUsed = true
    didRestartEdit = true
    dotInsertOpen = false
}

// ---- the redo buffer ----------------------------------------------------------------------------------------------------

/** Appends a key to the text of this insert as Vim's redo buffer has it: the `.` register, count repeat and `.`. */
private fun Engine.redoAdd(k: Key) {
    if (insertReplaying) return
    insertKeys.add(k)
    if (dotInsertOpen && !replayingDot) shared.dot?.keys?.add(k)
}

private fun Engine.redoAddText(s: String) {
    var i = 0
    while (i < s.length) { val cp = s.codePointAt(i); redoAdd(Key(cp)); i += Character.charCount(cp) }
}

/** The character typed after CTRL-V: a digit is stored as three decimal digits. */
private fun Engine.redoLiteral(cp: Int) {
    if (cp in '0'.code..'9'.code) redoAddText(String.format("%03d", cp)) else redoAdd(Key(cp))
}

/** Vim's stop_arrow(): typing after the cursor was moved starts a new insert (new undo step, new `.` register). */
private fun Engine.stopArrow() {
    if (!insertArrowUsed) return
    insertArrowUsed = false
    insStartLine = line; insStartCol = col
    insOrigStartLine = line; insOrigStartCol = col
    insUpdateOrig = true
    insertKeys.clear()
    insertCount = 1
    aiCol = 0
    replacedChars.clear()
    if (!replayingDot && !insertReplaying) {
        shared.dot = DotRecord(null, 0, arrayListOf(Key('i'.code)), null)
        dotInsertOpen = true
    }
}

/** Vim's stop_insert(): remembers the inserted text and removes an unused automatic indent. */
private fun Engine.stopInsert(endLine: Int, endCol: Int, esc: Boolean) {
    replacedChars.clear()
    if (!didRestartEdit || insertKeys.isNotEmpty()) {
        registers.lastInsert = if (insertKeys.isEmpty()) null else Keys.toRegisterText(insertKeys)
        shared.lastInsertKeys = ArrayList(insertKeys)
    }
    if (aiPending && (esc || (!options.cpoptions.contains('I') && line != endLine)) && endLine <= lastLine) {
        val tl = line; val tc = col
        line = endLine
        val t = curText()
        col = minOf(endCol, t.length)
        var strip = col
        if (strip >= t.length && strip > 0) strip--
        if (TextUtil.isWhiteLine(t.substring(strip))) {
            // delete the white space up to the end of the line, going backwards
            var s = t.length
            while (s > 0 && TextUtil.isBlank(t[s - 1])) s--
            if (s < t.length) deleteText(line, s, line, t.length)
            if (line != tl) { line = tl; col = tc }
            else col = s
        } else { line = tl; col = tc }
    }
    aiPending = false; didSi = false; canSi = false; canSiBack = false
    setMark('[', insStartLine.coerceIn(0, lastLine), insStartCol)
    setMark(']', endLine, endCol)
}

/** Vim's start_arrow(): the cursor was moved; this ends the current insert as Esc would. */
private fun Engine.startArrow(endLine: Int, endCol: Int) {
    if (!insertArrowUsed) {
        stopInsert(endLine, endCol, false)
        closeUndoStep()
        if (dotInsertOpen && !replayingDot) { shared.dot?.keys?.add(Key.ESC); dotInsertOpen = false }
        insertArrowUsed = true
    }
    blockInsert = null
}

/** Types keys from inside a command (CTRL-R, CTRL-A): they are processed like typed keys but not recorded twice. */
private fun Engine.stuffKeys(keys: List<Key>) {
    execDepth++
    try { for (k in keys) { checkTime(); processKey(k) } } finally { execDepth-- }
}

internal fun Engine.insertLiteral(text: String) {
    if (text.isEmpty()) return
    insertText(line, col, text)
    val last = text.lastIndexOf('\n')
    if (last < 0) col += text.length
    else {
        var nl = 0
        for (ch in text) if (ch == '\n') nl++
        line += nl
        col = text.length - last - 1
    }
}

internal fun digraph(a: Int, b: Int): Int = Digraphs.get(a, b)

// ---- key dispatch -------------------------------------------------------------------------------------------------------

/** Handles one key in Insert or Replace mode. */
internal fun Engine.insertKey(kIn: Key) {
    var k = kIn
    val pend = insertPendingKey
    if (pend != null) {
        insertPending(pend, k)
        if (mode.isInsert && !keepCurswant) updateCurswant()
        return
    }
    keepCurswant = false
    if (insUpdateOrig) { insOrigStartLine = insStartLine; insOrigStartCol = insStartCol }
    // 'digraph': {char1} <BS> {char2} enters a digraph
    if (options.get("digraph") == true) {
        if (digraphBackspaced >= 0 && k.isChar) k = Key(Digraphs.get(digraphBackspaced, k.code, false))
        digraphBackspaced = -1
        if ((k == Key.BS || k.code == 8) && digraphLast >= 0) digraphBackspaced = digraphLast
    }
    digraphLast = if (k.isChar) k.code else -1
    val lastc = insLastChar
    insLastChar = if (k.isChar) k.code else -1
    val batchable = k.isChar && k.code >= 32 && k.code < 127 && k.code != '0'.code && k.code != '^'.code && mode == Mode.INSERT
    val continuesBatch = batchable && insBatchOpen
    insBatchOpen = batchable
    if (k == Key.ESC || k.code == 3) { insertEscape(); return }
    if (!k.isChar) {
        insertSpecialKey(k)
        return
    }
    when (k.code) {
        15 -> insertCtrlO()
        8 -> insBs(BS_CHAR, k)
        23 -> insBs(BS_WORD, k)
        21 -> insBs(BS_LINE, k)
        13, 10 -> insEol()
        9 -> { insertedSpace = false; insTab() }
        20, 4 -> { insShift(k, lastc); insertedSpace = false }
        18, 22, 17, 11, 7 -> { insertPendingKey = k; insertPendingDigits = null; insertPendingLit = 0 }
        1, 0 -> {
            val keys = shared.lastInsertKeys
            if (registers.lastInsert == null || keys.isEmpty()) {
                if (k.code == 0) { emsg("E29: No inserted text yet"); insertEscape(); return }
                throw VimError("E29: No inserted text yet")
            }
            stuffKeys(keys)
            if (k.code == 0 && mode.isInsert) stuffKeys(listOf(Key.ESC))
            return
        }
        5, 25 -> insCopyChar(if (k.code == 5) line + 1 else line - 1)
        14, 16, 24, 29, 30, 28 -> {} // completion and friends: not supported
        else -> {
            if (!continuesBatch) {
                trySmartIndent(k.code)
                if (k.code == ' '.code) {
                    insertedSpace = true
                    if (insStartBlankVcol == MAXCOL && line == insStartLine) insStartBlankVcol = TextUtil.vcol(curText(), col, ts)
                }
            }
            insertTyped(k.code, ctrlv = false, noFormat = continuesBatch && !batchAtTextwidth())
        }
    }
    if (mode.isInsert && !keepCurswant) updateCurswant()
}

/** Vim reads typed-ahead plain characters in one go, but not across the 'textwidth' boundary. */
private fun Engine.batchAtTextwidth(): Boolean {
    val tw = compTextwidth(false)
    if (tw <= 0) return false
    return TextUtil.vcol(curText(), col, ts) >= tw
}

private fun Engine.insertPending(first: Key, k: Key) {
    when (first.code) {
        18 -> { // CTRL-R {reg}
            if (insertPendingLit == 0 && (k.code == 18 || k.code == 15 || k.code == 16)) { insertPendingLit = k.code; return }
            insertPendingKey = null
            val lit = insertPendingLit
            if (!k.isChar || !Registers.isValidName(k.ch, false)) throw Beep
            if (k.ch == '.') {
                val keys = shared.lastInsertKeys
                if (registers.lastInsert == null || keys.isEmpty()) throw VimError("E29: No inserted text yet")
                stuffKeys(keys)
                return
            }
            val r = registers.get(k.ch) ?: throw Beep
            if (k.ch == '-' && r.type == RegType.CHAR) {
                // the small delete register is put, not typed
                stopArrow()
                if (mode == Mode.REPLACE) {
                    val t = curText()
                    var e = col
                    var n = r.lines[0].codePointCount(0, r.lines[0].length)
                    while (n-- > 0 && e < t.length) e += TextUtil.charLen(t, e)
                    deleteText(line, col, line, e)
                }
                redoAdd(Key(18)); redoAdd(k)
                aiPending = false
                insertLiteral(r.asText())
                return
            }
            if (lit == 15 || lit == 16) {
                // CTRL-R CTRL-O / CTRL-P: put the register, not as typed
                stopArrow()
                redoAdd(Key(18)); redoAdd(Key(lit)); redoAdd(k)
                aiPending = false
                insertLiteral(r.asText())
                return
            }
            val keys = ArrayList<Key>()
            for ((i, ln) in r.lines.withIndex()) {
                var p = 0
                while (p < ln.length) {
                    val cp = ln.codePointAt(p)
                    if (lit == 18 && ((cp < 32 && cp != 9) || cp == 127)) keys.add(Key(22))
                    keys.add(Key(cp))
                    p += Character.charCount(cp)
                }
                if (r.type == RegType.LINE || i < r.lines.size - 1) keys.add(Key.NL)
            }
            stuffKeys(keys)
        }
        22, 17 -> { // CTRL-V
            var digits = insertPendingDigits
            if (digits == null) {
                if (k.isChar && (k.ch in '0'..'9' || k.ch in "xXuUoO")) {
                    digits = StringBuilder().append(k.ch)
                    insertPendingDigits = digits
                    return
                }
                insertPendingKey = null
                insertCtrlVChar(k)
                return
            }
            val kind = digits[0]
            val radix = when (kind) { 'x', 'X', 'u', 'U' -> 16; 'o', 'O' -> 8; else -> 10 }
            val max = when (kind) { 'x', 'X' -> 2; 'u' -> 4; 'U' -> 8; 'o', 'O' -> 3; else -> 3 }
            val have = if (kind in '0'..'9') digits.length else digits.length - 1
            val isDigit = k.isChar && Character.digit(k.ch, radix) >= 0
            if (isDigit) digits.append(k.ch)
            val count = if (isDigit) have + 1 else have
            if (isDigit && count < max) return
            insertPendingKey = null
            insertPendingDigits = null
            val num = if (kind in '0'..'9') digits.toString() else digits.substring(1)
            if (num.isEmpty()) insertCtrlVChar(Key(kind.code))
            else {
                var v = num.toLong(radix).coerceAtMost(0x10ffff).toInt()
                if (radix == 10 && v > 255) v = 255
                insertCtrlVChar(Key(if (v == 0) 10 else v))
            }
            if (!isDigit) stuffKeys(listOf(k)) // the terminating key is typed normally
        }
        11 -> { // CTRL-K {char1} {char2}
            val d = insertPendingDigits
            if (d == null) {
                if (!k.isChar) { insertPendingKey = null; insertKeyName(k); return }
                if (k == Key.ESC) { insertPendingKey = null; return }
                insertPendingDigits = StringBuilder().appendCodePoint(k.code)
                return
            }
            insertPendingKey = null
            insertPendingDigits = null
            if (k == Key.ESC) return
            if (!k.isChar) return
            stopArrow()
            redoAdd(Key(22))
            insertTyped(Digraphs.get(d.codePointAt(0), k.code), ctrlv = false, noFormat = false)
        }
        7 -> { // CTRL-G
            insertPendingKey = null
            when {
                k.isCh('u') -> { closeUndoStep(); insUpdateOrig = false; insStartLine = line; insStartCol = col }
                k.isCh('j') || k == Key.DOWN || k.code == 10 -> insUpDown(1, true)
                k.isCh('k') || k == Key.UP || k.code == 11 -> insUpDown(-1, true)
                k.isCh('U') || k == Key.ESC -> {}
                else -> throw Beep
            }
        }
        else -> insertPendingKey = null
    }
}

/** The key after CTRL-V: inserted literally; a special key is inserted as its name. */
private fun Engine.insertCtrlVChar(k: Key) {
    stopArrow()
    redoAdd(Key(22))
    if (!k.isChar) { insertKeyName(k); return }
    insertTyped(k.code, ctrlv = true, noFormat = false)
}

/** Inserts the name of a special key, as CTRL-V {key} and CTRL-K {key} do. */
private fun Engine.insertKeyName(k: Key) {
    val name = Keys.toNotation(k)
    stopArrow()
    aiPending = false
    val t = curText()
    insertText(line, minOf(col, t.length), name)
    col += name.length
    redoAddText(name)
}

private fun Engine.insertCtrlO() {
    val t = curText()
    if (!insertArrowUsed) {
        if (dotInsertOpen && !replayingDot) { shared.dot?.keys?.add(Key.ESC); dotInsertOpen = false }
        stopInsert(line, col, true)
    }
    closeUndoStep()
    val t2 = curText()
    ctrlOAtEol = col >= t2.length && !options.veOnemore
    ctrlOLine = line
    ctrlOMode = mode
    ctrlOVReplace = insVReplace
    ctrlOFresh = true
    setMark('^', line, col); lastInsertPos = newMark(line, col)
    mode = Mode.NORMAL
    if (ctrlOAtEol && col > 0 && !options.veOnemore) col = TextUtil.prevCol(t2, t2.length)
    if (t.isEmpty()) col = 0
}

private fun Engine.insUpDown(delta: Int, startCol: Boolean) {
    val l = line + delta
    if (l < 0 || l > lastLine) throw Beep
    val pl = line; val pc = col
    line = l
    if (startCol) {
        val sl = insStartLine.coerceIn(0, lastLine)
        val v = TextUtil.vcol(lineText(sl), insStartCol, ts)
        col = minOf(TextUtil.colAtVcol(curText(), v, ts), buffer.lineLength(line))
        updateCurswant()
    } else applyCurswant()
    keepCurswant = true
    startArrow(pl, pc)
}

private fun Engine.insertSpecialKey(k: Key) {
    val shift = k.mods and (Key.SHIFT or Key.CTRL) != 0
    val pl = line; val pc = col
    when (k.base) {
        Key.LEFT.code -> {
            if (shift) {
                if (line == 0 && col == 0) throw Beep
                startArrow(pl, pc)
                bckWord(1, false, false)
            } else if (col > 0) { col = TextUtil.prevCol(curText(), col); startArrow(pl, pc) }
            else if (options.whichwrap.contains('[') && line > 0) { startArrow(pl, pc); line--; col = buffer.lineLength(line) }
            else throw Beep
        }
        Key.RIGHT.code -> {
            val t = curText()
            if (shift) {
                if (line >= lastLine && col >= t.length) throw Beep
                startArrow(pl, pc)
                fwdWord(1, false, false)
            } else if (col < t.length) { startArrow(pl, pc); col += TextUtil.charLen(t, col) }
            else if (options.whichwrap.contains(']') && line < lastLine) { startArrow(pl, pc); line++; col = 0 }
            else throw Beep
        }
        Key.UP.code -> { if (shift) { insPage(false); return }; insUpDown(-1, false); return }
        Key.DOWN.code -> { if (shift) { insPage(true); return }; insUpDown(1, false); return }
        Key.HOME.code -> { if (k.mods and Key.CTRL != 0) line = 0; col = 0; startArrow(pl, pc) }
        Key.END.code -> {
            if (k.mods and Key.CTRL != 0) line = lastLine
            col = buffer.lineLength(line)
            startArrow(pl, pc)
            curswant = MAXCOL; keepCurswant = true
            return
        }
        Key.PAGEUP.code -> { insPage(false); return }
        Key.PAGEDOWN.code -> { insPage(true); return }
        Key.INSERT.code -> {
            if (mode == Mode.INSERT) { mode = Mode.REPLACE; insVReplace = false } else mode = Mode.INSERT
            redoAdd(k)
            return
        }
        Key.BS.code -> { insBs(BS_CHAR, k); if (mode.isInsert) updateCurswant(); return }
        Key.DEL.code -> { insDel(); if (mode.isInsert) updateCurswant(); return }
        else -> return
    }
    updateCurswant()
}

private fun Engine.insPage(down: Boolean) {
    val pl = line; val pc = col
    if (!insertPageScroll(down)) throw Beep
    startArrow(pl, pc)
    keepCurswant = true
}

private fun Engine.insertEscape() {
    val bi0 = blockInsert
    bulk(!insertArrowUsed && (insertCount >= BULK_MIN || (bi0 != null && bi0.bottom - bi0.top >= BULK_MIN - 1))) { insertEscapeInner() }
}

private fun Engine.insertEscapeInner() {
    insertPendingKey = null
    var cut: VimError? = null
    var temp = col
    if (!insertArrowUsed) {
        if (insertCount > 1) {
            // repeat what was typed
            val keys = ArrayList(insertKeys)
            val n = insertCount
            insertCount = 1
            val save = insertReplaying
            insertReplaying = true
            try {
                var i = 1
                while (i < n && mode.isInsert && !insertArrowUsed) {
                    checkTime()
                    if (insertCmd == 'o' || insertCmd == 'O') replayKey(Key.NL)
                    for (kk in keys) { if (!mode.isInsert) break; replayKey(kk) }
                    i++
                }
            } catch (e: VimError) {
                // out of time or interrupted: stop repeating, but leave Insert mode as Esc should
                if (!interrupted) throw e
                cut = e
            } finally { insertReplaying = save }
            if (!mode.isInsert) return
            temp = col
        }
        insertCount = 1
        if (!insertArrowUsed) {
            if (dotInsertOpen && !replayingDot) { shared.dot?.keys?.add(Key.ESC); dotInsertOpen = false }
            stopInsert(line, col, true)
        }
    }
    if (dotInsertOpen && !replayingDot) { shared.dot?.keys?.add(Key.ESC); dotInsertOpen = false }
    val bi = blockInsert
    blockInsert = null
    var blockCursor = -1
    if (bi != null && line == bi.top) {
        val cur = curText()
        val delta = cur.length - bi.origLine.length
        if (delta > 0 && bi.startCol + delta <= cur.length) {
            val ins = cur.substring(bi.startCol, bi.startCol + delta)
            for (l in bi.top + 1..minOf(bi.bottom, lastLine)) {
                val t = lineText(l)
                val dw = TextUtil.displayWidth(t, ts)
                if (bi.append) {
                    if (bi.toEol) insertText(l, t.length, ins)
                    else if (dw < bi.vcol) insertText(l, t.length, " ".repeat(bi.vcol - dw) + ins)
                    else insertText(l, TextUtil.colAtVcol(t, bi.vcol, ts), ins)
                } else {
                    if (dw < bi.vcol) continue
                    insertText(l, minOf(TextUtil.colAtVcol(t, bi.vcol, ts), t.length), ins)
                }
            }
        }
        if ((insertCmd == 'I' || insertCmd == 'A') && delta > 0) blockCursor = bi.startCol
    }
    val moved = col != temp
    setMark('^', line, col)
    lastInsertPos = newMark(line, col)
    if (!(line == insOrigStartLine && col == insOrigStartCol) || undoOpen != null) recordChangePos(line, maxOf(0, col - 1))
    val back = ctrlOMode
    mode = Mode.NORMAL
    insVReplace = false
    if (blockCursor >= 0 && bi != null) col = minOf(TextUtil.colAtVcol(curText(), bi.leftVcol, ts), buffer.lineLength(line))
    else if (col > 0) col = TextUtil.prevCol(curText(), col)
    clampCursor()
    // when an automatic indent was removed the wanted column stays behind the indent
    if (!moved) updateCurswant()
    keepCurswant = true
    if (back != null) ctrlOMode = null
    if (cut != null) throw cut
}

private fun Engine.replayKey(k: Key) {
    try { insertKey(k) } catch (e: Beep) { softBeep() } catch (e: VimError) { emsg(e.msg) }
}

// ---- inserting characters ----------------------------------------------------------------------------------------------

/** Vim's ins_try_si(): smart indenting when typing '{', '}' or '#'. */
private fun Engine.trySmartIndent(c: Int) {
    if (((didSi || canSiBack) && c == '{'.code) || (canSi && c == '}'.code && inIndent())) {
        val pos = if (c == '}'.code) scanBracket(line, col, '{', '}', false, 1) else null
        if (pos != null) {
            val ptr = lineText(pos.line)
            var i = pos.col
            if (i > 0) { i--; while (i > 0 && TextUtil.isBlank(ptr[i])) i-- }
            var il = pos.line
            if (i < ptr.length && ptr[i] == ')') findMatchingBracket(pos.line, i)?.let { il = it.line }
            col = setIndent(line, TextUtil.indentOf(lineText(il), ts))
        } else if (col > 0) {
            var doShift = true
            if (c == '{'.code && canSiBack && line > 0) {
                val i = TextUtil.indentOf(curText(), ts)
                var l = line
                while (l > 0) {
                    l--
                    val lt = lineText(l)
                    val p = TextUtil.firstNonBlank(lt)
                    if (p < lt.length && lt[p] != '#') break
                }
                if (TextUtil.indentOf(lineText(l), ts) >= i) doShift = false
            }
            if (doShift) col = setIndent(line, maxOf(0, TextUtil.indentOf(curText(), ts) - options.sw))
        }
    }
    if (col > 0 && canSi && c == '#'.code && inIndent()) {
        oldIndent = TextUtil.indentOf(curText(), ts)
        col = setIndent(line, 0)
    }
    if (aiCol > col) aiCol = col
}

/** Vim's insertchar() + ins_char(): one character typed in Insert, Replace or Virtual Replace mode. */
private fun Engine.insertTyped(cp: Int, ctrlv: Boolean, noFormat: Boolean) {
    stopArrow()
    var t = curText()
    val tw = compTextwidth(false)
    val fo = options.formatoptions
    if (tw > 0 && !noFormat && cp != ' '.code && cp != '\t'.code && !(mode == Mode.REPLACE && !insVReplace && col < t.length) &&
        (line != insStartLine || ((!fo.contains('l') || insStartTextLen <= tw) && (!fo.contains('b') || insStartBlankVcol <= tw)))) {
        internalFormat(tw, -1, 0, cp)
        t = curText()
    }
    // the last character of a three-piece comment end typed behind the middle leader: finish the comment
    if (aiPending && cp == endCommentPending && cp != 0) {
        val lead = getLeaderLen(t, false, true)
        val parts = commentParts()
        if (lead.len > 0 && parts[lead.part].flags.indexOf('m') >= 0 && lead.part + 1 < parts.size) {
            val middleLen = parts[lead.part].str.trimEnd(' ', '\t').length
            val leadEnd = parts[lead.part + 1].str
            var i = minOf(col, t.length)
            while (i > 0 && TextUtil.isBlank(t[i - 1])) i--
            i -= middleLen
            if (i >= 0 && leadEnd.isNotEmpty() && leadEnd[leadEnd.length - 1].code == cp) {
                replaceText(line, i, line, col, leadEnd.substring(0, leadEnd.length - 1))
                col = i + leadEnd.length - 1
                t = curText()
            }
        }
    }
    endCommentPending = 0
    aiPending = false; didSi = false; canSi = false; canSiBack = false
    val s = if (cp == 10) "\u0000" else String(Character.toChars(cp))
    if (col > t.length) col = t.length
    if (mode == Mode.REPLACE && insVReplace) {
        // each character replaces as many characters as it covers screen cells; a Tab that still fits stays
        val vcol0 = TextUtil.vcol(t, col, ts)
        val newVcol = vcol0 + (if (cp == 9) TextUtil.tabPad(vcol0, ts) else TextUtil.cellWidth(cp))
        var vcol = vcol0
        var end = col
        var pad = 0
        while (end < t.length && vcol < newVcol) {
            vcol += TextUtil.widthAt(t, end, vcol, ts)
            if (vcol > newVcol && t[end] == '\t') break
            end += TextUtil.charLen(t, end)
            if (vcol > newVcol) pad += vcol - newVcol
        }
        replacedChars.add(t.substring(col, end) + "\u0001" + pad)
        replaceText(line, col, line, end, s + " ".repeat(pad))
    } else if (mode == Mode.REPLACE && col < t.length) {
        val len = TextUtil.charLen(t, col)
        replacedChars.add(t.substring(col, col + len))
        replaceText(line, col, line, col + len, s)
    } else {
        if (mode == Mode.REPLACE) replacedChars.add(null)
        insertText(line, col, s)
    }
    col += s.length
    if (ctrlv) redoLiteral(cp) else redoAdd(Key(cp))
}

/** Inserts one space as Vim's ins_char(' ') does in the current mode (replacing a character in Replace mode). */
private fun Engine.insSpaceChar() {
    val t = curText()
    if (mode == Mode.REPLACE && col < t.length) {
        val len = TextUtil.charLen(t, col)
        replacedChars.add(t.substring(col, col + len))
        replaceText(line, col, line, col + len, " ")
    } else {
        if (mode == Mode.REPLACE) replacedChars.add(null)
        insertText(line, col, " ")
    }
    col++
}

private fun Engine.insTab() {
    if (insStartBlankVcol == MAXCOL && line == insStartLine) insStartBlankVcol = TextUtil.vcol(curText(), col, ts)
    val ind = inIndent()
    val sta = options.smarttab && ind
    val softTabs = options.softTabs
    val stops = options.vts
    // with 'smarttab' in the indent 'shiftwidth' is used, unless it is what a Tab gives anyway
    val staDiffers = sta && (if (stops != null) (stops.size > 1 || stops[0] != options.sw) else options.tabstop != options.sw)
    if (!options.expandtab && !staDiffers && softTabs == 0) {
        insertTyped(9, ctrlv = false, noFormat = false)
        return
    }
    stopArrow()
    aiPending = false; didSi = false; canSi = false; canSiBack = false
    redoAdd(Key.TAB)
    val v0 = TextUtil.vcol(curText(), col, ts)
    var temp = if (sta) options.sw - v0 % options.sw else if (softTabs != 0) TextUtil.tabPad(v0, softTabs) else TextUtil.tabPad(v0, ts)
    insSpaceChar()
    while (--temp > 0) {
        insertText(line, col, " "); col++
        if (mode == Mode.REPLACE) replacedChars.add(null)
    }
    if (!options.expandtab && (softTabs != 0 || sta)) {
        // replace spaces by Tabs where possible
        val t = curText()
        var ws = col
        while (ws > 0 && TextUtil.isBlank(t[ws - 1])) ws--
        if (mode == Mode.REPLACE && line == insStartLine && ws < insStartCol) ws = minOf(insStartCol, col)
        val want = TextUtil.vcol(t, col, ts)
        val sb = StringBuilder(TextUtil.fillTo(TextUtil.vcol(t, ws, ts), want, ts))
        val old = t.substring(ws, col)
        if (old != sb.toString()) {
            // keep the common prefix so that the start of the insert is not disturbed more than needed
            var p = 0
            while (p < old.length && p < sb.length && old[p] == sb[p]) p++
            replaceText(line, ws + p, line, col, sb.substring(p))
            if (line == insStartLine && ws + p < insStartCol) insStartCol = ws + p
            if (mode == Mode.REPLACE) {
                var drop = old.length - sb.length
                while (drop-- > 0 && replacedChars.isNotEmpty() && replacedChars[replacedChars.size - 1] == null) replacedChars.removeAt(replacedChars.size - 1)
            }
            col = ws + sb.length
        }
    }
}

private fun Engine.canBs(what: String): Boolean {
    val bs = options.backspace
    return when (what) {
        "indent" -> bs.contains("indent") || bs == "1" || bs == "2" || bs == "3"
        "eol" -> bs.contains("eol") || bs == "1" || bs == "2" || bs == "3"
        "start" -> bs.contains("start") || bs.contains("nostop") || bs == "2" || bs == "3"
        else -> bs.contains("nostop") || bs == "3"
    }
}

/** Undoes one typed character in Replace mode: puts back what it replaced. The cursor is on the character. */
private fun Engine.replaceDoBs() {
    if (replacedChars.isEmpty()) return
    val orig = replacedChars.removeAt(replacedChars.size - 1)
    val t = curText()
    if (col >= t.length) return
    val len = TextUtil.charLen(t, col)
    if (orig == REPL_NL) { replacedChars.add(orig); return }
    if (orig == null) deleteText(line, col, line, col + len)
    else if (orig.indexOf('\u0001') >= 0) {
        // Virtual Replace: the typed character and its padding go, the original characters come back
        val sep = orig.indexOf('\u0001')
        val pad = orig.substring(sep + 1).toInt()
        replaceText(line, col, line, minOf(t.length, col + len + pad), orig.substring(0, sep))
    } else replaceText(line, col, line, col + len, orig)
}

private fun Engine.insBsOne() {
    col = TextUtil.prevCol(curText(), col)
    if (mode == Mode.REPLACE) {
        if (line != insStartLine || col >= insStartCol) replaceDoBs()
    } else {
        val t = curText()
        deleteText(line, col, line, col + TextUtil.charLen(t, col))
    }
}

/** Vim's ins_bs(): <BS>, CTRL-W and CTRL-U. */
private fun Engine.insBs(what: Int, key: Key) {
    if ((line == 0 && col == 0) ||
        (!canBs("start") && (insertArrowUsed || (line == insOrigStartLine && col <= insOrigStartCol))) ||
        (!canBs("indent") && !insertArrowUsed && aiCol > 0 && col <= aiCol) ||
        (!canBs("eol") && col == 0)) throw Beep
    stopArrow()
    val inIndent = inIndent()
    val stepBefore = undoOpen
    val posBefore = Pos(line, col)
    saveForUndo()
    if (col == 0) {
        // delete the line break
        val lnum = insStartLine
        if (line == lnum) { insStartLine--; insStartCol = buffer.lineLength(insStartLine) }
        var nlTyped = false
        if (mode == Mode.REPLACE && replacedChars.isNotEmpty() && replacedChars[replacedChars.size - 1] == REPL_NL) {
            replacedChars.removeAt(replacedChars.size - 1); nlTyped = true
        }
        if (mode == Mode.REPLACE && line <= lnum) {
            line--; col = buffer.lineLength(line)
        } else if (mode == Mode.REPLACE && !nlTyped && insVReplace) {
            line--; col = buffer.lineLength(line)
        } else {
            val pl = buffer.lineLength(line - 1)
            deleteText(line - 1, pl, line, 0, MARKS_JOIN)
            line--
            col = pl
        }
        aiPending = false
    } else {
        var mincol = 0
        if (what == BS_LINE && options.autoindent) {
            val f = TextUtil.firstNonBlank(curText())
            if (f < col) mincol = f
        }
        val t0 = curText()
        val softTabs = options.softTabs
        if (what == BS_CHAR && ((options.smarttab && inIndent) ||
                (softTabs != 0 && (t0[col - 1] == '\t' || (t0[col - 1] == ' ' && (!insertedSpace || insertArrowUsed)))))) {
            insertedSpace = false
            // delete one 'softtabstop' (or 'shiftwidth'): find the start of the white space and the wanted column
            var vcol = 0
            var spaceCol = 0; var spaceVcol = 0
            var prevSpace = false
            var p = 0
            while (p < col) {
                val curSpace = TextUtil.isBlank(t0[p])
                if (!prevSpace && curSpace) { spaceCol = p; spaceVcol = vcol }
                vcol += TextUtil.widthAt(t0, p, vcol, ts)
                p += TextUtil.charLen(t0, p)
                prevSpace = curSpace
            }
            var want = if (vcol > 0) vcol - 1 else 0
            want = if (options.smarttab && inIndent) want - want % options.sw else TextUtil.tabStart(want, softTabs)
            while (spaceCol < t0.length) {
                val size = TextUtil.widthAt(t0, spaceCol, spaceVcol, ts)
                if (spaceVcol + size > want) break
                spaceVcol += size
                spaceCol += TextUtil.charLen(t0, spaceCol)
            }
            while (col > spaceCol) insBsOne()
            while (spaceVcol < want) {
                if (line == insOrigStartLine && col < insOrigStartCol) insOrigStartCol = col
                insertText(line, col, " "); col++
                if (mode == Mode.REPLACE) replacedChars.add(null)
                spaceVcol++
            }
        } else {
            // delete up to the starting point, the start of the line or the previous word
            var wordClass = false
            var cclass = if (col < t0.length) mbClass(t0.codePointAt(col)) else 0
            var notSpace = false
            do {
                val t = curText()
                col = TextUtil.prevCol(t, col)
                val cc = t.codePointAt(col)
                val prevClass = cclass
                cclass = mbClass(cc)
                val isSpace = cc == ' '.code || cc == '\t'.code
                if (what == BS_WORD && !notSpace && !isSpace) {
                    notSpace = true
                    wordClass = isWordChar(cc)
                } else if (what == BS_WORD && notSpace && (isSpace || isWordChar(cc) != wordClass || prevClass != cclass)) {
                    col += TextUtil.charLen(t, col)
                    break
                }
                if (mode == Mode.REPLACE) replaceDoBs()
                else deleteText(line, col, line, col + TextUtil.charLen(t, col))
                if (what == BS_CHAR) break
            } while (col > mincol && (canBs("nostop") || line != insOrigStartLine || col != insOrigStartCol))
        }
    }
    didSi = false; canSi = false; canSiBack = false
    if (col <= 1) aiPending = false
    if (line == insOrigStartLine && col < insOrigStartCol) insOrigStartCol = col
    // the undo entry remembers the cursor from before the backspace
    undoOpen?.let { if (it !== stepBefore) it.cursorBefore = posBefore }
    redoAdd(key)
}

/** Vim's mb_get_class(): word class of a character for CTRL-W (blank 0, punctuation 1, word 2, others by script). */
private fun Engine.mbClass(cp: Int): Int =
    if (cp < 0x100) { if (cp == ' '.code || cp == '\t'.code || cp == 0) 0 else if (options.keywordTable[cp]) 2 else 1 } else charClass(cp, false)

private fun Engine.isWordChar(cp: Int): Boolean = if (cp < 0x100) options.keywordTable[cp] else charClass(cp, false) >= 2

private fun Engine.insDel() {
    stopArrow()
    val t = curText()
    var ok = true
    if (col >= t.length) {
        if (line < lastLine && canBs("eol")) deleteText(line, t.length, line + 1, 0, MARKS_JOIN) else ok = false
    } else deleteText(line, col, line, col + TextUtil.charLen(t, col))
    aiPending = false; didSi = false; canSi = false; canSiBack = false
    redoAdd(Key.DEL)
    if (!ok) throw Beep
}

/** Vim's change_indent() for CTRL-T, CTRL-D, 0 CTRL-D and ^ CTRL-D. */
private fun Engine.insShift(k: Key, lastc: Int) {
    stopArrow()
    redoAdd(k)
    val right = k.code == 20
    var setZero = false
    if (!right && (lastc == '0'.code || lastc == '^'.code) && col > 0) {
        val t = curText()
        if (t[col - 1].code == lastc) {
            col--
            if (mode == Mode.REPLACE) replaceDoBs() else deleteText(line, col, line, col + 1)
            if (lastc == '^'.code) oldIndent = TextUtil.indentOf(curText(), ts)
            setZero = true
        }
    }
    val t = curText()
    val fnb = TextUtil.firstNonBlank(t)
    val cur = TextUtil.indentOf(t, ts)
    val vc = TextUtil.vcol(t, col, ts)
    val rel = col - fnb // offset from the first non-blank; negative: inside the indent
    val vInIndent = cur - vc
    val ni: Int = if (setZero) 0 else shiftedIndent(cur, !right, true, 1)
    val indLen = setIndent(line, ni)
    val less = fnb - indLen
    val nt = curText()
    if (rel >= 0) {
        col = minOf(rel + indLen, nt.length)
    } else {
        val wantV = maxOf(0, ni - vInIndent)
        col = minOf(TextUtil.colAtVcol(nt, wantV, ts), indLen)
    }
    if (rel <= 0) { if (line == insStartLine) insStartCol = 0; aiCol = 0 }
    else {
        if (line == insStartLine && insStartCol != 0) insStartCol = if (insStartCol <= less) 0 else insStartCol - less
        aiCol = if (aiCol <= less) 0 else aiCol - less
    }
    if (line == insOrigStartLine && line == insStartLine && insOrigStartCol > insStartCol) insOrigStartCol = insStartCol
    if (aiPending && !TextUtil.isWhiteLine(curText())) aiPending = false
    didSi = false; canSi = false; canSiBack = false
}

/** Vim's ins_eol(): <CR> or <NL>. */
private fun Engine.insEol() {
    stopArrow()
    if (mode == Mode.REPLACE && !insVReplace) replacedChars.add(REPL_NL)
    redoAdd(Key.NL)
    openLineFull(true, if (options.formatoptions.contains('r')) OL_DO_COM else 0, oldIndent, true)
    oldIndent = 0
}

/** CTRL-E / CTRL-Y: insert the character below / above the cursor. */
private fun Engine.insCopyChar(l: Int) {
    val cp = copyCharFrom(l)
    if (cp == 0) throw Beep
    stopArrow()
    if (cp < 256 && !Character.isLetterOrDigit(cp)) redoAdd(Key(22))
    insertTyped(cp, ctrlv = false, noFormat = true)
    insLastChar = 22
}

/** The character of line [l] at the display column of the cursor, 0 when there is none (Vim's ins_copychar()). */
internal fun Engine.copyCharFrom(l: Int): Int {
    if (l < 0 || l > lastLine) return 0
    val v = TextUtil.vcol(curText(), col, ts)
    val t = lineText(l)
    var p = 0; var prev = 0; var cv = 0
    while (cv < v && p < t.length) {
        prev = p
        cv += TextUtil.widthAt(t, p, cv, ts)
        p += TextUtil.charLen(t, p)
    }
    if (cv > v) p = prev
    return if (p < t.length) t.codePointAt(p) else 0
}
