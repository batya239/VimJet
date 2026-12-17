# Test data format (v2)

Every test case is "start from this buffer and cursor, type these keys, expect
this buffer, cursor and editor state". Expected results are never written by
hand: they are produced by running the case through real Vim
(`harness/gen.py`), so Vim is the oracle.

## Files

    testdata/<group>/<suite>.in.jsonl        input cases, written by people/agents
    testdata/<group>/<suite>.gold.jsonl      input + Vim's result, written by gen.py
    testdata/<group>/<suite>.rejected.jsonl  cases Vim could not run, with `reason`

One JSON object per line (JSON Lines, UTF-8). Groups: `smoke/` (harness
self-test), `vim-tests/` (extracted from Vim's own test suite), `generated/`
(written or generated for this project).

    python3 harness/gen.py testdata/<group>/<suite>.in.jsonl

It is resumable: ids already present in the gold file are skipped (`--force`
re-runs them). It uses `vim-src/src/vim` when that binary exists, otherwise the
system `vim`; the version is recorded in each gold case.

## Input case

| Field | Required | Meaning |
|---|---|---|
| `id` | yes | Unique within the suite. Short, descriptive, kebab-case. |
| `before` | yes | Buffer as a list of lines (no `\n` inside a line). Exactly one cursor marker `‸` (U+2038) placed immediately before the character the cursor is on. On an empty line the marker is the whole line. The marker may not sit after the last character of a non-empty line. |
| `keys` | yes | Keys to type, starting in Normal mode, in Vim key notation: `dw`, `ciwfoo<Esc>`, `<C-v>jlx`, `:%s/a/b/g<CR>`. A literal `<` is written `<lt>`. Keys are typed as by a user, with no mappings defined. |
| `options` | no | List of arguments for `:set`, applied before the keys: `["shiftwidth=4", "expandtab"]`. |
| `size` | no | `[rows, columns]` of the window. Needed for anything that depends on the screen (`H` `M` `L`, scrolling, `gj`). Default 23 x 80, but do not rely on the default. |
| `source` | no | Where the case comes from, e.g. `test_normal.vim:Test_normal11_showcmd`. |
| `tags` | no | List of free-form labels, e.g. `["motion", "word"]`. The tag `expect-fail` marks a case that deliberately fails (its gold has `state.aborted` and/or a non-empty `state.error`). |
| `registers` | no | (harness 2) Registers to preset before the keys: `{"a": {"text": ["foo"], "type": "v"}}`. Names: `a`-`z`, `0`-`9`, `-`, `/`, `"`. `type` is `v` (default), `V`, or `b`/`b<width>`, as in `state.registers`. Presetting `"` writes register `0` too (that is what the unnamed register points to). |
| `marks` | no | (harness 2) Marks to preset before the keys: `{"a": [line, column]}`, 1-based character column. Names: `a`-`z`, `'`, `<`, `>`, `[`, `]`. |

`keys` may contain the pseudo key `<CP>` (harness 2): a **checkpoint**. It
types nothing; Vim's state at that point is recorded in the gold field
`checkpoints` (see below). Allowed between complete Normal/Visual mode
commands, and inside Insert, Replace and command-line mode. Not allowed
between an operator and its motion, between a count/register prefix and its
command (it would cancel them), directly after `<C-o>` in Insert mode (it would
count as the one Normal mode command), or while recording a macro (it would
be recorded). Checkpoints are almost, but not perfectly, neutral: all 639
generated cases with checkpoints were re-run without them and 635 gave the
same final state. Known side effects: a checkpoint taken while in Insert mode
can change the column of the `.` mark and of the last change-list entry, and
a checkpoint directly after a counted macro (`2@q<CP>`) can raise
`state.undo` numbers by one. Text, cursor, mode and registers were never
affected. `testdata/generated/tools/check_cp.py` repeats this check.

Option values of the baseline that differ from what many users have through
`defaults.vim` or a vimrc (these are Vim's built-in defaults; cases that need
another value say so in `options`): `nrformats=bin,octal,hex` (so `007` is
octal), `joinspaces` on (two spaces after `.` `!` `?` when joining),
`formatoptions=tcq` (no `j`), `backspace=indent,eol,start`, `whichwrap=b,s`,
`startofline` on, `wrapscan` on, `magic` on, `noignorecase`, `nosmartcase`,
`noincsearch`, `nohlsearch`, `selection=inclusive`, `virtualedit=`,
`shiftwidth=8`, `tabstop=8`, `softtabstop=0`, `noexpandtab`, `nosmarttab`,
`noautoindent`, `textwidth=0`, `scrolloff=0`, `sidescroll=0`, `wrap` on,
`iskeyword=@,48-57,_,192-255`, `matchpairs=(:),{:},[:]`,
`cpoptions=aABceFsz`, `undolevels=1000`,
`comments=s1:/*,mb:*,ex:*/,://,b:#,:%,:XCOMM,n:>,fb:-`.

Rules for writing cases:

- `keys` must be made of complete commands. They may deliberately *end* in
  Insert, Visual, operator-pending or command-line mode (that mode is then
  recorded), but must not end in the middle of a key sequence that waits for an
  argument (`f`, `r`, `m`, `"`, `<C-v>` in Insert mode, ...).
- Hidden state is tested with sequences: `yw` then `P`, `fx` then `;`, a change
  then `.`, `qa...q@a`.
- In cases with `size`, put the cursor marker on a line that is on screen when
  the window shows the buffer from line 1 (simplest: line 1) and scroll with
  keys (`20Gzt`). Where Vim puts the window for a cursor that starts far down
  the buffer is not something another implementation should have to copy.
- Do not use a backwards Ex range (`:5,2d`): Vim asks "Backwards range given,
  OK to swap (y/n)?" and the answer would be taken from the rest of the keys.
- Do not use anything that leaves the single buffer or touches the outside
  world: files, other windows/tabs, shell commands, the clipboard registers
  `*` and `+`, timers, plugins, Vimscript beyond simple Ex commands.

## Gold case

The input fields plus:

| Field | Meaning |
|---|---|
| `after` | Buffer lines with the `‸` marker at the cursor. In Insert mode the cursor can be after the last character, so the marker can be at the end of a line. |
| `state.mode` | `mode(1)` when the keys finished: `n`, `i`, `R`, `v`, `V`, `no`, `c`, `niI`, ... Blockwise Visual is written `b` (Select blockwise `B`) instead of a control character. |
| `state.cursor` | `[line, column]`, 1-based, column counted in characters (not bytes). |
| `state.curswant` | Column the cursor wants to keep on vertical moves; `-1` means "end of line" (after `$`). |
| `state.registers` | Non-empty registers among `"`, `0`-`9`, `a`-`z`, `-`, `/`, `.`, `:`. Each is `{"text": [lines], "type": "v" \| "V" \| "b<width>"}`. |
| `state.marks` | Set marks among `a`-`z`, `[`, `]`, `<`, `>`, `^`, `.`, `'` as `[line, column]` (characters). |
| `state.visual` | Only in Visual/Select mode: `{"start": [l, c], "end": [l, c]}` (start is the other end of the selection, end is the cursor). |
| `state.cmdline` | Only in command-line mode: type character plus text, e.g. `:s/a`. |
| `state.topline` | First buffer line shown in the window. Only meaningful when `size` is given. |
| `state.error` | Vim's last error message (`v:errmsg`), empty when none. |
| `state.aborted` | Present and `true` when the *last* command of `keys` failed in a way that made Vim throw away the pending snapshot key (for example `fz` with no `z`). The recorded state is what Vim settled in. This flag is a weak signal: many failing commands do not set it (`h` in column 1), and a command failing in the *middle* of `keys` never does. Keys are fed as typed text, so, exactly as for a user typing them, a failed command does **not** discard the keys after it (`fzix<Esc>` still inserts `x`). Use `state.beep` to know whether something failed. |
| `state.beep` | (harness 2) Present and `true` when Vim rang the bell at least once while executing `keys`: a command failed (`h` in column 1, `fz` without a `z`, `u` with nothing to undo, an operator with a failing motion) or `<Esc>` was typed in Normal mode with nothing to cancel. Ex errors such as E486 do not ring the bell; they set `state.error`. A case that was *meant* to succeed and has `beep`, `aborted` or a non-empty `error` is a bad case; deliberate ones carry the tag `expect-fail`. |
| `vim` | Vim version number that produced the result (`v:versionlong`). |
| `harness` | Harness revision that produced the result. Absent = revision 1. See "Harness revisions". |
| `checkpoints` | (harness 2) Only when `keys` contains `<CP>`: one `{"after": [...], "state": {...}}` object per checkpoint reached, in order, with exactly the same shape as the final `after`/`state`. When the case aborted before a checkpoint, the list is shorter than the number of `<CP>` in `keys`. |

Additional `state` fields written by harness revision 2:

| Field | Meaning |
|---|---|
| `state.undo` | `{"seq_cur": n, "seq_last": n}` from `undotree()`: number of the current undo state and the highest change number ever used. Both are 0 before the first change; every undoable change (undo block) adds one to `seq_last`; `u` lowers `seq_cur`. |
| `state.jumps` | `{"list": [[line, col], ...], "idx": n}` from `getjumplist()`: the jump list, oldest first, and the current position in it (`idx == len(list)` when not travelling with `CTRL-O`). Columns are 1-based characters. |
| `state.changes` | Same shape, from `getchangelist()`: the change list used by `g;` and `g,`. |
| `state.searchforward` | Only when there is a last search pattern: `1` when the last search direction is forward (`n` goes down), `0` when backward (`v:searchforward`). |
| `state.charsearch` | Only after an `f`/`t`/`F`/`T`: `{"char": "x", "forward": 1, "until": 0}` (`getcharsearch()`), the state `;` and `,` use. |
| `state.view` | `{"leftcol", "skipcol", "winline", "wincol", "botline"}`: first displayed column with 'nowrap', characters skipped in the top line, screen row and column of the cursor in the window (1-based), last buffer line shown. Only meaningful when `size` is given. |

## Comparing an implementation against gold

Compare in tiers, so that reports can say how far an implementation gets:

1. **text**: `after` with the marker removed.
2. **cursor**: marker position (equivalently `state.cursor`).
3. **mode**: `state.mode` (comparing only the first character is acceptable as a
   weaker check).
4. **registers**: `"`, `0`-`9`, `a`-`z`, `-`.
5. **extended**: `curswant`, `visual`, marks `a`-`z` `<` `>`, registers `/` `.`
   `:`, `cmdline`, `topline`, whether `error` is empty, `beep` (harness 2).

6. **history** (harness 2, optional): `state.undo`, `state.jumps`,
   `state.changes`, `state.searchforward`, `state.charsearch`, `state.view`,
   marks `[` `]` `.` `^` `'`, and `checkpoints` (each compared like a final
   result).

Known noise, do not compare: the exact text of `error`. In gold files without
a `harness` field (revision 1) the marks `'`, `.`, `[`, `]`, `^` can already be
set by the harness filling the buffer before the keys run; from revision 2 on
the buffer is loaded without leaving any trace, so these marks are set only by
the keys. An unset `'` mark is reported by Vim as `[1, 1]`.

## Harness revisions

- **1**: initial version.
- **2**: buffer is filled without side effects (no `'.` `'[` `']` marks, empty
  change list and jump list); input fields `registers`, `marks`; `<CP>`
  checkpoints; `state.undo`, `state.jumps`, `state.changes`,
  `state.searchforward`, `state.charsearch`, `state.view`, `state.beep`; gold
  field `harness`. All fields of revision 1 keep their meaning and values, except
  that the setup noise in the marks is gone.

- **3**: Vim runs with no terminal key codes at all (`term=dumb`, mouse and
  focus codes cleared). In revisions 1 and 2 typed text that happened to look
  like a terminal escape sequence was not executed as commands: `<Esc>]]` and
  `<Esc>]p` were swallowed as an OSC response (the case then ended with
  `aborted`), `<Esc>OA` was read as the `<Up>` key, `<Esc>[2~` as `<Insert>`.
  Gold made by revision 1 or 2 from keys that contain `<Esc>` directly
  followed by `[`, `]`, `O` or `P` should be regenerated. Nothing else
  changes.

## Generated suites

`testdata/generated/` holds suites written for this project:

- systematic suites, one module per area in `testdata/generated/tools/suites/`,
  built with `python3 testdata/generated/tools/build.py NAME...` (or `--all`).
  `build.py` writes `NAME.in.jsonl`, runs `harness/gen.py`, checks Vim's
  verdict (a case that fails without being a declared boundary probe or
  carrying `expect-fail` is reported as BAD) and updates the manifest;
- seeded random suites made by `testdata/generated/tools/randgen.py`
  (`--seed`, `--count`, `--profile`), which composes random buffers and
  random valid command sequences from a grammar;
- `testdata/generated/progress.json`, the manifest: one entry per finished
  suite with its area, case/gold/rejected counts, how many cases beep, abort
  or raise an error, and notes;
- `testdata/generated/tools/peek.py SUITE -n 20`, a compact viewer for
  reviewing gold cases.
