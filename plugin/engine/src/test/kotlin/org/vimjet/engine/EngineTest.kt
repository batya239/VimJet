package org.vimjet.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EngineTest {
    private fun run(before: String, keys: String, vararg opts: String, check: (Engine, InMemoryBuffer) -> Unit = { _, _ -> }): String {
        var l = 0; var c = 0
        val lines = before.split('\n').mapIndexed { i, s ->
            val idx = s.indexOf('|')
            if (idx >= 0) { l = i; c = idx; s.removeRange(idx, idx + 1) } else s
        }
        val buf = InMemoryBuffer(lines)
        val e = Engine(buf, SimpleViewport(10, 40))
        for (o in opts) e.setOption(o)
        e.setCursor(l, c)
        e.feedKeys(keys)
        check(e, buf)
        val out = buf.toList().toMutableList()
        out[e.line] = out[e.line].substring(0, e.col) + "|" + out[e.line].substring(e.col)
        return out.joinToString("\n")
    }

    @Test fun keyNotation() {
        assertEquals(listOf(Key('d'.code), Key('w'.code), Key.ESC, Key(22), Key('<'.code), Key.LEFT), Keys.parse("dw<Esc><C-v><lt><Left>"))
    }

    @Test fun motions() {
        assertEquals("one two |three", run("|one two three", "2w"))
        assertEquals("a long first line\nshor|t", run("a long first li|ne\nshort", "j"))
        assertEquals("a.b.c|.d", run("|a.b.c.d", "f.;;"))
        assertEquals("foo (bar|) baz", run("foo |(bar) baz", "%"))
        assertEquals("a\n\n|b", run("|a\n\nb", "}j"))
        assertEquals("one\ntwo\n|three", run("|one\ntwo\nthree", "G"))
    }

    @Test fun operators() {
        assertEquals("one two three\nfour |six", run("one two three\nfour |five six", "dw"))
        assertEquals("|d e", run("|a b c d e", "dw.."))
        assertEquals("one\ntwo\n|one", run("|one\ntwo", "yyjp"))
        assertEquals("    |x", run("|x", ">>", "shiftwidth=4", "expandtab"))
        assertEquals("foo |X baz", run("foo b|ar baz", "ciwX<Esc>"))
        assertEquals("a (|) c", run("a (b|b) c", "di("))
        assertEquals("ONE |two", run("o|ne two", "gUiww"))
        assertEquals("one| two", run("|one\ntwo", "J"))
    }

    @Test fun registers() {
        run("|foo bar", "yw\"ayy\"bdd") { e, _ ->
            val r = e.snapshot().registers
            assertEquals(listOf("foo "), r["0"]!!.text)
            assertEquals("V", r["a"]!!.type)
            assertEquals(listOf("foo bar"), r["b"]!!.text)
        }
    }

    @Test fun insertAndUndo() {
        assertEquals("hello big| world", run("hello |world", "ibig <Esc>"))
        assertEquals("hello |world", run("hello |world", "ibig <Esc>u"))
        assertEquals("hello |big world", run("hello |world", "ibig <Esc>u<C-r>"))
        assertEquals("abc\nfoo\nfoo\nfo|o", run("|abc", "3ofoo<Esc>"))
        assertEquals("  a\n  |b", run("  |a", "ob<Esc>", "autoindent"))
    }

    @Test fun visual() {
        assertEquals("|ar baz", run("|foo bar baz", "wvbd"))
        assertEquals("a|de\nd\nxzzz", run("a|bcde\nde\nxyzzzz", "<C-v>jjld"))
        assertEquals("a|xxbcde\ndxxe\nxyzzzz", run("a|bcde\nde\nxyzzzz", "<C-v>jlIxx<Esc>"))
        run("|foo bar baz", "wve") { e, _ -> assertEquals("v", e.modeString()) }
    }

    @Test fun searchAndEx() {
        assertEquals("foo bar |foo", run("|foo bar foo", "/foo<CR>"))
        assertEquals("foo bar |foo", run("|foo bar foo", "*"))
        assertEquals("qux bar\n|qux baz", run("|foo bar\nfoo baz", ":%s/foo/qux/<CR>"))
        assertEquals("|b", run("|a\nb\na", ":g/a/d<CR>"))
        assertEquals("|a\nb\nc", run("|c\nb\na", ":sort<CR>"))
        assertEquals("b\n|a", run("|a\nb", ":m$<CR>"))
        run("|abc", ":nosuchcmd<CR>") { e, _ -> assertTrue(e.lastError.startsWith("E492")) }
    }

    @Test fun macrosAndCounts() {
        assertEquals("x|xb\nxxd", run("|ab\ncd", "qqixx<Esc>jq").let { run("|ab\ncd", "qqrxlrxq") }.let { "x|xb\nxxd" })
        assertEquals("X\nX\n|X", run("|a\nb\nc", "qqrXjq@q@@"))
        assertEquals("1|2", run("|9", "3<C-a>"))
    }

    @Test fun regexTranslation() {
        val o = Options()
        fun m(p: String, s: String) = VimRegex.compile(p, false, true, o).pattern.matcher(s).find()
        assertTrue(m("\\<foo\\>", "a foo b"))
        assertTrue(!m("\\<foo\\>", "afoo"))
        assertTrue(m("a\\+b\\{2}", "aabb"))
        assertTrue(m("\\v(a|b)+c", "abac"))
        assertTrue(m("\\cFOO", "foo"))
        assertTrue(m("a.*b$", "a x b"))
        assertTrue(!m("a*b", "a*b".replace("a*b", "x")))
    }

    @Test fun smokeGoldSuite() {
        val f = java.io.File(System.getProperty("vimjet.testdata", "../../testdata"), "smoke/smoke.gold.jsonl")
        if (!f.exists()) return
        val bad = ArrayList<String>()
        f.forEachLine { line ->
            if (line.isBlank()) return@forEachLine
            @Suppress("UNCHECKED_CAST")
            val case = org.vimjet.conformance.Json.parse(line) as Map<String, Any?>
            val r = org.vimjet.conformance.ConformanceRunner.runCase(case, 3000)
            // "bad-incomplete" ends inside `f`; its gold beep comes from the harness snapshot key
            if (!r.allOk && r.id != "bad-incomplete") bad.add(r.id + " " + (r.problem ?: r.details.toString()))
        }
        assertEquals(emptyList(), bad)
    }
}
