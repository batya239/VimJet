package org.vimjet.engine

import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/**
 * A Vim pattern translated to a java.util.regex pattern.
 *
 * [multiLine] patterns can match a line break and must be run against lines joined with '\n';
 * all others are run one line at a time. Vim's `\zs`/`\ze` become empty marker groups ([zsGroups], [zeGroups]);
 * [groupMap] maps Vim's group numbers (1..9) to Java group numbers.
 */
class VimRegex internal constructor(
    val source: String,
    val pattern: Pattern,
    val multiLine: Boolean,
    private val zsGroups: IntArray,
    private val zeGroups: IntArray,
    private val groupMap: IntArray,
) {
    /** True when the pattern has `\zs`: the reported start of a match can differ from where the match starts. */
    val hasZs: Boolean get() = zsGroups.isNotEmpty()

    fun matchStart(m: java.util.regex.Matcher): Int {
        for (g in zsGroups) { val s = m.start(g); if (s >= 0) return s }
        return m.start()
    }

    fun matchEnd(m: java.util.regex.Matcher): Int {
        for (g in zeGroups) { val s = m.start(g); if (s >= 0) return maxOf(s, matchStart(m)) }
        return m.end()
    }

    /** Text of Vim group [n] (0 = whole match honouring `\zs`/`\ze`), "" when it did not take part. */
    fun group(m: java.util.regex.Matcher, n: Int, input: CharSequence): String {
        if (n == 0) return input.subSequence(matchStart(m), matchEnd(m)).toString()
        val g = if (n < groupMap.size) groupMap[n] else 0
        if (g == 0 || g > m.groupCount()) return ""
        return m.group(g) ?: ""
    }

    companion object {
        private val cache = object : LinkedHashMap<String, VimRegex>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VimRegex>?): Boolean = size > 256
        }

        /**
         * Compiles [pat]. [ignoreCase] is the effective 'ignorecase' (callers apply 'smartcase'), which `\c`/`\C` override.
         * Compiled patterns are cached. Throws [VimError] for invalid patterns.
         */
        fun compile(pat: String, ignoreCase: Boolean, magic: Boolean, options: Options, lastSubstitute: String? = ""): VimRegex {
            val key = (if (ignoreCase) "i" else "c") + (if (magic) "m" else "n") + options.iskeyword + "\u0000" + pat +
                (if (pat.indexOf('~') >= 0) "\u0000" + (lastSubstitute ?: "\u0001") else "")
            synchronized(cache) { cache[key]?.let { return it } }
            val r = Translator(pat, magic, options.keywordTable, lastSubstitute).translate(ignoreCase)
            synchronized(cache) { cache[key] = r }
            return r
        }

        /** True when [pat] contains an uppercase letter that is not part of a backslash escape (for 'smartcase'). */
        fun hasUppercase(pat: String): Boolean {
            var i = 0
            while (i < pat.length) {
                val c = pat[i]
                if (c == '\\') {
                    i += if (i + 1 < pat.length && (pat[i + 1] == '_' || pat[i + 1] == '%')) 3 else 2
                    continue
                }
                if (Character.isUpperCase(c)) return true
                i++
            }
            return false
        }
    }
}

private class Translator(val s: String, magicOpt: Boolean, val kw: BooleanArray, val lastSubst: String?) {
    private var i = 0
    private val n = s.length
    private var mode = if (magicOpt) 2 else 1 // 3 very magic, 2 magic, 1 nomagic, 0 very nomagic
    private var caseFlag = 0 // 1 = \c, 2 = \C
    private var multiLine = false
    private var javaGroups = 0
    private var vimGroups = 0
    private val groupMap = IntArray(10)
    private val zs = ArrayList<Int>()
    private val ze = ArrayList<Int>()

    private val END = -1
    private val SP = 1 shl 20

    private var tokLen = 0

    private fun bareSpecial(c: Char): Boolean = when (mode) {
        3 -> c in "(){}|+?=@%&<>~.*[^$"
        2 -> c in "~.*[^$"
        else -> c in "^$"
    }

    /** Next token without consuming it: END, a literal char code, or SP|code for a special item. */
    private fun peek(): Int {
        while (true) {
            if (i >= n) { tokLen = 0; return END }
            val c = s[i]
            if (c != '\\') { tokLen = 1; return if (bareSpecial(c)) SP or c.code else c.code }
            if (i + 1 >= n) { tokLen = 1; return '\\'.code }
            val d = s[i + 1]
            when (d) {
                'v' -> { mode = 3; i += 2; continue }
                'm' -> { mode = 2; i += 2; continue }
                'M' -> { mode = 1; i += 2; continue }
                'V' -> { mode = 0; i += 2; continue }
                'c' -> { caseFlag = 1; i += 2; continue }
                'C' -> { caseFlag = 2; i += 2; continue }
                'Z' -> { i += 2; continue }
            }
            tokLen = 2
            if (d == '^' || d == '$') return d.code
            if (bareSpecial(d)) return d.code
            if (d in "(){}|+?=@%&<>~.*[" || d in "_zntrebiIkKfFpPsSdDxXoOwWhHaAlLuU" || d in '1'..'9') return SP or d.code
            return d.code
        }
    }

    private fun advance() { i += tokLen }
    private fun isSp(t: Int, c: Char) = t == (SP or c.code)

    fun translate(ignoreCase: Boolean): VimRegex {
        // \%#=1 and \%#=2 select a regexp engine: no meaning here
        if (s.startsWith("\\%#=") && s.length > 4 && s[4] in '0'..'2') i = 5
        val sb = StringBuilder()
        parseAlt(sb)
        if (peek() != END) {
            if (isSp(peek(), ')')) throw VimError("E55: Unmatched \\)")
            throw VimError("E486: Invalid pattern: $s")
        }
        // MULTILINE only for patterns run against joined lines: with it Java's ^ does not match in an empty input
        var flags = if (multiLine) Pattern.UNIX_LINES or Pattern.MULTILINE else Pattern.UNIX_LINES
        val ic = when (caseFlag) { 1 -> true; 2 -> false; else -> ignoreCase }
        if (ic) flags = flags or Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
        val p = try { Pattern.compile(sb.toString(), flags) } catch (e: PatternSyntaxException) {
            throw VimError("E867: (NFA) Unsupported or invalid pattern: $s")
        } catch (e: StackOverflowError) { throw VimError("E363: Pattern uses more memory than 'maxmempattern'") }
        return VimRegex(s, p, multiLine, zs.toIntArray(), ze.toIntArray(), groupMap)
    }

    private fun parseAlt(sb: StringBuilder) {
        parseBranch(sb)
        while (isSp(peek(), '|')) { advance(); sb.append('|'); parseBranch(sb) }
    }

    private fun parseBranch(sb: StringBuilder) {
        var cur = parseConcat()
        while (isSp(peek(), '&')) {
            advance()
            sb.append("(?=").append(cur).append(')')
            cur = parseConcat()
        }
        sb.append(cur)
    }

    private fun parseConcat(): String {
        val sb = StringBuilder()
        var atStart = true
        while (true) {
            val t = peek()
            if (t == END || isSp(t, '|') || isSp(t, '&') || isSp(t, ')')) break
            // a multi with nothing before it; "*" there is a literal
            if (isSp(t, '+') || isSp(t, '=') || isSp(t, '?') || isSp(t, '{') || isSp(t, '@')) {
                val ch = (t and SP.inv()).toChar()
                throw VimError("E64: " + (if (mode == 3) "" else "\\") + ch + " follows nothing")
            }
            var atom = parseAtom(atStart)
            val wasCaret = atom == "^"
            // multis
            var multis = 0
            while (true) {
                val m = peek()
                if (wasCaret && isSp(m, '*')) break
                if (multis > 0 && (isSp(m, '*') || isSp(m, '+') || isSp(m, '=') || isSp(m, '?') || isSp(m, '{') || isSp(m, '@')))
                    throw VimError("E871: (NFA regexp) Can't have a multi follow a multi")
                multis++
                if (isSp(m, '*')) { advance(); atom = unit(atom) + "*" }
                else if (isSp(m, '+')) { advance(); atom = unit(atom) + "+" }
                else if (isSp(m, '=') || isSp(m, '?')) { advance(); atom = unit(atom) + "?" }
                else if (isSp(m, '{')) { advance(); atom = unit(atom) + parseBraces() }
                else if (isSp(m, '@')) {
                    advance()
                    while (i < n && s[i].isDigit()) i++
                    val rest = s.substring(i, minOf(n, i + 2))
                    when {
                        rest.startsWith(">") -> { i++; atom = "(?>$atom)" }
                        rest.startsWith("=") -> { i++; atom = "(?=$atom)" }
                        rest.startsWith("!") -> { i++; atom = "(?!$atom)" }
                        rest == "<=" -> { i += 2; atom = "(?<=$atom)" }
                        rest == "<!" -> { i += 2; atom = "(?<!$atom)" }
                        else -> throw VimError("E59: Invalid character after \\@")
                    }
                } else break
            }
            sb.append(atom)
            atStart = wasCaret
        }
        return sb.toString()
    }

    private fun unit(atom: String): String = if (atom.length == 1) atom else "(?:$atom)"

    private fun parseBraces(): String {
        val close = s.indexOf('}', i)
        if (close < 0) throw VimError("E554: Syntax error in \\{...}")
        var body = s.substring(i, close)
        i = close + 1
        if (body.endsWith("\\")) body = body.substring(0, body.length - 1)
        var lazy = false
        if (body.startsWith("-")) { lazy = true; body = body.substring(1) }
        val comma = body.indexOf(',')
        val q: String
        try {
            q = if (comma < 0) {
                if (body.isEmpty()) "*" else "{${body.toInt()}}"
            } else {
                val a = body.substring(0, comma)
                val b = body.substring(comma + 1)
                var lo = if (a.isEmpty()) 0 else a.toInt()
                if (b.isEmpty()) { if (lo == 0) "*" else if (lo == 1) "+" else "{$lo,}" }
                else { var hi = b.toInt(); if (hi < lo) { val x = lo; lo = hi; hi = x }; "{$lo,$hi}" }
            }
        } catch (e: NumberFormatException) { throw VimError("E554: Syntax error in \\{...}") }
        return if (lazy) "$q?" else q
    }

    private fun quote(cp: Int, sb: StringBuilder) {
        if (cp < 128 && !(cp in '0'.code..'9'.code || cp in 'a'.code..'z'.code || cp in 'A'.code..'Z'.code || cp == ' '.code || cp == '_'.code)) {
            sb.append("\\x").append(String.format("%02x", cp))
        } else sb.appendCodePoint(cp)
    }

    private fun quoteStr(str: String): String {
        val sb = StringBuilder()
        var k = 0
        while (k < str.length) { val cp = str.codePointAt(k); quote(cp, sb); k += Character.charCount(cp) }
        return sb.toString()
    }

    private val kwClass: String by lazy {
        val sb = StringBuilder()
        var c = 0
        while (c < 256) {
            if (kw[c]) {
                var e = c
                while (e + 1 < 256 && kw[e + 1]) e++
                sb.append(String.format("\\x%02x", c))
                if (e > c) sb.append('-').append(String.format("\\x%02x", e))
                c = e + 1
            } else c++
        }
        sb.append("[\\p{L}\\p{N}&&[^\\x00-\\xff]]")
        sb.toString()
    }

    /** Content of a Java character class for a Vim class letter (lowercase form), or null. */
    private fun classContent(c: Char): String? = when (c) {
        's' -> " \\t"
        'd' -> "0-9"
        'x' -> "0-9A-Fa-f"
        'o' -> "0-7"
        'w' -> "0-9A-Za-z_"
        'h' -> "A-Za-z_"
        'a' -> "A-Za-z"
        'l' -> "a-z"
        'u' -> "A-Z"
        'i' -> "0-9A-Za-z_\\u00c0-\\u00ff"
        'k' -> kwClass
        'f' -> "0-9A-Za-z/.\\-_+,#$%~=\\u00a0-\\uffff"
        'p' -> "\\x20-\\x7e\\u00a0-\\uffff"
        else -> null
    }

    private fun classAtom(c: Char, withNl: Boolean): String? {
        if (withNl) multiLine = true
        val r: String = when (c) {
            'I', 'K', 'F', 'P' -> {
                val content = classContent(c.lowercaseChar())!!
                "[" + content + "&&[^0-9]" + (if (withNl) "]|\\n" else "]")
            }
            'S', 'D', 'X', 'O', 'W', 'H', 'A', 'L', 'U' -> {
                val content = classContent(c.lowercaseChar())!!
                val cls = "[^" + content + (if (withNl) "]" else "\\n]")
                if (c == 'L' || c == 'U') "(?-i:$cls)" else cls
            }
            else -> {
                val content = classContent(c) ?: return null
                val cls = "[" + content + (if (withNl) "\\n]" else "]")
                if (c == 'l' || c == 'u') "(?-i:$cls)" else cls
            }
        }
        return if (r.contains('|')) "(?:$r)" else r
    }

    private fun parseAtom(atStart: Boolean): String {
        val t = peek()
        advance()
        if (t and SP == 0) {
            var cp = t
            if (Character.isHighSurrogate(t.toChar()) && i < n && Character.isLowSurrogate(s[i])) {
                cp = Character.toCodePoint(t.toChar(), s[i]); i++
            }
            val sb = StringBuilder(); quote(cp, sb)
            return sb.toString()
        }
        val c = (t and SP.inv()).toChar()
        when (c) {
            '^' -> return if (atStart || mode == 3) "^" else "\\^"
            '$' -> {
                val save = i
                val nx = peek()
                val atEnd = nx == END || isSp(nx, '|') || isSp(nx, ')') || isSp(nx, '&') || isSp(nx, 'n') || mode == 3
                i = save
                return if (atEnd) "$" else "\\$"
            }
            '.' -> return "."
            '*' -> return "\\*"
            '~' -> return quoteStr(lastSubst ?: throw VimError("E33: No previous substitute regular expression"))
            '<' -> return "(?<![$kwClass])(?=[$kwClass])"
            '>' -> return "(?<=[$kwClass])(?![$kwClass])"
            '(' -> {
                vimGroups++
                javaGroups++
                if (vimGroups < 10) groupMap[vimGroups] = javaGroups
                val sb = StringBuilder("(")
                parseAlt(sb)
                if (!isSp(peek(), ')')) throw VimError("E54: Unmatched \\(")
                advance()
                return sb.append(')').toString()
            }
            '[' -> return parseCollection(false) ?: "\\["
            'n' -> { multiLine = true; return "\\n" }
            't' -> return "\\t"
            'e' -> return "\\x1b"
            'r' -> return "\\r"
            'b' -> return "\\x08"
            in '1'..'9' -> {
                val g = groupMap[c - '0']
                if (g == 0) throw VimError("E65: Illegal back reference")
                return "(?:\\$g)"
            }
            'z' -> {
                if (i < n && s[i] == 's') { i++; javaGroups++; zs.add(javaGroups); return "()" }
                if (i < n && s[i] == 'e') { i++; javaGroups++; ze.add(javaGroups); return "()" }
                throw VimError("E68: Invalid character after \\z")
            }
            '_' -> {
                if (i >= n) throw VimError("E63: Invalid use of \\_")
                val d = s[i]; i++
                when (d) {
                    '^' -> return "^"
                    '$' -> return "$"
                    '.' -> { multiLine = true; return "(?:.|\\n)" }
                    '[' -> return parseCollection(true) ?: throw VimError("E769: Missing ] after \\_[")
                    else -> return classAtom(d, true) ?: throw VimError("E63: Invalid use of \\_")
                }
            }
            '%' -> return parsePercent()
            '{', '+', '=', '?', '@' -> { val sb = StringBuilder(); quote(c.code, sb); return sb.toString() }
            ')', '|', '&' -> throw VimError("E486: Invalid pattern")
            else -> {
                classAtom(c, false)?.let { return it }
                val sb = StringBuilder(); quote(c.code, sb); return sb.toString()
            }
        }
    }

    private fun parsePercent(): String {
        if (i >= n) throw VimError("E71: Invalid character after \\%")
        val d = s[i]; i++
        when (d) {
            '(' -> {
                val sb = StringBuilder("(?:")
                parseAlt(sb)
                if (!isSp(peek(), ')')) throw VimError("E53: Unmatched \\%(")
                advance()
                return sb.append(')').toString()
            }
            '^' -> { multiLine = true; return "\\A" }
            '$' -> { multiLine = true; return "(?=\\n?\\z)" }
            'V', '#', 'C' -> return ""
            '[' -> {
                val atoms = ArrayList<String>()
                while (true) {
                    if (i >= n) throw VimError("E69: Missing ] after \\%[")
                    if (s[i] == ']') { i++; break }
                    atoms.add(parseAtom(false))
                }
                if (atoms.isEmpty()) throw VimError("E70: Empty \\%[]")
                val sb = StringBuilder()
                for (a in atoms) sb.append("(?:").append(a)
                for (a in atoms) sb.append(")?")
                return sb.toString()
            }
            'd', 'x', 'u', 'U', 'o' -> {
                val radix = if (d == 'd') 10 else if (d == 'o') 8 else 16
                val max = when (d) { 'x' -> 2; 'u' -> 4; 'U' -> 8; 'o' -> 4; else -> 10 }
                val st = i
                while (i < n && i - st < max && Character.digit(s[i], radix) >= 0) i++
                if (i == st) throw VimError("E678: Invalid character after \\%[dxouU]")
                val v = s.substring(st, i).toLong(radix).toInt()
                return "\\x{" + Integer.toHexString(v) + "}"
            }
            '\'' -> { if (i < n) i++; return "" }
            else -> {
                // \%23l \%<23l \%>23c \%23v ...
                var k = i - 1
                var cmp = ' '
                if (s[k] == '<' || s[k] == '>') { cmp = s[k]; k++ }
                if (k < n && s[k] == '\'') { i = minOf(n, k + 2); return "" }
                val st = k
                while (k < n && (s[k].isDigit() || s[k] == '.')) k++
                if (k < n && k > st && s[k] in "lcv") {
                    val num = s.substring(st, k).toIntOrNull() ?: 0
                    val kind = s[k]
                    i = k + 1
                    if (kind == 'l' || num <= 0) return ""
                    return when (cmp) {
                        ' ' -> "(?<=^.{${num - 1}})"
                        '<' -> if (num >= 2) "(?<=^.{0,${num - 2}})" else "(?!)"
                        else -> "(?<=^.{$num,${num + 2000}})"
                    }
                }
                throw VimError("E71: Invalid character after \\%")
            }
        }
    }

    /** Parses a `[...]` collection; `i` is just after the '['. Returns null (and leaves `i`) if it is not one. */
    private fun parseCollection(withNl: Boolean): String? {
        var k = i
        val sb = StringBuilder("[")
        var negated = false
        if (k < n && s[k] == '^') { negated = true; sb.append('^'); k++ }
        var first = true
        var prev = -1 // last single code point, usable as range start
        var hasNl = false
        var closed = false
        fun emit(cp: Int) {
            if (cp < 128 && !(cp in '0'.code..'9'.code || cp in 'a'.code..'z'.code || cp in 'A'.code..'Z'.code)) sb.append(String.format("\\x%02x", cp))
            else sb.appendCodePoint(cp)
        }
        while (k < n) {
            val c = s[k]
            if (c == ']' && !first) { closed = true; k++; break }
            first = false
            var cp: Int
            if (c == '[' && k + 1 < n && (s[k + 1] == ':' || s[k + 1] == '=' || s[k + 1] == '.')) {
                val kind = s[k + 1]
                val end = s.indexOf("$kind]", k + 2)
                if (end > 0) {
                    val name = s.substring(k + 2, end)
                    if (kind == ':') {
                        val cls = when (name) {
                            "alpha" -> "\\p{IsAlphabetic}"; "digit" -> "0-9"; "alnum" -> "\\p{IsAlphabetic}0-9"; "lower" -> "\\p{Ll}"
                            "upper" -> "\\p{Lu}"; "punct" -> "\\p{Punct}"; "space" -> " \\t\\n\\x0b\\f\\r"; "blank" -> " \\t"
                            "xdigit" -> "0-9A-Fa-f"; "cntrl" -> "\\p{Cntrl}"; "print" -> "\\x20-\\x7e\\u00a0-\\uffff"; "graph" -> "\\x21-\\x7e"
                            "return" -> "\\r"; "tab" -> "\\t"; "escape" -> "\\x1b"; "backspace" -> "\\x08"
                            "ident" -> "0-9A-Za-z_\\u00c0-\\u00ff"; "keyword" -> kwClass; "fname" -> classContent('f')!!
                            else -> null
                        }
                        if (cls != null) { sb.append(cls); k = end + 2; prev = -1; continue }
                    } else if (name.isNotEmpty()) {
                        emit(name.codePointAt(0)); k = end + 2; prev = -1; continue
                    }
                }
            }
            if (c == '\\' && k + 1 < n) {
                val d = s[k + 1]
                when (d) {
                    'e' -> { cp = 27; k += 2 }
                    't' -> { cp = 9; k += 2 }
                    'r' -> { cp = 13; k += 2 }
                    'b' -> { cp = 8; k += 2 }
                    'n' -> { cp = 10; k += 2; hasNl = true }
                    ']', '^', '-', '\\' -> { cp = d.code; k += 2 }
                    'd', 'o', 'x', 'u', 'U' -> {
                        val radix = if (d == 'd') 10 else if (d == 'o') 8 else 16
                        val max = when (d) { 'x' -> 2; 'u' -> 4; 'U' -> 8; 'o' -> 4; else -> 10 }
                        var e = k + 2
                        while (e < n && e - (k + 2) < max && Character.digit(s[e], radix) >= 0) e++
                        if (e == k + 2) { cp = '\\'.code; k++ } else { cp = s.substring(k + 2, e).toLong(radix).toInt(); k = e }
                    }
                    else -> { cp = '\\'.code; k++ }
                }
            } else {
                cp = s.codePointAt(k)
                k += Character.charCount(cp)
            }
            // range?
            if (k + 1 < n && s[k] == '-' && s[k + 1] != ']') {
                var k2 = k + 1
                var hi: Int
                if (s[k2] == '\\' && k2 + 1 < n && s[k2 + 1] in "]^-\\") { hi = s[k2 + 1].code; k2 += 2 }
                else if (s[k2] == '\\' && k2 + 1 < n && s[k2 + 1] in "etrb") { hi = when (s[k2 + 1]) { 'e' -> 27; 't' -> 9; 'r' -> 13; else -> 8 }; k2 += 2 }
                else if (s[k2] == '\\' && k2 + 2 < n && s[k2 + 1] in "doxuU" && Character.digit(s[k2 + 2], if (s[k2 + 1] == 'd') 10 else if (s[k2 + 1] == 'o') 8 else 16) >= 0) {
                    val d2 = s[k2 + 1]
                    val radix = if (d2 == 'd') 10 else if (d2 == 'o') 8 else 16
                    val max = when (d2) { 'x' -> 2; 'u' -> 4; 'U' -> 8; 'o' -> 4; else -> 10 }
                    var e = k2 + 2
                    while (e < n && e - (k2 + 2) < max && Character.digit(s[e], radix) >= 0) e++
                    hi = s.substring(k2 + 2, e).toLong(radix).toInt(); k2 = e
                }
                else { hi = s.codePointAt(k2); k2 += Character.charCount(hi) }
                if (hi < cp) throw VimError("E944: Reverse range in character class")
                emit(cp); sb.append('-'); emit(hi)
                k = k2
                prev = -1
                continue
            }
            emit(cp)
            prev = cp
        }
        if (!closed) return null
        i = k
        if (withNl) { multiLine = true; if (negated) return "(?:" + sb.append("]").toString() + "|\\n)" else sb.append("\\n") }
        else if (negated && !hasNl) sb.append("\\n")
        if (hasNl) multiLine = true
        sb.append(']')
        return sb.toString()
    }
}
