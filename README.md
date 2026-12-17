<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="plugin/ide/src/main/resources/META-INF/pluginIcon_dark.svg">
    <img src="plugin/ide/src/main/resources/META-INF/pluginIcon.svg" width="96" height="96" alt="VimJet icon">
  </picture>
</p>

<h1 align="center">VimJet</h1>

<p align="center">Modal, Vim-style editing for IntelliJ-based IDEs.</p>

VimJet is an independent implementation of Vim's editing behaviour, written from Vim's documentation and
checked against Vim itself: every expected result in the test data is recorded by running the case through
real Vim. The engine currently passes 18,461 of 20,510 recorded cases (16 December 2026).

## Features

- Normal, Insert, Replace, Visual (character, line, block) and command-line modes
- Operators, motions, text objects, counts, registers, marks, macros and repeat with `.`
- Search with Vim regular expressions, `:s`, `:g` and other Ex commands
- The current mode as a coloured badge in the status bar, for light and dark themes
- Works in Remote Development: the plugin runs in the client

Switch it on and off with **Tools | VimJet Emulation**.

Not supported yet: key mappings, abbreviations, folds, filters through external programs, and IDE completion
popups or auto-closing brackets while typing in Insert mode.

## Layout

| Path | Contents |
| --- | --- |
| `plugin/engine` | The Vim engine: pure Kotlin, no IntelliJ Platform dependencies. Also holds the conformance runner and the benchmark. |
| `plugin/frontend` | The editor integration and the status bar mode widget. |
| `plugin/ide` | The plugin descriptor, packaging and IDE tests. |
| `harness` | `gen.py` and `driver.vim`, which run input cases through real Vim and record the results. |
| `testdata` | Input and gold cases in JSON Lines; the format is described in [`testdata/FORMAT.md`](testdata/FORMAT.md). |

## Setup

The build needs JetBrains Runtime 21. `plugin/gradle.properties` points Gradle at it with two absolute paths
(`org.gradle.java.installations.paths` and `org.gradle.java.home`); change both to the JBR 21 on your machine.

The first build downloads IntelliJ IDEA 2026.2.5, which is several gigabytes.

## Build and run

Run these from `plugin/`:

```bash
./gradlew :ide:buildPlugin   # plugin zip in ide/build/distributions
./gradlew :ide:runIde        # an IDE with the plugin installed
./gradlew :ide:runIde -PsplitMode=true   # the same in Remote Development split mode
./gradlew test               # unit and IDE tests
```

## Conformance and benchmarks

```bash
./gradlew :engine:conformance   # every gold case through the engine; report in build/conformance
./gradlew :engine:bench         # per-key latency on large buffers; report in build/bench
perf-baseline/check.sh          # the conformance result must match the saved baseline exactly
```

Each conformance run and benchmark run is logged in `plugin/conformance-history.jsonl` and
`plugin/bench-history.jsonl`.

## Recording new gold cases

Gold files are produced by real Vim, never written by hand:

```bash
python3 harness/gen.py testdata/<group>/<suite>.in.jsonl
```

`gen.py` uses the Vim binary at `vim-src/src/vim` when it exists and the system `vim` otherwise. The Vim
checkout is not part of this repository. The existing gold files were recorded with Vim 9.2.1531:

```bash
git clone https://github.com/vim/vim.git vim-src
git -C vim-src checkout 3db023a9e9228e86727348010959108cbf2dc9f7
(cd vim-src && ./configure && make)
```

The tools in `testdata/vim-tests/tools`, which extract cases from Vim's own test suite, need this checkout too.
