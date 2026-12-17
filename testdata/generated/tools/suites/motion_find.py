"""f F t T ; , with counts and operators."""
from lib import allpos, somepos, place, slug

AREA = "motion"
TAGS = ["motion", "find"]
NOTES = "(matrix thinned to 50% by id hash) f F t T ; , x counts; adjacent targets (t then ; skips), multi-byte targets, operators with f/t, failed finds"

BUFS = {
    "abc": ["a.b.c..d.e", "xaxxaxa a"],
    "mb": ["é→é a→é→→b é"],
}


def build(s):
    for bname, lines in BUFS.items():
        chars = [".", "a", "x"] if bname == "abc" else ["é", "→", "a"]
        for l, c in somepos(lines, 2):
            for ch in chars:
                for cmd in ("f", "F", "t", "T"):
                    base = cmd + ch
                    for keys in (base, "2" + base, "3" + base):
                        s.m("%s-%s-%d.%d" % (slug(keys), bname, l + 1, c + 1), place(lines, l, c), keys)
        for l, c in ((0, 0), (0, len(lines[0]) // 2), (0, len(lines[0]) - 1)):
            for ch in chars[:1]:
                for cmd in ("f", "F", "t", "T"):
                    base = cmd + ch
                    for keys in (base + ";", base + ",", base + ";;", base + ";,",
                                 base + "2;", base + "2,", base + ",,", base + ",;", "d" + base, "c" + base + "X<Esc>",
                                 "y" + base, "d2" + base, "2d" + base, base + "d;", base + "d,", base + "c;X<Esc>",
                                 "d" + base + ".", base + "y,", "v" + base + ";d"):
                        s.m("%s-%s-%d.%d" % (slug(keys), bname, l + 1, c + 1), place(lines, l, c), keys)
    # ; after t does not get stuck on an adjacent match (cpo without ;)
    s.c("t-semi-adjacent", ["‸a,b,c,d"], "t,;;", ["charsearch"])
    s.c("T-semi-adjacent", ["a,b,c,‸d"], "T,;;", ["charsearch"])
    s.c("t-comma-adjacent", ["a,b‸,c,d"], "t,,", ["charsearch"])
    s.c("t-count-semi", ["‸a,b,c,d,e"], "t,2;", ["charsearch"])
    s.c("f-other-line-keeps-state", ["‸a,b", "c,d,e"], "f,j0;;", ["charsearch"])
    s.c("f-after-failed-keeps-old", ["‸a,b,c"], "f,", ["charsearch"])
    s.c("f-tab", ["‸a\tb\tc"], "f<Tab>;", ["tab"])
    s.c("f-space", ["‸a b c d"], "2f<Space>", [])
    s.c("f-lt", ["‸a <b> c"], "f<lt>f>", [])
    s.c("f-bar", ["‸a | b | c"], "f|;", [])
    s.c("f-backslash", ["‸a\\b\\c"], "f\\;", [])
    s.c("f-quote", ["‸say \"hi\" now"], "f\"dt\"", [])
    s.c("f-digit-count", ["‸a1b1c1d"], "2f1", [])
    s.c("df-then-dot-next", ["‸a,b,c,d"], "df,..", ["repeat"])
    s.c("ct-dot", ["‸a,b,c,d"], "ct,X<Esc>f,l.", ["repeat"])
    s.c("semi-in-visual", ["‸a,b,c,d"], "vf,;;", ["visual"])
    s.c("comma-count-visual", ["a,b,c,‸d"], "vF,2;", ["visual"])
    s.fail("f-notfound-count", ["‸a,b,c"], "3f,", [])
    s.fail("semi-without-find", ["‸a,b,c"], ";", [])
    s.fail("comma-without-find", ["a,b,‸c"], ",", [])
    s.fail("f-not-on-next-line", ["‸abc", "xyz"], "fx", [])
    s.fail("df-notfound-keeps-text", ["‸abc"], "dfz", ["operator"])
    s.thin(0.5)
