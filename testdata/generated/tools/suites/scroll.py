"""Screen-dependent commands (all cases set `size`)."""
from lib import place, slug

AREA = "scroll"
TAGS = ["scroll"]
NOTES = "H M L, <C-f> <C-b> <C-d> <C-u> <C-e> <C-y> with counts, zt zz zb z<CR> z. z- z+ z^, scrolloff/scroll/startofline; wrapped lines: gj gk g0 g^ g$ gm gM; nowrap: zl zh zL zH zs ze sidescroll sidescrolloff; state.topline and state.view recorded. Cursor always starts on line 1 so that the initial topline is 1 for any implementation"

N100 = [str(i) for i in range(1, 101)]
N15 = [str(i) for i in range(1, 16)]
MIX = ["%d %s" % (i, "word " * (i % 7)) for i in range(1, 41)]
PRE = ["", "20G", "20Gzt", "20Gzb", "50Gzz", "G", "95Gzt", "5G", "12Gzt", "Gzb", "3<C-e>", "30Gzt4j"]
CMD = ["H", "M", "L", "3H", "3L", "99H", "99L", "<C-f>", "<C-b>", "2<C-f>", "2<C-b>", "<C-d>", "<C-u>", "3<C-d>", "3<C-u>", "<C-e>", "<C-y>", "5<C-e>", "5<C-y>",
       "zt", "zz", "zb", "z<CR>", "z.", "z-", "z+", "z^", "dH", "dL", "dM", "yL", "cHX<Esc>", "<C-d><C-d>", "<C-f><C-b>", "3<C-d><C-d>", "3<C-d><C-u>", "<PageDown>",
       "<PageUp>", "<S-Down>", "<S-Up>", "10zt", "30zz", "40z<CR>", "60zb", "zt<C-y>", "<C-e>j", "<C-y>k", "<C-f><C-f><C-f>", "<C-b><C-b>", "99<C-e>", "99<C-y>", "99<C-d>",
       "99<C-u>", "99<C-f>", "<C-d>k", "<C-u>j", "Lj", "Hk", "Ljjj", "Hkkk", "Mzt", "Lzt", "Hzb", "<C-e><C-e><C-y>", "jjjj<C-e><C-e><C-e>", "zb<C-e>", "zt<C-d>",
       "vL", "VH", "v<C-d>", "v<C-f>d", "5j", "15j", "15k", "}", "/7<CR>", "50%", "ddp<C-e>", "<C-d>dd", "Ox<Esc>", "ox<Esc>", "J", "dG", "dgg", "z5<CR>", "zh", "z=".replace("z=", "zl"),
       "<C-e>.", "2<C-d>jj<C-d>", "<C-f>H", "<C-f>L", "<C-b>M"]
OPTS = [None, ["scrolloff=2"], ["scrolloff=5"], ["scrolloff=999"], ["nostartofline"], ["scroll=3"], ["scrolloff=3", "nostartofline"], ["scrolljump=5"], ["scrolljump=-50"]]


def build(s):
    for size in ([10, 40], [7, 30], [24, 80]):
        for pre in PRE:
            for opts in OPTS:
                for cmd in CMD:
                    s.m("n100-%dx%d-%s-%s-%s" % (size[0], size[1], slug(pre) or "top", slug(",".join(opts)) if opts else "def", slug(cmd)),
                        place(N100, 0, 0), pre + cmd, ["option"] if opts else [], options=opts, size=size)
    s.thin(0.018)
    for size in ([10, 40], [20, 40]):
        for pre in ("", "G", "8G", "5Gzt"):
            for cmd in CMD:
                s.m("n15-%dx%d-%s-%s" % (size[0], size[1], slug(pre) or "top", slug(cmd)), place(N15, 0, 0), pre + cmd, ["short-buffer"], size=size)
    import zlib
    s.cases = [c for c in s.cases if not c["id"].startswith("n15-") or zlib.crc32(c["id"].encode()) % 100 < 22]
    # wrapped long lines
    LONG = ["short", "x" * 3 + " " + " ".join("w%02d" % i for i in range(30)), "mid " * 12, "", "\tindented " + "abc " * 15, "日本語" * 20, "tail"]
    WK = ["gj", "gk", "g0", "g^", "g$", "gm", "gM", "2gj", "3gj", "2gk", "gjgj", "gjgk", "g$gj", "g0gj", "$gj", "$gk", "g$g$", "2g$", "3g0".replace("3g0", "g0g0"), "gmgj",
          "50gM", "dgj", "dgk", "dg$", "dg0", "yg$", "cg$X<Esc>", "vg$", "vgjd", "g<Down>", "g<Up>", "g<End>", "g<Home>", "gjx", "g$x", "gjix<Esc>", "A<Esc>gk", "20|gj",
          "20|gjgj", "45|gk", "g$j", "g$k", "gj$", "j", "k", "$", "0", "^", "<C-e>", "<C-y>", "<C-d>", "<C-f>", "zt", "zb", "zz", "H", "L", "M", "gjzt", "<C-e>gj", "10gj", "10gk",
          "g$gjgk", "gmgm", "g_", "w", "5w", "$gjgjgj", "g0g$", "8gjg0", "gJ", "J", "ggg$", "Gg0", "i<Down>x<Esc>", "A<Up>x<Esc>", "i<End>x<Esc>", "i<Home>x<Esc>"]
    for size in ([8, 20], [10, 33]):
        for l, pre in ((0, ""), (0, "j"), (0, "j25l"), (0, "j$"), (0, "jj10l"), (0, "4j"), (0, "5j7l"), (0, "G")):
            for opts in (None, ["nowrap"], ["linebreak"], ["wrap", "showbreak=>>"], ["scrolloff=2"], ["display=lastline"], ["smoothscroll"], ["breakindent"],
                         ["virtualedit=all"], ["nowrap", "sidescroll=1"], ["nowrap", "sidescroll=5", "sidescrolloff=3"], ["wrap", "number"], ["nostartofline"]):
                for cmd in WK:
                    s.m("wrap-%dx%d-%s-%s-%s" % (size[0], size[1], slug(pre) or "top", slug(",".join(opts)) if opts else "def", slug(cmd)),
                        place(LONG, 0, 0), pre + cmd, ["wrap"] + (["option"] if opts else []), options=opts, size=size)
    s.cases = [c for c in s.cases if not c["id"].startswith("wrap-") or zlib.crc32(c["id"].encode()) % 1000 < 20]
    # horizontal scrolling with nowrap
    HB = ["0123456789" * 8, "short", "", "abcdefghij" * 5]
    HK = ["zl", "zh", "5zl", "5zh", "zL", "zH", "zs", "ze", "$", "0", "40|", "40|zs", "40|ze", "$zh", "$zH", "40|zHzH", "30lzl", "$0", "60|zs10h", "60|ze10l", "40|zszL",
          "$j", "$jj", "$jjj", "40|j", "40|jk", "A<Esc>", "$i<Esc>", "60|ix<Esc>", "zL$", "20zl", "20zlh", "20zl0", "99zl", "99zh", "40|zsjk", "w", "$b", "40|D", "$x", "$X",
          "fa", "$F0", "60|zeV", "60|zsvj", "g$", "g0", "gm", "40|g0", "40|g$", "40|gm", "zLg0", "zLg$", "zLgm", "zLg^", "3jzL", "3j$", "3j$zH"]
    for size in ([6, 20], [6, 31]):
        for opts in (["nowrap"], ["nowrap", "sidescroll=1"], ["nowrap", "sidescroll=5"], ["nowrap", "sidescrolloff=4"], ["nowrap", "sidescroll=1", "sidescrolloff=4"],
                     ["nowrap", "sidescrolloff=999"], ["nowrap", "virtualedit=all"], ["wrap"]):
            for cmd in HK:
                s.m("hor-%dx%d-%s-%s" % (size[0], size[1], slug(",".join(opts[1:])) or opts[0], slug(cmd)), place(HB, 0, 0), cmd, ["horizontal", "option"], options=opts, size=size)
    s.cases = [c for c in s.cases if not c["id"].startswith("hor-") or zlib.crc32(c["id"].encode()) % 100 < 20]
    h = s.c
    b = place(N100, 0, 0)
    h("ctrl-d-count-sets-scroll-option", b, "5<C-d><C-d><C-u>", ["scroll-option"], size=[20, 40])
    h("ctrl-d-default-half-window", b, "<C-d>", ["scroll-option"], size=[20, 40])
    h("ctrl-d-at-end-fails", b, "G<C-d>", ["expect-fail"], size=[10, 40])
    h("ctrl-u-at-top-fails", b, "<C-u>", ["expect-fail"], size=[10, 40])
    h("ctrl-f-two-lines-overlap", b, "<C-f>", [], size=[10, 40])
    h("ctrl-b-two-lines-overlap", b, "50Gzt<C-b>", [], size=[10, 40])
    h("ctrl-f-near-end", b, "92Gzt<C-f>", [], size=[10, 40])
    h("ctrl-f-at-end-fails", b, "G<C-f>", ["expect-fail"], size=[10, 40])
    h("ctrl-b-at-top-fails", b, "<C-b>", ["expect-fail"], size=[10, 40])
    h("ctrl-e-moves-cursor-when-off-screen", b, "<C-e><C-e>", [], size=[10, 40])
    h("ctrl-y-moves-cursor-when-off-screen", b, "50GzbGzb50Gzb<C-y><C-y>".replace("50GzbGzb", ""), [], size=[10, 40])
    h("ctrl-y-at-top-noop", b, "<C-y>", [], size=[10, 40])
    h("zt-count-is-line", b, "30zt", [], size=[10, 40])
    h("z-cr-moves-to-first-nonblank", ["‸a"] + ["   line %d" % i for i in range(2, 60)], "20G$z<CR>", [], size=[10, 40])
    h("zt-keeps-column", ["‸a"] + ["   line %d" % i for i in range(2, 60)], "20G$zt", [], size=[10, 40])
    h("z-dot-first-nonblank", ["‸a"] + ["   line %d" % i for i in range(2, 60)], "20G$z.", [], size=[10, 40])
    h("zz-keeps-column", ["‸a"] + ["   line %d" % i for i in range(2, 60)], "20G$zz", [], size=[10, 40])
    h("z-minus-first-nonblank", ["‸a"] + ["   line %d" % i for i in range(2, 60)], "20G$z-", [], size=[10, 40])
    h("zb-keeps-column", ["‸a"] + ["   line %d" % i for i in range(2, 60)], "20G$zb", [], size=[10, 40])
    h("H-first-nonblank", ["‸a"] + ["   line %d" % i for i in range(2, 60)], "20Gzt5j$H", [], size=[10, 40])
    h("H-nostartofline-keeps-col", ["‸a"] + ["   line %d" % i for i in range(2, 60)], "20Gzt5j$H", ["option"], options=["nostartofline"], size=[10, 40])
    h("L-short-buffer", ["‸1", "2", "3"], "L", ["short-buffer"], size=[10, 40])
    h("M-short-buffer", ["‸1", "2", "3", "4"], "M", ["short-buffer"], size=[10, 40])
    h("L-count-from-bottom", b, "3L", [], size=[10, 40])
    h("H-count-from-top", b, "3H", [], size=[10, 40])
    h("H-is-linewise-for-operators", b, "5GdH", ["operator"], size=[10, 40])
    h("G-scrolls-to-end", b, "G", [], size=[10, 40])
    h("gg-after-G", b, "Ggg", [], size=[10, 40])
    h("jump-far-centers", b, "50G", [], size=[10, 40])
    h("jump-near-scrolls-minimal", b, "12G", [], size=[10, 40])
    h("search-far-centers", b, "/77<CR>", [], size=[10, 40])
    h("scrolloff-keeps-margin-on-j", b, "9j", ["option"], options=["scrolloff=3"], size=[10, 40])
    h("scrolloff-999-centers", b, "30j", ["option"], options=["scrolloff=999"], size=[10, 40])
    h("scrolloff-H-L-respect-margin", b, "30GztHL", ["option"], options=["scrolloff=3"], size=[10, 40])
    h("delete-lines-above-keeps-view", b, "50Gzt:1,10d<CR>", [], size=[10, 40])
    h("undo-scroll-position", b, "50Gddggu", [], size=[10, 40])
    h("checkpointed-scrolling", b, "<C-f><CP><C-f><CP><C-b><CP><C-d><CP><C-u>", ["checkpoint"], size=[10, 40])
    h("gj-on-short-line-like-j", ["‸abc", "def"], "lgj", ["wrap"], size=[8, 20])
    h("gj-keeps-screen-column", ["‸" + "abcdefghij" * 6, "xyz"], "5lgjgjgj", ["wrap"], size=[8, 20])
    h("gk-from-next-line-into-wrapped", ["‸" + "abcdefghij" * 6, "xyz"], "jlgk", ["wrap"], size=[8, 20])
    h("g-dollar-screen-line-end", ["‸" + "abcdefghij" * 6], "g$", ["wrap"], size=[8, 20])
    h("g-dollar-count-next-screen-line", ["‸" + "abcdefghij" * 6], "2g$", ["wrap"], size=[8, 20])
    h("g0-screen-line-start", ["‸" + "abcdefghij" * 6], "25lg0", ["wrap"], size=[8, 20])
    h("gm-middle-of-screen", ["‸" + "abcdefghij" * 6], "gm", ["wrap"], size=[8, 20])
    h("gM-middle-of-text", ["‸" + "abcdefghij" * 6], "gM", ["wrap"], size=[8, 20])
    h("gM-count-percentage", ["‸" + "abcdefghij" * 6], "25gM", ["wrap"], size=[8, 20])
    h("g-dollar-then-j-keeps-screen-end-no", ["‸" + "abcdefghij" * 6, "abcdefghij" * 6], "g$j", ["wrap"], size=[8, 20])
    h("dgj-characterwise-exclusive", ["‸" + "abcdefghij" * 6], "5ldgj", ["wrap", "operator"], size=[8, 20])
    h("wide-chars-wrap", ["‸" + "日本語" * 10, "x"], "gjgj", ["wrap", "multibyte"], size=[8, 21])
    h("tab-in-wrapped-line", ["‸\t" + "abcdefghij" * 3, "x"], "gjgj", ["wrap", "tab"], size=[8, 20])
