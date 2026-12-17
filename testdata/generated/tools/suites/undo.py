"""Undo, redo, U, undo blocks."""
from lib import place, slug

AREA = "undo"
TAGS = ["undo"]
NOTES = "u CTRL-R U with counts; undo blocks around Insert (arrow keys, <C-g>u, <C-o>), cursor position after undo/redo, undo of each kind of change, branches (g- g+ :undo N :earlier :later by count), undolevels; state.undo (seq_cur/seq_last) and checkpoints"

B = ["one two three", "  four five", "six", "seven eight"]
CHANGES = ["x", "dw", "dd", "D", "cwX<Esc>", "ix<Esc>", "ax<CR>y<Esc>", "ox<Esc>", "Ox<Esc>", "J", "gJ", ">>", "~", "rx", "p", "P", "yyp", "ddp",
           "xp", "3x", "2dd", "dj", "guiw", "g~~", "Rab<Esc>", "A x<Esc>", "I x<Esc>", ":s/o/0/g<CR>", ":%s/e/E/g<CR>", ":2d<CR>", ":m$<CR>",
           ":t.<CR>", ":2,3j<CR>", ":g/e/s/e/E/<CR>", ":normal xx<CR>", "vjd", "Vjd", "<C-v>jld", "<C-v>jIx<Esc>", "viwc!<Esc>", "<C-a>", "dip",
           "ciwab cd<Esc>", "S<Esc>", "cc<Esc>", "xx", "x.", "dw.", "ixy<Esc>.", "qaxq@a", ":sort<CR>", "gqip", "==", "dG", "dgg", "s<CR><Esc>"]
AFTER = ["u", "uu", "u<C-r>", "u<C-r>u", "U", "UU", "Uu", "uU", "u.", "u<C-r><C-r>", "2u", "u2<C-r>", "ug-", "ug+", "g-", "g-g+",
         "jU", "u`.", "u`[", "u``", "uu<C-r><C-r>"]


def build(s):
    for l, c in ((0, 4), (1, 6)):
        b = place(B, l, c)
        for ch in CHANGES:
            for af in AFTER:
                s.m("%s-%s-%d" % (slug(ch), slug(af), l + 1), b, ch + af, ["matrix"], registers={'"': {"text": ["PUT"], "type": "v"}})
    s.thin(0.22)
    h = s.c
    L = ["‸one two three", "four", "five"]
    h("insert-is-one-undo-block", L, "iab cd ef<Esc>u", ["block"])
    h("insert-with-cr-one-block", L, "ia<CR>b<CR>c<Esc>u", ["block"])
    h("insert-arrow-splits-block", L, "iab<Left>cd<Esc>u", ["block"])
    h("insert-arrow-splits-block-uu", L, "iab<Left>cd<Esc>uu", ["block"])
    h("insert-ctrl-g-u-splits", L, "iab<C-g>ucd<Esc>u", ["block"])
    h("insert-ctrl-g-U-left-keeps-block", L, "iab<C-g>U<Left>cd<Esc>u", ["block"])
    h("insert-ctrl-o-splits", L, "iab<C-o>lcd<Esc>u", ["block"])
    h("insert-ctrl-o-change-separate", L, "iab<C-o>xcd<Esc>u", ["block"])
    h("insert-ctrl-o-change-uuu", L, "iab<C-o>xcd<Esc>uuu", ["block"])
    h("insert-home-end-split", L, "iab<End>cd<Home>ef<Esc>uu", ["block"])
    h("insert-up-down-split", L, "jiab<Up>cd<Esc>u", ["block"])
    h("insert-bs-in-block", L, "iabc<BS><BS>d<Esc>u", ["block"])
    h("insert-ctrl-w-in-block", L, "A foo bar<C-w><C-w>z<Esc>u", ["block"])
    h("insert-ctrl-u-in-block", L, "A foo<C-u>z<Esc>u", ["block"])
    h("insert-ctrl-r-in-block", L, "ywA <C-r>0!<Esc>u", ["block"])
    h("count-insert-one-block", L, "3ix<Esc>u", ["block"])
    h("o-with-count-one-block", L, "3ox<Esc>u", ["block"])
    h("cw-is-one-block", L, "cwfoo bar<Esc>u", ["block"])
    h("dot-repeat-separate-blocks", L, "x..uu", ["block"])
    h("count-dot-one-block", L, "x3.u", ["block"])
    h("macro-execution-is-one-undo-block", L, "qaxxxq@au", ["block", "macro"])
    h("macro-undo-then-recorded-commands-one-by-one", L, "qaxxxq@auuu", ["block", "macro"])
    h("normal-cmd-one-block", L, ":normal xxx<CR>u", ["block"])
    h("global-one-block", L, ":g/./s/^/> /<CR>u", ["block"])
    h("global-normal-one-block", L, ":g/./normal Ax<CR>u", ["block"])
    h("visual-block-insert-one-block", L, "<C-v>jjIab<Esc>u", ["block"])
    h("replace-mode-one-block", L, "Rabc<Esc>u", ["block"])
    h("textwidth-wrap-in-block", ["‸aaa bbb"], "A ccc ddd eee<Esc>u", ["block"], options=["textwidth=10"])
    h("autoindent-o-esc-undo", ["  ‸a"], "o<Esc>u", ["block"], options=["autoindent"])
    # cursor after undo / redo
    h("cursor-after-undo-x", ["one tw‸o three"], "xggu", ["cursor"])
    h("cursor-after-undo-dd", ["a", "  ‸b", "c"], "ddggu", ["cursor"])
    h("cursor-after-undo-multi-dd", ["a", "b", "‸c", "d", "e"], "2ddggu", ["cursor"])
    h("cursor-after-undo-insert", ["one ‸two"], "ixyz<Esc>$u", ["cursor"])
    h("cursor-after-undo-append-eol", ["one ‸two"], "Axyz<Esc>0u", ["cursor"])
    h("cursor-after-undo-o", ["a", "‸b", "c"], "ox<Esc>ggu", ["cursor"])
    h("cursor-after-undo-O", ["a", "‸b", "c"], "Ox<Esc>Gu", ["cursor"])
    h("cursor-after-undo-J", ["a", "‸b", "c"], "JGu", ["cursor"])
    h("cursor-after-undo-put-line", ["a", "‸b", "c"], "yypGu", ["cursor"])
    h("cursor-after-undo-substitute-all", ["a", "‸b a", "c a"], ":%s/a/X/<CR>u", ["cursor"])
    h("cursor-after-undo-shift", ["a", "‸b", "c"], ">jGu", ["cursor"])
    h("cursor-after-undo-visual-delete", ["one ‸two three", "four five"], "vjdGu", ["cursor"])
    h("cursor-after-undo-block-delete", ["one ‸two three", "four five six"], "<C-v>jlldGu", ["cursor"])
    h("cursor-after-redo-x", ["one tw‸o three"], "xggu$<C-r>", ["cursor"])
    h("cursor-after-redo-dd", ["a", "  ‸b", "c"], "ddugg<C-r>", ["cursor"])
    h("cursor-after-redo-insert", ["one ‸two"], "ixyz<Esc>u$<C-r>", ["cursor"])
    h("cursor-after-redo-o", ["a", "‸b", "c"], "ox<Esc>ugg<C-r>", ["cursor"])
    h("cursor-after-undo-last-line-deleted", ["a", "b", "‸c"], "ddu", ["cursor"])
    h("cursor-after-undo-cw-multibyte", ["日本 ‸語 x"], "cwab<Esc>0u", ["cursor", "multibyte"])
    h("curswant-after-undo", ["abc‸def", "x"], "xuj", ["cursor"])
    # U
    h("U-undoes-all-on-line", L, "xxxU", ["U"])
    h("U-is-itself-undoable", L, "xxxUu", ["U"])
    h("U-twice-redoes", L, "xxxUU", ["U"])
    h("U-after-moving-away-and-back", L, "xxjkU", ["U"])
    h("U-restores-last-changed-line-from-other-line", L, "xxjxkU", ["U"])
    h("U-other-line-only-last", L, "xxjxxU", ["U"])
    h("U-after-u", L, "xxuU", ["U"])
    h("U-nothing-to-undo", L, "U", ["U", "expect-fail"])
    h("U-after-insert", L, "ia<Esc>ib<Esc>U", ["U"])
    h("U-after-line-join", L, "xJU", ["U"])
    h("U-after-dd-on-next", L, "xjddkU", ["U", "expect-fail"])
    h("U-counts-as-change-for-dot", L, "xxU.", ["U", "repeat"])
    # counts, limits, errors
    h("u-count", L, "xxxx3u", ["count"])
    h("u-count-too-big", L, "xx5u", ["count", "expect-fail"])
    h("redo-count", L, "xxxxuuuu3<C-r>", ["count"])
    h("u-nothing", L, "u", ["expect-fail"])
    h("redo-nothing", L, "x<C-r>", ["expect-fail"])
    h("redo-after-new-change-fails", L, "xux<C-r>", ["expect-fail", "branch"])
    h("undo-at-oldest", L, "xuu", ["expect-fail"])
    # branches / time travel
    h("g-minus-visits-other-branch", L, "xuiA<Esc>g-g-", ["branch"])
    h("g-plus-returns", L, "xuiA<Esc>g-g-g+g+", ["branch"])
    h("ex-undo-N", L, "xxx:undo 1<CR>", ["branch", "ex"])
    h("ex-undo-0", L, "xxx:undo 0<CR>", ["branch", "ex"])
    h("ex-undo-N-other-branch", L, "xuiA<Esc>:undo 1<CR>", ["branch", "ex"])
    h("ex-undo-plain", L, "xx:undo<CR>", ["ex"])
    h("ex-redo", L, "xxu:redo<CR>", ["ex"])
    h("ex-earlier-count", L, "xxxx:earlier 2<CR>", ["branch", "ex"])
    h("ex-later-count", L, "xxxxuuu:later 2<CR>", ["branch", "ex"])
    h("ex-earlier-too-many", L, "xx:earlier 10<CR>", ["branch", "ex"])
    h("g-minus-count", L, "xxxx2g-", ["branch"])
    h("undolevels-zero-toggles", L, "xxxuu", ["option"], options=["undolevels=0"])
    h("undolevels-one", L, "xxxuu", ["option"], options=["undolevels=1"])
    h("undolevels-minus-one-no-undo", L, "xxu", ["option", "expect-fail"], options=["undolevels=-1"])
    h("undo-registers-untouched", L, "dwdwu", ["register"])
    h("undo-restores-mark-on-deleted-line", ["a", "‸b", "c"], "maddu`a", ["marks"])
    h("undo-seq-checkpoints", L, "x<CP>x<CP>u<CP>u<CP><C-r><CP>iz<Esc>", ["checkpoint"])
    h("undo-block-checkpoints-in-insert", L, "ia<CP><Left>b<CP><Esc>u<CP>u", ["checkpoint", "block"])
    h("dot-after-undo-repeats-undone-change", L, "dwu.", ["repeat"])
    h("dot-after-undo-put-numbered", ["‸a", "b", "c", "d"], "dddd\"1pu.", ["repeat"])
