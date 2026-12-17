package org.vimjet.ide

import com.intellij.openapi.command.undo.UndoManager
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import org.vimjet.engine.Keys
import org.vimjet.engine.Mode

/** Types keys into a real (light fixture) editor with the plugin loaded and checks text, caret and selection. */
class VimJetEditorTest : BasePlatformTestCase() {
    private fun session(): VimSession {
        val s = VimJetService.getInstance().session(myFixture.editor)
        assertNotNull("no Vim session attached to the fixture editor", s)
        return s!!
    }

    /** Plain characters go through the IDE's typing pipeline; special keys go where the shortcut action sends them. */
    private fun typeVim(keys: String) {
        for (k in Keys.parse(keys)) {
            if (k.isChar && k.code >= 32 && k.code != 127) myFixture.type(k.ch) else session().handleKey(k)
        }
    }

    private fun configure(text: String) {
        VimJetService.getInstance().enabled = true
        myFixture.configureByText("a.txt", text)
    }

    fun testSessionIsAttachedAndStartsInNormalMode() {
        configure("<caret>one two three\n")
        assertEquals(Mode.NORMAL, session().engine.mode)
        assertTrue(myFixture.editor.settings.isBlockCursor)
    }

    fun testMotions() {
        configure("<caret>one two three\nfour five\n")
        typeVim("2w")
        myFixture.checkResult("one two <caret>three\nfour five\n")
        typeVim("j0")
        myFixture.checkResult("one two three\n<caret>four five\n")
        typeVim("$")
        assertEquals(22, myFixture.caretOffset)
    }

    fun testOperator() {
        configure("one <caret>two three\nfour\n")
        typeVim("dw")
        myFixture.checkResult("one <caret>three\nfour\n")
        typeVim("jddkP")
        myFixture.checkResult("<caret>four\none three\n")
    }

    fun testInsertAndEscape() {
        configure("hello <caret>world\n")
        typeVim("ibig ")
        assertEquals(Mode.INSERT, session().engine.mode)
        assertFalse(myFixture.editor.settings.isBlockCursor)
        typeVim("<Esc>")
        myFixture.checkResult("hello big<caret> world\n")
        assertEquals(Mode.NORMAL, session().engine.mode)
    }

    fun testVisualDelete() {
        configure("<caret>foo bar baz\n")
        typeVim("wve")
        assertEquals("bar", myFixture.editor.selectionModel.selectedText)
        typeVim("d")
        myFixture.checkResult("foo <caret> baz\n")
        assertFalse(myFixture.editor.selectionModel.hasSelection())
    }

    fun testUndoAndRedo() {
        configure("<caret>one two\n")
        typeVim("dwu")
        myFixture.checkResult("<caret>one two\n")
        typeVim("dw<C-r>")
        myFixture.checkResult("<caret>two\n")
    }

    fun testIdeUndoRevertsVimChange() {
        configure("<caret>one two\n")
        typeVim("dw")
        myFixture.checkResult("<caret>two\n")
        val fileEditor = FileEditorManager.getInstance(project).selectedEditor as TextEditor
        val undo = UndoManager.getInstance(project)
        assertTrue(undo.isUndoAvailable(fileEditor))
        undo.undo(fileEditor)
        assertEquals("one two\n", myFixture.editor.document.text)
        // the engine notices the outside change and keeps working
        typeVim("x")
        assertEquals("ne two\n", myFixture.editor.document.text)
    }

    /** One Vim command is one IDE undo step, also when it changes several places and moves the caret. */
    fun testIdeUndoRevertsACommandWithSeveralChangesAtOnce() {
        configure("<caret>foo 1\nbar\nfoo 2\nbar\nfoo 3\n")
        typeVim(":%s/foo/qux/<CR>")
        assertEquals("qux 1\nbar\nqux 2\nbar\nqux 3\n", myFixture.editor.document.text)
        val fileEditor = FileEditorManager.getInstance(project).selectedEditor as TextEditor
        UndoManager.getInstance(project).undo(fileEditor)
        assertEquals("foo 1\nbar\nfoo 2\nbar\nfoo 3\n", myFixture.editor.document.text)
        // and the engine carries on from the IDE's caret
        typeVim("ggdw")
        assertEquals("1\nbar\nfoo 2\nbar\nfoo 3\n", myFixture.editor.document.text)
    }

    fun testSubstitute() {
        configure("<caret>foo bar\nfoo baz\n")
        typeVim(":%s/foo/qux/<CR>")
        myFixture.checkResult("qux bar\n<caret>qux baz\n")
    }

    fun testCommandLineIsShownWhileTyping() {
        configure("<caret>abc\n")
        typeVim(":s/a")
        assertEquals(Mode.CMDLINE, session().engine.mode)
        assertEquals("s/a", session().engine.commandLineText)
        typeVim("<Esc>")
        assertEquals(Mode.NORMAL, session().engine.mode)
        myFixture.checkResult("<caret>abc\n")
    }

    fun testDisabledLeavesEditorAlone() {
        configure("<caret>abc\n")
        VimJetService.getInstance().enabled = false
        try {
            assertNull(VimJetService.getInstance().session(myFixture.editor))
            myFixture.type("dw")
            myFixture.checkResult("dw<caret>abc\n")
        } finally {
            VimJetService.getInstance().enabled = true
        }
        assertNotNull(VimJetService.getInstance().session(myFixture.editor))
    }

    fun testShortcutKeyConversion() {
        val src = myFixture.let { javax.swing.JPanel() }
        fun ev(code: Int, mods: Int) = java.awt.event.KeyEvent(src, java.awt.event.KeyEvent.KEY_PRESSED, 0L, mods, code, java.awt.event.KeyEvent.CHAR_UNDEFINED)
        assertEquals(org.vimjet.engine.Key.ESC, VimSession.toKey(ev(java.awt.event.KeyEvent.VK_ESCAPE, 0)))
        assertEquals(org.vimjet.engine.Key(22), VimSession.toKey(ev(java.awt.event.KeyEvent.VK_V, java.awt.event.InputEvent.CTRL_DOWN_MASK)))
        assertEquals(org.vimjet.engine.Key(18), VimSession.toKey(ev(java.awt.event.KeyEvent.VK_R, java.awt.event.InputEvent.CTRL_DOWN_MASK)))
    }

    fun testWriteSavesTheDocument() {
        configure("<caret>abc\n")
        val fdm = com.intellij.openapi.fileEditor.FileDocumentManager.getInstance()
        typeVim("x")
        assertTrue(fdm.isDocumentUnsaved(myFixture.editor.document))
        typeVim(":w<CR>")
        assertFalse(fdm.isDocumentUnsaved(myFixture.editor.document))
        myFixture.checkResult("<caret>bc\n")
    }

    fun testQuitClosesTheEditor() {
        configure("<caret>abc\n")
        val file = myFixture.file.virtualFile
        val manager = FileEditorManager.getInstance(project)
        assertTrue(manager.isFileOpen(file))
        typeVim(":q<CR>")
        com.intellij.testFramework.PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
        assertFalse(manager.isFileOpen(file))
    }

    /** The empty "line" a Document has after a final line break is not a line for Vim. */
    fun testFinalLineBreakIsNotAnExtraLine() {
        configure("<caret>one two three\nfour five six\n")
        typeVim("G")
        myFixture.checkResult("one two three\n<caret>four five six\n")
        typeVim("ggddGp")
        myFixture.checkResult("four five six\n<caret>one two three\n")
        typeVim(":s/one/1/<CR>")
        myFixture.checkResult("four five six\n<caret>1 two three\n")
        typeVim("dG")
        myFixture.checkResult("<caret>four five six\n")
        typeVim("dd")
        myFixture.checkResult("<caret>\n")
        typeVim("ione<CR>two<Esc>yyP")
        myFixture.checkResult("one\n<caret>two\ntwo\n")
    }

    fun testFileWithoutFinalLineBreak() {
        configure("<caret>one\ntwo")
        typeVim("G")
        assertEquals("one\ntwo", myFixture.editor.document.text)
        assertEquals(4, myFixture.caretOffset)
        typeVim("yyp")
        assertEquals("one\ntwo\ntwo", myFixture.editor.document.text)
        assertEquals(8, myFixture.caretOffset)
    }
}
