"""Search commands and patterns."""
from lib import place, slug

AREA = "search"
TAGS = ["search"]
NOTES = "/ ? with offsets (e s b +n -n ;), n N with counts and direction memory, * # g* g#, wrapscan, ignorecase/smartcase, magic/nomagic/\\v/\\V/\\m/\\M, regex atoms (classes, multis, anchors, \\zs \\ze, lookaround, branches, backrefs, \\c \\C, \\%V-free, \\%[], \\n), search as operator motion with offsets, gn gN dgn cgn, search history-free; state.searchforward recorded"

B = ["foo bar Foo baz", "  foobar FOO.bar", "", "bar foo: 12 345", "x (foo) [bar] {baz}", "foo"]
POS = [(0, 0), (0, 8), (1, 5), (3, 4), (5, 0)]
CMDS = ["/foo<CR>", "?foo<CR>", "/foo<CR>n", "/foo<CR>N", "?foo<CR>n", "?foo<CR>N", "/foo<CR>nn", "/foo<CR>2n", "/foo<CR>3N", "?foo<CR>2n", "2/foo<CR>",
        "3?foo<CR>", "/foo/e<CR>", "/foo/e+1<CR>", "/foo/e-1<CR>", "/foo/s+1<CR>", "/foo/b-1<CR>", "/foo/+1<CR>", "/foo/-1<CR>", "?foo?e<CR>",
        "?foo?+1<CR>", "/foo/e<CR>n", "/foo/+1<CR>n", "/foo/e<CR>N", "/foo/;/bar<CR>", "/foo/;?bar<CR>", "/foo/e;/bar/e<CR>", "/bar<CR>/<CR>",
        "/bar<CR>?<CR>", "/bar/e<CR>//<CR>", "/bar/e<CR>//e-1<CR>", "/bar<CR>??<CR>", "/bar<CR>/foo<CR>N", "*", "#", "g*", "g#", "*n", "*N", "#n", "#N",
        "2*", "3#", "*#", "**", "g*n", "*ggn", "/bar<CR>*N", "/\\<lt>foo\\><CR>", "/foo\\|bar<CR>", "/FOO<CR>", "/Foo<CR>n", "/zzz<CR>", "?zzz<CR>",
        "/<CR>", "n", "N", "/foo<CR>ggn", "/foo<CR>GN", "/foo<CR>Gn", "/^<CR>", "/$<CR>", "/^$<CR>", "/\\n<CR>", "/foo\\nfoo<CR>", "/bar\\n\\s*bar<CR>",
        "d/foo<CR>", "d?foo<CR>", "c/bar<CR>X<Esc>", "y/foo/e<CR>", "d/foo/+1<CR>", "d/foo/e<CR>", "d/bar/s-1<CR>", "dn", "/foo<CR>dn", "/foo<CR>dN", "/foo<CR>cnX<Esc>",
        "/foo<CR>dnn.", "d*", "d#", "v/foo<CR>", "v/foo/e<CR>d", "V/bar<CR>d", "/foo<CR>vnnd", "/foo<CR>gn", "/foo<CR>gN", "/foo<CR>dgn", "/foo<CR>cgnX<Esc>",
        "/foo<CR>cgnX<Esc>.", "/foo<CR>cgnX<Esc>..", "/foo<CR>dgn.", "/foo<CR>gnd", "/foo<CR>gUgn", "/foo<CR>ggdgn", "/foo<CR>vgn", "/foo<CR>gngn", "/foo<CR>2gn",
        "/foo<CR>GdgN", "/foo/e<CR>dgn", "gn", "/foo<CR>:s//X/<CR>", "/foo<CR>:%s//X/g<CR>", "/foo<CR>:s/bar/Y/<CR>n", "/foo<CR>:g//d<CR>", "/foo<CR><C-o>",
        "/foo<CR>``", "/foo<CR>nn<C-o><C-o>"]
OPTS = [None, ["nowrapscan"], ["ignorecase"], ["ignorecase", "smartcase"], ["nomagic"], ["wrapscan", "ignorecase"]]


def build(s):
    for l, c in POS:
        b = place(B, l, c)
        for opts in OPTS:
            for keys in CMDS:
                s.m("%s-%s-%d.%d" % (slug(",".join(opts)) if opts else "def", slug(keys), l + 1, c + 1), b, keys, ["option"] if opts else [], options=opts)
    s.thin(0.16)
    # regex atoms: search from the start and substitute everything to show the matches
    R = ["‸foo bar foobar Foo FOO", "a1 b22 c333 d4444", "x.y x*y x\\y [z] (w) {v} a+b a|b", "  indent\ttab  trailing  ", "foo_bar-baz quux.txt", "",
         "aaa ab abb abbb b", "one two one two", "über Ärger 日本語 ω", "foo(bar) foo[1] `q` 'r' \"s\" ~t ^u $v &w"]
    PATS = ["foo", "\\<lt>foo\\>", "\\<lt>foo", "foo\\>", "fo*", "fo\\+", "fo\\=", "fo\\?", "fo\\{2}", "b\\{1,2}", "b\\{2,}", "b\\{-1,}", "b\\{}", "b\\{-}", "ab\\{-2,3}",
            ".", "\\.", "x.y", "x\\*y", "x\\\\y", "\\[z]", "[z]", "[a-c]", "[^a-z ]", "[[:digit:]]\\+", "[[:alpha:]]\\+", "[[:upper:]]", "[]x]", "[\\]x]", "[a\\-z]",
            "\\d\\+", "\\D\\+", "\\w\\+", "\\W\\+", "\\s\\+", "\\S\\+", "\\a\\+", "\\l\\+", "\\u\\+", "\\x\\+", "\\o\\+", "\\h\\w*", "\\i\\+", "\\k\\+", "\\f\\+", "\\p\\+",
            "\\_s\\+", "\\_.\\{3}", "\\n", "o\\n", "$", "^", "^\\s*", "\\s*$", "^$", "\\%^", "\\%$", "\\zsbar", "foo\\zebar", "foo\\zsbar\\ze", "\\(foo\\|bar\\)", "foo\\|bar\\|baz",
            "\\(o\\)\\1", "\\(a\\|b\\)\\1", "\\%(foo\\)bar", "foo\\(bar\\)\\@=", "foo\\(bar\\)\\@!", "\\(foo\\)\\@<lt>=bar", "\\(foo\\)\\@<lt>!bar", "\\(foo\\)\\@>bar",
            "\\cfoo", "\\CFoo", "foo\\c", "\\vfo+", "\\v(foo|bar)", "\\v<lt>foo>", "\\vo{2}", "\\v\\d+", "\\v[a-c]+\\d", "\\vfoo(bar)@=", "\\v(a|b)\\1", "\\v\\(w\\)", "\\va\\+b",
            "\\Vx.y", "\\Vx*y", "\\V\\[z]", "\\Vfoo\\>", "\\V\\.\\*", "\\Mfo*", "\\Mfo\\*", "\\M[z]", "\\M\\[a-c]", "\\mfo*", "~", "\\~", "&", "\\&", "foo\\&.*bar", ".*bar\\&foo.*",
            "\\%1l\\w", "\\%2l\\d", "\\%>1l\\%<lt>3lb", "\\%3c.", "\\%>20c\\w\\+", "\\%5v.", "\\%[abc]x", "fo\\%[obar]", "\\t", "\\e", "\\%d97", "\\%x62", "\\%u65e5", "[\\d97-\\d99]",
            "\\<lt>\\w\\{3}\\>", "\\<lt>.", ".\\>", "\\<lt>", "\\>", "a*", "\\(\\)", "x\\{0}", "\\%#", "\\%#.", "日", "[日本]", "\\<lt>über\\>", "[[:lower:]]\\+", "\\%(a\\)\\{2}",
            "a\\{3}\\|b\\{3}", "\\(ab*\\)\\{2}", "o\\{-1,}", "\\v.{-}o", "\\v^\\s+", "\\v\\s+$", "\\v<lt>(\\w+)\\s+\\1>", "\\v%(one|two) ", "\\v[[:punct:]]+", "\\v\\$v", "\\^u", "\\$v",
            "^u", "v$", "a^b", "a$b", "*", "\\*", "\\+", "\\{", "[", "\\(", "\\)", "\\(foo", "foo\\)", "\\%(", "[a-", "\\1", "\\z", "\\{2}", "a\\{2", "\\v(", "\\v)", "\\v{", "a**", "a\\+\\+",
            "\\v+", "\\v*", "\\@=", "\\%", "\\%#=1foo", "\\%#=2fo\\+", "\\{-}", "a\\{-}\\{2}"]
    for i, pat in enumerate(PATS):
        s.m("re-%03d-%s" % (i, slug(pat, 30)), R, ":%%s/%s/<lt>&>/g<CR>" % pat, ["regex"])
        s.m("re-find-%03d-%s" % (i, slug(pat, 30)), R, "/%s<CR>n" % pat, ["regex"])
    for opts in (["ignorecase"], ["nomagic"], ["ignorecase", "smartcase"], ["regexpengine=1"], ["regexpengine=2"]):
        for i, pat in enumerate(PATS):
            if i % 4 == {"ignorecase": 0, "nomagic": 1, "regexpengine=1": 2, "regexpengine=2": 3}.get(opts[0], 0) and (len(opts) == 1 or i % 8 == 0):
                s.m("re-%s-%03d-%s" % (slug(",".join(opts)), i, slug(pat, 24)), R, ":%%s/%s/<lt>&>/g<CR>" % pat, ["regex", "option"], options=opts)
    h = s.c
    T = ["‸one two three", "two three one", "three one two"]
    h("n-remembers-direction-backward", T, "?two<CR>n", ["direction"])
    h("N-reverses-backward", T, "?two<CR>N", ["direction"])
    h("star-sets-forward-after-backward-search", T, "?two<CR>*n", ["direction"])
    h("hash-sets-backward", T, "#n", ["direction"])
    h("slash-cr-reuses-pattern-forward", T, "?two<CR>/<CR>", ["direction"])
    h("qm-cr-reuses-pattern-backward", T, "/two<CR>?<CR>", ["direction"])
    h("offset-remembered-by-n", T, "/two/e<CR>n", ["offset"])
    h("offset-remembered-by-slash-slash", T, "/two/e<CR>//<CR>", ["offset"])
    h("offset-cleared-by-new-search", T, "/two/e<CR>/three<CR>n", ["offset"])
    h("offset-line-sets-linewise-for-operator", T, "d/three/+1<CR>", ["offset", "operator"])
    h("offset-zero-line", T, "/three/0<CR>", ["offset"])
    h("offset-semicolon-chain", T, "/two/;/one/;/three<CR>", ["offset"])
    h("search-not-found-keeps-cursor", T, "w/zzz<CR>", ["expect-fail"])
    h("search-not-found-in-operator-keeps-text", T, "d/zzz<CR>", ["expect-fail"])
    h("search-nowrapscan-hits-bottom", T, "G$/one<CR>", ["wrapscan", "option", "expect-fail"], options=["nowrapscan"])
    h("search-nowrapscan-hits-top", T, "?two<CR>", ["wrapscan", "option", "expect-fail"], options=["nowrapscan"])
    h("search-wraps-to-same-match", ["‸only one here"], "wn/one<CR>", ["wrapscan", "expect-fail"])
    h("search-match-at-cursor-skipped", ["‸one one"], "/one<CR>", [])
    h("search-backward-match-at-cursor-skipped", ["one ‸one"], "?one<CR>", [])
    h("search-backward-from-inside-match", ["one o‸ne"], "?one<CR>", [])
    h("search-count-wraps", T, "5/one<CR>", ["count"])
    h("search-esc-cancels", T, "/two<Esc>n", ["cancel", "expect-fail"])
    h("search-ctrl-c-cancels-keeps-old-pattern", T, "/one<CR>/two<C-c>n", ["cancel"])
    h("search-empty-pattern-no-previous", T, "/<CR>", ["expect-fail"])
    h("search-ends-in-cmdline", T, "/tw", ["cmdline"])
    h("search-backward-ends-in-cmdline", T, "?tw", ["cmdline"])
    h("search-cmdline-bs", T, "/twx<BS>o<CR>", ["cmdline"])
    h("search-cmdline-ctrl-w", T, "/zzz<C-w>three<CR>", ["cmdline"])
    h("search-cmdline-ctrl-u", T, "/zzz<C-u>three<CR>", ["cmdline"])
    h("search-cmdline-ctrl-r-ctrl-w", T, "w/<C-r><C-w><CR>", ["cmdline"])
    h("search-cmdline-ctrl-r-register", T, "yiw/<C-r>0<CR>", ["cmdline"])
    h("search-history-up", T, "/two<CR>/three<CR>/<Up><Up><CR>", ["cmdline", "history"])
    h("search-slash-in-pattern-escaped", ["‸a/b c/d a/b"], "/a\\/b<CR>", [])
    h("search-qm-in-backward-pattern-escaped", ["a?b c a?‸b"], "?a\\?b<CR>", [])
    h("search-slash-in-backward-pattern-plain", ["a/b c ‸x"], "?a/b<CR>", [])
    h("star-uses-keyword-under-cursor", ["‸foo.bar foo"], "*", ["star"])
    h("star-on-punct-uses-next-keyword", ["‸.. foo x foo"], "*", ["star"])
    h("star-on-nonkeyword-word", ["‸++ x ++ y"], "*", ["star"])
    h("star-whole-word-only", ["‸foo foobar foo"], "*", ["star"])
    h("g-star-partial", ["‸foo foobar foo"], "g*", ["star"])
    h("star-escapes-special-chars", ["‸a.b axb a.b"], "W*".replace("W", ""), ["star"])
    h("star-register-content", ["‸foo bar foo"], "*", ["star", "register"])
    h("g-star-register-content", ["‸foo bar foo"], "g*", ["star", "register"])
    h("hash-register-content", ["foo bar ‸foo"], "#", ["star", "register"])
    h("star-ignorecase", ["‸foo FOO Foo"], "*", ["star", "option"], options=["ignorecase"])
    h("star-smartcase-not-applied", ["‸Foo foo Foo"], "*", ["star", "option"], options=["ignorecase", "smartcase"])
    h("star-iskeyword", ["‸foo-bar foo foo-bar"], "*", ["star", "option"], options=["iskeyword+=-"])
    h("star-no-word-fails", ["‸   ", "foo"], "*", ["star", "expect-fail"])
    h("star-multibyte-word", ["‸日本語 x 日本語"], "*", ["star", "multibyte"])
    h("star-count", ["‸a b a c a d a"], "3*", ["star", "count"])
    h("smartcase-uppercase-in-pattern", ["‸foo Foo FOO foo"], "/Foo<CR>", ["smartcase", "option"], options=["ignorecase", "smartcase"])
    h("smartcase-lowercase-pattern", ["‸foo Foo FOO foo"], "/foo<CR>n", ["smartcase", "option"], options=["ignorecase", "smartcase"])
    h("smartcase-backslash-c-wins", ["‸foo Foo FOO foo"], "/\\CFOO<CR>", ["smartcase", "option"], options=["ignorecase"])
    h("smartcase-escaped-upper-class", ["‸foo Foo 1 foo"], "/\\Sfoo\\|\\d<CR>", ["smartcase", "option"], options=["ignorecase", "smartcase"])
    h("gn-selects-match-under-cursor", ["foo b‸ar baz bar"], "/bar<CR>Ngn", ["gn"])
    h("gn-from-inside-match", ["foo b‸ar baz bar"], "/bar<CR>Nlgn", ["gn"])
    h("gn-extends-visual", ["‸foo bar baz bar"], "/bar<CR>ggvgn", ["gn"])
    h("gN-backward", ["foo bar baz bar ‸x"], "/bar<CR>GgN", ["gn"])
    h("dgn-dot-walks-matches", ["‸a x b x c x d"], "/x<CR>ggdgn..", ["gn", "repeat"])
    h("cgn-dot", ["‸a x b x c x d"], "/x<CR>ggcgnY<Esc>..", ["gn", "repeat"])
    h("gn-multiline-match", ["‸a x", "y b x", "y"], "/x\\ny<CR>gggn", ["gn"])
    h("gn-zero-width-match", ["‸abc"], "/\\zsb<CR>gggn", ["gn"])
    h("gn-no-match-fails", ["‸abc"], "/b<CR>:s/b/x/<CR>gn", ["gn", "expect-fail"])
    h("search-multiline-pattern-cursor", ["‸a", "b", "a", "b"], "/a\\nb<CR>", [])
    h("search-end-offset-multiline", ["‸x", "a", "b c"], "/a\\nb/e<CR>", ["offset"])
    h("search-pattern-with-bar-not-command-separator", ["‸a|b c a|b"], "/a|b<CR>", [])
    h("search-jumplist-entry", T, "/three<CR>", ["jumplist"])
    h("search-sets-context-mark", T, "w/three<CR>``", ["marks"])
    h("search-then-substitute-empty-pattern", T, ":s/one/X/<CR>/two<CR>:s//Y/<CR>", ["substitute"])
    h("substitute-sets-search-pattern", T, ":s/two/X/<CR>n", ["substitute"])
    h("global-sets-search-pattern", T, ":g/three/normal x<CR>ggn", ["global"])
    h("search-checkpoints", T, "/two<CR><CP>n<CP>N<CP>?one<CR><CP>n", ["checkpoint"])
