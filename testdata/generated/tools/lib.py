"""Helpers shared by the suite modules in tools/suites/ (see build.py)."""
import re

M = "‸"

_NAMES = {
    " ": "sp", "$": "dollar", "^": "caret", "0": "0", "|": "bar", "%": "pct", "(": "lpar", ")": "rpar",
    "{": "lbrace", "}": "rbrace", "[": "lbrk", "]": "rbrk", "<": "lt", ">": "gt", "'": "apos",
    "`": "tick", '"': "quote", "/": "slash", "?": "qm", "*": "star", "#": "hash", ";": "semi",
    ",": "comma", ".": "dot", ":": "colon", "~": "tilde", "!": "bang", "=": "eq", "+": "plus",
    "-": "minus", "_": "under", "&": "amp", "@": "at", "\\": "bslash",
}


def slug(keys, maxlen=40):
    """Readable ASCII slug for a key sequence (used inside ids):
    'd2aw' -> 'd2aw', 'ci(' -> 'ci.lpar', '<C-v>jd' -> 'cv.jd'."""
    out, run = [], ""
    for tok in re.findall(r"<[A-Za-z][-A-Za-z0-9]*>|.", keys):
        if len(tok) == 1 and tok.isascii() and tok.isalnum():
            run += tok
            continue
        if run:
            out.append(run)
            run = ""
        if len(tok) > 1:
            out.append(tok[1:-1].replace("-", "").lower())
        else:
            out.append(_NAMES.get(tok, "u%x" % ord(tok)))
    if run:
        out.append(run)
    return ".".join(out)[:maxlen]


def place(lines, l, c):
    """Return a copy of `lines` with the cursor marker before character c (0-based) of line l (0-based)."""
    out = list(lines)
    out[l] = out[l][:c] + M + out[l][c:]
    return out


def allpos(lines):
    """Every valid Normal-mode cursor position as (line, col), both 0-based."""
    for l, line in enumerate(lines):
        if not line:
            yield l, 0
        for c in range(len(line)):
            yield l, c


def somepos(lines, step=2):
    """A thinned-out allpos(): first, last and every `step`-th character of each line."""
    for l, line in enumerate(lines):
        if not line:
            yield l, 0
            continue
        cols = sorted(set(list(range(0, len(line), step)) + [len(line) - 1]))
        for c in cols:
            yield l, c


def buf(text):
    """'a\\nb‸c' -> ['a', 'b‸c'] ; convenience for hand-written cases."""
    return text.split("\n")


class Suite:
    """Collects cases.  `c()` adds a strict case (must not fail unless tagged
    expect-fail), `m()` adds a matrix case: a probe at a boundary that may
    legitimately fail; build.py tags those expect-fail from Vim's verdict."""

    def __init__(self, area, tags=()):
        self.area = area
        self.base_tags = list(tags)
        self.cases = []
        self._ids = {}
        self._seen = set()

    def _add(self, cid, before, keys, tags, auto, kw):
        if isinstance(before, str):
            before = before.split("\n")
        sig = (tuple(before), keys, tuple(kw.get("options") or ()), tuple(kw.get("size") or ()),
               repr(kw.get("registers")), repr(kw.get("marks")))
        if sig in self._seen:
            return
        self._seen.add(sig)
        cid = re.sub(r"[^A-Za-z0-9_.-]+", "-", cid).strip("-")
        n = self._ids.get(cid, 0)
        self._ids[cid] = n + 1
        if n:
            cid = "%s-%d" % (cid, n + 1)
            self._ids[cid] = 1
        case = {"id": cid, "before": before, "keys": keys}
        for k in ("options", "size", "registers", "marks"):
            if kw.get(k):
                case[k] = kw[k]
        case["tags"] = self.base_tags + list(tags)
        if auto:
            case["_auto"] = True
        self.cases.append(case)

    def c(self, cid, before, keys, tags=(), **kw):
        self._add(cid, before, keys, tags, False, kw)

    def m(self, cid, before, keys, tags=(), **kw):
        self._add(cid, before, keys, tags, True, kw)

    def fail(self, cid, before, keys, tags=(), **kw):
        self._add(cid, before, keys, list(tags) + ["expect-fail"], False, kw)

    def thin(self, frac):
        """Keep a deterministic pseudo-random fraction of the matrix cases
        (strict cases are always kept)."""
        import zlib
        self.cases = [c for c in self.cases if not c.get("_auto")
                      or zlib.crc32(c["id"].encode()) % 1000 < frac * 1000]

    def matrix(self, prefix, buffers, keylist, tags=(), pos=allpos, **kw):
        """Cross product: named buffers x cursor positions x key sequences."""
        for bname, lines in buffers.items():
            for l, c in pos(lines):
                for keys in keylist:
                    self.m("%s-%s-%s-%d.%d" % (prefix, slug(keys), bname, l + 1, c + 1),
                           place(lines, l, c), keys, tags, **kw)
