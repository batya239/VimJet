package org.vimjet.engine

internal enum class Op(val letter: Char) {
    DELETE('d'), CHANGE('c'), YANK('y'), SHIFT_LEFT('<'), SHIFT_RIGHT('>'), INDENT('='), FILTER('!'),
    TILDE('~'), LOWER('u'), UPPER('U'), ROT13('?'), FORMAT('q'), FORMAT_KEEP('w'), JOIN('J'), JOIN_NOSPACE('j'),
}

/**
 * The text an operator works on.
 * CHAR: from (sl, sc) up to but excluding (el, ec). LINE: whole lines sl..el (sc keeps the start column for the
 * cursor). BLOCK: lines sl..el, display columns vs..ve inclusive ([toEol]: up to the end of each line).
 */
internal class Region(val type: RegType, val sl: Int, val sc: Int, val el: Int, val ec: Int, val vs: Int = 0, val ve: Int = 0, val toEol: Boolean = false,
                      /** An exclusive motion that ended in column 1 was moved back to the end of the previous line. */
                      val endAdjusted: Boolean = false)

/** Columns of one line covered by a block: chars [sCol, eCol), with [startPad]/[endPad] cells of half-covered wide chars. */
internal class BlockCols(val sCol: Int, val eCol: Int, val startPad: Int, val endPad: Int, val leftKeep: Int, val rightKeep: Int, val short: Boolean)

internal fun Engine.blockCols(t: String, vs: Int, ve: Int, toEol: Boolean): BlockCols {
    var v = 0
    var i = 0
    val n = t.length
    var sCol = -1; var startPad = 0; var leftKeep = 0
    while (i < n) {
        val w = TextUtil.widthAt(t, i, v, ts)
        if (v + w > vs) {
            if (v < vs) { startPad = v + w - vs; leftKeep = vs - v; sCol = i }
            else sCol = i
            break
        }
        v += w
        i += TextUtil.charLen(t, i)
    }
    if (sCol < 0) return BlockCols(n, n, 0, 0, 0, 0, true)
    if (toEol) return BlockCols(sCol, n, startPad, 0, leftKeep, 0, false)
    var eCol = sCol
    var endPad = 0; var rightKeep = 0
    while (i < n) {
        val w = TextUtil.widthAt(t, i, v, ts)
        if (v > ve) break
        if (v + w - 1 > ve) {
            // char sticks out on the right
            if (i == sCol && startPad > 0) { startPad = ve - vs + 1; rightKeep = v + w - 1 - ve; eCol = i + TextUtil.charLen(t, i) }
            else { endPad = ve - v + 1; rightKeep = v + w - 1 - ve; eCol = i + TextUtil.charLen(t, i) }
            break
        }
        v += w
        i += TextUtil.charLen(t, i)
        eCol = i
    }
    return BlockCols(sCol, eCol, startPad, endPad, leftKeep, rightKeep, false)
}

/** Text of the block part of a line, as it is yanked (half-covered Tabs become spaces). */
private fun Engine.blockText(t: String, b: BlockCols): String {
    if (b.short) return ""
    if (b.startPad == 0 && b.endPad == 0) return t.substring(b.sCol, b.eCol)
    val sb = StringBuilder()
    var from = b.sCol; var to = b.eCol
    if (b.startPad > 0) { sb.append(" ".repeat(b.startPad)); from += TextUtil.charLen(t, from) }
    if (b.endPad > 0) to = TextUtil.prevCol(t, to)
    if (to > from) sb.append(t, from, to)
    if (b.endPad > 0) sb.append(" ".repeat(b.endPad))
    return sb.toString()
}

internal fun Engine.regionRegister(r: Region): Register = when (r.type) {
    RegType.LINE -> {
        val l = ArrayList<String>(r.el - r.sl + 1)
        for (i in r.sl..r.el) l.add(lineText(i))
        Register(l, RegType.LINE)
    }
    RegType.CHAR -> Register(buffer.text(r.sl, r.sc, r.el, r.ec).split('\n'), RegType.CHAR)
    RegType.BLOCK -> {
        val l = ArrayList<String>(r.el - r.sl + 1)
        // a block up to the end of the lines ends at the end of the longest line
        var endVcol = r.ve
        if (r.toEol) { endVcol = 0; for (i in r.sl..r.el) endVcol = maxOf(endVcol, TextUtil.displayWidth(lineText(i), ts)) }
        for (i in r.sl..r.el) {
            val t = lineText(i)
            val b = blockCols(t, r.vs, r.ve, r.toEol)
            // a line that ends before the block is yanked as white space of the block width
            l.add(if (b.short) (if (TextUtil.displayWidth(t, ts) < r.vs) " ".repeat(maxOf(0, endVcol - r.vs + 1)) else "") else blockText(t, b))
        }
        Register(l, RegType.BLOCK, if (r.toEol) maxOf(1, endVcol - r.vs) else r.ve - r.vs + 1)
    }
}

internal fun Engine.applyOperator(op: Op, r: Region, reg: Char?, count: Int, reg1: Boolean, fromVisual: Boolean) {
    // Vim saves the whole range for undo at once; only a change to a single line can be taken back with "U"
    val several = r.el > r.sl || op == Op.INDENT || op == Op.JOIN || op == Op.JOIN_NOSPACE
    if (several) uSuppress++
    try {
        bulk(op != Op.YANK && r.el - r.sl >= BULK_MIN - 1) { applyOperatorInner(op, r, reg, count, reg1, fromVisual) }
    } finally { if (several) uSuppress-- }
}

private fun Engine.applyOperatorInner(op: Op, r: Region, reg: Char?, count: Int, reg1: Boolean, fromVisual: Boolean) {
    // a register that cannot be written to
    if (reg != null && (op == Op.YANK || op == Op.DELETE || op == Op.CHANGE) && reg in ".:%/=") throw Beep
    // Vim saves the text for undo before it knows whether the operator changes anything
    if (op != Op.YANK && op != Op.FILTER && op != Op.DELETE && op != Op.CHANGE && op != Op.FORMAT && op != Op.FORMAT_KEEP) saveForUndo()
    when (op) {
        Op.YANK -> opYank(r, reg)
        Op.DELETE -> opDelete(r, reg, reg1)
        Op.CHANGE -> opChange(r, reg, reg1, count)
        Op.SHIFT_LEFT, Op.SHIFT_RIGHT -> opShift(r, op == Op.SHIFT_RIGHT, if (fromVisual) count else 1)
        Op.TILDE, Op.LOWER, Op.UPPER, Op.ROT13 -> opCase(r, op)
        Op.JOIN, Op.JOIN_NOSPACE -> {
            var n = r.el - r.sl + 1
            if (n < 2) n = 2
            line = r.sl
            if (r.sl + n - 1 > lastLine) throw Beep
            joinLines(n, op == Op.JOIN)
        }
        Op.FORMAT, Op.FORMAT_KEEP -> opFormat(r, op == Op.FORMAT_KEEP, opCursorStart)
        Op.INDENT -> opIndent(r)
        Op.FILTER -> {
            val range = if (r.sl == r.el) "." else ".,.+" + (r.el - r.sl)
            startCmdline(':', if (fromVisual) "'<,'>!" else "$range!") { text -> if (text != null) exCommandLine(text) }
        }
    }
}

private fun Engine.setChangeMarks(sl: Int, sc: Int, el: Int, ec: Int) {
    setMark('[', sl, sc); setMark(']', el, ec)
}

private fun Engine.opYank(r: Region, reg: Char?) {
    if (r.type == RegType.CHAR && r.sl == r.el && r.sc == r.ec) return
    registers.yank(reg, regionRegister(r))
    when (r.type) {
        RegType.LINE -> setChangeMarks(r.sl, 0, r.el, maxOf(0, buffer.lineLength(r.el) - 1))
        RegType.CHAR -> {
            var el = r.el; var ec = r.ec
            if (ec > 0) ec = TextUtil.prevCol(lineText(el), ec) else if (el > r.sl) { el--; ec = buffer.lineLength(el) }
            setChangeMarks(r.sl, r.sc, el, ec)
        }
        RegType.BLOCK -> {
            val t = lineText(r.el)
            val b = blockCols(t, r.vs, r.ve, r.toEol)
            setChangeMarks(r.sl, col, r.el, maxOf(0, b.eCol - 1))
        }
    }
    updateCurswant()
}

private fun Engine.deleteBlock(r: Region) {
    for (i in r.sl..r.el) {
        val t = lineText(i)
        val b = blockCols(t, r.vs, r.ve, r.toEol)
        if (b.short) continue
        val keep = " ".repeat(b.leftKeep) + " ".repeat(b.rightKeep)
        if (keep.isEmpty()) deleteText(i, b.sCol, i, b.eCol) else replaceText(i, b.sCol, i, b.eCol, keep)
    }
}

internal fun Engine.opDelete(r: Region, reg: Char?, reg1: Boolean) {
    if (r.type == RegType.CHAR && r.sl == r.el && r.sc == r.ec) { clampCursor(); updateCurswant(); return }
    val multi = r.type == RegType.LINE || r.el > r.sl
    if (reg != '_') registers.delete(reg, regionRegister(r), multi, reg1)
    when (r.type) {
        RegType.LINE -> {
            deleteLines(r.sl, r.el)
            uLine = -1 // no "U" after "dd"
            line = minOf(r.sl, lastLine)
            gotoFirstNonBlank()
            setChangeMarks(line, 0, line, 0)
        }
        RegType.CHAR -> {
            deleteText(r.sl, r.sc, r.el, r.ec, MARKS_JOIN)
            line = r.sl; col = r.sc
            setChangeMarks(line, col, line, col)
        }
        RegType.BLOCK -> {
            deleteBlock(r)
            line = r.sl
            col = minOf(TextUtil.colAtVcol(curText(), r.vs, ts), buffer.lineLength(line))
            setChangeMarks(r.sl, col, r.el, col)
        }
    }
    recordChangePos(line, minOf(col, buffer.lineLength(line)))
    clampCursor()
    updateCurswant()
}

private fun Engine.opChange(r: Region, reg: Char?, reg1: Boolean, count: Int) {
    when (r.type) {
        RegType.LINE -> {
            if (reg != '_') registers.delete(reg, regionRegister(r), true, reg1)
            val first = lineText(r.sl)
            val indent = if (options.autoindent) first.substring(0, TextUtil.firstNonBlank(first)) else ""
            line = r.sl; col = 0
            if (r.el > r.sl) { deleteLines(r.sl + 1, r.el); uLine = -1 }
            setLine(r.sl, indent)
            line = r.sl; col = indent.length
            startInsert('c', 1)
            if (options.autoindent) { aiPending = true; aiCol = col }
            if (options.smartindent) canSi = true
        }
        RegType.CHAR -> {
            if (!(r.sl == r.el && r.sc == r.ec)) {
                if (reg != '_') registers.delete(reg, regionRegister(r), r.el > r.sl, reg1)
                deleteText(r.sl, r.sc, r.el, r.ec, MARKS_JOIN)
            }
            line = r.sl; col = r.sc
            startInsert('c', 1)
        }
        RegType.BLOCK -> {
            if (reg != '_') registers.delete(reg, regionRegister(r), r.el > r.sl, reg1)
            val orig = lineText(r.sl)
            deleteBlock(r)
            line = r.sl
            val t = curText()
            col = minOf(TextUtil.colAtVcol(t, r.vs, ts), t.length)
            startInsert('c', 1)
            if (r.el > r.sl && TextUtil.displayWidth(orig, ts) > r.vs) blockInsert = Engine.BlockInsert(r.sl, r.el, r.vs, false, false, curText(), col, r.vs)
        }
    }
}

/**
 * Vim's shift_line(): the new indent for an indent of [cur] cells shifted [amount] times. With 'shiftwidth' zero and
 * 'vartabstop' set the shift goes from tab stop to tab stop.
 */
internal fun Engine.shiftedIndent(cur: Int, left: Boolean, round: Boolean, amountIn: Int): Int {
    val stops = options.vts
    if (options.shiftwidth != 0 || stops == null) {
        val sw = if (options.shiftwidth != 0) options.shiftwidth else options.tabstop
        var amount = amountIn
        if (round) {
            var i = cur / sw
            if (cur % sw != 0 && left) amount--
            if (left) { i -= amount; if (i < 0) i = 0 } else i += amount
            return i * sw
        }
        return if (left) maxOf(0, cur - sw * amount) else cur + sw * amount
    }
    fun width(i: Int) = if (i <= stops.size) stops[i - 1] else stops[stops.size - 1]
    fun sum(index: Int): Int {
        var s = 0
        var i = 1
        while (i <= index && i <= stops.size) { s += stops[i - 1]; i++ }
        if (i <= index) s += stops[stops.size - 1] * (index - stops.size)
        return s
    }
    // the tab stop at or to the left of the current indent
    var vtsi = 0
    var vtsIndent = 0
    var w = 0
    while (vtsIndent <= cur) { vtsi++; w = width(vtsi); vtsIndent += w }
    vtsIndent -= w
    vtsi--
    val offset = cur - vtsIndent
    return if (round) {
        if (left) { if (offset == 0) sum(vtsi - amountIn) else sum(vtsi - (amountIn - 1)) } else sum(vtsi + amountIn)
    } else {
        if (left) { if (amountIn > vtsi) 0 else sum(vtsi - amountIn) + offset } else sum(vtsi + amountIn) + offset
    }
}

private fun Engine.shiftLine(l: Int, right: Boolean, amount: Int) {
    val t = lineText(l)
    if (t.isEmpty()) return
    val ni = shiftedIndent(TextUtil.indentOf(t, ts), !right, options.shiftround, amount)
    val body = t.substring(TextUtil.firstNonBlank(t))
    setLine(l, TextUtil.makeIndent(ni, ts, options.expandtab) + body)
}

internal fun Engine.opShift(r: Region, right: Boolean, amount: Int) {
    if (r.type == RegType.BLOCK) {
        val sw = options.sw
        for (i in r.sl..r.el) {
            val t = lineText(i)
            val b = blockCols(t, r.vs, r.ve, r.toEol)
            if (b.short) continue
            if (right) {
                // insert white space before the block text
                var ws = b.sCol
                while (ws < t.length && TextUtil.isBlank(t[ws])) ws++
                val startV = TextUtil.vcol(t, b.sCol, ts)
                val endV = TextUtil.vcol(t, ws, ts) + sw * amount
                val fill = if (options.expandtab) " ".repeat(endV - startV) else {
                    TextUtil.fillTo(startV, endV, ts)
                }
                replaceText(i, b.sCol, i, ws, fill)
            } else {
                var ws = b.sCol
                while (ws < t.length && TextUtil.isBlank(t[ws])) ws++
                val startV = TextUtil.vcol(t, b.sCol, ts)
                val curV = TextUtil.vcol(t, ws, ts)
                val endV = maxOf(startV, curV - sw * amount)
                replaceText(i, b.sCol, i, ws, " ".repeat(endV - startV))
            }
        }
        line = r.sl
        col = minOf(TextUtil.colAtVcol(curText(), r.vs, ts), maxCol(curText()))
    } else {
        for (i in r.sl..r.el) shiftLine(i, right, amount)
        line = r.sl
        gotoFirstNonBlank()
    }
    setChangeMarks(r.sl, 0, r.el, maxOf(0, buffer.lineLength(r.el) - (if (r.type == RegType.BLOCK) 1 else 0)))
    recordChangePos(r.el, 0)
    updateCurswant()
}

private fun caseChange(s: String, op: Op): String {
    val sb = StringBuilder(s.length)
    var i = 0
    while (i < s.length) {
        val cp = s.codePointAt(i)
        val n: Int = when (op) {
            Op.UPPER -> if (cp == 0xdf) 0x1e9e else Character.toUpperCase(cp)
            Op.LOWER -> Character.toLowerCase(cp)
            Op.ROT13 -> when (cp) {
                in 'a'.code..'z'.code -> 'a'.code + (cp - 'a'.code + 13) % 26
                in 'A'.code..'Z'.code -> 'A'.code + (cp - 'A'.code + 13) % 26
                else -> cp
            }
            else -> if (cp == 0xdf) 0x1e9e else if (Character.isUpperCase(cp)) Character.toLowerCase(cp) else if (Character.isLowerCase(cp)) Character.toUpperCase(cp) else cp
        }
        sb.appendCodePoint(n)
        i += Character.charCount(cp)
    }
    return sb.toString()
}

private fun Engine.caseRange(l: Int, from: Int, to: Int, op: Op) {
    if (to <= from) return
    val t = lineText(l)
    val seg = t.substring(from, to)
    val n = caseChange(seg, op)
    if (n != seg) setLineRange(l, from, to, n)
}

private fun Engine.opCase(r: Region, op: Op) {
    when (r.type) {
        RegType.LINE -> for (i in r.sl..r.el) caseRange(i, 0, buffer.lineLength(i), op)
        RegType.CHAR -> {
            for (i in r.sl..minOf(r.el, lastLine)) {
                val from = if (i == r.sl) r.sc else 0
                val to = if (i == r.el) r.ec else buffer.lineLength(i)
                caseRange(i, from, to, op)
            }
        }
        RegType.BLOCK -> for (i in r.sl..r.el) {
            val b = blockCols(lineText(i), r.vs, r.ve, r.toEol)
            if (!b.short) caseRange(i, b.sCol, b.eCol, op)
        }
    }
    line = r.sl
    if (r.type == RegType.CHAR) col = r.sc
    else if (r.type == RegType.BLOCK) col = minOf(TextUtil.colAtVcol(curText(), r.vs, ts), maxCol(curText()))
    var el = r.el; var ec = r.ec
    if (r.type == RegType.CHAR) { if (ec > 0) ec-- else if (el > r.sl) { el--; ec = buffer.lineLength(el) } } else ec = maxOf(0, buffer.lineLength(el) - 1)
    setChangeMarks(r.sl, if (r.type == RegType.CHAR) r.sc else 0, el, ec)
    recordChangePos(r.sl, col)
    clampCursor()
    updateCurswant()
}

/** `~` without 'tildeop': switch case of [count] characters and move right. */
internal fun Engine.tildeCommand(count: Int) {
    val t = curText()
    if (t.isEmpty()) throw Beep
    var end = col
    var n = count
    while (n-- > 0 && end < t.length) end += TextUtil.charLen(t, end)
    val startCol = col
    caseRange(line, col, end, Op.TILDE)
    setChangeMarks(line, startCol, line, end)
    recordChangePos(line, startCol)
    col = minOf(end, maxCol(curText()))
    updateCurswant()
}

internal fun Engine.joinCommand(countIn: Int, insertSpace: Boolean) {
    var count = maxOf(2, countIn)
    if (line + count - 1 > lastLine) {
        if (countIn <= 2) throw Beep
        count = lastLine - line + 1
        if (count < 2) throw Beep
    }
    uSuppress++
    try { joinLines(count, insertSpace) } finally { uSuppress-- }
}

private fun Engine.opIndent(r: Region) {
    // A small approximation of C indenting: follow the previous non-blank line, one level deeper after a '{'
    // and one level back for a line starting with '}'.
    val sw = options.sw
    for (l in r.sl..r.el) {
        val t = lineText(l)
        if (TextUtil.isWhiteLine(t)) { if (t.isNotEmpty()) setLine(l, ""); continue }
        var p = l - 1
        while (p >= 0 && TextUtil.isWhiteLine(lineText(p))) p--
        var ind = 0
        if (p >= 0) {
            val pt = lineText(p)
            ind = TextUtil.indentOf(pt, ts)
            val trimmed = pt.trimEnd()
            if (trimmed.endsWith("{")) ind += sw
        } else ind = if (l == r.sl) TextUtil.indentOf(t, ts) else 0
        val body = t.substring(TextUtil.firstNonBlank(t))
        if (body.startsWith("}")) ind = maxOf(0, ind - sw)
        if (p < 0 && l == 0) ind = 0
        setLine(l, TextUtil.makeIndent(ind, ts, options.expandtab) + body)
    }
    line = r.sl
    gotoFirstNonBlank()
    setChangeMarks(r.sl, 0, r.el, 0)
    updateCurswant()
}

// ---- put -------------------------------------------------------------------------------------------------------------

internal fun Engine.putCommand(regName: Char?, count: Int, before: Boolean, cursorAfter: Boolean, indent: Boolean, noTrail: Boolean = false) {
    var r = registers.get(regName)
    // zp / zP: a block is put without the padding that makes its lines equally wide
    if (noTrail && r != null && r.type == RegType.BLOCK) r = Register(r.lines, RegType.BLOCK, 0)
    if (r == null) {
        if (regName == '_') return
        if (regName != null && !Registers.isValidName(regName, false)) throw Beep
        throw VimError("E353: Nothing in register " + (regName ?: '"'))
    }
    putRegister(r, count, before, cursorAfter, indent)
}

internal fun Engine.putRegister(r: Register, count: Int, before: Boolean, cursorAfter: Boolean, indent: Boolean = false) =
    bulk(r.type == RegType.BLOCK && r.lines.size >= BULK_MIN) { putRegisterInner(r, count, before, cursorAfter, indent) }

private fun Engine.putRegisterInner(r: Register, count: Int, before: Boolean, cursorAfter: Boolean, indent: Boolean) {
    when (r.type) {
        RegType.LINE -> {
            var lines: List<String> = r.lines
            if (indent) {
                val curIndent = TextUtil.indentOf(curText(), ts)
                val first = lines.firstOrNull { it.isNotEmpty() } ?: ""
                val delta = curIndent - TextUtil.indentOf(first, ts)
                lines = lines.map { s ->
                    if (s.isEmpty()) s else TextUtil.makeIndent(maxOf(0, TextUtil.indentOf(s, ts) + delta), ts, options.expandtab) + s.substring(TextUtil.firstNonBlank(s))
                }
            }
            if (count > 1) { var chars = 0L; for (x in lines) chars += x.length + 1; checkSize(chars * count); checkSize(lines.size.toLong() * count * 16) }
            val all = if (count == 1) lines else ArrayList<String>(lines.size * count).also { l -> repeat(count) { l.addAll(lines) } }
            val at = if (before) line else line + 1
            insertLines(at, all)
            val lastIns = at + all.size - 1
            setChangeMarks(at, 0, lastIns, maxOf(0, buffer.lineLength(lastIns) - 1))
            if (cursorAfter) { line = minOf(lastIns + 1, lastLine); col = 0 }
            else { line = at; gotoFirstNonBlank() }
            recordChangePos(at, 0)
        }
        RegType.CHAR -> {
            val t = curText()
            val at = if (before || t.isEmpty()) col else minOf(t.length, col + TextUtil.charLen(t, col))
            val one = r.lines.joinToString("\n")
            checkSize(one.length.toLong() * count)
            val text = if (count == 1) one else one.repeat(count)
            if (text.isEmpty()) return
            val l0 = line
            insertText(l0, at, text)
            val nl = text.count { it == '\n' }
            if (nl == 0) {
                setChangeMarks(l0, at, l0, at + text.length - 1)
                col = if (cursorAfter) at + text.length else at + text.length - 1
                if (cursorAfter && col >= buffer.lineLength(l0)) col = buffer.lineLength(l0)
            } else {
                val endLine = l0 + nl
                val endCol = text.length - text.lastIndexOf('\n') - 1
                setChangeMarks(l0, at, endLine, maxOf(0, endCol - 1))
                if (cursorAfter) { line = endLine; col = endCol } else { line = l0; col = at }
            }
            recordChangePos(line, col)
        }
        RegType.BLOCK -> {
            val t0 = curText()
            var vcol = TextUtil.vcol(t0, col, ts)
            if (!before && t0.isNotEmpty()) vcol += TextUtil.widthAt(t0, col, vcol, ts)
            val width = r.width
            val l0 = line
            var firstCol = 0
            var lastEndCol = 0
            for ((i, piece) in r.lines.withIndex()) {
                val l = l0 + i
                if (l > lastLine) insertLines(buffer.lineCount, listOf(""))
                val t = lineText(l)
                val dw = TextUtil.displayWidth(t, ts)
                var c = TextUtil.colAtVcol(t, vcol, ts)
                var prefixPad = 0
                var split = ""
                if (dw < vcol) { prefixPad = vcol - dw; c = t.length }
                else if (c < t.length) {
                    val cv = TextUtil.vcol(t, c, ts)
                    if (cv < vcol) {
                        // inside a Tab: split it into spaces
                        val w = TextUtil.widthAt(t, c, cv, ts)
                        split = " ".repeat(vcol - cv) + "\u0000" + " ".repeat(cv + w - vcol)
                    }
                }
                val hasAfter = c < t.length
                val pw = TextUtil.displayWidth(piece, ts)
                val sb = StringBuilder()
                sb.append(" ".repeat(prefixPad))
                checkSize((piece.length.toLong() + maxOf(0, width - pw)) * count * r.lines.size)
                for (k in 0 until count) {
                    sb.append(piece)
                    if (k < count - 1 || hasAfter) sb.append(" ".repeat(maxOf(0, width - pw)))
                }
                if (split.isNotEmpty()) {
                    val parts = split.split('\u0000')
                    replaceText(l, c, l, c + 1, parts[0] + sb + parts[1])
                    if (i == 0) firstCol = c + parts[0].length
                    lastEndCol = c + parts[0].length + sb.length - 1
                } else {
                    insertText(l, c, sb.toString())
                    if (i == 0) firstCol = c + prefixPad
                    lastEndCol = c + sb.length - 1
                }
            }
            val endLine = l0 + r.lines.size - 1
            setChangeMarks(l0, firstCol, endLine, maxOf(0, lastEndCol))
            if (cursorAfter) {
                line = minOf(endLine + 1, lastLine)
                if (endLine + 1 > lastLine) { line = endLine; col = buffer.lineLength(line) } else col = minOf(firstCol, buffer.lineLength(line))
            } else { line = l0; col = firstCol }
            recordChangePos(l0, firstCol)
        }
    }
    clampCursor()
    updateCurswant()
}

internal fun Engine.visualPut(region: Region, regName: Char?, count: Int, wasLine: Boolean, keepRegister: Boolean) {
    val r = registers.get(regName)
    if (r == null) throw VimError("E353: Nothing in register " + (regName ?: '"'))
    val opStartLine = region.sl; val opStartCol = if (region.type == RegType.CHAR) region.sc else 0
    line = region.sl
    col = if (region.type == RegType.CHAR) region.sc else if (region.type == RegType.BLOCK) TextUtil.colAtVcol(curText(), region.vs, ts) else 0
    val wholeBuffer = region.type == RegType.LINE && region.sl == 0 && region.el == lastLine
    val linesBefore = buffer.lineCount
    opDelete(region, if (keepRegister) '_' else null, false)
    var reg = r
    var forward = false
    // a one-line characterwise register put over a block goes into every line of the block
    if (region.type == RegType.BLOCK && reg.type == RegType.CHAR && reg.lines.size == 1 && region.el > region.sl)
        reg = Register(List(region.el - region.sl + 1) { reg.lines[0] }, RegType.BLOCK, TextUtil.displayWidth(reg.lines[0], ts))
    if (wasLine) {
        if (linesBefore - (region.el - region.sl + 1) < 1 || line < opStartLine || wholeBuffer) forward = true
        if (reg.type != RegType.LINE) reg = Register(reg.lines, RegType.LINE)
        if (wholeBuffer) {
            // the buffer became one empty line: put and remove that line
            putRegister(reg, count, false, false)
            deleteLinesKeepingRegisters(0)
            line = 0; gotoFirstNonBlank(); updateCurswant()
            visualMarksFromPut()
            return
        }
    } else {
        if (region.type == RegType.CHAR && reg.type == RegType.LINE) {
            // split the line and put the lines in between
            val t = curText()
            val c = minOf(opStartCol, t.length)
            insertText(line, c, "\n")
            putRegister(reg, count, false, false)
            visualMarksFromPut()
            return
        }
        if (col < opStartCol || (buffer.lineLength(line) == 0)) forward = true
        if (opStartCol >= buffer.lineLength(line) && buffer.lineLength(line) > 0) forward = true
    }
    putRegister(reg, count, !forward, false)
    visualMarksFromPut()
}

/** After a Visual mode put `gv` selects the text that was put. */
private fun Engine.visualMarksFromPut() {
    val s = marks['['] ?: return
    val e = marks[']'] ?: return
    lastVisualStart = Mark(s.line, s.col); lastVisualEnd = Mark(e.line, e.col)
    if (options.selExclusive) {
        val t = lineText(e.line.coerceIn(0, lastLine))
        val ec = markCol(e)
        if (ec < t.length) lastVisualEnd = newMark(e.line, ec + TextUtil.charLen(t, ec))
    }
}

private fun Engine.deleteLinesKeepingRegisters(l: Int) {
    if (buffer.lineCount > 1) deleteLines(l, l)
}

// ---- r, CTRL-A ------------------------------------------------------------------------------------------------------

internal fun Engine.replaceChars(k: Key, count: Int, literal: Boolean = false) {
    if (!k.isChar || (k == Key.ESC && !literal)) { if (k == Key.ESC) return; throw Beep }
    val t = curText()
    // enough characters?
    var end = col
    var n = 0
    while (n < count && end < t.length) { end += TextUtil.charLen(t, end); n++ }
    if (n < count) throw Beep
    if (!literal && (k == Key.CR || k == Key.NL)) {
        // the characters are deleted and one line break is typed in Insert mode
        deleteText(line, col, line, end)
        startInsert('r', 1)
        dotInsertOpen = false
        insertKey(k); insertKey(Key.ESC)
        return
    }
    if (!literal && k == Key.TAB && (options.expandtab || options.smarttab)) {
        // done as {count}R<Tab><Esc>, which knows how to expand the Tab
        startInsert('R', count, replace = true)
        dotInsertOpen = false
        insertKey(k); insertKey(Key.ESC)
        return
    }
    if (!literal && (k.code == 5 || k.code == 25)) {
        // r CTRL-E / r CTRL-Y: copy the characters from the line below / above
        val startCol = col
        var c = col
        val sb = StringBuilder()
        for (i in 0 until count) {
            col = c
            val cp = copyCharFrom(if (k.code == 5) line + 1 else line - 1)
            val len = TextUtil.charLen(t, c)
            if (cp != 0) sb.appendCodePoint(cp) else sb.append(t, c, c + len)
            c += len
        }
        replaceText(line, startCol, line, end, sb.toString())
        col = maxOf(startCol, TextUtil.prevCol(curText(), startCol + sb.length))
        setChangeMarks(line, startCol, line, col)
        recordChangePos(line, col)
        updateCurswant()
        return
    }
    val rep = (if (k.code == 10) "\u0000" else String(Character.toChars(k.code))).repeat(count)
    // the replacement character is also the "last inserted text"
    val redo = ArrayList<Key>()
    if (literal || k.code < 32) redo.add(Key(22))
    redo.add(k)
    registers.lastInsert = Keys.toRegisterText(redo)
    shared.lastInsertKeys = redo
    val startCol = col
    replaceText(line, col, line, end, rep)
    col = startCol + rep.length - Character.charCount(k.code)
    setChangeMarks(line, startCol, line, col)
    recordChangePos(line, col)
    updateCurswant()
}

internal fun Engine.visualReplace(r: Region, k: Key) = bulk(r.el - r.sl >= BULK_MIN - 1) { visualReplaceInner(r, k) }

private fun Engine.visualReplaceInner(r: Region, k: Key) {
    val ch = if (k.code == 10) "\u0000" else String(Character.toChars(k.code))
    line = r.sl
    col = when (r.type) { RegType.CHAR -> r.sc; RegType.BLOCK -> minOf(TextUtil.colAtVcol(curText(), r.vs, ts), maxCol(curText())); else -> 0 }
    fun rep(l: Int, from: Int, to: Int) {
        if (to <= from) return
        val t = lineText(l)
        val sb = StringBuilder()
        var i = from
        while (i < to) { sb.append(ch); i += TextUtil.charLen(t, i) }
        replaceText(l, from, l, to, sb.toString())
    }
    when (r.type) {
        RegType.LINE -> for (i in r.sl..r.el) rep(i, 0, buffer.lineLength(i))
        RegType.CHAR -> for (i in r.sl..minOf(r.el, lastLine)) {
            val from = if (i == r.sl) r.sc else 0
            val to = if (i == r.el) r.ec else buffer.lineLength(i)
            rep(i, from, to)
        }
        RegType.BLOCK -> for (i in r.sl..r.el) {
            val t = lineText(i)
            val b = blockCols(t, r.vs, r.ve, r.toEol)
            if (b.short) continue
            if (b.startPad > 0 || b.endPad > 0) {
                val w = (if (r.toEol) TextUtil.displayWidth(t, ts) - r.vs else r.ve - r.vs + 1)
                replaceText(i, b.sCol, i, b.eCol, " ".repeat(b.leftKeep) + ch.repeat(maxOf(1, w)) + " ".repeat(b.rightKeep))
            } else rep(i, b.sCol, b.eCol)
        }
    }
    line = r.sl
    col = when (r.type) { RegType.CHAR -> r.sc; RegType.BLOCK -> minOf(TextUtil.colAtVcol(curText(), r.vs, ts), maxCol(curText())); else -> 0 }
    setChangeMarks(r.sl, col, r.el, 0)
    recordChangePos(line, col)
    clampCursor()
    updateCurswant()
}

private val NUM_HEX = Regex("0[xX][0-9a-fA-F]+")
private val NUM_BIN = Regex("0[bB][01]+")

/** Adds [delta] to the number at or after column [from] of line [l]; returns the column of its last digit or -1. */
internal fun Engine.incrementInLine(l: Int, from: Int, delta: Long, limit: Int = Int.MAX_VALUE): Int {
    val t = lineText(l)
    val nf = options.nrformats
    val hex = nf.contains("hex"); val bin = nf.contains("bin"); val oct = nf.contains("octal")
    val alpha = nf.contains("alpha"); val unsigned = nf.contains("unsigned")
    // candidate tokens ending after `from`
    var bestS = -1; var bestE = -1; var kind = 'd'
    fun consider(s: Int, e: Int, k: Char) {
        if (e <= from || s >= limit) return
        if (bestS < 0 || s < bestS || (s == bestS && e > bestE)) { bestS = s; bestE = e; kind = k }
    }
    if (hex) for (m in NUM_HEX.findAll(t)) { if (m.range.last + 1 > from) { consider(m.range.first, m.range.last + 1, 'x'); break } }
    if (bin) for (m in NUM_BIN.findAll(t)) { if (m.range.last + 1 > from) { consider(m.range.first, m.range.last + 1, 'b'); break } }
    // decimal: first digit run ending after `from`
    run {
        var i = 0
        while (i < t.length) {
            if (t[i].isDigit() && t[i] < '\u0080') {
                var e = i
                while (e < t.length && t[e] in '0'..'9') e++
                if (e > from) {
                    // a hex/bin token that covers this run wins when it starts earlier or at the same place
                    if (!(bestS >= 0 && bestS <= i && bestE >= e)) { bestS = i; bestE = e; kind = 'd' }
                    else if (bestS > i) { bestS = i; bestE = e; kind = 'd' }
                    break
                }
                i = e
            } else i++
        }
    }
    if (bestS < 0 || bestS >= limit) {
        if (alpha && from < t.length && t[from].isLetter() && t[from] < '\u0080') {
            val c = t[from]
            val base = if (c.isUpperCase()) 'A' else 'a'
            val n = (c - base + delta).coerceIn(0, 25)
            replaceText(l, from, l, from + 1, (base + n.toInt()).toString())
            return from
        }
        return -1
    }
    if (alpha && from < bestS && from < t.length && t[from].isLetter() && t[from] < '\u0080') {
        // a letter under the cursor comes first
        val c = t[from]
        val base = if (c.isUpperCase()) 'A' else 'a'
        val n = (c - base + delta).coerceIn(0, 25)
        replaceText(l, from, l, from + 1, (base + n.toInt()).toString())
        return from
    }
    if (bestE > limit) {
        // in Visual mode only the selected part of the number counts
        bestE = limit
        if ((kind == 'x' || kind == 'b') && bestE - bestS <= 2) { kind = 'd'; bestE = bestS + 1 }
        if (bestE <= bestS) return -1
    }
    val tok = t.substring(bestS, bestE)
    val newTok: String
    var s = bestS
    when (kind) {
        'x' -> {
            val digits = tok.substring(2)
            val v = java.lang.Long.parseUnsignedLong(digits.takeLast(16), 16) + delta
            var h = java.lang.Long.toHexString(v)
            if (digits.any { it in 'A'..'F' } || (digits.none { it in 'a'..'f' } && tok[1] == 'X')) h = h.uppercase()
            if (h.length < digits.length) h = "0".repeat(digits.length - h.length) + h
            newTok = tok.substring(0, 2) + h
        }
        'b' -> {
            val digits = tok.substring(2)
            val v = java.lang.Long.parseUnsignedLong(digits.takeLast(64), 2) + delta
            var b = java.lang.Long.toBinaryString(v)
            if (b.length < digits.length) b = "0".repeat(digits.length - b.length) + b
            newTok = tok.substring(0, 2) + b
        }
        else -> {
            if (oct && tok.length > 1 && tok[0] == '0' && tok.all { it in '0'..'7' }) {
                val v = java.lang.Long.parseUnsignedLong(tok.takeLast(21), 8) + delta
                var o = java.lang.Long.toOctalString(v)
                if (o.length < tok.length) o = "0".repeat(tok.length - o.length) + o
                if (!o.startsWith("0")) o = "0$o" // an octal number keeps its leading zero
                newTok = o
            } else {
                var neg = false
                if (!unsigned && s > 0 && t[s - 1] == '-' && !(nf.contains("blank") && s > 1 && !t[s - 2].isWhitespace())) { neg = true; s-- }
                // Vim computes with an unsigned 64-bit magnitude and a sign; overflow wraps into the other sign
                val umax = java.math.BigInteger("18446744073709551615")
                val two64 = umax.add(java.math.BigInteger.ONE)
                var mag = try { java.math.BigInteger(tok) } catch (e: NumberFormatException) { java.math.BigInteger.ZERO }
                if (mag > umax) mag = umax
                var negative = neg
                val subtract = (delta < 0) != negative
                val cnt = java.math.BigInteger.valueOf(delta).abs()
                var n = (if (subtract) mag.subtract(cnt) else mag.add(cnt)).mod(two64)
                if (subtract) { if (n > mag) { n = java.math.BigInteger.ONE.add(n.xor(umax)).mod(two64); negative = !negative } }
                else if (n < mag) { n = n.xor(umax); negative = !negative }
                if (n.signum() == 0) negative = false
                if (unsigned && negative) { n = if (subtract) java.math.BigInteger.ZERO else umax; negative = false }
                val v = if (negative) n.negate() else n
                var body = v.abs().toString()
                // leading zeros are kept, but not when 'nrformats' has "octal" (a number with 8 or 9 is decimal then)
                val zeros = tok.length > 1 && tok[0] == '0' && !oct
                if (zeros && body.length < tok.length) body = "0".repeat(tok.length - body.length) + body
                newTok = (if (v.signum() < 0) "-" else "") + body
            }
        }
    }
    replaceText(l, s, l, bestE, newTok)
    return s + newTok.length - 1
}

internal fun Engine.incrementCommand(delta: Int, unused: Boolean) {
    val c = incrementInLine(line, col, delta.toLong())
    if (c < 0) throw Beep
    col = c
    setChangeMarks(line, c, line, c)
    recordChangePos(line, c)
    updateCurswant()
}

internal fun Engine.visualIncrement(r: Region, delta: Int, progressive: Boolean) =
    bulk(r.el - r.sl >= BULK_MIN - 1) { visualIncrementInner(r, delta, progressive) }

private fun Engine.visualIncrementInner(r: Region, delta: Int, progressive: Boolean) {
    var step = delta.toLong()
    var any = false
    line = r.sl
    col = when (r.type) { RegType.CHAR -> r.sc; RegType.BLOCK -> minOf(TextUtil.colAtVcol(curText(), r.vs, ts), maxCol(curText())); else -> 0 }
    for (l in r.sl..minOf(r.el, lastLine)) {
        val t = lineText(l)
        var from = 0; var limit = Int.MAX_VALUE
        when (r.type) {
            RegType.CHAR -> { if (l == r.sl) from = r.sc; if (l == r.el) limit = r.ec }
            RegType.BLOCK -> { val b = blockCols(t, r.vs, r.ve, r.toEol); if (b.short) continue; from = b.sCol; limit = b.eCol }
            else -> {}
        }
        if (r.type == RegType.CHAR && l == r.el && r.ec == 0 && l > r.sl) continue
        // do not start inside the middle of a number that began before the selection: treat `from` literally
        val c = incrementInLine(l, from, step, limit)
        if (c >= 0) { any = true; if (progressive) step += delta }
    }
    line = r.sl
    col = when (r.type) { RegType.CHAR -> r.sc; RegType.BLOCK -> minOf(TextUtil.colAtVcol(curText(), r.vs, ts), maxCol(curText())); else -> 0 }
    clampCursor()
    updateCurswant()
}
