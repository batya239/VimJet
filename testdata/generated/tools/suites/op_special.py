"""Documented special cases of operators (change.txt, motion.txt)."""
from lib import place, slug, allpos, somepos

AREA = "operator"
TAGS = ["operator", "special"]
NOTES = "(matrix thinned to 55% by id hash) cw/cW like ce, dw on last word, exclusive->inclusive and ->linewise adjustments (o_v rules), dd/cc/yy/>>/<</==/g~~/guu/gUU/g?? doubled forms with counts, counts on operator and motion, x X D C S s Y, register side effects"

W = ["foo bar  baz", "  qux", "", "a.b c", "x"]


def build(s):
    # cw / cW / dw / yw / cw on blanks, everywhere
    for l, c in allpos(W):
        b = place(W, l, c)
        for keys in ("cwX<Esc>", "cWX<Esc>", "ceX<Esc>", "dw", "dW", "de", "yw", "c2wX<Esc>", "2cwX<Esc>", "d2w", "2dw", "d3w",
                     "2d2w", "c3wX<Esc>", "dwP", "ywP", "cwX<Esc>.", "dw.", "db", "cbX<Esc>", "dge", "cgeX<Esc>", "d2b"):
            s.m("word-%s-%d.%d" % (slug(keys), l + 1, c + 1), b, keys, ["cw"] if keys[0] == "c" else [])
    # doubled operators with counts on lines
    L = ["  one", "two", "\tthree", "", "five 5", "six"]
    for l in range(len(L)):
        b = place(L, l, min(2, max(len(L[l]) - 1, 0)))
        for keys in ("dd", "2dd", "d2d", "3dd", "2d2d", "9dd", "cc X<Esc>", "2ccX<Esc>", "c2cX<Esc>", "yy", "2yy", "y2y", "Y", "2Y",
                     "yyP", "2yyp", "ddp", "ddP", "dd.", "2dd.", "dd2.", "S X<Esc>", "2SX<Esc>", "D", "2D", "3D", "C X<Esc>",
                     "2CX<Esc>", ">>", "2>>", ">2>", "<lt><lt>", "3<lt><lt>", "==", "2==", "g~~", "2g~~", "g~g~", "guu", "gUU",
                     "2gUU", "gugu", "gUgU", "g??", "g?g?", "2g??", "gqq", "2gqq", "gqgq", "gww", "J", "2J", "3J", "gJ", "3gJ",
                     "x", "3x", "9x", "X", "3X", "9X", "s X<Esc>", "3sX<Esc>", "9sX<Esc>", "~", "3~", "9~", "rZ", "3rZ", "9rZ",
                     "xp", "Xp", "ddu", "ddup", "yyjp", "dj", "dk", "d2j", "cjX<Esc>", "ckX<Esc>", "yj", "yk", ">j", "<lt>j",
                     "dG", "dgg", "cGX<Esc>", "yG", "ygg", "d$", "d0", "d^", "c$X<Esc>", "c0X<Esc>", "c^X<Esc>", "y$", "y0", "y^",
                     "d_", "c_X<Esc>", "y_", "d2_", "D.", "x.", "3x.", "x3.", "dvj", "dVl", "d<C-v>j", "yvj", "cvjX<Esc>"):
            s.m("line-%s-%d" % (slug(keys), l + 1), b, keys, ["linewise"] if keys[-1:] in "dycYS" else [])
    # exclusive motion ending in column 1 becomes inclusive / linewise (o_v rules in motion.txt)
    P = ["  first", "second", "", "third x", "  fourth", "", "", "fifth"]
    for l, c in ((0, 0), (0, 2), (0, 4), (1, 0), (1, 3), (3, 0), (3, 6), (4, 0), (4, 2), (4, 3), (7, 2)):
        b = place(P, l, c)
        for keys in ("d}", "d{", "y}", "y{", "c}X<Esc>", "c{X<Esc>", "d)", "d(", "dw", "d2w", "d3w", "d5w", "dW", "db", "d2b",
                     "d/third<CR>", "d/^third<CR>", "d/fourth<CR>", "d?second<CR>", "d?first<CR>", "d/fifth/e<CR>", "d/^$<CR>",
                     "y/third<CR>", "c/third<CR>X<Esc>", "d`a", "d'a", "y`a", "c`aX<Esc>", "dv}", "dV}", "dv/third<CR>",
                     "d2}", "d2{", "dj", "dvj", "dk", "dvk", "d]]", "d[[", "dG", "dvG", "dgg", "dvgg", "d<C-v>}", "d2)"):
            s.m("excl-%s-%d.%d" % (slug(keys), l + 1, c + 1), b, keys, ["exclusive-adjust"], marks={"a": [4, 1]})
    # hand-written specials
    s.c("cw-on-blank-changes-one-blank", ["a‸   b"], "cwX<Esc>", ["cw"])
    s.c("cw-count-on-blank", ["a‸   b c"], "2cwX<Esc>", ["cw"])
    s.c("cw-last-char-of-word", ["fo‸o bar"], "cwX<Esc>", ["cw"])
    s.c("cw-single-char-word", ["a ‸b c"], "cwX<Esc>", ["cw"])
    s.c("cW-punct", ["‸a.b,c d"], "cWX<Esc>", ["cw"])
    s.c("cw-punct", ["‸a.b,c d"], "cwX<Esc>", ["cw"])
    s.c("cw-end-of-line-count", ["one ‸two", "three four"], "c2wX<Esc>", ["cw"])
    s.c("cw-does-not-eat-newline", ["one ‸two", "three"], "cwX<Esc>", ["cw"])
    s.c("dw-last-word-keeps-newline", ["one ‸two", "three"], "dw", ["dw"])
    s.c("dw-last-word-trailing-space", ["one ‸two  ", "three"], "dw", ["dw"])
    s.c("d2w-last-word-joins", ["one ‸two", "three four"], "d2w", ["dw"])
    s.c("dw-on-empty-line", ["one", "‸", "two"], "dw", ["dw"])
    s.c("dw-on-last-empty-line", ["one", "‸"], "dw", ["dw"])
    s.c("d2w-over-empty-line", ["one ‸two", "", "three"], "d2w", ["dw"])
    s.c("d3w-over-empty-line", ["one ‸two", "", "three four"], "d3w", ["dw"])
    s.c("dw-whitespace-only-to-eol", ["one‸   ", "two"], "dw", ["dw"])
    s.c("yw-last-word", ["one ‸two", "three"], "yw", ["dw"])
    s.c("dw-indent-next-line", ["one ‸two", "   three"], "dw", ["dw"])
    s.c("d2w-indent-next-line", ["one ‸two", "   three four"], "d2w", ["dw"])
    s.c("dd-last-line-cursor-up", ["one", "  two", "‸three"], "dd", ["dd"])
    s.c("dd-only-line", ["‸only"], "dd", ["dd"])
    s.c("dd-only-line-put", ["‸only"], "ddp", ["dd"])
    s.c("dd-count-too-big", ["one", "‸two", "three"], "5dd", ["dd"])
    s.c("dd-cursor-first-nonblank", ["o‸ne", "   two"], "dd", ["dd"])
    s.c("cc-keeps-indent-with-ai", ["    in‸dented", "x"], "ccnew<Esc>", ["cc", "autoindent"], options=["autoindent"])
    s.c("cc-drops-indent-without-ai", ["    in‸dented", "x"], "ccnew<Esc>", ["cc"])
    s.c("S-keeps-indent-with-ai", ["\tin‸dented", "x"], "Snew<Esc>", ["cc", "autoindent"], options=["autoindent"])
    s.c("cc-count-ai", ["  a‸a", "    bb", "cc"], "2ccnew<Esc>", ["cc", "autoindent"], options=["autoindent"])
    s.c("C-count-joins", ["on‸e", "two", "three"], "2CX<Esc>", ["C"])
    s.c("D-count", ["on‸e", "two", "three"], "2D", ["D"])
    s.c("Y-is-linewise", ["on‸e two"], "Yp", ["Y"])
    s.c("x-count-clamps", ["ab‸cd"], "5x", ["x"])
    s.c("X-count-clamps", ["ab‸cd"], "5X", ["x"])
    s.c("x-on-empty-line", ["a", "‸", "b"], "x", ["x"])
    s.c("x-last-char-cursor-back", ["ab‸c"], "x", ["x"])
    s.c("s-count-past-eol", ["a‸bc", "d"], "9sX<Esc>", ["s"])
    s.c("operator-count-multiplies", ["‸a b c d e f g h"], "2d3w", ["count"])
    s.c("operator-count-register", ["‸a b c d e f g h"], "\"a2d2w\"ap", ["count", "register"])
    s.c("count-before-register", ["‸a b c d e f g h"], "2\"adw\"aP", ["count", "register"])
    s.c("count-zero-is-motion", ["a b‸ c"], "d0", ["count"])
    s.c("count-10w", ["‸a b c d e f g h i j k l"], "d10w", ["count"])
    s.c("d-esc-cancels", ["‸abc def"], "d<Esc>x", ["cancel"])
    s.c("d-count-esc-cancels", ["‸abc def"], "2d<Esc>x", ["cancel"])
    s.c("dd-vs-d-other-op-cancels", ["‸abc", "def"], "dyx", ["cancel", "expect-fail"])
    s.c("y-backward-moves-cursor", ["foo ‸bar"], "yb", ["yank"])
    s.c("y-forward-keeps-cursor", ["foo ‸bar baz"], "yw", ["yank"])
    s.c("yk-moves-to-first-line", ["one", "tw‸o"], "yk", ["yank"])
    s.c("yip-cursor", ["a", "b‸b", "c", "", "d"], "yip", ["yank"])
    s.c("y-brace-back", ["a", "", "b", "c‸c"], "y{", ["yank"])
    s.c("gu-cursor-stays-start", ["FOO B‸AR BAZ"], "guiw", ["case"])
    s.c("gU-backward-cursor", ["foo bar‸ baz"], "gUb", ["case"])
    s.c("tilde-op-needs-tildeop", ["‸foo bar"], "~w", ["case"])
    s.c("tilde-op-with-tildeop", ["‸foo bar"], "~w", ["case", "tildeop", "option"], options=["tildeop"])
    s.c("tilde-tilde-with-tildeop", ["‸foo bar", "baz"], "~~", ["case", "tildeop", "option"], options=["tildeop"])
    s.c("g-tilde-multibyte", ["‸éÀß ǆ ω"], "g~$", ["case", "multibyte"])
    s.c("gU-eszett", ["‸straße"], "gUiw", ["case", "multibyte"])
    s.c("rot13-nonalpha", ["‸Hello, Wörld 123!"], "g??", ["rot13"])
    s.c("shift-count-lines", ["‸a", "b", "c", "d"], "3>>", ["shift"])
    s.c("shift-empty-line-untouched", ["‸a", "", "c"], ">2j", ["shift"])
    s.c("shift-left-partial", ["   ‸a", "\tb", " c"], "<lt>2j", ["shift"])
    s.c("shift-op-count-motion", ["‸a", "b", "c", "d", "e"], "2>2j", ["shift"])
    s.c("d-search-offset-linewise", ["‸one", "two", "three", "four"], "d/thr/+0<CR>", ["search-motion"])
    s.c("d-search-end-inclusive", ["‸one two three"], "d/two/e<CR>", ["search-motion"])
    s.c("d-search-backward", ["one two ‸three"], "d?one<CR>", ["search-motion"])
    s.c("d-search-wraps", ["one two ‸three"], "d/one<CR>", ["search-motion"])
    s.c("d-n", ["‸one two one two one"], "/two<CR>0dn", ["search-motion"])
    s.c("c-star", ["‸foo bar foo"], "c*X<Esc>", ["search-motion"])
    s.c("d-backtick-mark-backward", ["one ‸two three"], "wmaggd`a", ["mark-motion"])
    s.c("d-apostrophe-mark-linewise", ["one", "t‸wo", "three", "four"], "majjd'a", ["mark-motion"])
    s.c("d-semicolon-after-t", ["‸a,b,c,d"], "t,d;", ["find"])
    s.c("dh-at-col1-silent", ["‸abc"], "dh", [])
    s.c("dl-last-char", ["ab‸c"], "dl", [])
    s.c("d-dollar-count", ["a‸b", "cd", "ef"], "d2$", [])
    s.c("d-bar", ["abcdefgh‸i"], "d3|", [])
    s.c("d-bar-forward", ["a‸bcdefghi"], "d6|", [])
    s.c("dk-first-line-fails", ["‸abc", "def"], "dk", ["expect-fail"])
    s.c("dj-last-line-fails", ["abc", "‸def"], "dj", ["expect-fail"])
    s.c("dG-count", ["a", "‸b", "c", "d"], "d3G", [])
    s.c("d-H-L", ["a", "‸b", "c", "d"], "dL", [], size=[10, 40])
    s.c("d-pct", ["x ‸(a (b) c) y"], "d%", [])
    s.c("c-pct-back", ["x (a (b) c‸) y"], "c%X<Esc>", [])
    s.thin(0.55)
