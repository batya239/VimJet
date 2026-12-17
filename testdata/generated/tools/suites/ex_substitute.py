""":s in depth."""
from lib import place, slug

AREA = "ex"
TAGS = ["ex", "substitute"]
NOTES = ":s with flags g i I n & r e p-free c-free, counts, ranges, special replacement chars (& ~ \\0-\\9 \\n \\r \\t \\u \\U \\l \\L \\e \\E \\\\ \\& \\/ <CR> literal), alternate delimiters, empty pattern, gdefault, magic/nomagic, multi-line matches, cursor position and marks after :s, :s repeat forms (:s :& :&& :~ & g&), :sno :sm, register / and state"

B = ["foo bar foo baz", "Foo fOO foo", "", "a/b a.b a*b a&b a~b", "  one two  three ", "foo", "x1y22z333"]
CMDS = [":s/foo/X/", ":s/foo/X/g", ":%s/foo/X/", ":%s/foo/X/g", ":%s/foo/X/gi", ":%s/FOO/X/gI", ":%s/foo/X/gn", ":s/foo/X/n", ":2s/foo/X/i", ":%s/foo//g", ":%s/o/0/g 2".replace(" 2", ""),
        ":s/foo/X/ 2", ":s/foo/X/g 3", ":1,2s/foo/X/", ":2,$s/foo/X/g", ":.,+1s/foo/X/g", ":%s/foo/&&/g", ":%s/foo/[&]/g", ":%s/foo/\\&/g", ":%s/\\(f\\)\\(o\\)/\\2\\1/g",
        ":%s/\\(f\\)\\(o\\)/\\0\\0/", ":%s/\\(f\\)oo/\\1\\9/", ":%s/foo/\\U&/g", ":%s/foo/\\u&/g", ":%s/\\w\\+/\\u&/g", ":%s/\\w\\+/\\U&\\E!/g", ":%s/\\(\\w\\)\\(\\w*\\)/\\u\\1\\L\\2/g",
        ":%s/\\w\\+/\\L&/g", ":%s/\\w\\+/\\l&/g", ":%s/\\(\\w\\+\\) \\(\\w\\+\\)/\\U\\1\\e \\2/", ":%s/ /\\r/", ":%s/ /\\r/g", ":s/ /\\n/", ":%s/o/\\t/g", ":%s/\\n//", ":%s/\\n/+/",
        ":1,3s/\\n//", ":%s/o\\n/!/", ":%s/$/;/", ":%s/^/> /", ":%s/^\\s*//", ":%s/\\s\\+$//", ":%s/\\s\\+/ /g", ":%s#/#|#g", ":%s+a.b+X+", ":%s,foo,X,g", ":%s/a\\/b/X/", ":%s/a\\.b/X/",
        ":%s/a.b/X/g", ":%s/a\\*b/X/", ":%s/a&b/X/", ":%s/a\\~b/X/", ":%s/foo/a\\/b/", ":%s/foo/a\\\\b/", ":%s/foo/a|b/".replace("|", "\\|"), ":%s/\\d\\+/(&)/g", ":%s/\\d/&&/g",
        ":%s/x\\zs\\d/N/", ":%s/\\<lt>/_/g", ":%s/\\>/_/g", ":%s/\\<lt>\\w/\\U&/g", ":%s/^$/EMPTY/", ":%s/.*/[&]/", ":%s/.*/[&]/g", ":%s/x*/-/g", ":%s/\\zs/-/g", ":%s/$/\\r/", ":%s/^/\\r/",
        ":s/foo/X/|s/bar/Y/", ":%s/foo/X/g|%s/X/Y/", ":s/foo/X/e", ":s/zzz/X/e", ":s/zzz/X/", ":%s/zzz/X/g", ":s/foo/X", ":s/foo", ":s/foo/", ":s", ":%s//X/", ":s/foo/X/<CR>:s", ":s/foo/X/<CR>j:s//Y/",
        ":s/foo/X/<CR>:%s/bar/~~/", ":s/foo/X/<CR>:%&", ":s/foo/X/g<CR>:%&&", ":s/foo/X/<CR>:%~", ":s/foo/X/<CR>/bar<CR>:%~", ":s/foo/X/<CR>/bar<CR>:%&", ":s/foo/X/<CR>/bar<CR>:%s//Z/r",
        ":s/foo/X/<CR>jg&", ":s/foo/X/<CR>j&", ":s/foo/X/g<CR>j&", ":s/foo/X/<CR>u:s", ":%s/foo/X/g<CR>u", ":%s/foo/X/g<CR>u<C-r>", ":%s/foo/X/g<CR>``", ":%s/foo/X/g<CR>`[", ":%s/foo/X/g<CR>`]",
        ":%sno/a.b/X/", ":%sm/a.b/X/", ":%s/\\v(f)(o+)/\\2\\1/g", ":%s/\\Va.b/X/", ":%s/foo/\\=1+1/".replace("\\=1+1", "x\\ny"), ":%s/foo/<C-v>".replace("<C-v>", "") + "X\\0Y/",
        ":%s/\\(foo\\) \\(bar\\)/\\2 \\1/", ":%s/foo\\|bar/X/g", ":%s/\\cFOO/X/g", ":%s/foo/X/&", ":s/foo/X/g<CR>:s/bar/Y/&", ":s/foo/X/g<CR>j:s/foo/Y/&&".replace("&&", "&"), ":%s/foo/X/ig",
        ":%s/foo/X/gg", ":%s/foo/X/q", ":%s/foo/X/g 0", ":0s/foo/X/", ":8s/foo/X/", ":5,2s/foo/X/".replace("5,2", "2,2"), ":%s/\\%1lfoo/X/g", ":'<lt>,'>s/foo/X/", ":s/\\s\\+$//e", ":s/a/b/|s/c/d/",
        ":g/foo/s//X/g", ":g/foo/s/o/0/", ":v/foo/s/a/A/g", ":g/foo/s/bar/Y/|s/baz/Z/", ":%s/foo/x/gc".replace("gc", "g"), ":%s/\\(o\\)\\1/00/g", ":%s/o\\{2}/00/g", ":%s/[aeiou]/\\U&/g",
        ":%s/\\s/_/g", ":%s/./&&/g", ":%s/\\w/\\=''/".replace("\\=''", ""), ":%s/日/x/", ":%s/o/日本/g", ":%s/\\%V/x/", ":s/foo/X/#".replace("#", ""), ":%s/foo/X/l".replace("l", ""),
        ":s/\\(foo\\).*\\(baz\\)/\\2 \\1/", ":%s/\\(a\\)\\|b/[\\1]/g", ":%s/\\v(a)|b/[\\1]/g", ":%s/a/\\r\\r/", ":%s/\\n\\n/\\r/", ":%s/\\n$//", ":%j|s/ /\\r/g"]
OPTS = [None, ["gdefault"], ["ignorecase"], ["nomagic"], ["ignorecase", "smartcase"]]


def build(s):
    for l, c in ((0, 0), (1, 5), (3, 2), (5, 1)):
        b = place(B, l, c)
        for opts in OPTS:
            for keys in CMDS:
                k = keys if keys.endswith(("<CR>", "u", "`", "[", "]", "<C-r>", "&")) and "<CR>" in keys else keys + "<CR>"
                if not k.endswith("<CR>") and not ("<CR>" in k):
                    k += "<CR>"
                if k.endswith(("/", "g", "s", "~", "r", "&", "%&&")) and "<CR>" in k and not k.endswith(("g&", "j&")):
                    k += "<CR>"
                s.m("%s-%s-%d" % (slug(",".join(opts)) if opts else "def", slug(keys[1:], 46), l + 1), b, k, ["option"] if opts else [], options=opts)
    s.thin(0.17)
    h = s.c
    h("cursor-on-last-substituted-line", ["‸a", "b a", "c", "a d"], ":%s/a/X/<CR>", ["cursor"])
    h("cursor-col-first-nonblank-no-col-zero", ["  ‸a", "  b a"], ":%s/a/X/<CR>", ["cursor"])
    h("cursor-after-line-split", ["‸a b c"], ":s/ /\\r/g<CR>", ["cursor"])
    h("cursor-after-line-join", ["‸a", "b", "c"], ":%s/\\n/-/<CR>", ["cursor"])
    h("cursor-unchanged-on-failure", ["a", "b‸c"], ":%s/zzz/X/<CR>", ["cursor", "expect-fail"])
    h("n-flag-keeps-text-and-cursor", ["a", "b‸a a"], ":%s/a/X/gn<CR>", ["cursor"])
    h("literal-cr-in-replacement-splits", ["‸a b"], ":s/ /<C-v><CR>/<CR>".replace("<C-v><CR>", "\\r"), ["newline"])
    h("tilde-uses-previous-replacement", ["‸a b c"], ":s/a/XY/<CR>:s/b/~~/<CR>", ["tilde"])
    h("tilde-nomagic-literal", ["‸a b c"], ":s/a/XY/<CR>:s/b/~/<CR>", ["tilde", "option"], options=["nomagic"])
    h("amp-nomagic-literal", ["‸a b c"], ":s/a/[&]/<CR>", ["option"], options=["nomagic"])
    h("amp-nomagic-escaped-is-match", ["‸a b c"], ":s/a/[\\&]/<CR>", ["option"], options=["nomagic"])
    h("case-mod-u-then-U", ["‸foo bar"], ":s/\\(foo\\) \\(bar\\)/\\u\\1 \\U\\2/<CR>", ["case"])
    h("case-mod-L-ends-with-E", ["‸FOO BAR BAZ"], ":s/\\(FOO\\) \\(BAR\\)/\\L\\1\\E \\2/<CR>", ["case"])
    h("case-mod-u-inside-U", ["‸foo bar"], ":s/\\(foo\\) \\(bar\\)/\\L\\u\\1 \\U\\l\\2/<CR>", ["case"])
    h("case-mod-multibyte", ["‸über straße"], ":s/.*/\\U&/<CR>", ["case", "multibyte"])
    h("count-form", ["‸a", "a", "a", "a"], ":s/a/X/ 3<CR>", ["count"])
    h("range-then-count", ["‸a", "a", "a", "a"], ":2s/a/X/ 2<CR>", ["count"])
    h("flags-and-count", ["‸a a", "a a", "a a"], ":s/a/X/g 2<CR>", ["count"])
    h("ampersand-flag-keeps-flags", ["‸a a", "a a"], ":s/a/X/g<CR>j:s/a/Y/&<CR>", ["flags"])
    h("gdefault-g-toggles-off", ["‸a a a"], ":s/a/X/g<CR>", ["flags", "option"], options=["gdefault"])
    h("i-flag-overrides-noignorecase", ["‸A a"], ":s/a/X/i<CR>", ["flags"])
    h("I-flag-overrides-ignorecase", ["‸A a"], ":s/a/X/I<CR>", ["flags", "option"], options=["ignorecase"])
    h("r-flag-uses-search-pattern", ["‸a b c"], ":s/a/X/<CR>/b<CR>:s/c/Z/<CR>/a<CR>:&r<CR>".replace("/a<CR>:&r", "/b<CR>:&r"), ["flags"])
    h("substitute-register-and-search-state", ["‸a b a"], ":s/a/X/<CR>", ["register"])
    h("substitute-marks", ["‸a", "b a", "c a"], ":2,3s/a/X/<CR>", ["marks"])
    h("substitute-undo-single-step", ["‸a a", "a"], ":%s/a/X/g<CR>u", ["undo"])
    h("substitute-jumplist", ["‸a", "b", "a"], ":%s/a/X/<CR><C-o>", ["jumplist"])
    h("multi-line-match-across-range-end", ["‸a", "b", "a", "b"], ":1s/a\\nb/X/<CR>", ["newline"])
    h("empty-match-global-every-position", ["‸abc"], ":s/x*/-/g<CR>", ["empty-match"])
    h("zero-width-at-eol", ["‸abc", "de"], ":%s/$/!/<CR>", ["empty-match"])
    h("delimiter-other", ["‸a/b/c"], ":s#/#-#g<CR>", ["delimiter"])
    h("delimiter-pipe-invalid", ["‸a b"], ":s|a|b|<CR>", ["delimiter", "expect-fail"])
    h("delimiter-letter-invalid", ["‸a b"], ":sxaxbx<CR>", ["delimiter", "expect-fail"])
    h("visual-range-substitute", ["‸a a", "a a", "a a"], "Vj:s/a/X/<CR>", ["visual"])
    h("visual-pattern-restrict", ["‸a a a a"], "wve<Esc>".replace("<Esc>", "y") + ":s/\\%Va/X/g<CR>", ["visual"])
    h("sub-in-global-with-normal", ["‸a 1", "b 2", "a 3"], ":g/a/normal $x<CR>", ["global"])
