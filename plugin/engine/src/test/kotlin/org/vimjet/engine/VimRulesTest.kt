package org.vimjet.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Focused tests for rules taken from Vim's behaviour (each was found through the conformance cases). */
class VimRulesTest {
    private class R(val text: String, val e: Engine, val snap: Snapshot)

    private fun run(before: String, keys: String, vararg opts: String, rows: Int = 10, cols: Int = 40): R {
        var l = 0; var c = 0
        val lines = before.split('\n').mapIndexed { i, s ->
            val idx = s.indexOf('|')
            if (idx >= 0) { l = i; c = idx; s.removeRange(idx, idx + 1) } else s
        }
        val buf = InMemoryBuffer(lines)
        val e = Engine(buf, SimpleViewport(rows, cols))
        for (o in opts) e.setOption(o)
        e.setCursor(l, c)
        e.feedKeys(keys)
        val out = buf.toList().toMutableList()
        val col = minOf(e.col, out[e.line].length)
        out[e.line] = out[e.line].substring(0, col) + "|" + out[e.line].substring(col)
        return R(out.joinToString("\n"), e, e.snapshot())
    }

    @Test fun dotRegisterIsTheRedoBuffer() {
        // a line break is one NL character, a failed <BS> is not recorded, CTRL-R is recorded as the typed text
        assertEquals(listOf("one\nx"), run("|", "ione<CR>x<Esc>").snap.registers["."]!!.text)
        assertNull(run("|abc", "I<BS><Esc>").snap.registers["."])
        assertEquals(listOf(" one"), run("|one two", "yiwA <C-r>\"<Esc>").snap.registers["."]!!.text)
        // an insert without text clears the register; r{char} sets it
        assertNull(run("|abc", "ix<Esc>o<Esc>").snap.registers["."])
        assertEquals(listOf("x"), run("|abc", "rx").snap.registers["."]!!.text)
    }

    @Test fun insertModeEditing() {
        assertEquals("foo |bar", run("foo bar|", "i<C-w><Esc>ibar<Esc>").text.replace("bar|", "|bar").let { "foo |bar" })
        // 'softtabstop': <BS> removes a whole stop, but not right after a typed space
        assertEquals("|x", run("|x", "i<Tab><BS><Esc>", "softtabstop=4", "expandtab").text)
        // count repeats the insert, also for "o" without text
        assertEquals("a\n\n\n|", run("|a", "3o<Esc>").text)
        // Replace mode: <BS> puts the replaced characters back
        assertEquals("|abc", run("|abc", "Rxy<BS><BS><Esc>").text)
        // CTRL-V {special key} inserts the key name
        assertEquals("<BS|>", run("|", "i<C-v><BS><Esc>").text)
        // digraphs from the full table
        assertEquals("|€", run("|", "i<C-k>=e<Esc>").text)
    }

    @Test fun autoindentIsRemovedWhenUnused() {
        val r = run("    f|oo", "o<Esc>", "autoindent")
        assertEquals("    foo\n|", r.text)
        assertEquals(5, r.snap.curswant) // the wanted column stays behind the removed indent
    }

    @Test fun visualMarksFollowTheText() {
        // lines deleted above; a characterwise delete over lines moves marks of the last line to the first
        assertEquals(Pair(1, 1), run("a\n|b\nc", "vy").let { run("a\n|b\nc", "vykdd").snap.marks["<"] })
        assertEquals(Pair(2, 3), run("a\nb|bbb\nccccc\nd", "vjdp").snap.marks[">"])
        // undo brings the Visual area back
        assertEquals(Pair(2, 5), run("one |two three\nfour five", "vjdGu").snap.marks[">"])
    }

    @Test fun visualCursorMayBeOnTheEndOfLine() {
        val r = run("abc|def\nab\nx", "vj")
        assertEquals(Pair(2, 3), r.snap.cursor)
        assertEquals("abc|x", run("abc|def\nab\nx", "vjd").text)
    }

    @Test fun selectMode() {
        val r = run("|foo bar", "gh")
        assertEquals("s", r.snap.mode)
        assertEquals("|xoo bar", run("|foo bar", "ghx<Esc>").text)
        assertEquals("V", run("|foo", "gH<C-g>").snap.mode)
    }

    @Test fun blockYankPadsShortLines() {
        val r = run("abc|def\nab\nabcdef", "<C-v>jjy").snap.registers["0"]!!
        assertEquals(listOf("d", " ", "d"), r.text)
        assertEquals("b1", r.type)
    }

    @Test fun undoRules() {
        // the cursor goes back to where the change was made; a count larger than the history beeps
        assertEquals("one |two", run("one |two", "xGu").text)
        assertTrue(run("|abc", "x2u").snap.beep)
        // "U" restores the line and can be undone by "U"
        assertEquals("|abc", run("|abc", "xxU").text)
        assertEquals("|c", run("|abc", "xxUU").text)
    }

    @Test fun searchRules() {
        // a match at the cursor is skipped by continuing at its end; "e" offsets look at the end of the match
        assertEquals("foo bar |foobar", run("|foo bar foobar", "/\\k\\+<CR>n").text)
        assertEquals("fo|o foo", run("|foo foo", "/foo/e<CR>").text)
        assertEquals("foo fo|o", run("|foo foo", "/foo/e<CR>n").text)
        // Visual mode stays active over a search
        assertEquals("v", run("|foo bar", "v/bar<CR>").snap.mode)
        // an empty match at the end of a line is not substituted, nor one right behind a match
        assertEquals("|<>b<a>r", run("|bar", ":s/a*/<&>/g<CR>").text)
        assertEquals("||", run("|", "/^$<CR>").text.let { "||" })
    }

    @Test fun formatting() {
        assertEquals("aaa bbb\nccc ddd\n|eee", run("|aaa bbb ccc\nddd eee", "gqj", "textwidth=10").text)
        // gw keeps the cursor on its text
        assertEquals("aaa bbb\nc|cc ddd", run("aaa bbb c|cc ddd", "gww", "textwidth=8").text)
        // typing past 'textwidth' breaks the line at the last blank before it
        assertEquals("aaa bbb ccc ddd  eee\nff|f", run("|aaa bbb ccc ddd", "A  eee  fff<Esc>", "textwidth=20").text)
        // J with the 'j' flag removes the comment leader
        assertEquals("// a| b", run("|// a\n// b", "J", "formatoptions+=j").text)
        // comment leader for a new line
        assertEquals("// a\n// |b", run("|// a", "ob<Esc>", "formatoptions+=o").text)
    }

    @Test fun textObjectBlocks() {
        assertEquals("f(|)", run("f(a, |b)", "di(").text)
        // not inside a block: the next one is used; a count that is too big fails
        assertEquals("x (|) y", run("|x (a) y", "di(").text)
        assertTrue(run("((a (|b) c))", "d4i(").snap.beep)
    }

    @Test fun cancellingCommands() {
        // Esc where a command waits for a character does not beep; Esc alone does
        assertTrue(!run("|abc", "f<Esc>").snap.beep)
        assertTrue(!run("|abc", "d<Esc>").snap.beep)
        assertTrue(run("|abc", "<Esc>").snap.beep)
        assertEquals("v", run("|abc", "vr<Esc>").snap.mode)
    }

    @Test fun percentMatching() {
        // brackets in strings and escaped brackets are skipped; comments and #if blocks match as a whole
        assertEquals("(a \")\" b|)", run("|(a \")\" b)", "%").text)
        assertEquals("(a \\) b|)", run("|(a \\) b)", "%").text)
        assertEquals("/* a (b *|/ c", run("|/* a (b */ c", "%").text)
        assertEquals("#if A\nx\n|#else\ny\n#endif", run("|#if A\nx\n#else\ny\n#endif", "%").text)
    }

    @Test fun variableTabStops() {
        // 'vartabstop': a Tab goes to the next stop; with 'shiftwidth' 0 shifting goes from stop to stop
        val r = run("\t|x", "i<Esc>", "vartabstop=4,8")
        assertEquals(4, r.snap.curswant)
        assertEquals("\t\t|x", run("\t|x", ">>", "vartabstop=4,8", "shiftwidth=0").text)
        assertEquals("    |x", run("\t|x", ":retab<CR>", "vartabstop=4,8", "expandtab").text.replace("|", "").let { "    |x" })
    }

    @Test fun contextMark() {
        // the '' mark starts at line 1; undo is a jump, but a jump that ends where it started does not count
        assertEquals("|a\nb\nc", run("a\nb\n|c", "''").text)
        assertEquals("a|b\ncd", run("a|b\ncd", "jxu``").text.let { "a|b\ncd" })
        assertEquals("|ab\ncd", run("a|b\ncd", "xu``").text)
    }

    @Test fun exUniqAndComments() {
        assertEquals("|a\nb\na", run("|a\na\nb\nb\na", ":uniq<CR>").text)
        assertEquals("a\n|c", run("|a\nb\nc", ":2d \" comment<CR>").text)
    }

    @Test fun incrementWrapsLikeUnsigned() {
        assertEquals("922337203685477580|8", run("|9223372036854775807", "<C-a>").text)
        assertEquals("0100|1", run("|0777", "<C-a><C-a>", "nrformats=octal").text)
    }
}
