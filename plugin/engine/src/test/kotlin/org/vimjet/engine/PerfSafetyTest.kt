package org.vimjet.engine

import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Freeze protection (time budget, interrupt) and the data structures behind the performance work. */
class PerfSafetyTest {
    private fun codeLines(n: Int): List<String> = List(n) { i ->
        when (i % 4) { 0 -> "fun f$i(a: Int) {"; 1 -> "    val result = a * $i // note"; 2 -> "    return result"; else -> "}" }
    }

    private fun engine(lines: List<String>, budgetMs: Long, host: Host = NullHost): Pair<Engine, InMemoryBuffer> {
        val buf = InMemoryBuffer(lines)
        val e = Engine(buf, SimpleViewport(30, 100), host)
        e.timeBudgetMs = budgetMs
        return Pair(e, buf)
    }

    /** Runs [op] with a small budget and checks that it came back in time and left everything usable. */
    private fun cutOff(lines: List<String>, setup: String, op: String, oneUndoStep: Boolean) {
        val (e, buf) = engine(lines, 0)
        e.feedKeys(setup)
        val before = buf.toList()
        e.timeBudgetMs = 150
        val t0 = System.nanoTime()
        e.feedKeys(op)
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue(ms < 3000, "'$op' took $ms ms with a 150 ms budget")
        assertTrue(e.lastError.startsWith("Interrupted") || e.lastError.startsWith("E363") || e.lastError.startsWith("E342"),
            "'$op' should have been cut off, error is '${e.lastError}' after $ms ms")
        e.timeBudgetMs = 0
        // whatever the command was in the middle of: the engine is back in Normal mode with nothing pending
        assertEquals(Mode.NORMAL, e.mode, "mode after '$op'")
        assertFalse(e.hasPendingKeys, "pending keys after '$op'")
        assertTrue(e.line in 0 until buf.lineCount && e.col in 0..buf.lineLength(e.line), "cursor after '$op'")
        if (oneUndoStep) {
            // what the command did before it was stopped is one undo step
            if (buf.toList() != before) e.feedKeys("u")
            assertEquals(before, buf.toList(), "text after undoing the interrupted '$op'")
        }
        // and the engine still works
        e.feedKeys("ggOhello<Esc>")
        assertEquals("hello", buf.line(0))
        e.feedKeys("u")
        assertTrue(buf.line(0) != "hello")
    }

    @Test fun runawayCommandsAreCutOff() {
        val small = codeLines(200)
        val big = codeLines(200_000)
        cutOff(small, "qaix<Esc>q", "999999999@a", false)
        cutOff(small, "", "100000000ix<Esc>", true)
        cutOff(small, "", "100000000ofoo<Esc>", true)
        cutOff(small, "ix<Esc>", "999999999.", false)
        cutOff(small, "qaix<Esc>q", ":normal 999999999@a<CR>", false)
        cutOff(big, "", ":g/^/normal 99999999ix<CR>", true)
        cutOff(big, "", ":%s/$/" + "y".repeat(3000) + "/<CR>", true)
        cutOff(big, "", ":%normal 99999A;<CR>", true)
        cutOff(big, "", ":g/^/m0<CR>", true)
        cutOff(big, "/result<CR>", "999999999n", true)
        cutOff(small, "yy", "999999999p", true)
    }

    @Test fun regexIsCutOff() {
        // cubic backtracking over a long line: without the guard this runs for minutes
        val line = "a = b; ".repeat(20_000)
        cutOff(listOf(line, "x"), "", "/.*.*.*=.*Q<CR>", true)
        cutOff(listOf(line, "x"), "", ":s/.*.*.*=.*Q/z/<CR>", true)
        cutOff(listOf(line, "x"), "", ":g/.*.*.*=.*Q/d<CR>", true)
        // a deep recursion of java.util.regex ends as an error, not as a StackOverflowError
        val (e, _) = engine(listOf("ab ".repeat(200_000)), 0)
        e.feedKeys("/\\(a\\|b\\| \\)*Q<CR>")
        assertTrue(e.lastError.startsWith("E363") || e.lastError.startsWith("E486"), e.lastError)
    }

    @Test fun incsearchPreviewHasItsOwnLimit() {
        val line = "a = b; ".repeat(20_000)
        val (e, _) = engine(listOf(line, "x"), 60_000)
        e.feedKeys(":set incsearch<CR>")
        val t0 = System.nanoTime()
        e.feedKeys("/.*.*.*=.*Q")
        val ms = (System.nanoTime() - t0) / 1_000_000
        // eleven keys, each with a preview search that is given up after half a second at most
        assertTrue(ms < 8000, "typing took $ms ms")
        assertEquals(Mode.CMDLINE, e.mode)
        assertEquals(".*.*.*=.*Q", e.commandLineText)
        e.feedKeys("<Esc>")
        assertEquals(Mode.NORMAL, e.mode)
    }

    @Test fun hostCanInterrupt() {
        var polls = 0
        val host = object : Host { override fun interruptRequested(): Boolean = ++polls > 3 }
        val (e, buf) = engine(codeLines(100), 0, host)
        e.feedKeys("qaix<Esc>q")
        val t0 = System.nanoTime()
        e.feedKeys("999999999@a")
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue(ms < 2000, "interrupt took $ms ms")
        assertEquals("Interrupted", e.lastError)
        assertTrue(e.interrupted)
        // the next key starts afresh
        polls = Int.MIN_VALUE
        e.feedKeys("<Esc>ggOok<Esc>")
        assertFalse(e.interrupted)
        assertEquals("ok", buf.line(0))
    }

    @Test fun keysTypedAheadDoNotInterruptAQuickCommand() {
        // Esc Esc: the second one waits in the event queue while the first one repeats the insert
        val host = object : Host { override fun interruptRequested(): Boolean = true }
        val (e, buf) = engine(listOf("x"), 2000, host)
        e.feedKeys("5ifoo<Esc>")
        assertEquals("foofoofoofoofoox", buf.line(0))
        assertFalse(e.interrupted)
        assertEquals("", e.lastError)
    }

    @Test fun lineMarkSetFollowsEdits() {
        val rnd = Random(7)
        repeat(300) {
            val n = 1 + rnd.nextInt(60)
            var lines = 0
            val start = IntArray(n) { lines += rnd.nextInt(3); lines++ }
            var model: List<Int> = start.toList()
            val set = LineMarkSet(start.copyOf())
            var total = lines + 3
            repeat(40) {
                if (rnd.nextBoolean() || total < 3) {
                    val at = rnd.nextInt(total + 1); val d = 1 + rnd.nextInt(4)
                    set.shift(at, d); model = model.map { if (it >= at) it + d else it }; total += d
                } else {
                    val a = rnd.nextInt(total); val b = minOf(total - 1, a + rnd.nextInt(4)); val cnt = b - a + 1
                    set.kill(a, b); set.shift(b + 1, -cnt)
                    model = model.map { if (it < 0) it else if (it > b) it - cnt else if (it >= a) -1 else it }; total -= cnt
                }
                assertEquals(model, List(n) { set.lineAt(it) })
            }
        }
    }

    @Test fun gapBufferBehavesLikeAList() {
        val rnd = Random(11)
        repeat(200) {
            val model = ArrayList<String>(List(1 + rnd.nextInt(20)) { "line$it" })
            val buf = InMemoryBuffer(model)
            repeat(60) { step ->
                val sl = rnd.nextInt(model.size); val el = minOf(model.size - 1, sl + rnd.nextInt(4))
                val sc = rnd.nextInt(model[sl].length + 1)
                val ec = if (el == sl) sc + rnd.nextInt(model[sl].length - sc + 1) else rnd.nextInt(model[el].length + 1)
                val text = when (rnd.nextInt(4)) { 0 -> ""; 1 -> "x$step"; 2 -> "a\nb$step"; else -> "\n\nq\n" }
                buf.replace(sl, sc, el, ec, text)
                val joined = model[sl].substring(0, sc) + text + model[el].substring(ec)
                repeat(el - sl + 1) { model.removeAt(sl) }
                model.addAll(sl, joined.split('\n'))
                assertEquals(model, buf.toList())
                assertEquals(model.size, buf.lineCount)
            }
        }
    }

    @Test fun longLineIndexGivesTheSameColumns() {
        val rnd = Random(3)
        val alphabet = listOf("a", "b", " ", "\t", "é", "漢", "😀", "́", "\u0001", "x", "y", "(", "\"")
        val saveLine = TextUtil.LONG_LINE; val saveStep = TextUtil.LONG_STEP
        try {
            repeat(400) { round ->
                val sb = StringBuilder()
                val simple = round % 5 == 0
                repeat(1 + rnd.nextInt(120)) { sb.append(if (simple) "ab c"[rnd.nextInt(4)].toString() else alphabet[rnd.nextInt(alphabet.size)]) }
                val s = sb.toString()
                for (ts in intArrayOf(8, 4, 3)) {
                    TextUtil.LONG_LINE = Int.MAX_VALUE
                    val plain = ArrayList<Int>()
                    fun all(out: ArrayList<Int>, t: String) {
                        for (c in 0..t.length + 2) { out.add(TextUtil.vcol(t, c, ts)); out.add(TextUtil.byteCol(t, c)) }
                        for (v in 0..t.length * 2 + 9) { out.add(TextUtil.colAtVcol(t, v, ts)); out.add(TextUtil.colOfByte(t, v)) }
                        out.add(TextUtil.displayWidth(t, ts))
                    }
                    all(plain, s)
                    TextUtil.LONG_LINE = 6; TextUtil.LONG_STEP = 1 + rnd.nextInt(5)
                    val indexed = ArrayList<Int>()
                    all(indexed, String(s.toCharArray())) // a new String object: its own index
                    assertEquals(plain, indexed, "line '$s' ts=$ts step=${TextUtil.LONG_STEP}")
                }
            }
        } finally { TextUtil.LONG_LINE = saveLine; TextUtil.LONG_STEP = saveStep }
    }

    @Test fun longLineEditsKeepColumnsRight() {
        // edits of a long ASCII line pass the "simple" property on without a scan; a non-ASCII insert must end that
        val (e, buf) = engine(listOf("abc def ".repeat(2000)), 0)
        e.feedKeys("8000|ix<Esc>")
        assertEquals(TextUtil.vcol(buf.line(0), 9000, 8), 9000)
        e.feedKeys("iж\t<Esc>")
        val t = buf.line(0)
        TextUtil.LONG_LINE.let { saved ->
            val withIndex = TextUtil.vcol(t, 9000, 8)
            try { TextUtil.LONG_LINE = Int.MAX_VALUE; assertEquals(TextUtil.vcol(String(t.toCharArray()), 9000, 8), withIndex) } finally { TextUtil.LONG_LINE = saved }
        }
        e.feedKeys("u")
        assertEquals(TextUtil.vcol(buf.line(0), 9000, 8), 9000)
    }
}
