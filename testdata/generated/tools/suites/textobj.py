"""Text objects with d c y v, counts, nesting and edge positions."""
from lib import place, slug, allpos, somepos

AREA = "textobject"
TAGS = ["textobject"]
NOTES = "(matrix thinned to 30% by id hash) iw aw iW aW is as ip ap, quotes, brackets (all aliases), it at; every cursor position on small buffers; counts; nesting; Visual-mode extension; empty and multi-line objects; escaped quotes"

WORDS = ["foo  bar.baz qux ", " x", "", "end"]
SENT = ["One two.  Three four! Five", "six.", "", "Seven."]
PARA = ["a", "b", "", "", "c", " ", "d", "", "e"]
QUOT = ['a "b c" d "e" \'f g\' `h` "i \\" j" k "']
BRK = ["f(a, (b), [c {d} e]) <x <y>> (", "()", "{", "  a (", "  b", "  )", "}"]
TAG = ["<a><b>x</b> y <c/> <b>z</b></a> t", "<p>", "  text", "</p>", "<A>w</a> <br> <d></d>"]


def build(s):
    for l, c in allpos(WORDS):
        b = place(WORDS, l, c)
        for obj in ("iw", "aw", "iW", "aW"):
            for keys in ("d" + obj, "v" + obj, "c" + obj + "X<Esc>", "y" + obj, "d2" + obj, "d3" + obj, "v2" + obj,
                         "v" + obj + obj, "v" + obj + obj + obj, "vh" + obj, "vl" + obj, "vo" + obj):
                s.m("word-%s-%d.%d" % (slug(keys), l + 1, c + 1), b, keys, ["word"])
    for l, c in somepos(SENT, 2):
        b = place(SENT, l, c)
        for obj in ("is", "as"):
            for keys in ("d" + obj, "v" + obj, "c" + obj + "X<Esc>", "d2" + obj, "v" + obj + obj, "y" + obj, "d3" + obj):
                s.m("sent-%s-%d.%d" % (slug(keys), l + 1, c + 1), b, keys, ["sentence"])
    for l, c in allpos(PARA):
        b = place(PARA, l, c)
        for obj in ("ip", "ap"):
            for keys in ("d" + obj, "v" + obj, "c" + obj + "X<Esc>", "d2" + obj, "d3" + obj, "v" + obj + obj, "y" + obj,
                         "V" + obj, "vj" + obj, "vk" + obj, ">" + obj, "gU" + obj, "d9" + obj):
                s.m("para-%s-%d" % (slug(keys), l + 1), b, keys, ["paragraph"])
    for l, c in allpos(QUOT):
        b = place(QUOT, l, c)
        for q in ('"', "'", "`"):
            for keys in ("di" + q, "da" + q, "vi" + q, "va" + q, "ci" + q + "X<Esc>", "yi" + q, "d2i" + q, "vi" + q + "i" + q,
                         "va" + q + "a" + q, "v2i" + q):
                if q != '"' and keys not in ("di" + q, "da" + q, "vi" + q):
                    continue
                s.m("quote-%s-%d" % (slug(keys), c + 1), b, keys, ["quote"])
    for l, c in somepos(BRK, 2):
        b = place(BRK, l, c)
        for o in ("(", ")", "b", "[", "]", "{", "}", "B", "<lt>", ">"):
            full = o in ("(", "[", "{", "<lt>")
            for keys in ("di" + o, "da" + o, "vi" + o, "va" + o, "ci" + o + "X<Esc>", "d2i" + o, "d2a" + o, "vi" + o + "i" + o,
                         "va" + o + "a" + o, "yi" + o, "v3a" + o, "vi" + o + "a" + o):
                if not full and keys not in ("di" + o, "va" + o):
                    continue
                s.m("brk-%s-%d.%d" % (slug(keys), l + 1, c + 1), b, keys, ["bracket"])
    for l, c in somepos(TAG, 2):
        b = place(TAG, l, c)
        for keys in ("dit", "dat", "vit", "vat", "citX<Esc>", "d2it", "d2at", "vitit", "vatat", "yit", "vitat", "v2at", "vititit"):
            s.m("tag-%s-%d.%d" % (slug(keys), l + 1, c + 1), b, keys, ["tag"])
    # specials
    s.c("iw-on-single-space", ["a‸ b"], "diw", ["word"])
    s.c("aw-trailing-uses-leading-space", ["foo ‸bar"], "daw", ["word"])
    s.c("aw-at-eol-then-dot", ["a b c ‸d"], "daw.", ["word", "repeat"])
    s.c("aw-on-only-word", ["‸word"], "daw", ["word"])
    s.c("aw-leading-ws-line", ["   ‸foo"], "daw", ["word"])
    s.c("aw-whitespace-start-joins-next-word", ["foo‸   bar baz"], "daw", ["word"])
    s.c("iw-count-crosses-line", ["foo ‸bar", "baz qux"], "d3iw", ["word"])
    s.c("aw-count-crosses-line", ["foo ‸bar", "baz qux"], "d2aw", ["word"])
    s.c("iw-multibyte", ["日本語 ‸テスト abc"], "diw", ["word", "multibyte"])
    s.c("iw-mixed-script", ["abc‸日本語def"], "diw", ["word", "multibyte"])
    s.c("aw-visual-backward", ["one two th‸ree four"], "vhhawaw", ["word", "visual"])
    s.c("iw-visual-backward", ["one two th‸ree four"], "vbiwiw", ["word", "visual"])
    s.c("ip-count-blank", ["a", "‸", "", "b", "", "c"], "d2ip", ["paragraph"])
    s.c("ap-at-end-uses-preceding-blank", ["a", "", "‸b"], "dap", ["paragraph"])
    s.c("ap-no-blank-anywhere", ["‸a", "b"], "dap", ["paragraph"])
    s.c("ap-last-para-trailing-none-fail", ["a", "", "b", "", "‸c"], "d2ap", ["paragraph", "expect-fail"])
    s.c("quote-cursor-before-first", ["‸x = \"a\" + \"b\""], "ci\"X<Esc>", ["quote"])
    s.c("quote-between-pairs", ["\"a\" ‸x \"b\""], "di\"", ["quote"])
    s.c("quote-escaped", ["\"a \\\" ‸b\" c"], "di\"", ["quote"])
    s.c("quote-quoteescape-option", ["\"a |\" ‸b\" c"], "di\"", ["quote", "option"], options=["quoteescape=|"])
    s.c("quote-a-includes-trailing-ws", ["x \"a‸b\"   y"], "da\"", ["quote"])
    s.c("quote-a-includes-leading-ws-at-eol", ["x   \"a‸b\""], "da\"", ["quote"])
    s.c("quote-empty", ["x \"‸\" y"], "ci\"X<Esc>", ["quote"])
    s.c("quote-empty-di", ["x ‸\"\" y"], "di\"", ["quote"])
    s.c("quote-count2-includes-quotes", ["x \"a‸b\" y"], "d2i\"", ["quote"])
    s.c("quote-odd-count-on-line", ["a \" b ‸c"], "di\"", ["quote", "expect-fail"])
    s.c("quote-visual-extend", ["\"a\" \"b‸c\" \"d\""], "vi\"a\"", ["quote", "visual"])
    s.c("brk-empty-parens-ci", ["f(‸)"], "ci(X<Esc>", ["bracket"])
    s.c("brk-empty-parens-di", ["f‸() x"], "di(", ["bracket"])
    s.c("brk-on-open", ["a ‸(b c) d"], "di(", ["bracket"])
    s.c("brk-on-close", ["a (b c‸) d"], "da(", ["bracket"])
    s.c("brk-multiline-inner-linewise", ["f {", "  ‸a", "  b", "}"], "di{", ["bracket"])
    s.c("brk-multiline-inner-change", ["f {", "  ‸a", "  b", "}"], "ci{X<Esc>", ["bracket"])
    s.c("brk-multiline-inner-text-after-open", ["f { x", "  ‸a", "}"], "di{", ["bracket"])
    s.c("brk-multiline-inner-text-before-close", ["f {", "  ‸a", "  b }"], "di{", ["bracket"])
    s.c("brk-multiline-a", ["f {", "  ‸a", "}", "g"], "da{", ["bracket"])
    s.c("brk-multiline-yank-inner", ["f {", "  ‸a", "  b", "}"], "yi{P", ["bracket"])
    s.c("brk-visual-inner-multiline", ["f {", "  ‸a", "  b", "}"], "vi{", ["bracket", "visual"])
    s.c("brk-count-nesting", ["((a (‸b) c))"], "d3i(", ["bracket"])
    s.c("brk-count-too-big", ["((a (‸b) c))"], "d4i(", ["bracket", "expect-fail"])
    s.c("brk-quoted-paren-not-ignored", ["(a \")\" ‸b)"], "di(", ["bracket", "expect-fail"])
    s.c("brk-escaped-paren", ["(a \\) ‸b)"], "di(", ["bracket"])
    s.c("brk-not-inside-searches-forward", ["a ‸b (c)"], "di(", ["bracket"])
    s.c("brk-not-inside-searches-next-line", ["a ‸b", "(c)"], "di(", ["bracket"])
    s.c("brk-not-inside-none-after", ["(c) a ‸b"], "di(", ["bracket", "expect-fail"])
    s.c("brk-angle-in-code", ["if (a ‸< b && c > d)"], "di<lt>", ["bracket"])
    s.c("tag-attrs", ["<div class=\"x\">‸hello</div>"], "dit", ["tag"])
    s.c("tag-case-insensitive", ["<DIV>‸hello</div>"], "dit", ["tag"])
    s.c("tag-empty-inner", ["<a>‸</a>"], "citX<Esc>", ["tag"])
    s.c("tag-on-open-tag", ["x <‸a>hello</a> y"], "dat", ["tag"])
    s.c("tag-on-close-tag", ["x <a>hello</‸a> y"], "dit", ["tag"])
    s.c("tag-mismatched-skipped", ["<a><b>‸x</c></a>"], "dit", ["tag"])
    s.c("tag-self-closing-skipped", ["<a>‸x<br/>y</a>"], "dit", ["tag"])
    s.c("tag-none", ["plain ‸text"], "dit", ["tag", "expect-fail"])
    s.c("tag-multiline-inner", ["<a>", "  ‸x", "</a>"], "dit", ["tag"])
    s.c("tag-count", ["<a><b><c>‸x</c></b></a>"], "d2it", ["tag"])
    s.c("tag-repeat-inner-then-outer", ["<a><b>‸x</b></a>"], "vitit", ["tag", "visual"])
    s.thin(0.3)
