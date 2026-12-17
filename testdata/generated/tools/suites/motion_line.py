"""Left-right and up-down motions, counts, curswant, whichwrap, startofline."""
from lib import allpos, somepos, place, slug

AREA = "motion"
TAGS = ["motion"]
NOTES = "(matrix thinned to 45% by id hash) h l 0 ^ $ g_ | <Space> <BS> j k + - _ <CR> G gg go-free, N%; curswant chains; whichwrap; startofline; tabs and multi-byte"

BUFS = {
    "plain": ["first line here", "  second", "", "third one is the longest line", "x"],
    "tabs": ["\tone\ttwo", "  \t mixed", "no tabs at all", "\t\t"],
    "mb": ["héllo wörld", "日本語テスト", "ab", "→→→ end"],
}
LR = ["h", "l", "0", "^", "$", "g_", "|", "<Space>", "<BS>", "3h", "3l", "2$", "3$", "2g_", "5|", "20|",
      "3<Space>", "3<BS>", "<Left>", "<Right>", "<Home>", "<End>"]
UD = ["j", "k", "+", "-", "_", "<CR>", "2j", "2k", "3+", "2-", "2_", "3_", "G", "gg", "2G", "4gg", "9G",
      "<Down>", "<Up>", "<C-n>", "<C-p>", "<C-j>", "<C-m>", "50%", "100%", "1%"]
CHAINS = ["$j", "$k", "$jk", "$jj", "jk", "kj", "jjkk", "lj", "$hj", "0j", "^j", "g_j", "$jl", "$jh", "$j$k",
          "10|j", "10|jj", "10|jk", "wj", "ej", "$jx", "$jix<Esc>j", "$jrxj", "jlk", "A<Esc>j", "I<Esc>j",
          "$j~k", "fej", "$Gk", "$ggj", "3|jjj", "$yyj", "$yyjp", "$ddj", "$jJk"]


def build(s):
    global somepos
    _sp = somepos
    somepos = lambda lines, step=2: list(_sp(lines, step))
    for bname, lines in BUFS.items():
        for l, c in somepos(lines, 6 if bname == "plain" else 99):
            for mo in LR:
                s.m("lr-%s-%s-%d.%d" % (slug(mo), bname, l + 1, c + 1), place(lines, l, c), mo, ["left-right"])
        for l, c in somepos(lines, 99):
            for mo in UD:
                s.m("ud-%s-%s-%d.%d" % (slug(mo), bname, l + 1, c + 1), place(lines, l, c), mo, ["up-down"])
        for l, c in somepos(lines, 99 if bname == "plain" else 999)[:6]:
            for mo in CHAINS:
                s.m("want-%s-%s-%d.%d" % (slug(mo), bname, l + 1, c + 1), place(lines, l, c), mo, ["curswant"])
    # whichwrap
    ww = ["ab", "", "cd", "ef"]
    for opt in ("whichwrap=", "whichwrap=b,s", "whichwrap=b,s,h,l,<,>,~,[,]"):
        for l, c in allpos(ww):
            for mo in ("h", "l", "<Space>", "<BS>", "<Left>", "<Right>", "3l", "3h", "5<Space>", "4<BS>", "dl", "dh",
                       "d<Space>", "d3l", "x", "X", "~", "3~", "yl", "i<Left><Left>x<Esc>", "a<Right><Right>x<Esc>"):
                s.m("ww-%s-%s-%d.%d" % (slug(opt[11:]) or "none", slug(mo), l + 1, c + 1), place(ww, l, c), mo,
                    ["whichwrap", "option"], options=[opt])
    # startofline
    so = ["    alpha beta", "gamma delta epsilon", "\tzeta", "eta theta", "  iota"]
    for opt in ("startofline", "nostartofline"):
        for l, c in ((0, 8), (1, 12), (3, 4)):
            for mo in ("G", "gg", "3G", "dd", "2dd", "dj", "dk", ">>", "<lt><lt>", "50%", ":3<CR>", "d2j", "yyp", "J",
                       "Vjd", "ddp", "ddP", ":2d<CR>", "==", "gJ", "<C-v>jd", "Vj>", "p", "P", "]p", ":m0<CR>", ":t.<CR>",
                       "!!", "gqq"):
                if mo == "!!":
                    continue
                reg = {"registers": {'"': {"text": ["LINE"], "type": "V"}}} if mo in ("p", "P", "]p") else {}
                s.m("sol-%s-%s-%d.%d" % (opt[:2], slug(mo), l + 1, c + 1), place(so, l, c), mo,
                    ["startofline", "option"], options=[opt], **reg)
    s.thin(0.45)
