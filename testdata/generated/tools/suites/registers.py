"""Registers and put commands."""
from lib import place, slug

AREA = "register"
TAGS = ["register"]
NOTES = "p P gp gP ]p [p with counts x characterwise/linewise/blockwise registers (preset through the harness) x cursor positions; numbered shift, small delete, named/append, black hole, read-only registers, \"0, yank vs delete rules, put + undo/dot, :pu, :y, :d with registers"

B = ["one two", "  three", "", "four"]
POS = [(0, 0), (0, 3), (0, 6), (1, 4), (2, 0), (3, 3)]
REGS = {
    "c1": {"text": ["XY"], "type": "v"},
    "c2": {"text": ["X1", "  Y2"], "type": "v"},
    "c3": {"text": ["X1", ""], "type": "v"},
    "l1": {"text": ["  LINE"], "type": "V"},
    "l2": {"text": ["L1", "\tL2"], "type": "V"},
    "b1": {"text": ["B1", "B2"], "type": "b"},
    "b2": {"text": ["Bx", "B", "Bxyz"], "type": "b"},
    "b3": {"text": ["W"], "type": "b5"},
    "mb": {"text": ["日本é"], "type": "v"},
}
PUTS = ["p", "P", "gp", "gP", "]p", "[p", "]P", "[P", "2p", "3P", "2gp", "2gP", "2]p", "pu", "Pu", "p.", "P.", "p2.", "pp", "gpgp",
        "p`[", "p`]", "P`[", "P`]", "gp`]", "pgv", "p`[v`]", "3pu", "p<C-r>", "pjp", "pkP", "xp", "p$p", "0P", "$p",
        ":pu<CR>", ":pu!<CR>", ":0pu<CR>", ":$pu<CR>", ":2pu x<CR>", "\"xp", "\"xP", "i<C-r>x<Esc>", "i<C-r><C-p>x<Esc>", "vp", "Vp", "viwp", "v$p",
        "<C-v>jp", "vP", "VP", "ddp", "yyp", "zp", "zP"]


def build(s):
    for rname, reg in REGS.items():
        for l, c in POS:
            b = place(B, l, c)
            for keys in PUTS:
                s.m("put-%s-%s-%d.%d" % (rname, slug(keys), l + 1, c + 1), b, keys, ["put", {"v": "charwise", "V": "linewise"}.get(reg["type"], "blockwise")],
                    registers={'"': reg, "x": reg})
    s.thin(0.17)
    h = s.c
    T = ["‸one two three four five six", "L2", "L3", "L4", "L5", "L6", "L7", "L8", "L9", "L10", "L11"]
    h("numbered-shift-dd", T, "jdddddddd", ["numbered"])
    h("numbered-shift-ten-deletes", T, "jdddddddddddddddddddd", ["numbered"])
    h("numbered-not-used-by-small-delete", T, "dwdw", ["small-delete"])
    h("small-delete-register", T, "dwx", ["small-delete"])
    h("small-delete-not-set-by-named", T, "dw\"adw", ["small-delete"])
    h("multiline-charwise-delete-goes-to-1", T, "wd/L3<CR>", ["numbered"])
    h("delete-with-paragraph-motion-goes-to-1-even-if-small", ["a ‸b c", "", "d"], "d}", ["numbered"])
    h("delete-with-pct-goes-to-1", ["a ‸(b) c"], "d%", ["numbered"])
    h("delete-with-search-goes-to-1", ["‸a b c d"], "d/c<CR>", ["numbered"])
    h("delete-with-n-goes-to-1", ["‸a b c d c"], "/c<CR>ggdn", ["numbered"])
    h("delete-with-backtick-goes-to-1", ["‸a b c d"], "wwmaggd`a", ["numbered"])
    h("delete-with-sentence-goes-to-1", ["‸a b. c d."], "d)", ["numbered"])
    h("delete-with-N-goes-to-1-and-minus", ["a b c ‸d c"], "/b<CR>$dN", ["numbered"])
    h("yank-sets-0-not-1", T, "yyjdd", ["yank"])
    h("yank-0-survives-delete", T, "ywjddk\"0p", ["yank"])
    h("named-yank-does-not-touch-0", T, "yw\"ayy", ["named"])
    h("named-delete-does-not-shift-numbered", T, "jdd\"add", ["named"])
    h("named-delete-updates-unnamed", T, "\"adwp", ["named"])
    h("append-uppercase-charwise", T, "\"ayw\"Ayw\"ap", ["append"])
    h("append-uppercase-charwise-2", T, "\"ayww\"Ayw\"ap", ["append"])
    h("append-linewise-to-charwise", T, "\"ayw\"Ayy\"ap", ["append"])
    h("append-charwise-to-linewise", T, "\"ayy\"Ayw\"ap", ["append"])
    h("append-to-empty-register", T, "\"Ayw\"ap", ["append"])
    h("append-delete", T, "\"adw\"Adw\"aP", ["append"])
    h("append-block-to-char", ["‸ab", "cd", "ef"], "\"ayl<C-v>jl\"Ay\"ap", ["append"])
    h("black-hole-delete", T, "yw\"_dwp", ["black-hole"])
    h("black-hole-keeps-numbered", T, "jdd\"_dd\"1p", ["black-hole"])
    h("black-hole-put-nothing-silent", T, "\"_p", ["black-hole"])
    h("black-hole-change", T, "ywW\"_cwX<Esc>P", ["black-hole"])
    h("register-count-order-1", T, "\"a2yw", ["count"])
    h("register-count-order-2", T, "2\"ayw", ["count"])
    h("register-twice-last-wins", T, "\"a\"byw", [])
    h("put-numbered-dot-increments", T, "jdddddd\"1p..", ["numbered", "repeat"])
    h("put-numbered-u-dot", T, "jdddddd\"1pu.u.", ["numbered", "repeat", "undo"])
    h("put-empty-register-error", T, "\"qp", ["expect-fail"])
    h("put-invalid-register", T, "\"!p", ["expect-fail"])
    h("dot-register-put", T, "ihello <Esc>\".p", ["read-only"])
    h("colon-register-put", T, ":s/one/1/<CR>\":p", ["read-only"])
    h("slash-register-put", T, "/two<CR>\"/P", ["read-only"])
    h("write-to-dot-register-fails", T, "\".yw", ["read-only", "expect-fail"])
    h("unnamed-points-to-last-written-named", T, "\"ayww\"byw", [])
    h("unnamed-after-named-yank-put", T, "\"ayw$p", [])
    h("x-uses-small-delete", T, "x\"-P", ["small-delete"])
    h("c-fills-register", T, "cwX<Esc>\"-p", ["small-delete"])
    h("s-fills-register", T, "sX<Esc>p", ["small-delete"])
    h("r-does-not-fill-register", T, "rX", [])
    h("J-does-not-fill-register", T, "J", [])
    h("tilde-does-not-fill-register", T, "~", [])
    h("visual-put-fills-unnamed-with-replaced", T, "ywwvep", ["put"])
    h("visual-put-named-keeps-named", T, "\"aywwve\"ap", ["put"])
    h("visual-put-linewise-replaced-goes-to-1", T, "ywjVp", ["put"])
    h("yank-linewise-then-P-cursor", ["  a", "‸b"], "kyyjP", ["put"])
    h("p-linewise-cursor-first-nonblank", ["   a", "‸b"], "kyyjp", ["put"])
    h("gp-linewise-cursor-after", ["a", "‸b", "c"], "yygp", ["put"])
    h("gp-linewise-at-end-cursor", ["a", "‸b"], "yygp", ["put"])
    h("gP-charwise-cursor-after", ["‸ab cd"], "ywgP", ["put"])
    h("p-count-linewise", ["‸a", "b"], "yy3p", ["put"])
    h("p-count-multiline-charwise", ["‸a b", "c d"], "wyjgg2p", ["put"])
    h("p-block-count", ["‸ab", "cd"], "<C-v>jy3p", ["put", "block"])
    h("bracket-p-reindents", ["\t‸if", "x", "        deep"], "yyjj]p", ["put", "indent"])
    h("bracket-p-reindents-less", ["        ‸deep", "  shallow"], "yyj]p", ["put", "indent"])
    h("bracket-P-above", ["    ‸a", "\tb"], "yyj[p", ["put", "indent"])
    h("bracket-p-charwise-like-p", ["‸ab cd"], "yw$]p", ["put", "indent"])
    h("bracket-p-multiline-relative-indent", ["  ‸a", "      b", "\t\tc"], "yjG]p", ["put", "indent"])
    h("ex-yank-range", ["‸a", "b", "c"], ":2,3y<CR>P", ["ex"])
    h("ex-yank-named", ["‸a", "b", "c"], ":2y a<CR>\"ap", ["ex"])
    h("ex-yank-append", ["‸a", "b", "c"], ":1y a<CR>:3y A<CR>\"ap", ["ex"])
    h("ex-yank-count", ["‸a", "b", "c"], ":y 2<CR>Gp", ["ex"])
    h("ex-delete-named", ["‸a", "b", "c"], ":2d x<CR>\"xp", ["ex"])
    h("ex-delete-count", ["‸a", "b", "c", "d"], ":2d 2<CR>", ["ex"])
    h("ex-delete-register-and-count", ["‸a", "b", "c", "d"], ":2d x 2<CR>\"xP", ["ex"])
    h("ex-put-register", ["‸a", "b"], "\"xyy:2pu x<CR>", ["ex"])
    h("ex-put-above-first", ["‸a", "b"], "jyy:0pu<CR>", ["ex"])
    h("ex-put-charwise-becomes-line", ["‸a b", "c"], "yw:pu<CR>", ["ex"])
    h("ex-put-bang", ["‸a b", "c"], "yy:2pu!<CR>", ["ex"])
    h("ex-put-expr-free-cursor", ["‸a b", "  c"], "jyy:1pu<CR>", ["ex"])
    h("ex-put-block-register", ["‸ab", "cd"], "<C-v>jly:pu<CR>", ["ex"])
    h("ex-put-empty-register", ["‸ab", "cd"], ":pu q<CR>", ["ex", "expect-fail"])
    h("recording-register-content", ["‸a b c"], "qqdwq", ["macro"])
    h("recording-append", ["‸a b c d"], "qqdwqqQdwq@q", ["macro", "append"])
    h("yank-into-macro-register-and-run", ["‸dw", "a b c"], "\"qy$j@q", ["macro"])
    h("register-linewise-executed", ["‸ix<Esc>", "a b c"], "\"qyyj@q", ["macro"])
    h("put-then-undo-restores-cursor", ["a‸b"], "ylpu", ["undo"])
    h("yank-marks", ["a ‸bcd e", "f"], "yiw", ["marks"])
    h("yank-lines-marks", ["a", "‸b", "c"], "yj", ["marks"])
    h("put-marks-charwise", ["‸ab cd"], "ywwP", ["marks"])
    h("put-marks-linewise", ["‸a", "b"], "yyjp", ["marks"])
    h("put-marks-block", ["‸ab", "cd"], "<C-v>jly$p", ["marks"])
    h("checkpointed-numbered-shift", T, "jdd<CP>dd<CP>dd<CP>\"2p", ["numbered", "checkpoint"])
    h("preset-registers-roundtrip", ["‸x"], "\"ap\"bp\"cp", ["preset"],
      registers={"a": {"text": ["A"], "type": "v"}, "b": {"text": ["B"], "type": "V"}, "c": {"text": ["C1", "C2"], "type": "b"}})
    h("uppercase-append-to-preset-linewise", ["‸x y"], "\"Ayw\"ap", ["preset", "append"], registers={"a": {"text": ["A"], "type": "V"}})
    h("numbered-preset-shift", ["‸x y", "z"], "dd", ["preset", "numbered"],
      registers={str(i): {"text": ["r%d" % i], "type": "V"} for i in range(1, 10)})
