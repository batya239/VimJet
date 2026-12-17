"""Insert mode: special keys, counts, indent options, textwidth."""
from lib import place, slug

AREA = "insert"
TAGS = ["insert"]
NOTES = "i a I A gI o O with counts; <BS> <C-h> <C-w> <C-u> <Del> arrows <Home> <End> word-arrows <C-r>x <C-o>cmd <C-t> <C-d> 0<C-d> ^<C-d> <C-a> <C-e> <C-y> <C-k> <C-g>u/j/k <Insert> <C-c>; backspace/autoindent/smartindent/expandtab/softtabstop/shiftround/smarttab/textwidth option matrices; register . and marks ^ [ ]"

B = ["foo bar baz", "  indented text", "", "last"]
POS = [(0, 0), (0, 4), (0, 10), (1, 2), (1, 9), (2, 0), (3, 3)]
ENTER = ["i", "a", "I", "A", "gI", "o", "O", "3i", "2a", "2I", "3A", "2o", "3O", "2gI"]
TYPED = ["xy<Esc>", "x<CR>y<Esc>", "<Esc>", "xy", "x<BS><Esc>", "x<BS><BS>", "<BS>", "<Del><Esc>", "<C-w><Esc>", "<C-u><Esc>",
         "ab cd<C-w><Esc>", "ab cd<C-u><Esc>", "<Left>x<Esc>", "<Right>x<Esc>", "<Up>x<Esc>", "<Down>x<Esc>", "<Home>x<Esc>",
         "<End>x<Esc>", "x<Left>y<Esc>", "<C-o>x", "<C-o>dwz<Esc>", "<C-o>0z<Esc>", "<C-o>$z<Esc>", "x<C-c>", "<Tab>x<Esc>",
         "<S-Left>x<Esc>", "<S-Right>x<Esc>", "<C-Left>x<Esc>", "<C-Right>x<Esc>", "x<C-o>u", "ab<C-g>ucd<Esc>u"]


def build(s):
    for l, c in POS:
        b = place(B, l, c)
        for e in ENTER:
            for t in TYPED:
                keys = e + t
                s.m("%s-%d.%d" % (slug(keys), l + 1, c + 1), b, keys, ["enter-" + slug(e)])
    s.thin(0.2)

    def hand(cid, before, keys, tags=(), **kw):
        s.c(cid, before, keys, tags, **kw)

    # counts and repetition
    hand("count-i-newline", ["‸x"], "3ia<CR><Esc>", ["count"])
    hand("count-o-multiline", ["‸x"], "2oa<CR>b<Esc>", ["count"])
    hand("count-A-dot", ["‸x", "y"], "2Aab<Esc>j.", ["count", "repeat"])
    hand("count-i-dot-newcount", ["‸x"], "2iab<Esc>3.", ["count", "repeat"])
    hand("count-i-left-arrow-drops-count", ["‸x"], "3ia<Left>b<Esc>", ["count"])
    hand("count-i-ctrl-c-no-repeat", ["‸x"], "3ia<C-c>", ["count"])
    hand("count-i-ctrl-o-drops-count", ["‸x y"], "3ia<C-o>lb<Esc>", ["count"])
    hand("esc-moves-left", ["ab‸c"], "i<Esc>", [])
    hand("esc-at-col1-stays", ["‸abc"], "i<Esc>", [])
    hand("a-at-eol-esc", ["ab‸c"], "a<Esc>", [])
    hand("a-on-empty-line", ["‸"], "ax<Esc>", [])
    hand("I-skips-indent", ["   a‸bc"], "Ix<Esc>", [])
    hand("gI-column-one", ["   a‸bc"], "gIx<Esc>", [])
    hand("I-on-blank-only-line", [" ‸  "], "Ix<Esc>", [])
    # <BS> / <C-w> / <C-u> and 'backspace'
    BSB = ["first", "  sec‸ond word"]
    for opt in ("backspace=indent,eol,start", "backspace=", "backspace=eol", "backspace=start", "backspace=indent",
                "backspace=indent,eol", "backspace=eol,start", "backspace=indent,eol,nostop"):
        for keys in ("i<BS><BS><BS><BS><BS><BS><Esc>", "ixy<BS><BS><BS><Esc>", "i<C-w><C-w><Esc>", "ix y<C-w><C-w><C-w><Esc>",
                     "i<C-u><Esc>", "ixy<C-u><Esc>", "ixy<C-u><C-u><Esc>", "0i<BS><Esc>", "^i<BS><BS><BS><Esc>", "^i<C-w><Esc>",
                     "^i<C-u><Esc>", "A<C-w><C-w><C-w><Esc>", "A<C-u><Esc>", "Ax<C-u><Esc>", "i<Del><Del><Esc>",
                     "A<Del><Esc>", "0i<C-w><Esc>", "0i<C-u><Esc>", "a<CR><BS><BS><Esc>", "i<Left><BS><Esc>",
                     "ia b<Esc>a<BS><BS><Esc>", "o<BS><Esc>", "ox<BS><BS><Esc>"):
            s.m("bs-%s-%s" % (slug(opt[10:]) or "none", slug(keys)), BSB, keys, ["backspace", "option"], options=[opt])
    # indent options
    IND = ["if (x) {", "    foo‸bar", "\tbaz", "}"]
    for opts in (["autoindent"], ["noautoindent"], ["autoindent", "smartindent"], ["smartindent"],
                 ["autoindent", "expandtab", "shiftwidth=4"], ["autoindent", "shiftwidth=4", "tabstop=8", "noexpandtab"],
                 ["autoindent", "shiftwidth=3", "shiftround"], ["autoindent", "shiftwidth=0", "tabstop=4"],
                 ["autoindent", "copyindent"], ["cindent", "shiftwidth=2"]):
        for keys in ("ox<Esc>", "Ox<Esc>", "o<Esc>", "o<Esc>ix<Esc>", "ox<CR>y<Esc>", "o<CR>x<Esc>", "a<CR>x<Esc>", "i<CR><Esc>",
                     "A<CR><CR>x<Esc>", "o<C-t>x<Esc>", "o<C-d>x<Esc>", "ox<C-t><C-t>y<Esc>", "ox<C-d>y<Esc>", "o0<C-d>x<Esc>",
                     "o^<C-d>x<CR>y<Esc>", "i<C-t><Esc>", "i<C-d><Esc>", "i<C-d><C-d><Esc>", "A<C-t><C-t><C-d><Esc>", "S<Esc>",
                     "Sx<Esc>", "ccx<Esc>", "jox<Esc>", "jOx<Esc>", "kox<Esc>", "ko}<Esc>", "kA<CR>}<Esc>", "ko#x<Esc>",
                     "o{<CR>x<CR>}<Esc>", "ggOx<Esc>", "Go<Tab>x<Esc>", "o<BS>x<Esc>", "o<Tab><BS>x<Esc>", "o  x<CR><BS>y<Esc>",
                     "o<CR><CR>x<Esc>", "ox<Esc>jo<Esc>", "3ox<Esc>", "2Ox<Esc>", "A {<CR>y<Esc>", "0i<Tab><Esc>", "0i<Tab><BS><Esc>"):
            s.m("ind-%s-%s" % (slug(",".join(o.replace("shiftwidth", "sw").replace("tabstop", "ts").replace("autoindent", "ai")
                                              .replace("smartindent", "si").replace("expandtab", "et") for o in opts), 30), slug(keys)),
                IND, keys, ["indent", "option"], options=opts)
    # tabs: expandtab softtabstop smarttab shiftround with <Tab> <BS> <C-t> <C-d> >> <<
    TB = ["‸x", "  y", "\tz", "   w"]
    for opts in (["tabstop=8"], ["expandtab"], ["expandtab", "tabstop=4"], ["softtabstop=4"], ["softtabstop=4", "expandtab"],
                 ["softtabstop=4", "tabstop=4", "shiftwidth=4"], ["softtabstop=-1", "shiftwidth=2"], ["smarttab", "shiftwidth=2"],
                 ["nosmarttab", "shiftwidth=2"], ["shiftwidth=4", "shiftround"], ["shiftwidth=4", "noshiftround"],
                 ["shiftwidth=3", "tabstop=5", "softtabstop=3"], ["softtabstop=2", "expandtab", "shiftwidth=2", "smarttab"],
                 ["shiftwidth=4", "vartabstop=2,6", "softtabstop=0"]):
        for keys in ("i<Tab><Esc>", "a<Tab><Esc>", "a<Tab><Tab><Esc>", "a<Tab><BS><Esc>", "a<Tab><Tab><BS><Esc>", "A  <Tab>q<Esc>",
                     "a <Tab><BS><BS><Esc>", "i<C-t><Esc>", "jI<C-t><Esc>", "jI<C-d><Esc>", "3jI<C-d><Esc>", "3jI<C-t><Esc>",
                     "2jI<C-t><Esc>", "2jI<C-d><Esc>", "3j>>", "3j<lt><lt>", "j>>", "j<lt><lt>", "2j>>", "2j<lt><lt>", ">3j", "<lt>3j",
                     "3j2>>", "jA<Tab>q<Esc>", "ja<Tab>q<Esc>", "3jA<BS><BS><Esc>", "3jI<BS><Esc>", "2ja<BS><Esc>", "2jI<Tab><Esc>",
                     "a    <BS><Esc>", "a      <BS><BS><Esc>", "ia<Tab>b<Tab>c<Esc>", "Vjj>", "Vjjj<lt>", "3j0i<Tab><Esc>",
                     ":>2<CR>", ":%<lt><CR>", "3j:><CR>", "3j:>><CR>"):
            s.m("tab-%s-%s" % (slug(",".join(o.replace("shiftwidth", "sw").replace("softtabstop", "sts").replace("tabstop", "ts")
                                              .replace("expandtab", "et") for o in opts), 30), slug(keys)),
                TB, keys, ["tab", "option"], options=opts)
    # textwidth / wrapmargin / formatoptions
    TW = ["‸aaa bbb ccc ddd"]
    for opts in (["textwidth=10"], ["textwidth=10", "autoindent"], ["textwidth=20"], ["textwidth=10", "formatoptions="],
                 ["textwidth=10", "formatoptions=tcq1"], ["textwidth=10", "formatoptions+=l"], ["wrapmargin=30"],
                 ["textwidth=10", "formatoptions+=a"], ["textwidth=10", "formatoptions-=t"], ["textwidth=10", "linebreak"]):
        for keys in ("A eee fff<Esc>", "A eeeeeeeeeeeeeeeee f<Esc>", "A e", "wi x y z <Esc>", "A<CR>one two three four five<Esc>",
                     "0iq w e r t y u i o p <Esc>", "I   <Esc>A eee fff ggg<Esc>", "A e<Esc>.", "$a eee<Esc>u", "A  eee  fff<Esc>",
                     "A e f g h i j k l m n<Esc>", "ccone two three four five six<Esc>", "otwelve chars thirteen<Esc>",
                     "A\teee\tfff<Esc>", "A eee<BS><BS><BS>fff ggg<Esc>", "Reee fff ggg hhh iii<Esc>", "A 日本語 テスト 文字 列<Esc>",
                     "gqq", "A e<Esc>gqq", "J", "A eee fff<Esc>uu", "A eee fff<Esc>kJ"):
            s.m("tw-%s-%s" % (slug(",".join(o.replace("textwidth", "tw").replace("formatoptions", "fo") for o in opts), 30), slug(keys)),
                TW, keys, ["textwidth", "option"], options=opts, size=[10, 40])
    # <C-r>, registers, <C-a>, <C-e>/<C-y>, <C-k>, <C-o>
    R = dict(registers={"a": {"text": ["REG"], "type": "v"}, "b": {"text": ["L1", "L2"], "type": "V"},
                        "c": {"text": ["B1", "B2"], "type": "b"}, "d": {"text": ["x\ty  z"], "type": "v"}})
    for keys in ("i<C-r>a<Esc>", "a<C-r>a<Esc>", "i<C-r>b<Esc>", "i<C-r>c<Esc>", "A<C-r>b<Esc>", "i<C-r>a<C-r>a<Esc>",
                 "i<C-r><C-r>a<Esc>", "i<C-r><C-o>b<Esc>", "i<C-r><C-p>b<Esc>", "i<C-r>d<Esc>", "i<C-r>z<Esc>",
                 "yiwA <C-r>\"<Esc>", "yiwA <C-r>0<Esc>", "dwi<C-r>-<Esc>", "ixyz<Esc>a<C-r>.<Esc>", "i<C-r>a<Esc>.",
                 "i<C-r>a<Esc>u", "/two<CR>i<C-r>/<Esc>", ":s/one/1/<CR>A<C-r>:<Esc>", 
                 "ccx<C-r>ay<Esc>", "o<C-r>b<Esc>", "A<C-r>a<C-w><Esc>", "R<C-r>a<Esc>", "i<C-r><Esc>x<Esc>"):
            s.m("ctrl-r-%s" % slug(keys), ["‸one two", "three"], keys, ["ctrl-r", "register"], **R)
    for keys in ("ifoo<Esc>o<C-a><Esc>", "ifoo<Esc>jA<C-a><C-a><Esc>", "i<C-a><Esc>", "ifoo<Esc>o<C-@>", "ifoo <Esc>obar<C-a><Esc>",
                 "ifo<BS>x<Esc>o<C-a><Esc>", "ja<C-y><C-y><C-y><Esc>", "a<C-e><C-e><Esc>", "i<C-y><Esc>", "GA<C-e><Esc>",
                 "ja<C-y><C-y><Esc>.", "i<C-k>e:<Esc>", "i<C-k>a*<C-k>Eu<Esc>", "i<C-k>12<Esc>", "i<C-k>zq<Esc>", "a<C-k>e:<Esc>.",
                 "i<Insert>xy<Esc>", "i<Insert>x<Insert>y<Esc>", "R<Insert>xy<Esc>", "ia<C-o>~b<Esc>", "A<C-o>hX<Esc>",
                 "A<C-o>iX<Esc>", "A<C-o>0X<Esc>", "A<C-o>:s/o/0/g<CR>X<Esc>", "A<C-o>dd", "ix<C-o>2ly<Esc>", "ix<C-o>yiwy<C-r>0<Esc>",
                 "A<C-o>vbd<Esc>", "A<C-o>p<Esc>", "i<C-o>3x<Esc>", "wi<C-o>D<Esc>", "A<C-o>", "i<C-o>d", "i<C-o>:", "A<C-\\><C-o>hX<Esc>",
                 "wi<C-\\><C-o>lX<Esc>", "A<C-o>oX<Esc>", "A<C-o>AX<Esc>", "i<C-o>cwX<Esc>", "i<C-o>.", "x<Esc>i<C-o>.<Esc>",
                 "ia<C-g>jb<Esc>", "ja<C-g>kb<Esc>", "jA<C-g>kb<Esc>", "i<C-g>ua<C-g>ub<Esc>u", "ia<Left>b<Esc>u", "ia<C-g>U<Left>b<Esc>u",
                 "ia<C-g>U<Left>b<Esc>.", "ia<Up>b<Esc>u", "ia<CR>b<Esc>u", "ia<Esc>ib<Esc>uu", "ia<C-o>~b<Esc>u"):
        s.m("misc-%s" % slug(keys), ["‸one two", "three four five", "six"], keys, ["misc"])
    # marks and registers after insert
    hand("dot-register-holds-insert", ["‸x"], "ihello<Esc>", ["register-dot"])
    hand("dot-register-with-bs", ["‸x"], "ihel<BS>p<Esc>", ["register-dot"])
    hand("dot-register-after-o", ["‸x"], "ofoo<CR>bar<Esc>", ["register-dot"])
    hand("caret-mark-and-gi", ["‸one two", "three"], "wia<Esc>jgib<Esc>", ["gi"])
    hand("gi-after-line-deleted", ["‸one", "two", "three"], "jia<Esc>ddgib<Esc>", ["gi"])
    hand("gi-count", ["‸one two"], "wia<Esc>02gib<Esc>", ["gi"])
    hand("gi-past-eol", ["‸one"], "Aa<Esc>0gib<Esc>", ["gi"])
    hand("backtick-caret-jump", ["‸one two", "three"], "wia<Esc>j`^", ["marks"])
    hand("bracket-marks-after-insert", ["‸one two"], "wiab cd<Esc>`[", ["marks"])
    hand("bracket-end-mark-after-insert", ["‸one two"], "wiab cd<Esc>0`]", ["marks"])
    hand("insert-ctrl-v-free-tab-literal", ["‸x"], "i<Tab><Esc>", ["tab"], options=["expandtab", "shiftwidth=2", "softtabstop=2"])
    hand("o-count-autoindent", ["  ‸x"], "3oy<Esc>", ["count", "autoindent"], options=["autoindent"])
    hand("O-first-line", ["‸x"], "Oy<Esc>", [])
    hand("o-last-line", ["x", "‸y"], "oz<Esc>", [])
    hand("o-empty-autoindent-removed", ["  ‸x"], "o<Esc>", ["autoindent"], options=["autoindent"])
    hand("o-empty-autoindent-kept-after-typing", ["  ‸x"], "oy<BS><Esc>", ["autoindent"], options=["autoindent"])
    hand("autoindent-removed-on-cr", ["  ‸x"], "o<CR>y<Esc>", ["autoindent"], options=["autoindent"])
    hand("autoindent-removed-on-cursor-move", ["  ‸x", "y"], "o<Down><Esc>", ["autoindent"], options=["autoindent"])
    hand("ends-in-insert-after-o", ["‸x"], "oab", [])
    hand("ends-in-insert-ctrl-o-pending", ["‸x y"], "A<C-o>", [])
    hand("insert-multibyte", ["‸x"], "i日本語 é→<Esc>", ["multibyte"])
    hand("insert-bs-multibyte", ["‸x"], "i日本語<BS>é<BS><BS>z<Esc>", ["multibyte"])
    hand("ctrl-w-multibyte-classes", ["‸x"], "iabc日本語<C-w>!<Esc>", ["multibyte"])
    hand("ctrl-w-punct", ["‸x"], "ifoo.bar<C-w><C-w>!<Esc>", [])
    hand("ctrl-w-trailing-space", ["‸x"], "ifoo bar   <C-w>!<Esc>", [])
    hand("ctrl-u-twice-joins", ["a", "b‸c"], "ixy<C-u><C-u><C-u><Esc>", [])
    hand("ctrl-h-same-as-bs", ["ab‸c"], "i<C-h><C-h><Esc>", [])
    hand("ctrl-j-newline", ["a‸b"], "i<C-j>x<Esc>", [])
    hand("ctrl-m-newline", ["a‸b"], "i<C-m>x<Esc>", [])
    hand("ctrl-i-tab", ["a‸b"], "i<C-i>x<Esc>", [])
    hand("ctrl-bracket-escape", ["a‸b"], "ix<C-[>", [])
    hand("home-end-in-insert", ["  a‸bc"], "i<End>x<Home>y<Esc>", [])
    hand("page-keys-in-insert", [str(i) for i in range(1, 4)] + ["‸4"] + [str(i) for i in range(5, 31)], "i<PageDown>x<PageUp>y<Esc>", ["scroll"], size=[10, 40])
