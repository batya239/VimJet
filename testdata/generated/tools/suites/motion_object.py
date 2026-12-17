"""Sentence, paragraph, section, bracket and % motions."""
from lib import allpos, somepos, place, slug

AREA = "motion"
TAGS = ["motion"]
NOTES = "(matrix thinned to 50% by id hash) ( ) { } [[ ]] [] ][ % [( [{ ]) ]} [# -free, N%, go-free; sentences with various terminators; paragraphs with blank/whitespace-only lines; matchpairs"

SENT = ["First one. Second  one!  Third?", "Still third.) Fourth", "", "", "New para. End.", "  indented sent. x"]
PARA = ["a1", "a2", "", "", "b1", "   ", "c1", "c2", "", "d1"]
CODE = ["int f(int a) {", "  if (a[0] > (b + c)) {", "    return {1, (2)};", "  }", "}", "", "void g() {", "}"]
PAIRS = ["(a [b {c} d] e) <x> (", "if (x) /* c (y) */ { }", "\"(\" ( ')' )"]


def build(s):
    for l, c in somepos(SENT, 3):
        for mo in ("(", ")", "2(", "2)", "3)", "d)", "d(", "c)X<Esc>", "y)", "v)", "v(", "d2)"):
            s.m("sent-%s-%d.%d" % (slug(mo), l + 1, c + 1), place(SENT, l, c), mo, ["sentence"])
    for l, c in allpos(PARA):
        for mo in ("{", "}", "2{", "2}", "3}", "d}", "d{", "y}", "c}X<Esc>", "v}", "v{", "d2}", "V}", ">}", "gU}", "9}", "9{"):
            s.m("para-%s-%d.%d" % (slug(mo), l + 1, c + 1), place(PARA, l, c), mo, ["paragraph"])
    for l, c in somepos(CODE, 7):
        for mo in ("[[", "]]", "[]", "][", "2]]", "2[[", "d]]", "d[[", "d][", "d[]", "[(", "[{", "])", "]}", "2[(", "2[{",
                   "2])", "2]}", "d[(", "d])", "d[{", "d]}", "%", "d%", "y%", "v%", "c%X<Esc>"):
            s.m("code-%s-%d.%d" % (slug(mo), l + 1, c + 1), place(CODE, l, c), mo, ["bracket"])
    for l, c in allpos(PAIRS):
        for mo in ("%", "d%", "v%"):
            s.m("pct-%s-%d.%d" % (slug(mo), l + 1, c + 1), place(PAIRS, l, c), mo, ["percent"])
    mp = ["<a (b) [c] {d}> «e» x=y;"]
    for opt in ("matchpairs=(:),{:},[:]", "matchpairs+=<:>", "matchpairs=<:>", "matchpairs+=«:»", "matchpairs+==:;"):
        for l, c in allpos(mp):
            s.m("mps-%s-%d" % (slug(opt[10:]), c + 1), place(mp, l, c), "%", ["percent", "matchpairs", "option"], options=[opt])
    # N% goes to a percentage of the file
    ten = [str(i) for i in range(1, 11)]
    for n in (1, 10, 15, 33, 50, 51, 75, 99, 100):
        s.m("npct-%d" % n, place(ten, 4, 0), "%d%%" % n, ["percent-line"])
    s.fail("npct-over-100", place(ten, 4, 0), "101%", ["percent-line"])
    # sections / comments
    s.c("unmatched-paren-back", ["a (b ‸c"], "[(", ["bracket"])
    s.fail("unmatched-paren-none", ["a b ‸c"], "[(", ["bracket"])
    s.c("bracket-star", ["/* a", " * ‸b", " */ c"], "[*", ["comment"])
    s.c("bracket-slash-fwd", ["/* a", " * ‸b", " */ c"], "]/", ["comment"])
    s.c("pct-comment", ["‸/* a (b */ c"], "%", ["percent", "comment"])
    s.c("pct-comment-end", ["/* a (b *‸/ c"], "%", ["percent", "comment"])
    s.c("pct-searches-forward-on-line", ["‸foo (bar) baz"], "%", ["percent"])
    s.c("pct-in-quotes-ignored", ["‸(a \")\" b)"], "%", ["percent"])
    s.c("pct-backslash-escaped", ["‸(a \\) b)"], "%", ["percent"])
    s.c("pct-multiline", ["‸{", "  (", "  )", "}"], "%", ["percent"])
    s.c("d-pct-multiline-linewise-ish", ["x ‸{", "  a", "} y"], "d%", ["percent", "operator"])
    s.c("pct-preproc", ["‸#if A", "x", "#else", "y", "#endif"], "%", ["percent"])
    s.c("pct-preproc-2", ["‸#if A", "x", "#else", "y", "#endif"], "%%", ["percent"])
    s.c("pct-preproc-3", ["‸#if A", "x", "#else", "y", "#endif"], "%%%", ["percent"])
    s.thin(0.5)
