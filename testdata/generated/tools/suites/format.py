"""gq gw = > < formatting."""
from lib import place, slug

AREA = "format"
TAGS = ["format"]
NOTES = "gq gw gqq gqip gqap with textwidth and formatoptions (t c q n 2 1 j l a w), comments, autoindent, joinspaces; = with cindent/autoindent/lisp-free; > < with shiftwidth/shiftround/expandtab/tabstop and counts; cursor position after gq vs gw"

P = ["aaa bbb ccc ddd eee fff ggg hhh iii jjj", "kkk lll", "", "  indented paragraph with several words in it", "  second line", "",
     "1. numbered item that is long enough to wrap", "   continuation", "", "// comment text that goes on and on and on", "// more", "",
     "x. Sentence one.  Sentence two is here. Three", "averyveryverylongwordthatcannotbebrokenatall yes"]
FK = ["gqq", "gqip", "gqap", "gqj", "gq}", "gqG", "gwip", "gww", "gwap", "Vjgq", "Vgw", "gqgq", "gqipu", "gqip.", "2gqq", "gqkgqq", "vipgq", "gqggG"]
FO = [["textwidth=20"], ["textwidth=30"], ["textwidth=20", "autoindent"], ["textwidth=20", "formatoptions=tcq"], ["textwidth=20", "formatoptions=tcqn", "autoindent"],
      ["textwidth=20", "formatoptions=tcq2", "autoindent"], ["textwidth=20", "formatoptions=tcq1"], ["textwidth=20", "formatoptions=tcqj"],
      ["textwidth=20", "formatoptions=q", "comments=://"], ["textwidth=20", "formatoptions=tcqw"], ["textwidth=0"], ["textwidth=0", "wrapmargin=50"],
      ["textwidth=20", "joinspaces"], ["textwidth=20", "formatoptions=tcqro", "comments=://"], ["textwidth=12", "formatoptions=tcqm"],
      ["textwidth=20", "smartindent"], ["textwidth=20", "expandtab", "shiftwidth=2"]]


def build(s):
    for l in (0, 1, 3, 6, 9, 12, 13):
        b = place(P, l, 2)
        for opts in FO:
            for keys in FK:
                s.m("gq-%d-%s-%s" % (l + 1, slug(",".join(opts).replace("textwidth", "tw").replace("formatoptions", "fo"), 30), slug(keys)), b, keys,
                    ["gq", "option"], options=opts, size=[12, 60])
    s.thin(0.13)
    I = ["if (a) {", "foo();", "      bar();", "\tif (b)", "baz();", "}", "", "  plain", "      text", "(lisp", "(code))"]
    for l in (0, 1, 3, 7):
        b = place(I, l, 0)
        for opts in (None, ["cindent"], ["cindent", "shiftwidth=2", "expandtab"], ["autoindent"], ["smartindent"], ["cindent", "shiftwidth=4", "tabstop=4"],
                     ["lisp"], ["cindent", "cinoptions=>2"], ["indentexpr=", "autoindent", "shiftwidth=3"]):
            for keys in ("==", "=G", "=ip", "=j", "3==", "=gg", "gg=G", "Vj=", "=a{", "=i{", "==.", "=Gu", "=%"):
                s.m("eq-%d-%s-%s" % (l + 1, slug(",".join(opts)) if opts else "def", slug(keys)), b, keys, ["equal"] + (["option"] if opts else []), options=opts)
    import zlib
    s.cases = [c for c in s.cases if not c["id"].startswith("eq-") or zlib.crc32(c["id"].encode()) % 100 < 40]
    S = ["a", "  b", "\tc", "   d", "", " \t e", "        f"]
    for l, c in ((0, 0), (1, 2), (3, 3), (5, 3)):
        b = place(S, l, c)
        for opts in (None, ["shiftwidth=4"], ["shiftwidth=4", "expandtab"], ["shiftwidth=3", "shiftround"], ["shiftwidth=2", "tabstop=4"],
                     ["shiftwidth=0", "tabstop=4"], ["shiftwidth=4", "shiftround", "expandtab"], ["shiftwidth=8", "tabstop=8", "noexpandtab"],
                     ["shiftwidth=4", "preserveindent"], ["shiftwidth=4", "tabstop=4", "copyindent"], ["shiftwidth=4", "vartabstop=4,8"]):
            for keys in (">>", "<lt><lt>", "3>>", "2<lt><lt>", ">j", "<lt>j", ">G", "<lt>G", ">ip", "Vj>", "Vj<lt>", "Vj3>", "Vj2<lt>", ">>.", "<lt><lt>.", ">>u",
                         ":><CR>", ":<lt><CR>", ":>>><CR>", ":<lt><lt><CR>", ":%><CR>", ":%<lt><CR>", ":> 3<CR>", ":2,4><CR>", ">>>>", ">><lt><lt>", ">k", "<lt>gg",
                         "<C-v>j>", "<C-v>jl<lt>", "v>", "i<C-t><Esc>", "i<C-d><Esc>", "A<C-t><C-t><Esc>", "i<C-t><C-d><C-d><Esc>"):
                s.m("shift-%d-%s-%s" % (l + 1, slug(",".join(opts).replace("shiftwidth", "sw").replace("tabstop", "ts")) if opts else "def", slug(keys)), b, keys,
                    ["shift"] + (["option"] if opts else []), options=opts)
    s.cases = [c for c in s.cases if not c["id"].startswith("shift-") or zlib.crc32(c["id"].encode()) % 100 < 20]
    h = s.c
    h("gq-cursor-moves-to-last-line", ["‸aaa bbb ccc ddd", "x"], "gqq", ["gq"], options=["textwidth=8"])
    h("gw-cursor-follows-text-wrapped-word", ["aaa bbb c‸cc ddd", "x"], "gww", ["gw"], options=["textwidth=8"])
    h("gw-cursor-follows-text-last-word", ["aaa bbb ccc d‸dd", "x"], "gww", ["gw"], options=["textwidth=8"])
    h("gq-joins-short-lines", ["‸a", "b", "c", "", "d"], "gqip", ["gq"], options=["textwidth=20"])
    h("gq-textwidth-zero-uses-79", ["‸" + "word " * 30 + "end"], "gqq", ["gq"], size=[10, 100])
    h("gq-textwidth-zero-narrow-window", ["‸" + "word " * 30 + "end"], "gqq", ["gq"], size=[10, 40])
    h("gq-keeps-indent-of-first-line", ["    ‸aaa bbb ccc ddd eee"], "gqq", ["gq"], options=["textwidth=12"])
    h("gq-second-line-indent-fo-2", ["  ‸aaa bbb", "ccc ddd eee fff ggg"], "gqip", ["gq"], options=["textwidth=12", "formatoptions+=2", "autoindent"])
    h("gq-long-word-not-broken", ["‸aaaaaaaaaaaaaaaaaaaa bbb"], "gqq", ["gq"], options=["textwidth=8"])
    h("gq-multibyte-width", ["‸日本語 日本語 日本語 日本語"], "gqq", ["gq", "multibyte"], options=["textwidth=10"])
    h("gq-multibyte-break-fo-m", ["‸日本語日本語日本語日本語"], "gqq", ["gq", "multibyte"], options=["textwidth=10", "formatoptions+=m"])
    h("gq-trailing-white-removed", ["‸aaa   ", "bbb  "], "gqj", ["gq"], options=["textwidth=20"])
    h("gq-tabs-count-as-width", ["‸a\tb\tc\td"], "gqq", ["gq"], options=["textwidth=12"])
    h("gq-marks", ["‸aaa bbb ccc ddd eee"], "gqq", ["gq", "marks"], options=["textwidth=8"])
    h("gq-registers-untouched", ["‸aaa bbb ccc ddd eee"], "gqq", ["gq", "register"], options=["textwidth=8"])
    h("gq-comment-leader-repeated", ["‸# aaa bbb ccc ddd eee"], "gqq", ["gq", "comments"], options=["textwidth=10", "comments=:#", "formatoptions=tcq"])
    h("gq-comment-without-q-flag", ["‸# aaa bbb ccc ddd eee"], "gqq", ["gq", "comments"], options=["textwidth=10", "comments=:#", "formatoptions=tc"])
    h("gq-joins-comment-lines-removing-leader", ["‸# aaa", "# bbb"], "gqj", ["gq", "comments"], options=["textwidth=30", "comments=:#", "formatoptions=tcqj"])
    h("shift-count-over-end-fails-unlike-dd", ["a", "‸b"], "5>>", ["shift", "expect-fail"])
    h("shift-left-at-zero-no-change", ["‸a"], "<lt><lt>", ["shift"])
    h("shift-keeps-cursor-nonblank", ["  a‸bc"], ">>", ["shift"])
    h("shift-visual-keeps-first-line-cursor", ["a", "‸b", "c"], "Vj>", ["shift"])
    h("shift-hash-smartindent", ["‸#define X"], ">>", ["shift", "option"], options=["smartindent"])
