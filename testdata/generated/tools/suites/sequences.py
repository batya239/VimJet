"""Short command sequences that make hidden state observable."""
from lib import place, slug

AREA = "sequence"
TAGS = ["sequence"]
NOTES = "2-6 command sequences crossing features: curswant, last f/t, last search and direction, last substitute, last insert, last Visual area, registers, dot, undo, marks, jump list; many with <CP> checkpoints so each intermediate state is recorded"

B = ["alpha beta gamma delta", "  one two three", "", "foo(bar, baz) = qux;", "x", "last line of text here"]


def build(s):
    h = s.c
    b0 = place(B, 0, 0)
    seqs = [
        # curswant
        ("curswant-survives-vertical", "5ljjjkkk"), ("curswant-dollar-sticky", "$jjjj"), ("curswant-reset-by-h", "$jhjk"), ("curswant-after-w", "wwjk"),
        ("curswant-after-f", "fgjk"), ("curswant-after-x", "$xjk"), ("curswant-after-insert", "wwifoo<Esc>jk"), ("curswant-after-undo", "wwxujk"),
        ("curswant-after-search", "/gamma<CR>jk"), ("curswant-after-bar", "12|jjj"), ("curswant-after-caret", "j^k"), ("curswant-after-underscore", "j$_kj"),
        ("curswant-after-dot", "wxw.jk"), ("curswant-after-p", "ywwwPjk"), ("curswant-after-J", "JjkJ"), ("curswant-after-tilde", "ww~jk"), ("curswant-after-r", "wwrXjk"),
        ("curswant-after-visual-esc", "wvee<Esc>jk"), ("curswant-after-yank-visual", "wveeyjk"), ("curswant-after-dd", "wwjddk"), ("curswant-after-mark-jump", "wwmajj`ajk"),
        ("curswant-after-gg-nosol", "wwGgg"), ("curswant-after-A-esc", "A<Esc>jk"), ("curswant-after-I-esc", "jI<Esc>jk"), ("curswant-after-o", "wwox<Esc>k"),
        ("curswant-after-ctrl-o-in-insert", "wwi<C-o>j<Esc>k"), ("curswant-after-insert-arrows", "wwi<Down><Down><Esc>kk"), ("curswant-after-pct", "3jf(%jk"),
        ("curswant-after-shift", "ww>>jk"), ("curswant-after-cw", "wwcwX<Esc>jk"), ("curswant-after-ex-goto", "ww:2<CR>k"), ("curswant-after-substitute", "ww:s/a/A/<CR>jk"),
        ("curswant-block-dollar", "<C-v>j$<Esc>jk"), ("curswant-after-gv", "wvj<Esc>gggvjk<Esc>"),
        # f/t state
        ("charsearch-survives-other-commands", "falxww;"), ("charsearch-survives-insert", "faix<Esc>;"), ("charsearch-comma-after-F", "$Fa,"), ("charsearch-T-then-comma", "wwTt,"),
        ("charsearch-replaced-by-operator-find", "fadte;"), ("charsearch-in-visual", "favtm;d".replace("m", "e")), ("charsearch-across-lines", "fej0;;"), ("charsearch-after-undo", "dfau;"),
        ("charsearch-after-dot", "dfa.;"),
        # search state
        ("search-n-after-star", "*jn"), ("search-N-after-hash", "www#N"), ("search-after-substitute-pattern", ":s/a/A/<CR>ggn"), ("search-after-global", ":g/one/normal x<CR>ggn"),
        ("search-pattern-from-star-in-substitute", "w*:%s//X/g<CR>"), ("search-direction-after-question", "G?a<CR>nN"), ("search-then-cgn-dot", "/a<CR>cgnA<Esc>.."),
        ("search-offset-survives", "/t/e<CR>nn"), ("search-then-dn-dot", "/a<CR>ggdn."), ("search-history-reuse", "/one<CR>/two<CR>/<Up><Up><CR>"),
        # substitute state
        ("substitute-amp-after-other-search", ":s/a/A/<CR>/gamma<CR>&"), ("substitute-g-amp-uses-search-pattern", ":s/a/A/<CR>/e<CR>ug&".replace("ug&", "g&")),
        ("substitute-tilde-replacement", ":s/alpha/X/<CR>:s/beta/~Y/<CR>"), ("substitute-repeat-keeps-flags-no", ":s/e/E/g<CR>j:s<CR>"), ("substitute-colon-amp-amp", ":s/e/E/g<CR>j:&&<CR>"),
        # insert state
        ("insert-ctrl-a-reinserts", "ifoo <Esc>wi<C-a><Esc>"), ("insert-dot-register-put", "ifoo <Esc>w\".p"), ("insert-gi-returns", "wwifoo<Esc>ggjgibar<Esc>"),
        ("insert-count-dot", "3ia<Esc>w."), ("insert-A-dot-other-line", "A;<Esc>j.j."), ("insert-o-dot", "onew<Esc>j."), ("insert-ctrl-o-u", "ifoo<C-o>ubar<Esc>"),
        ("insert-last-inserted-after-bs", "ifoox<BS> <Esc>wi<C-a><Esc>"), ("insert-backtick-caret", "wwifoo<Esc>gg`^"), ("insert-I-dot", "Ix<Esc>j."),
        ("insert-cw-dot-register", "cwfoo<Esc>w\".P"), ("insert-R-dot-register", "Rfoo<Esc>w\".P"),
        # visual state
        ("visual-gv-after-move", "wve<Esc>Ggv"), ("visual-gv-after-yank", "wveyGgvd"), ("visual-marks-after-edit-above", "jVj<Esc>ggOnew<Esc>gv"), ("visual-gv-gv-toggles", "ve<Esc>wwve<Esc>gvgv"),
        ("visual-reselect-after-shift", "Vj>gv>"), ("visual-o-then-extend", "wveob"), ("visual-1v-after-delete", "vlldw1vd"), ("visual-dot-after-V", "Vjdj."),
        ("visual-block-then-gv-char", "<C-v>jl<Esc>wvegvd"), ("visual-mark-lt-jump-op", "wve<Esc>Gd`<lt>"), ("visual-colon-range-reuse", "Vj<Esc>G:'<lt>,'>s/a/A/g<CR>"),
        ("visual-p-swaps-then-p", "yiwwviwpwviwp"), ("visual-gv-after-undo", "wveduGgv"), ("visual-I-then-dot", "<C-v>jI> <Esc>jj."),
        # registers
        ("register-yank-delete-put-0", "yiwwdiw\"0P"), ("register-numbered-after-3-deletes", "dddddd\"1p\"2p\"3p"), ("register-small-delete-survives-dd", "xjdd\"-p"),
        ("register-append-then-put", "\"ayiww\"Ayiw\"ap"), ("register-unnamed-follows-named", "\"ayiwwyiw\"apP"), ("register-xp-swap", "xpxp"), ("register-ddp-swap", "ddpddp"),
        ("register-yank-in-visual-then-ctrl-r", "wveyA <C-r>\"<Esc>"), ("register-change-then-put-old", "cwNEW<Esc>wP"), ("register-black-hole-keeps-unnamed", "yiww\"_diwP"),
        ("register-macro-and-yank-share", "qaxq\"aP"), ("register-dot-put-1-walk", "dddddd\"1pu.u."), ("register-linewise-into-charwise-append", "\"ayy\"Ayiw\"ap"),
        # dot
        ("dot-after-motion-noise", "dwjjkk."), ("dot-after-yank-noise", "dwyy."), ("dot-after-visual-noise", "dwve<Esc>."), ("dot-after-search-noise", "dw/one<CR>."),
        ("dot-after-undo-redo", "dwu<C-r>."), ("dot-with-count-then-plain", "dw3.."), ("dot-repeats-cgn", "/a<CR>cgnX<Esc>.."), ("dot-repeats-visual-area-size", "vjd."),
        ("dot-repeats-ctrl-a-count", "3jf0".replace("3jf0", "") + "ww:s/gamma/5/<CR>w3<C-a>.."), ("dot-after-macro", "qadwq@a."), ("dot-inside-global-normal", "x:g/a/normal .<CR>"),
        ("dot-o-autoindent", "jox<Esc>j."),
        # undo
        ("undo-redo-undo", "xxxuu<C-r>u"), ("undo-after-dot", "dw..uu"), ("undo-insert-then-change", "ifoo<Esc>xu"), ("undo-U-u", "xxxUu"), ("undo-macro", "qaxxq@au"),
        ("undo-substitute-global", ":%s/a/A/g<CR>u"), ("undo-visual-block-insert", "<C-v>jjI# <Esc>u"), ("undo-put-undo-redo", "yyppu<C-r>"), ("undo-join-cursor", "3Ju"),
        ("undo-cursor-row-after-multi-line", "jdjGu"), ("undo-g-minus-branches", "xuAz<Esc>g-g-g+"),
        # marks / jumps
        ("marks-survive-edits-above", "3jmaggOnew<Esc>`a"), ("marks-backtick-backtick-toggle", "3jmaG``````"), ("marks-jumplist-chain", "3GG2G<C-o><C-o><C-o><C-i>"),
        ("marks-change-list", "xjjxGxg;g;g,"), ("marks-bracket-after-put", "yyGp`[v`]"), ("marks-dot-after-several", "xGxggx`."), ("marks-quote-jump-then-op", "ma3jd'a"),
        ("marks-context-after-search", "/qux<CR>``x"), ("marks-context-after-G", "wwGd``"), ("marks-apostrophe-apostrophe-linewise-op", "3Gggd''"),
        ("marks-jump-then-ctrl-o-after-edit", "3Gdd<C-o>"), ("marks-lt-gt-after-line-delete", "jVj<Esc>ggdd`<lt>"),
        # mixed
        ("mixed-yank-search-put", "yiw/two<CR>P"), ("mixed-indent-undo-dot", ">>u."), ("mixed-case-dot-undo", "g~iww.uu"), ("mixed-J-dot-u", "J.u"),
        ("mixed-cw-esc-dot-w", "cwX<Esc>w.w."), ("mixed-ddp-u-u", "ddpuu"), ("mixed-search-cw-n-dot", "/a<CR>cwX<Esc>n."), ("mixed-visual-yank-put-undo", "veyP`[v`]du"),
        ("mixed-q-register-put-edit-run", "qadwq\"apu@a"), ("mixed-count-prefix-chain", "2d2w3x2."), ("mixed-insert-normal-insert", "ia<Esc>ob<Esc>Oc<Esc>."),
        ("mixed-textobj-dot-undo", "3jci(X<Esc>u."), ("mixed-ex-normal-dot", ":normal dw<CR>."), ("mixed-ctrl-a-undo-dot", "3jA 5<Esc><C-a>u."),
        ("mixed-replace-undo-redo-dot", "Rab<Esc>u<C-r>w."), ("mixed-shift-visual-dot-dot", "Vj>.."), ("mixed-put-linewise-dot-count", "yyp3."),
        ("mixed-search-operator-undo-n", "d/gamma<CR>un"), ("mixed-marks-yank-put", "wmawwy`aP"), ("mixed-all-modes", "iab<Esc>vly:s/a/A/<CR>Rz<Esc>u"),
    ]
    for cid, keys in seqs:
        for l, c in ((0, 0),):
            h(cid, place(B, l, c), keys, [cid.split("-")[0]])
    # the same sequences with a checkpoint after every "obvious" command boundary: only for
    # sequences made of single-key Normal commands, where splitting between characters is safe
    simple = [(cid, keys) for cid, keys in seqs if all(ch in "hjklwbexXpPuJ$0^~.DG" for ch in keys)]
    for cid, keys in simple:
        h(cid + "-cp", place(B, 0, 0), "<CP>".join(keys), [cid.split("-")[0], "checkpoint"])
    CPS = [("cp-curswant", "5l<CP>jj<CP>$<CP>k<CP>h<CP>j"), ("cp-registers", "yiw<CP>w<CP>diw<CP>x<CP>\"0P<CP>dd"), ("cp-undo-tree", "x<CP>x<CP>u<CP>iz<Esc><CP>g-<CP>g-<CP>g+"),
           ("cp-visual", "w<CP>v<CP>e<CP>o<CP>b<CP><Esc><CP>gv<CP>d"), ("cp-insert", "i<CP>a<CP>b<CP><BS><CP><C-w><CP>x<Esc>"), ("cp-search", "/a<CR><CP>n<CP>N<CP>?t<CR><CP>n<CP>N"),
           ("cp-marks", "ma<CP>3j<CP>mb<CP>`a<CP>``<CP>d'b"), ("cp-jumps", "G<CP>gg<CP>3G<CP><C-o><CP><C-o><CP><C-i>"), ("cp-dot", "dw<CP>.<CP>j<CP>.<CP>u<CP>."),
           ("cp-macro", "qaxlq<CP>@a<CP>@@<CP>u"), ("cp-block", "<C-v><CP>j<CP>l<CP>$<CP>o<CP>O<CP>d"), ("cp-cmdline", ":<CP>s<CP>/a/b/<CP><CR>"),
           ("cp-replace", "R<CP>x<CP>y<CP><BS><CP><Esc>"), ("cp-changes", "x<CP>jx<CP>Gx<CP>g;<CP>g;<CP>g,"), ("cp-charsearch", "$<CP>Fa<CP>;<CP>,<CP>tl<CP>,"),
           ("cp-put", "yy<CP>p<CP>P<CP>gp<CP>u<CP><C-r>"), ("cp-counted", "2dw<CP>3.<CP>u<CP>2u".replace("<CP>2u", "")), ("cp-case", "g~w<CP>w<CP>.<CP>gUU<CP>u"),
           ("cp-join", "J<CP>J<CP>u<CP>gJ<CP>."), ("cp-textobj", "3jf(<CP>vi(<CP>a(<CP>d<CP>u"), ("cp-increment", "3jA 9<Esc><CP><C-a><CP>.<CP>5<C-x><CP>u"),
           ("cp-insert-ctrl-o", "ia<CP><C-o>l<CP>b<Esc>"), ("cp-selection-modes", "v<CP>j<CP>V<CP><C-v><CP>v<CP>v"), ("cp-substitute", ":s/a/A/<CR><CP>&<CP>g&<CP>u")]
    # <Esc> followed by a key that would start a terminal escape sequence: must be typed text
    E = ["a {", "b (x ‸y) z", "}", "c {", "}"]
    for cid, keys in (("esc-then-section-forward", "ix<Esc>]]"), ("esc-then-section-backward", "ix<Esc>[["), ("esc-then-open-paren", "ix<Esc>[("),
                      ("esc-then-O-A", "ix<Esc>OA<Esc>"), ("esc-then-O-c", "ix<Esc>Oc<Esc>"), ("esc-then-P", "yyix<Esc>Pk"), ("esc-then-bracket-p", "yyix<Esc>]p"),
                      ("esc-then-close-brace", "ix<Esc>]}"), ("esc-then-bracket-digit", "ix<Esc>[{2x"), ("esc-in-visual-then-bracket", "v<Esc>[(x"),
                      ("esc-in-cmdline-then-O", ":d<Esc>Onew<Esc>"), ("esc-after-replace-then-bracket", "Rq<Esc>])")):
        h(cid, E, keys, ["esc"])
    for cid, keys in CPS:
        h(cid, place(B, 0, 0), keys, ["checkpoint"])
