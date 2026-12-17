"""Marks, jump list, change list."""
from lib import place, slug

AREA = "marks"
TAGS = ["marks"]
NOTES = "m{a-z} ` ' with operators, mark adjustment after inserting/deleting lines and text, `[ `] `< `> `^ `. `` '' ; jump list <C-o> <C-i> <Tab> with which commands are jumps; g; g, change list; :marks-free, :k, :delmarks; state.jumps/state.changes captured"

B = ["line one here", "  line two", "", "line four x", "line five", "line six", "seven", "eight"]


def build(s):
    h = s.c
    # jump with every mark flavour as motion and with operators
    for keys in ("`a", "'a", "`b", "'b", "d`a", "d'a", "y`b", "y'b", "c`aX<Esc>", "c'aX<Esc>", "v`a", "V'a", "<C-v>`b", "g`a", "g'a",
                 "`a``", "'a''", "`b````", "'a`a", "d``", "`ad``", "'bd''", "y`a``", "`a<C-o>", "`a<C-o><C-i>", "'b<C-o><C-o>",
                 "`a`b<C-o><C-o><C-i>", "`a`b<C-o><C-o><Tab><Tab>", "`[", "`]", "'[", "`<lt>", "`>", "`^", "`.", "'.", "`c", "'c", "`A", "`0",
                 "]`", "[`", "]'", "['", "2]`", "d]'", "`a]`", "G[`", "G['", "gg]`]`", ">'a", "gU`b", "!'a".replace("!", "="), "gq'b"):
        for l, c in ((2, 0), (3, 5), (7, 2)):
            s.m("jump-%s-%d.%d" % (slug(keys), l + 1, c + 1), place(B, l, c), keys, ["jump"], marks={"a": [1, 6], "b": [5, 3]})
    s.thin(0.6)
    # mark adjustment
    for keys in ("ggOnew<Esc>", "ggdd", "ggJ", "gg2dd", "jdd", "jddu", "jjdd", "Gdd", "ggix<Esc>", "ggxx", "jjjdd", "4GJ", "4GkJ",
                 "5GOx<Esc>", "5Gox<Esc>", "5GIxx<Esc>", "5Gx", "5Gdd", "5Gddu", "5GddP", "5Gddp", "5GD", "5G0D", "5Gcc<Esc>", "5GS<Esc>",
                 ":5d<CR>", ":4,6d<CR>", ":5m0<CR>", ":5m$<CR>", ":1m5<CR>", ":5t0<CR>", ":5,6m1<CR>", ":4,5j<CR>", ":5s/line/L/<CR>",
                 ":5s/i/\\r/<CR>", ":g/five/d<CR>", ":5><CR>", "5G>>", "5Gr<CR>", "5Ga<CR><Esc>", "5G0i<CR><Esc>", "5G~", "5Gguu",
                 "4GVjd", "5Gyyp", "5GyyP", "5G:sort<CR>", ":%sort!<CR>", ":5,6!".replace(":5,6!", ":5,6co0<CR>"), "5Gddggu", "5Gddu<C-r>",
                 "4Gdj", "4Gdju", "5Gxu", "5Gdw", "5G0dw", "5Gwi <Esc>", "5G0i  <Esc>", "5GgUU", ":5le 4<CR>", ":%s/^/> /<CR>", ":%j<CR>"):
        for tail in ("`a", "'b", "`b"):
            s.m("adjust-%s-%s" % (slug(keys), slug(tail)), place(B, 0, 0), keys + tail, ["adjust"], marks={"a": [1, 6], "b": [5, 7]})
    import zlib
    s.cases = [c for c in s.cases if not c["id"].startswith("adjust-") or zlib.crc32(c["id"].encode()) % 100 < 55]
    # setting marks
    h("m-sets-mark-col", place(B, 3, 5), "maggx`a", ["set"])
    h("mark-apostrophe-first-nonblank", place(B, 1, 7), "magg'a", ["set"])
    h("mark-overwrite", place(B, 3, 5), "majma`a", ["set"])
    h("m-apostrophe-sets-context", place(B, 3, 5), "m'gg''", ["set"])
    h("m-backtick-sets-context", place(B, 3, 5), "m`gg``", ["set"])
    h("m-bracket-sets-change-start", place(B, 3, 5), "m[gg`[", ["set"])
    h("m-lt-sets-visual-start", place(B, 3, 5), "m<lt>jjm>gggv", ["set", "visual"])
    h("ex-mark", place(B, 3, 5), ":2mark q<CR>'q", ["ex"])
    h("ex-k", place(B, 3, 5), ":6k z<CR>'z", ["ex"])
    h("ex-k-nospace", place(B, 3, 5), ":6kz<CR>`z", ["ex"])
    h("ex-delmarks", place(B, 3, 5), "mamb:delmarks a<CR>`b", ["ex"])
    h("ex-delmarks-jump-fails", place(B, 3, 5), "ma:delmarks a<CR>gg`a", ["ex", "expect-fail"])
    h("ex-delmarks-bang", place(B, 3, 5), "mamb:delmarks!<CR>", ["ex"])
    h("ex-delmarks-range", place(B, 3, 5), "mambmcmd:delmarks b-c<CR>", ["ex"])
    h("mark-unset-fails", place(B, 3, 5), "`q", ["expect-fail"])
    h("mark-unset-operator-fails", place(B, 3, 5), "d'q", ["expect-fail"])
    h("mark-in-ex-range", place(B, 1, 0), "majjmb:'a,'bd<CR>", ["ex"])
    h("mark-line-deleted-is-gone", place(B, 3, 5), "maddgg`a", ["adjust", "expect-fail"])
    h("mark-line-deleted-undo-restores", place(B, 3, 5), "maddugg`a", ["adjust"])
    h("mark-col-beyond-eol-clamps", place(B, 3, 9), "ma0D`a", ["adjust"])
    h("mark-stays-on-col-after-insert-before", place(B, 3, 5), "ma0iXX<Esc>`a", ["adjust"])
    h("mark-after-join-moves-to-joined-line", place(B, 4, 2), "makJ`a", ["adjust"])
    # special marks
    h("bracket-marks-after-yank", place(B, 3, 5), "yiwgg`]", ["special"])
    h("bracket-marks-after-delete", place(B, 3, 5), "diwgg`[", ["special"])
    h("bracket-marks-after-put-lines", place(B, 3, 5), "yjPgg']", ["special"])
    h("bracket-marks-after-change", place(B, 3, 5), "ciwfoo bar<Esc>gg`[", ["special"])
    h("bracket-marks-after-shift", place(B, 3, 5), ">jgg']", ["special"])
    h("bracket-marks-after-join", place(B, 3, 5), "Jgg`[", ["special"])
    h("bracket-marks-after-undo", place(B, 3, 5), "ddggu`]", ["special"])
    h("bracket-marks-after-substitute", place(B, 0, 0), ":3,5s/line/L/<CR>gg']", ["special"])
    h("bracket-marks-after-global", place(B, 0, 0), ":g/line/s/i/I/<CR>gg`[", ["special"])
    h("y-backtick-bracket", place(B, 3, 5), "yiwy`]", ["special"])
    h("select-last-put", place(B, 3, 5), "yiw$p`[v`]", ["special"])
    h("dot-mark-after-change", place(B, 3, 5), "xgg`.", ["special"])
    h("dot-mark-after-insert", place(B, 3, 5), "ifoo<Esc>gg`.", ["special"])
    h("dot-mark-after-undo", place(B, 3, 5), "xjjxugg`.", ["special"])
    h("caret-mark-after-insert", place(B, 3, 5), "ifoo<Esc>gg`^", ["special"])
    h("caret-mark-insert-at-eol", place(B, 3, 5), "Afoo<Esc>gg`^", ["special"])
    h("quote-mark-unset-in-fresh-buffer", place(B, 3, 5), "`\"", ["special"])
    # jump list
    J = [str(i) for i in range(1, 31)]
    for keys in ("G<C-o>", "Ggg<C-o><C-o>", "G<C-o><C-i>", "10G20G<C-o><C-o>", "10G20G<C-o><C-o><C-i>", "10G20G5G<C-o><C-o><C-o><C-i><C-i>",
                 "10G20G<C-o>15G<C-o><C-o>", "10G20G2<C-o>", "10G20G30G3<C-o>2<C-i>", "/7<CR><C-o>", "/7<CR>n<C-o>", "/7<CR>nn<C-o><C-o>",
                 "*<C-o>", "}<C-o>", "{<C-o>", "L<C-o>", "H<C-o>", "M<C-o>", "%<C-o>", "5j<C-o>", "jjj<C-o>", "10G``", "10G''", "10G20G``",
                 "10G20G````", "10G<C-o>``", "10Gdd<C-o>", "10G20G:15d<CR><C-o>", "10G20G:1,12d<CR><C-o><C-o>", "10Gma20G`a<C-o>",
                 "10Gma20G'a<C-o><C-o>", "10Gma20Gg`a<C-o>", ":10<CR><C-o>", ":10<CR>:20<CR><C-o><C-o>", "10G20G10G<C-o><C-o>",
                 "10G10G<C-o>", "10G20G<C-o><C-o><C-o>", "<C-o>", "<C-i>", "G<C-i>", "10G20G<C-o>dd<C-o>", "10G20G:clearjumps<CR><C-o>",
                 "50%<C-o>", "10Gu<C-o>", "10Gix<Esc>20G<C-o>", "10G20Gg;<C-o>", "10G(<C-o>", "10G)<C-o>", "10G]]<C-o>", "10G[[<C-o>",
                 "10G:s/1/x/<CR><C-o>", "10G:g/5/s/5/x/<CR><C-o>", "10GN", "3<C-o>", "10G20G<C-o><C-o>30G<C-o>", "10|G<C-o>", "10G<Tab>",
                 "10G20G<C-o><C-o><Tab><Tab>", "10Gg``", "G:keepjumps normal! gg<CR><C-o>", "10G20G30G<C-o><C-o>``"):
        s.m("jumplist-%s" % slug(keys), place(J, 4, 0), keys, ["jumplist"], size=[10, 40])
    # change list
    C = ["one", "two", "three", "four", "five", "six"]
    for keys in ("xjxjxg;", "xjxjxg;g;", "xjxjxg;g;g;", "xjxjxg;g;g,", "xjxjx2g;", "xjxjxg;g;g;g;", "xjxjxg,", "g;", "g,", "xg;", "xjjxggg;",
                 "xGxggg;g;", "x$xg;", "xjxkxg;g;", "xjxjxg;xg;", "xjxug;", "xjxuug;", "xjxu<C-r>g;", "xjddg;", "xjxggddg;", "xjxggOnew<Esc>g;",
                 "ix<Esc>jiy<Esc>jg;g;", "xjxjx3g;", "xjxjxg;g;2g,", "Ax<Esc>ggg;", "xjxjx99g;", "ddg;", "xGddg;", ":2s/w/W/<CR>Gg;",
                 ":%s/o/0/<CR>ggg;g;", "xjxjxg;g;g;g,g,g,", "xlxlxg;g;", "xwwxg;g;", "x5lxg;g;", "Jg;", ">>jg;", "~jg;", "rxjg;", "pg;",
                 "yyjpggg;", "xjxg;ix<Esc>g;g;", "xjx`.", "xjxg;`."):
        s.m("changelist-%s" % slug(keys), place(C, 0, 1), keys, ["changelist"])
    h("changelist-same-line-far-columns", ["‸" + "x" * 120], "x100lxg;g;", ["changelist"])
    h("changelist-same-line-near-columns-merged", ["‸" + "x" * 120], "x10lxg;", ["changelist"])
    h("changelist-textwidth-threshold", ["‸" + "x" * 120], "x30lxg;g;", ["changelist", "option"], options=["textwidth=20"])
    h("jumps-checkpointed", place(J, 4, 0), "10G<CP>20G<CP><C-o><CP><C-o><CP><C-i>", ["jumplist", "checkpoint"], size=[10, 40])
