"""Operator x motion matrix."""
from lib import place, slug

AREA = "operator"
TAGS = ["operator"]
NOTES = "(matrix thinned to 50% by id hash) d c y > < g~ gu gU g? = gq gw gJ-free x ~45 motions/text objects x 5 cursor positions; marks and last search preset through the harness; forced motion types v V CTRL-V"

BUF = ["alpha beta gamma", "  delta (epsilon) zeta.", "", "eta theta", "iota x kappa", "", "last line"]
POS = [(0, 6), (1, 10), (3, 4), (4, 5), (6, 8)]
MOTIONS = ["w", "2w", "3w", "W", "e", "2e", "E", "b", "2b", "B", "ge", "gE", "$", "0", "^", "g_", "h", "l", "3l", "3h",
           "j", "k", "2j", "2k", "G", "gg", "3G", "}", "{", ")", "(", "fa", "ta", "Fa", "Ta", "2fa", "/ta<CR>", "?al<CR>",
           "/ta/e<CR>", "/a/+1<CR>", "n", "N", "%", "`a", "'a", "`b", "'b", "_", "2_", "+", "-", "|", "8|", "<CR>",
           "iw", "aw", "iW", "aW", "i(", "a(", "ip", "ap", "is", "as", "2aw", "3iw", "*", "#", "H", "L", "M", "<Space>", "<BS>"]
SHORT = ["w", "e", "b", "$", "0", "j", "k", "G", "gg", "}", "{", "fa", "Ta", "/ta<CR>", "`a", "'b", "iw", "aw", "ip", "ap",
         "i(", "_", "2j", "%", "l", "h"]
FORCED = ["vw", "Vw", "<C-v>w", "vj", "Vj", "<C-v>j", "ve", "Ve", "v$", "V$", "<C-v>$", "vb", "Vb", "<C-v>b", "vk", "<C-v>k",
          "v}", "V}", "vfa", "Vfa", "v'a", "V`a", "<C-v>`a", "<C-v>2j", "viw", "Vip", "v_", "<C-v>G", "vgg", "<C-v>l", "vl", "vh"]
PRESET = dict(marks={"a": [2, 5], "b": [5, 3]}, registers={"/": {"text": ["et"], "type": "v"}})


def build(s):
    for l, c in POS:
        b = place(BUF, l, c)
        for mo in MOTIONS:
            for op, suf in (("d", ""), ("c", "X<Esc>"), ("y", "")):
                keys = op + mo + suf
                s.m("%s-%d.%d" % (slug(keys), l + 1, c + 1), b, keys, [op], size=[10, 40], **PRESET)
        for mo in SHORT:
            for op in (">", "<lt>", "g~", "gu", "gU", "g?", "=", "gq", "gw", "gJ", "J"):
                if op == "J":
                    continue
                keys = op + mo
                s.m("%s-%d.%d" % (slug(keys), l + 1, c + 1), b, keys, [op.replace("<lt>", "<")], size=[10, 40], **PRESET)
        for mo in FORCED:
            for op, suf in (("d", ""), ("y", ""), ("c", "X<Esc>")):
                keys = op + mo + suf
                s.m("forced-%s-%d.%d" % (slug(keys), l + 1, c + 1), b, keys, [op, "forced-motion"], size=[10, 40], **PRESET)
    s.thin(0.5)
