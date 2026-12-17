"""Visual mode: characterwise, linewise, blockwise."""
from lib import place, slug

AREA = "visual"
TAGS = ["visual"]
NOTES = "v V CTRL-V x motions x operators (d c y > < ~ u U J gJ r p P x X D C S R Y s o O gv gq = g? I A $ aw/ip objects); mode switching; counts (1v, 3v-free); selection=exclusive/old; virtualedit=block/all; block with short lines, tabs, wide chars; '< '> marks and gv after edits"

B = ["alpha beta gamma", "  delta eps", "", "zeta eta theta iota", "ab", "\tkappa\tlam"]
POS = [(0, 6), (1, 4), (3, 9), (4, 1), (5, 2)]
SEL = ["v", "vl", "ve", "vb", "v$", "v0", "vj", "vk", "vjj", "vw", "viw", "vaw", "v2j", "vG", "vgg", "v}", "v3l", "vjh", "vjo", "vjoj",
       "V", "Vj", "Vk", "V2j", "VG", "Vgg", "Vjo", "V}", "Vip",
       "<C-v>", "<C-v>j", "<C-v>jl", "<C-v>jll", "<C-v>2j3l", "<C-v>j$", "<C-v>k", "<C-v>kh", "<C-v>jlo", "<C-v>jlO", "<C-v>jloO",
       "<C-v>jb", "<C-v>je", "<C-v>3j$", "<C-v>jj0", "<C-v>G", "<C-v>3jw"]
OPS = ["d", "x", "y", "c!<Esc>", "s!<Esc>", ">", "<lt>", "~", "u", "U", "J", "gJ", "rX", "p", "P", "D", "X", "C!<Esc>", "S!<Esc>",
       "R!<Esc>", "Y", "<Esc>", "<Esc>gv", "o<Esc>", "y`<lt>", "y`>", "d.", "ygvd", "g?", "=", "gq", "I!<Esc>", "A!<Esc>",
       "2>", "3J", "dp", "yP", "ygv<Esc>", "v", "V", "<C-v>", "vgv", "dgv", "dgvd", ":s/a/A/g<CR>", "o", "O", "aw", "iw", "ip", "$", "0",
       "<Esc>gvo<Esc>", "yu", "du", "c!<Esc>u", "c!<Esc>.", "I!<Esc>j.", "A!<Esc>u", "gU", "gu", "g~", "\"ay\"aP", "\"_d", "y1v<Esc>",
       "<Esc>1vd", "d1v", "yj.", "~.", ">.", "Jgv", "pgv", "ygvp", "<C-a>", "g<C-a>", "!", "gw", "zf", "gv", "gn", "ab", "i(", "it"]
REG = {'"': {"text": ["PUT"], "type": "v"}}


def build(s):
    for l, c in POS:
        b = place(B, l, c)
        for sel in SEL:
            for op in OPS:
                if op in ("!", "zf"):
                    continue
                keys = sel + op
                s.m("%s-%d.%d" % (slug(keys), l + 1, c + 1), b, keys, ["block" if sel[0] == "<" else "line" if sel[0] == "V" else "char"],
                    registers=REG if op[0] in "pP" else None)
    s.thin(0.035)
    # block mode in depth
    BL = ["abcdefgh", "ab", "abcdefgh", "", "abcdefghij", "a\tb\tc", "日本語abc"]
    for l, c in ((0, 1), (0, 4), (1, 1), (2, 6), (4, 3)):
        b = place(BL, l, c)
        for sel in ("<C-v>jj", "<C-v>jjl", "<C-v>jjll", "<C-v>jj$", "<C-v>4j", "<C-v>4jl", "<C-v>4j$", "<C-v>6jl", "<C-v>6j$", "<C-v>jjh",
                    "<C-v>5jll", "<C-v>3jl"):
            for op in ("d", "y", "c!<Esc>", "I!<Esc>", "A!<Esc>", "rX", "~", "U", ">", "<lt>", "J", "p", "P", "yP", "yp", "y$p", "o", "O",
                       "D", "C!<Esc>", "s!<Esc>", "x", "I<Esc>", "A<Esc>", "c<Esc>", "I!<CR>?<Esc>", "A!<BS>?<Esc>", "I!<Esc>u", "c!<Esc>.",
                       "dP", "dp", "d$p", "ygvp", "$A!<Esc>", "$d", "$y", "ld", "hd", "oO<Esc>", "I!<Esc>.", "A!<Esc>.", "2>", "g?", "yGp", "ygg0P"):
                keys = sel + op
                s.m("blk-%s-%d.%d" % (slug(keys), l + 1, c + 1), b, keys, ["block"], registers={'"': {"text": ["12", "3"], "type": "b"}} if op in "pP" else None)
    cases_before = len(s.cases)
    s.cases = [c for c in s.cases]  # keep order
    # options: selection, virtualedit
    SB = ["abc def", "gh", "", "ijkl mn"]
    for opts in (["selection=inclusive"], ["selection=exclusive"], ["selection=old"], ["virtualedit=block"], ["virtualedit=all"],
                 ["virtualedit=onemore"], ["selection=exclusive", "virtualedit=onemore"], ["virtualedit=block", "selection=exclusive"]):
        for l, c in ((0, 2), (1, 1), (3, 5)):
            b = place(SB, l, c)
            for keys in ("vld", "v$d", "v$y", "vey", "vwd", "viwd", "vawd", "vjd", "v$jd", "vhd", "vbd", "vd", "vlc!<Esc>", "v$hd",
                         "vllly", "v$ly", "<C-v>jld", "<C-v>j$d", "<C-v>jlllld", "<C-v>jjlllc!<Esc>", "<C-v>jjA!<Esc>", "<C-v>jj$A!<Esc>",
                         "<C-v>jjlllA!<Esc>", "<C-v>jjlllI!<Esc>", "<C-v>kllly", "<C-v>jllllrX", "$lx", "$li!<Esc>", "$a!<Esc>", "$lll", "$jl",
                         "<C-v>jlllo", "<C-v>jlll$y", "vly`>", "v$y`>", "vlygv", "v$<Esc>gv", "vly1v", "Vjd", "vlp", "<C-v>$jd", "v$o<Esc>",
                         "10|", "10|ix<Esc>", "10|rx", "10|x", "10|p", "A<Esc>l", "$lD", "$llyl", "$lr!", "$l~", "<C-v>10|jd", "<C-v>8|A!<Esc>"):
                s.m("opt-%s-%s-%d.%d" % (slug(",".join(opts)).replace("selection", "sel").replace("virtualedit", "ve"), slug(keys), l + 1, c + 1),
                    b, keys, ["option", opts[0].split("=")[0]], options=opts, registers=REG)
    keep = s.cases[:cases_before]
    import zlib
    s.cases = keep + [c for c in s.cases[cases_before:] if zlib.crc32(c["id"].encode()) % 100 < 35]
    # block thinning
    s.cases = [c for c in s.cases if not c["id"].startswith("blk-") or zlib.crc32(c["id"].encode()) % 100 < 15]

    h = s.c
    h("v-count-reselect-same-size", ["‸abc def ghi", "jkl mno"], "vllyw1v", ["count"])
    h("v-count-multiplies-size", ["‸abc def ghi jkl mno"], "vlyw3v", ["count"])
    h("V-count-reselect-lines", ["‸a", "b", "c", "d", "e"], "Vjyjj1V", ["count"])
    h("v-count-starts-with-n-chars", ["‸abcdef"], "3v", ["count"])
    h("gv-reselect-char", ["‸abc def"], "vee<Esc>0gv", ["gv"])
    h("gv-reselect-line", ["‸a", "b", "c"], "Vj<Esc>Ggv", ["gv"])
    h("gv-reselect-block", ["‸abc", "def", "ghi"], "<C-v>jl<Esc>Ggv", ["gv"])
    h("gv-swaps-with-current", ["‸abc def ghi"], "ve<Esc>wwvegv", ["gv"])
    h("gv-after-delete-lines", ["a", "‸b", "c", "d"], "Vjdgv", ["gv"])
    h("gv-after-put-selects-old-area", ["‸abc def"], "yiwwviwpgv", ["gv"])
    h("gv-cursor-end-remembered", ["abc ‸def ghi"], "vb<Esc>$gv", ["gv"])
    h("gv-without-previous-fails", ["‸abc"], "gv", ["gv", "expect-fail"])
    h("gv-block-dollar-remembered", ["‸ab", "abcd", "abc"], "<C-v>jj$<Esc>gvd", ["gv", "block"])
    h("o-swaps-ends", ["abc‸def"], "vllohh", [])
    h("O-in-char-mode-like-o", ["a‸bcdef"], "vllOh", [])
    h("O-block-swaps-horizontally", ["a‸bcdef", "abcdef"], "<C-v>jllOd", ["block"])
    h("mode-switch-v-to-V-and-back", ["a‸bc", "def"], "vjVv", [])
    h("mode-switch-keeps-ends", ["a‸bc", "def"], "vjl<C-v>d", ["block"])
    h("v-esc-cursor-stays", ["a‸bcdef"], "vll<Esc>", [])
    h("v-v-ends-visual", ["a‸bcdef"], "vllv", [])
    h("V-V-ends-visual", ["a‸bcdef"], "VV", [])
    h("ctrl-v-twice-ends", ["a‸bcdef"], "<C-v>l<C-v>", [])
    h("marks-lt-gt-order-backward-selection", ["abc ‸def"], "vb<Esc>", ["marks"])
    h("marks-lt-gt-linewise-columns", ["a‸bc", "def"], "Vj<Esc>", ["marks"])
    h("marks-lt-gt-jump", ["‸abc def ghi"], "wve<Esc>0`>", ["marks"])
    h("apostrophe-lt-jump", ["a", "  ‸b", "c"], "Vj<Esc>gg'>", ["marks"])
    h("colon-in-visual-inserts-range", ["‸a", "b", "c"], "Vj:", ["cmdline"])
    h("colon-range-after-visual", ["‸a", "b", "c"], "Vj<Esc>:'<lt>,'>d<CR>", ["cmdline"])
    h("visual-J-joins-selected-lines", ["‸a", "b", "c", "d"], "VjjJ", ["join"])
    h("visual-J-single-line-joins-next", ["‸a", "b", "c"], "vJ", ["join"])
    h("visual-gJ", ["‸a", "  b", "c"], "VjgJ", ["join"])
    h("visual-tilde-block", ["‸abc", "def"], "l<C-v>j~", ["case"])
    h("visual-u-U", ["‸Abc Def"], "veUwveu", ["case"])
    h("visual-shift-count", ["‸a", "b"], "Vj3>", ["shift"])
    h("visual-shift-block-inserts-at-block", ["a‸bc", "abc"], "<C-v>j>", ["shift", "block"])
    h("visual-shift-left-block", ["a‸    bc", "a    bc"], "<C-v>j<lt>", ["shift", "block"], options=["shiftwidth=2"])
    h("visual-p-replaces-and-swaps-register", ["‸foo bar"], "yiwwviwp", ["put"])
    h("visual-P-keeps-register", ["‸foo bar"], "yiwwviwP", ["put"])
    h("visual-p-linewise-into-char", ["‸foo bar", "baz"], "yyjviwp", ["put"])
    h("visual-p-char-into-linewise", ["‸foo bar", "baz", "qux"], "yiwjVp", ["put"])
    h("visual-p-block-into-char", ["‸ab", "cd", "xyz"], "<C-v>jlyGvlp", ["put", "block"])
    h("visual-p-count", ["‸foo bar"], "yiwwviw3p", ["put"])
    h("visual-p-named-register", ["‸foo bar"], "\"ayiwwviw\"ap", ["put"])
    h("visual-p-then-dot", ["‸foo bar baz"], "yiwwviwpw.", ["put", "repeat"])
    h("visual-y-cursor-to-start", ["abc ‸def ghi"], "vey", ["yank"])
    h("visual-y-backward-cursor", ["abc def‸ ghi"], "vby", ["yank"])
    h("visual-Y-linewise", ["abc ‸def", "x"], "vlY", ["yank"])
    h("visual-block-Y", ["a‸bc", "def"], "<C-v>jlY", ["yank", "block"])
    h("visual-D-char-deletes-lines", ["abc ‸def", "x", "y"], "vjD", [])
    h("visual-block-D-to-eol", ["a‸bcd", "efgh", "i"], "<C-v>jD", ["block"])
    h("visual-X-lines", ["abc ‸def", "x", "y"], "vX", [])
    h("visual-C-char-changes-lines", ["abc ‸def", "x", "y"], "vjC!<Esc>", [])
    h("visual-block-C-to-eol", ["a‸bcd", "efgh"], "<C-v>jC!<Esc>", ["block"])
    h("visual-R-S-lines", ["abc ‸def", "x", "y"], "vjS!<Esc>", [])
    h("visual-block-I-short-line-skipped", ["abc‸d", "a", "abcd"], "<C-v>jjI!<Esc>", ["block"])
    h("visual-block-A-short-line-padded", ["abc‸d", "a", "abcd"], "<C-v>jjA!<Esc>", ["block"])
    h("visual-block-dollar-A-no-padding", ["abc‸d", "a", "abcdef"], "<C-v>jj$A!<Esc>", ["block"])
    h("visual-block-c-short-line-untouched", ["abc‸d", "a", "abcd"], "<C-v>jjc!<Esc>", ["block"])
    h("visual-block-I-with-cr-only-first-line", ["‸abc", "abc"], "<C-v>jIx<CR>y<Esc>", ["block"])
    h("visual-block-I-cursor-moved-no-repeat", ["‸abc", "abc"], "<C-v>jIx<Left>y<Esc>", ["block"])
    h("visual-block-tab-split", ["‸a\tb", "a\tb"], "l<C-v>jd", ["block", "tab"])
    h("visual-block-tab-partial", ["‸\tab", "\tab"], "<C-v>jlly", ["block", "tab"])
    h("visual-block-wide-char-half", ["‸a日本", "abcde"], "l<C-v>jd", ["block", "multibyte"])
    h("visual-block-yank-pads-short", ["‸abcd", "a", "abcd"], "l<C-v>jjly", ["block"])
    h("visual-block-dollar-yank-no-pad", ["‸abcd", "a", "abcdef"], "l<C-v>jj$y", ["block"])
    h("visual-block-put-pads-lines", ["‸ab", "cd", "x", ""], "<C-v>jlyjj$p", ["block", "put"])
    h("visual-block-put-beyond-buffer-end", ["‸ab", "cd"], "<C-v>jlyGp", ["block", "put"])
    h("visual-block-r-skips-short", ["abc‸d", "a", "abcd"], "<C-v>jjrX", ["block"])
    h("visual-block-curswant-j", ["abcdef", "ab", "abc‸def"], "<C-v>kkd", ["block"])
    h("visual-iw-extends", ["‸foo bar baz"], "viwiwiw", ["textobject"])
    h("visual-ip-extends", ["‸a", "", "b", "", "c"], "vipipip", ["textobject"])
    h("visual-i-paren-grows", ["((a ‸b) c)"], "vi(i(", ["textobject"])
    h("visual-a-quote", ["x \"a‸b\" y"], "va\"", ["textobject"])
    h("visual-star-searches-word-not-selection", ["‸foo bar foo"], "ve*", ["search"])
    h("visual-slash-extends", ["‸foo bar baz"], "v/baz<CR>d", ["search"])
    h("visual-n-extends", ["‸foo bar baz bar"], "/bar<CR>ggvnnd", ["search"])
    h("visual-ends-in-V", ["‸a", "b"], "Vj", [])
    h("visual-ends-in-block", ["‸ab", "cd"], "<C-v>jl", ["block"])
    h("visual-ends-in-op-pending-after-register", ["‸ab"], "v\"a", [])
    h("visual-gJ-keeps-spaces", ["‸a ", " b"], "VjgJ", ["join"])
    h("visual-ctrl-a", ["‸1 1", "1 1"], "Vj<C-a>", ["increment"])
    h("visual-g-ctrl-a", ["‸1", "1", "1"], "Vjjg<C-a>", ["increment"])
    h("visual-block-ctrl-x", ["‸9 5", "9 5"], "$<C-v>j<C-x>", ["increment", "block"])
    h("visual-dot-repeats-same-size", ["‸abcdef ghijkl"], "vlldw.", ["repeat"])
    h("visual-linewise-dot", ["‸a", "b", "c", "d", "e"], "Vjd.", ["repeat"])
    h("visual-block-dot", ["‸abcd", "abcd", "abcd", "abcd"], "<C-v>jldjj.", ["repeat", "block"])
    h("visual-gq", ["‸aaa bbb ccc", "ddd eee"], "Vjgq", ["format"], options=["textwidth=10"])
    h("visual-eq", ["{", "‸x", "y", "}"], "Vj=", ["format"], options=["cindent", "shiftwidth=2"])
