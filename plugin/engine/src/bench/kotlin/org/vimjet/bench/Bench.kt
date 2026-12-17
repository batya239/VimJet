package org.vimjet.bench

import org.vimjet.engine.Engine
import org.vimjet.engine.InMemoryBuffer
import org.vimjet.engine.Key
import org.vimjet.engine.Keys
import org.vimjet.engine.SimpleViewport
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Engine benchmark.
 *
 *     Bench <out dir> <history file> [filter substring] [label] [watchdog seconds]
 *
 * The driver runs the scenarios in a child JVM and watches it: a scenario that does not finish within the watchdog
 * time is recorded as TIMEOUT, the child is killed and a new one continues with the next scenario. So a quadratic or
 * endless operation shows up as a result instead of hanging the benchmark.
 *
 * Output: <out dir>/results.jsonl, <out dir>/summary.txt, and one appended line in the history file.
 */
object Bench {
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.isNotEmpty() && args[0] == "--child") { child(File(args[1]), args[2].toInt(), args[3], args[4].toLong()); return }
        val outDir = File(args[0]); outDir.mkdirs()
        val history = File(args[1])
        val filter = args.getOrElse(2) { "" }
        val label = args.getOrElse(3) { "" }
        val watchdogSec = args.getOrElse(4) { "" }.toLongOrNull() ?: 60L
        val all = Scenarios.all
        val results = arrayOfNulls<String>(all.size)
        val log = File(outDir, "child.log")
        var next = 0
        val t0 = System.currentTimeMillis()
        while (next < all.size) {
            val progress = File(outDir, "progress.txt"); progress.delete(); progress.createNewFile()
            val java = File(System.getProperty("java.home"), "bin/java").path
            val cmd = arrayListOf(java, "-Xmx12g", "-Xms2g", "-Xss16m", "-XX:+UseParallelGC")
            // BENCH_JFR=<file>: record a flight recording of the child (for profiling one scenario with -Pfilter)
            System.getenv("BENCH_JFR")?.let { cmd.add("-XX:StartFlightRecording=filename=$it,settings=profile") }
            cmd.addAll(listOf("-cp", System.getProperty("java.class.path"),
                "org.vimjet.bench.Bench", "--child", progress.path, next.toString(), filter, (watchdogSec * 1000).toString()))
            val pb = ProcessBuilder(cmd)
            pb.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log))
            val p = pb.start()
            var seenLines = 0
            var current = -1
            var currentSince = System.currentTimeMillis()
            var killed = false
            while (true) {
                val exited = p.waitFor(100, TimeUnit.MILLISECONDS)
                val lines = progress.readLines()
                while (seenLines < lines.size) {
                    val ln = lines[seenLines++]
                    if (ln.startsWith("START ")) { current = ln.substring(6).toInt(); currentSince = System.currentTimeMillis() }
                    else if (ln.startsWith("{")) { results[current] = ln; next = current + 1; current = -1; print("."); System.out.flush() }
                    else if (ln.startsWith("SKIP ")) { next = ln.substring(5).toInt() + 1 }
                }
                if (exited) break
                if (current >= 0 && System.currentTimeMillis() - currentSince > watchdogSec * 1000) {
                    p.destroyForcibly(); p.waitFor(); killed = true
                    break
                }
            }
            if (current >= 0) {
                // the child died or was killed inside scenario [current]
                val sc = all[current]
                val status = if (killed) "TIMEOUT" else "CRASH(exit ${p.exitValue()})"
                results[current] = "{\"id\":${q(sc.id)},\"status\":${q(status)},\"reps\":0,\"medianUs\":-1,\"p99Us\":-1,\"maxUs\":${watchdogSec * 1_000_000},\"totalMs\":${watchdogSec * 1000}}"
                print(if (killed) "T" else "C"); System.out.flush()
                next = current + 1
            } else {
                if (p.exitValue() != 0) println("\nchild exited with ${p.exitValue()} outside a scenario; see $log")
                break
            }
        }
        println()
        val done = results.filterNotNull()
        File(outDir, "results.jsonl").writeText(done.joinToString("\n") + "\n")
        val sb = StringBuilder()
        sb.append(String.format("%-78s %8s %10s %10s %10s %10s  %s%n", "scenario", "reps", "median us", "p99 us", "max us", "total ms", "status"))
        var lastGroup = ""
        for (r in done) {
            val id = field(r, "id"); val g = id.substringBefore('/')
            if (g != lastGroup) { sb.append("---- ").append(g).append('\n'); lastGroup = g }
            sb.append(String.format("%-78s %8s %10s %10s %10s %10s  %s%s%n", id.take(78), field(r, "reps"), field(r, "medianUs"), field(r, "p99Us"),
                field(r, "maxUs"), field(r, "totalMs"), field(r, "status"), field(r, "heapPerRep").let { if (it.isEmpty()) "" else "  heap/rep=$it B" }))
        }
        File(outDir, "summary.txt").writeText(sb.toString())
        val ts = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).substring(0, 19)
        val bad = done.count { field(it, "status") != "ok" }
        val line = StringBuilder("{\"ts\":${q(ts)},\"label\":${q(label)},\"filter\":${q(filter)},\"scenarios\":${done.size},\"notOk\":$bad,\"wallSec\":${(System.currentTimeMillis() - t0) / 1000},\"results\":{")
        // compact: id -> [median us, p99 us, max us, status, heap bytes per rep]
        line.append(done.joinToString(",") { r ->
            val h = field(r, "heapPerRep")
            q(field(r, "id")) + ":[" + field(r, "medianUs") + "," + field(r, "p99Us") + "," + field(r, "maxUs") + "," + q(field(r, "status")) + (if (h.isEmpty()) "" else ",$h") + "]"
        })
        line.append("}}\n")
        history.appendText(line.toString())
        println("${done.size} scenarios, $bad not ok; report: ${File(outDir, "summary.txt")}")
    }

    private fun q(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /** Reads a top-level field of one of our own flat JSON lines. */
    private fun field(json: String, name: String): String {
        val k = "\"$name\":"
        val i = json.indexOf(k)
        if (i < 0) return ""
        var p = i + k.length
        if (json[p] == '"') {
            val sb = StringBuilder(); p++
            while (json[p] != '"') { if (json[p] == '\\') p++; sb.append(json[p]); p++ }
            return sb.toString()
        }
        var e = p
        while (e < json.length && json[e] != ',' && json[e] != '}') e++
        return json.substring(p, e)
    }

    // ---- child: runs scenarios from index [start] on --------------------------------------------------------------

    private fun child(progress: File, start: Int, filter: String, watchdogMs: Long) {
        val all = Scenarios.all
        for (i in start until all.size) {
            val sc = all[i]
            if (filter.isNotEmpty() && !sc.id.contains(filter)) { progress.appendText("SKIP $i\n"); continue }
            progress.appendText("START $i\n")
            val line = try { run(sc, watchdogMs) } catch (e: Throwable) {
                "{\"id\":${q(sc.id)},\"status\":${q("EXCEPTION " + e.toString().take(200))},\"reps\":0,\"medianUs\":-1,\"p99Us\":-1,\"maxUs\":-1,\"totalMs\":-1}"
            }
            progress.appendText(line + "\n")
        }
    }

    private fun newEngine(shape: String, budget: Long): Engine {
        val e = Engine(InMemoryBuffer(Shapes.build(shape)), SimpleViewport(40, 100))
        // the IDE always sets a budget, and with one regular expressions read their input through a guard: measure that
        e.timeBudgetMs = if (budget > 0) budget else 3_600_000L
        return e
    }

    private fun usedHeap(): Long {
        val rt = Runtime.getRuntime()
        for (i in 0 until 3) { System.gc(); Thread.sleep(30) }
        return rt.totalMemory() - rt.freeMemory()
    }

    private fun run(sc: Scenario, watchdogMs: Long): String {
        val setup = Keys.parse(sc.setup); val pre = Keys.parse(sc.pre); val op = Keys.parse(sc.op); val post = Keys.parse(sc.post)
        // warm-up on a small buffer of the same kind, so that the JIT has seen the code paths
        if (sc.budgetMs == 0L) {
            val warm = Shapes.small[sc.shape] ?: sc.shape
            try {
                val e = newEngine(warm, 0)
                e.feedKeys(setup)
                val until = System.nanoTime() + 400_000_000L
                var n = 0
                while (n < minOf(sc.reps, 300) && System.nanoTime() < until) { feed(e, pre); feed(e, op); n++ }
            } catch (t: Throwable) { /* the small shape may not fit the scenario */ }
        }
        val e = newEngine(sc.shape, sc.budgetMs)
        e.feedKeys(setup)
        val heap0 = if (sc.heap) usedHeap() else 0L
        val times = LongArray(sc.reps)
        var n = 0
        // per-key scenarios stop after 3 s of measured time; one-shot scenarios are left to the watchdog
        val limit = System.nanoTime() + (if (sc.heap) watchdogMs * 800_000L else 3_000_000_000L)
        var total = 0L
        while (n < sc.reps) {
            feed(e, pre)
            e.resetTimeBudget()
            val t = System.nanoTime()
            feed(e, op)
            val d = System.nanoTime() - t
            times[n++] = d; total += d
            if (System.nanoTime() > limit) break
        }
        var heapPerRep = -1L
        if (sc.heap) { e.feedKeys(post); heapPerRep = (usedHeap() - heap0) / n }
        val sorted = times.copyOf(n); sorted.sort()
        val median = sorted[n / 2] / 1000.0
        val p99 = sorted[minOf(n - 1, (n * 99) / 100)] / 1000.0
        val max = sorted[n - 1] / 1000.0
        var status = "ok"
        if (sc.budgetMs > 0 && max / 1000.0 > sc.budgetMs + 500) status = "OVER_BUDGET"
        if (n < sc.reps && !sc.heap) status = if (status == "ok") "ok" else status
        return "{\"id\":${q(sc.id)},\"status\":${q(status)},\"reps\":$n,\"medianUs\":${fmt(median)},\"p99Us\":${fmt(p99)},\"maxUs\":${fmt(max)},\"totalMs\":${fmt(total / 1e6)}" +
            (if (sc.heap) ",\"heapPerRep\":$heapPerRep" else "") + "}"
    }

    private fun feed(e: Engine, keys: List<Key>) { for (k in keys) e.handleKey(k) }

    private fun fmt(v: Double): String = if (v >= 100) String.format("%.0f", v) else if (v >= 10) String.format("%.1f", v) else String.format("%.2f", v)
}
