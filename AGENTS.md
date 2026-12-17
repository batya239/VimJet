# AGENTS.md

VimJet is a Vim emulation plugin for IntelliJ-based IDEs. Real Vim is the oracle: the engine is correct when it
produces what Vim produces for the same buffer and keys. See [`README.md`](README.md) for setup.

## Layout

- `plugin/engine`: the Vim engine. Pure Kotlin with no IntelliJ Platform dependencies; keep it that way.
- `plugin/frontend`: the editor integration (`org.vimjet.ide`) and the status bar mode widget.
- `plugin/ide`: the plugin descriptor, packaging and IDE tests.
- `harness`: records what real Vim does (see below).
- `testdata`: input and gold cases. [`testdata/FORMAT.md`](testdata/FORMAT.md) is the specification of the format.
- `vim-src`: an optional checkout of upstream Vim, ignored by git. Never edit it.

## Harness

The harness turns input cases into gold cases by running each one through real Vim.

- `harness/gen.py` reads `X.in.jsonl` and writes `X.gold.jsonl` next to it. Cases Vim could not run go to
  `X.rejected.jsonl` with the reason.
- `harness/driver.vim` runs one case inside Vim and records the resulting buffer, cursor and editor state.
  `gen.py` starts it; do not run it by hand.
- `harness/v1` is the earlier file-per-case harness with its own `run.sh`. New work uses `gen.py`.

```bash
python3 harness/gen.py testdata/<group>/<suite>.in.jsonl [--vim PATH] [-j N] [--force]
```

- It is resumable: ids already in the gold file are skipped. `--force` records them again.
- It uses `vim-src/src/vim` when that binary exists and the system `vim` otherwise. The existing gold files
  were recorded with Vim 9.2.1531, so record with the same version or the results may differ.
- Never write or edit a `.gold.jsonl` file by hand. To change an expected result, change the input case and
  run `gen.py`.
- A change to `driver.vim` changes what is recorded. Follow the "Harness revisions" section of
  `testdata/FORMAT.md`.

Test data groups:

- `testdata/smoke`: the harness self-test.
- `testdata/vim-tests`: cases extracted from Vim's own test suite by the scripts in `testdata/vim-tests/tools`.
  These scripts need `vim-src`.
- `testdata/generated`: suites built from the modules in `testdata/generated/tools/suites` with
  `testdata/generated/tools/build.py NAME`, which also runs `gen.py` and checks Vim's verdict.

## Commands

Run these from `plugin/`:

```bash
./gradlew :engine:test                           # engine unit tests
./gradlew :engine:conformance [-Pfilter=substring]   # gold cases through the engine; report in build/conformance
./gradlew :ide:test                              # IDE tests
./gradlew :engine:bench                          # benchmark; appends a line to bench-history.jsonl
perf-baseline/check.sh                           # conformance must match the saved baseline exactly
```

`:engine:conformance` never fails the build because of failing cases. Read `build/conformance/summary.txt` and
`failures.jsonl` for the result.

## Rules

- When the engine disagrees with a gold case, fix the engine. The gold case is Vim's answer.
- A change must not make a passing conformance case fail. Compare `build/conformance/passed-ids.txt` before and
  after.
- A performance change must not change behaviour: `perf-baseline/check.sh` must report an identical result.
- The first Gradle build downloads IntelliJ IDEA 2026.2.5, which is several gigabytes.
