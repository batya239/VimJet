package org.vimjet.engine

// Text formatting: comment leaders ('comments'), opening lines, automatic wrapping at 'textwidth', gq/gw and joining
// lines. The rules follow Vim's open_line(), internal_format(), format_lines() and do_join().

internal const val OL_DELSPACES = 1  // delete spaces after the cursor
internal const val OL_DO_COM = 2     // insert a comment leader
internal const val OL_KEEPTRAIL = 4  // keep trailing spaces
internal const val OL_MARKFIX = 8    // marks behind the break move to the new line
internal const val OL_COM_LIST = 16  // the second line of a list item in a comment gets the list indent
internal const val OL_FORMAT = 32    // called while formatting

internal const val INS_FORMAT = 1
internal const val INS_DO_COM = 2
internal const val INS_COM_LIST = 4

/** One entry of 'comments': the flags and the leader string. */
internal class ComPart(val flags: String, val str: String)

/** A comment leader found at the start of a line: its length and the index of its 'comments' entry. */
internal class Leader(val len: Int, val part: Int)

private fun blank(c: Char) = c == ' ' || c == '\t'

internal fun Engine.commentParts(): List<ComPart> {
    val opt = options.get("comments") as String
    if (opt == comPartsFor) return comParts
    val out = ArrayList<ComPart>()
    val sb = StringBuilder()
    var i = 0
    fun flush() {
        val p = sb.toString()
        sb.setLength(0)
        val c = p.indexOf(':')
        if (c >= 0) out.add(ComPart(p.substring(0, c), p.substring(c + 1)))
    }
    while (i < opt.length) {
        val ch = opt[i]
        if (ch == '\\' && i + 1 < opt.length && opt[i + 1] == ',') { sb.append(','); i += 2; continue }
        if (ch == ',') { flush(); i++; continue }
        sb.append(ch); i++
    }
    if (sb.isNotEmpty()) flush()
    comParts = out
    comPartsFor = opt
    return out
}

/** Vim's get_leader_len(): the length of the comment leader [line] starts with, 0 when there is none. */
internal fun Engine.getLeaderLen(line: String, backward: Boolean, includeSpace: Boolean): Leader {
    val parts = commentParts()
    var i = 0
    var result = 0
    var gotCom = false
    var flagsPart = -1
    var middleMatchLen = 0
    var savedFlags = -1
    val n = line.length
    while (i < n && blank(line[i])) i++
    while (i < n) {
        var foundOne = false
        var lastFlags = ""
        var pi = 0
        while (pi < parts.size) {
            val part = parts[pi]
            if (!gotCom) flagsPart = pi
            val prev = pi
            pi++
            lastFlags = part.flags
            val string = part.str
            // a middle match found earlier is used when this is not a middle or end
            if (middleMatchLen != 0 && part.flags.indexOf('m') < 0 && part.flags.indexOf('e') < 0) break
            if (gotCom && part.flags.indexOf('n') < 0) continue
            if (backward && part.flags.indexOf('O') >= 0) continue
            var sp = 0
            if (string.isNotEmpty() && blank(string[0])) {
                if (i == 0 || !blank(line[i - 1])) continue
                while (sp < string.length && blank(string[sp])) sp++
            }
            var j = 0
            while (sp + j < string.length && i + j < n && string[sp + j] == line[i + j]) j++
            if (sp + j < string.length) continue
            if (part.flags.indexOf('b') >= 0 && i + j < n && !blank(line[i + j])) continue
            if (part.flags.indexOf('m') >= 0) {
                if (middleMatchLen == 0) { middleMatchLen = j; savedFlags = prev }
                continue
            }
            if (middleMatchLen != 0 && j > middleMatchLen) middleMatchLen = 0
            if (middleMatchLen == 0) i += j
            foundOne = true
            break
        }
        if (middleMatchLen != 0) {
            if (!gotCom) flagsPart = savedFlags
            i += middleMatchLen
            foundOne = true
        }
        if (!foundOne) break
        result = i
        while (i < n && blank(line[i])) i++
        if (includeSpace) result = i
        gotCom = true
        if (lastFlags.indexOf('n') < 0) break
    }
    return Leader(result, if (result > 0) flagsPart else -1)
}

/** Vim's get_last_leader_offset(): where the last comment in [line] starts (-1: none) and its 'comments' entry. */
private fun Engine.getLastLeaderOffset(line: String, skipFirst: Boolean): Leader {
    val parts = commentParts()
    var result = -1
    var flagsPart = -1
    var lower = 0
    var i = line.length
    while (--i >= lower) {
        var found = -1
        for ((pi, part) in parts.withIndex()) {
            if (skipFirst && part.flags.indexOf('f') >= 0 && part.flags.none { it == 's' || it == 'm' || it == 'e' }) continue
            val string = part.str
            var sp = 0
            if (string.isNotEmpty() && blank(string[0])) {
                if (i == 0 || !blank(line[i - 1])) continue
                while (sp < string.length && blank(string[sp])) sp++
            }
            var j = 0
            while (sp + j < string.length && i + j < line.length && string[sp + j] == line[i + j]) j++
            if (sp + j < string.length) continue
            if (part.flags.indexOf('b') >= 0 && i + j < line.length && !blank(line[i + j])) continue
            if (part.flags.indexOf('m') >= 0) {
                // a middle part only counts when only white space is before it
                var k = 0
                while (k < line.length && blank(line[k]) && k <= i) k++
                if (k < i) continue
            }
            found = pi
            break
        }
        if (found >= 0) {
            result = i
            flagsPart = found
            if (parts[found].flags.indexOf('n') >= 0) continue
            lower = i
            // the leader may be the tail of a longer leader that starts earlier
            val lead = parts[found].str.trimStart(' ', '\t')
            val len1 = lead.length
            for ((pi, part) in parts.withIndex()) {
                if (pi == found) continue
                val s2 = part.str.trimStart(' ', '\t')
                val len2 = s2.length
                if (len2 == 0) continue
                var off = if (len2 > i) i else len2
                while (off > 0 && off + len1 > len2) {
                    off--
                    if (s2.regionMatches(off, lead, 0, len2 - off)) { if (i - off < lower) lower = i - off }
                }
            }
        }
    }
    return Leader(result, flagsPart)
}

/**
 * Vim's skip_comment() for joining lines with the 'j' flag: the offset of the text behind the comment leader of
 * [line] (0 when the leader stays) and whether the line ends inside a comment.
 */
private fun Engine.skipComment(line: String, process: Boolean, includeSpace: Boolean): Pair<Int, Boolean> {
    val parts = commentParts()
    val last = getLastLeaderOffset(line, true)
    var isComment = false
    if (last.len != -1) isComment = parts[last.part].flags.indexOf('e') < 0
    if (!process) return Pair(0, isComment)
    val lead = getLeaderLen(line, false, includeSpace)
    if (lead.len == 0) return Pair(0, isComment)
    val flags = parts[lead.part].flags
    val end = flags.indexOf('e') >= 0
    val first = flags.indexOf('f') >= 0
    val threePiece = flags.indexOf('s') >= 0 || flags.indexOf('m') >= 0
    return Pair(if (!end && (!first || threePiece)) lead.len else 0, isComment)
}

private fun cells(s: CharSequence, from: Int = 0, to: Int = s.length): Int {
    var w = 0
    var i = from
    while (i < to) { val cp = Character.codePointAt(s, i); w += if (cp == 9) 2 else TextUtil.cellWidth(cp); i += Character.charCount(cp) }
    return w
}

/** The position of the comment start that the comment end at column [c] of line [l] belongs to. */
private fun Engine.findCommentStart(l: Int, c: Int): Pos? {
    var ln = l
    var from = c
    var steps = 0
    while (ln >= 0) {
        val t = lineText(ln)
        val p = t.lastIndexOf("/*", minOf(from, t.length))
        if (p >= 0) return Pos(ln, p)
        ln--
        from = Int.MAX_VALUE
        if (++steps > 10000) break
    }
    return null
}

/**
 * Vim's open_line(): adds a line below ([forward]) or above the cursor line and puts the cursor in it. In
 * [insertState] the text behind the cursor moves to the new line. Takes care of automatic and smart indent and of
 * comment leaders.
 */
internal fun Engine.openLineFull(forward: Boolean, flags: Int, secondLineIndent: Int, insertState: Boolean) {
    val full = curText()
    if (col > full.length) col = full.length
    var saved = full
    var pExtra: String? = null
    var firstChar = 0.toChar()
    val si = options.smartindent && options.get("cindent") != true
    if (insertState) {
        pExtra = full.substring(col)
        if (si) { val p = TextUtil.firstNonBlank(pExtra); firstChar = if (p < pExtra.length) pExtra[p] else 0.toChar() }
        saved = full.substring(0, col)
    }
    uLine = -1 // no "U" after adding a line
    didSi = false
    aiCol = 0
    val truncLine = forward && aiPending
    var newIndent = 0
    var noSi = false
    val doCom = flags and OL_DO_COM != 0
    val parts = commentParts()
    if (options.autoindent || si) {
        newIndent = TextUtil.indentOf(saved, ts)
        if (newIndent == 0 && flags and OL_COM_LIST == 0) newIndent = secondLineIndent
        if (!truncLine && si && saved.isNotEmpty() && (pExtra == null || firstChar != '{')) {
            var ptr = saved
            var l = line
            var leadLen = if (doCom) getLeaderLen(ptr, false, true).len else 0
            if (forward) {
                // skip preprocessor directives, unless they are recognised as comments
                if (leadLen == 0 && ptr[0] == '#') {
                    while (ptr.startsWith("#") && l > 0) { l--; ptr = lineText(l) }
                    newIndent = TextUtil.indentOf(ptr, ts)
                }
                leadLen = if (doCom) getLeaderLen(ptr, false, true).len else 0
                if (leadLen > 0) {
                    // behind the end of a C comment the indent is that of the line where the comment starts
                    var p = TextUtil.firstNonBlank(ptr)
                    if (ptr.startsWith("/*", p)) p++
                    if (p < ptr.length && ptr[p] == '*') {
                        p++
                        while (p < ptr.length) {
                            if (ptr[p] == '/' && ptr[p - 1] == '*') {
                                val m = findCommentStart(l, p - 1)
                                if (m != null) { newIndent = TextUtil.indentOf(lineText(m.line), ts); break }
                            }
                            p++
                        }
                    }
                } else if (ptr.isNotEmpty()) {
                    var p = ptr.length - 1
                    while (p > 0 && blank(ptr[p])) p--
                    val last = ptr[p]
                    if (last == '{' || last == ';') {
                        if (p > 0) p--
                        while (p > 0 && blank(ptr[p])) p--
                    }
                    if (ptr[p] == ')') {
                        // a statement split over several lines: line up with the line holding the matching '('
                        val m = matchParenBack(ptr, p, l)
                        if (m != null) { newIndent = TextUtil.indentOf(lineText(m.line), ts); ptr = lineText(m.line) }
                    }
                    if (last == '{') { didSi = true; noSi = true }
                    else if (last != ';' && last != '}' && isCinword(ptr)) didSi = true
                }
            } else {
                if (leadLen == 0 && ptr[0] == '#') {
                    var backslashed = false
                    while ((ptr.startsWith("#") || backslashed) && l < lastLine) {
                        backslashed = ptr.endsWith("\\")
                        l++; ptr = lineText(l)
                    }
                    newIndent = if (backslashed) 0 else TextUtil.indentOf(ptr, ts)
                }
                val p = TextUtil.firstNonBlank(ptr)
                if (p < ptr.length && ptr[p] == '}') didSi = true else canSiBack = true
            }
        }
        if (si) canSi = true
        aiPending = true
    }

    // the comment leader for the new line
    endCommentPending = 0
    var lead = if (doCom) getLeaderLen(saved, !forward, true) else Leader(0, -1)
    var leadLen = lead.len
    var leaderText: StringBuilder? = null
    var newcol = 0
    if (leadLen > 0) {
        var leadRepl: String? = null
        var extraSpace = false
        var requireBlank = false
        var commentEnd = -1
        val idx = lead.part
        val fl = parts[idx].flags
        var fi = 0
        while (fi < fl.length) {
            val p = fl[fi]
            if (p == 'b') { requireBlank = true; fi++; continue }
            if (p == 's' || p == 'm') {
                var midIdx = idx
                if (p == 's') {
                    // "O" on the start of a comment does not insert a leader
                    if (!forward) { leadLen = 0; break }
                    midIdx = idx + 1
                    requireBlank = false
                    if (midIdx < parts.size && parts[midIdx].flags.indexOf('b') >= 0) requireBlank = true
                } else if (fl.indexOf('b', fi) >= 0) requireBlank = true
                val leadMiddle = if (midIdx < parts.size) parts[midIdx].str else ""
                val endIdx = midIdx + 1
                val leadEnd = if (endIdx < parts.size) parts[endIdx].str else ""
                if (endIdx < parts.size && parts[endIdx].flags.indexOf('x') >= 0 && leadEnd.isNotEmpty()) endCommentPending = leadEnd[leadEnd.length - 1].code
                // when the end of the comment is in the same line the leader is not used
                if (forward && leadEnd.isNotEmpty()) {
                    val e = saved.indexOf(leadEnd, leadLen)
                    if (e >= 0) { commentEnd = e; leadLen = 0 }
                }
                if (leadLen > 0) {
                    if (p == 's') leadRepl = leadMiddle
                    // <CR> right behind the start of the comment: a space follows the middle leader
                    if (!blank(saved[leadLen - 1]) && ((pExtra != null && col == leadLen) || (pExtra == null && saved.length == leadLen) || requireBlank)) extraSpace = true
                }
                break
            }
            if (p == 'e') {
                // "o" on the end of a comment does not insert a leader
                if (forward) { commentEnd = TextUtil.firstNonBlank(saved); leadLen = 0; break }
                // "O" on the end of a comment inserts the middle leader
                leadRepl = if (idx > 0) parts[idx - 1].str else ""
                extraSpace = true
                val es = parts[idx].str
                if (fl.indexOf('x', fi) >= 0 && es.isNotEmpty()) endCommentPending = es[es.length - 1].code
                break
            }
            if (p == 'f') {
                // leader for the first line only: no leader for "O", blanked out for "o"
                if (!forward) leadLen = 0 else leadRepl = ""
                break
            }
            fi++
        }
        if (leadLen > 0) {
            val leader = StringBuilder(saved.substring(0, leadLen))
            val repl = leadRepl
            if (repl != null) {
                var adjust = 0.toChar()
                var off = 0
                var q = 0
                while (q < fl.length) {
                    val ch = fl[q]
                    if (ch == 'r' || ch == 'l') { adjust = ch; q++ }
                    else if (ch.isDigit() || ch == '-') {
                        var e = q + 1
                        while (e < fl.length && fl[e].isDigit()) e++
                        off = fl.substring(q, e).toIntOrNull() ?: 0
                        q = e
                    } else q++
                }
                if (adjust == 'r') {
                    // right adjusted: line up with the last non-white of the old leader
                    var p = leader.length - 1
                    while (p > 0 && blank(leader[p])) p--
                    p++
                    val endp = p
                    val replSize = cells(repl)
                    var oldSize = 0
                    while (oldSize < replSize && p > 0) {
                        p = TextUtil.prevCol(leader.toString(), p)
                        oldSize += cells(leader, p, p + TextUtil.charLen(leader.toString(), p))
                    }
                    leader.replace(p, endp, repl)
                    // blank out the rest of the old leader
                    var k = p - 1
                    while (k >= 0) {
                        if (Character.isLowSurrogate(leader[k]) && k > 0) k--
                        val cp = Character.codePointAt(leader, k)
                        val cl = Character.charCount(cp)
                        if (cl > 1 || cp >= 0x80) leader.replace(k, k + cl, if (TextUtil.cellWidth(cp) > 1) "  " else " ")
                        else if (!blank(leader[k])) leader.setCharAt(k, ' ')
                        k--
                    }
                } else {
                    // left adjusted
                    var p = 0
                    while (p < leader.length && blank(leader[p])) p++
                    val replSize = cells(repl)
                    var i = 0
                    while (p + i < leader.length) {
                        val l = Character.charCount(Character.codePointAt(leader, p + i))
                        if (cells(leader, p, p + i + l) > replSize) break
                        i += l
                    }
                    leader.replace(p, p + i, repl)
                    // other non-white characters of the old leader become spaces; Tabs stay
                    var q2 = p + repl.length
                    while (q2 < leader.length) {
                        if (!blank(leader[q2])) {
                            if (q2 + 1 < leader.length && leader[q2 + 1] == '\t') { leader.deleteCharAt(q2); q2++; continue }
                            val cp = Character.codePointAt(leader, q2)
                            val cl = Character.charCount(cp)
                            val rep = if (TextUtil.cellWidth(cp) > 1) "  " else " "
                            leader.replace(q2, q2 + cl, rep)
                            q2 += rep.length
                            continue
                        }
                        q2++
                    }
                }
                // the indent may have changed
                if (options.autoindent || si) newIndent = TextUtil.indentOf(leader.toString(), ts)
                if (newIndent + off < 0) { off = -newIndent; newIndent = 0 } else newIndent += off
                // correct trailing spaces for the shift, so that the alignment stays
                while (off > 0 && leader.isNotEmpty() && leader[leader.length - 1] == ' ') {
                    if (leader.indexOf("\t", TextUtil.firstNonBlank(leader.toString())) >= 0) break
                    leader.setLength(leader.length - 1)
                    off--
                }
                if (leader.isNotEmpty() && blank(leader[leader.length - 1])) extraSpace = false
            }
            if (extraSpace) leader.append(' ')
            newcol = leader.length
            // an indent set below replaces the one that is in the leader
            if (newIndent != 0 || didSi) {
                while (leader.isNotEmpty() && blank(leader[0])) { leader.deleteCharAt(0); newcol-- }
            }
            didSi = false; canSi = false
            leaderText = leader
        } else if (commentEnd >= 0) {
            // behind the end of a C comment the indent is that of the line where the comment starts
            if (saved.startsWith("*/", commentEnd) && (options.autoindent || si)) {
                val m = findCommentStart(line, commentEnd)
                if (m != null) newIndent = TextUtil.indentOf(lineText(m.line), ts)
            }
        }
    }

    // blanks behind the cursor are not moved to the new line
    var skip = 0
    if (pExtra != null && (options.autoindent || flags and OL_DELSPACES != 0)) {
        while (skip < pExtra.length && blank(pExtra[skip]) && !(line == fmtProtectLine && col + skip == fmtProtectCol)) skip++
    }
    var prefix = ""
    if (leaderText != null) {
        if (flags and OL_COM_LIST != 0 && secondLineIndent > 0) {
            val padding = secondLineIndent - (newIndent + leaderText.length)
            for (i in 0 until padding) { leaderText.append(' '); newcol++ }
        }
        prefix = leaderText.toString()
        aiPending = true // so that truncating blanks works with comments
    } else endCommentPending = 0
    var indentStr = ""
    if (newIndent != 0 || didSi) {
        if (didSi) {
            val sw = options.sw
            if (options.shiftround) newIndent -= newIndent % sw
            newIndent += sw
        }
        indentStr = TextUtil.makeIndent(newIndent, ts, options.expandtab)
        aiCol = indentStr.length
        newcol += indentStr.length
        if (noSi) didSi = false
    }
    val newPrefix = indentStr + prefix
    if (forward) {
        if (insertState) {
            var left = col
            if (truncLine && flags and OL_KEEPTRAIL == 0) while (left > 0 && blank(full[left - 1])) left--
            if (fmtProtectLine == line && fmtProtectCol >= col) { fmtProtectLine = line + 1; fmtProtectCol = fmtProtectCol - (col + skip) + newPrefix.length }
            replaceText(line, left, line, col + skip, "\n" + newPrefix, if (flags and OL_MARKFIX != 0) MARKS_SPLIT else MARKS_PLAIN)
        } else insertLines(line + 1, listOf(newPrefix))
        line++
    } else insertLines(line, listOf(newPrefix))
    col = newcol
}

private fun Engine.isCinword(lineIn: String): Boolean {
    val s = lineIn.substring(TextUtil.firstNonBlank(lineIn))
    for (w in (options.get("cinwords") as String).split(',')) {
        if (w.isEmpty() || !s.startsWith(w)) continue
        if (s.length == w.length || charClass(s.codePointAt(w.length), false) < 2) return true
    }
    return false
}

/** Finds the '(' matching the ')' at [p] of [text], which is the (possibly truncated) text of line [l]. */
private fun Engine.matchParenBack(text: String, p: Int, l: Int): Pos? {
    var depth = 1
    var i = p - 1
    while (i >= 0) {
        val ch = text[i]
        if (ch == ')') depth++ else if (ch == '(') { depth--; if (depth == 0) return Pos(l, i) }
        i--
    }
    return if (l > 0) scanBracket(l, 0, '(', ')', false, depth) else null
}

// ---- line break rules for wide characters ---------------------------------------------------------------------------

private val BOL_PROHIBITED = intArrayOf(
    '!'.code, '%'.code, ')'.code, ','.code, ':'.code, ';'.code, '>'.code, '?'.code, ']'.code, '}'.code,
    0x2019, 0x201d, 0x2020, 0x2021, 0x2026, 0x2030, 0x2031, 0x203c, 0x2047, 0x2048, 0x2049, 0x2103, 0x2109,
    0x3001, 0x3002, 0x3009, 0x300b, 0x300d, 0x300f, 0x3011, 0x3015, 0x3017, 0x3019, 0x301b,
    0xff01, 0xff09, 0xff0c, 0xff0e, 0xff1a, 0xff1b, 0xff1f, 0xff3d, 0xff5d,
)
private val EOL_PROHIBITED = intArrayOf(
    '('.code, '<'.code, '['.code, '`'.code, '{'.code, 0x2018, 0x201c,
    0x3008, 0x300a, 0x300c, 0x300e, 0x3010, 0x3014, 0x3016, 0x3018, 0x301a, 0xff08, 0xff3b, 0xff5b,
)

/** A line may not start with these characters (closing punctuation). */
internal fun allowBreakBefore(cc: Int): Boolean = java.util.Arrays.binarySearch(BOL_PROHIBITED, cc) < 0

/** A line may not end with these characters (opening punctuation). */
private fun allowBreakAfter(cc: Int): Boolean = java.util.Arrays.binarySearch(EOL_PROHIBITED, cc) < 0

private fun allowBreak(cc: Int, ncc: Int): Boolean {
    if (cc == ncc && (cc == 0x2014 || cc == 0x2026)) return false // two-letter punctuation
    return allowBreakAfter(cc) && allowBreakBefore(ncc)
}

/** No space is put next to these characters when joining lines with the 'B' flag. */
private fun eatSpace(cc: Int): Boolean =
    cc in 0x2000..0x206f || cc in 0x2e00..0x2e7f || cc in 0x3000..0x303f || cc in 0xff01..0xff0f ||
        cc in 0xff1a..0xff20 || cc in 0xff3b..0xff40 || cc in 0xff5b..0xff65

// ---- breaking a line -----------------------------------------------------------------------------------------------------

/** Vim's comp_textwidth(): the width to format at; [force] is for gq, which always has one. */
internal fun Engine.compTextwidth(force: Boolean): Int {
    var tw = options.textwidth
    if (tw == 0) {
        val wm = options.get("wrapmargin") as Int
        if (wm > 0) {
            tw = viewport.width - wm
            if (options.get("number") == true || options.get("relativenumber") == true) tw -= 8
        }
    }
    if (tw < 0) tw = 0
    if (force && tw == 0) { tw = viewport.width - 1; if (tw > 79) tw = 79 }
    return tw
}

/** Vim's get_number_indent(): the indent of the text behind a list number ('formatlistpat') in line [l], or -1. */
private fun Engine.getNumberIndent(l: Int, insertState: Boolean): Int {
    if (l > lastLine || l < 0) return -1
    val t = lineText(l)
    var leadLen = 0
    if (insertState || options.formatoptions.contains('q')) leadLen = getLeaderLen(t, false, true).len
    val re = try { VimRegex.compile(options.get("formatlistpat") as String, false, true, options, "") } catch (e: VimError) { return -1 }
    val sub = t.substring(leadLen)
    val m = re.pattern.matcher(guarded(sub))
    if (!m.find()) return -1
    val end = leadLen + re.matchEnd(m)
    if (end >= t.length) return -1
    return TextUtil.vcol(t, end, ts)
}

private fun Engine.fmtChar(): Int {
    if (line == fmtProtectLine && col == fmtProtectCol) return 'x'.code
    val t = curText()
    return if (col < t.length) t.codePointAt(col) else 0
}

private fun isWhiteCc(cc: Int) = cc == ' '.code || cc == '\t'.code

/**
 * Vim's internal_format(): breaks the cursor line before [textwidth] as often as needed. [c] is the character about
 * to be typed (0 when only formatting).
 */
internal fun Engine.internalFormat(textwidth: Int, secondIndentIn: Int, flags: Int, c: Int) {
    var secondIndent = secondIndentIn
    val fo = options.formatoptions
    val foInsBlank = fo.contains('b')
    val foMultibyte = fo.contains('m')
    val foRigorTw = fo.contains(']')
    val foWhitePar = fo.contains('w')
    var firstLine = true
    var noLeader = false
    var doComments = flags and INS_DO_COM != 0
    val safeTw = minOf(Int.MAX_VALUE.toLong(), 8L * textwidth).toInt()
    val format = flags and INS_FORMAT != 0
    val insertState = true
    // without 'autoindent' a space under the cursor must stay: it counts as text
    val saveProtectLine = fmtProtectLine; val saveProtectCol = fmtProtectCol
    fmtProtectLine = -1
    if (!options.autoindent) {
        val t = curText()
        if (col < t.length && blank(t[col])) { fmtProtectLine = line; fmtProtectCol = col }
    }
    try {
        var guard = 0
        while (true) {
            if (++guard > 100000) break
            checkTime()
            if (col < safeTw) {
                val cc0 = if (c != 0) c else fmtChar()
                val virtcol = TextUtil.vcol(curText(), col, ts) + (if (cc0 == 0) 1 else if (cc0 == 9) 2 else TextUtil.cellWidth(cc0))
                if (virtcol <= textwidth) break
            }
            if (noLeader) doComments = false
            else if (!format && fo.contains('c')) doComments = true
            // don't break until after the comment leader
            val leaderLen = if (doComments) getLeaderLen(curText(), false, true).len else 0
            if (leaderLen == 0) noLeader = true
            if (!format && leaderLen == 0 && !fo.contains('t')) break
            var startcol = col
            if (startcol == 0) break
            // column of the 'textwidth' border
            val lineT = curText()
            val wantcol = minOf(TextUtil.colAtVcol(lineT, textwidth, ts), lineT.length)
            col = if (startcol < safeTw) startcol else safeTw
            var foundcol = 0
            var endFoundcol = 0
            var skipPos = 0
            var firstPass = true
            // find the position to break at
            while ((!foInsBlank && !fo.contains('v')) || format || line != insStartLine || col >= insStartCol) {
                var cc: Int
                if (firstPass && c != 0) { cc = c; firstPass = false } else cc = fmtChar()
                if (isWhiteCc(cc)) {
                    // remember the position of the blank just before the text
                    val endCol = col
                    var wcc = 0
                    while (col > 0 && isWhiteCc(cc)) {
                        col = TextUtil.prevCol(curText(), col)
                        cc = fmtChar()
                        if (wcc < 2) wcc++
                    }
                    if (col == 0 && isWhiteCc(cc)) break // only spaces in front of the text
                    // 'p': no break after a period followed by a single space
                    if (fo.contains('p') && cc == '.'.code && wcc < 2) continue
                    if (col < leaderLen) break
                    if (fo.contains('1')) {
                        // no break after a one-letter word
                        if (col == 0) break
                        if (col <= leaderLen) break
                        val keep = col
                        col = TextUtil.prevCol(curText(), col)
                        cc = fmtChar()
                        if (isWhiteCc(cc)) continue
                        col = keep
                    }
                    col += TextUtil.charLen(curText(), col)
                    endFoundcol = endCol + 1
                    foundcol = col
                    if (col <= wantcol) break
                } else if ((cc >= 0x100 || !allowBreakBefore(cc)) && foMultibyte) {
                    var ncc: Int
                    var allow: Boolean
                    // break after or before a multi-byte character
                    if (col != startcol) {
                        if (col < leaderLen) break
                        val keep = col
                        col += TextUtil.charLen(curText(), col)
                        ncc = fmtChar()
                        allow = allowBreak(cc, ncc)
                        if (col != skipPos && allow) {
                            foundcol = col
                            endFoundcol = foundcol
                            if (col <= wantcol) break
                        }
                        col = keep
                    }
                    if (col == 0) break
                    ncc = cc
                    val keep = col
                    col = TextUtil.prevCol(curText(), col)
                    cc = fmtChar()
                    if (isWhiteCc(cc)) continue // break with space
                    if (col < leaderLen) break
                    col = keep
                    skipPos = col
                    allow = allowBreak(cc, ncc)
                    if (allow) { foundcol = col; endFoundcol = foundcol }
                    if (col <= wantcol) {
                        val nccAllow = allowBreakBefore(ncc)
                        if (allow) break
                        if (!nccAllow && !foRigorTw) {
                            // allow at most one punctuation character to hang outside 'textwidth'
                            if (col == startcol) { endFoundcol = 0; foundcol = 0; break }
                            val keep2 = col
                            col += TextUtil.charLen(curText(), col)
                            cc = ncc
                            ncc = fmtChar()
                            if (ncc == 0) ncc = c
                            allow = allowBreak(cc, ncc)
                            if (allow) {
                                foundcol = if (ncc == 0) 0 else col
                                endFoundcol = foundcol
                                break
                            }
                            col = keep2
                        }
                    }
                }
                if (col == 0) break
                col = TextUtil.prevCol(curText(), col)
            }
            if (foundcol == 0) { col = startcol; break } // no place to break the line
            // startcol becomes the number of characters behind the break that stay before the cursor
            col = foundcol
            while (true) {
                val cc = fmtChar()
                if (!(isWhiteCc(cc) && (!foWhitePar || col < startcol))) break
                col += TextUtil.charLen(curText(), col)
            }
            startcol -= col
            if (startcol < 0) startcol = 0
            if (!foWhitePar) col = foundcol
            val comList = flags and INS_COM_LIST != 0
            openLineFull(true, OL_DELSPACES + OL_MARKFIX + (if (foWhitePar) OL_KEEPTRAIL else 0) + (if (doComments) OL_DO_COM else 0) +
                OL_FORMAT + (if (comList) OL_COM_LIST else 0), if (comList) secondIndent else oldIndent, insertState)
            if (!comList) oldIndent = 0
            if (firstLine) {
                if (!comList) {
                    // auto-wrap of numbered lists: the following lines line up with the text behind the number
                    if (secondIndent < 0 && fo.contains('n')) secondIndent = getNumberIndent(line - 1, !format)
                    if (secondIndent >= 0) {
                        if (leaderLen > 0 && secondIndent - leaderLen > 0) {
                            val pad = " ".repeat(secondIndent - leaderLen)
                            insertText(line, col, pad)
                            col += pad.length
                        } else col = setIndent(line, secondIndent)
                    }
                }
                firstLine = false
            }
            col += startcol
            val len = buffer.lineLength(line)
            if (col > len) col = len
            if (fmtProtectLine >= 0) { fmtProtectLine = line; fmtProtectCol = col }
            aiPending = false; didSi = false; canSi = false; canSiBack = false
        }
    } finally {
        fmtProtectLine = saveProtectLine; fmtProtectCol = saveProtectCol
    }
}

// ---- gq / gw -------------------------------------------------------------------------------------------------------------

private class ParInfo(val notPar: Boolean, val leaderLen: Int, val part: Int)

/** Vim's fmt_check_par(): a blank line, the end of a three-piece comment or a paragraph macro is not part of a paragraph. */
private fun Engine.fmtCheckPar(l: Int, doComments: Boolean): ParInfo {
    val t = lineText(l)
    val lead = if (doComments) getLeaderLen(t, false, true) else Leader(0, -1)
    val isEnd = lead.len > 0 && commentParts()[lead.part].flags.indexOf('e') >= 0
    val rest = t.substring(lead.len)
    return ParInfo(TextUtil.isWhiteLine(rest) || isEnd || startsParagraph(l, 0.toChar(), false), lead.len, lead.part)
}

/** Vim's same_leader(): may line [l] with leader 1 be joined with the next line, which has leader 2? */
private fun Engine.sameLeader(l: Int, len1: Int, part1: Int, len2: Int, part2: Int): Boolean {
    if (len1 == 0) return len2 == 0
    val parts = commentParts()
    if (part1 >= 0) {
        for (p in parts[part1].flags) {
            if (p == 'f') return len2 == 0
            if (p == 'e') return false
            if (p == 's') {
                if (buffer.lineLength(l) <= len1) return false
                if (part2 < 0 || len2 == 0) return false
                return parts[part2].flags.indexOf('m') >= 0
            }
        }
    }
    val line1 = lineText(l)
    val line2 = lineText(l + 1)
    var idx1 = 0
    while (idx1 < line1.length && blank(line1[idx1])) idx1++
    var idx2 = 0
    while (idx2 < len2) {
        if (!blank(line2[idx2])) {
            val c1 = if (idx1 < line1.length) line1[idx1] else 0.toChar()
            idx1++
            if (c1 != line2[idx2]) break
        } else while (idx1 < line1.length && blank(line1[idx1])) idx1++
        idx2++
    }
    return idx2 == len2 && idx1 == len1
}

private fun Engine.hasLineComment(t: String): Boolean {
    var i = 0
    var quote = 0.toChar()
    while (i < t.length) {
        val ch = t[i]
        if (quote != 0.toChar()) {
            if (ch == '\\') i++ else if (ch == quote) quote = 0.toChar()
        } else if (ch == '"' || ch == '\'') quote = ch
        else if (ch == '/' && i + 1 < t.length && t[i + 1] == '/') return true
        i++
    }
    return false
}

/** Shifts the columns of all marks on line [l] after [bytes] bytes were removed from its start. */
private fun Engine.marksAfterLeadDelete(l: Int, bytes: Int) {
    forEachMark { m -> if (m.line == l && m.col < MAXCOL / 2) m.col = if (m.col <= bytes) 0 else m.col - bytes }
}

/** Vim's format_lines(): formats [lineCount] lines starting at the cursor line. */
internal fun Engine.formatLines(lineCount: Int) {
    val fo = options.formatoptions
    val maxLen = compTextwidth(true) * 3
    val doComments = fo.contains('q')
    val doSecondIndent = fo.contains('2')
    val doNumberIndent = fo.contains('n')
    val doTrailWhite = fo.contains('w')
    var leaderLen = 0; var leaderPart = -1
    var isNotPar: Boolean
    if (line > 0) { val p = fmtCheckPar(line - 1, doComments); isNotPar = p.notPar; leaderLen = p.leaderLen; leaderPart = p.part } else isNotPar = true
    var nx = fmtCheckPar(line, doComments)
    var nextIsNotPar = nx.notPar; var nextLeaderLen = nx.leaderLen; var nextLeaderPart = nx.part
    var isEndPar = isNotPar || nextIsNotPar
    if (!isEndPar && doTrailWhite) isEndPar = !endsInWhite(line - 1)
    var prevIsEndPar = false
    var nextIsStartPar = false
    var advance = true
    var secondIndent = -1
    var doCommentsList = false
    var firstParLine = true
    var needSetIndent = true
    val firstLine = line
    var forceFormat = false
    line--
    var count = lineCount
    while (count != 0) {
        checkTime()
        if (advance) {
            line++
            prevIsEndPar = isEndPar
            isNotPar = nextIsNotPar
            leaderLen = nextLeaderLen; leaderPart = nextLeaderPart
        }
        // the last line to be formatted
        if (count == 1 || line == lastLine) {
            nextIsNotPar = true; nextLeaderLen = 0; nextLeaderPart = -1
        } else {
            nx = fmtCheckPar(line + 1, doComments)
            nextIsNotPar = nx.notPar; nextLeaderLen = nx.leaderLen; nextLeaderPart = nx.part
            if (doNumberIndent) nextIsStartPar = getNumberIndent(line + 1, false) > 0
        }
        advance = true
        isEndPar = isNotPar || nextIsNotPar || nextIsStartPar
        if (!isEndPar && doTrailWhite) isEndPar = !endsInWhite(line)
        if (isNotPar) {
            if (lineCount < 0) break
        } else {
            // for the first line of a paragraph, check the indent of the second line
            if (firstParLine && (doSecondIndent || doNumberIndent) && prevIsEndPar && line < lastLine) {
                if (doSecondIndent && lineText(line + 1).isNotEmpty()) {
                    if (leaderLen == 0 && nextLeaderLen == 0) secondIndent = TextUtil.indentOf(lineText(line + 1), ts)
                    else { secondIndent = nextLeaderLen; doCommentsList = true }
                } else if (doNumberIndent) {
                    secondIndent = getNumberIndent(line, false)
                    if (!(leaderLen == 0 && nextLeaderLen == 0)) doCommentsList = true
                }
            }
            // when the comment leader changes, it's the end of the paragraph
            if (line >= lastLine || !sameLeader(line, leaderLen, leaderPart, nextLeaderLen, nextLeaderPart)) {
                // but not when a line comment after some text is continued by a line that starts with a line comment
                val nextIsLineComment = nextLeaderPart >= 0 && commentParts()[nextLeaderPart].let { it.flags.isEmpty() && it.str == "//" }
                if (!nextIsLineComment || !hasLineComment(curText())) isEndPar = true
            }
            // at the end of a paragraph, or when the line is getting long: format it
            if (isEndPar || forceFormat) {
                if (needSetIndent) {
                    // the first line of a paragraph gets its indent written with the minimal number of Tabs and spaces
                    col = setIndent(line, TextUtil.indentOf(curText(), ts))
                }
                // put the cursor on the last non-space
                val t = curText()
                col = if (t.isEmpty()) 0 else TextUtil.prevCol(t, t.length)
                while (col > 0 && (t[col] == ' ' || t[col] == '\t')) col = TextUtil.prevCol(t, col)
                val tw = compTextwidth(true)
                if (tw > 0) internalFormat(tw, secondIndent, INS_FORMAT + (if (doComments) INS_DO_COM else 0) +
                    (if (doComments && doCommentsList) INS_COM_LIST else 0), 0)
                secondIndent = -1
                needSetIndent = isEndPar
                if (isEndPar) {
                    if (lineCount < 0) break
                    firstParLine = true
                }
                forceFormat = false
            }
            // still in the same paragraph: join the next line, without its leader
            if (!isEndPar) {
                advance = false
                line++
                col = 0
                if (nextLeaderLen > 0) {
                    val bytes = byteColAt(line, nextLeaderLen)
                    deleteText(line, 0, line, nextLeaderLen)
                    marksAfterLeadDelete(line, bytes)
                } else if (secondIndent > 0) {
                    val ind = TextUtil.firstNonBlank(curText())
                    if (ind > 0) { deleteText(line, 0, line, ind); marksAfterLeadDelete(line, ind) }
                }
                line--
                joinLines(2, true, useFo = false, setMarks = false)
                firstParLine = false
                forceFormat = buffer.lineLength(line) > maxLen
            }
        }
        count--
    }
}

private fun Engine.endsInWhite(l: Int): Boolean {
    if (l < 0) return false
    val t = lineText(l)
    return t.isNotEmpty() && blank(t[t.length - 1])
}

/** Vim's op_format(): `gq` and `gw` ([keepCursor]) over the lines of [r]; [cursorStart] is where the command was typed. */
internal fun Engine.opFormat(r: Region, keepCursor: Boolean, cursorStart: Pos) {
    val hidden = '\u0001'
    line = cursorStart.line.coerceIn(0, lastLine); col = cursorStart.col
    saveForUndo()
    line = r.sl; col = minOf(r.sc, buffer.lineLength(line))
    setMark('[', r.sl, if (r.type == RegType.CHAR) r.sc else 0)
    // for "gw" the cursor position travels with the text through the joins and splits
    if (keepCursor) setMark(hidden, cursorStart.line, cursorStart.col)
    uSuppress++
    try { formatLines(r.el - r.sl + 1) } finally { uSuppress-- }
    // the cursor goes to the first non-blank of the last formatted line
    if (r.endAdjusted && line < lastLine) line++
    line = line.coerceIn(0, lastLine)
    gotoFirstNonBlank()
    setMark(']', line, col)
    if (keepCursor) {
        getMark(hidden)?.let { line = it.line.coerceIn(0, lastLine); col = it.col }
        marks.remove(hidden)
        clampCursor()
    }
    recordChangePos(line, col)
    updateCurswant()
}

// ---- joining lines -----------------------------------------------------------------------------------------------------

/**
 * Vim's do_join(): joins [count] lines starting at the cursor line. With [insertSpace] leading white space of the
 * joined lines is replaced by one space (two after a sentence with 'joinspaces', none before ')' and so on); with
 * [useFo] and the 'j' flag comment leaders are removed.
 */
internal fun Engine.joinLines(count: Int, insertSpace: Boolean, useFo: Boolean = true, setMarks: Boolean = true) {
    val first = line
    val last = minOf(lastLine, first + count - 1)
    if (last <= first) return
    val n = last - first + 1
    val fo = options.formatoptions
    val removeComments = useFo && fo.contains('j')
    val spaces = IntArray(n)
    val startOff = IntArray(n)
    val pieces = ArrayList<String>(n)
    var endcurr1 = 0; var endcurr2 = 0
    var sumsize = 0
    var currsize = 0
    var prevWasComment = false
    for (t in 0 until n) {
        val orig = lineText(first + t)
        var off = 0
        if (t == 0 && setMarks) setMark('[', first, orig.length)
        if (removeComments) {
            // the comment leader is only removed when the previous line is a comment too
            if (t > 0 && prevWasComment) { val r = skipComment(orig, true, insertSpace); off = r.first; prevWasComment = r.second }
            else prevWasComment = skipComment(orig, false, insertSpace).second
        }
        if (insertSpace && t > 0) {
            while (off < orig.length && blank(orig[off])) off++
            val c0 = if (off < orig.length) orig.codePointAt(off) else 0
            if (c0 != 0 && c0 != ')'.code && sumsize != 0 && endcurr1 != 9 &&
                (!fo.contains('M') || (c0 < 0x100 && endcurr1 < 0x100)) &&
                (!fo.contains('B') || (c0 < 0x100 && !eatSpace(endcurr1)) || (endcurr1 < 0x100 && !eatSpace(c0)))) {
                // no space when the line ends in a space
                if (endcurr1 == ' '.code) endcurr1 = endcurr2 else spaces[t]++
                // an extra space after a sentence with 'joinspaces'
                if (options.joinspaces && (endcurr1 == '.'.code || (!options.cpoptions.contains('j') && (endcurr1 == '?'.code || endcurr1 == '!'.code)))) spaces[t]++
            }
        }
        val curr = orig.substring(off)
        startOff[t] = off
        pieces.add(curr)
        currsize = curr.length
        sumsize += currsize + spaces[t]
        endcurr1 = 0; endcurr2 = 0
        if (insertSpace && currsize > 0) {
            endcurr1 = curr.codePointBefore(currsize)
            val p = currsize - Character.charCount(endcurr1)
            if (p > 0) endcurr2 = curr.codePointBefore(p)
        }
    }
    val cursorCol = sumsize - currsize - spaces[n - 1]
    val sb = StringBuilder(sumsize)
    val moved = ArrayList<Mark>()
    // the marks on the joined lines, found once (not once per line)
    var onLines: HashMap<Int, ArrayList<Mark>>? = null
    forEachMark { m -> if (m.line > first && m.line <= last) { val h = onLines ?: HashMap<Int, ArrayList<Mark>>().also { onLines = it }; h.getOrPut(m.line) { ArrayList() }.add(m) } }
    var cendBytes = 0 // UTF-8 length of the text joined so far
    for (t in 0 until n) {
        if ((t and 0x3f) == 0) checkTime()
        val here = if (t > 0) onLines?.get(first + t) else null
        if (here != null) {
            // marks on a joined line move to the first line, shifted to where its text now is (Vim's mark_col_adjust)
            val l = first + t
            val spacesRemoved = TextUtil.byteCol(lineText(l), startOff[t]) - spaces[t]
            val colAmount = cendBytes - spacesRemoved
            for (m in here) {
                moved.add(m)
                if (m.col < MAXCOL / 2) m.col = when {
                    colAmount < 0 && m.col <= -colAmount -> 0
                    m.col < spacesRemoved -> colAmount + spacesRemoved
                    else -> m.col + colAmount
                }
            }
        }
        repeat(spaces[t]) { sb.append(' ') }
        sb.append(pieces[t])
        cendBytes += spaces[t] + TextUtil.byteCol(pieces[t], pieces[t].length)
    }
    val result = sb.toString()
    // one change: from the end of the first line through the last line
    val firstLen = buffer.lineLength(first)
    replaceText(first, firstLen, last, buffer.lineLength(last), result.substring(minOf(firstLen, result.length)))
    for (m in moved) m.line = first
    line = first
    if (setMarks) setMark(']', first, result.length)
    col = cursorCol
    clampCursor()
    recordChangePos(first, col)
    updateCurswant()
}
