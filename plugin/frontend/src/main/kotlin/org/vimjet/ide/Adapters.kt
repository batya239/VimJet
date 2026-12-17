package org.vimjet.ide

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.LogicalPosition
import com.intellij.openapi.editor.ReadOnlyFragmentModificationException
import com.intellij.openapi.editor.ReadOnlyModificationException
import com.intellij.openapi.editor.ScrollType
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import com.intellij.util.DocumentUtil
import org.vimjet.engine.Host
import org.vimjet.engine.InMemoryBuffer
import org.vimjet.engine.TextBuffer
import org.vimjet.engine.VimError
import org.vimjet.engine.Viewport
import java.awt.EventQueue
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.event.KeyEvent

/**
 * The engine's text buffer on top of an IntelliJ [Document].
 *
 * Reads go through the document's immutable character sequence: only the asked line is copied (the engine works on
 * Strings), never the document. The last line read is kept, so the many reads of the cursor line during one key cost
 * one copy. The write permission is asked once per key, not once per change.
 *
 * Writes are single `replaceString` calls - until a key makes many of them. A change of a large document costs the
 * platform tens of microseconds and more (line table, listeners, undo), so `:%s` or `:g` over 200,000 lines would
 * take many seconds even in the document's bulk update mode. Therefore, from the [SHADOW_AFTER]th change of one key
 * on (the 8th when the engine announced a big command), the buffer works on a copy of the lines in memory (the
 * "shadow") and writes the result to the document once, at the end of the key ([flush]): as one replacement of the
 * changed range, or - when the number of lines stayed the same and the changed lines form few groups - group by
 * group, which keeps bookmarks, breakpoints and folds of the untouched lines where they are.
 */
class DocumentTextBuffer(private val document: Document, private val project: Project?) : TextBuffer {
    private var cachedStamp = -1L
    private var cachedLine = -1
    private var cachedText = ""
    private var mayWrite = false
    private var editsThisKey = 0
    private var shadowAfter = SHADOW_AFTER
    private var shadow: InMemoryBuffer? = null
    private var shadowOrig: Array<String> = NO_LINES

    /** Called before each key: the write permission is asked again with the first change. */
    fun beginKey() { mayWrite = false; editsThisKey = 0; shadowAfter = SHADOW_AFTER }

    /** The engine starts a command that is going to make many changes. */
    fun expectManyChanges() { shadowAfter = minOf(shadowAfter, SHADOW_AFTER_ANNOUNCED) }

    /** True while changes are collected in memory. */
    val isShadowed: Boolean get() = shadow != null

    /** Asks for the permission to change the document (this can show the "clear read-only status" dialog). */
    fun ensureWritable(): Boolean {
        if (!mayWrite) mayWrite = document.isWritable && FileDocumentManager.getInstance().requestWriting(document, project)
        return mayWrite
    }

    override val lineCount: Int get() = shadow?.lineCount ?: realLineCount()

    /**
     * Vim's view of the text: a final line break ends the last line, it does not start one more (empty) line.
     * A Document counts that empty line, so it is hidden from the engine here. Otherwise `G` would go below the last
     * line of nearly every file and a line put there would leave the file without its final line break.
     */
    private fun realLineCount(): Int {
        val n = document.lineCount
        if (n <= 1) return 1
        return if (document.immutableCharSequence[document.textLength - 1] == '\n') n - 1 else n
    }

    override fun line(index: Int): String {
        shadow?.let { return it.line(index) }
        val stamp = document.modificationStamp
        if (stamp == cachedStamp && index == cachedLine) return cachedText
        val text = if (document.lineCount == 0) "" else {
            val s = document.getLineStartOffset(index)
            val e = document.getLineEndOffset(index)
            if (s == e) "" else document.immutableCharSequence.subSequence(s, e).toString()
        }
        cachedStamp = stamp; cachedLine = index; cachedText = text
        return text
    }

    override fun lineLength(index: Int): Int {
        shadow?.let { return it.lineLength(index) }
        return if (document.lineCount == 0) 0 else document.getLineEndOffset(index) - document.getLineStartOffset(index)
    }

    /** Document offset of a position. Only valid while the document is up to date (not [isShadowed]). */
    fun offset(line: Int, col: Int): Int {
        if (document.lineCount == 0) return 0
        val l = line.coerceIn(0, document.lineCount - 1)
        return minOf(document.getLineStartOffset(l) + col, document.getLineEndOffset(l))
    }

    override fun replace(startLine: Int, startCol: Int, endLine: Int, endCol: Int, text: String) {
        if (!ensureWritable()) throw VimError("E21: Cannot make changes, the document is read-only")
        // a Document only knows "\n" line breaks
        if (text.indexOf('\r') >= 0) throw VimError("E21: A carriage return cannot be put into this document")
        var sh = shadow
        if (sh == null && ++editsThisKey > shadowAfter) sh = startShadow()
        if (sh != null) { sh.replace(startLine, startCol, endLine, endCol, text); return }
        val s = offset(startLine, startCol)
        val e = offset(endLine, endCol)
        write { document.replaceString(s, e, text) }
    }

    override fun text(startLine: Int, startCol: Int, endLine: Int, endCol: Int): String {
        shadow?.let { return it.text(startLine, startCol, endLine, endCol) }
        return document.immutableCharSequence.subSequence(offset(startLine, startCol), offset(endLine, endCol)).toString()
    }

    private fun write(change: () -> Unit) {
        val app = ApplicationManager.getApplication()
        try {
            if (app.isWriteAccessAllowed) change() else app.runWriteAction(change)
        } catch (ex: ReadOnlyModificationException) {
            throw VimError("E21: Cannot make changes, the document is read-only")
        } catch (ex: ReadOnlyFragmentModificationException) {
            throw VimError("E21: Cannot make changes, this part of the document is read-only")
        }
    }

    private fun startShadow(): InMemoryBuffer {
        val n = realLineCount()
        val seq = document.immutableCharSequence
        val lines = Array(n) { i ->
            if (document.lineCount == 0) "" else {
                val s = document.getLineStartOffset(i); val e = document.getLineEndOffset(i)
                if (s == e) "" else seq.subSequence(s, e).toString()
            }
        }
        shadowOrig = lines
        return InMemoryBuffer(lines.asList()).also { shadow = it }
    }

    /**
     * Writes the changes collected in memory to the document. Must be called at the end of every key, inside the
     * key's command. Throws [VimError] when the document refuses the change; the shadow is dropped in any case.
     */
    fun flush() {
        val sh = shadow ?: return
        val old = shadowOrig
        shadow = null
        shadowOrig = NO_LINES
        val n1 = old.size
        val n2 = sh.lineCount
        // the lines that changed: everything between the common first and last lines
        var p = 0
        val max = minOf(n1, n2)
        while (p < max) { val a = old[p]; val b = sh.line(p); if (a !== b && a != b) break; p++ }
        var q = 0
        while (q < max - p) { val a = old[n1 - 1 - q]; val b = sh.line(n2 - 1 - q); if (a !== b && a != b) break; q++ }
        if (p == n1 && n1 == n2) return
        val oldEnd = n1 - q // exclusive
        val newEnd = n2 - q
        write {
            if (oldEnd - p == newEnd - p) {
                // same number of lines: find the groups of changed lines
                val starts = ArrayList<Int>(); val ends = ArrayList<Int>()
                var i = p
                while (i < oldEnd && starts.size <= MAX_GROUPS) {
                    val a = old[i]; val b = sh.line(i)
                    if (a === b || a == b) { i++; continue }
                    var j = i + 1
                    while (j < oldEnd) { val x = old[j]; val y = sh.line(j); if (x === y || x == y) break; j++ }
                    starts.add(i); ends.add(j); i = j
                }
                if (starts.size <= MAX_GROUPS) {
                    val apply = {
                        // from the bottom up: the offsets of the lines above stay valid
                        for (g in starts.size - 1 downTo 0) {
                            val a = starts[g]; val b = ends[g]
                            document.replaceString(document.getLineStartOffset(a), document.getLineEndOffset(b - 1), joinLines(sh, a, b))
                        }
                    }
                    if (starts.size >= BULK_MODE_FROM) DocumentUtil.executeInBulk(document, apply) else apply()
                    return@write
                }
            }
            when {
                oldEnd > p && newEnd > p -> document.replaceString(document.getLineStartOffset(p), document.getLineEndOffset(oldEnd - 1), joinLines(sh, p, newEnd))
                newEnd > p -> {
                    // only new lines
                    if (p < n1) document.insertString(document.getLineStartOffset(p), joinLines(sh, p, newEnd) + "\n")
                    else document.insertString(document.getLineEndOffset(n1 - 1), "\n" + joinLines(sh, p, newEnd)) // before a final line break
                }
                else -> {
                    // only lines removed
                    if (oldEnd < n1) document.deleteString(document.getLineStartOffset(p), document.getLineStartOffset(oldEnd))
                    else document.deleteString(document.getLineEndOffset(p - 1), document.getLineEndOffset(n1 - 1))
                }
            }
        }
    }

    /** Forgets the changes collected in memory (when their command failed in a way that makes them unusable). */
    fun dropShadow() { shadow = null; shadowOrig = NO_LINES }

    private fun joinLines(b: InMemoryBuffer, from: Int, to: Int): String {
        if (to - from == 1) return b.line(from)
        var len = to - from - 1
        for (i in from until to) len += b.lineLength(i)
        val sb = StringBuilder(len)
        for (i in from until to) { if (i > from) sb.append('\n'); sb.append(b.line(i)) }
        return sb.toString()
    }

    companion object {
        /** A key that changes the document more often than this continues in memory. */
        const val SHADOW_AFTER = 200
        const val SHADOW_AFTER_ANNOUNCED = 8
        /** With more groups of changed lines than this the changed range is written as one replacement. */
        const val MAX_GROUPS = 1000
        /** From this many separate replacements on the platform's bulk update mode is used. */
        const val BULK_MODE_FROM = 100
        private val NO_LINES = arrayOf<String>()
    }
}

/**
 * The engine's window: sizes and scrolling of an [Editor], measured in logical lines.
 *
 * The engine asks for the window and scrolls it after every command, also after each command of a macro. So the
 * editor is asked once when a key starts ([beginKey]) and scrolled once when it is done ([flush]); in between the
 * engine works on plain numbers. That also keeps the editor's layout out of the way while its document is in bulk
 * update mode.
 */
class EditorViewport(private val editor: Editor) : Viewport {
    private var inKey = false
    private var keyHeight = 24
    private var keyWidth = 0
    private var keyTop = 0
    private var topChanged = false

    fun beginKey() {
        inKey = false
        keyHeight = height; keyWidth = width; keyTop = topLine
        topChanged = false
        inKey = true
    }

    /** Scrolls the editor to where the engine put the window, if it moved it. */
    fun flush() {
        if (!inKey) return
        inKey = false
        if (topChanged && editor.scrollingModel.visibleArea.height > 0) {
            val y = editor.logicalPositionToXY(LogicalPosition(keyTop.coerceIn(0, maxOf(0, editor.document.lineCount - 1)), 0)).y
            editor.scrollingModel.scrollVertically(y)
        }
        topChanged = false
    }

    override val height: Int
        get() {
            if (inKey) return keyHeight
            val h = editor.scrollingModel.visibleArea.height
            val lh = editor.lineHeight
            return if (h <= 0 || lh <= 0) 24 else maxOf(1, h / lh)
        }

    override val width: Int
        get() {
            if (inKey) return keyWidth
            // Lines are not wrapped by the engine's arithmetic unless the editor soft-wraps.
            if (!editor.settings.isUseSoftWraps) return 0
            val w = editor.scrollingModel.visibleArea.width
            val cw = com.intellij.openapi.editor.ex.util.EditorUtil.getPlainSpaceWidth(editor)
            return if (w <= 0 || cw <= 0) 80 else maxOf(1, w / cw)
        }

    override var topLine: Int
        get() {
            if (inKey) return keyTop
            val area = editor.scrollingModel.visibleArea
            if (area.height <= 0) return 0
            val y = area.y + editor.lineHeight - 1
            return editor.xyToLogicalPosition(java.awt.Point(0, y)).line
        }
        set(value) {
            if (inKey) { if (value != keyTop) { keyTop = value; topChanged = true }; return }
            if (editor.scrollingModel.visibleArea.height <= 0) return
            val y = editor.logicalPositionToXY(LogicalPosition(value, 0)).y
            editor.scrollingModel.scrollVertically(y)
        }

    fun showCaret() = editor.scrollingModel.scrollToCaret(ScrollType.MAKE_VISIBLE)

    /** First and last logical line that is (partly) visible; some lines around the caret when the editor is not shown. */
    fun visibleLines(): IntRange {
        val area = editor.scrollingModel.visibleArea
        val last = maxOf(0, editor.document.lineCount - 1)
        if (area.height <= 0) { val l = editor.caretModel.logicalPosition.line; return (l - 30).coerceIn(0, last)..(l + 30).coerceIn(0, last) }
        val top = editor.xyToLogicalPosition(java.awt.Point(0, area.y)).line
        val bottom = editor.xyToLogicalPosition(java.awt.Point(0, area.y + area.height)).line
        return top.coerceIn(0, last)..bottom.coerceIn(0, last)
    }
}

/** Host services for one editor: saving, closing, messages, bell, the system clipboard, interrupting and bulk changes. */
class EditorHost(private val editor: Editor, private val buffer: DocumentTextBuffer, private val onMessage: (String, Boolean) -> Unit) : Host {
    companion object {
        /** Tests switch this on to exercise the remote-client code path in a local IDE. */
        @Volatile
        var forceIdeActions: Boolean = false
    }

    override fun save(): Boolean {
        buffer.flush() // what the running command changed so far has to be in the document
        if (inRemoteClient() && runIdeAction("SaveDocument", "SaveAll")) return true
        FileDocumentManager.getInstance().saveDocument(editor.document)
        return true
    }

    override fun close(force: Boolean) {
        val project = editor.project ?: return
        // Closing changes the editor set: do it after the current key has been handled.
        ApplicationManager.getApplication().invokeLater {
            if (project.isDisposed || editor.isDisposed) return@invokeLater
            if (inRemoteClient() && runIdeAction("CloseContent")) return@invokeLater
            val file = FileDocumentManager.getInstance().getFile(editor.document) ?: return@invokeLater
            FileEditorManager.getInstance(project).closeFile(file)
        }
    }

    /**
     * In Remote Development this code runs in the client, where the document is a copy of a file that lives on the
     * host: [FileDocumentManager.saveDocument] there does not write the host's file. Saving and closing go through
     * the IDE's own actions instead, which the client carries out on the host. In a local IDE the direct calls are
     * used, because they act on exactly this editor's document without depending on focus.
     */
    private fun inRemoteClient(): Boolean = forceIdeActions || System.getProperty("idea.platform.prefix") == "JetBrainsClient"

    /** Runs the first of the actions that exists and is enabled for this editor; false when none could be run. */
    private fun runIdeAction(vararg ids: String): Boolean {
        val manager = ActionManager.getInstance()
        for (id in ids) {
            val action = manager.getAction(id) ?: continue
            val done = manager.tryToExecute(action, null, editor.contentComponent, "VimJet", true)
            if (done.isDone && !done.isRejected) return true
        }
        return false
    }

    override fun message(text: String, isError: Boolean) = onMessage(text, isError)

    override fun bell() {}

    override fun clipboardGet(): String? = try {
        CopyPasteManager.getInstance().getContents<String>(DataFlavor.stringFlavor)
    } catch (e: RuntimeException) { null }

    override fun clipboardSet(text: String) {
        CopyPasteManager.getInstance().setContents(StringSelection(text))
    }

    /**
     * The engine runs on the event dispatch thread, so a key typed while a command runs is not delivered until the
     * command ends. But it is already waiting in the event queue: Esc or Ctrl-C there stops the command.
     */
    override fun interruptRequested(): Boolean {
        if (!EventQueue.isDispatchThread()) return false
        val ev = try { Toolkit.getDefaultToolkit().systemEventQueue.peekEvent(KeyEvent.KEY_PRESSED) } catch (e: RuntimeException) { null }
        val key = ev as? KeyEvent ?: return false
        return key.keyCode == KeyEvent.VK_ESCAPE || (key.keyCode == KeyEvent.VK_C && key.isControlDown)
    }

    /** Many changes are coming: the buffer collects them in memory and writes them to the document once (see [DocumentTextBuffer]). */
    override fun bulkEdit(block: () -> Unit) {
        buffer.expectManyChanges()
        block()
    }
}
