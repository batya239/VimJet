package org.vimjet.engine

class VimError(val msg: String) : RuntimeException(msg, null, false, false)

/** Vim options. Values live in a map keyed by full name; the hot ones are mirrored in fields. */
class Options {
    private class Def(val name: String, val short: String, val default: Any)

    private val defs = LinkedHashMap<String, Def>()
    private val byShort = HashMap<String, Def>()
    private val values = HashMap<String, Any>()

    // Mirrors of frequently read options, refreshed by [refresh].
    var shiftwidth = 8; private set
    var tabstop = 8; private set
    var softtabstop = 0; private set
    var expandtab = false; private set
    var autoindent = false; private set
    var smartindent = false; private set
    var shiftround = false; private set
    var textwidth = 0; private set
    var ignorecase = false; private set
    var smartcase = false; private set
    var wrapscan = true; private set
    var magic = true; private set
    var iskeyword = ""; private set
    var virtualedit = ""; private set
    var selection = "inclusive"; private set
    var whichwrap = "b,s"; private set
    var startofline = true; private set
    var tildeop = false; private set
    var joinspaces = true; private set
    var nrformats = ""; private set
    var backspace = ""; private set
    var matchpairs = ""; private set
    var scrolloff = 0; private set
    var hlsearch = false; private set
    var incsearch = false; private set
    var wrap = true; private set
    var gdefault = false; private set
    var smarttab = false; private set
    var cpoptions = ""; private set
    var formatoptions = ""; private set
    var scroll = 0; private set
    var list = false; private set
    var clipboard = ""; private set
    var revision = 0; private set

    /** Characters < 256 that are keyword characters according to 'iskeyword'. */
    var keywordTable = BooleanArray(256); private set

    val veAll: Boolean get() = virtualedit.contains("all")
    val veBlock: Boolean get() = veAll || virtualedit.contains("block")
    val veOnemore: Boolean get() = veAll || virtualedit.contains("onemore")
    val veInsert: Boolean get() = veAll || virtualedit.contains("insert")
    val selExclusive: Boolean get() = selection == "exclusive"

    /** 'vartabstop' / 'varsofttabstop' as lists of widths, null when not set. */
    var vts: IntArray? = null; private set
    var vsts: IntArray? = null; private set

    /** What to pass as "ts" to the [TextUtil] column functions: 'tabstop', or a handle for 'vartabstop'. */
    var tabs = 8; private set

    /** "ts"-style value for 'softtabstop' / 'varsofttabstop'; 0 when neither is set. */
    var softTabs = 0; private set

    /** Effective 'shiftwidth' (0 means 'tabstop', or the first 'vartabstop' width). */
    val sw: Int get() = if (shiftwidth != 0) shiftwidth else vts?.get(0) ?: tabstop

    /** Effective 'softtabstop' (negative means 'shiftwidth'). */
    val sts: Int get() = if (softtabstop < 0) sw else softtabstop

    private fun parseStops(s: String): IntArray? {
        if (s.isEmpty()) return null
        val l = s.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 }
        return if (l.isEmpty()) null else l.toIntArray()
    }

    private fun def(name: String, short: String, default: Any) {
        val d = Def(name, short, default)
        defs[name] = d
        if (short.isNotEmpty()) byShort[short] = d
        values[name] = default
    }

    init {
        def("shiftwidth", "sw", 8); def("tabstop", "ts", 8); def("softtabstop", "sts", 0)
        def("expandtab", "et", false); def("autoindent", "ai", false); def("smartindent", "si", false)
        def("shiftround", "sr", false); def("textwidth", "tw", 0); def("ignorecase", "ic", false)
        def("smartcase", "scs", false); def("wrapscan", "ws", true); def("magic", "", true)
        def("iskeyword", "isk", "@,48-57,_,192-255"); def("virtualedit", "ve", "")
        def("selection", "sel", "inclusive"); def("whichwrap", "ww", "b,s"); def("startofline", "sol", true)
        def("tildeop", "top", false); def("joinspaces", "js", true); def("nrformats", "nf", "bin,octal,hex")
        def("backspace", "bs", "indent,eol,start"); def("matchpairs", "mps", "(:),{:},[:]")
        def("scrolloff", "so", 0); def("hlsearch", "hls", false); def("incsearch", "is", false)
        // Known to the engine but with little or no effect.
        def("wrap", "", true); def("gdefault", "gd", false); def("smarttab", "sta", false)
        def("cpoptions", "cpo", "aABceFsz"); def("formatoptions", "fo", "tcq"); def("scroll", "scr", 0)
        def("list", "", false); def("clipboard", "cb", ""); def("number", "nu", false)
        def("relativenumber", "rnu", false); def("cindent", "cin", false); def("copyindent", "ci", false)
        def("preserveindent", "pi", false); def("wrapmargin", "wm", 0); def("undolevels", "ul", 1000)
        def("report", "", 2); def("scrolljump", "sj", 1); def("sidescroll", "ss", 0); def("sidescrolloff", "siso", 0)
        def("showmatch", "sm", false); def("showmode", "smd", true); def("showcmd", "sc", false)
        def("ruler", "ru", true); def("timeout", "to", true); def("timeoutlen", "tm", 1000)
        def("ttimeout", "", false); def("ttimeoutlen", "ttm", -1); def("history", "hi", 200)
        def("comments", "com", "s1:/*,mb:*,ex:*/,://,b:#,:%,:XCOMM,n:>,fb:-"); def("cinwords", "cinw", "if,else,while,do,for,switch")
        def("paragraphs", "para", "IPLPPPQPP TPHPLIPpLpItpplpipbp"); def("sections", "sect", "SHNHH HUnhsh")
        def("linebreak", "lbr", false); def("display", "dy", ""); def("keymodel", "km", ""); def("selectmode", "slm", "")
        def("modifiable", "ma", true); def("readonly", "ro", false); def("lazyredraw", "lz", false)
        def("fixendofline", "fixeol", true); def("endofline", "eol", true); def("encoding", "enc", "utf-8")
        def("fileformat", "ff", "unix"); def("quoteescape", "qe", "\\"); def("revins", "ri", false)
        def("delcombine", "deco", false); def("esckeys", "ek", true); def("more", "", true); def("belloff", "bo", "")
        def("errorbells", "eb", false); def("visualbell", "vb", false); def("cursorline", "cul", false)
        def("laststatus", "ls", 1); def("cmdheight", "ch", 1); def("foldenable", "fen", true)
        def("foldmethod", "fdm", "manual"); def("spell", "", false); def("filetype", "ft", ""); def("syntax", "syn", "")
        def("lisp", "", false); def("breakindent", "bri", false); def("showbreak", "sbr", ""); def("isfname", "isf", "@,48-57,/,.,-,_,+,,,#,$,%,~,=")
        def("isident", "isi", "@,48-57,_,192-255"); def("mouse", "", ""); def("hidden", "hid", false)
        def("modified", "mod", false); def("swapfile", "swf", false); def("undofile", "udf", false)
        def("regexpengine", "re", 0); def("maxmempattern", "mmp", 1000); def("cedit", "", ""); def("wildmenu", "wmnu", false)
        def("formatlistpat", "flp", "^\\s*\\d\\+[\\]:.)}\\t ]\\s*"); def("formatprg", "fp", ""); def("equalprg", "ep", "")
        def("indentexpr", "inde", ""); def("shell", "sh", "sh"); def("langmap", "lmap", ""); def("digraph", "dg", false)
        def("insertmode", "im", false); def("paste", "", false); def("smoothscroll", "sms", false)
        def("splitkeep", "spk", "cursor"); def("startofline", "sol", true); def("compatible", "cp", false)
        def("vartabstop", "vts", ""); def("varsofttabstop", "vsts", ""); def("jumpoptions", "jop", "")
        def("cursorcolumn", "cuc", false); def("conceallevel", "cole", 0); def("numberwidth", "nuw", 4)
        def("signcolumn", "scl", "auto"); def("colorcolumn", "cc", ""); def("tagcase", "tc", "followic")
        def("infercase", "inf", false); def("complete", "cpt", ".,w,b,u,t,i"); def("completeopt", "cot", "menu,preview")
        def("shortmess", "shm", "filnxtToOS"); def("matchtime", "mat", 5); def("nrformats", "nf", "bin,octal,hex")
        def("allowrevins", "ari", false); def("rightleft", "rl", false); def("binary", "bin", false)
        def("updatetime", "ut", 4000); def("window", "wi", 0); def("lines", "", 24); def("columns", "co", 80)
        refresh()
    }

    private fun num(n: String) = values[n] as Int
    private fun bool(n: String) = values[n] as Boolean
    private fun str(n: String) = values[n] as String

    private fun refresh() {
        shiftwidth = num("shiftwidth"); tabstop = num("tabstop"); softtabstop = num("softtabstop")
        expandtab = bool("expandtab"); autoindent = bool("autoindent"); smartindent = bool("smartindent")
        shiftround = bool("shiftround"); textwidth = num("textwidth"); ignorecase = bool("ignorecase")
        smartcase = bool("smartcase"); wrapscan = bool("wrapscan"); magic = bool("magic")
        virtualedit = str("virtualedit"); selection = str("selection"); whichwrap = str("whichwrap")
        startofline = bool("startofline"); tildeop = bool("tildeop"); joinspaces = bool("joinspaces")
        nrformats = str("nrformats"); backspace = str("backspace"); matchpairs = str("matchpairs")
        scrolloff = num("scrolloff"); hlsearch = bool("hlsearch"); incsearch = bool("incsearch")
        wrap = bool("wrap"); gdefault = bool("gdefault"); smarttab = bool("smarttab")
        cpoptions = str("cpoptions"); formatoptions = str("formatoptions"); scroll = num("scroll")
        list = bool("list"); clipboard = str("clipboard")
        vts = parseStops(str("vartabstop")); vsts = parseStops(str("varsofttabstop"))
        tabs = vts?.let { TextUtil.vtsHandle(it) } ?: tabstop
        softTabs = vsts?.let { TextUtil.vtsHandle(it) } ?: sts
        val isk = str("iskeyword")
        if (isk != iskeyword) {
            iskeyword = isk
            keywordTable = parseCharList(isk)
        }
        revision++
    }

    fun get(name: String): Any? = (defs[name] ?: byShort[name])?.let { values[it.name] }

    /** Executes the arguments of one `:set` command. Returns text to show for queries, or null. */
    fun set(args: String): String? {
        val out = StringBuilder()
        var i = 0
        val n = args.length
        try {
            while (i < n) {
                while (i < n && args[i] == ' ') i++
                if (i >= n) break
                val sb = StringBuilder()
                while (i < n && args[i] != ' ') {
                    if (args[i] == '\\' && i + 1 < n) { i++ }
                    sb.append(args[i]); i++
                }
                val r = setOne(sb.toString())
                if (r != null) { if (out.isNotEmpty()) out.append("  "); out.append(r) }
            }
        } finally {
            refresh()
        }
        return if (out.isEmpty()) null else out.toString()
    }

    private fun find(name: String, arg: String): Def =
        defs[name] ?: byShort[name] ?: throw VimError("E518: Unknown option: $arg")

    private fun show(d: Def): String = when (val v = values[d.name]) {
        is Boolean -> (if (v) "  " else "no") + d.name
        else -> "  ${d.name}=$v"
    }

    private fun setOne(arg: String): String? {
        if (arg == "all&") { for (d in defs.values) values[d.name] = d.default; return null }
        if (arg == "all") return null
        var p = 0
        while (p < arg.length && (arg[p].isLetterOrDigit() || arg[p] == '_')) p++
        var name = arg.substring(0, p)
        val rest = arg.substring(p)
        if (rest.isEmpty() || rest == "!" || rest == "&" || rest == "?" || rest == "&vim" || rest == "&vi") {
            var d = defs[name] ?: byShort[name]
            var prefix = ""
            if (d == null || values[d.name] !is Boolean) {
                if (name.startsWith("no")) { val d2 = defs[name.substring(2)] ?: byShort[name.substring(2)]; if (d2 != null && values[d2.name] is Boolean) { d = d2; prefix = "no" } }
                else if (name.startsWith("inv")) { val d2 = defs[name.substring(3)] ?: byShort[name.substring(3)]; if (d2 != null && values[d2.name] is Boolean) { d = d2; prefix = "inv" } }
            }
            if (d == null) throw VimError("E518: Unknown option: $arg")
            val cur = values[d.name]
            when {
                rest == "?" -> return show(d)
                rest.startsWith("&") -> values[d.name] = d.default
                cur is Boolean -> values[d.name] = when {
                    rest == "!" || prefix == "inv" -> !cur
                    prefix == "no" -> false
                    else -> true
                }
                rest == "!" -> throw VimError("E488: Trailing characters: $arg")
                else -> return show(d)
            }
            return null
        }
        val d = find(name, arg)
        val cur = values[d.name]
        val op: Char
        val value: String
        when {
            rest.startsWith("=") || rest.startsWith(":") -> { op = '='; value = rest.substring(1) }
            rest.length >= 2 && rest[1] == '=' && rest[0] in "+-^" -> { op = rest[0]; value = rest.substring(2) }
            else -> throw VimError("E488: Trailing characters: $arg")
        }
        when (cur) {
            is Boolean -> throw VimError("E474: Invalid argument: $arg")
            is Int -> {
                val v = value.toIntOrNull() ?: throw VimError("E521: Number required after =: $arg")
                val nv = when (op) { '+' -> cur + v; '-' -> cur - v; '^' -> cur * v; else -> v }
                if (nv < 0 && d.name in NON_NEGATIVE) throw VimError("E487: Argument must be positive: $arg")
                if (d.name == "tabstop" && nv == 0) throw VimError("E487: Argument must be positive: $arg")
                values[d.name] = nv
            }
            is String -> {
                val commaList = d.name !in FLAG_LISTS
                val nv = when (op) {
                    '+' -> if (cur.isEmpty() || !commaList) cur + value else if (value.isEmpty()) cur else "$cur,$value"
                    '^' -> if (cur.isEmpty() || !commaList) value + cur else if (value.isEmpty()) cur else "$value,$cur"
                    '-' -> if (commaList) cur.split(',').filter { it != value }.joinToString(",") else {
                        if (cur.contains(value)) cur.replaceFirst(value, "") else cur.filter { it !in value }
                    }
                    else -> value
                }
                validate(d.name, nv, arg)
                values[d.name] = nv
            }
        }
        return null
    }

    private fun validate(name: String, v: String, arg: String) {
        fun oneOf(vararg ok: String) { if (v.isNotEmpty() && v.split(',').any { it !in ok }) throw VimError("E474: Invalid argument: $arg") }
        when (name) {
            "selection" -> if (v !in arrayOf("inclusive", "exclusive", "old")) throw VimError("E474: Invalid argument: $arg")
            "virtualedit" -> oneOf("block", "insert", "all", "onemore", "none", "NONE")
            "nrformats" -> oneOf("bin", "octal", "hex", "alpha", "unsigned", "blank")
            "backspace" -> if (v != "0" && v != "1" && v != "2" && v != "3") oneOf("indent", "eol", "start", "nostop")
        }
    }

    companion object {
        private val NON_NEGATIVE = setOf("shiftwidth", "tabstop", "textwidth", "scrolloff", "scroll", "wrapmargin", "sidescroll", "sidescrolloff", "report", "history")
        private val FLAG_LISTS = setOf("cpoptions", "formatoptions", "shortmess", "whichwrap_", "mouse")

        /** Parses an 'iskeyword'-style list into a table for characters below 256. */
        fun parseCharList(spec: String): BooleanArray {
            val t = BooleanArray(256)
            var i = 0
            val n = spec.length
            fun readChar(): Int {
                if (i < n && spec[i].isDigit()) {
                    var v = 0
                    while (i < n && spec[i].isDigit()) { v = v * 10 + (spec[i] - '0'); i++ }
                    return v
                }
                return if (i < n) spec[i++].code else -1
            }
            while (i < n) {
                var neg = false
                if (spec[i] == '^' && i + 1 < n && spec[i + 1] != ',') { neg = true; i++ }
                val a = readChar()
                var b = a
                if (i + 1 < n && spec[i] == '-' && spec[i + 1] != ',') { i++; b = readChar() }
                else if (i < n && spec[i] == '-' && i + 1 == n) { /* trailing '-' */ }
                if (a == '@'.code && b == a && !(i >= 2 && spec[i - 2] == '-')) {
                    for (c in 0 until 256) if (Character.isLetter(c)) t[c] = !neg
                } else if (a in 0..255) {
                    for (c in a..minOf(b, 255)) t[c] = !neg
                }
                if (i < n && spec[i] == ',') i++
            }
            return t
        }
    }
}
