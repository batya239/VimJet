package org.vimjet.bench

/**
 * One measured operation.
 * [setup] is typed once (untimed), [pre] is typed untimed before every repetition, [op] is the timed key sequence.
 * [budgetMs] > 0 sets the engine's time budget the way the IDE does (the "freeze" group): the scenario passes when
 * a single [op] returns within the budget plus a small tolerance.
 */
class Scenario(
    val group: String,
    val name: String,
    val shape: String,
    val setup: String,
    val op: String,
    val reps: Int,
    val pre: String = "",
    val budgetMs: Long = 0,
    /** Measure retained heap growth over all repetitions (undo memory). */
    val heap: Boolean = false,
    /** Typed once (untimed) after the repetitions, before the heap is measured. */
    val post: String = "",
) {
    val id: String get() = "$group/$name@$shape"
}

object Shapes {
    val small = mapOf(
        "1k" to "1k", "100k" to "1k", "1M" to "1k", "one1M" to "one4k", "one10M" to "one4k",
        "mb100k" to "mb1k", "tabs100k" to "tabs1k", "block100k" to "block1k", "aline1M" to "aline4k", "wide100k" to "wide1k",
        "xs40" to "xs40", "long100k" to "long1k",
    )

    fun codeLine(i: Int): String = when (i % 8) {
        0 -> "fun compute$i(alpha: Int, beta: String): Int {"
        1 -> "    val result = alpha * $i + beta.length // comment a b"
        2 -> "    if (result > 10 && (alpha - 1) < [beta].size) {"
        3 -> "        println(\"value: \$result and more text here\")"
        4 -> "    }"
        5 -> "    return result"
        6 -> "}"
        else -> ""
    }

    private fun tabLine(i: Int): String = when (i % 8) {
        0 -> "fun compute$i(alpha: Int,\tbeta: String): Int {"
        1 -> "\tval result\t= alpha * $i\t+ beta.length\t// comment a b"
        2 -> "\tif (result > 10 && (alpha - 1) < [beta].size) {"
        3 -> "\t\tprintln(\"value:\t\$result and more\ttext here\")"
        4 -> "\t}"
        5 -> "\treturn\tresult"
        6 -> "}"
        else -> ""
    }

    private fun mbLine(i: Int): String = when (i % 4) {
        0 -> "функция вычислить$i(альфа: число, бета: строка) { // привет мир"
        1 -> "    漢字かな交じり文 $i 日本語のテキスト、中文文本 (括弧) 「引用」"
        2 -> "    émoji 😀 naïve café 🎉 $i señor 👍 über straße — “quotes” …"
        else -> "} // конец 終わり 🏁"
    }

    private fun lines(n: Int, f: (Int) -> String): List<String> { val l = ArrayList<String>(n); for (i in 0 until n) l.add(f(i)); return l }

    private fun oneLine(size: Int): List<String> {
        val sb = StringBuilder(size + 128)
        sb.append('[')
        var i = 0
        while (sb.length < size) { sb.append("function f").append(i).append("(a,b){return [a+b,\"str \"+a,{k:1,v:(a*b)}];} "); i++ }
        sb.append(']')
        return listOf(sb.toString())
    }

    private fun block(n: Int): List<String> {
        val l = ArrayList<String>(n + 2)
        l.add("object Big {")
        for (i in 0 until n / 8 * 8) l.add("    " + codeLine(i))
        l.add("}")
        return l
    }

    fun build(shape: String): List<String> = when (shape) {
        "1k" -> lines(1_000, ::codeLine)
        "100k" -> lines(100_000, ::codeLine)
        "1M" -> lines(1_000_000, ::codeLine)
        "one4k" -> oneLine(4_000)
        "one1M" -> oneLine(1_000_000)
        "one10M" -> oneLine(10_000_000)
        "mb1k" -> lines(1_000, ::mbLine)
        "mb100k" -> lines(100_000, ::mbLine)
        "tabs1k" -> lines(1_000, ::tabLine)
        "tabs100k" -> lines(100_000, ::tabLine)
        "block1k" -> block(1_000)
        "block100k" -> block(100_000)
        // one long line of prose (formatting a giant line) and one of a single repeated letter (regex backtracking)
        "aline4k" -> listOf("lorem ipsum dolor sit amet ".repeat(4_000 / 27))
        "aline1M" -> listOf("lorem ipsum dolor sit amet ".repeat(1_000_000 / 27))
        "xs40" -> listOf("x".repeat(40), "x".repeat(40) + "z")
        "wide1k" -> lines(1_000) { "word$it " + "lorem ipsum dolor sit amet ".repeat(8) }
        "wide100k" -> lines(100_000) { "word$it " + "lorem ipsum dolor sit amet ".repeat(8) }
        "long1k" -> lines(1_000) { codeLine(it) + " " + "x = y; ".repeat(40) }
        "long100k" -> lines(100_000) { codeLine(it) + " " + "x = y; ".repeat(40) }
        else -> error("unknown shape $shape")
    }
}

object Scenarios {
    private val out = ArrayList<Scenario>()
    private fun s(group: String, name: String, shape: String, setup: String, op: String, reps: Int, pre: String = "", budget: Long = 0, heap: Boolean = false, post: String = "") {
        out.add(Scenario(group, name, shape, setup, op, reps, pre, budget, heap, post))
    }

    /** Keys that put the cursor in the middle of a buffer of the given shape. */
    private fun mid(shape: String): String = when (shape) {
        "1k" -> ":500<CR>"
        "100k", "mb100k", "tabs100k", "block100k", "wide100k", "long100k" -> ":50001<CR>"
        "1M" -> ":500001<CR>"
        "one1M" -> "500000|"
        "one10M" -> "5000000|"
        else -> ""
    }

    val all: List<Scenario> by lazy {
        val lineShapes = listOf("1k", "100k", "1M", "mb100k", "tabs100k")
        val oneShapes = listOf("one1M", "one10M")
        val allShapes = lineShapes + oneShapes

        // ---- motions ---------------------------------------------------------------------------------------------
        for (sh in allShapes) {
            for (k in listOf("h", "j", "k", "l", "w", "b", "e", "0", "$")) s("motion", k, sh, mid(sh), k, 2000)
            s("motion", "G gg", sh, "", "Ggg", 300)
            s("motion", "<C-d>", sh, "", "<C-d>", 500)
            s("motion", "<C-f>", sh, "", "<C-f>", 500)
            s("motion", "fe", sh, mid(sh), "fe", 1000)
            s("motion", "ta ;", sh, mid(sh) + "ta", ";", 1000)
            s("motion", "% near", sh, mid(sh) + "f(", "%", 1000)
        }
        s("motion", "fZ nomatch", "one10M", "", "fZ", 20)
        s("motion", "% far", "block100k", "gg$", "%", 20)
        s("motion", "% far", "one1M", "0", "%", 20)
        s("motion", "% far", "one10M", "0", "%", 5)
        s("motion", "} paragraph", "100k", mid("100k"), "}", 2000)
        s("motion", "H M L", "1M", mid("1M"), "HML", 500)
        s("motion", "zz zt zb", "1M", mid("1M"), "zzztzb", 500)
        s("motion", "50%", "1M", "", "50%", 300)
        s("motion", "j wrap long lines", "wide100k", mid("wide100k"), "j", 2000)

        // ---- single edits ----------------------------------------------------------------------------------------
        for (sh in allShapes) {
            val r = if (sh == "one10M") 30 else if (sh == "one1M") 200 else 1000
            s("edit", "x", sh, mid(sh), "x", r)
            s("edit", "dw", sh, mid(sh), "dw", r)
            s("edit", "cw", sh, mid(sh), "cwfoo<Esc>w", r)
            s("edit", "yy", sh, mid(sh), "yy", r)
            s("edit", "yw", sh, mid(sh), "yw", r)
            s("edit", ". (x)", sh, mid(sh) + "x", ".", r)
            s("edit", "u (x)", sh, mid(sh), "u", r, pre = "x")
            s("edit", "<C-r> (x)", sh, mid(sh), "<C-r>", r, pre = "xu")
            s("edit", "~", sh, mid(sh), "~", r)
            s("edit", "rX", sh, mid(sh), "rXl", r)
            s("edit", "p (word)", sh, mid(sh) + "yw", "p", r)
            s("insert", "type char", sh, mid(sh) + "i", "x", 1000)
            s("insert", "type 1000 + <Esc>", sh, mid(sh), "i" + "x".repeat(1000) + "<Esc>", 3)
            s("insert", "<Esc> after 1000", sh, mid(sh), "<Esc>", 5, pre = "i" + "x".repeat(1000))
            s("insert", "1000ix<Esc>", sh, mid(sh), "1000ix<Esc>", 5)
            s("insert", "<BS>", sh, mid(sh) + "i" + "x".repeat(600), "<BS>", 500)
        }
        for (sh in lineShapes) {
            s("edit", "dd", sh, mid(sh), "dd", 1000)
            s("edit", "p (line)", sh, mid(sh) + "yy", "p", 1000)
            s("edit", "P (line)", sh, mid(sh) + "yy", "P", 1000)
            s("edit", "J", sh, mid(sh), "Jj", 300)
            s("edit", ">>", sh, mid(sh), ">>j", 1000)
            s("edit", "o line<Esc>", sh, mid(sh), "oline<Esc>", 1000)
            s("insert", "<CR>", sh, mid(sh) + "i", "<CR>", 1000)
            s("edit", "<C-a>", sh, mid(sh), "<C-a>", 1000)
        }
        s("insert", "type char autowrap tw=78", "100k", mid("100k") + ":set tw=78<CR>o", "word ", 1000)
        s("insert", "100000ix<Esc>", "100k", mid("100k"), "100000ix<Esc>", 2)

        // ---- undo chains and undo memory -------------------------------------------------------------------------
        s("undo", "1000 x then 1000u", "100k", mid("100k"), "1000u", 3, pre = "x".repeat(1000))
        s("undo", "1000 x,u then 1000<C-r>", "100k", mid("100k"), "1000<C-r>", 3, pre = "x".repeat(1000) + "1000u")
        s("undo", "20000 (xj) then 20000u", "100k", "gg", "20000u", 1, pre = "xj".repeat(20000))
        s("undo", "u of dd", "1M", mid("1M"), "u", 500, pre = "dd")
        s("undo", "u of :%s (100k lines)", "100k", "", "u", 3, pre = ":%s/a/b/g<CR>")
        s("undo", "<C-r> of :%s (100k lines)", "100k", "", "<C-r>", 3, pre = ":%s/a/b/g<CR>u")
        s("undo", "u of dG (1M lines)", "1M", "", "u", 3, pre = "ggdG")
        s("undo", "U", "100k", mid("100k"), "U", 300, pre = "xxx")
        s("undo", "heap: 100k x edits", "100k", "gg", "xj", 100_000, heap = true)
        s("undo", "heap: 100k inserts ia<Esc>", "100k", "gg", "ia<Esc>j", 100_000, heap = true)
        s("undo", "heap: 2k x edits on a 1 MB line", "one1M", mid("one1M"), "x", 2_000, heap = true)
        s("undo", "heap: 100k x edits, 26 marks set", "100k", (('a'..'z').joinToString("") { "m${it}j" }) + "gg", "xj", 100_000, heap = true)
        s("undo", "heap: 100k dd on 1M lines", "1M", "gg", "dd", 100_000, heap = true)

        // ---- visual ----------------------------------------------------------------------------------------------
        for (sh in listOf("100k", "1M", "mb100k", "tabs100k")) {
            s("visual", "v + j extend", sh, "ggv", "j", 5000)
            s("visual", "V + j extend", sh, "ggV", "j", 5000)
            s("visual", "<C-v> + j extend", sh, "gg<C-v>", "j", 5000)
            s("visual", "<C-v> + l extend (5000 lines tall)", sh, "gg<C-v>5000j", "l", 30)
        }
        for (sh in listOf("100k", "1M")) {
            s("visual", "ggVGd", sh, "", "ggVGd", 1, pre = "")
            s("visual", "ggVGy", sh, "", "ggVGy", 3)
            s("visual", "ggvGd", sh, "", "ggvGd", 1)
            s("visual", "ggVG>", sh, "", "ggVG>", 1)
            s("visual", "ggVG=", sh, "", "ggVG=", 1)
            s("visual", "ggVGJ", sh, "", "ggVGJ", 1)
            s("visual", "ggVG~", sh, "", "ggVG~", 1)
            s("visual", "ggVGgq", sh, "", "ggVGgq", 1)
            s("visual", "<C-v>G\$A;<Esc>", sh, "", "gg<C-v>G\$A;<Esc>", 1)
            s("visual", "<C-v>GI//<Esc>", sh, "", "gg<C-v>GI//<Esc>", 1)
            s("visual", "<C-v>Glld", sh, "", "gg<C-v>Glld", 1)
            s("visual", "<C-v>Gllc__<Esc>", sh, "", "gg<C-v>Gllc__<Esc>", 1)
            s("visual", "<C-v>Gllrx", sh, "", "gg<C-v>Gllrx", 1)
            s("visual", "<C-v>Glly then P", sh, "gg<C-v>Glly", "P", 1)
            s("visual", "gv", sh, "ggVG<Esc>", "gv<Esc>", 300)
        }
        s("visual", "v\$ on long line + d", "one1M", "", "0v\$d", 1)
        s("visual", "v\$ on long line + d", "one10M", "", "0v\$d", 1)
        s("visual", "v + l extend", "one10M", mid("one10M") + "v", "l", 1000)
        s("visual", "v + w extend", "one1M", mid("one1M") + "v", "w", 1000)

        // ---- search ----------------------------------------------------------------------------------------------
        for (sh in listOf("100k", "1M")) {
            val far = if (sh == "100k") "compute99992" else "compute999992"
            s("search", "incsearch type $far key by key + <CR>", sh, ":set incsearch<CR>", "/$far<CR>gg", 3)
            for ((i, c) in far.withIndex()) if (i == 0 || i == 6 || i == 7 || i == far.length - 1)
                s("search", "incsearch key #${i + 1} '$c' of $far", sh, ":set incsearch<CR>", c.toString(), 5, pre = "<Esc>gg/" + far.substring(0, i))
            s("search", "/far<CR> (no incsearch)", sh, "", "/$far<CR>gg", 3)
            s("search", "?far<CR> backward", sh, "G", "?compute8<CR>G", 3)
            s("search", "n", sh, "/result<CR>", "n", 2000)
            s("search", "N", sh, mid(sh) + "/result<CR>", "N", 2000)
            s("search", "*", sh, mid(sh) + "/result<CR>", "*", 1000)
            s("search", "#", sh, mid(sh) + "/result<CR>", "#", 1000)
            s("search", "/nomatch wrapscan", sh, mid(sh), "/zzqqnomatch<CR>", 3)
            s("search", "/multi-line pat near", sh, mid(sh), "/}\\n\\nfun<CR>", 200)
            s("search", "?multi-line pat backward", sh, mid(sh), "?}\\n\\nfun<CR>", 20)
            s("search", "/multi-line nomatch", sh, mid(sh), "/}\\nzzqq<CR>", 3)
            s("search", "n after edit (multi-line pat)", sh, mid(sh) + "/}\\n\\nfun<CR>", "n", 20, pre = "x")
            s("search", "/\\<word\\> regex", sh, mid(sh), "/\\<ret\\w*n\\><CR>", 1000)
        }
        s("search", "n", "one1M", "/return<CR>", "n", 1000)
        s("search", "n", "one10M", mid("one10M") + "/return<CR>", "n", 500)
        s("search", "N", "one10M", mid("one10M") + "/return<CR>", "N", 200)
        s("search", "*", "one10M", mid("one10M"), "*", 200)
        s("search", "incsearch key by key", "one10M", ":set incsearch<CR>", "/f99999(<CR>0", 3)
        s("search", "/nomatch", "one10M", mid("one10M"), "/zzqqnomatch<CR>", 3)

        // ---- ex --------------------------------------------------------------------------------------------------
        for (sh in listOf("1k", "100k", "1M")) {
            s("ex", ":%s/a/b/g", sh, "", ":%s/a/b/g<CR>", 1)
            s("ex", ":%s/\\<\\w\\+\\>/[&]/g", sh, "", ":%s/\\<\\w\\+\\>/[&]/g<CR>", 1)
            s("ex", ":%s/result/r/ (1 per line)", sh, "", ":%s/result/r/<CR>", 1)
            s("ex", ":%s/nomatch/x/", sh, "", ":%s/zzqq/x/<CR>", 1)
            s("ex", ":g/result/d", sh, "", ":g/result/d<CR>", 1)
            s("ex", ":v/result/d", sh, "", ":v/result/d<CR>", 1)
            s("ex", ":g/return/normal Ax", sh, "", ":g/return/normal Ax<CR>", 1)
            s("ex", ":g/result/s/a/b/", sh, "", ":g/result/s/a/b/<CR>", 1)
            s("ex", ":%normal Ax", sh, "", ":%normal Ax<CR>", 1)
            s("ex", ":sort", sh, "", ":sort<CR>", 1)
            s("ex", ":sort n", sh, "", ":sort n<CR>", 1)
            s("ex", ":%d", sh, "", ":%d<CR>", 1)
            s("ex", ":%>", sh, "", ":%><CR>", 1)
            s("ex", ":%j", sh, "", ":%j<CR>", 1)
            s("ex", ":%y", sh, "", ":%y<CR>", 3)
            s("ex", ":g/^/m0 (reverse)", sh, "", ":g/^/m0<CR>", 1)
            s("ex", ":%t$ (copy all)", sh, "", ":%t$<CR>", 1)
            s("ex", "gqG", sh, "", "gggqG", 1)
            s("ex", "gqG tw=40 long lines", if (sh == "1k") "wide1k" else if (sh == "100k") "wide100k" else "wide100k", ":set tw=40<CR>", "gggqG", 1)
            s("ex", ":N goto", sh, "", ":500<CR>:1<CR>", 300)
        }
        s("ex", ":s/a/b/g on long line", "one1M", "", ":s/a/b/g<CR>", 1)
        s("ex", ":s/a/b/g on long line", "one10M", "", ":s/a/b/g<CR>", 1)
        s("ex", "gqq giant line", "aline1M", "", "gqq", 1)
        s("ex", "gqq giant line", "one1M", "", "gqq", 1)
        s("ex", "gww giant line tw=78", "aline1M", ":set tw=78<CR>", "gww", 1)
        s("ex", "type char at end, tw=78, giant line", "aline1M", ":set tw=78<CR>", "A word<Esc>", 1)

        // ---- macros ----------------------------------------------------------------------------------------------
        for (sh in listOf("100k", "1M")) {
            s("macro", "10000@a (a=xj)", sh, "ggqaxjq", "10000@a", 1)
            s("macro", "10000@a (a=A;<Esc>j)", sh, "ggqaA;<Esc>jq", "10000@a", 1)
            s("macro", "10000@a (a=0f(dwj)", sh, "ggqa0wdwjq", "10000@a", 1)
            s("macro", "recursive @a to end of file (a=xj@a)", sh, "gg:let @a='xj@a'<CR>", "@a", 1)
            s("macro", "10000. (dot repeat of x)", sh, "ggx", "10000.", 1)
            s("macro", "@@ single", sh, "ggqaxjq@a", "@@", 2000)
        }
        s("macro", "recursive @a to end of file (a=xj@a), via q", "100k", "ggqaq" + "qaxj@aq", "gg@a", 1)

        // ---- big put / delete ------------------------------------------------------------------------------------
        s("big", "yank 100k lines (ggyG)", "100k", "", "ggyG", 3)
        s("big", "paste 100k lines (P)", "100k", "ggyG", "P", 1)
        s("big", "paste 100k lines (p) into 1M", "1M", "gg100000yy" + mid("1M"), "p", 1)
        s("big", "paste 100k lines 10x (10p) into 100k", "100k", "gg10000yy", "10p", 1)
        s("big", "delete 100k lines (dG)", "100k", "", "ggdG", 1)
        s("big", "delete 100k lines (100000dd) in 1M", "1M", mid("1M"), "100000dd", 1)
        s("big", "delete 100k lines charwise (d100000j via v)", "1M", mid("1M"), "v100000jd", 1)
        s("big", "paste charwise 1 MB (p)", "100k", "ggv20000jy", "p", 1)
        s("big", "1000p of a word", "100k", mid("100k") + "yw", "1000p", 3)
        s("big", "paste 1 MB into one line", "one10M", "0v1000000ly" + mid("one10M"), "p", 1)

        // ---- text objects ----------------------------------------------------------------------------------------
        for (sh in listOf("block100k")) {
            for (o in listOf("yi{", "ya{", "vi{<Esc>", "yiw", "yip", "yap", "yi(", "yi\"", "yis", "yit", "vi{o<Esc>"))
                s("textobj", o + " inside 100k-line block", sh, mid(sh), o, 20)
            s("textobj", "di{ 100k-line block", sh, mid(sh), "di{", 1)
            s("textobj", ">i{ 100k-line block", sh, mid(sh), ">i{", 1)
            s("textobj", "[{ and ]}", sh, mid(sh), "[{]}", 20)
            s("textobj", "[( nomatch", sh, mid(sh), "[(", 20)
        }
        for (sh in oneShapes) {
            val r = if (sh == "one10M") 10 else 50
            for (o in listOf("yi[", "yi(", "yi{", "yi\"", "yiw", "yaw", "yis", "yi<"))
                s("textobj", "$o on long line", sh, mid(sh) + "f(", o, r)
            s("textobj", "ci( on long line", sh, mid(sh) + "f(", "ci(z<Esc>", r)
        }

        // ---- marks at a far column -------------------------------------------------------------------------------
        for (sh in oneShapes) {
            val r = if (sh == "one10M") 100 else 500
            s("marks", "ma", sh, mid(sh), "ma", r)
            s("marks", "`a", sh, mid(sh) + "ma0", "`a0", r)
            s("marks", "'a", sh, mid(sh) + "ma", "'a", r)
            s("marks", "``", sh, mid(sh) + "ma0`a", "``", r)
            s("marks", "x with 26 marks + full jump/change lists", sh, mid(sh) + ('a'..'z').joinToString("") { "m${it}5l" }, "x", r)
            s("marks", "l with 26 marks", sh, mid(sh) + ('a'..'z').joinToString("") { "m${it}5l" }, "l", r)
            s("marks", "g; g,", sh, mid(sh) + "x5lx5lx5lx", "g;g,", r)
            s("marks", "gi<Esc>", sh, mid(sh) + "ix<Esc>", "gi<Esc>", r)
            s("marks", "`[ `]", sh, mid(sh) + "yw", "`[`]", r)
            s("marks", "gv<Esc>", sh, mid(sh) + "vee<Esc>", "gv<Esc>", r)
            s("marks", "<C-o> <C-i>", sh, mid(sh) + "ma0`a\$`a", "<C-o><C-i>", r)
        }
        for (sh in listOf("100k", "1M")) {
            val marks26 = ('a'..'z').joinToString("") { "m${it}j" }
            val jumps = "G".repeat(1) + (1..100).joinToString("") { "${it * 7}G" }
            s("marks", "dd with 26 marks + 100 jumps", sh, marks26 + jumps + mid(sh), "dd", 1000)
            s("marks", "o<Esc> with 26 marks + 100 jumps", sh, marks26 + jumps + mid(sh), "o<Esc>", 1000)
            s("marks", "<C-o>", sh, jumps, "<C-o>", 90)
            s("marks", "'a", sh, marks26 + mid(sh), "'a``", 1000)
            s("marks", ":marks-free: ma on long file", sh, mid(sh), "maj", 1000)
        }
        s("marks", "x on wide lines, 26 marks", "long100k", mid("long100k") + "$" + ('a'..'z').joinToString("") { "m${it}h" }, "x", 1000)

        // ---- freeze protection: each op must come back within the budget ------------------------------------------
        val b = 2000L
        s("freeze", "999999999@a (a=xj... never fails: a=ix<Esc>)", "1k", "qaix<Esc>q", "999999999@a", 1, budget = b)
        s("freeze", "100000000ix<Esc>", "1k", "", "100000000ix<Esc>", 1, budget = b)
        s("freeze", "100000000ofoo<Esc>", "1k", "", "100000000ofoo<Esc>", 1, budget = b)
        s("freeze", "999999999.", "1k", "ix<Esc>", "999999999.", 1, budget = b)
        s("freeze", "999999999p", "1k", "yy", "999999999p", 1, budget = b)
        s("freeze", "999999999x", "one10M", "", "999999999x", 1, budget = b)
        s("freeze", "999999999J", "1M", "", "999999999J", 1, budget = b)
        s("freeze", "999999999>>", "1M", "", "999999999>>", 1, budget = b)
        s("freeze", "999999999<C-a>", "1k", "", "999999999<C-a>", 1, budget = b)
        s("freeze", "999999999~", "one10M", "", "999999999~", 1, budget = b)
        s("freeze", "999999999u (after 100 edits)", "1k", "x".repeat(100), "999999999u", 1, budget = b)
        s("freeze", "recursive macro that never fails (a=gg@a)", "1k", ":let @a='gg@a'<CR>", "@a", 1, budget = b)
        s("freeze", "mutually recursive macros (a=@b b=@a)", "1k", ":let @a='ix<Esc>@b'<CR>:let @b='iy<Esc>@a'<CR>", "@a", 1, budget = b)
        s("freeze", "catastrophic regex /\\(x\\+x\\+\\)\\+y", "xs40", "", "/\\(x\\+x\\+\\)\\+y<CR>", 1, budget = b)
        s("freeze", "catastrophic regex incsearch typing", "xs40", ":set incsearch<CR>", "/\\(x\\+x\\+\\)\\+y<CR>", 1, budget = b)
        s("freeze", "catastrophic regex :s", "xs40", "", ":%s/\\(x\\+x\\+\\)\\+y/Q/<CR>", 1, budget = b)
        s("freeze", "catastrophic regex :g", "xs40", "", ":g/\\(x\\+x\\+\\)\\+y/d<CR>", 1, budget = b)
        s("freeze", "catastrophic regex on 1 MB line /\\(\\w\\+\\s*\\)\\+Q", "aline1M", "", "/\\(\\w\\+\\s*\\)\\+Q<CR>", 1, budget = b)
        s("freeze", "quadratic regex /.*.*.*=.*Q on 10 MB line", "one10M", "", "/.*.*.*=.*Q<CR>", 1, budget = b)
        s("freeze", "/nomatch wrapscan", "1M", mid("1M"), "/zzqqnomatch<CR>", 1, budget = b)
        s("freeze", "/multi-line nomatch \\_.*zzqq", "1M", "", "/a\\_.*zzqq<CR>", 1, budget = b)
        s("freeze", "?multi-line backward \\_.", "1M", "G", "?a\\_.\\{-}b<CR>", 1, budget = b)
        s("freeze", ":g/^/normal 99999999ix", "1M", "", ":g/^/normal 99999999ix<CR>", 1, budget = b)
        s("freeze", ":g/^/s/\\w/&&/g", "1M", "", ":g/^/s/\\w/&&/g<CR>", 1, budget = b)
        s("freeze", ":%s/\\w/&&/g", "1M", "", ":%s/\\w/&&/g<CR>", 1, budget = b)
        s("freeze", ":%s/$/ + 2 KB/ (grows without bound)", "1M", "", ":%s/$/" + "y".repeat(2000) + "/<CR>", 1, budget = b)
        s("freeze", ":g/^/m0", "1M", "", ":g/^/m0<CR>", 1, budget = b)
        s("freeze", ":g/^/t.", "1M", "", ":g/^/t.<CR>", 1, budget = b)
        s("freeze", ":%normal 99999A;", "1M", "", ":%normal 99999A;<CR>", 1, budget = b)
        s("freeze", ":sort", "1M", "", ":sort<CR>", 1, budget = b)
        s("freeze", ":sort /regex/ r", "1M", "", ":sort /\\d\\+/ r<CR>", 1, budget = b)
        s("freeze", "gqq giant line", "one10M", "", "gqq", 1, budget = b)
        s("freeze", "gqG", "1M", "", "gggqG", 1, budget = b)
        s("freeze", "ggVG=", "1M", "", "ggVG=", 1, budget = b)
        s("freeze", "ggVGJ", "1M", "", "ggVGJ", 1, budget = b)
        s("freeze", "ggVG>", "1M", "", "ggVG>", 1, budget = b)
        s("freeze", "ggVGg?", "1M", "", "ggVGg?", 1, budget = b)
        s("freeze", "<C-v>G\$A;<Esc>", "1M", "", "gg<C-v>G\$A;<Esc>", 1, budget = b)
        s("freeze", "<C-v>GI//<Esc>", "1M", "", "gg<C-v>GI//<Esc>", 1, budget = b)
        s("freeze", "999999999@: (:s)", "1k", ":s/a/b/<CR>", "999999999@:", 1, budget = b)
        s("freeze", ":normal 999999999@a", "1k", "qaix<Esc>q", ":normal 999999999@a<CR>", 1, budget = b)
        s("freeze", "999999999gJ", "1M", "", "999999999gJ", 1, budget = b)
        s("freeze", "999999999w", "1M", "", "999999999w", 1, budget = b)
        s("freeze", "999999999n", "1M", "/result<CR>", "999999999n", 1, budget = b)
        s("freeze", "999999999fa", "one10M", "", "999999999fa", 1, budget = b)
        s("freeze", "999999999%", "1k", "", "999999999%", 1, budget = b)
        s("freeze", "999999999i<CR><Esc>", "1k", "", "999999999i<CR><Esc>", 1, budget = b)
        s("freeze", "999999999rx", "one10M", "", "999999999rx", 1, budget = b)
        s("freeze", "999999999|", "one10M", "", "999999999|", 1, budget = b)
        s("freeze", "v999999999wd", "1M", "", "v999999999wd", 1, budget = b)
        s("freeze", "%% unmatched ( on 10 MB line", "one10M", "", "A(<Esc>%", 1, budget = b)
        out
    }
}
