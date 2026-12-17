package org.vimjet.engine

/**
 * The text the engine edits. Lines and columns are 0-based; columns are UTF-16 code unit offsets inside a line.
 * A buffer always has at least one (possibly empty) line. Implementations must make [line] and [replace]
 * cost proportional to the touched text, not to the size of the buffer.
 */
interface TextBuffer {
    val lineCount: Int

    /** Text of line [index] without its line terminator. */
    fun line(index: Int): String

    fun lineLength(index: Int): Int = line(index).length

    /**
     * Replaces the text from (startLine, startCol) up to but not including (endLine, endCol) with [text].
     * [text] may contain '\n' to create new lines. Removing the '\n' between two lines is expressed as a
     * range from the end of one line to column 0 of the next.
     */
    fun replace(startLine: Int, startCol: Int, endLine: Int, endCol: Int, text: String)

    /** Text of a range, lines joined with '\n'. */
    fun text(startLine: Int, startCol: Int, endLine: Int, endCol: Int): String {
        if (startLine == endLine) return line(startLine).substring(startCol, endCol)
        val sb = StringBuilder()
        sb.append(line(startLine), startCol, lineLength(startLine)).append('\n')
        for (i in startLine + 1 until endLine) sb.append(line(i)).append('\n')
        sb.append(line(endLine), 0, endCol)
        return sb.toString()
    }
}

/** The window showing the buffer. Lines are 0-based. */
interface Viewport {
    /** Number of text rows. */
    val height: Int

    /** Number of text columns. */
    val width: Int

    /** First buffer line shown. The engine sets it to scroll. */
    var topLine: Int
}

/** Everything else the engine needs from its surroundings. */
interface Host {
    /** `:w`. Returns false when saving failed. */
    fun save(): Boolean = true

    /** `:q`, `ZZ`, ... [force] is true for the `!` variants. */
    fun close(force: Boolean) {}

    fun message(text: String, isError: Boolean) {}
    fun bell() {}
    fun clipboardGet(): String? = null
    fun clipboardSet(text: String) {}

    /**
     * Asked every 20 milliseconds once a command has been running for 200 ms: true when the user wants to stop it
     * (CTRL-C or Esc typed in the meantime). Must be cheap.
     */
    fun interruptRequested(): Boolean = false

    /**
     * Runs [block], in which the engine is going to make many changes (a hundred or more: `:%s`, `:g`, an operator
     * over many lines, a macro with a count, undo of such a command). A host can switch its document to a bulk
     * update mode around it. The viewport must not be asked for anything that needs an up-to-date layout meanwhile.
     */
    fun bulkEdit(block: () -> Unit) = block()
}

object NullHost : Host

class SimpleViewport(override var height: Int = 23, override var width: Int = 80, override var topLine: Int = 0) : Viewport

/**
 * Plain list-of-lines buffer used by tests, the benchmark and the conformance runner.
 * The lines are kept in a gap buffer: inserting or deleting lines costs the distance to the previous change, so
 * commands that work their way through a file (`:g/pat/d`, formatting) do not move the whole line table every time.
 */
class InMemoryBuffer(initial: List<String> = listOf("")) : TextBuffer {
    private var a: Array<String?>
    private var gapStart: Int
    private var gapEnd: Int

    init {
        val src = if (initial.isEmpty()) listOf("") else initial
        a = arrayOfNulls(src.size + 16)
        for (i in src.indices) a[i] = src[i]
        gapStart = src.size; gapEnd = a.size
    }

    override val lineCount: Int get() = a.size - (gapEnd - gapStart)
    override fun line(index: Int): String {
        if (index < 0 || index >= lineCount) throw IndexOutOfBoundsException("line $index of $lineCount")
        return a[if (index < gapStart) index else index + (gapEnd - gapStart)]!!
    }
    override fun lineLength(index: Int): Int = line(index).length

    private fun moveGap(to: Int) {
        if (to < gapStart) {
            val n = gapStart - to
            System.arraycopy(a, to, a, gapEnd - n, n)
            gapStart = to; gapEnd -= n
        } else if (to > gapStart) {
            val n = to - gapStart
            System.arraycopy(a, gapEnd, a, gapStart, n)
            gapStart = to; gapEnd += n
        }
    }

    /** Replaces lines [from] until [to] (exclusive) with [with]. */
    private fun splice(from: Int, to: Int, with: List<String>) {
        val same = minOf(to - from, with.size)
        for (i in 0 until same) { val idx = from + i; a[if (idx < gapStart) idx else idx + (gapEnd - gapStart)] = with[i] }
        if (to - from == with.size) return
        moveGap(from + same)
        if (to - from > same) {
            // drop the rest: they are right behind the gap
            val n = to - from - same
            java.util.Arrays.fill(a, gapEnd, gapEnd + n, null)
            gapEnd += n
        } else {
            val n = with.size - same
            if (gapEnd - gapStart < n) {
                val count = lineCount
                val grown = arrayOfNulls<String>(maxOf(count + n + 16, a.size + a.size / 2))
                System.arraycopy(a, 0, grown, 0, gapStart)
                val tail = a.size - gapEnd
                System.arraycopy(a, gapEnd, grown, grown.size - tail, tail)
                gapEnd = grown.size - tail
                a = grown
            }
            for (i in 0 until n) a[gapStart + i] = with[same + i]
            gapStart += n
        }
    }

    override fun replace(startLine: Int, startCol: Int, endLine: Int, endCol: Int, text: String) {
        val first = line(startLine)
        val last = line(endLine)
        if (startLine == endLine && text.indexOf('\n') < 0) {
            a[if (startLine < gapStart) startLine else startLine + (gapEnd - gapStart)] = buildString(first.length - (endCol - startCol) + text.length) {
                append(first, 0, startCol); append(text); append(first, endCol, first.length)
            }
            return
        }
        val parts = text.split('\n')
        val n = parts.size
        val newLines = ArrayList<String>(n)
        if (n == 1) {
            newLines.add(first.substring(0, startCol) + text + last.substring(endCol))
        } else {
            newLines.add(first.substring(0, startCol) + parts[0])
            for (i in 1 until n - 1) newLines.add(parts[i])
            newLines.add(parts[n - 1] + last.substring(endCol))
        }
        splice(startLine, endLine + 1, newLines)
    }

    fun toList(): List<String> { val n = lineCount; val out = ArrayList<String>(n); for (i in 0 until n) out.add(line(i)); return out }
}

/** A register as seen from outside: the lines and the type (`v`, `V` or `b<width>`). */
data class RegisterSnapshot(val text: List<String>, val type: String)

/** Engine state after some keys, shaped like the `state` object of a conformance gold case (1-based positions). */
data class Snapshot(
    val mode: String,
    /** [line, column], 1-based, column counted in characters (code points). */
    val cursor: Pair<Int, Int>,
    /** 1-based wanted display column; -1 for "end of line". */
    val curswant: Int,
    val registers: Map<String, RegisterSnapshot>,
    val marks: Map<String, Pair<Int, Int>>,
    val visualStart: Pair<Int, Int>?,
    val visualEnd: Pair<Int, Int>?,
    val cmdline: String?,
    /** 1-based first visible line. */
    val topline: Int,
    val error: String,
    /** True when the bell rang at least once since the engine was created or [Engine.resetBeep] was called. */
    val beep: Boolean = false,
    /** All marks including `[ ] . ^ '` (the [marks] map holds the same data; kept for symmetry with gold "history"). */
    val searchForward: Boolean? = null,
    /** Last f/t/F/T: character, forward, until. */
    val charSearch: Triple<String, Boolean, Boolean>? = null,
    val undoSeqCur: Int = 0,
    val undoSeqLast: Int = 0,
    val jumps: List<Pair<Int, Int>> = emptyList(),
    val jumpIdx: Int = 0,
    val changes: List<Pair<Int, Int>> = emptyList(),
    val changeIdx: Int = 0,
)
