package org.vimjet.ide

import com.intellij.openapi.command.undo.UndoManager
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.EditorKind
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.testFramework.LeakHunter
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import org.vimjet.engine.Engine
import org.vimjet.engine.Key
import org.vimjet.engine.Keys
import org.vimjet.engine.Mode
import java.awt.Toolkit
import java.awt.event.KeyEvent

/**
 * Performance, freeze protection and lifetime of the adapter in a real (light fixture) editor.
 * The time bounds are generous: they catch a quadratic or per-key O(file) regression, not a slow machine.
 * Measured times are printed (and collected in build/ide-perf.txt) for the record.
 */
class VimJetPerfTest : BasePlatformTestCase() {
    private val report = StringBuilder()

    private fun session(): VimSession = VimJetService.getInstance().session(myFixture.editor)!!

    private fun typeVim(keys: String) {
        for (k in Keys.parse(keys)) {
            if (k.isChar && k.code >= 32 && k.code != 127) myFixture.type(k.ch) else session().handleKey(k)
        }
    }

    /** Keys straight to the session, as the typed-key handler and the shortcut action deliver them. */
    private fun keys(keys: String) { for (k in Keys.parse(keys)) session().handleKey(k) }

    private fun timed(what: String, count: Int, boundMs: Long, block: () -> Unit): Long {
        val t0 = System.nanoTime()
        block()
        val ms = (System.nanoTime() - t0) / 1_000_000
        val line = String.format("%-58s %7d ms  (%d keys/ops, %.1f us each; bound %d ms)", what, ms, count, ms * 1000.0 / count, boundMs)
        println("VIMJET-PERF $line")
        report.append(line).append('\n')
        assertTrue("$what took $ms ms, more than the bound of $boundMs ms", ms <= boundMs)
        return ms
    }

    override fun tearDown() {
        try {
            if (report.isNotEmpty()) {
                val f = java.io.File(System.getProperty("vimjet.perfReport") ?: "build/ide-perf.txt")
                f.parentFile?.mkdirs()
                f.appendText("---- ${name}\n$report")
            }
        } finally { super.tearDown() }
    }

    private fun bigText(lines: Int): String {
        val sb = StringBuilder(lines * 12)
        for (i in 0 until lines) sb.append("a").append(i).append(" b c\n")
        return sb.toString()
    }

    private fun configureBig(lines: Int) {
        VimJetService.getInstance().enabled = true
        myFixture.configureByText("big.txt", bigText(lines))
        myFixture.editor.caretModel.moveToOffset(0)
        // measure the adapter, not the time limit: the limit has a test of its own
        session().engine.timeBudgetMs = 0
    }

    fun testBurstOfKeysOnLargeDocument() {
        configureBig(200_000)
        val doc = myFixture.editor.document
        assertEquals(200_001, doc.lineCount)
        keys("gg")
        timed("warm-up: 500 x j,k,w,b", 2000, 20_000) { repeat(500) { keys("jwkb") } }
        timed("motions: 2000 x j", 2000, 2_000) { repeat(2000) { keys("j") } }
        timed("motions: 2000 x w", 2000, 2_000) { repeat(2000) { keys("w") } }
        timed("motions: 500 x (G gg)", 1000, 3_000) { repeat(500) { keys("Ggg") } }
        timed("motions: 200 x <C-d>", 200, 2_000) { repeat(200) { keys("<C-d>") } }
        keys(":100000<CR>")
        assertEquals(99_999, myFixture.editor.caretModel.logicalPosition.line)
        timed("edit: 300 x x (middle of the file)", 300, 6_000) { repeat(300) { keys("x") } }
        timed("edit: 300 x u", 300, 6_000) { repeat(300) { keys("u") } }
        timed("edit: 100 x (dd, P)", 200, 6_000) { repeat(100) { keys("ddP") } }
        timed("insert: i + 300 characters + <Esc>", 302, 6_000) { keys("i" + "x".repeat(300) + "<Esc>") }
        keys("u")
        timed("visual: V + 2000 x j, then <Esc>", 2002, 6_000) { keys("V"); repeat(2000) { keys("j") }; keys("<Esc>") }
        timed("visual block: <C-v> G (200k lines tall), l, <Esc>", 4, 3_000) { keys("gg<C-v>Gl<Esc>") }
        assertTrue("a tall block must not create a caret per line", myFixture.editor.caretModel.caretCount <= 1)
        keys("gg")
        timed("search: /a199999<CR> (last line)", 1, 3_000) { keys("/a199999<CR>") }
        assertEquals(199_999, myFixture.editor.caretModel.logicalPosition.line)
        timed("search: 200 x n (wraps around)", 200, 6_000) { keys("/b c<CR>"); repeat(200) { keys("n") } }
        timed("incsearch: /a123456 typed key by key", 8, 4_000) { keys(":set incsearch<CR>/a123456<CR>:set noincsearch<CR>") }
    }

    fun testWholeFileCommandsOnLargeDocument() {
        configureBig(200_000)
        val doc = myFixture.editor.document
        val original = doc.text
        val stampBefore = doc.modificationStamp
        timed(":%s/b/XY/ (200k substitutions)", 1, 5_000) { keys(":%s/b/XY/<CR>") }
        assertEquals("a0 XY c", doc.getText(com.intellij.openapi.util.TextRange(0, 7)))
        assertEquals("a199999 XY c", doc.text.substring(doc.getLineStartOffset(199_999), doc.getLineEndOffset(199_999)))
        assertTrue(doc.modificationStamp != stampBefore)
        assertFalse("bulk update mode must be over", doc.isInBulkUpdate)
        // the whole command is one undo step of the engine ...
        timed("u of :%s (200k changes)", 1, 5_000) { keys("u") }
        assertEquals(original, doc.text)
        timed("<C-r> of :%s", 1, 5_000) { keys("<C-r>") }
        // ... and one undoable command of the IDE
        val fileEditor = FileEditorManager.getInstance(project).selectedEditor as TextEditor
        val undo = UndoManager.getInstance(project)
        assertTrue(undo.isUndoAvailable(fileEditor))
        timed("IDE undo of the redone :%s", 1, 5_000) { undo.undo(fileEditor) }
        assertEquals(original, doc.text)
        keys("gg")
        timed(":g/9 b/d (20k of 200k lines deleted)", 1, 5_000) { keys(":g/9 b/d<CR>") }
        assertEquals(180_001, doc.lineCount)
        timed("u of :g", 1, 5_000) { keys("u") }
        assertEquals(original, doc.text)
        timed("ggVG> (shift 200k lines)", 1, 5_000) { keys("ggVG>") }
        assertTrue(doc.text.startsWith("\ta0 b c\n\ta1") || doc.text.startsWith("        a0 b c\n"))
        timed("u of >", 1, 5_000) { keys("u") }
        assertEquals(original, doc.text)
        timed("10000@a (a = A;<Esc>j)", 1, 5_000) { keys("ggqaA;<Esc>jq10000@a") }
        assertEquals("a10000 b c;", doc.text.substring(doc.getLineStartOffset(10_000), doc.getLineEndOffset(10_000)))
        timed("ggdG (delete everything), u", 2, 10_000) { keys("ggdGu") }
        assertEquals(200_001, doc.lineCount)
        assertEquals(Mode.NORMAL, session().engine.mode)
    }

    fun testLongLineDocument() {
        VimJetService.getInstance().enabled = true
        val line = "function f(a,b){return [a+b,\"s\"];} ".repeat(60_000) // about 2 MB in one line
        myFixture.configureByText("min.txt", line + "\nsecond\n")
        session().engine.timeBudgetMs = 0
        keys("gg0")
        timed("long line (2 MB): warm-up", 400, 20_000) { repeat(100) { keys("lwhb") } }
        timed("long line (2 MB): 1000 x l", 1000, 4_000) { repeat(1000) { keys("l") } }
        timed("long line (2 MB): 1000 x w", 1000, 4_000) { repeat(1000) { keys("w") } }
        keys("1000000|")
        timed("long line (2 MB): 1000 x l at column 1,000,000", 1000, 4_000) { repeat(1000) { keys("l") } }
        timed("long line (2 MB): 50 x x at column 1,000,000", 50, 10_000) { repeat(50) { keys("x") } }
        timed("long line (2 MB): 50 x u", 50, 10_000) { repeat(50) { keys("u") } }
        timed("long line (2 MB): $ 0 f] % ", 5, 4_000) { keys("$0f]%") }
    }

    /** Mass edits are collected in memory and written once: the result must be what the engine alone produces. */
    fun testMassEditsThroughTheShadowMatchThePlainEngine() {
        VimJetService.getInstance().enabled = true
        myFixture.configureByText("shadow.txt", "<caret>x\n")
        val doc = myFixture.editor.document
        val rnd = java.util.Random(5)
        val commands = listOf(":%s/a/XX/g<CR>", ":g/b/d<CR>", ":g/a/normal Ox<CR>", ":%normal Azz<CR>", "ggVG>", ":2,$-1d<CR>", "GVggd",
            ":$-3,${'$'}d<CR>", ":g/^/m0<CR>", ":1,5t$<CR>", ":%j<CR>", "ggVGJ", ":g/c/normal ob<CR>", "ggqaA;<Esc>jq50@a", ":v/a/d<CR>",
            ":%s/b//<CR>", "gg<C-v>GIab <Esc>", "gg<C-v>G\$Ac<Esc>", ":g/a/t0<CR>", "ggVGgu", ":%s/^/a/<CR>", "ggOnew<Esc>:%s/a/b/g<CR>", "ggdGu", ":g/b/normal dd<CR>",
            ":%s/c$/&\\r&/<CR>", "Gdgg", "ggVG=", ":%>|%<<CR>")
        var shadowed = 0
        repeat(120) { round ->
            val n = 1 + rnd.nextInt(if (round % 4 == 0) 12 else 300)
            val lines = (0 until n).map { i -> when (rnd.nextInt(5)) { 0 -> "a$i b"; 1 -> "  b$i c"; 2 -> ""; 3 -> "c$i a a"; else -> "plain $i" } } + ""
            com.intellij.openapi.command.WriteCommandAction.runWriteCommandAction(project) { doc.setText(lines.joinToString("\n")) }
            val start = rnd.nextInt(n)
            myFixture.editor.caretModel.moveToOffset(doc.getLineStartOffset(start))
            // the same keys in a plain engine
            // (the document ends with a line break, which for Vim ends the last line: no empty line after it)
            val refBuf = org.vimjet.engine.InMemoryBuffer(lines.dropLast(1))
            val ref = Engine(refBuf, org.vimjet.engine.SimpleViewport(24, 0), org.vimjet.engine.NullHost, org.vimjet.engine.VimShared().also { it.options.set("autoindent") })
            ref.setCursor(start, 0)
            val cmds = (0 until 1 + rnd.nextInt(3)).map { commands[rnd.nextInt(commands.size)] }
            val before = doc.modificationStamp
            for (c in cmds) {
                keys(c + "<Esc>"); ref.feedKeys(c + "<Esc>")
                assertFalse(session().isShadowedForTest())
                assertEquals("round $round after $cmds (at '$c')", refBuf.toList().joinToString("\n") + "\n", doc.text)
                assertEquals("cursor line, round $round after $cmds", ref.line, myFixture.editor.caretModel.logicalPosition.line)
            }
            if (doc.modificationStamp != before && n > 50) shadowed++
            keys(":let @a=''<CR>")
        }
        assertTrue(shadowed > 10)
    }

    fun testShadowKeepsMarkersOfUntouchedLines() {
        VimJetService.getInstance().enabled = true
        val text = (0 until 400).joinToString("\n") { if (it % 40 == 7) "hit $it" else "line $it" } + "\n"
        myFixture.configureByText("markers.txt", text)
        val doc = myFixture.editor.document
        val marker = doc.createRangeMarker(doc.getLineStartOffset(100), doc.getLineEndOffset(100))
        val marker2 = doc.createRangeMarker(doc.getLineStartOffset(399), doc.getLineEndOffset(399))
        keys(":%s/hit/HIT/<CR>") // ten lines of 400 change
        assertEquals("HIT 7", doc.text.substring(doc.getLineStartOffset(7), doc.getLineEndOffset(7)))
        assertEquals("HIT 367", doc.text.substring(doc.getLineStartOffset(367), doc.getLineEndOffset(367)))
        assertTrue(marker.isValid && marker2.isValid)
        assertEquals("line 100", doc.getText(com.intellij.openapi.util.TextRange(marker.startOffset, marker.endOffset)))
        assertEquals("line 399", doc.getText(com.intellij.openapi.util.TextRange(marker2.startOffset, marker2.endOffset)))
        // one undo step in the IDE for the whole command
        val fileEditor = FileEditorManager.getInstance(project).selectedEditor as TextEditor
        val um = UndoManager.getInstance(project)
        assertTrue(um.isUndoAvailable(fileEditor))
        um.undo(fileEditor)
        assertEquals("HIT lines left after one IDE undo", 0, Regex("HIT").findAll(doc.text).count())
        assertEquals(text, doc.text)
    }

    fun testFileAboveTheCodeInsightSizeLimit() {
        // files of more than 2.5 MB get no code insight from the IDE; the editor and Vim keys work as usual
        VimJetService.getInstance().enabled = true
        val text = bigText(450_000)
        assertTrue(text.length > 5_000_000)
        myFixture.configureByText("huge.txt", text)
        assertNotNull(VimJetService.getInstance().session(myFixture.editor))
        session().engine.timeBudgetMs = 0
        timed("5 MB file: G, dd, gg, 100 x j, x, u", 106, 5_000) { keys("Gddgg"); repeat(100) { keys("j") }; keys("xu") }
        assertEquals(450_000, myFixture.editor.document.lineCount)
        timed("5 MB file: :%s/c/d/ (450k lines) and u", 2, 10_000) { keys(":%s/c/d/<CR>u") }
    }

    fun testTimeBudgetStopsARunawayCommand() {
        configureBig(2_000)
        val e = session().engine
        e.timeBudgetMs = 300
        val before = myFixture.editor.document.text
        keys("qaix<Esc>q")
        val afterRecording = myFixture.editor.document.text
        val ms = timed("999999999@a with a 300 ms budget", 1, 5_000) { keys("999999999@a") }
        assertTrue("stopped too early: $ms ms", ms >= 250)
        assertTrue(e.lastError, e.lastError.startsWith("Interrupted"))
        assertEquals(Mode.NORMAL, e.mode)
        assertFalse(myFixture.editor.document.isInBulkUpdate)
        // the editor is usable and consistent: caret where the engine is, edits and undo work
        assertEquals(myFixture.editor.caretModel.logicalPosition.line, e.line)
        assertTrue(myFixture.editor.document.text != afterRecording)
        timed(":g/^/normal 99999999ix with a 300 ms budget", 1, 5_000) { keys(":g/^/normal 99999999ix<CR>") }
        assertEquals(Mode.NORMAL, e.mode)
        assertFalse(myFixture.editor.document.isInBulkUpdate)
        com.intellij.openapi.command.WriteCommandAction.runWriteCommandAction(project) {
            myFixture.editor.document.insertString(0, "a = b; ".repeat(20_000) + "\n")
        }
        keys("gg")
        timed("catastrophic pattern search with a 300 ms budget", 1, 5_000) { keys("/.*.*.*=.*Q<CR>") }
        assertTrue(e.lastError, e.lastError.startsWith("Interrupted"))
        assertEquals(Mode.NORMAL, e.mode)
        e.timeBudgetMs = 0
        keys("ggOhello<Esc>")
        assertEquals("hello", myFixture.editor.document.text.substringBefore('\n'))
        assertTrue(before.isNotEmpty())
    }

    fun testEscInTheEventQueueInterruptsACommand() {
        configureBig(2_000)
        val e = session().engine
        e.timeBudgetMs = 60_000
        keys("qaix<Esc>q")
        val queue = Toolkit.getDefaultToolkit().systemEventQueue
        val esc = KeyEvent(javax.swing.JPanel(), KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED)
        queue.postEvent(esc)
        val ms = timed("999999999@a with Esc waiting in the event queue", 1, 10_000) { keys("999999999@a") }
        assertEquals("Interrupted", e.lastError)
        // not at once (keys typed ahead of a quick command do not stop it), but soon
        assertTrue("interrupt took $ms ms", ms in 150..5_000)
        assertEquals(Mode.NORMAL, e.mode)
        // let the posted event go its way before the next test
        com.intellij.util.ui.UIUtil.dispatchAllInvocationEvents()
    }

    fun testReadOnlyDocumentDoesNotThrowOrCorruptUndo() {
        VimJetService.getInstance().enabled = true
        myFixture.configureByText("ro.txt", "<caret>one two\nthree\n")
        val doc = myFixture.editor.document
        doc.setReadOnly(true)
        try {
            keys("x")
            assertEquals("one two\nthree\n", doc.text)
            assertTrue(session().engine.lastError, session().engine.lastError.startsWith("E21"))
            keys("dd")
            keys(":%s/o/0/g<CR>")
            keys("ihello<Esc>")
            keys("ggVG>")
            assertEquals("one two\nthree\n", doc.text)
            assertEquals(Mode.NORMAL, session().engine.mode)
            // motions still work
            keys("ggw")
            assertEquals(4, myFixture.editor.caretModel.offset)
        } finally { doc.setReadOnly(false) }
        // nothing that failed is in the undo history: u has nothing to "restore"
        keys("uuu")
        assertEquals("one two\nthree\n", doc.text)
        keys("ggwx")
        assertEquals("one wo\nthree\n", doc.text)
        keys("u")
        assertEquals("one two\nthree\n", doc.text)
    }

    fun testMultipleCarets() {
        VimJetService.getInstance().enabled = true
        myFixture.configureByText("mc.txt", "<caret>one\n<caret>two\n<caret>three\n")
        assertEquals(3, myFixture.editor.caretModel.caretCount)
        // Normal mode knows one cursor: a command keeps the primary caret
        keys("x")
        assertEquals(1, myFixture.editor.caretModel.caretCount)
        // carets added while inserting: typed text goes to the IDE, which types at every caret
        keys("ggi")
        val cm = myFixture.editor.caretModel
        cm.addCaret(myFixture.editor.offsetToVisualPosition(myFixture.editor.document.getLineStartOffset(1)))
        cm.addCaret(myFixture.editor.offsetToVisualPosition(myFixture.editor.document.getLineStartOffset(2)))
        assertEquals(3, cm.caretCount)
        myFixture.type("Z")
        assertEquals(3, Regex("Z").findAll(myFixture.editor.document.text).count())
        keys("<Esc>")
        assertEquals(1, cm.caretCount)
        assertEquals(Mode.NORMAL, session().engine.mode)
        keys("x")
    }

    fun testSessionsAreLazyAndNotLeaked() {
        VimJetService.getInstance().enabled = true
        myFixture.configureByText("a.txt", "<caret>abc\n")
        val service = VimJetService.getInstance()
        val sessions0 = VimSession.liveSessions.get()
        val engines0 = VimSession.liveEngines.get()
        val factory = EditorFactory.getInstance()
        val editors = (0 until 300).map { i ->
            factory.createEditor(factory.createDocument("line one $i\nline two\nline three\n"), project, EditorKind.MAIN_EDITOR)
        }
        try {
            assertEquals(sessions0 + 300, VimSession.liveSessions.get())
            // no engine until an editor gets a key
            assertEquals(engines0, VimSession.liveEngines.get())
            for ((i, ed) in editors.withIndex()) {
                val s = service.session(ed)!!
                assertFalse(s.isStarted)
                if (i % 2 == 0) {
                    s.handleKeys(Keys.parse("wdwjyyP/line<CR>vj"))
                    assertTrue(s.isStarted)
                    assertEquals("line $i\nline two\nline two\nline three\n", ed.document.text)
                }
            }
            assertEquals(engines0 + 150, VimSession.liveEngines.get())
        } finally {
            for (ed in editors) factory.releaseEditor(ed)
        }
        assertEquals(sessions0, VimSession.liveSessions.get())
        assertEquals(engines0, VimSession.liveEngines.get())
        for (ed in editors) assertNull(service.session(ed))
        // nothing reachable keeps a session or an engine of a released editor
        val released = editors.toSet()
        LeakHunter.checkLeak(LeakHunter.allRoots(), VimSession::class.java) { it.editor in released }
        val liveEngines = HashSet<Engine>()
        service.session(myFixture.editor)?.let { if (it.isStarted) liveEngines.add(it.engine) }
        LeakHunter.checkLeak(LeakHunter.allRoots(), Engine::class.java) { it !in liveEngines && it.buffer is DocumentTextBuffer && isOfReleased(it, released) }
    }

    private fun isOfReleased(e: Engine, released: Set<com.intellij.openapi.editor.Editor>): Boolean {
        // an engine of the fixture editor (or of another test's still open editor) is fine
        val own = VimJetService.getInstance().session(myFixture.editor)
        return !(own != null && own.isStarted && own.engine === e) && released.isNotEmpty()
    }

    fun testToggleOffDisposesSessions() {
        VimJetService.getInstance().enabled = true
        myFixture.configureByText("a.txt", "<caret>abc\n")
        keys("x")
        assertTrue(VimSession.liveEngines.get() >= 1)
        val service = VimJetService.getInstance()
        service.enabled = false
        try {
            assertEquals(0, VimSession.liveSessions.get())
            assertEquals(0, VimSession.liveEngines.get())
            assertFalse(myFixture.editor.settings.isBlockCursor)
        } finally { service.enabled = true }
        assertNotNull(service.session(myFixture.editor))
        assertEquals(Key.ESC, Keys.parse("<Esc>")[0])
    }
}
