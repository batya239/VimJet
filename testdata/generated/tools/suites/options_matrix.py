"""The same key sequences under different option values."""
from lib import place, slug

AREA = "options"
TAGS = ["option"]
NOTES = "~90 generic key sequences x ~60 option settings (autoindent smartindent shiftwidth tabstop softtabstop expandtab shiftround textwidth ignorecase smartcase wrapscan magic iskeyword virtualedit selection whichwrap startofline tildeop joinspaces nrformats backspace matchpairs, plus cpoptions-free extras: gdefault, scrolloff, smarttab, formatoptions, quoteescape) on one buffer; reveals cross-effects of options on unrelated commands"

B = ["  foo.bar Baz-qux 007 (x)", "\tFoo foo  FOO. end", "", "a_b c-d e.f <g> 0x0f", "last  line."]
KEYS = ["w", "3w", "b", "e", "ge", "W", "dw", "cwX<Esc>", "diw", "daw", "yiw", "viwy", "*", "#", "/foo<CR>", "/foo<CR>n", "/Foo<CR>", "?foo<CR>", "/fo*<CR>", "/fo\\+<CR>",
        "/\\<lt>foo\\><CR>", ":%s/foo/X/<CR>", ":%s/fo*/X/g<CR>", ":%s/FOO/X/g<CR>", "$", "$l", "$x", "$p", "$a!<Esc>", "A!<Esc>", "0h", "$l", "5l", "3h", "<Space>", "<BS>",
        "$<Space>", "j0<BS>", "x", "X", "3x", "~", "~w", "g~w", "5~", "J", "3J", "gJ", "jJ", "<C-a>", "$<C-a>", "3<C-x>", "jjj$<C-a>", "%", "$%", "jjjf<lt>%", "G", "gg", "jjG",
        "dd", "ddG", "Gdd", ">>", "<lt><lt>", ">j", "V>", "i<Tab>x<Esc>", "A<Tab>x<Esc>", "I<Tab><Esc>", "i<BS><BS><BS>x<Esc>", "A<BS><BS>x<Esc>", "I<BS>x<Esc>", "jI<BS><Esc>",
        "ox<Esc>", "Ox<Esc>", "jox<Esc>", "jo{<CR>x<CR>}<Esc>", "A {<CR>x<Esc>", "i<CR><Esc>", "S!<Esc>", "ccnew<Esc>", "jccnew<Esc>", "A one two three four five six seven<Esc>",
        "gqq", "gqip", "v$y", "v$d", "vey", "ved", "vly", "v$hy", "<C-v>j$A!<Esc>", "<C-v>jlld", "<C-v>jjlllc!<Esc>", "<C-v>3j$y", "vjd", "Vjd", "v0d", "vbd", "vwd", "vawd",
        "ywP", "yyp", "p", "P", "xp", "ddp", "jddkP", "D", "C!<Esc>", "s!<Esc>", "rX", "RXY<Esc>", "r<CR>", "jr<Tab>", "i<C-t><Esc>", "i<C-d><Esc>", "ji<C-d><Esc>", "==", "j==",
        "di(", "$di(", "ci\"X<Esc>", "dt.", "df.", "d/qux<CR>", "d}", "y}", "dj", "dk", "dG", "j$k", "$jj", "jlk", "gUU", "guiw", "g??", "u", "xu", "xxu<C-r>", "x.", "dw.", "qaxq@a"]
OPTS = [["autoindent"], ["smartindent"], ["autoindent", "smartindent"], ["cindent"], ["shiftwidth=2"], ["shiftwidth=4"], ["shiftwidth=0", "tabstop=4"], ["tabstop=4"],
        ["tabstop=2", "shiftwidth=2"], ["softtabstop=4"], ["softtabstop=2", "shiftwidth=2", "expandtab"], ["expandtab"], ["expandtab", "shiftwidth=4", "autoindent"],
        ["shiftround"], ["shiftround", "shiftwidth=4"], ["smarttab", "shiftwidth=4"], ["textwidth=20"], ["textwidth=30", "autoindent"], ["textwidth=20", "formatoptions+=a"],
        ["ignorecase"], ["ignorecase", "smartcase"], ["smartcase"], ["nowrapscan"], ["nomagic"], ["gdefault"], ["iskeyword+=-"], ["iskeyword+=."], ["iskeyword=@"],
        ["iskeyword=48-57"], ["virtualedit=all"], ["virtualedit=onemore"], ["virtualedit=block"], ["virtualedit=insert"], ["selection=exclusive"], ["selection=old"],
        ["selection=exclusive", "virtualedit=onemore"], ["whichwrap="], ["whichwrap=h,l"], ["whichwrap=b,s,h,l,<,>,~,[,]"], ["nostartofline"], ["tildeop"], ["nojoinspaces"],
        ["joinspaces"], ["nrformats="], ["nrformats=alpha"], ["nrformats=hex"], ["nrformats=octal,hex,bin,alpha"], ["backspace="], ["backspace=indent"], ["backspace=eol"],
        ["backspace=start"], ["backspace=indent,eol,start,nostop"], ["matchpairs+=<:>"], ["matchpairs=<:>"], ["scrolloff=3"], ["formatoptions="], ["formatoptions+=j"],
        ["formatoptions+=ro"], ["quoteescape="], ["copyindent", "autoindent"], ["preserveindent", "shiftwidth=4"], ["cpoptions+=$"]]


def build(s):
    OPTS2 = [o for o in OPTS if o != ["cpoptions+=$"]]
    for l, c in ((0, 2), (1, 5), (3, 8)):
        b = place(B, l, c)
        for keys in KEYS:
            s.m("base-%s-%d" % (slug(keys), l + 1), b, keys, ["baseline"], registers={'"': {"text": ["PUT"], "type": "v"}}, size=[10, 60])
            for opts in OPTS2:
                s.m("%s-%s-%d" % (slug(",".join(opts), 30), slug(keys), l + 1), b, keys, [opts[0].split("=")[0].split("+")[0].replace("no", "", 1) if opts[0].startswith("no") else opts[0].split("=")[0].split("+")[0]],
                    options=opts, registers={'"': {"text": ["PUT"], "type": "v"}}, size=[10, 60])
    import zlib
    s.cases = [c for c in s.cases if c["id"].startswith("base-") and zlib.crc32(c["id"].encode()) % 100 < 40 or zlib.crc32(c["id"].encode()) % 1000 < 40]
