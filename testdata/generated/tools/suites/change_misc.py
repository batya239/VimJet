"""J gJ, case commands, &, gi, misc small changes."""
from lib import place, slug

AREA = "change"
TAGS = ["change"]
NOTES = "J gJ :j with counts and all whitespace/comment rules (joinspaces, formatoptions j/M/B, nojoinspaces, trailing space, leading ')'), ~ with/without tildeop and whichwrap, g~ gu gU g?? on multi-byte, r, :le :ri :ce, :retab, x/X/D/C/s/S/Y aliases"

JB = [
    ["‸one", "two", "three", "four"],
    ["‸one ", "  two"],
    ["‸one.", "two!", "three?", "four"],
    ["‸one", ")two", "  )three"],
    ["‸one", "", "three"],
    ["‸", "two", ""],
    ["‸one\t", "\ttwo"],
    ["‸  ", "  two", "   "],
    ["‸// a", "// b", "  // c"],
    ["‸/* a", " * b", " */"],
    ["‸日本", "語x", "é"],
    ["‸a", "日"],
    ["‸last"],
    ["‸one:", "two;", "three,", "x"],
]
JK = ["J", "2J", "3J", "4J", "9J", "gJ", "3gJ", "JJ", "J.", "Ju", "VjJ", "VjjgJ", "vjjJ", ":j<CR>", ":j!<CR>", ":j 3<CR>", ":1,3j<CR>", ":%j<CR>",
      ":%j!<CR>", "Jx", "gJx", "jJ", "$J"]
JO = [None, ["joinspaces"], ["nojoinspaces"], ["formatoptions+=j"], ["formatoptions+=j", "comments=://,s1:/*,mb:*,ex:*/"], ["formatoptions+=M"],
      ["formatoptions+=B"], ["joinspaces", "cpoptions+=J"], ["formatoptions-=j", "comments="]]


def build(s):
    for i, b in enumerate(JB):
        for opts in JO:
            if opts and "cpoptions+=J" in opts:
                continue
            for keys in JK:
                s.m("join-%d-%s-%s" % (i, slug(",".join(opts).replace("formatoptions", "fo")) if opts else "default", slug(keys)), b, keys,
                    ["join"] + (["option"] if opts else []), options=opts)
    s.thin(0.2)
    C = ["hello World 123 foo_bar", "ÀÉÎõü ßtraße ǆ ωΣ", "MiXeD cAsE", ""]
    for l, c in ((0, 0), (0, 6), (1, 2), (2, 3), (3, 0)):
        b = place(C, l, c)
        for opts in (None, ["tildeop"]):
            for keys in ("~", "3~", "99~", "~~", "g~~", "g~w", "g~iw", "g~$", "guu", "gUU", "guw", "gUw", "gUiw", "guiw", "g??", "g?w", "g?g?",
                         "g~j", "gUj", "guk", "g~l", "gUl", "~l", "~w", "~$", "~j", "2~~", "v~", "ve~", "veu", "veU", "Vu", "VU", "V~", "<C-v>jl~",
                         "<C-v>jlU", "veg?", "g~~.", "~.", "3~.", "gUiww.", "g?g?g?g?", "vjg?", "g~ap", "gUip", "gu2w", "2guw", "gU3l", "g~fo", "~u",
                         "g~~u", "gUgU", "gugu", "g~g~", "2gUU", "3guu"):
                s.m("case-%s-%s-%d.%d" % ("top" if opts else "def", slug(keys), l + 1, c + 1), b, keys, ["case"] + (["tildeop", "option"] if opts else []), options=opts)
    import zlib
    s.cases = [c for c in s.cases if not c["id"].startswith("case-") or zlib.crc32(c["id"].encode()) % 100 < 40]
    h = s.c
    A = ["‸  left text", "\tmiddle  ", "right", "", "a very long line of text that is long"]
    for keys in (":le<CR>", ":le 4<CR>", ":%le<CR>", ":%le 2<CR>", ":ri<CR>", ":ri 20<CR>", ":%ri 30<CR>", ":%ri<CR>", ":ce<CR>", ":ce 20<CR>", ":%ce 30<CR>",
                 ":%ce<CR>", ":2ce 11<CR>", ":2ri 5<CR>", ":4ce<CR>", ":4le 3<CR>", ":5ri 10<CR>", ":%left 0<CR>", ":%right 12<CR>", ":%center 12<CR>",
                 ":2,3le 1<CR>u", ":%ce 40<CR>gg"):
        for opts in (None, ["expandtab"], ["textwidth=24"], ["tabstop=4", "shiftwidth=4"]):
            s.m("align-%s-%s" % (slug(keys), slug(",".join(opts)) if opts else "def"), A, keys, ["align", "ex"], options=opts, size=[10, 60])
    R = ["‸\tone\ttwo", "        eight spaces", "    four\t tab", "a\tb    c\t\td", "  \t  x"]
    for keys in (":retab<CR>", ":retab!<CR>", ":retab 4<CR>", ":retab! 4<CR>", ":retab 2<CR>", ":2retab!<CR>", ":2,3retab! 4<CR>", ":%retab 8<CR>", ":retab! 3<CR>"):
        for opts in (None, ["expandtab"], ["tabstop=4"], ["expandtab", "tabstop=4"], ["tabstop=2", "noexpandtab"]):
            s.m("retab-%s-%s" % (slug(keys), slug(",".join(opts)) if opts else "def"), R, keys, ["retab", "ex"], options=opts)
    h("tilde-stops-at-eol", ["a‸bc", "def"], "9~", ["case"])
    h("tilde-wraps-with-whichwrap", ["a‸bc", "def"], "9~", ["case", "whichwrap", "option"], options=["whichwrap+=~"])
    h("tilde-moves-right", ["‸abc"], "~", ["case"])
    h("tilde-on-last-char-stays", ["ab‸c"], "~", ["case"])
    h("tilde-nonalpha-just-moves", ["‸1a"], "~", ["case"])
    h("tilde-empty-line", ["‸", "a"], "~", ["case", "expect-fail"])
    h("gU-eszett-becomes-capital-eszett", ["‸ß"], "gUl", ["case", "multibyte"])
    h("tilde-turkish-dotless", ["‸ıİ"], "g~$", ["case", "multibyte"])
    h("gu-greek-final-sigma", ["‸ΟΔΟΣ"], "guiw", ["case", "multibyte"])
    h("rot13-roundtrip", ["‸Hello"], "g??g??", ["rot13"])
    h("J-cursor-at-join-point", ["‸one", "two"], "J", ["join"])
    h("J-cursor-when-no-space-inserted", ["‸one", ")two"], "J", ["join"])
    h("J-last-line-fails", ["one", "‸two"], "J", ["join", "expect-fail"])
    h("J-count-beyond-end", ["one", "‸two", "three"], "5J", ["join"])
    h("J-count-2-same-as-1", ["‸a", "b", "c"], "2J", ["join"])
    h("gJ-keeps-leading-space", ["‸a", "   b"], "gJ", ["join"])
    h("J-removes-leading-space", ["‸a", "   b"], "J", ["join"])
    h("J-trailing-space-no-double", ["‸a ", "b"], "J", ["join"])
    h("J-trailing-tab", ["‸a\t", "b"], "J", ["join"])
    h("J-empty-next-line-no-space", ["‸a", "", "b"], "J", ["join"])
    h("J-onto-empty-line", ["‸", "b"], "J", ["join"])
    h("J-joinspaces-period", ["‸a.", "b"], "J", ["join", "option"], options=["joinspaces"])
    h("J-marks", ["‸a", "b", "c"], "3J", ["join", "marks"])
    h("ex-join-count", ["‸a", "b", "c", "d"], ":j 3<CR>", ["join", "ex"])
    h("ex-join-range-count", ["‸a", "b", "c", "d"], ":2j 2<CR>", ["join", "ex"])
    h("ex-join-last-line", ["a", "‸b"], ":j<CR>", ["join", "ex", "expect-fail"])
    h("x-alias-dl", ["a‸bc"], "xu\"_dl", [])
    h("X-alias-dh", ["a‸bc"], "X", [])
    h("D-alias", ["a‸bc"], "D", [])
    h("Y-alias-yy", ["a‸bc"], "Y", [])
    h("s-alias-cl", ["a‸bc"], "sX<Esc>", [])
    h("S-alias-cc", ["a‸bc"], "SX<Esc>", [])
    h("C-alias", ["a‸bc"], "CX<Esc>", [])
    h("amp-alias", ["‸a a", "a a"], ":s/a/b/<CR>j&", ["amp"])
