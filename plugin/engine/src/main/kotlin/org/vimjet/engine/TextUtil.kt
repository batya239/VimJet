package org.vimjet.engine

/** A buffer position, 0-based line and UTF-16 column. */
data class Pos(val line: Int, val col: Int) : Comparable<Pos> {
    override fun compareTo(other: Pos): Int = if (line != other.line) line.compareTo(other.line) else col.compareTo(other.col)
}

internal const val MAXCOL = Int.MAX_VALUE

internal object TextUtil {
    fun isBlank(c: Char) = c == ' ' || c == '\t'

    // ---- tab stops ------------------------------------------------------------------------------------------------------
    // A "ts" argument is the 'tabstop' value, or (negative) a handle for a 'vartabstop' list made by [vtsHandle].

    // The table has one small entry per distinct 'vartabstop' / 'varsofttabstop' value ever set in this process. Handles
    // are held by Options objects, so entries cannot be dropped; it stays tiny unless millions of different lists are set.
    private val vtsIds = java.util.concurrent.ConcurrentHashMap<List<Int>, Int>()
    private val vtsLists = java.util.concurrent.ConcurrentHashMap<Int, IntArray>()

    /** A handle to pass as "ts" for the tab stop widths [stops] ('vartabstop'). */
    fun vtsHandle(stops: IntArray): Int = vtsIds.computeIfAbsent(stops.toList()) { val id = -(vtsIds.size + 1); vtsLists[id] = stops.clone(); id }

    fun vtsStops(ts: Int): IntArray? = if (ts < 0) vtsLists[ts] else null

    /** Width of a Tab that starts at display column [v] (Vim's tabstop_padding()). */
    fun tabPad(v: Int, ts: Int): Int {
        if (ts > 0) return ts - v % ts
        val stops = vtsLists[ts] ?: return 8 - v % 8
        var tabcol = 0
        for (w in stops) { tabcol += w; if (tabcol > v) return tabcol - v }
        val last = stops[stops.size - 1]
        return last - (v - tabcol) % last
    }

    /** The display column where the tab stop interval holding column [v] starts (Vim's tabstop_start()). */
    fun tabStart(v: Int, ts: Int): Int {
        if (ts > 0) return v - v % ts
        val stops = vtsLists[ts] ?: return v - v % 8
        var tabcol = 0
        for (w in stops) { tabcol += w; if (tabcol > v) return tabcol - w }
        val last = stops[stops.size - 1]
        val excess = tabcol % last
        return v - (v - excess) % last
    }

    /** White space from display column [from] to [to]: as many Tabs as fit, then spaces (Vim's tabstop_fromto()). */
    fun fillTo(from: Int, to: Int, ts: Int): String {
        if (to <= from) return ""
        val sb = StringBuilder()
        var v = from
        while (true) {
            val pad = tabPad(v, ts)
            if (v + pad > to) break
            sb.append('\t'); v += pad
        }
        while (v < to) { sb.append(' '); v++ }
        return sb.toString()
    }

    /** Display width of a code point that is not a Tab. */
    fun cellWidth(cp: Int): Int = when {
        cp < 0x20 || cp == 0x7f -> 2
        cp < 0x80 -> 1
        cp < 0xa0 -> 4
        cp < 0x300 -> 1
        cp in 0x300..0x36f || cp in 0x200b..0x200f || cp in 0xfe00..0xfe0f || cp in 0x1ab0..0x1aff || cp in 0x20d0..0x20ff -> 0
        cp in 0x1100..0x115f || cp in 0x2e80..0x303e || cp in 0x3041..0x33ff || cp in 0x3400..0x4dbf ||
            cp in 0x4e00..0x9fff || cp in 0xa000..0xa4cf || cp in 0xac00..0xd7a3 || cp in 0xf900..0xfaff ||
            cp in 0xfe30..0xfe6f || cp in 0xff00..0xff60 || cp in 0xffe0..0xffe6 || cp in 0x1f300..0x1f64f ||
            cp in 0x1f900..0x1f9ff || cp in 0x20000..0x3fffd -> 2
        else -> 1
    }

    // ---- long lines ----------------------------------------------------------------------------------------------------
    // Column arithmetic (display column, UTF-8 byte offset) scans a line from its start. For a long line (a minified
    // file is one line of megabytes) that would make every key cost O(line length), so such lines get an index, kept
    // while the String object of the line is alive: either "simple" (printable ASCII only: every column, display column
    // and byte offset is the same number) or checkpoints every LONG_STEP characters.

    /**
     * Lines of at least this length use the index. The thresholds are variables only so that the whole conformance
     * suite can be run through the long-line code paths (`-Dvimjet.longLine=8 -Dvimjet.longStep=4`).
     */
    @JvmField var LONG_LINE: Int = Integer.getInteger("vimjet.longLine", 4096)
    @JvmField var LONG_STEP: Int = Integer.getInteger("vimjet.longStep", 1024)

    internal class LineIndex(
        val ref: java.lang.ref.WeakReference<String>,
        val simple: Boolean,
        val ts: Int,
        /** Checkpoint k: a character boundary at or just behind k * LONG_STEP, its display column and byte offset. */
        val cols: IntArray, val vcols: IntArray, val bytes: IntArray,
        val width: Int, val byteLen: Int,
    )

    private val indexCache = java.util.concurrent.atomic.AtomicReferenceArray<LineIndex?>(4)
    @Volatile private var indexNext = 0

    private fun isSimpleText(s: CharSequence, from: Int = 0, to: Int = s.length): Boolean {
        for (i in from until to) { val c = s[i]; if (c < ' ' || c > '~') return false }
        return true
    }

    private fun cached(line: String, ts: Int): LineIndex? {
        for (k in 0 until 4) {
            val e = indexCache.get(k) ?: continue
            if (e.ref.get() === line && (e.simple || ts == 0 || e.ts == ts)) return e
        }
        return null
    }

    private fun store(e: LineIndex): LineIndex {
        val k = indexNext
        indexNext = (k + 1) and 3
        indexCache.set(k, e)
        return e
    }

    private val NO_INTS = IntArray(0)

    /** The index of a long line; [tsIn] 0 means that the caller does not use display columns. */
    internal fun lineIndex(line: String, tsIn: Int): LineIndex {
        cached(line, tsIn)?.let { return it }
        val ts = if (tsIn == 0) 8 else tsIn
        val n = line.length
        if (isSimpleText(line)) return store(LineIndex(java.lang.ref.WeakReference(line), true, ts, NO_INTS, NO_INTS, NO_INTS, n, n))
        val cnt = n / LONG_STEP + 1
        val cols = IntArray(cnt); val vcols = IntArray(cnt); val bytes = IntArray(cnt)
        var v = 0; var b = 0; var i = 0; var k = 1
        while (i < n) {
            val c = line[i]
            if (c == '\t') { v += tabPad(v, ts); b++; i++ }
            else if (c < '\u0080') { v += if (c >= ' ' && c != '\u007f') 1 else 2; b++; i++ }
            else { val cp = line.codePointAt(i); v += cellWidth(cp); b += utf8Len(cp); i += Character.charCount(cp) }
            while (k < cnt && i >= k * LONG_STEP) { cols[k] = i; vcols[k] = v; bytes[k] = b; k++ }
        }
        while (k < cnt) { cols[k] = n; vcols[k] = v; bytes[k] = b; k++ }
        return store(LineIndex(java.lang.ref.WeakReference(line), false, ts, cols, vcols, bytes, v, b))
    }

    /**
     * Tells the index that [new] is [old] with some text replaced by [inserted]: when [old] is known to be simple and
     * the inserted text is too, so is [new], without scanning it.
     */
    fun noteEdit(old: String, new: String, inserted: String) {
        if (new.length < LONG_LINE || old.length < LONG_LINE || old === new) return
        var hit = false
        for (k in 0 until 4) { val e = indexCache.get(k) ?: continue; if (e.ref.get() === old) { if (!e.simple) return; hit = true; break } }
        if (!hit || !isSimpleText(inserted)) return
        store(LineIndex(java.lang.ref.WeakReference(new), true, 0, NO_INTS, NO_INTS, NO_INTS, new.length, new.length))
    }

    /** Display column (0-based) where the character at [col] starts. [col] may be the line length. */
    fun vcol(line: String, col: Int, ts: Int): Int {
        var v = 0
        var i = 0
        val n = minOf(col, line.length)
        if (n >= LONG_LINE) {
            val ix = lineIndex(line, ts)
            if (ix.simple) return n
            val k = n / LONG_STEP
            if (ix.cols[k] <= n) { i = ix.cols[k]; v = ix.vcols[k] } else { i = ix.cols[k - 1]; v = ix.vcols[k - 1] }
        }
        while (i < n) {
            val c = line[i]
            if (c == '\t') { v += tabPad(v, ts); i++ }
            else if (c < '\u0080' && c >= ' ' && c != '\u007f') { v++; i++ }
            else { val cp = line.codePointAt(i); v += cellWidth(cp); i += Character.charCount(cp) }
        }
        return v
    }

    /** Width in display cells of the character at [col] when it starts at display column [v]. */
    fun widthAt(line: String, col: Int, v: Int, ts: Int): Int {
        if (col >= line.length) return 1
        val c = line[col]
        return if (c == '\t') tabPad(v, ts) else cellWidth(line.codePointAt(col))
    }

    fun displayWidth(line: String, ts: Int): Int = if (line.length >= LONG_LINE) lineIndex(line, ts).width else vcol(line, line.length, ts)

    /**
     * Column of the character that covers display column [want]. When the line is shorter the result is the
     * line length (callers clamp as needed).
     */
    fun colAtVcol(line: String, want: Int, ts: Int): Int {
        var v = 0
        var i = 0
        val n = line.length
        if (n >= LONG_LINE && want >= LONG_STEP) {
            val ix = lineIndex(line, ts)
            if (ix.simple) return if (want < 0) 0 else minOf(want, n)
            if (want >= ix.width) return n
            // the last checkpoint whose display column is not behind [want]
            var lo = 0; var hi = ix.vcols.size - 1
            while (lo < hi) { val mid = (lo + hi + 1) ushr 1; if (ix.vcols[mid] <= want) lo = mid else hi = mid - 1 }
            i = ix.cols[lo]; v = ix.vcols[lo]
        }
        while (i < n) {
            val w = widthAt(line, i, v, ts)
            if (v + w > want) return i
            v += w
            i += charLen(line, i)
        }
        return n
    }

    fun charLen(line: String, col: Int): Int =
        if (col + 1 < line.length && Character.isHighSurrogate(line[col]) && Character.isLowSurrogate(line[col + 1])) 2 else 1

    /** Start of the character before [col]. */
    fun prevCol(line: String, colIn: Int): Int {
        val col = minOf(colIn, line.length)
        if (col <= 0) return 0
        return if (col >= 2 && Character.isLowSurrogate(line[col - 1]) && Character.isHighSurrogate(line[col - 2])) col - 2 else col - 1
    }

    fun firstNonBlank(line: String): Int {
        var i = 0
        while (i < line.length && isBlank(line[i])) i++
        return i
    }

    /** Width of the leading white space in display cells. */
    fun indentOf(line: String, ts: Int): Int {
        var v = 0
        for (c in line) {
            if (c == ' ') v++ else if (c == '\t') v += tabPad(v, ts) else break
        }
        return v
    }

    /** White space producing an indent of [width] cells. */
    fun makeIndent(width: Int, ts: Int, expandtab: Boolean): String {
        if (width <= 0) return ""
        if (expandtab) return " ".repeat(width)
        return fillTo(0, width, ts)
    }

    /** Character count (code points) of the first [col] UTF-16 units. */
    fun charIndex(line: String, col: Int): Int {
        val n = minOf(col, line.length)
        var ascii = true
        for (i in 0 until n) if (line[i] >= '̀') { ascii = false; break }
        if (ascii) return n
        // Count like Vim: composing characters belong to the preceding character.
        var count = 0
        var i = 0
        while (i < n) {
            val cp = line.codePointAt(i)
            if (!(isComposing(cp) && i > 0)) count++
            i += Character.charCount(cp)
        }
        return count
    }

    fun isComposing(cp: Int): Boolean =
        cp in 0x300..0x36f || cp in 0x1ab0..0x1aff || cp in 0x1dc0..0x1dff || cp in 0x20d0..0x20ff || cp in 0xfe20..0xfe2f ||
            cp in 0x483..0x489 || cp in 0x591..0x5bd || cp in 0x610..0x61a || cp in 0x64b..0x65f || cp == 0x200d || cp in 0xfe00..0xfe0f

    fun utf8Len(cp: Int): Int = if (cp < 0x80) 1 else if (cp < 0x800) 2 else if (cp < 0x10000) 3 else 4

    /** UTF-8 byte offset of UTF-16 column [col]; a column beyond the end keeps its distance from the end. */
    fun byteCol(line: String, col: Int): Int {
        val n = minOf(col, line.length)
        var b = 0
        var i = 0
        if (n >= LONG_LINE) {
            val ix = lineIndex(line, 0)
            if (ix.simple) return col
            val k = n / LONG_STEP
            if (ix.cols[k] <= n) { i = ix.cols[k]; b = ix.bytes[k] } else { i = ix.cols[k - 1]; b = ix.bytes[k - 1] }
        }
        while (i < n) {
            val c = line[i]
            if (c < '\u0080') { b++; i++ } else { val cp = line.codePointAt(i); b += utf8Len(cp); i += Character.charCount(cp) }
        }
        return b + (col - n)
    }

    /** Inverse of [byteCol]: the UTF-16 column of the character holding byte [byte]; beyond the end: length + excess. */
    fun colOfByte(line: String, byte: Int): Int {
        var b = 0
        var i = 0
        val n = line.length
        if (n >= LONG_LINE && byte >= LONG_STEP) {
            val ix = lineIndex(line, 0)
            if (ix.simple) return byte
            if (byte >= ix.byteLen) return n + (byte - ix.byteLen)
            var lo = 0; var hi = ix.bytes.size - 1
            while (lo < hi) { val mid = (lo + hi + 1) ushr 1; if (ix.bytes[mid] <= byte) lo = mid else hi = mid - 1 }
            i = ix.cols[lo]; b = ix.bytes[lo]
        }
        while (i < n && b < byte) {
            val c = line[i]
            if (c < '\u0080') { b++; i++ } else {
                val cp = line.codePointAt(i)
                val l = utf8Len(cp)
                if (b + l > byte) return i
                b += l; i += Character.charCount(cp)
            }
        }
        return if (i >= n) n + (byte - b) else i
    }

    fun isWhiteLine(line: String): Boolean {
        for (c in line) if (!isBlank(c)) return false
        return true
    }
}
