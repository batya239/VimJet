package org.vimjet.ide

import com.intellij.codeInsight.lookup.LookupManager
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CustomShortcutSet
import com.intellij.openapi.command.CommandProcessor
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.LogicalPosition
import com.intellij.openapi.editor.event.CaretEvent
import com.intellij.openapi.editor.event.CaretListener
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.ui.JBColor
import com.intellij.util.ui.JBUI
import org.vimjet.engine.Engine
import org.vimjet.engine.Key
import org.vimjet.engine.Mode
import org.vimjet.engine.VimError
import org.vimjet.engine.VimShared
import java.awt.BorderLayout
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import javax.swing.JLabel
import javax.swing.KeyStroke

/**
 * Vim state of one editor: maps engine state to the caret, selection, cursor shape, scrolling and the command line
 * shown at the bottom of the editor.
 *
 * A session is made for every eligible editor, but it is light until the first key arrives: only the key shortcuts
 * and the block cursor are set up. The engine, the document and caret listeners and the command line label are
 * created with the first key ([Core]).
 *
 * Everything here runs on the event dispatch thread. One key is one command of the IDE (one undo step); the document
 * is only write-locked while the engine changes it, never for motions.
 */
class VimSession(val editor: Editor, private val shared: VimShared) : Disposable {
    private var core: Core? = null
    private var disposed = false
    private var inEngine = false
    private val insertUndoGroup = Any()
    private val originalBlockCursor = editor.settings.isBlockCursor
    private val keyAction = KeyAction()
    private var lastStatus = ""

    /** The parts that exist once the editor got its first key. */
    private inner class Core {
        val buffer = DocumentTextBuffer(editor.document, editor.project)
        val viewport = EditorViewport(editor)
        var message: String? = null
        var messageIsError = false
        val engine = Engine(buffer, viewport, EditorHost(editor, buffer) { text, err -> message = text; messageIsError = err }, shared)
        var externalChange = false
        var cmdLabel: JLabel? = null

        init {
            engine.timeBudgetMs = TIME_BUDGET_MS
            editor.document.addDocumentListener(object : DocumentListener {
                override fun documentChanged(event: DocumentEvent) { if (!inEngine) externalChange = true }
            }, this@VimSession)
            editor.caretModel.addCaretListener(object : CaretListener {
                override fun caretPositionChanged(event: CaretEvent) { if (!inEngine && event.caret == editor.caretModel.primaryCaret) caretMovedOutside(this@Core) }
            }, this@VimSession)
            val pos = editor.caretModel.logicalPosition
            engine.setCursor(pos.line, columnOf(pos.line, editor.caretModel.offset))
            if (editor.selectionModel.hasSelection()) caretMovedOutside(this)
        }

        /** The label is only needed once there is a command line or a message to show. */
        fun label(): JLabel = cmdLabel ?: JLabel(" ").apply {
            border = JBUI.Borders.empty(2, 6)
            isVisible = false
            font = editor.colorsScheme.getFont(com.intellij.openapi.editor.colors.EditorFontType.PLAIN)
            try { editor.component.add(this, BorderLayout.SOUTH) } catch (e: RuntimeException) { /* unusual editor component layout */ }
            cmdLabel = this
        }
    }

    init {
        keyAction.registerCustomShortcutSet(CustomShortcutSet(*SHORTCUTS), editor.contentComponent, this)
        if (!editor.settings.isBlockCursor) editor.settings.isBlockCursor = true
        liveSessions.incrementAndGet()
    }

    private fun core(): Core {
        check(!disposed) { "VimSession is disposed" }
        return core ?: Core().also { core = it; liveEngines.incrementAndGet() }
    }

    /** The engine of this editor (created when first asked for). */
    val engine: Engine get() = core().engine

    /** True while changes of a key are held in memory; between keys always false. */
    fun isShadowedForTest(): Boolean = core?.buffer?.isShadowed == true

    /** True once the engine exists, that is after the first key. */
    val isStarted: Boolean get() = core != null

    private fun columnOf(line: Int, offset: Int): Int {
        val doc = editor.document
        if (doc.lineCount == 0) return 0
        return offset - doc.getLineStartOffset(line.coerceIn(0, doc.lineCount - 1))
    }

    private fun takeHostCursor(c: Core) {
        val off = editor.caretModel.offset
        val line = if (editor.document.lineCount == 0) 0 else editor.document.getLineNumber(off)
        c.engine.onExternalChange(line, columnOf(line, off))
    }

    private fun caretMovedOutside(c: Core) {
        if (c.externalChange) return // handled together with the document change
        val engine = c.engine
        val off = editor.caretModel.offset
        val line = if (editor.document.lineCount == 0) 0 else editor.document.getLineNumber(off)
        val sel = editor.selectionModel
        if (engine.mode == Mode.CMDLINE) return
        if (sel.hasSelection() && !engine.mode.isInsert) {
            // mouse or IDE selection: mirror it as characterwise Visual mode
            val anchor = if (off == sel.selectionStart) sel.selectionEnd - 1 else sel.selectionStart
            val al = editor.document.getLineNumber(anchor.coerceIn(0, editor.document.textLength))
            val cursorOff = if (off == sel.selectionEnd && off > sel.selectionStart) off - 1 else off
            val cl = editor.document.getLineNumber(cursorOff)
            engine.selectFrom(al, columnOf(al, anchor))
            engine.setCursor(cl, columnOf(cl, cursorOff))
        } else {
            if (engine.mode.isVisual) engine.cancelPending()
            engine.setCursor(line, columnOf(line, off))
        }
        updateIndicators(c)
    }

    /** Feeds one key to the engine inside an undoable command and shows the result in the editor. */
    fun handleKey(key: Key) {
        if (inEngine || disposed || editor.isDisposed) return
        val c = core()
        inEngine = true
        try {
            if (c.externalChange) { c.externalChange = false; takeHostCursor(c) }
            c.message = null
            c.buffer.beginKey()
            c.viewport.beginKey()
            val group: Any? = if (c.engine.mode.isInsert) insertUndoGroup else null
            var synced = false
            try {
                // The caret and selection are set inside the command: the IDE remembers the editor state at the end of
                // a command, and when it differs from the current one its Undo first only moves the caret back.
                CommandProcessor.getInstance().executeCommand(editor.project, {
                    try { runKey(c, key) } finally { c.buffer.dropShadow(); sync(c, scroll = true); synced = true }
                }, "VimJet", group, editor.document)
            } finally {
                c.buffer.dropShadow() // normally written and gone; never carried over to the next key
                if (!synced) sync(c, scroll = true)
            }
        } finally {
            inEngine = false
        }
    }

    /** The engine handles the key; changes it collected in memory are written to the document in the same command. */
    private fun runKey(c: Core, key: Key) {
        try { c.engine.handleKey(key) } finally {
            try { c.buffer.flush() } catch (e: VimError) {
                // the document refused the change (a guarded block): the engine's idea of the text is void
                c.message = e.msg; c.messageIsError = true
                takeHostCursor(c)
            }
        }
    }

    fun handleKeys(keys: List<Key>) { for (k in keys) handleKey(k) }

    /** Whether a special key (Esc, Enter, Ctrl-x, arrows...) should go to the engine instead of the IDE. */
    fun wantsKey(key: Key): Boolean {
        if (disposed || editor.isDisposed) return false
        if (LookupManager.getActiveLookup(editor) != null) return false
        val c = core
        // Esc with nothing to cancel belongs to the IDE (it closes tool windows, clears highlights, removes carets)
        if (key == Key.ESC && (c == null || (c.engine.mode == Mode.NORMAL && !c.engine.hasPendingKeys))) return false
        // several carets while inserting: the IDE types at all of them; only Esc comes back to the engine
        if (c != null && c.engine.mode.isInsert && editor.caretModel.caretCount > 1 && key != Key.ESC) return false
        return true
    }

    /**
     * True when typed characters must go to the IDE: a completion popup is filtering on them, or there are several
     * carets (the IDE types at every caret; the engine knows only one).
     */
    fun passTypedToIde(): Boolean {
        val c = core ?: return false
        return c.engine.mode.isInsert && (LookupManager.getActiveLookup(editor) != null || editor.caretModel.caretCount > 1)
    }

    /**
     * Shows the engine's state in the editor: once per key, and only what changed. Nothing here depends on the size
     * of the document, except a Visual block: it is drawn with one caret per line, so only its visible part is shown.
     */
    private fun sync(c: Core, scroll: Boolean) {
        if (editor.isDisposed) return
        val wasIn = inEngine
        inEngine = true
        try {
            val engine = c.engine
            val buffer = c.buffer
            val caretModel = editor.caretModel
            if (caretModel.caretCount > 1) caretModel.removeSecondaryCarets()
            val off = buffer.offset(engine.line, engine.col)
            if (caretModel.offset != off) caretModel.moveToOffset(off)
            // first the scroll position the engine decided on, then the selection (a block needs the visible lines)
            c.viewport.flush()
            if (scroll) c.viewport.showCaret()
            val sel = editor.selectionModel
            val doc = editor.document
            when (engine.mode) {
                Mode.VISUAL -> {
                    val other = buffer.offset(engine.visualLine, engine.visualCol)
                    val s = minOf(off, other)
                    val e = minOf(doc.textLength, maxOf(off, other) + 1)
                    if (sel.selectionStart != s || sel.selectionEnd != e || !sel.hasSelection()) sel.setSelection(s, e)
                }
                Mode.VISUAL_LINE -> {
                    val l1 = minOf(engine.line, engine.visualLine); val l2 = maxOf(engine.line, engine.visualLine)
                    val s = buffer.offset(l1, 0)
                    val e = minOf(doc.textLength, buffer.offset(l2, Int.MAX_VALUE / 2) + 1)
                    if (sel.selectionStart != s || sel.selectionEnd != e || !sel.hasSelection()) sel.setSelection(s, e)
                }
                Mode.VISUAL_BLOCK -> {
                    val a = editor.offsetToLogicalPosition(buffer.offset(engine.visualLine, engine.visualCol))
                    val b = editor.offsetToLogicalPosition(off)
                    val left = minOf(a.column, b.column); val right = maxOf(a.column, b.column) + 1
                    // one caret per line: draw the lines on screen (and a margin), not all of a 100,000 line block
                    val vis = c.viewport.visibleLines()
                    val lo = maxOf(minOf(a.line, b.line), vis.first - BLOCK_MARGIN)
                    val hi = minOf(maxOf(a.line, b.line), maxOf(vis.last, vis.first + 1) + BLOCK_MARGIN)
                    val aLine = a.line.coerceIn(lo, maxOf(lo, hi)); val bLine = b.line.coerceIn(lo, maxOf(lo, hi))
                    sel.setBlockSelection(LogicalPosition(aLine, if (a.column <= b.column) left else right), LogicalPosition(bLine, if (a.column <= b.column) right else left))
                }
                else -> if (sel.hasSelection()) sel.removeSelection()
            }
            updateIndicators(c)
        } finally {
            inEngine = wasIn
        }
    }

    private fun updateIndicators(c: Core) {
        val engine = c.engine
        val insertLike = engine.mode.isInsert
        if (editor.settings.isBlockCursor == insertLike) editor.settings.isBlockCursor = !insertLike
        val text: String? = when {
            engine.mode == Mode.CMDLINE -> {
                val t = engine.commandLineText
                val p = engine.commandLineCursor.coerceIn(0, t.length)
                engine.commandLineType + t.substring(0, p) + "│" + t.substring(p)
            }
            c.message != null -> c.message
            else -> null
        }
        if (text == null) { c.cmdLabel?.let { if (it.isVisible) it.isVisible = false } }
        else {
            val label = c.label()
            val shown = text.ifEmpty { " " }.let { if (it.length > MAX_LABEL) it.substring(0, MAX_LABEL) + "…" else it }
            if (label.text != shown) label.text = shown
            val color = if (c.messageIsError && engine.mode != Mode.CMDLINE) JBColor.RED else JBColor.foreground()
            if (label.foreground != color) label.foreground = color
            if (!label.isVisible) label.isVisible = true
        }
        // the status bar widget is repainted only when what it shows changed
        val status = statusText()
        if (status != lastStatus) {
            lastStatus = status
            editor.project?.let { p -> VimModeWidget.refresh(p) }
        }
    }

    /** Everything the status bar widget shows, as one string: used to tell whether it has to be updated. */
    fun statusText(): String = statusDetail().let { if (it.isEmpty()) modeLabel() else modeLabel() + "  " + it }

    /** The mode name for the status bar widget, as Vim spells it in its mode line. */
    fun modeLabel(): String = core?.engine?.modeLabel() ?: "NORMAL"

    /** The colour of the mode in the status bar widget. */
    fun modeStyle(): ModeStyle {
        val engine = core?.engine ?: return ModeStyle.NORMAL
        return when (engine.mode) {
            // "(insert)": one Normal-mode command typed from Insert mode with CTRL-O
            Mode.NORMAL -> if (engine.modeLabel() == "NORMAL") ModeStyle.NORMAL else ModeStyle.INSERT
            Mode.INSERT -> ModeStyle.INSERT
            Mode.REPLACE -> ModeStyle.REPLACE
            Mode.VISUAL, Mode.VISUAL_LINE, Mode.VISUAL_BLOCK -> ModeStyle.VISUAL
            Mode.CMDLINE -> ModeStyle.COMMAND
        }
    }

    /** What the widget shows after the mode: the register being recorded into and the keys of an unfinished command. */
    fun statusDetail(): String {
        val engine = core?.engine ?: return ""
        val sb = StringBuilder()
        if (engine.isRecording) sb.append("recording @").append(engine.recordingRegister)
        val p = engine.pendingText
        if (p.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append("  ")
            sb.append(if (p.length > 40) "…" + p.substring(p.length - 40) else p)
        }
        return sb.toString()
    }

    override fun dispose() {
        if (disposed) return
        disposed = true
        liveSessions.decrementAndGet()
        val c = core
        core = null
        if (c != null) {
            liveEngines.decrementAndGet()
            c.engine.dispose()
        }
        if (!editor.isDisposed) {
            editor.settings.isBlockCursor = originalBlockCursor
            c?.cmdLabel?.let { try { editor.component.remove(it) } catch (e: RuntimeException) { } }
            if (c != null && c.engine.mode.isVisual) editor.selectionModel.removeSelection()
        }
    }

    private inner class KeyAction : DumbAwareAction() {
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

        override fun update(e: AnActionEvent) {
            val key = (e.inputEvent as? KeyEvent)?.let { toKey(it) }
            e.presentation.isEnabled = key != null && VimJetService.getInstance().enabled && wantsKey(key)
        }

        override fun actionPerformed(e: AnActionEvent) {
            val key = (e.inputEvent as? KeyEvent)?.let { toKey(it) } ?: return
            handleKey(key)
        }
    }

    companion object {
        /** Sessions and engines that exist right now (for the leak test and diagnostics). */
        val liveSessions = java.util.concurrent.atomic.AtomicInteger()
        val liveEngines = java.util.concurrent.atomic.AtomicInteger()

        /**
         * Milliseconds one key may keep the event dispatch thread busy before the engine stops the command
         * (`-Dvimjet.timeBudgetMs=...`; 0 switches the limit off). Esc or Ctrl-C typed meanwhile stops it earlier.
         */
        val TIME_BUDGET_MS: Long = java.lang.Long.getLong("vimjet.timeBudgetMs", 2000L)

        /** Lines above and below the visible part of the editor for which a Visual block is drawn. */
        private const val BLOCK_MARGIN = 100
        private const val MAX_LABEL = 500

        private fun ks(code: Int, mods: Int = 0) = com.intellij.openapi.actionSystem.KeyboardShortcut(KeyStroke.getKeyStroke(code, mods), null)

        /** Keys that never arrive as typed characters and are routed to the engine while a session is active. */
        val SHORTCUTS: Array<com.intellij.openapi.actionSystem.Shortcut> = ArrayList<com.intellij.openapi.actionSystem.Shortcut>().apply {
            val ctrl = InputEvent.CTRL_DOWN_MASK; val shift = InputEvent.SHIFT_DOWN_MASK
            for (c in intArrayOf(KeyEvent.VK_ESCAPE, KeyEvent.VK_ENTER, KeyEvent.VK_BACK_SPACE, KeyEvent.VK_DELETE, KeyEvent.VK_TAB,
                KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_HOME, KeyEvent.VK_END,
                KeyEvent.VK_PAGE_UP, KeyEvent.VK_PAGE_DOWN, KeyEvent.VK_INSERT)) add(ks(c))
            for (c in intArrayOf(KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_UP, KeyEvent.VK_DOWN)) { add(ks(c, shift)); add(ks(c, ctrl)) }
            add(ks(KeyEvent.VK_HOME, ctrl)); add(ks(KeyEvent.VK_END, ctrl))
            for (c in KeyEvent.VK_A..KeyEvent.VK_Z) add(ks(c, ctrl))
            add(ks(KeyEvent.VK_OPEN_BRACKET, ctrl)); add(ks(KeyEvent.VK_CLOSE_BRACKET, ctrl)); add(ks(KeyEvent.VK_6, ctrl))
        }.toTypedArray()

        fun toKey(e: KeyEvent): Key? {
            val ctrl = e.isControlDown; val shift = e.isShiftDown
            var mods = 0
            if (shift) mods = mods or Key.SHIFT
            if (ctrl) mods = mods or Key.CTRL
            val special: Key? = when (e.keyCode) {
                KeyEvent.VK_ESCAPE -> return Key.ESC
                KeyEvent.VK_ENTER -> return Key.CR
                KeyEvent.VK_TAB -> return Key.TAB
                KeyEvent.VK_BACK_SPACE -> return Key.BS
                KeyEvent.VK_DELETE -> return Key.DEL
                KeyEvent.VK_INSERT -> return Key.INSERT
                KeyEvent.VK_PAGE_UP -> return Key.PAGEUP
                KeyEvent.VK_PAGE_DOWN -> return Key.PAGEDOWN
                KeyEvent.VK_UP -> Key.UP
                KeyEvent.VK_DOWN -> Key.DOWN
                KeyEvent.VK_LEFT -> Key.LEFT
                KeyEvent.VK_RIGHT -> Key.RIGHT
                KeyEvent.VK_HOME -> Key.HOME
                KeyEvent.VK_END -> Key.END
                else -> null
            }
            if (special != null) return Key(special.code or mods)
            if (ctrl) {
                if (e.keyCode in KeyEvent.VK_A..KeyEvent.VK_Z) return Key(e.keyCode - KeyEvent.VK_A + 1)
                return when (e.keyCode) {
                    KeyEvent.VK_OPEN_BRACKET -> Key.ESC
                    KeyEvent.VK_CLOSE_BRACKET -> Key(29)
                    KeyEvent.VK_6 -> Key(30)
                    else -> null
                }
            }
            return null
        }
    }
}
