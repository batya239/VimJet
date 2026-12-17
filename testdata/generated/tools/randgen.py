#!/usr/bin/env python3
"""Seeded random test-case generator.

    randgen.py --seed 1 --count 1000 --profile normal [--name random-normal-s1]
               [--checkpoints] [--minlen 2 --maxlen 6] [--keep-fail 0.12]

Composes a random small buffer and a random sequence of *valid, complete*
commands from a grammar, runs them through harness/gen.py and writes
testdata/generated/<name>.in.jsonl / .gold.jsonl plus a manifest entry.
The same seed, count and profile always give the same suite.

Profiles: normal (motions, operators, text objects, small changes, registers,
marks, undo, dot), insert (Insert/Replace mode heavy), visual (Visual mode
heavy), ex (Ex commands on ranges), mixed (everything, with options).

The generator tracks a little state (marks set, registers filled, a search
pattern exists, something to undo/repeat) and, more importantly, grows each
sequence one command at a time with Vim in the loop: a command after which
Vim beeps or reports an error is thrown away and another one is drawn.  So
the sequences consist of commands that really do something.  A fraction
(--keep-fail) of the cases is allowed to *end* in a failing command; those
are tagged `expect-fail`.
"""
import argparse
import os
import random
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import build  # noqa: E402
from lib import M  # noqa: E402

WORDS = ["foo", "bar", "baz", "qux", "alpha", "beta", "x", "y", "one", "two", "three", "a", "if", "the", "end", "Foo", "BAR", "word",
         "foo_bar", "a1", "item2", "x.y", "f(x)", "a-b", "12", "7", "007", "0x1f", "-3", "100"]
PUNCT = [",", ".", ";", ":", "!", "?", "=", "+", "->", "==", "(", ")", "[", "]", "{", "}", "\"", "'", "<", ">", "/", "*", "#", "&&", "|"]
MB = ["日本", "é", "über", "→", "ω", "テスト", "ß", "naïve"]
SNIPPETS = ["f(a, b)", "(x [y] {z})", "\"quoted text\"", "'q'", "a = b + c;", "if (x) {", "}", "key: value", "<a>t</a>", "One. Two!  Three?", "foo.bar(baz)",
            "x = \"a \\\" b\";", "[1, 2, 3]", "a  b   c", "end.", "TODO: fix", "-- note", "/* c */", "#tag @user", "1 + 22 - 333"]


class Gen:
    def __init__(self, rng, profile):
        self.r = rng
        self.profile = profile

    # ---- buffers -------------------------------------------------------
    def line(self):
        r = self.r
        k = r.random()
        if k < 0.08:
            return ""
        if k < 0.12:
            return r.choice(["  ", "\t", " "])
        if k < 0.30:
            body = r.choice(SNIPPETS)
        else:
            toks = []
            for _ in range(r.randint(1, 6)):
                x = r.random()
                if x < 0.72:
                    toks.append(r.choice(WORDS))
                elif x < 0.86:
                    toks.append(r.choice(PUNCT))
                elif x < 0.93:
                    toks.append(r.choice(MB))
                else:
                    toks.append(r.choice(SNIPPETS))
            sep = " " if r.random() < 0.85 else r.choice(["  ", "\t", ""])
            body = sep.join(toks)
        ind = r.random()
        if ind < 0.2:
            body = "  " * r.randint(1, 3) + body
        elif ind < 0.27:
            body = "\t" + body
        if r.random() < 0.05:
            body += r.choice([" ", "  "])
        return body

    def buffer(self):
        r = self.r
        n = r.choice([1, 2, 2, 3, 3, 4, 4, 5, 6, 8])
        lines = [self.line() for _ in range(n)]
        if r.random() < 0.3 and n >= 3:
            lines[r.randrange(1, n - 1)] = ""
        self.lines = lines
        self.chars = sorted(set("".join(lines)) - {M, "\t", "<", "\\", "|"}) or ["a"]
        self.words = [w for l in lines for w in l.replace("(", " ").replace(")", " ").replace(".", " ").split() if w.isalnum()] or ["foo"]
        l = r.randrange(n)
        c = r.randrange(len(lines[l])) if lines[l] else 0
        out = list(lines)
        out[l] = out[l][:c] + M + out[l][c:]
        return out

    # ---- pieces --------------------------------------------------------
    def count(self, p=0.25, hi=4):
        return str(self.r.randint(2, hi)) if self.r.random() < p else ""

    def ch(self):
        c = self.r.choice(self.chars)
        return "<Space>" if c == " " else c

    def word(self):
        return self.r.choice(self.words)

    def text(self):
        r = self.r
        out = []
        for _ in range(r.randint(1, 4)):
            x = r.random()
            if x < 0.55:
                out.append(r.choice(WORDS))
            elif x < 0.65:
                out.append(" ")
            elif x < 0.72:
                out.append(r.choice([",", ".", "(", ")", "=", "\"", ";"]))
            elif x < 0.78:
                out.append(r.choice(MB))
            elif x < 0.84:
                out.append("<BS>")
            elif x < 0.88:
                out.append("<C-w>")
            elif x < 0.91:
                out.append("<CR>")
            elif x < 0.93:
                out.append("<Tab>")
            elif x < 0.95:
                out.append(r.choice(["<Left>", "<Right>", "<Home>", "<End>", "<Up>", "<Down>"]))
            elif x < 0.96:
                out.append("<C-u>")
            elif x < 0.97:
                out.append("<Del>")
            elif x < 0.98 and self.regs:
                out.append("<C-r>" + r.choice(sorted(self.regs)))
            elif x < 0.99:
                out.append(r.choice(["<C-t>", "<C-d>"]))
            else:
                out.append("<C-o>" + r.choice(["0", "$", "w", "b", "x", "dw", "D", "~", "h", "l"]))
        return "".join(out)

    def motion(self):
        r = self.r
        x = r.random()
        if x < 0.40:
            return self.count() + r.choice(["w", "b", "e", "W", "B", "E", "ge", "gE", "h", "l", "j", "k", "<Space>", "<BS>"])
        if x < 0.58:
            return r.choice(["0", "^", "$", "g_", "gg", "G", "{", "}", "(", ")", "%", "+", "-", "_", "H", "L", "M", "<CR>"])
        if x < 0.70:
            return self.count(0.15, 3) + r.choice("fFtT") + self.ch()
        if x < 0.76 and self.csearch:
            return self.count(0.15, 3) + r.choice(";,")
        if x < 0.80:
            return "%d|" % r.randint(1, 12)
        if x < 0.84:
            return "%dG" % r.randint(1, len(self.lines) + 1)
        if x < 0.90 and self.marks:
            return r.choice("`'") + r.choice(sorted(self.marks))
        if x < 0.95 and self.search:
            return self.count(0.1, 3) + r.choice("nN")
        return r.choice(["*", "#", "g*", "]]", "[[", "[(", "])", "[{", "]}", "``", "''"])

    def op_motion(self):
        """A motion usable after an operator (also records f/t and search use)."""
        m = self.motion()
        self.note_motion(m)
        return m

    def note_motion(self, m):
        if any(m.lstrip("0123456789").startswith(c) for c in "fFtT") and len(m) >= 2:
            self.csearch = True
        if m in ("*", "#", "g*"):
            self.search = True

    def textobj(self):
        r = self.r
        return self.count(0.12, 3) + r.choice(["iw", "aw", "iW", "aW", "is", "as", "ip", "ap", "i(", "a(", "ib", "i[", "a]", "i{", "aB", "i<lt>", "a>",
                                                "i\"", "a\"", "i'", "a'", "i`", "it", "at"])

    def regprefix(self, p=0.2):
        if self.r.random() < p:
            reg = self.r.choice("abcABC")
            return "\"" + reg, reg.lower()
        return "", None

    def operator(self):
        r = self.r
        op = r.choices(["d", "c", "y", ">", "<lt>", "g~", "gu", "gU", "g?", "=", "gq", "gw", "gJ"], [30, 22, 16, 5, 4, 4, 4, 4, 2, 2, 2, 1, 0])[0]
        pre, reg = self.regprefix() if op in ("d", "c", "y") else ("", None)
        x = r.random()
        if x < 0.5:
            target = self.op_motion()
        elif x < 0.8:
            target = self.textobj()
        elif x < 0.93:
            target = self.count(0.2, 3) + (op[-1] if op != "<lt>" else "<lt>")
            if op in ("g~", "gu", "gU", "g?", "gq", "gw"):
                target = op[-1]
        else:
            target = r.choice(["v", "V", "<C-v>"]) + self.op_motion()
        keys = pre + self.count(0.12, 3) + op + target
        if op == "c":
            keys += self.text() + "<Esc>"
            self.inserted = True
        if op in ("d", "c", "y"):
            self.regs.add("\"")
            if reg:
                self.regs.add(reg)
        if op != "y":
            self.changed = True
            self.undoable += 1
        return keys

    def simple(self):
        r = self.r
        k = r.choice(["x", "X", "D", "C", "s", "S", "Y", "~", "J", "gJ", "r", "<C-a>", "<C-x>", "p", "P", "gp", "gP", "]p", "xp", "ddp", "yyp", "R", "&", "g~~", "gUU", "guu"])
        pre, reg = ("", None)
        if k in ("x", "X", "D", "Y", "p", "P"):
            pre, reg = self.regprefix(0.15)
        cnt = self.count(0.2, 4)
        if k in ("p", "P", "gp", "gP", "]p"):
            if not self.regs:
                return "yiw" + self._yank()
            if reg and reg not in self.regs:
                pre = ""
            keys = pre + cnt + k
        elif k == "r":
            keys = cnt + "r" + r.choice(["X", "_", "9", "é", "<CR>", "<Space>"])
        elif k in ("C", "s", "S"):
            keys = cnt + k + self.text() + "<Esc>"
            self.inserted = True
            self.regs.add("\"")
        elif k == "R":
            keys = "R" + self.text() + "<Esc>"
            self.inserted = True
        elif k == "&":
            if not self.subst:
                return self.operator()
            keys = k
        else:
            keys = pre + cnt + k
            if k in ("x", "X", "D", "Y", "xp", "ddp", "yyp"):
                self.regs.add("\"")
                if reg:
                    self.regs.add(reg)
        if k != "Y":
            self.changed = True
            self.undoable += 1
        return keys

    def _yank(self):
        self.regs.add("\"")
        return ""

    def insert(self):
        r = self.r
        e = r.choice(["i", "a", "I", "A", "o", "O", "gI", "i", "a", "A", "o"])
        self.changed = True
        self.inserted = True
        self.undoable += 1
        return self.count(0.12, 3) + e + self.text() + "<Esc>"

    def visual(self):
        r = self.r
        start = r.choices(["v", "V", "<C-v>"], [5, 3, 3])[0]
        moves = []
        for _ in range(r.randint(0, 3)):
            x = r.random()
            if x < 0.75:
                m = self.motion()
                self.note_motion(m)
                moves.append(m)
            elif x < 0.87:
                moves.append(self.textobj())
            else:
                moves.append(r.choice(["o", "O", "$"]))
        op = r.choices(["d", "y", "c", "x", ">", "<lt>", "~", "u", "U", "J", "gJ", "r", "p", "P", "I", "A", "<Esc>", "D", "Y", "s", "g?", "=", "gq", "C", "S", "<C-a>", "o<Esc>"],
                       [14, 12, 10, 3, 4, 3, 4, 3, 3, 3, 1, 3, 5, 2, 5, 5, 5, 2, 2, 2, 1, 1, 1, 1, 1, 2, 2])[0]
        pre, reg = self.regprefix(0.12) if op in ("d", "y", "x") else ("", None)
        keys = start + "".join(moves) + pre
        if op in ("c", "s", "C", "S"):
            keys += op + self.text() + "<Esc>"
            self.inserted = True
        elif op in ("I", "A"):
            if start != "<C-v>":
                keys = "<C-v>" + "".join(moves)
            keys += op + r.choice(["# ", "x", "-- ", "é", "ab"]) + "<Esc>"
            self.inserted = True
        elif op == "r":
            keys += "r" + r.choice(["X", "-", "é"])
        elif op in ("p", "P"):
            if not self.regs:
                return "yiw" + self._yank()
            keys += op
        else:
            keys += op
        self.visualdone = True
        if op in ("d", "y", "c", "x", "D", "Y", "s", "C", "S", "p"):
            self.regs.add("\"")
            if reg:
                self.regs.add(reg)
        if op not in ("y", "Y", "<Esc>", "o<Esc>"):
            self.changed = True
            self.undoable += 1
        return keys

    def exrange(self):
        r = self.r
        n = len(self.lines)
        x = r.random()
        if x < 0.3:
            return ""
        if x < 0.5:
            return "%"
        if x < 0.6:
            a = r.randint(1, n)
            return "%d,%d" % (a, r.randint(a, n))
        if x < 0.68:
            return str(r.randint(1, n))
        if x < 0.76:
            return ".,$"
        if x < 0.82:
            return "1,."
        if x < 0.88:
            return ".,+%d" % r.randint(1, 2)
        if x < 0.92:
            return "$"
        if x < 0.96 and self.visualdone:
            return "'<lt>,'>"
        return "/%s/" % self.word()

    def ex(self):
        r = self.r
        n = len(self.lines)
        k = r.choices(["s", "d", "m", "t", "j", ">", "<lt>", "normal", "g", "v", "y", "pu", "sort", "goto", "le", "ri", "ce", "retab", "k", "noh"],
                      [30, 8, 6, 6, 5, 3, 3, 8, 7, 3, 3, 3, 3, 3, 1, 1, 1, 1, 1, 0])[0]
        rg = self.exrange()
        self.changed = self.changed  # dot is not affected by Ex commands
        if k == "s":
            pat = r.choice([self.word(), self.word(), r.choice(self.chars).replace("/", "x").replace(" ", "\\s").replace("~", "x").replace("&", "x").replace("[", "x")
                            .replace("*", "x").replace(".", "\\.").replace("$", "x").replace("^", "x"),
                            "\\w\\+", "\\s\\+", "^", "$", "\\<lt>\\w", "\\d\\+", "[aeiou]", "\\(\\w\\)\\(\\w\\)", "o\\|a", "\\s*$"])
            rep = r.choice(["X", "", "<&>", "\\U&", "\\u&", "-", "\\r", "[\\0]", "~", "&&", "日", "\\t", "a b"])
            if pat == "\\(\\w\\)\\(\\w\\)":
                rep = r.choice(["\\2\\1", "\\1-\\2", "\\U\\1\\E\\2"])
            flags = r.choice(["", "", "g", "g", "gi", "i", "ge", "e", "n", "&"])
            self.subst = True
            self.search = True
            self.undoable += 1
            return ":%ss/%s/%s/%s<CR>" % (rg, pat, rep, flags)
        if k == "goto":
            return ":%s<CR>" % r.choice([str(r.randint(1, n)), "$", "+", "-", "1"])
        self.undoable += 1
        if k == "d":
            self.regs.add("\"")
            return ":%sd<CR>" % rg
        if k in ("m", "t"):
            return ":%s%s%s<CR>" % (rg if rg not in ("%", "1,.", ".,$") or k == "t" else "", k, r.choice(["0", "$", ".", str(r.randint(0, n))]))
        if k == "j":
            return ":%sj%s<CR>" % (rg, r.choice(["", "!"]))
        if k in (">", "<lt>"):
            return ":%s%s<CR>" % (rg, k * r.randint(1, 2))
        if k == "normal":
            cmd = r.choice(["x", "dw", "A;", "I# ", "~", "D", "$x", "0x", "J", "yyp", "dd", ".", ">>", "gUU", "ciwX", "ww~", "f" + self.ch().replace("<Space>", "a") + "x"])
            return ":%snormal %s<CR>" % (rg, cmd)
        if k in ("g", "v"):
            cmd = r.choice(["d", "s/^/> /", "normal Ax", "m0", "t.", "j", ">", "normal dd", "s/\\w\\+/X/", "normal ~", "t$", "normal .", "y A"])
            self.search = True
            return ":%s%s/%s/%s<CR>" % (rg if rg in ("", "%") else "", k, self.word(), cmd)
        if k == "y":
            self.undoable -= 1
            self.regs.add("\"")
            return ":%sy<CR>" % rg
        if k == "pu":
            if not self.regs:
                self.regs.add("\"")
                return "yy:%spu<CR>" % rg
            return ":%spu%s<CR>" % (rg, r.choice(["", "!"]))
        if k == "sort":
            return ":%ssort%s<CR>" % (rg if rg in ("", "%") or "," in rg else "%", r.choice(["", "!", " n", " u", " i", " r /\\d/"]))
        if k in ("le", "ri", "ce"):
            return ":%s%s %d<CR>" % (rg, k, r.choice([0, 4, 20, 30]) if k != "le" else r.choice([0, 2, 4]))
        if k == "retab":
            return ":%sretab%s %d<CR>" % (rg if rg in ("", "%") or "," in rg else "%", r.choice(["", "!"]), r.choice([2, 4, 8]))
        mk = r.choice("abc")
        self.marks.add(mk)
        return ":%sk %s<CR>" % (rg if rg and "," not in rg and rg != "%" else "", mk)

    def searchcmd(self):
        r = self.r
        self.search = True
        x = r.random()
        w = self.word()
        if x < 0.45:
            return "/%s%s<CR>" % (w, r.choice(["", "", "", "/e", "/+1", "/e-1", "/s+1", "/;/" + self.word()]))
        if x < 0.7:
            return "?%s%s<CR>" % (w, r.choice(["", "", "?e", "?-1"]))
        if x < 0.8:
            return r.choice(["/\\<lt>%s\\><CR>", "/%s\\|zzz<CR>", "/\\c%s<CR>", "/\\v<lt>%s><CR>", "/%s\\w*<CR>"]) % w
        if x < 0.9:
            return r.choice(["dgn", "cgnX<Esc>", "gn<Esc>", "gUgn", "vgnd"]) if self.search_done else "/%s<CR>" % w
        return r.choice(["/<CR>", "?<CR>", "//e<CR>"]) if self.search_done else "?%s<CR>" % w

    def misc(self):
        r = self.r
        x = r.random()
        if x < 0.2:
            mk = r.choice("abc")
            self.marks.add(mk)
            return "m" + mk
        if x < 0.45 and self.undoable > 0:
            k = r.choice(["u", "u", "u", "U", "uu", "u<C-r>", "2u"])
            return k
        if x < 0.55 and self.undone:
            return "<C-r>"
        if x < 0.8 and self.changed:
            return self.count(0.25, 3) + "."
        if x < 0.86 and self.visualdone:
            return r.choice(["gv<Esc>", "gvd", "gvy", "gv~", "gvo<Esc>", "`<lt>", "`>"])
        if x < 0.9 and self.inserted:
            return r.choice(["gi!<Esc>", "`^", "`.", "`[", "`]", "g;"])
        if x < 0.95:
            body = "".join(self.r.choice([self.simple, self.operator, self.insert])() for _ in range(self.r.randint(1, 2)))
            reg = r.choice("qrs")
            self.regs.add(reg)
            return "q%s%sq%s@%s" % (reg, body, self.count(0.2, 3), reg)
        return r.choice(["<C-o>", "<C-i>", "g;", "g,", "``"]) if self.jumped else self.motion()

    # ---- sequences -----------------------------------------------------
    WEIGHTS = {
        #          motion operator simple insert visual ex search misc
        "normal": [30, 30, 16, 6, 4, 0, 6, 14],
        "insert": [16, 10, 8, 46, 4, 0, 2, 14],
        "visual": [18, 6, 6, 6, 48, 0, 4, 12],
        "ex":     [12, 6, 6, 6, 6, 50, 6, 8],
        "mixed":  [18, 18, 10, 12, 14, 10, 6, 12],
    }

    def sequence(self, n, reset=True):
        if reset:
            self.marks, self.regs = set(), set()
            self.csearch = self.search = self.search_done = self.subst = False
            self.changed = self.inserted = self.visualdone = self.undone = self.jumped = False
            self.undoable = 0
        fns = [self.motion_cmd, self.operator, self.simple, self.insert, self.visual, self.ex, self.searchcmd, self.misc]
        cmds = []
        for _ in range(n):
            fn = self.r.choices(fns, self.WEIGHTS[self.profile])[0]
            k = fn()
            if fn == self.searchcmd:
                self.search_done = True
            if k in ("u", "uu", "2u", "U", "u<C-r>"):
                self.undone = True
                self.undoable = max(0, self.undoable - 1)
            if any(t in k for t in ("G", "gg", "/", "?", "n", "N", "*", "#", "`", "'", "%", "{", "}")):
                self.jumped = True
            cmds.append(k)
        return cmds

    def next_command(self):
        return self.sequence(1, reset=False)[0]

    def motion_cmd(self):
        m = self.motion()
        self.note_motion(m)
        return m


OPTION_POOL = [["autoindent"], ["shiftwidth=2"], ["shiftwidth=4", "expandtab"], ["tabstop=4"], ["softtabstop=4", "expandtab"], ["ignorecase"], ["ignorecase", "smartcase"],
               ["nowrapscan"], ["virtualedit=onemore"], ["virtualedit=all"], ["selection=exclusive"], ["whichwrap=b,s,h,l"], ["nostartofline"], ["tildeop"], ["nojoinspaces"],
               ["nrformats="], ["nrformats=alpha"], ["backspace="], ["textwidth=20"], ["iskeyword+=-"], ["shiftround", "shiftwidth=4"], ["gdefault"], ["smartindent"],
               ["matchpairs+=<:>"], ["virtualedit=block"], ["nomagic"]]


TRACKED = ("marks", "regs", "csearch", "search", "search_done", "subst", "changed", "inserted", "visualdone", "undone", "jumped", "undoable")


def run_batch(cases):
    """Run cases through real Vim (harness/gen.py); returns {id: result}."""
    import tempfile
    from concurrent.futures import ThreadPoolExecutor
    sys.path.insert(0, os.path.join(build.ROOT, "harness"))
    import gen as hgen
    vim = hgen.default_vim()
    out = {}
    with tempfile.TemporaryDirectory() as tmpdir, ThreadPoolExecutor(os.cpu_count() or 4) as pool:
        for case, res in pool.map(lambda c: hgen.run_case(c, vim, tmpdir), cases):
            out[case["id"]] = res
    return out


def result_failed(res):
    if "state" not in res:
        return True
    st = res["state"]
    return bool(st.get("aborted") or st.get("error") or st.get("beep"))


def generate(seed, count, profile, minlen, maxlen, checkpoints, with_options, keep_fail, tries=3, log=None):
    """Grow every case one command at a time, asking Vim after each step
    whether the new command worked.  A command that fails is replaced by
    another random one (up to `tries` proposals); when all fail, the case
    either ends there with the failing command as a deliberate failure
    (`keep_fail` of the cases at most) or simply skips that step."""
    master = random.Random("%s:%s" % (profile, seed))
    items = []
    for i in range(count):
        rng = random.Random("%s:%s:%d" % (profile, seed, i))
        g = Gen(rng, profile)
        before = g.buffer()
        g.sequence(0)  # reset the tracked state
        case = {"id": "%s-s%s-%05d" % (profile, seed, i), "before": before, "keys": "",
                "tags": ["random", profile] + (["checkpoint"] if checkpoints else [])}
        if with_options and rng.random() < with_options:
            case["options"] = rng.choice(OPTION_POOL)
            case["tags"].append("option")
        items.append({"g": g, "case": case, "cmds": [], "len": rng.randint(minlen, maxlen), "done": False,
                      "may_fail": master.random() < keep_fail})
    sep = "<CP>" if checkpoints else ""
    for step in range(maxlen):
        pending = [it for it in items if not it["done"] and step < it["len"]]
        for attempt in range(tries):
            if not pending:
                break
            probes = []
            for it in pending:
                g = it["g"]
                it["saved"] = {k: (set(getattr(g, k)) if isinstance(getattr(g, k), set) else getattr(g, k)) for k in TRACKED}
                it["cand"] = g.next_command()
                probes.append(dict(it["case"], keys=sep.join(it["cmds"] + [it["cand"]])))
            res = run_batch(probes)
            still = []
            for it in pending:
                r = res[it["case"]["id"]]
                bad = result_failed(r)
                unusable = "state" not in r or r["state"].get("aborted")
                if not bad:
                    it["cmds"].append(it["cand"])
                elif it["may_fail"] and not unusable and len(it["cmds"]) >= 1:
                    it["cmds"].append(it["cand"])  # deliberate failure, ends the case
                    it["done"] = True
                else:
                    for k, v in it["saved"].items():
                        setattr(it["g"], k, v)
                    if attempt < tries - 1:
                        still.append(it)
            pending = still
        if log:
            log("step %d: %d cases still growing" % (step + 1, sum(1 for it in items if not it["done"] and step + 1 < it["len"])))
    cases = []
    for it in items:
        if len(it["cmds"]) < min(2, minlen):
            continue
        it["case"]["keys"] = sep.join(it["cmds"])
        cases.append(it["case"])
    return cases


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--seed", type=int, required=True)
    ap.add_argument("--count", type=int, default=1000)
    ap.add_argument("--profile", choices=sorted(Gen.WEIGHTS), default="normal")
    ap.add_argument("--name")
    ap.add_argument("--minlen", type=int, default=2)
    ap.add_argument("--maxlen", type=int, default=6)
    ap.add_argument("--checkpoints", action="store_true", help="put a <CP> checkpoint between the commands")
    ap.add_argument("--options", type=float, default=None, help="fraction of cases that get a random option (default: 0.5 for mixed, else 0)")
    ap.add_argument("--keep-fail", type=float, default=0.12, help="fraction of cases allowed to end in a failing command")
    a = ap.parse_args()
    with_options = a.options if a.options is not None else (0.5 if a.profile == "mixed" else 0.0)
    cases = generate(a.seed, a.count, a.profile, a.minlen, a.maxlen, a.checkpoints, with_options, a.keep_fail,
                     log=lambda m: print("  " + m, file=sys.stderr))
    name = a.name or "random-%s-s%d" % (a.profile, a.seed)
    notes = "randgen.py --seed %d --count %d --profile %s --minlen %d --maxlen %d%s%s --keep-fail %s" % (
        a.seed, a.count, a.profile, a.minlen, a.maxlen, " --checkpoints" if a.checkpoints else "",
        " --options %s" % a.options if a.options is not None else "", a.keep_fail)
    build.finish(name, "random", cases, {c["id"] for c in cases}, notes, verbose=True)


if __name__ == "__main__":
    main()
