"""CTRL-A / CTRL-X."""
from lib import place, slug, allpos

AREA = "change"
TAGS = ["increment"]
NOTES = "<C-a> <C-x> with counts on decimal, negative, hex, octal, binary, alpha, unsigned, blank; cursor before/in/after the number; nrformats matrix; Visual and g<C-a> sequences; case of hex digits; leading zeros; overflow"

LINES = ["x 7 y", "a-5 b", "-12", "0x0f", "0XFF", "007", "0b101", "0B11", "x9z", "abc", "foo-1", "1.5", "99", "-1", "0", "v1.9.9", "#ff00aa",
         "0x", "08", "0xfg", "1 2", " -3 ", "x-0x10", "18446744073709551615", "-9223372036854775808", "0777", "0o17", "a1b2", "z", "Z y",
         "0b1 2", "9 -1", "１２", "é5", "\t42"]
OPTS = [None, ["nrformats="], ["nrformats=octal"], ["nrformats=hex"], ["nrformats=bin"], ["nrformats=alpha"], ["nrformats=octal,hex,bin,alpha"],
        ["nrformats=bin,hex,unsigned"], ["nrformats=blank"], ["nrformats=alpha,hex"]]
KEYS = ["<C-a>", "<C-x>", "5<C-a>", "5<C-x>", "10<C-a>", "16<C-x>", "<C-a>.", "3<C-a>.", "<C-a><C-a>", "<C-x>u", "100<C-a>", "$<C-a>", "$<C-x>",
        "l<C-a>", "ll<C-x>"]


def build(s):
    for line in LINES:
        for opts in OPTS:
            for keys in KEYS:
                s.m("%s-%s-%s" % (slug(line, 14), slug(opts[0][10:]) or "none" if opts else "default", slug(keys)), ["‸" + line], keys,
                    ["nrformats", "option"] if opts else [], options=opts)
    s.thin(0.11)
    N = ["a 1 b 2", "c 3 d 4", "e 5", "no number", "g 7"]
    for keys in ("V<C-a>", "Vj<C-a>", "Vjj<C-x>", "VG<C-a>", "Vjg<C-a>", "VGg<C-a>", "VG2g<C-a>", "VGg<C-x>", "VG3<C-a>", "v$<C-a>", "vj<C-a>",
                 "<C-v>j<C-a>", "$<C-v>jj<C-a>", "$<C-v>jjg<C-a>", "wv<C-a>", "wvl<C-a>", "VG<C-a>.", "VGg<C-a>u", "Vj<C-a>gv<C-x>", "VGg<C-a>gvg<C-a>",
                 "ve<C-a>", "viw<C-a>", "V<C-a>j.", "vip<C-a>", "VG<C-a>gv"):
        s.m("visual-%s" % slug(keys), place(N, 0, 0), keys, ["visual"])
    h = s.c
    h("cursor-ends-on-last-digit", ["‸x 99 y"], "<C-a>", [])
    h("number-grows", ["‸x 99 y"], "<C-a>", [])
    h("number-shrinks", ["‸x 100 y"], "<C-x>", [])
    h("cursor-in-middle-of-number", ["x 1‸23 y"], "<C-a>", [])
    h("cursor-after-number-fails", ["x 123 ‸y"], "<C-a>", ["expect-fail"])
    h("crosses-zero-down", ["‸1"], "3<C-x>", [])
    h("crosses-zero-up", ["‸-2"], "5<C-a>", [])
    h("minus-as-word-separator", ["foo-‸1"], "<C-a>", [])
    h("minus-after-space", ["foo -‸1"], "<C-a>", [])
    h("hex-keeps-lowercase", ["‸0xfa"], "3<C-a>", ["hex"])
    h("hex-keeps-uppercase", ["‸0xFA"], "3<C-a>", ["hex"])
    h("hex-mixed-case", ["‸0xaF"], "<C-a>", ["hex"])
    h("hex-prefix-case", ["‸0XaF"], "<C-a>", ["hex"])
    h("hex-keeps-width", ["‸0x00ff"], "<C-a>", ["hex"])
    h("hex-wraps", ["‸0xffffffffffffffff"], "<C-a>", ["hex"])
    h("hex-below-zero-wraps", ["‸0x0"], "<C-x>", ["hex"])
    h("hex-cursor-on-x", ["0‸x0f"], "<C-a>", ["hex"])
    h("hex-digit-without-prefix-is-decimal", ["‸ff 9"], "<C-a>", ["hex"])
    h("octal-keeps-leading-zero", ["‸007"], "<C-a>", ["octal"], options=["nrformats=octal"])
    h("octal-carry", ["‸0077"], "<C-a>", ["octal"], options=["nrformats=octal"])
    h("octal-invalid-digit-is-decimal", ["‸0079"], "<C-a>", ["octal"], options=["nrformats=octal"])
    h("invalid-octal-is-decimal-and-drops-zeros", ["‸0079"], "<C-a>", [])
    h("leading-zeros-dropped-when-not-octal", ["‸0099"], "<C-a>", [])
    h("leading-zero-is-octal-by-default", ["‸0100"], "<C-x>", [])
    h("leading-zeros-negative", ["‸-0005"], "10<C-a>", [])
    h("bin-keeps-width", ["‸0b0011"], "<C-a>", ["bin"])
    h("bin-grows", ["‸0b11"], "<C-a>", ["bin"])
    h("alpha-z-does-not-wrap", ["‸z"], "<C-a>", ["alpha", "expect-fail"], options=["nrformats=alpha"])
    h("alpha-count", ["‸a"], "5<C-a>", ["alpha"], options=["nrformats=alpha"])
    h("alpha-uppercase", ["‸A"], "25<C-a>", ["alpha"], options=["nrformats=alpha"])
    h("alpha-under-cursor-wins-over-later-number", ["‸a 5"], "<C-a>", ["alpha"], options=["nrformats=alpha"])
    h("alpha-in-word", ["wo‸rd"], "<C-a>", ["alpha"], options=["nrformats=alpha"])
    h("unsigned-ignores-minus", ["‸-5"], "<C-a>", ["unsigned"], options=["nrformats=unsigned"])
    h("unsigned-stops-at-zero", ["‸2"], "5<C-x>", ["unsigned"], options=["nrformats=unsigned"])
    h("blank-minus-needs-blank", ["a-‸5 b -5"], "<C-a>", ["blank"], options=["nrformats=blank"])
    h("decimal-int64-max-plus-one", ["‸9223372036854775807"], "<C-a>", ["overflow"])
    h("decimal-int64-min-minus-one", ["‸-9223372036854775808"], "<C-x>", ["overflow"])
    h("no-number-fails", ["‸abc def"], "<C-a>", ["expect-fail"])
    h("finds-number-later-on-line", ["‸abc def 5"], "<C-a>", [])
    h("does-not-search-next-line", ["‸abc", "5"], "<C-a>", ["expect-fail"])
    h("visual-only-first-number-per-line", ["‸1 1 1", "1 1 1"], "Vj<C-a>", ["visual"])
    h("visual-block-column-restricts", ["‸1 1 1", "1 1 1"], "ll<C-v>j$<C-a>", ["visual"])
    h("visual-partial-number", ["‸12345"], "lvl<C-a>", ["visual"])
    h("visual-minus-outside-selection", ["‸-5"], "lv<C-a>", ["visual"])
    h("g-ctrl-a-progressive", ["‸0", "0", "0", "0"], "VGg<C-a>", ["visual"])
    h("g-ctrl-a-count-step", ["‸0", "0", "0", "0"], "VG3g<C-a>", ["visual"])
    h("g-ctrl-x-progressive", ["‸9", "9", "9"], "VGg<C-x>", ["visual"])
    h("g-ctrl-a-skips-lines-without-number", ["‸0", "x", "0"], "VGg<C-a>", ["visual"])
    h("dot-repeat-visual-increment", ["‸1", "1", "1", "1"], "Vj<C-a>jj.", ["visual", "repeat"])
    h("registers-untouched", ["‸x 7"], "<C-a>", ["register"])
    h("marks-after-increment", ["‸x 7 y"], "<C-a>", ["marks"])
