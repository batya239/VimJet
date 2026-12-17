package org.vimjet.engine

enum class Mode {
    NORMAL, INSERT, REPLACE, VISUAL, VISUAL_LINE, VISUAL_BLOCK, CMDLINE;

    val isVisual: Boolean get() = this == VISUAL || this == VISUAL_LINE || this == VISUAL_BLOCK
    val isInsert: Boolean get() = this == INSERT || this == REPLACE
}

/**
 * A tracked position. [col] is a UTF-8 byte offset, as in Vim: when the text of the line changes under a mark the
 * column is not adjusted, and what the stale column then points at depends on bytes. Use [Engine.newMark] and
 * [Engine.markCol] to convert from and to the engine's UTF-16 columns.
 */
internal class Mark(var line: Int, var col: Int)

/** A command must have run this long before the host is asked whether the user wants to interrupt it. */
internal const val INTERRUPT_AFTER_NS = 200_000_000L

/** The largest text one command may create (characters). */
internal const val MAX_TEXT = 1L shl 30

/** Text handed to java.util.regex: reading it checks the engine's time budget every few thousand characters. */
internal class GuardedText(var text: CharSequence, private val engine: Engine) : CharSequence {
    private var reads = 0
    override val length: Int get() = text.length
    override fun get(index: Int): Char {
        if ((++reads and 0x1fff) == 0) engine.checkTime()
        return text[index]
    }
    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = text.subSequence(startIndex, endIndex)
    override fun toString(): String = text.toString()
}

/**
 * An ascending list of line numbers that follows the buffer through edits: lines behind a change shift, lines that
 * are deleted drop out. Every operation costs O(log n), so `:g` over a million matching lines is not quadratic.
 * (A Fenwick tree holds the shifts; a union-find chain skips the dropped entries.)
 */
internal class LineMarkSet(private val base: IntArray) {
    val size: Int = base.size
    private val bit = IntArray(size + 1)
    private val next = IntArray(size + 1) { it }

    private fun alive(i: Int): Int {
        var r = i
        while (next[r] != r) r = next[r]
        var c = i
        while (next[c] != r) { val t = next[c]; next[c] = r; c = t }
        return r
    }

    private fun delta(i: Int): Int { var s = 0; var k = i + 1; while (k > 0) { s += bit[k]; k -= k and -k }; return s }
    private fun addFrom(i: Int, d: Int) { var k = i + 1; while (k <= size) { bit[k] += d; k += k and -k } }

    /** First index from which on the remaining entries have a line of at least [x] (a dropped entry counts as its successor). */
    private fun lowerBound(x: Int): Int {
        var lo = 0; var hi = size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            val live = alive(mid)
            if (live < size && base[live] + delta(live) < x) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** The line of entry [i], or -1 when its line was deleted. */
    fun lineAt(i: Int): Int = if (next[i] != i) -1 else base[i] + delta(i)

    /** Lines from [fromLine] on moved by [d]. */
    fun shift(fromLine: Int, d: Int) { val i = lowerBound(fromLine); if (i < size) addFrom(i, d) }

    /** Lines [a]..[b] are gone. */
    fun kill(a: Int, b: Int) {
        var i = alive(lowerBound(a))
        while (i < size && base[i] + delta(i) <= b) {
            next[i] = i + 1
            i = alive(i + 1)
        }
    }
}

/** Commands that touch at least this many lines (or repeat this often) run in the host's bulk mode. */
internal const val BULK_MIN = 64

internal const val MARKS_PLAIN = 0
internal const val MARKS_JOIN = 1
internal const val MARKS_SPLIT = 2

/** State shared by all editors of one application: options, registers, search and repeat history. */
class VimShared {
    val options = Options()
    internal var hostRef: Host = NullHost
    val registers = Registers({ hostRef }, options)

    internal var lastSearchPattern: String? = null
    internal var lastSearchForward = true
    internal var lastSearchOffset = ""
    internal var lastSubstPattern: String? = null
    internal var lastSubstReplacement: String? = null
    internal var lastSubstFlags = ""
    internal var lastPatternIsSubst = false
    internal var hlActive = false

    internal var lastFindChar = 0
    internal var lastFindForward = true
    internal var lastFindTill = false

    internal var dot: DotRecord? = null
    internal var lastMacroReg: Char? = null
    internal val cmdHistory = ArrayList<String>()
    internal val searchHistory = ArrayList<String>()
    internal var lastInsertKeys: List<Key> = emptyList()
}

internal class VisualRepeat(val mode: Mode, val lines: Int, val cols: Int, val toEol: Boolean)
internal class DotRecord(val register: Char?, val count: Int, val keys: MutableList<Key>, val visual: VisualRepeat?)

internal object NeedMoreKeys : RuntimeException(null, null, false, false) { private fun readResolve(): Any = NeedMoreKeys }
internal object Beep : RuntimeException(null, null, false, false) { private fun readResolve(): Any = Beep }
/** Esc typed where a command waits for another character: the command is dropped without a beep. */
internal object Cancel : RuntimeException(null, null, false, false) { private fun readResolve(): Any = Cancel }

/**
 * The Vim state machine for one buffer/window. Feed it keys with [feedKeys] / [handleKey]; read the result from
 * the buffer, the public cursor properties and [snapshot].
 */
class Engine(
    val buffer: TextBuffer,
    val viewport: Viewport = SimpleViewport(),
    host: Host = NullHost,
    val shared: VimShared = VimShared(),
) {
    var host: Host = host
        set(value) { field = value; shared.hostRef = value }

    val options: Options get() = shared.options
    val registers: Registers get() = shared.registers

    // ---- cursor & mode -------------------------------------------------------------------------------------
    var line = 0
        internal set
    var col = 0
        internal set

    /** Wanted display column (0-based) for vertical moves; MAXCOL after `$`. */
    internal var curswant = 0
    var mode = Mode.NORMAL
        internal set

    /** Other end of the Visual selection while in a Visual mode. */
    var visualLine = 0
        internal set
    var visualCol = 0
        internal set
    internal var visualToEol = false // `$` was used in blockwise Visual mode
    internal var visualExcluAdj = false // Vim's VIsual_select_exclu_adj

    /** Select mode: a Visual mode in which typed text replaces the selection. */
    var selectMode = false
        internal set
    internal var selectRestart = 0 // CTRL-O in Select mode: 2 = just typed, 1 = one Visual mode command runs
    internal var selectReg: Char? = null
    internal var selectRegPending = false

    // ---- pending command state -----------------------------------------------------------------------------
    internal val pending = ArrayList<Key>()
    internal var pidx = 0
    internal val recKeys = ArrayList<Key>()
    internal var opPending = false
    internal var opForced = 0.toChar()

    /** Mode to return to after the single Normal mode command started with CTRL-O in Insert mode. */
    internal var ctrlOMode: Mode? = null
    internal var ctrlOAtEol = false
    internal var ctrlOFresh = false
    internal var ctrlOLine = 0

    // ---- marks ---------------------------------------------------------------------------------------------
    internal val marks = HashMap<Char, Mark>()
    internal var prevPcMark: Mark? = null
    internal val jumpList = ArrayList<Mark>()
    internal var jumpIdx = 0
    internal val changeList = ArrayList<Mark>()
    internal var changeIdx = 0

    // last Visual selection, for gv and the '< '> marks
    internal var lastVisualMode: Mode? = null
    internal var lastVisualStart = Mark(0, 0)
    internal var lastVisualEnd = Mark(0, 0)
    internal var lastVisualToEol = false
    internal var lastVisualCurswant = 0

    // ---- undo ----------------------------------------------------------------------------------------------
    internal class Change(val line: Int, val col: Int, val old: String, val new: String, val top: Int, val wholeLines: Boolean)
    internal class UndoStep(var cursorBefore: Pos) {
        val changes = ArrayList<Change>(); var redoCursor: Pos? = null; var seq = 0
        /** Vim saved the line for undo although nothing changed in the end: the step still takes one `u`. */
        var keepEmpty = false
        /** Named marks and the Visual area as they were before the change; swapped with the current ones on undo/redo. */
        var namedMarks: Map<Char, Pos>? = null
        var visual: Triple<Mode, Pos, Pos>? = null
    }

    private fun namedMarksNow(): Map<Char, Pos>? {
        var out: HashMap<Char, Pos>? = null
        for ((k, v) in marks) if (k in 'a'..'z') { if (out == null) out = HashMap(); out[k] = Pos(v.line, v.col) }
        return out
    }

    private fun visualNow(): Triple<Mode, Pos, Pos>? =
        lastVisualMode?.let { Triple(it, Pos(lastVisualStart.line, lastVisualStart.col), Pos(lastVisualEnd.line, lastVisualEnd.col)) }

    /** Vim restores the named marks and the Visual area saved with an undo entry and keeps the current ones for the way back. */
    private fun swapUndoMarks(step: UndoStep, curNamed: Map<Char, Pos>?, curVisual: Triple<Mode, Pos, Pos>?) {
        step.namedMarks?.let { for ((k, p) in it) setMarkRaw(k, p.line, p.col) }
        step.namedMarks = curNamed
        val v = step.visual
        if (v != null) {
            lastVisualMode = v.first; lastVisualStart = Mark(v.second.line, v.second.col); lastVisualEnd = Mark(v.third.line, v.third.col)
            step.visual = curVisual
        }
    }

    internal val undoStack = ArrayList<UndoStep>()
    internal val redoStack = ArrayList<UndoStep>()
    internal var undoOpen: UndoStep? = null
    internal var undoGroupDepth = 0
    internal var applyingUndo = false
    internal var uLine = -1
    internal var uLineText = ""
    internal var uCol = 0
    internal var uSuppress = 0 // > 0 while a command changes several lines at once: no line is saved for "U"

    /** Incremented on every buffer change made through the engine. */
    var changeTick = 0L
        internal set

    // ---- insert mode ---------------------------------------------------------------------------------------
    internal var insStartLine = 0
    internal var insStartCol = 0
    internal var insOrigStartLine = 0
    internal var insOrigStartCol = 0
    internal val insertKeys = ArrayList<Key>()
    internal var insertCount = 1
    internal var insertCmd = 'i'
    internal var insertArrowUsed = false
    internal var insertReplaying = false
    internal var insertPendingKey: Key? = null
    internal var insertPendingDigits: StringBuilder? = null
    internal var aiPending = false // Vim's did_ai: the indent of the current line was inserted automatically
    internal var aiCol = 0         // Vim's ai_col: column behind that indent
    internal var didSi = false     // smart indent added one 'shiftwidth'
    internal var canSi = false     // typing '}' or '#' in the indent may change it
    internal var canSiBack = false // typing '{' may reduce the indent
    internal var oldIndent = 0     // indent removed with ^ CTRL-D, restored on the next line
    internal var insertedSpace = false
    internal var insLastChar = 0
    internal var insBatchOpen = false
    internal var insVReplace = false // Virtual Replace mode (gR)
    internal var insUpdateOrig = true // Vim's update_Insstart_orig
    internal var insStartTextLen = 0  // display width of the line when the insert started ('formatoptions' l)
    internal var insStartBlankVcol = MAXCOL // column of the first blank typed ('formatoptions' b)
    internal var endCommentPending = 0 // the character that ends a three-piece comment when typed after the middle
    internal var fmtProtectLine = -1   // while formatting: a blank at this position counts as text
    internal var fmtProtectCol = -1
    internal var comParts: List<ComPart> = emptyList()
    internal var comPartsFor: String? = null
    internal var opCursorStart = Pos(0, 0) // where the cursor was when the operator command was typed
    internal var didRestartEdit = false
    internal var digraphBackspaced = -1
    internal var digraphLast = -1
    internal var insertPendingLit = 0
    internal var ctrlOVReplace = false
    internal val replacedChars = ArrayList<String?>() // Replace mode: what each typed char overwrote
    internal var blockInsert: BlockInsert? = null
    internal var dotInsertOpen = false
    internal var lastInsertPos: Mark? = null
    /** Lines that `:g` and `:normal` with a range still have to visit; kept up to date while lines come and go. */
    internal var globalMarks: List<LineMarkSet>? = null
    internal var globalBusy = false

    internal class BlockInsert(val top: Int, val bottom: Int, val vcol: Int, val append: Boolean, val toEol: Boolean, val origLine: String, val startCol: Int, val leftVcol: Int)

    // ---- command line --------------------------------------------------------------------------------------
    internal var cmdType = ':'
    internal val cmdText = StringBuilder()
    internal var cmdPos = 0
    internal var cmdCallback: ((String?) -> Unit)? = null
    internal var cmdPrevMode = Mode.NORMAL
    internal var cmdPendingKey: Key? = null
    internal var cmdHistIdx = -1
    internal var cmdHistPrefix = ""
    internal var cmdOverstrike = false
    // 'incsearch': where the search will start and the match shown while typing (moved with CTRL-G / CTRL-T)
    internal var incSearchStart: Pos? = null
    internal var incMatchStart: Pos? = null
    internal var incMatchEnd: Pos? = null
    internal var incOrigCursor: Pos? = null
    internal var searchNoMark = false

    // ---- macros / repeat -----------------------------------------------------------------------------------
    internal var recording: Char? = null
    internal val recordBuf = ArrayList<Key>()
    internal var execDepth = 0
    internal var replayingDot = false
    internal var replayingVisual = false

    /** Set when a command failed (beep); stops running macros and `:normal`. */
    var failed = false
        internal set
    var lastError = ""
        internal set
    internal var beepCount = 0
    internal var undoSeqLast = 0

    /** Shown message of the last command, if any (not an error). */
    var lastMessage = ""
        internal set
    internal var keepCurswant = false
    internal var nestedDirty = false
    internal val mt = MotionState()
    internal var joinedCache: JoinedText? = null
    internal var enumCache: EnumCache? = null
    internal var chainCache: ChainCache? = null
    internal var quoteCache: QuoteIndex? = null
    internal var wrappedSearch = false
    internal var wordStartCol = 0

    init {
        shared.hostRef = host
        // the previous context mark starts out at the first line (and can get lost when that line is deleted)
        marks['\''] = Mark(0, 0)
    }

    // =========================================================================================================
    // Public API
    // =========================================================================================================

    /** Types [keys] given in Vim notation (`dw`, `ciwfoo<Esc>`, `<C-v>jlx`). */
    fun feedKeys(keys: String) { for (k in Keys.parse(keys)) handleKey(k) }

    fun feedKeys(keys: List<Key>) { for (k in keys) handleKey(k) }

    /** Processes one key press typed by the user. */
    fun handleKey(k: Key) {
        failed = false
        beginKey()
        processKey(k)
        if (interrupted) settleAfterInterrupt()
    }

    /**
     * A command that was cut off can leave the engine in the middle of something (a macro stopped between `i` and
     * Esc, a half-typed command). Like Vim after CTRL-C, the engine goes back to Normal mode with nothing pending.
     */
    private fun settleAfterInterrupt() {
        val msg = lastError
        val saved = hasDeadline
        hasDeadline = false; interrupted = false
        try {
            if (mode.isInsert) { insertCount = 1; insertPendingKey = null; processKey(Key.ESC) }
            if (mode == Mode.CMDLINE || mode.isVisual || pending.isNotEmpty() || opPending) cancelPending()
            ctrlOMode = null
            closeUndoStep()
        } finally {
            hasDeadline = saved; interrupted = true
            lastError = msg; failed = true
        }
    }

    /** Places the cursor (0-based line and UTF-16 column), e.g. after a mouse click. */
    fun setCursor(line: Int, col: Int) {
        this.line = line.coerceIn(0, buffer.lineCount - 1)
        this.col = col.coerceAtLeast(0)
        clampCursor()
        updateCurswant()
    }

    /**
     * Tells the engine that the buffer was changed by someone else (IDE undo, refactoring, another editor).
     * The engine's own undo history no longer applies and is dropped; the cursor is taken from the host.
     */
    fun onExternalChange(line: Int, col: Int) {
        undoStack.clear(); redoStack.clear(); undoOpen = null
        uLine = -1
        dropTextCaches()
        changeTick++
        if (mode.isVisual) { visualLine = visualLine.coerceIn(0, buffer.lineCount - 1); visualCol = minOf(visualCol, buffer.lineLength(visualLine)) }
        this.line = line.coerceIn(0, buffer.lineCount - 1)
        this.col = col.coerceAtLeast(0)
        clampCursor()
        updateCurswant()
    }

    /** Called when the editor of this engine goes away: nothing shared may keep a reference to its host. */
    fun dispose() {
        if (shared.hostRef === host) shared.hostRef = NullHost
        dropTextCaches()
        undoStack.clear(); redoStack.clear(); undoOpen = null
    }

    /** Leaves Visual, pending-operator and command-line state and returns to Normal mode (Insert mode is kept). */
    fun cancelPending() {
        pending.clear(); opPending = false; insertPendingKey = null; cmdPendingKey = null
        if (mode == Mode.CMDLINE) { cmdCallback = null; mode = if (cmdPrevMode.isInsert) cmdPrevMode else Mode.NORMAL }
        if (mode.isVisual) exitVisual()
        clampCursor()
    }

    /** Starts characterwise Visual mode from [anchorLine]/[anchorCol] to the cursor (mouse selection). */
    fun selectFrom(anchorLine: Int, anchorCol: Int) {
        if (mode.isInsert || mode == Mode.CMDLINE) return
        mode = Mode.VISUAL
        visualLine = anchorLine.coerceIn(0, buffer.lineCount - 1)
        visualCol = minOf(anchorCol, buffer.lineLength(visualLine))
    }

    /** Applies `:set` arguments. Throws [VimError] on invalid ones. */
    fun setOption(arg: String) { options.set(arg) }

    /** True when the engine waits for more keys of an unfinished command. */
    val hasPendingKeys: Boolean get() = pending.isNotEmpty() || insertPendingKey != null || cmdPendingKey != null

    /** Text of pending command keys, for a "showcmd" display. */
    val pendingText: String get() = pending.joinToString("") { it.toString() }

    val isRecording: Boolean get() = recording != null
    val recordingRegister: Char? get() = recording

    /** In command-line mode: the type character (`:`, `/`, `?`) and the text typed so far. */
    val commandLineType: Char get() = cmdType
    val commandLineText: String get() = cmdText.toString()
    val commandLineCursor: Int get() = cmdPos

    /** Current search pattern for highlighting, when 'hlsearch' is on and not suspended by `:noh`. */
    val highlightPattern: String? get() = if (options.hlsearch && shared.hlActive) shared.lastSearchPattern else null

    /** Vim's `mode(1)`-like string; blockwise Visual is "b". */
    fun modeString(): String = when (mode) {
        Mode.NORMAL -> when {
            opPending -> "no" + (if (opForced == 0.toChar()) "" else if (opForced == '\u0016') "\u0016" else opForced.toString())
            ctrlOMode == Mode.INSERT -> "niI"
            ctrlOMode == Mode.REPLACE -> if (ctrlOVReplace) "niV" else "niR"
            else -> "n"
        }
        Mode.INSERT -> "i"
        Mode.REPLACE -> if (insVReplace) "Rv" else "R"
        Mode.VISUAL -> if (selectMode) "s" else if (selectRestart > 0) "vs" else "v"
        Mode.VISUAL_LINE -> if (selectMode) "S" else if (selectRestart > 0) "Vs" else "V"
        Mode.VISUAL_BLOCK -> if (selectMode) "B" else if (selectRestart > 0) "bs" else "b"
        Mode.CMDLINE -> "c"
    }

    /** Human readable mode line, like Vim's 'showmode'. */
    fun modeLabel(): String = when (mode) {
        Mode.NORMAL -> if (ctrlOMode != null) "(insert)" else "NORMAL"
        Mode.INSERT -> "INSERT"
        Mode.REPLACE -> "REPLACE"
        Mode.VISUAL -> if (selectMode) "SELECT" else "VISUAL"
        Mode.VISUAL_LINE -> if (selectMode) "SELECT LINE" else "VISUAL LINE"
        Mode.VISUAL_BLOCK -> if (selectMode) "SELECT BLOCK" else "VISUAL BLOCK"
        Mode.CMDLINE -> "COMMAND"
    }

    fun snapshot(): Snapshot {
        fun pos1(l: Int, c: Int): Pair<Int, Int> {
            val ln = l.coerceIn(0, buffer.lineCount - 1)
            return Pair(ln + 1, TextUtil.charIndex(buffer.line(ln), c) + 1)
        }
        val ms = LinkedHashMap<String, Pair<Int, Int>>()
        // Vim reports a mark column beyond the end of the line as the last character, one exactly at the end as "after it".
        // like getcharpos(): the character index of a byte column, which may be stale
        fun markPos(l: Int, byteCol: Int): Pair<Int, Int> {
            val t = buffer.line(l.coerceIn(0, buffer.lineCount - 1))
            if (t.isEmpty()) return Pair(l + 1, 1)
            var count = 0
            var b = 0
            var i = 0
            while (i < t.length && b <= byteCol) {
                var cp = t.codePointAt(i)
                b += TextUtil.utf8Len(cp); i += Character.charCount(cp)
                while (i < t.length) { // composing characters belong to the character
                    cp = t.codePointAt(i)
                    if (!TextUtil.isComposing(cp)) break
                    b += TextUtil.utf8Len(cp); i += Character.charCount(cp)
                }
                count++
            }
            if (i >= t.length && byteCol != 0 && b == byteCol) count++
            return Pair(l + 1, maxOf(1, count))
        }
        for ((k, v) in marks) {
            if (k in 'a'..'z' || k in "[]^.'") {
                if (v.line < buffer.lineCount) ms[k.toString()] = markPos(v.line, v.col)
            }
        }
        if (lastVisualMode != null) {
            var a = Pos(lastVisualStart.line, lastVisualStart.col); var b = Pos(lastVisualEnd.line, lastVisualEnd.col)
            if (b < a) { val t = a; a = b; b = t }
            if (lastVisualMode == Mode.VISUAL_LINE) { a = Pos(a.line, 0); b = Pos(b.line, MAXCOL) }
            ms["<"] = markPos(a.line, a.col); ms[">"] = markPos(b.line, b.col)
        }
        val vis = mode.isVisual
        return Snapshot(
            mode = modeString(),
            cursor = pos1(line, col),
            curswant = if (curswant == MAXCOL) -1 else curswant + 1,
            registers = registers.snapshot(),
            marks = ms,
            visualStart = if (vis) pos1(visualLine, visualCol) else null,
            visualEnd = if (vis) pos1(line, col) else null,
            cmdline = if (mode == Mode.CMDLINE) cmdType + cmdText.toString() else null,
            topline = viewport.topLine + 1,
            error = lastError,
            beep = beepCount > 0,
            searchForward = if (shared.lastSearchPattern != null) shared.lastSearchForward else null,
            charSearch = if (shared.lastFindChar != 0) Triple(String(Character.toChars(shared.lastFindChar)), shared.lastFindForward, shared.lastFindTill) else null,
            undoSeqCur = undoStack.lastOrNull { it.changes.isNotEmpty() || it.keepEmpty }?.seq ?: 0,
            undoSeqLast = undoSeqLast,
            jumps = jumpList.map { pos1(it.line, markCol(it)) },
            jumpIdx = jumpIdx,
            changes = changeList.map { pos1(it.line, markCol(it)) },
            changeIdx = changeIdx,
        )
    }

    // =========================================================================================================
    // Key dispatch
    // =========================================================================================================

    internal fun processKey(k: Key) {
        if (recording != null && execDepth == 0) recordBuf.add(k)
        try {
            when {
                mode == Mode.CMDLINE -> cmdlineKey(k)
                mode.isInsert -> insertKey(k)
                else -> normalKey(k)
            }
        } catch (e: VimError) {
            emsg(e.msg)
            resetPending()
        } catch (e: Beep) {
            resetPending()
            beep()
        } catch (e: Cancel) {
            resetPending()
        } catch (e: StackOverflowError) {
            // java.util.regex recurses for every repetition of a group: a long match can use up the stack
            emsg("E363: Pattern uses more memory than 'maxmempattern'")
            resetPending()
        }
        afterKey()
    }

    private fun resetPending() {
        pending.clear(); opPending = false; insertPendingKey = null; cmdPendingKey = null
    }

    private fun afterKey() {
        if (buffer.lineCount == 0) return
        if (line >= buffer.lineCount) line = buffer.lineCount - 1
        if (line < 0) line = 0
        if (!mode.isInsert && mode != Mode.CMDLINE && pending.isEmpty()) {
            val back = ctrlOMode
            if (back != null && ctrlOFresh) {
                ctrlOFresh = false // the CTRL-O key itself: wait for the command
            } else if (back != null && mode == Mode.NORMAL && cmdCallback == null) {
                ctrlOMode = null
                resumeInsertAfterCtrlO(back)
            } else if (undoGroupDepth == 0) closeUndoStep()
            // Vim's checkpcmark(): a "jump" that ended where it started does not change the previous context mark
            val prev = prevPcMark
            if (prev != null) {
                val pc = marks['\'']
                if (pc == null || (pc.line == line && pc.col == byteColAt(line, col))) {
                    if (prev.line <= lastLine) setMarkRaw('\'', prev.line, prev.col)
                }
                prevPcMark = null // it has been checked
            }
            // CTRL-O in Select mode: back to Select mode after one Visual mode command
            if (!mode.isVisual) { selectRestart = 0; selectMode = false }
            else if (selectRestart == 2) selectRestart = 1
            else if (selectRestart == 1) { selectRestart = 0; selectMode = true }
        }
        clampCursor()
        scrollToCursor()
    }

    /** Runs keys as if typed, stopping at the first failed command (macros, `:normal`). Returns false if stopped. */
    internal fun executeKeys(keys: List<Key>): Boolean {
        if (execDepth > 200) throw VimError("E132: Function call depth is higher than 'maxfuncdepth'")
        execDepth++
        try {
            for (k in keys) {
                checkTime()
                processKey(k)
                if (failed) return false
            }
        } finally { execDepth-- }
        return true
    }

    // ---- time budget and interruption --------------------------------------------------------------------------------
    //
    // Nothing the engine does for one key may run for ever. Every loop that can run long (macros, counts, `:g`, `:s`,
    // searching, formatting, regular expression matching) calls [checkTime], which ends the key with an error message
    // when the time budget is used up or the host reports an interrupt (CTRL-C / Esc typed while the command runs).
    // Once that happened every further [checkTime] of the same key fails at once, so nested commands (a macro inside
    // `:g` inside `:normal`) unwind quickly. What was changed up to then stays and is one undo step.

    /** Milliseconds one key may take; 0 means no limit. The host sets this once. */
    var timeBudgetMs = 0L
    internal var hasDeadline = false
    internal var deadlineNs = 0L
    private var lastHostPollNs = 0L
    private var keyStartNs = 0L
    private var budgetCounter = 0

    /** True when the running key was cut off (time budget or interrupt). Reset when the next key starts. */
    var interrupted = false
        internal set
    internal var interruptMsg = ""

    /** Starts the time budget of one typed key. */
    private fun beginKey() {
        shared.hostRef = host // registers and the clipboard belong to the editor whose key is handled
        interrupted = false
        keyStartNs = System.nanoTime()
        val b = timeBudgetMs
        if (b > 0) { hasDeadline = true; deadlineNs = keyStartNs + b * 1_000_000L } else hasDeadline = false
    }

    /** Starts the time budget anew; [handleKey] does this for every key. */
    fun resetTimeBudget() { beginKey() }

    /** Ends the running key when it has to stop. Costs one clock read: call it once per line or step, not per character. */
    internal fun checkTime() {
        if (interrupted) throw VimError(interruptMsg)
        val now = System.nanoTime()
        if (hasDeadline && now - deadlineNs > 0) {
            interrupted = true
            interruptMsg = "Interrupted: the command took longer than $timeBudgetMs ms (changes made so far are kept; u undoes them)"
            throw VimError(interruptMsg)
        }
        // Only a command that already runs noticeably long is interrupted: keys typed ahead of a quick command (a
        // second Esc right after the first) are not a request to stop it.
        if (now - keyStartNs > INTERRUPT_AFTER_NS && now - lastHostPollNs > 20_000_000L) {
            lastHostPollNs = now
            if (host.interruptRequested()) { interrupted = true; interruptMsg = "Interrupted"; throw VimError(interruptMsg) }
        }
    }

    /** [checkTime] for tight loops: looks at the clock every 64th call. */
    internal fun tick() { if ((++budgetCounter and 0x3f) == 0 || interrupted) checkTime() }

    /**
     * Runs [block] with a time limit of its own (at most [ms]; nothing when the engine has no time budget). Returns
     * null when the limit cut it off; the key itself goes on.
     */
    internal inline fun <T> withTimeLimit(ms: Long, block: () -> T): T? {
        if (!hasDeadline || interrupted) return block()
        val saved = deadlineNs
        val own = System.nanoTime() + ms * 1_000_000L
        if (own - saved >= 0) return block()
        deadlineNs = own
        try { return block() } catch (e: VimError) {
            if (!interrupted) throw e
            // only the inner limit was hit (the key's own deadline is later): the key continues
            if (System.nanoTime() - saved < 0 && interruptMsg != "Interrupted") { interrupted = false; return null }
            throw e
        } finally { deadlineNs = saved }
    }

    private var bulkDepth = 0

    /** Runs [block]; when [big] says that it makes many changes, inside the host's bulk mode (see [Host.bulkEdit]). */
    internal fun bulk(big: Boolean, block: () -> Unit) {
        if (!big || bulkDepth > 0) { block(); return }
        bulkDepth++
        try { host.bulkEdit(block) } finally { bulkDepth-- }
    }

    /** Refuses to build a text of [chars] characters that cannot be held in memory (`999999999p`). */
    internal fun checkSize(chars: Long) {
        if (chars > MAX_TEXT) throw VimError("E342: Out of memory!  (allocating $chars bytes)")
    }

    /** A CharSequence over [text] for regular expression matching that honours the time budget. */
    internal fun guarded(text: CharSequence): CharSequence = if (hasDeadline || host !== NullHost) GuardedText(text, this) else text

    private var lineMatcher: java.util.regex.Matcher? = null
    private var lineMatcherRe: VimRegex? = null
    private var lineGuard: GuardedText? = null

    /**
     * A matcher of [re] on [text] for immediate use: the same Matcher object is handed out again by the next call, so
     * the caller must be done with it before anything else can search.
     */
    internal fun quickMatcher(re: VimRegex, text: CharSequence): java.util.regex.Matcher {
        var input = text
        if (hasDeadline || host !== NullHost) {
            val g = lineGuard ?: GuardedText(text, this).also { lineGuard = it }
            g.text = text
            input = g
        }
        val m = lineMatcher
        if (m != null && lineMatcherRe === re) return m.reset(input)
        return re.pattern.matcher(input).also { lineMatcher = it; lineMatcherRe = re }
    }

    // =========================================================================================================
    // Messages
    // =========================================================================================================

    internal fun emsg(msg: String) {
        lastError = msg
        failed = true
        host.message(msg, true)
    }

    internal fun beep() {
        failed = true
        beepCount++
        host.bell()
    }

    /** Rings the bell without failing the running macro (e.g. Esc in Normal mode). */
    internal fun softBeep() {
        beepCount++
        host.bell()
    }

    fun resetBeep() { beepCount = 0 }

    /** Sets a register from outside (tests, host integration). [type] is "v", "V" or "b"/"b<width>". */
    fun setRegister(name: Char, text: List<String>, type: String = "v") {
        val t = when { type.startsWith("V") -> RegType.LINE; type.startsWith("b") -> RegType.BLOCK; else -> RegType.CHAR }
        var width = 0
        if (t == RegType.BLOCK) width = type.substring(1).toIntOrNull() ?: (text.maxOfOrNull { TextUtil.displayWidth(it, ts) } ?: 0)
        val r = Register(text, t, width)
        when (name) {
            '/' -> { val p = text.joinToString("\n"); shared.lastSearchPattern = p; registers.lastSearch = p }
            '"' -> registers.put('"', r)
            else -> registers.put(name, r, pointUnnamed = false)
        }
    }

    /** Sets a mark from outside: 1-based line and character column, as in a gold case. */
    fun presetMark(name: Char, line1: Int, charCol1: Int) {
        val l = (line1 - 1).coerceIn(0, lastLine)
        val t = buffer.line(l)
        var c = 0
        var n = charCol1 - 1
        while (n > 0 && c < t.length) { c += TextUtil.charLen(t, c); n-- }
        when (name) {
            '<' -> { lastVisualStart = newMark(l, c); if (lastVisualMode == null) { lastVisualMode = Mode.VISUAL; lastVisualEnd = newMark(l, c) } }
            '>' -> { lastVisualEnd = newMark(l, c); if (lastVisualMode == null) { lastVisualMode = Mode.VISUAL; lastVisualStart = newMark(l, c) } }
            else -> setMark(name, l, c)
        }
    }

    internal fun message(msg: String) {
        lastMessage = msg
        host.message(msg, false)
    }

    // =========================================================================================================
    // Cursor helpers
    // =========================================================================================================

    internal fun lineText(l: Int): String = buffer.line(l)
    internal fun curText(): String = buffer.line(line)
    internal val lastLine: Int get() = buffer.lineCount - 1
    /** 'tabstop', or a handle for 'vartabstop': only to be passed to the [TextUtil] column functions. */
    internal val ts: Int get() = options.tabs

    /** Largest valid cursor column in line text [t] for the current mode. */
    internal fun maxCol(t: String): Int {
        if (t.isEmpty()) return 0
        return when {
            mode.isInsert || options.veOnemore -> t.length
            mode.isVisual && options.selection != "old" -> t.length
            mode == Mode.CMDLINE && cmdPrevMode.isInsert -> t.length
            else -> TextUtil.prevCol(t, t.length)
        }
    }

    internal fun clampCursor() {
        if (line > lastLine) line = lastLine
        if (line < 0) line = 0
        val t = curText()
        val m = maxCol(t)
        if (col > m) col = m
        if (col < 0) col = 0
        if (col > 0 && col < t.length && Character.isLowSurrogate(t[col]) && Character.isHighSurrogate(t[col - 1])) col--
    }

    internal fun cursorVcol(): Int {
        val t = curText()
        val v = TextUtil.vcol(t, col, ts)
        if (col < t.length && t[col] == '\t' && !mode.isInsert && !options.list) return v + TextUtil.tabPad(v, ts) - 1
        return v
    }

    internal fun updateCurswant() { curswant = cursorVcol() }

    /** Moves the cursor column of the current line to the wanted display column. */
    internal fun applyCurswant() {
        val t = curText()
        if (curswant == MAXCOL) { col = maxCol(t); if (!mode.isInsert && t.isNotEmpty() && col == t.length && !options.veOnemore) col = TextUtil.prevCol(t, col); return }
        col = minOf(TextUtil.colAtVcol(t, curswant, ts), maxCol(t))
    }

    internal fun firstNonBlankCol(l: Int): Int {
        val t = lineText(l)
        val c = TextUtil.firstNonBlank(t)
        return if (c >= t.length && t.isNotEmpty()) maxOf(0, t.length - 1).let { if (mode.isInsert) t.length else it } else c
    }

    internal fun gotoFirstNonBlank() { col = firstNonBlankCol(line) }

    // =========================================================================================================
    // Buffer modification (all changes go through here: undo, marks, change tick)
    // =========================================================================================================

    /** Makes sure an undo step is open, like Vim's u_save() before a change. */
    private fun openUndoStep(): UndoStep {
        var step = undoOpen
        if (step == null) {
            step = UndoStep(Pos(line, col))
            step.namedMarks = namedMarksNow()
            step.visual = visualNow()
            step.seq = ++undoSeqLast
            undoOpen = step
            undoStack.add(step)
            redoStack.clear()
            val ul = options.get("undolevels") as Int
            if (ul >= 0 && undoStack.size > maxOf(ul, 1)) undoStack.removeAt(0)
        }
        return step
    }

    /** The current line was saved for undo; even when it does not change in the end this is one undo step. */
    internal fun saveForUndo() { if (!applyingUndo) openUndoStep().keepEmpty = true }

    /** Drops what was derived from the text of the buffer (joined lines for multi-line patterns and the like). */
    private fun dropTextCaches() { joinedCache = null; enumCache = null; quoteCache = null; chainCache = null; lineGuard?.text = "" }

    private fun record(sl: Int, sc: Int, el: Int, ec: Int, text: String, top: Int, wholeLines: Boolean) {
        changeTick++
        dropTextCaches()
        if (applyingUndo) return
        val step = openUndoStep()
        // 'U' bookkeeping
        if (sl == el && text.indexOf('\n') < 0) {
            // Vim's u_saveline(): the line as it was before the first of a series of changes to it, for "U"
            if (uLine != sl && uSuppress == 0) { uLine = sl; uLineText = buffer.line(sl); uCol = if (line == sl) col else 0 }
        }
        step.changes.add(Change(sl, sc, buffer.text(sl, sc, el, ec), text, top, wholeLines))
    }

    /**
     * Writes a change that [record] has just noted. A host can refuse it (a read-only document): then the note is
     * taken back, so that undo never "restores" something that was not changed.
     */
    private fun write(sl: Int, sc: Int, el: Int, ec: Int, text: String) {
        try { buffer.replace(sl, sc, el, ec, text) } catch (e: RuntimeException) {
            if (!applyingUndo) undoOpen?.changes?.let { if (it.isNotEmpty()) it.removeAt(it.size - 1) }
            throw e
        }
    }

    /** Calls [f] for every position the engine tracks through edits (marks, Visual marks, jump and change list). */
    internal inline fun forEachMark(f: (Mark) -> Unit) {
        for (m in marks.values) f(m)
        for (m in jumpList) f(m)
        for (m in changeList) f(m)
        f(lastVisualStart); f(lastVisualEnd)
        lastInsertPos?.let { f(it) }
        prevPcMark?.let { f(it) }
    }

    private fun shiftMarks(fromLine: Int, delta: Int) {
        if (delta == 0) return
        forEachMark { m -> if (m.line >= fromLine) m.line += delta }
        globalMarks?.let { g -> for (set in g) set.shift(fromLine, delta) }
    }

    /** UTF-8 byte offset of UTF-16 column [c] in line [l]. */
    internal fun byteColAt(l: Int, c: Int): Int =
        if (c >= MAXCOL / 2 || buffer.lineCount == 0) c else TextUtil.byteCol(buffer.line(l.coerceIn(0, buffer.lineCount - 1)), c)

    /** A mark at line [l], UTF-16 column [c]. */
    internal fun newMark(l: Int, c: Int): Mark = Mark(l, byteColAt(l, c))

    /** UTF-16 column of a mark in the current text of its line; larger than the line length when it points beyond it. */
    internal fun markCol(m: Mark): Int =
        if (m.col >= MAXCOL / 2) m.col else TextUtil.colOfByte(buffer.line(m.line.coerceIn(0, buffer.lineCount - 1)), m.col)

    /**
     * Replaces a character range; [text] may contain line breaks.
     * [markMode] says what happens to marks when the number of lines changes: MARKS_PLAIN keeps them on the first
     * changed line, MARKS_JOIN is a characterwise delete over several lines (marks on fully deleted lines go away,
     * marks on the last line follow its text to the first line), MARKS_SPLIT is a line break typed in a line
     * (marks behind the break follow the text to the new line).
     */
    internal fun replaceText(sl: Int, sc: Int, el: Int, ec: Int, text: String, markMode: Int = MARKS_PLAIN) {
        if (sl == el && sc == ec && text.isEmpty()) return
        record(sl, sc, el, ec, text, sl, false)
        val scBytes = if (markMode == MARKS_JOIN) byteColAt(sl, sc) else 0
        val ecBytes = if (markMode == MARKS_SPLIT) byteColAt(el, ec) else 0
        val oldLong = if (sl == el && buffer.lineLength(sl) >= TextUtil.LONG_LINE) buffer.line(sl) else null
        write(sl, sc, el, ec, text)
        if (oldLong != null) TextUtil.noteEdit(oldLong, buffer.line(sl), text)
        var nl = 0
        var p = text.indexOf('\n')
        while (p >= 0) { nl++; p = text.indexOf('\n', p + 1) }
        val newEnd = sl + nl
        if (newEnd != el) {
            if (newEnd < el) {
                if (markMode == MARKS_JOIN) {
                    if (el > sl + 1) {
                        val it = marks.entries.iterator()
                        while (it.hasNext()) { val e = it.next(); if (e.value.line in (sl + 1) until el && (e.key in 'a'..'z' || e.key in 'A'..'Z')) it.remove() }
                    }
                    forEachMark { m -> if (m.line in (sl + 1)..el) { m.line = sl; if (m.col < MAXCOL / 2) m.col += scBytes } }
                } else forEachMark { m -> if (m.line in (newEnd + 1)..el) m.line = newEnd }
                globalMarks?.let { g -> for (set in g) set.kill(newEnd + 1, el) }
            }
            shiftMarks(el + 1, newEnd - el)
            if (newEnd > el && markMode == MARKS_SPLIT && sl == el) {
                val tail = TextUtil.byteCol(text, text.length) - TextUtil.byteCol(text, text.lastIndexOf('\n') + 1)
                forEachMark { m -> if (m.line == sl && m.col >= ecBytes && m.col < MAXCOL / 2) { m.line = newEnd; m.col = m.col - ecBytes + tail } }
            }
        }
    }

    internal fun insertText(l: Int, c: Int, text: String) = replaceText(l, c, l, c, text)
    internal fun deleteText(sl: Int, sc: Int, el: Int, ec: Int, markMode: Int = MARKS_PLAIN) = replaceText(sl, sc, el, ec, "", markMode)

    internal fun setLine(l: Int, text: String) {
        val old = buffer.line(l)
        if (old == text) return
        setLineRange(l, 0, old.length, text)
    }

    /**
     * Replaces columns [from] until [to] of line [l] with [seg]; the same as [setLine] with the rest of the line kept,
     * without building or comparing the whole line.
     */
    internal fun setLineRange(l: Int, from: Int, to: Int, seg: String) {
        val old = buffer.line(l)
        // Narrow the change to the differing middle part: cheaper for hosts and undo.
        var p = 0
        val max = minOf(to - from, seg.length)
        while (p < max && old[from + p] == seg[p]) p++
        var s = 0
        while (s < max - p && old[to - 1 - s] == seg[seg.length - 1 - s]) s++
        if (from + p > 0 && Character.isLowSurrogate(old.getOrElse(from + p) { ' ' })) {
            if (p > 0) p-- else { replaceText(l, from - 1, l, to - s, old.substring(from - 1, from) + seg.substring(0, seg.length - s)); return }
        }
        replaceText(l, from + p, l, to - s, seg.substring(p, seg.length - s))
    }

    /** Deletes whole lines [first]..[last] (inclusive). A buffer never gets empty: one empty line remains. */
    internal fun deleteLines(first: Int, last: Int) {
        val n = buffer.lineCount
        val count = last - first + 1
        if (last < n - 1) {
            record(first, 0, last + 1, 0, "", first, true)
            write(first, 0, last + 1, 0, "")
        } else if (first > 0) {
            val pl = buffer.lineLength(first - 1)
            record(first - 1, pl, last, buffer.lineLength(last), "", first, true)
            write(first - 1, pl, last, buffer.lineLength(last), "")
        } else {
            record(0, 0, last, buffer.lineLength(last), "", 0, true)
            write(0, 0, last, buffer.lineLength(last), "")
        }
        val it = marks.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.value.line in first..last && (e.key in 'a'..'z' || e.key in 'A'..'Z' || e.key == '^' || e.key == '.' || e.key == '\'')) it.remove()
        }
        lastInsertPos?.let { if (it.line in first..last) lastInsertPos = null }
        prevPcMark?.let { if (it.line in first..last) prevPcMark = null }
        // Vim's mark_adjust: other positions in the deleted lines move to the line that takes their place
        forEachMark { m -> if (m.line > last) m.line -= count else if (m.line >= first) m.line = first }
        globalMarks?.let { g -> for (set in g) { set.kill(first, last); set.shift(last + 1, -count) } }
    }

    /** Inserts [lines] as whole lines before line index [at] (which may be lineCount to append). */
    internal fun insertLines(at: Int, lines: List<String>) {
        if (lines.isEmpty()) return
        val n = buffer.lineCount
        val joined = lines.joinToString("\n")
        if (at < n) {
            record(at, 0, at, 0, joined + "\n", at, true)
            write(at, 0, at, 0, joined + "\n")
        } else {
            val pl = buffer.lineLength(n - 1)
            record(n - 1, pl, n - 1, pl, "\n" + joined, at, true)
            write(n - 1, pl, n - 1, pl, "\n" + joined)
        }
        shiftMarks(at, lines.size)
    }

    // =========================================================================================================
    // Undo
    // =========================================================================================================

    internal fun closeUndoStep() {
        val s = undoOpen ?: return
        undoOpen = null
        if (s.changes.isEmpty() && !s.keepEmpty) { undoStack.remove(s); if (s.seq == undoSeqLast) undoSeqLast-- }
    }

    private fun endOf(l: Int, c: Int, text: String): Pos {
        val last = text.lastIndexOf('\n')
        if (last < 0) return Pos(l, c + text.length)
        var nl = 0
        for (ch in text) if (ch == '\n') nl++
        return Pos(l + nl, text.length - last - 1)
    }

    private fun applyRaw(ch: Change, remove: String, insert: String) {
        val l = ch.line; val c = ch.col
        val e = endOf(l, c, remove)
        val oldLong = if (e.line == l && buffer.lineLength(l) >= TextUtil.LONG_LINE) buffer.line(l) else null
        buffer.replace(l, c, e.line, e.col, insert)
        if (oldLong != null) TextUtil.noteEdit(oldLong, buffer.line(l), insert)
        val ne = endOf(l, c, insert)
        if (ne.line != e.line) {
            // like Vim's undo: named marks in lines whose number changes are dropped (the undo entry may bring them back)
            val first = if (ch.wholeLines) ch.top else l
            val last = if (ch.wholeLines) ch.top + (e.line - l) - 1 else e.line
            val it = marks.entries.iterator()
            while (it.hasNext()) { val m = it.next(); if (m.value.line in first..last && (m.key in 'a'..'z' || m.key == '\'')) it.remove() }
            prevPcMark?.let { if (it.line in first..last) prevPcMark = null }
            shiftMarks(e.line + 1, ne.line - e.line)
        }
        changeTick++
        dropTextCaches()
    }

    private fun countNl(s: String): Int { var n = 0; for (ch in s) if (ch == '\n') n++; return n }

    /**
     * Applies an undo step backwards ([undo]) or forwards and places the cursor like Vim's u_undoredo(): on the
     * position saved with the step when that is inside the changed text, else on the first line that changed.
     */
    private fun undoRedoStep(step: UndoStep, undo: Boolean) = bulk(step.changes.size >= BULK_MIN) { undoRedoStepInner(step, undo) }

    private fun undoRedoStepInner(step: UndoStep, undo: Boolean) {
        val saved = step.cursorBefore
        setPcMark() // undo and redo are jumps
        val curNamed = namedMarksNow(); val curVisual = visualNow()
        var newLine = line
        var newlnum = Int.MAX_VALUE
        var opStart = lastLine; var opEnd = -1
        val n = step.changes.size
        applyingUndo = true
        try {
            for (k in 0 until n) {
                val ch = step.changes[if (undo) n - 1 - k else k]
                val remove = if (undo) ch.new else ch.old
                val insert = if (undo) ch.old else ch.new
                val nlR = countNl(remove); val nlI = countNl(insert)
                val top: Int; val oldSize: Int; val newSize: Int
                if (ch.wholeLines) { top = ch.top; oldSize = nlR; newSize = nlI } else { top = ch.line; oldSize = nlR + 1; newSize = nlI + 1 }
                val inBlock = saved.line >= top - 1 && saved.line <= top + newSize
                var oldLines: Array<String>? = null
                val cmp = minOf(oldSize, newSize)
                if (!inBlock && top - 1 < newlnum && cmp > 0 && top + cmp <= buffer.lineCount) oldLines = Array(cmp) { buffer.line(top + it) }
                applyRaw(ch, remove, insert)
                if (top < opStart) opStart = top
                val e = if (newSize == 0) top else top + newSize - 1
                if (e > opEnd) opEnd = e
                if (inBlock) { newLine = saved.line; newlnum = -1 }
                else if (top - 1 < newlnum) {
                    var i = 0
                    if (oldLines != null) while (i < cmp && top + i < buffer.lineCount && oldLines[i] == buffer.line(top + i)) i++
                    if (i == newSize && newlnum == Int.MAX_VALUE && k == n - 1) { newlnum = top - 1; newLine = top }
                    else if (i < newSize) { newlnum = top - 1 + i; newLine = top + i }
                }
            }
        } finally { applyingUndo = false }
        swapUndoMarks(step, curNamed, curVisual)
        if (n > 0) { setMark('[', opStart.coerceIn(0, lastLine), 0); setMark(']', opEnd.coerceIn(0, lastLine), 0) }
        if (n == 0) newLine = saved.line // the saved line did not change in the end
        line = newLine.coerceIn(0, lastLine)
        if (saved.line + 1 == line && line > 0) line--
        if (newLine > lastLine) { col = 0 }
        else if (saved.line == line) { col = saved.col; clampCursor() } else gotoFirstNonBlank()
        clampCursor()
        updateCurswant()
    }

    /** Undoes up to [count] steps; returns false when there were fewer (Vim then beeps). */
    internal fun undo(count: Int): Boolean {
        closeUndoStep()
        var done = 0
        bulk(minOf(count, undoStack.size) >= BULK_MIN / 4) {
            while (done < count && undoStack.isNotEmpty()) {
                val step = undoStack.removeAt(undoStack.size - 1)
                undoRedoStep(step, true)
                redoStack.add(step)
                done++
            }
        }
        if (done == 0) message("Already at oldest change")
        return done == count
    }

    internal fun redo(count: Int): Boolean {
        closeUndoStep()
        var done = 0
        bulk(minOf(count, redoStack.size) >= BULK_MIN / 4) {
            while (done < count && redoStack.isNotEmpty()) {
                val step = redoStack.removeAt(redoStack.size - 1)
                undoRedoStep(step, false)
                undoStack.add(step)
                done++
            }
        }
        if (done == 0) message("Already at newest change")
        return done == count
    }

    /** Runs [block] so that all its changes form one undo step together with the surrounding command. */
    internal inline fun <T> undoGroup(block: () -> T): T {
        undoGroupDepth++
        try { return block() } finally { undoGroupDepth-- }
    }

    // =========================================================================================================
    // Marks & jumps
    // =========================================================================================================

    /** Sets a mark at UTF-16 column [c]. */
    internal fun setMark(name: Char, l: Int, c: Int) = setMarkRaw(name, l, byteColAt(l, c))

    private fun setMarkRaw(name: Char, l: Int, byteCol: Int) {
        val m = marks[name]
        if (m == null) marks[name] = Mark(l, byteCol) else { m.line = l; m.col = byteCol }
    }

    internal fun lastVisualMarks(): Pair<Pos, Pos> {
        var sm = lastVisualStart; var em = lastVisualEnd
        if (em.line < sm.line || (em.line == sm.line && em.col < sm.col)) { val t = sm; sm = em; em = t }
        val n = buffer.lineCount
        var s = Pos(sm.line.coerceIn(0, n - 1), markCol(sm)); var e = Pos(em.line.coerceIn(0, n - 1), markCol(em))
        if (lastVisualMode == Mode.VISUAL_LINE) {
            s = Pos(s.line, 0); e = Pos(e.line, MAXCOL)
        }
        val sl = buffer.lineLength(s.line); val el = buffer.lineLength(e.line)
        return Pair(Pos(s.line, minOf(s.col, sl)), Pos(e.line, minOf(e.col, el)))
    }

    internal fun getMark(name: Char): Pos? {
        when (name) {
            '<', '>' -> {
                if (lastVisualMode == null) return null
                val (s, e) = lastVisualMarks()
                return if (name == '<') s else e
            }
            '`' -> return marks['\'']?.let { Pos(it.line, markCol(it)) }
            '"' -> return Pos(0, 0)
        }
        val m = marks[if (name in 'A'..'Z') name else name] ?: return null
        if (m.line >= buffer.lineCount) return null
        return Pos(m.line, markCol(m))
    }

    /** Remembers the current position as the previous context mark and in the jumplist. */
    internal fun setPcMark() {
        prevPcMark = marks['\'']?.let { Mark(it.line, it.col) }
        setMark('\'', line, col)
        val it = jumpList.iterator()
        while (it.hasNext()) if (it.next().line == line) it.remove()
        jumpList.add(newMark(line, col))
        if (jumpList.size > 100) jumpList.removeAt(0)
        jumpIdx = jumpList.size
    }

    internal fun recordChangePos(l: Int, c: Int) {
        setMark('.', l, c)
        val last = changeList.lastOrNull()
        if (last != null && last.line == l) { last.col = byteColAt(l, c) } else {
            changeList.add(newMark(l, c))
            if (changeList.size > 100) changeList.removeAt(0)
        }
        changeIdx = changeList.size
    }

    // =========================================================================================================
    // Scrolling
    // =========================================================================================================

    internal val winHeight: Int get() = maxOf(1, viewport.height)

    /** Screen rows line [l] occupies. */
    internal fun rowsOf(l: Int): Int {
        if (!options.wrap) return 1
        val w = viewport.width
        if (w <= 0) return 1
        val len = buffer.lineLength(l)
        if (len < w / 2) return 1
        val dw = TextUtil.displayWidth(buffer.line(l), ts)
        return maxOf(1, (dw + w - 1) / w)
    }

    /** Last line that is (at least partly) shown when [top] is the first line. */
    internal fun bottomLineFor(top: Int): Int {
        var rows = 0
        var l = top
        val h = winHeight
        val n = buffer.lineCount
        while (l < n) {
            rows += rowsOf(l)
            if (rows >= h) return if (rows > h && l > top) l - 1 else l
            l++
        }
        return n - 1
    }

    /** Top line that puts line [bottom] at the bottom of the window. */
    internal fun topLineForBottom(bottom: Int): Int {
        var rows = rowsOf(bottom)
        var l = bottom
        val h = winHeight
        while (l > 0) {
            val r = rowsOf(l - 1)
            if (rows + r > h) break
            rows += r
            l--
        }
        return l
    }

    internal fun setTop(top: Int) {
        val t = top.coerceIn(0, lastLine)
        if (viewport.topLine != t) viewport.topLine = t
    }

    internal fun centerTop(l: Int, above: Int): Int {
        var top = l
        var rows = 0
        while (top > 0 && rows + rowsOf(top - 1) <= above) { rows += rowsOf(top - 1); top-- }
        return top
    }

    /** Scrolls like Vim so that the cursor line is visible, honouring 'scrolloff'. */
    internal fun scrollToCursor() {
        val h = winHeight
        var top = viewport.topLine
        if (top > lastLine) top = lastLine
        if (top < 0) top = 0
        val so = minOf(options.scrolloff, (h - 1) / 2)
        if (line < top + so && top > 0) {
            val n = top + so - line
            if (line - so <= 0) top = 0
            else if (n >= h / 2 - 1 && n > 0 && h > 2) top = minOf(centerTop(line, (h - 1) / 2), maxOf(0, topLineForBottom(lastLine)))
            else top = maxOf(0, line - so)
        } else {
            val bottom = bottomLineFor(top)
            val target = minOf(line + so, lastLine)
            if (target > bottom) {
                val n = target - bottom
                val minimal = topLineForBottom(target)
                top = when {
                    n >= h + 2 -> minOf(centerTop(line, (h - 1) / 2), maxOf(0, topLineForBottom(lastLine)))
                    n >= h -> minOf(centerTop(line, h / 2), maxOf(0, topLineForBottom(lastLine)))
                    else -> minimal
                }
                if (top > line) top = line
            }
        }
        if (top != viewport.topLine) setTop(top)
    }
}
