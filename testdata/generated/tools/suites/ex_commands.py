"""Ex editing commands on ranges."""
from lib import place, slug

AREA = "ex"
TAGS = ["ex"]
DROP_ABORTED = True  # a backwards range makes Vim ask for confirmation, which swallows the end of the keys
NOTES = ":d :y :pu :m :t :co :j :> :< :norm :g :v :sort (flags n x o b f i r u !, /pat/), :k, :=-free, :{range} forms (. $ % 'a /pat/ ?pat? \\/ \\? \\& +n -n ; , counts, :N, :+, :-), | chaining, :undo/:redo, :set forms (inv, !, &, +=, -=, ^=), command-line editing keys; cursor line/column after each"

B = ["one", "  two", "three 3", "", "five", "six 6", "seven", "eight 8", "nine", "ten"]
RANGES = ["", ".", "$", "%", "3", "2,4", ".,$", "1,.", ".,+2", "-1,+1", "+2", "-", "+", "++", "--", "'a", "'a,'b", "'a,.", "/five/", "?one?", "/six/,/nine/", "/t/;/t/",
          ".;+2", "2;+2", "/five/+1", "/five/-1", "$-2", "$-2,$", "1,$", ",3", "3,", ";3", ",", "0", "0,2", "11", "5,2", ".+1", "2+1", "/e/;//;//", "\\/", "?t??t?",
          ".-2,.+2", "4,4", "$,$", "'b,$", ".,'b", "+1,+3", "/zzz/", "'q", "1;/t/;+1", "% ", " 2 , 4 ".strip(), "2,4,6", "2;4;6", "/i/;+1;+1"]
CMDS = ["d", "y|pu", "j", ">", "<lt>", "m0", "m$", "t.", "co0", "t$", "normal Ax", "s/e/E/", "normal! 0x", "d x|pu x", "j!", "m.", "t0", "le", ">>",
        "y a|$pu a", "g/e/d", "k z|'zd"]


def build(s):
    for l, c in ((4, 2), (0, 0), (9, 1)):
        b = place(B, l, c)
        for r in RANGES:
            for cmd in CMDS:
                keys = ":%s%s<CR>" % (r, cmd)
                if r == "5,2":
                    continue  # backwards range asks for confirmation
                s.m("range-%s-%s-%d" % (slug(r) or "none", slug(cmd), l + 1), b, keys, ["range"], marks={"a": [3, 1], "b": [7, 3]})
        for r in ("", "3", "2,4", "%", "+2", "$", "/six/", "'a,'b"):
            s.m("goto-%s-%d" % (slug(r) or "none", l + 1), b, ":%s<CR>" % r if r else ":<CR>", ["range", "goto"], marks={"a": [3, 1], "b": [7, 3]})
    s.thin(0.12)
    SB = ["b 2", "a 10", "C 1", "b 2", "", "a 9", "0x1F z", "c 03", "  d -5", "B 2.5"]
    for keys in (":sort", ":sort!", ":sort n", ":sort n!", ":sort i", ":sort u", ":sort ui", ":sort x", ":sort o", ":sort b", ":sort f", ":sort /\\a /", ":sort /\\a / n",
                 ":sort /\\d\\+/ r", ":sort /\\d\\+/ rn", ":sort nu", ":2,6sort", ":sort /./", ":sort! u", ":3,$sort n", ":sort r /\\d/", ":sort iu!", ":'a,'bsort", ":sort l".replace(" l", ""),
                 ":sort z", ":sort n x", ":sort /[/", ":g/a/sort".replace("g/a/sort", "1sort"), ":sort|1d", ":%sort n|$d"):
        for l in (0, 5):
            s.m("sort-%s-%d" % (slug(keys[1:]), l + 1), place(SB, l, 0), keys + "<CR>", ["sort"], marks={"a": [2, 1], "b": [8, 1]})
    G = ["‸a1", "b2", "a3", "c4", "a5", "", "a7"]
    for keys in (":g/a/d", ":v/a/d", ":g!/a/d", ":g/a/m0", ":g/a/m$", ":g/a/t.", ":g/a/t$", ":g/^/m0", ":g/a/normal Ax", ":g/a/normal dd", ":g/a/s/a/X/", ":g/a/s//X/",
                 ":g/a/j", ":g/a/>", ":g/a/y A", ":g/a/d A", ":g/a/+1d", ":g/a/-1j", ":g/a/.,+1d", ":g/a/.,+1j", ":g/b/,/c/d", ":2,5g/a/d", ":g/a/normal ixx", ":g/zzz/d",
                 ":g/a/", ":g/a", ":g//d", ":g/a/d|s/c/C/", ":g/a/s/a/b/|s/b/c/", ":g/a/g/3/d", ":g#a#d", ":g/^$/d", ":g/^/t.", ":g/\\d/normal <C-a>".replace("<C-a>", "x"),
                 ":g/a/normal J", ":g/a/normal ddp", ":g/a/normal yyP", ":g/a/normal gUU", ":g/a/normal >>", ":g/a/normal .", ":g/a/normal u", ":g/a/k q", ":g/5/normal ggdd",
                 ":g/a/pu", ":g/a/co0", ":v/\\d/normal Azz", ":g/a/d<CR>u", ":g/a/d<CR>``", ":g/a/s/a/X/<CR>u", ":g/a/normal Ax<CR>.", ":g/a/d<CR>:g/b/d", ":g/a/s/$/!/<CR>&",
                 ":g/a/exe 'normal x'".replace("exe 'normal x'", "normal! x"), ":g/[/d", ":g/a/zzz", ":g/a/2d", ":g/a/$d", ":g/a3/1,2d", ":g/a/s/\\d/\\=line('.')/".replace("\\=line('.')", "#")):
        s.m("global-%s" % slug(keys[1:], 50), G, keys if "<CR>" in keys and not keys.endswith(("d", "/")) else keys + "<CR>", ["global"])
    NB = ["‸one two", "three four", "five six", ""]
    for keys in (":normal dw", ":normal! dw", ":%normal Ax", ":2,3normal Ix", ":normal 2dw", ":normal ihello", ":normal ihello<lt>Esc>", ":normal d", ":normal fzx", ":%normal fox",
                 ":normal jjdd", ":normal :s/o/0/<lt>CR>".replace("<lt>CR>", "<C-v><CR>").replace("<C-v><CR>", "\\r"), ":normal yyp", ":normal .", ":normal u", ":%normal .",
                 ":normal v", ":normal vd", ":normal viw", ":normal 3x", ":%normal $x", ":normal G", ":normal gg", ":4normal ix", ":normal ia|b", ":normal x|normal x", ":norm x",
                 ":norm! x", ":normal", ":normal @a", ":normal qaxq", ":normal /four", ":normal *", ":%normal ~", ":normal A <C-r>\"".replace("<C-r>\"", "z")):
        for pre in ("", "x"):
            s.m("normal-%s-%s" % (slug(keys[1:], 40), pre or "plain"), NB, pre + keys + "<CR>", ["normal"])
    h = s.c
    T = ["‸a", "b", "c", "d", "e"]
    h("m-cursor-on-moved-line", T, ":m3<CR>", ["move"])
    h("m-range-cursor-last-moved", T, ":1,2m$<CR>", ["move"])
    h("m-into-own-range-fails", T, ":1,3m2<CR>", ["move", "expect-fail"])
    h("m-same-place-noop", T, ":2m2<CR>", ["move"])
    h("m-undo", T, ":m$<CR>u", ["move", "undo"])
    h("m-marks", T, "jma:m$<CR>'a", ["move", "marks"])
    h("t-cursor-on-last-copied", T, ":1,2t$<CR>", ["copy"])
    h("t-to-zero", T, ":3t0<CR>", ["copy"])
    h("co-relative", T, "jj:co-2<CR>", ["copy"])
    h("t-registers-untouched", T, ":t.<CR>", ["copy", "register"])
    h("d-cursor-after-delete-middle", T, ":2,3d<CR>", ["delete"])
    h("d-cursor-after-delete-end", T, ":4,5d<CR>", ["delete"])
    h("d-all", T, ":%d<CR>", ["delete"])
    h("d-registers-linewise", T, ":2,3d<CR>", ["delete", "register"])
    h("d-single-line-register-1-not-small", T, ":d<CR>", ["delete", "register"])
    h("y-no-cursor-move", T, "jj:1,2y<CR>", ["yank"])
    h("pu-cursor-last-line-put", T, ":1,2y<CR>:$pu<CR>", ["put"])
    h("j-range-cursor", T, ":2,4j<CR>", ["join"])
    h("j-single-address-joins-next", T, ":2j<CR>", ["join"])
    h("shift-count-chars", ["‸a", "b", "c"], ":>> 2<CR>", ["shift"])
    h("shift-range-cursor-last-line", ["‸a", "b", "c"], ":1,2><CR>", ["shift"])
    h("bar-chain-stops-on-error", T, ":s/zzz/x/|d<CR>", ["chain", "expect-fail"])
    h("bar-chain-three", T, ":2d|3d|1d<CR>", ["chain"])
    h("bar-in-normal-is-argument", T, ":normal ix|y<CR>", ["chain"])
    h("bar-in-global-is-argument", T, ":g/a/d|pu<CR>", ["chain"])
    h("address-pattern-wraps", T, "G:/b/d<CR>", ["address"])
    h("address-pattern-nowrapscan-fails", T, "G:/b/d<CR>", ["address", "option", "expect-fail"], options=["nowrapscan"])
    h("address-pattern-starts-after-cursor-line", ["‸x", "x", "y"], ":/x/d<CR>", ["address"])
    h("address-backward-pattern", ["x", "y", "‸x"], ":?x?d<CR>", ["address"])
    h("address-semicolon-sets-cursor", ["‸a", "b", "c", "d", "b", "e"], ":/b/;/b/d<CR>", ["address"])
    h("address-comma-does-not-set-cursor", ["‸a", "b", "c", "d", "b", "e"], ":/b/,/b/d<CR>", ["address"])
    h("address-last-search", ["‸a", "b", "c", "b"], "/b<CR>:\\/d<CR>", ["address"])
    h("address-last-substitute-pattern", ["‸a x", "b", "a y", "b"], ":s/a/A/<CR>/b<CR>:\\&s/A/x/<CR>".replace(":\\&s/A/x/", ":\\&d"), ["address"])
    h("address-mark-other-case", T, "jjmx:'xd<CR>", ["address"])
    h("address-visual-marks", T, "jVj<Esc>gg:'<lt>,'>d<CR>", ["address"])
    h("address-out-of-range", T, ":9d<CR>", ["address", "expect-fail"])
    h("address-negative-out-of-range", T, ":-3d<CR>", ["address", "expect-fail"])
    h("address-zero-for-d-is-line-1", T, ":0d<CR>", ["address"])
    h("address-count-suffix", T, ":2d 3<CR>", ["address"])
    h("address-plus-default-one", T, ":+d<CR>", ["address"])
    h("address-number-plus-number", T, ":1+2d<CR>", ["address"])
    h("address-number-plus-number-2", T, ":2 1d<CR>".replace("2 1", "2+1"), ["address"])
    h("goto-line-number", T, ":3<CR>", ["goto"])
    h("goto-line-too-big", T, ":99<CR>", ["goto"])
    h("goto-range-goes-to-last", T, ":2,4<CR>", ["goto"])
    h("goto-dollar", T, ":$<CR>", ["goto"])
    h("goto-first-nonblank", ["‸a", "   b"], ":2<CR>", ["goto"])
    h("goto-keeps-column-nostartofline", ["ab‸c", "   bcdef"], ":2<CR>", ["goto", "option"], options=["nostartofline"])
    h("count-then-colon-inserts-range", T, "3:", ["cmdline"])
    h("count-colon-range-executes", T, "3:d<CR>", ["cmdline"])
    h("cmdline-esc-cancels", T, ":d<Esc>", ["cmdline"])
    h("cmdline-ctrl-c-cancels", T, ":d<C-c>", ["cmdline"])
    h("cmdline-bs-on-empty-cancels", T, ":<BS>x", ["cmdline"])
    h("cmdline-editing-left-right", T, ":3d<Left><Left>2,<CR>", ["cmdline"])
    h("cmdline-home-end", T, ":d<Home>2,3<End><CR>", ["cmdline"])
    h("cmdline-ctrl-b-ctrl-e", T, ":d<C-b>2<C-e><CR>", ["cmdline"])
    h("cmdline-ctrl-w", T, ":2d foo<C-w><CR>", ["cmdline"])
    h("cmdline-ctrl-u", T, ":zzz<C-u>3d<CR>", ["cmdline"])
    h("cmdline-ctrl-r-register", T, "yl:s/<C-r>0/X/<CR>", ["cmdline"])
    h("cmdline-ctrl-r-ctrl-w", ["‸foo bar"], ":s/<C-r><C-w>/X/<CR>", ["cmdline"])
    h("cmdline-history-up", T, ":2d<CR>:<Up><CR>", ["cmdline", "history"])
    h("cmdline-history-prefix", T, ":2d<CR>:1s/a/A/<CR>:2<Up><CR>", ["cmdline", "history"])
    h("at-colon-repeats", T, ":d<CR>@:", ["repeat"])
    h("at-colon-count", T, ":d<CR>2@:", ["repeat"])
    h("colon-register", T, ":2,3d<CR>", ["register"])
    h("ex-comment-quote", T, ":2d \" comment<CR>", ["comment"])
    h("ex-leading-colons-and-spaces", T, ": : 2d<CR>".replace(": : ", ":: "), ["syntax"])
    h("ex-abbreviated-names", T, ":2de<CR>:1ya<CR>:$pu<CR>", ["syntax"])
    h("ex-unknown-command", T, ":frobnicate<CR>", ["expect-fail"])
    h("ex-trailing-chars", T, ":d x y z<CR>", ["expect-fail"])
    h("set-shiftwidth-then-shift", ["‸a"], ":set sw=2<CR>>>", ["set"])
    h("set-multiple", ["‸a"], ":set sw=3 et<CR>>>", ["set"])
    h("set-no-prefix", ["‸a b"], ":set noai nosi<CR>:set ai<CR>I  <Esc>ox<Esc>", ["set"])
    h("set-inv-and-bang", ["‸Foo foo"], ":set invic<CR>/foo<CR>:set ic!<CR>n", ["set"])
    h("set-plus-equal-number", ["‸a"], ":set sw=2<CR>:set sw+=2<CR>>>", ["set"])
    h("set-plus-equal-list", ["a-b‸ c-d"], ":set isk+=-<CR>diw", ["set"])
    h("set-minus-equal-list", ["a_b‸ c_d"], ":set isk-=_<CR>bdiw", ["set"])
    h("set-caret-equal", ["‸5"], ":set nf^=alpha<CR>:set nf-=alpha<CR><C-a>", ["set"])
    h("set-ampersand-default", ["‸a"], ":set sw=2<CR>:set sw&<CR>>>", ["set"])
    h("set-unknown-option", ["‸a"], ":set nosuchoption<CR>", ["set", "expect-fail"])
    h("set-invalid-value", ["‸a"], ":set sw=abc<CR>", ["set", "expect-fail"])
    h("set-textwidth-then-insert", ["‸a"], ":set tw=10<CR>A bbb ccc ddd eee<Esc>", ["set"])
    h("set-ignorecase-then-search", ["‸a FOO foo"], ":set ic<CR>/foo<CR>", ["set"])
    h("set-wrapscan-off", ["a ‸foo", "x"], ":set nows<CR>/foo<CR>", ["set", "expect-fail"])
    h("set-tildeop", ["‸foo bar"], ":set top<CR>~w", ["set"])
    h("set-virtualedit", ["‸ab"], ":set ve=all<CR>5lix<Esc>", ["set"])
    h("set-selection-exclusive", ["‸abc def"], ":set sel=exclusive<CR>vey", ["set"])
    h("set-whichwrap", ["a‸b", "cd"], ":set ww+=l<CR>ll", ["set"])
    h("set-nrformats", ["‸007"], ":set nf=<CR><C-a>", ["set"])
    h("set-matchpairs", ["‸<a>"], ":set mps+=<lt>:><CR>%", ["set"])
    h("set-backspace", ["a‸bc"], ":set bs=<CR>i<BS>x<BS><Esc>", ["set", "expect-fail"])
    h("set-joinspaces-off", ["‸a.", "b"], ":set nojs<CR>J", ["set"])
    h("set-startofline-off", ["ab‸c", "defgh", "ijklm"], ":set nosol<CR>G", ["set"])
    h("set-expandtab-softtabstop", ["‸x"], ":set et sts=4 sw=4<CR>i<Tab><Tab><BS><Esc>", ["set"])
    h("set-scrolloff", [str(i) for i in range(1, 30)] + ["‸30"], ":set so=3<CR>gg10j", ["set", "scroll"], size=[10, 40])
    h("setlocal-works", ["‸a"], ":setlocal sw=2<CR>>>", ["set"])
