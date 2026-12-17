"""Dot repeat and macros."""
from lib import place, slug

AREA = "repeat"
TAGS = ["repeat"]
NOTES = ". after every kind of change, with counts (count replaces, not multiplies), with registers; . after Visual-mode operators; . and text objects/search motions; q/@/@@/@: macros, recursive and aborted macros, counts, appending, macro + dot; & g& :&& :~"

B = ["one two three four five six", "seven eight nine ten", "alpha beta gamma delta", "x y z", "", "last line here"]
CHANGES = ["x", "3x", "X", "dw", "2dw", "d2w", "dd", "2dd", "D", "de", "db", "d$", "dfe", "dte", "diw", "daw", "d/e<CR>", "dj", "dip",
           "cwX<Esc>", "c2wX<Esc>", "cwX Y<Esc>", "ciwZ<Esc>", "ceX<Esc>", "C!<Esc>", "ccnew<Esc>", "sQ<Esc>", "2sQ<Esc>", "SQ<Esc>",
           "ix<Esc>", "3ix<Esc>", "ax<Esc>", "Ax<Esc>", "Ix<Esc>", "ox<Esc>", "Ox<Esc>", "2ox<Esc>", "ia<CR>b<Esc>", "ia<BS>b<Esc>",
           "rx", "3rx", "Rab<Esc>", "~", "3~", "g~w", "guw", "gUiw", "g~~", "g??", "J", "3J", "gJ", ">>", "<lt><lt>", "2>>", ">j", ">ip",
           "p", "P", "2p", "gp", "]p", "yyp", "<C-a>", "5<C-a>", "<C-x>", "vd", "vlld", "ved", "Vd", "Vjd", "<C-v>jld", "vly", "veU", "vjJ", "Vj>",
           "veyp", "viwp", "<C-v>jIx<Esc>", "<C-v>jAx<Esc>", "<C-v>jlcx<Esc>", "<C-v>jrx", "vllrx", "ve~", "\"adw", "\"ayw\"ap", "\"_dw", "gqq",
           "==", "dvj", "dVw", "i<C-r>\"<Esc>", "ix<Left>y<Esc>", "ix<C-o>ly<Esc>", "A<C-w>z<Esc>", "cwa<CR>b<Esc>", "d}", "c}X<Esc>", "y$",
           "yw", "xu", ":s/e/E/<CR>", "gi!<Esc>", "gJgJ", "dd.", "x.", "ylvp"]
FOLLOW = [".", "..", "2.", "3.", "w.", "j.", "$.", "0.", "j0.", "u.", "w2.", "G.", ".u", "..uu", "jw.", "w.w.", "5.", ".j."]


def build(s):
    for l, c in ((0, 4), (1, 0), (2, 8)):
        b = place(B, l, c)
        for ch in CHANGES:
            for f in FOLLOW:
                s.m("dot-%s-%s-%d" % (slug(ch), slug(f), l + 1), b, ch + f, ["dot"], registers={'"': {"text": ["PUT "], "type": "v"}})
    s.thin(0.1)
    h = s.c
    T = ["‸a b c d e f g h i j k l m n o p"]
    h("dot-count-replaces-original", T, "2dw3.", ["dot", "count"])
    h("dot-count-remembered", T, "2dw3..", ["dot", "count"])
    h("dot-keeps-original-count", T, "3dw.", ["dot", "count"])
    h("dot-count-on-motion-and-operator", T, "2d2w.", ["dot", "count"])
    h("dot-new-count-with-both-counts", T, "2d2w3.", ["dot", "count"])
    h("dot-nothing-to-repeat", T, ".", ["dot", "expect-fail"])
    h("dot-does-not-repeat-motion", T, "ww.", ["dot", "expect-fail"])
    h("dot-does-not-repeat-yank", T, "xyw.", ["dot"])
    h("dot-does-not-repeat-undo", T, "xxu.", ["dot"])
    h("dot-after-ex-normal-repeats-its-change", T, "x:normal dw<CR>.", ["dot"])
    h("dot-repeats-change-made-by-ex-normal", T, ":normal x<CR>.", ["dot"])
    h("dot-does-not-repeat-colon-cmd", T, "x:s/b/B/<CR>.", ["dot"])
    h("dot-repeats-insert-with-register-insert-literally", T, "ywA <C-r>0<Esc>x0yiw$.", ["dot"])
    h("dot-uses-named-register-again", T, "\"adw\"bdw.\"ap", ["dot", "register"])
    h("dot-with-different-register", T, "\"adw\"b.", ["dot", "register"])
    h("dot-put-named-register", T, "\"ayw\"ap.", ["dot", "register"])
    h("dot-search-motion-repeats-search", T, "d/c<CR>.", ["dot", "search"])
    h("dot-search-motion-uses-new-pattern", T, "d/c<CR>/g<CR>0.", ["dot", "search"])
    h("dot-f-motion-keeps-own-char", ["‸1a2a3b4a5"], "dfafb.", ["dot", "find"])
    h("dot-semicolon-uses-latest-find", ["‸a c b c d h e c f h g"], "fcd;fh.", ["dot", "find"])
    h("dot-after-visual-char-same-length", T, "vlld$.", ["dot", "visual"])
    h("dot-after-visual-multiline", ["‸abc def", "ghi jkl", "mno pqr", "stu vwx", "yz"], "vjld.", ["dot", "visual"])
    h("dot-after-visual-line-count", ["‸a", "b", "c", "d", "e", "f"], "Vjd.", ["dot", "visual"])
    h("dot-after-visual-to-eol", ["‸abc def", "ghi jkl", "mno"], "wv$dj0.", ["dot", "visual"])
    h("dot-after-visual-iw", ["‸abc defgh ijklmno"], "viwdw.", ["dot", "visual"])
    h("dot-after-A-on-other-line", ["‸a", "bb", "ccc"], "A;<Esc>j.j.", ["dot"])
    h("dot-after-cw-different-word-length", ["‸a bbbb cc"], "cwX<Esc>ww.", ["dot"])
    h("dot-after-ciw-on-space", ["‸a bbbb cc"], "ciwX<Esc>l.", ["dot"])
    h("dot-after-o-with-autoindent", ["  ‸a", "\tb"], "ox<Esc>j.", ["dot", "autoindent"], options=["autoindent"])
    h("dot-after-insert-with-arrow-only-last-part", T, "iab<Left>cd<Esc>w.", ["dot"])
    h("dot-after-insert-ctrl-o", T, "iab<C-o>wcd<Esc>w.", ["dot"])
    h("dot-after-count-insert-ctrl-c", T, "3ix<C-c>w.", ["dot"])
    h("dot-after-replace-count", T, "2Rxy<Esc>w.", ["dot"])
    h("dot-after-J-count", ["‸a", "b", "c", "d", "e", "f"], "3J.", ["dot"])
    h("dot-after-tilde-wraps-no", ["‸ab", "cd"], "5~j0.", ["dot"])
    h("dot-after-ctrl-a-count", ["‸1 x 10"], "5<C-a>w.", ["dot"])
    h("dot-after-ctrl-a-new-count", ["‸1 x 10"], "5<C-a>w2.", ["dot"])
    h("dot-after-p-count", ["‸ab"], "yl3p.", ["dot"])
    h("dot-after-dd-at-end", ["a", "b", "‸c"], "dd..", ["dot"])
    h("dot-after-failed-change-keeps-old", T, "xdfZ.", ["dot", "expect-fail"])
    h("dot-after-cancelled-operator-keeps-old", T, "xd<Esc>.", ["dot"])
    h("dot-after-insert-nothing", T, "xi<Esc>.", ["dot"])
    h("dot-after-a-nothing", T, "xa<Esc>l.", ["dot"])
    h("dot-does-not-repeat-ex-substitute", ["‸a a a", "a a"], ":s/a/b/<CR>j.", ["dot", "expect-fail"])
    h("dot-does-not-repeat-amp", ["‸a a a", "a a"], ":s/a/b/<CR>j&.", ["dot", "amp", "expect-fail"])
    h("dot-inside-macro", T, "xqa.wq@a", ["dot", "macro"])
    h("dot-after-macro-repeats-last-change-in-macro", T, "qadwxq@a.", ["dot", "macro"])
    h("dot-with-text-object-count", ["‸a b c d e f"], "d2aw.", ["dot"])
    h("dot-ip", ["‸a", "", "b", "", "c"], "dap.", ["dot"])
    h("dot-ci-quote", ["‸\"a\" \"b\" \"c\""], "ci\"X<Esc>f\"f\".", ["dot"])
    h("dot-g-tilde-motion", T, "g~2ww.", ["dot"])
    h("dot-shift-count", ["‸a", "b", "c", "d"], "2>>j.", ["dot"])
    h("dot-gq", ["‸aaa bbb ccc ddd", "", "eee fff ggg hhh"], "gqqGgqq", ["format"], options=["textwidth=8"])
    h("dot-gqip", ["‸aaa bbb ccc ddd", "", "eee fff ggg hhh"], "gqipG.", ["dot", "format"], options=["textwidth=8"])
    # macros
    M = ["‸one two three four five six seven", "a b c d e", "1 2 3 4 5"]
    for keys in ("qadwq@a", "qadwq2@a", "qadwq@a@@", "qadwq@a3@@", "qadwqj@a", "qaxjq@a@a", "qaA!<Esc>jq@a@@", "qaiab<Esc>q@a", "qa0f xq@a@a",
                 "qaq@a", "qadwq@b", "@a", "@@", "qadwqu@a", "qadwq@au", "qadwq@auu", "qa2dwq3@a", "qaqqadwq@a", "qadwqqAxq@a", "qadwqqbx@aq@b",
                 "qaddjq4@a", "qa/e<CR>xq@a@@", "qafzxq@a", "qafzxqdw", "qaxfzxxq@a", "qajxq5@a", "qayiwPq@a", "qa:s/o/0/<CR>q@a", "qa:s/o/0/<CR>jq@a@@",
                 "qaveyPq@a", "qaI<C-r>\"<Esc>q@a", "qaxq:normal @a<CR>", "qaxq:2,3normal @a<CR>", "qaxqj@aG@@", "qadwq:@a<CR>", "qqxq@q@@@@",
                 "qaxq@a.", "qaxxq@a.", "qai<C-v>".replace("<C-v>", "") + "x<Esc>q@a", "qadwq\"ap", "qaxq:s/t/T/<CR>@:", ":s/o/0/<CR>j@:@@",
                 "qajq@a@a@a", "qawq4@ax", "qa<C-a>q@a@@", "qarXlq10@a", "qaq", "qa", "qadw", "qaxqqa", "qAxq", "q1xq@1", "qaxq@A"):
        s.m("macro-%s" % slug(keys), M, keys, ["macro"])
    h("macro-recursive-stops-on-failure", ["‸a1", "b2", "c3", "d4"], "qaqqaxj@aq@a", ["macro", "expect-fail"])
    h("macro-count-stops-on-failure", ["‸a", "b", "c"], "qaxjq9@a", ["macro", "expect-fail"])
    h("macro-register-content-recorded", ["‸a b"], "qaiX<Esc>wq", ["macro", "register"])
    h("macro-recording-mode", ["‸a b"], "qa", ["macro"])
    h("macro-preset-register", ["‸a b c"], "@m", ["macro", "preset"], registers={"m": {"text": ["dwdw"], "type": "v"}})
    h("macro-preset-linewise-register-runs-with-cr", ["‸a b c", "d"], "@m", ["macro", "preset"], registers={"m": {"text": ["dw"], "type": "V"}})
    h("macro-preset-multi-line-register", ["‸a b c", "d e f", "g"], "@m", ["macro", "preset"], registers={"m": {"text": ["dw", "dw"], "type": "V"}})
    h("macro-at-colon-count", ["‸a a a a", "a a a a"], ":s/a/b/<CR>3@:", ["macro"])
    # & and friends
    S = ["‸foo foo foo", "foo Foo foo", "bar foo"]
    for keys in (":s/foo/X/<CR>j&", ":s/foo/X/g<CR>j&", ":s/foo/X/g<CR>j:&&<CR>", ":s/foo/X/<CR>jg&", ":s/foo/X/g<CR>ug&", ":s/foo/X/<CR>:%&<CR>",
                 ":s/foo/X/<CR>:%&g<CR>", ":s/foo/X/i<CR>j&", ":s/foo/X/i<CR>j:&&<CR>", ":s/foo/X/<CR>/bar<CR>:~<CR>", ":s/foo/X/<CR>/bar<CR>&",
                 ":s/foo/X/<CR>/bar<CR>:&r<CR>", ":s/foo/X/<CR>j:s<CR>", ":s/foo/X/<CR>j:s g<CR>".replace("s g", "sg"), ":s/foo/X/<CR>:2,3&&<CR>",
                 ":s/foo/X/<CR>j3&", ":s/foo/X/<CR>:2s//Y/<CR>", ":s/foo/X/<CR>/bar<CR>:s//Y/<CR>", ":s/foo/X/<CR>j:s/Foo/~~/<CR>", "&", "g&",
                 ":s/foo/X/<CR>j:&&|&&<CR>".replace("|&&", ""), ":s/o/0/g<CR>jj&", ":s/foo/&&/<CR>j&", ":s/foo/X/<CR>j:s//\\~/<CR>".replace("\\\\", "\\")):
        s.m("amp-%s" % slug(keys), S, keys, ["amp", "substitute"])
