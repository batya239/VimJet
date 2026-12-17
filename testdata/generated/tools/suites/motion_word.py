"""w W b B e E ge gE at every position of several buffers, with counts."""
from lib import allpos, somepos, place, slug

AREA = "motion"
TAGS = ["motion", "word"]
NOTES = "(matrix thinned to 62% by id hash) w W b B e E ge gE x counts x every cursor position; words, punctuation, blank lines, tabs, multi-byte; iskeyword variants"

BUFS = {
    "words": ["one two  three", "four.five, six", "", "  indented line", "last"],
    "punct": ["foo(bar, baz) = x.y;", "a-b_c d__e ...end", "!!! ??"],
    "ws": ["   ", "", "\ta\tb ", "trailing  ", "", ""],
    "mb": ["héllo wörld ünï", "日本語 テスト x。y", "a→b ←c"],
    "one": ["x"],
    "blank": ["a", "", "", "b c"],
}
MOTIONS = ["w", "W", "b", "B", "e", "E", "ge", "gE"]


def build(s):
    for bname, lines in BUFS.items():
        for l, c in (somepos(lines, 2) if bname in ("punct", "mb") else allpos(lines)):
            for mo in MOTIONS:
                s.m("%s-%s-%d.%d" % (slug(mo), bname, l + 1, c + 1), place(lines, l, c), mo)
        for l, c in somepos(lines, 5):
            for mo in MOTIONS:
                for n in ("2", "3") if mo in "wbe" or mo == "ge" else ("2",):
                    s.m("%s%s-%s-%d.%d" % (n, slug(mo), bname, l + 1, c + 1), place(lines, l, c), n + mo, ["count"])
        for l, c in somepos(lines, 11):
            for mo in ("w", "b", "e", "ge"):
                s.m("9%s-%s-%d.%d" % (slug(mo), bname, l + 1, c + 1), place(lines, l, c), "9" + mo, ["count"])
    # 'iskeyword' changes what a word is
    kw = ["foo-bar baz.qux a_b x:y 12-34", "é-ü #tag @name"]
    for opt in ("iskeyword=@,48-57,_,-", "iskeyword=@,48-57,_,.", "iskeyword=a-z", "iskeyword+=:,#,@-@"):
        for l, c in somepos(kw, 4):
            for mo in ("w", "b", "e", "ge"):
                s.m("isk-%s-%s-%d.%d" % (slug(opt.replace("iskeyword", "")), mo, l + 1, c + 1),
                    place(kw, l, c), mo, ["iskeyword", "option"], options=[opt])
    s.thin(0.62)
