package org.vimjet.conformance

import org.vimjet.engine.Engine
import org.vimjet.engine.InMemoryBuffer
import org.vimjet.engine.SimpleViewport
import org.vimjet.engine.Snapshot
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Runs conformance gold cases (testdata/FORMAT.md) against the engine.
 *
 *     ConformanceRunner <testdata dir> <output dir> [id/suite filter] [per-case timeout ms]
 *
 * Writes summary.json, summary.txt and failures.jsonl to the output directory. Never exits non-zero because of
 * failing cases; engine exceptions and hangs are counted as failures.
 */
object ConformanceRunner {
    const val MARKER = '‸'
    /** The first five tiers decide "pass"; "history" (FORMAT.md tier 6) is reported separately. */
    val TIERS = listOf("text", "cursor", "mode", "registers", "extended", "history")
    const val CORE = 5

    class CaseResult(
        val id: String,
        val tierOk: BooleanArray,
        val problem: String?,          // "exception: ..." / "timeout"
        val details: Map<String, Any?>, // per failed tier: expected / actual
    ) {
        val allOk: Boolean get() = problem == null && (0 until CORE).all { tierOk[it] }
    }

    class Actual(linesIn: List<String>, snapIn: Snapshot, val checkpoints: List<Actual> = emptyList()) {
        // Vim keeps a NUL character in a line as NL in memory, and getline()/getreg() report it that way. The engine
        // keeps it as U+0000 (its buffer interface uses NL for line breaks), so translate for the comparison.
        val lines: List<String> = linesIn.map { vimNul(it) }
        val snap: Snapshot = if (snapIn.registers.values.none { r -> r.text.any { it.indexOf('\u0000') >= 0 } }) snapIn
            else snapIn.copy(registers = snapIn.registers.mapValues { (_, r) -> r.copy(text = r.text.map { vimNul(it) }) })
    }

    private fun vimNul(s: String): String = if (s.indexOf('\u0000') < 0) s else s.replace('\u0000', '\n')

    private var pool: ExecutorService = newPool()
    private fun newPool(): ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "conformance-case").apply { isDaemon = true } }

    /** Runs the input part of a case through a fresh engine. */
    fun execute(case: Map<String, Any?>, timeoutMs: Long): Actual {
        val before = (case["before"] as List<*>).map { it as String }
        var curLine = 0
        var curCol = 0
        val lines = before.mapIndexed { i, l ->
            val idx = l.indexOf(MARKER)
            if (idx >= 0) { curLine = i; curCol = idx; l.substring(0, idx) + l.substring(idx + 1) } else l
        }
        val size = case["size"] as? List<*>
        val rows = (size?.getOrNull(0) as? Number)?.toInt() ?: 23
        val cols = (size?.getOrNull(1) as? Number)?.toInt() ?: 80
        val buffer = InMemoryBuffer(lines)
        val engine = Engine(buffer, SimpleViewport(rows, cols))
        engine.timeBudgetMs = timeoutMs
        for (o in (case["options"] as? List<*>).orEmpty()) {
            try { engine.setOption(o as String) } catch (e: RuntimeException) { /* unknown option: ignore */ }
        }
        for ((name, reg) in (case["registers"] as? Map<*, *>).orEmpty()) {
            val m = reg as Map<*, *>
            engine.setRegister((name as String)[0], (m["text"] as List<*>).map { it as String }, (m["type"] as? String) ?: "v")
        }
        for ((name, p) in (case["marks"] as? Map<*, *>).orEmpty()) {
            val l = p as List<*>
            engine.presetMark((name as String)[0], (l[0] as Number).toInt(), (l[1] as Number).toInt())
        }
        engine.setCursor(curLine, curCol)
        val parts = (case["keys"] as String).split("<CP>")
        val cps = ArrayList<Actual>()
        for ((i, part) in parts.withIndex()) {
            engine.feedKeys(part)
            if (i < parts.size - 1) cps.add(Actual(buffer.toList(), engine.snapshot()))
        }
        return Actual(buffer.toList(), engine.snapshot(), cps)
    }

    private fun pos(v: Any?): List<Int>? = (v as? List<*>)?.map { (it as Number).toInt() }

    fun compare(case: Map<String, Any?>, a: Actual, harness2: Boolean = (case["harness"] as? Number)?.toInt() ?: 1 >= 2, hasSize: Boolean = case["size"] != null): Pair<BooleanArray, Map<String, Any?>> {
        val ok = BooleanArray(TIERS.size) { true }
        val details = LinkedHashMap<String, Any?>()
        val state = case["state"] as? Map<*, *> ?: emptyMap<String, Any?>()
        val after = (case["after"] as List<*>).map { it as String }

        // 1. text
        val expText = after.map { it.replace(MARKER.toString(), "") }
        if (expText != a.lines) { ok[0] = false; details["text"] = mapOf("expected" to expText, "actual" to a.lines) }

        // 2. cursor
        var expCursor = pos(state["cursor"])
        if (expCursor == null) {
            for ((i, l) in after.withIndex()) {
                val idx = l.indexOf(MARKER)
                if (idx >= 0) expCursor = listOf(i + 1, l.codePointCount(0, idx) + 1)
            }
        }
        val actCursor = listOf(a.snap.cursor.first, a.snap.cursor.second)
        if (expCursor != actCursor) { ok[1] = false; details["cursor"] = mapOf("expected" to expCursor, "actual" to actCursor) }

        // 3. mode
        val expMode = state["mode"] as? String
        if (expMode != null && expMode != a.snap.mode) { ok[2] = false; details["mode"] = mapOf("expected" to expMode, "actual" to a.snap.mode) }

        // 4. registers " 0-9 a-z -
        val expRegs = (state["registers"] as? Map<*, *>).orEmpty()
        fun regOf(v: Any?): Pair<List<String>, String>? {
            val m = v as? Map<*, *> ?: return null
            return Pair((m["text"] as List<*>).map { it as String }, m["type"] as String)
        }
        fun isMain(k: String) = k.length == 1 && (k[0] == '"' || k[0] in '0'..'9' || k[0] in 'a'..'z' || k[0] == '-')
        val regDiff = LinkedHashMap<String, Any?>()
        val names = LinkedHashSet<String>()
        for (k in expRegs.keys) names.add(k as String)
        names.addAll(a.snap.registers.keys)
        var extOk = true
        val extDiff = LinkedHashMap<String, Any?>()
        for (n in names) {
            val e = regOf(expRegs[n])
            val act = a.snap.registers[n]?.let { Pair(it.text, it.type) }
            if (e != act) {
                val d = mapOf("expected" to e?.let { mapOf("text" to it.first, "type" to it.second) }, "actual" to act?.let { mapOf("text" to it.first, "type" to it.second) })
                if (isMain(n)) regDiff[n] = d else if (n == "/" || n == "." || n == ":") { extOk = false; extDiff["register $n"] = d }
            }
        }
        if (regDiff.isNotEmpty()) { ok[3] = false; details["registers"] = regDiff }

        // 5. extended
        (state["curswant"] as? Number)?.toInt()?.let { if (it != a.snap.curswant) { extOk = false; extDiff["curswant"] = mapOf("expected" to it, "actual" to a.snap.curswant) } }
        val expVis = state["visual"] as? Map<*, *>
        val actVis = if (a.snap.visualStart != null) mapOf("start" to listOf(a.snap.visualStart!!.first, a.snap.visualStart!!.second), "end" to listOf(a.snap.visualEnd!!.first, a.snap.visualEnd!!.second)) else null
        val expVisN = expVis?.let { mapOf("start" to pos(it["start"]), "end" to pos(it["end"])) }
        if (expVisN != actVis) { extOk = false; extDiff["visual"] = mapOf("expected" to expVisN, "actual" to actVis) }
        val expMarks = (state["marks"] as? Map<*, *>).orEmpty()
        fun isCmpMark(k: String) = k.length == 1 && (k[0] in 'a'..'z' || k[0] == '<' || k[0] == '>')
        val markNames = LinkedHashSet<String>()
        for (k in expMarks.keys) if (isCmpMark(k as String)) markNames.add(k)
        for (k in a.snap.marks.keys) if (isCmpMark(k)) markNames.add(k)
        for (n in markNames) {
            val e = pos(expMarks[n])
            val act = a.snap.marks[n]?.let { listOf(it.first, it.second) }
            if (e != act) { extOk = false; extDiff["mark $n"] = mapOf("expected" to e, "actual" to act) }
        }
        val expCmd = state["cmdline"] as? String
        if (expCmd != a.snap.cmdline) { extOk = false; extDiff["cmdline"] = mapOf("expected" to expCmd, "actual" to a.snap.cmdline) }
        if (hasSize) {
            (state["topline"] as? Number)?.toInt()?.let { if (it != a.snap.topline) { extOk = false; extDiff["topline"] = mapOf("expected" to it, "actual" to a.snap.topline) } }
        }
        (state["error"] as? String)?.let {
            if (it.isEmpty() != a.snap.error.isEmpty()) { extOk = false; extDiff["error"] = mapOf("expected" to it, "actual" to a.snap.error) }
        }
        if (harness2) {
            val expBeep = state["beep"] == true
            if (expBeep != a.snap.beep) { extOk = false; extDiff["beep"] = mapOf("expected" to expBeep, "actual" to a.snap.beep) }
        }
        if (!extOk) { ok[4] = false; details["extended"] = extDiff }

        // 6. history (optional tier)
        if (harness2) {
            val hist = LinkedHashMap<String, Any?>()
            (state["undo"] as? Map<*, *>)?.let { u ->
                val e = listOf((u["seq_cur"] as Number).toInt(), (u["seq_last"] as Number).toInt())
                val act = listOf(a.snap.undoSeqCur, a.snap.undoSeqLast)
                if (e != act) hist["undo"] = mapOf("expected" to e, "actual" to act)
            }
            fun posList(v: Any?) = (v as? List<*>)?.map { pos(it) }
            (state["jumps"] as? Map<*, *>)?.let { j ->
                val e = Pair(posList(j["list"]), (j["idx"] as Number).toInt())
                val act = Pair(a.snap.jumps.map { listOf(it.first, it.second) }, a.snap.jumpIdx)
                if (e != act) hist["jumps"] = mapOf("expected" to listOf(e.first, e.second), "actual" to listOf(act.first, act.second))
            }
            (state["changes"] as? Map<*, *>)?.let { j ->
                val e = Pair(posList(j["list"]), (j["idx"] as Number).toInt())
                val act = Pair(a.snap.changes.map { listOf(it.first, it.second) }, a.snap.changeIdx)
                if (e != act) hist["changes"] = mapOf("expected" to listOf(e.first, e.second), "actual" to listOf(act.first, act.second))
            }
            val expSf = (state["searchforward"] as? Number)?.toInt()
            val actSf = a.snap.searchForward?.let { if (it) 1 else 0 }
            if (expSf != actSf) hist["searchforward"] = mapOf("expected" to expSf, "actual" to actSf)
            val expCs = (state["charsearch"] as? Map<*, *>)?.let { listOf(it["char"], (it["forward"] as Number).toInt(), (it["until"] as Number).toInt()) }
            val actCs = a.snap.charSearch?.let { listOf(it.first, if (it.second) 1 else 0, if (it.third) 1 else 0) }
            if (expCs != actCs) hist["charsearch"] = mapOf("expected" to expCs, "actual" to actCs)
            for (n in listOf("[", "]", ".", "^", "'")) {
                var e = pos(expMarks[n])
                if (n == "'" && e == listOf(1, 1) && a.snap.marks[n] == null) e = null
                val act = a.snap.marks[n]?.let { listOf(it.first, it.second) }
                if (e != act) hist["mark $n"] = mapOf("expected" to e, "actual" to act)
            }
            val cps = (case["checkpoints"] as? List<*>).orEmpty()
            for ((i, cp) in cps.withIndex()) {
                val act = a.checkpoints.getOrNull(i)
                if (act == null) { hist["checkpoint $i"] = "missing"; continue }
                @Suppress("UNCHECKED_CAST")
                val (cok, cdet) = compare(cp as Map<String, Any?>, act, false, hasSize)
                if (!(0 until CORE).all { cok[it] }) hist["checkpoint $i"] = cdet
            }
            if (hist.isNotEmpty()) { ok[5] = false; details["history"] = hist }
        }
        return Pair(ok, details)
    }

    fun runCase(case: Map<String, Any?>, timeoutMs: Long): CaseResult {
        val id = case["id"]?.toString() ?: "?"
        val future = pool.submit(Callable { execute(case, timeoutMs) })
        val actual: Actual
        try {
            actual = future.get(timeoutMs * 2 + 500, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            future.cancel(true)
            pool.shutdownNow()
            pool = newPool() // the stuck thread is abandoned (daemon)
            return CaseResult(id, BooleanArray(TIERS.size), "timeout", emptyMap())
        } catch (e: java.util.concurrent.ExecutionException) {
            val c = e.cause ?: e
            val where = c.stackTrace.firstOrNull { it.className.startsWith("org.vimjet.engine") }
            return CaseResult(id, BooleanArray(TIERS.size), "exception: $c" + (if (where != null) " at $where" else ""), emptyMap())
        }
        return try {
            val (ok, details) = compare(case, actual)
            CaseResult(id, ok, null, details)
        } catch (e: RuntimeException) {
            CaseResult(id, BooleanArray(TIERS.size), "bad case: $e", emptyMap())
        }
    }

    class SuiteStats(val name: String) {
        var total = 0
        var allOk = 0
        val tierOk = IntArray(TIERS.size)
        val cumulative = IntArray(TIERS.size)
        var exceptions = 0
        var timeouts = 0
        fun add(r: CaseResult) {
            total++
            if (r.allOk) allOk++
            if (r.problem != null) { if (r.problem == "timeout") timeouts++ else exceptions++ }
            var all = r.problem == null
            for (i in TIERS.indices) {
                if (r.problem == null && r.tierOk[i]) tierOk[i]++
                all = all && r.tierOk[i]
                if (all) cumulative[i]++
            }
        }
        fun toMap(): Map<String, Any?> = linkedMapOf(
            "suite" to name, "total" to total, "pass" to allOk,
            "tiers" to TIERS.indices.associate { TIERS[it] to tierOk[it] },
            "cumulative" to TIERS.indices.associate { TIERS[it] to cumulative[it] },
            "exceptions" to exceptions, "timeouts" to timeouts,
        )
    }

    fun runAll(testdata: File, outDir: File, filter: String, timeoutMs: Long): SuiteStats {
        outDir.mkdirs()
        val files = testdata.walkTopDown().filter { it.isFile && it.name.endsWith(".gold.jsonl") }.sortedBy { it.path }.toList()
        val total = SuiteStats("TOTAL")
        val suites = ArrayList<SuiteStats>()
        val failures = File(outDir, "failures.jsonl").bufferedWriter()
        val history = File(outDir, "history-failures.jsonl").bufferedWriter()
        val passed = File(outDir, "passed-ids.txt").bufferedWriter()
        passed.use { history.use { failures.use { out ->
            for (f in files) {
                val suiteName = f.relativeTo(testdata).path.removeSuffix(".gold.jsonl")
                val stats = SuiteStats(suiteName)
                f.forEachLine { raw ->
                    val lineText = raw.trim()
                    if (lineText.isEmpty()) return@forEachLine
                    val case: Map<String, Any?>
                    try {
                        @Suppress("UNCHECKED_CAST")
                        case = Json.parse(lineText) as Map<String, Any?>
                    } catch (e: RuntimeException) { return@forEachLine }
                    if (filter.isNotEmpty() && !suiteName.contains(filter) && !(case["id"]?.toString() ?: "").contains(filter)) return@forEachLine
                    if (case["before"] == null || case["keys"] == null || case["after"] == null) return@forEachLine
                    val r = runCase(case, timeoutMs)
                    stats.add(r); total.add(r)
                    if (r.allOk) { passed.write(suiteName + "\t" + r.id); passed.newLine() }
                    if (!r.allOk || !r.tierOk[5]) {
                        if (r.allOk) { history.write(Json.write(linkedMapOf("suite" to suiteName, "id" to r.id, "keys" to case["keys"], "diff" to r.details["history"]))); history.newLine() }
                        if (r.problem == null && (0 until CORE).all { r.tierOk[it] }) return@forEachLine
                        val firstTier = if (r.problem != null) r.problem else TIERS[r.tierOk.indexOfFirst { !it }]
                        out.write(Json.write(linkedMapOf(
                            "suite" to suiteName, "id" to r.id, "keys" to case["keys"], "options" to case["options"], "size" to case["size"],
                            "before" to case["before"], "failed" to firstTier,
                            "failedTiers" to TIERS.filterIndexed { i, _ -> !r.tierOk[i] },
                            "problem" to r.problem, "diff" to r.details,
                        )))
                        out.newLine()
                    }
                }
                if (stats.total > 0) suites.add(stats)
            }
        } } }
        File(outDir, "summary.json").writeText(Json.write(linkedMapOf("total" to total.toMap(), "suites" to suites.map { it.toMap() })) + "\n")
        val sb = StringBuilder()
        sb.append(String.format("%-44s %6s %6s | %6s %6s %6s %6s %6s | %6s | %4s %4s%n", "suite", "total", "pass", "text", "cursor", "mode", "regs", "ext", "hist", "exc", "t/o"))
        for (s in suites + total) {
            sb.append(String.format("%-44s %6d %6d | %6d %6d %6d %6d %6d | %6d | %4d %4d%n", s.name.takeLast(44), s.total, s.allOk,
                s.tierOk[0], s.tierOk[1], s.tierOk[2], s.tierOk[3], s.tierOk[4], s.tierOk[5], s.exceptions, s.timeouts))
        }
        sb.append("pass = tiers text+cursor+mode+registers+extended all match; hist = optional history tier (not part of pass)\n")
        if (total.total > 0) sb.append(String.format("pass rate: %.1f%% (%d of %d); text+cursor+mode: %d%n", 100.0 * total.allOk / total.total, total.allOk, total.total, total.cumulative[2]))
        File(outDir, "summary.txt").writeText(sb.toString())
        print(sb)
        println("report: " + outDir.path)
        return total
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val testdata = File(args.getOrElse(0) { "../../testdata" })
        val outDir = File(args.getOrElse(1) { "../build/conformance" })
        val filter = args.getOrElse(2) { "" }
        val timeout = args.getOrElse(3) { "3000" }.toLongOrNull() ?: 3000
        try {
            runAll(testdata, outDir, filter, timeout)
        } catch (e: Throwable) {
            e.printStackTrace()
        }
        System.exit(0)
    }
}
