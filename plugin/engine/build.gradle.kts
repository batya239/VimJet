plugins {
    id("org.jetbrains.kotlin.jvm")
}

kotlin {
    jvmToolchain(21)
}

// Benchmarks live in their own source set so that they never run with the unit tests.
val bench: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets["main"].output
    runtimeClasspath += sourceSets["main"].output
}
configurations["benchImplementation"].extendsFrom(configurations["implementation"])
configurations["benchRuntimeOnly"].extendsFrom(configurations["runtimeOnly"])

dependencies {
    implementation(kotlin("stdlib"))
    testImplementation(kotlin("test-junit5"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.4")
}

tasks.test {
    useJUnitPlatform()
}

// Content module "vimjet.engine" (plugin model v2): the IDE looks it up as lib/modules/<module name>.jar.
// Its descriptor is src/main/resources/vimjet.engine.xml.
tasks.jar {
    archiveBaseName.set("vimjet.engine")
    archiveVersion.set("")
}

// Conformance runner: runs every testdata/**/*.gold.jsonl through the engine and writes a report to
// plugin/build/conformance/. Never fails the build because of failing cases.
//   ./gradlew :engine:conformance [-Ptestdata=/path/to/testdata] [-Pfilter=substring] [-PcaseTimeoutMs=2000]
tasks.register<JavaExec>("conformance") {
    group = "verification"
    description = "Runs the Vim conformance gold cases against the engine and writes a report."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("org.vimjet.conformance.ConformanceRunner")
    val testdata = (findProperty("testdata") as String?) ?: file("../../testdata").path
    val out = (findProperty("out") as String?) ?: rootProject.layout.buildDirectory.dir("conformance").get().asFile.path
    args(testdata, out, (findProperty("filter") as String?) ?: "", (findProperty("caseTimeoutMs") as String?) ?: "3000")
    // -PlongLine=8: run every case through the code paths for long lines (index, search walk cache), which the gold cases
    // with their short lines would otherwise never reach; the result must be identical.
    (findProperty("longLine") as String?)?.let {
        systemProperty("vimjet.longLine", it); systemProperty("vimjet.longStep", maxOf(1, it.toInt() / 2).toString())
    }
    outputs.upToDateWhen { false }
}

// Engine benchmark: per-key latency over large and extreme buffers, plus the freeze-protection checks.
//   ./gradlew :engine:bench [-Pfilter=substring] [-Plabel=text] [-Pwatchdog=seconds]
// Report in plugin/build/bench/ (summary.txt, results.jsonl); one line per run is appended to plugin/bench-history.jsonl.
tasks.register<JavaExec>("bench") {
    group = "verification"
    description = "Runs the engine benchmark and appends the result to bench-history.jsonl."
    classpath = bench.runtimeClasspath
    mainClass.set("org.vimjet.bench.Bench")
    val out = (findProperty("out") as String?) ?: rootProject.layout.buildDirectory.dir("bench").get().asFile.path
    args(out, rootProject.file("bench-history.jsonl").path, (findProperty("filter") as String?) ?: "",
        (findProperty("label") as String?) ?: "", (findProperty("watchdog") as String?) ?: "60")
    outputs.upToDateWhen { false }
}
