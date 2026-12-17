#!/usr/bin/env python3
"""Instrument a Vim test file: wrap :normal / :exe / feedkeys(..,'x') /
assert_beeps / assert_fails / editing Ex commands inside legacy functions with
T_pre()/T_post() calls from tracer.vim.

    rewrite.py SRC.vim DST.vim TRACER.vim
"""
import re
import sys

ADDR = r"(?:\d+|[.$%]|'[a-zA-Z<>\[\]'\"^.(){}]|/(?:\\.|[^/\\])*/|\?(?:\\.|[^?\\])*\?|\\[/?&])?(?:\s*[+-]\d*)*"
RANGE = re.compile(r"\s*" + ADDR + r"(?:\s*[,;]\s*" + ADDR + r")*\s*")
MODS = re.compile(r"(?:sil(?:e|en|ent)?\s+|keepj\w*\s+|keepp\w*\s+|kee\w*\s+|lockm\w*\s+)")


def abbr(full, minlen):
    return [full[:i] for i in range(minlen, len(full) + 1)]


NAMES = set()
for full, m in [("delete", 1), ("move", 1), ("t", 1), ("copy", 2), ("join", 1), ("substitute", 1),
                ("global", 1), ("vglobal", 1), ("sort", 3), ("yank", 1), ("put", 2), ("iput", 2),
                ("retab", 3), ("left", 2), ("right", 2), ("center", 2), ("k", 1), ("mark", 2),
                ("undo", 1), ("redo", 3), ("nohlsearch", 3), ("delmarks", 4), ("normal", 4),
                ("smagic", 2), ("snomagic", 3), ("uniq", 4), ("set", 2), ("setlocal", 4), ("setglobal", 4)]:
    NAMES.update(abbr(full, m))


def ex_candidate(stmt):
    c = stmt.lstrip(": \t")
    while True:
        m = MODS.match(c)
        if not m:
            break
        c = c[m.end():]
    m = RANGE.match(c)
    r, rest = c[:m.end()], c[m.end():]
    if not rest:
        return bool(r.strip())
    if rest[0] in "<>&~*@":
        return True
    m = re.match(r"[a-zA-Z]+", rest)
    if not m:
        return False
    name = m.group(0)
    if name in NAMES:
        # "let"/"call"-like words never get here; guard against assignments
        after = rest[len(name):]
        if re.match(r"\s*(=|\.=|\+=|-=|\()", after) and name not in ("put", "pu", "iput", "ip"):
            return False
        return True
    if re.match(r"s[^a-zA-Z0-9 |\"=(.\[]", rest):
        return True
    return False


def q(s):
    return "'" + s.replace("'", "''") + "'"


def scan_expr(s):
    """Split an :execute argument into its expressions.
    Returns (list_of_expr_strings, rest_after_bar) or None when unsure."""
    args, cur, depth, i, n = [], "", 0, 0, len(s)
    prev_operand = False
    rest = ""
    while i < n:
        ch = s[i]
        if ch in " \t":
            j = i
            while j < n and s[j] in " \t":
                j += 1
            if j >= n:
                break
            nx = s[j]
            if depth == 0 and prev_operand:
                starts = nx in "\"'([{$@" or nx.isalnum() or nx == "_"
                if nx == "&" and not s.startswith("&&", j):
                    starts = True
                m = re.match(r"(isnot|is)\b", s[j:])
                if m:
                    starts = False
                if nx == '"':
                    # string or trailing comment?
                    if find_dq(s, j) < 0:
                        break
                if starts:
                    args.append(cur)
                    cur = ""
                    prev_operand = False
                    i = j
                    continue
            cur += s[i:j]
            i = j
            continue
        if ch == '"':
            e = find_dq(s, i)
            if e < 0:
                if depth == 0:
                    break  # comment
                return None
            cur += s[i:e + 1]
            i = e + 1
            prev_operand = True
            continue
        if ch == "'":
            j = i + 1
            while True:
                k = s.find("'", j)
                if k < 0:
                    return None
                if s.startswith("''", k):
                    j = k + 2
                    continue
                break
            cur += s[i:k + 1]
            i = k + 1
            prev_operand = True
            continue
        if ch in "([{":
            depth += 1
            prev_operand = False
        elif ch in ")]}":
            depth -= 1
            if depth < 0:
                return None
            prev_operand = True
        elif ch == "|" and depth == 0:
            if s.startswith("||", i):
                cur += "||"
                i += 2
                prev_operand = False
                continue
            rest = s[i:]
            break
        elif ch.isalnum() or ch == "_":
            m = re.match(r"\w+", s[i:])
            w = m.group(0)
            cur += w
            i += len(w)
            prev_operand = w not in ("is", "isnot")
            continue
        else:
            prev_operand = False
        cur += ch
        i += 1
    if depth != 0:
        return None
    if cur.strip():
        args.append(cur)
    args = [a.strip() for a in args if a.strip()]
    if not args:
        return None
    return args, rest


def find_dq(s, i):
    j = i + 1
    while j < len(s):
        if s[j] == "\\":
            j += 2
            continue
        if s[j] == '"':
            return j
        j += 1
    return -1


def split_args(s):
    """Split function-call arguments at top-level commas; None when unsure."""
    out, cur, depth, i = [], "", 0, 0
    while i < len(s):
        ch = s[i]
        if ch == '"':
            e = find_dq(s, i)
            if e < 0:
                return None
            cur += s[i:e + 1]
            i = e + 1
            continue
        if ch == "'":
            j = i + 1
            while True:
                k = s.find("'", j)
                if k < 0:
                    return None
                if s.startswith("''", k):
                    j = k + 2
                    continue
                break
            cur += s[i:k + 1]
            i = k + 1
            continue
        if ch in "([{":
            depth += 1
        elif ch in ")]}":
            depth -= 1
            if depth < 0:
                return None
        elif ch == "," and depth == 0:
            out.append(cur.strip())
            cur = ""
            i += 1
            continue
        cur += ch
        i += 1
    if depth != 0:
        return None
    out.append(cur.strip())
    return out


HEREDOC = re.compile(r"=<<\s*(?:(?:trim|eval)\s+)*(\S+)\s*$")
SCRIPT_HEREDOC = re.compile(r"^\s*(?:py\w*|lua|perl|ruby|rub|mz\w*|tcl)\s*<<\s*(?:trim\s+)?(\S*)\s*$")
FUNC_START = re.compile(r"^\s*(fu|fun|func|funct|functi|functio|function)!?\s+[\w:<>#.]+\s*\(")
DEF_START = re.compile(r"^\s*(export\s+)?def!?\s+[\w:<>#.]+\s*\(")
FUNC_END = re.compile(r"^\s*(endf|endfu|endfun|endfunc|endfunct|endfuncti|endfunctio|endfunction)\b")
DEF_END = re.compile(r"^\s*enddef\b")
TEXTBLOCK = re.compile(r"^\s*:?(?:[\d.,$%+\-]|'[a-z<>])*(a|append|i|insert|c|change)!?\s*$")


def rewrite(src_lines, tracer):
    out = []
    i, n = 0, len(src_lines)
    stack = []  # 'func' / 'def'
    first = True
    while i < n:
        line = src_lines[i]
        # collect logical line
        j = i + 1
        phys = [line]
        while j < n and re.match(r'^\s*(\\|"\\ )', src_lines[j]):
            phys.append(src_lines[j])
            j += 1
        logical = line
        for p in phys[1:]:
            ps = p.lstrip()
            if ps.startswith("\\"):
                logical += ps[1:]
        lnum = i + 1
        stripped = logical.strip()

        def emit_plain():
            out.extend(phys)

        m = HEREDOC.search(logical) if not stripped.startswith('"') else None
        m2 = SCRIPT_HEREDOC.match(logical)
        if m or m2:
            marker = (m or m2).group(1) or "."
            emit_plain()
            while j < n and src_lines[j].strip() != marker:
                out.append(src_lines[j])
                j += 1
            if j < n:
                out.append(src_lines[j])
                j += 1
            i = j
            continue
        if FUNC_START.match(logical):
            stack.append("func")
            emit_plain()
            i = j
            continue
        if DEF_START.match(logical):
            stack.append("def")
            emit_plain()
            i = j
            continue
        if stack and stack[-1] == "func" and FUNC_END.match(logical):
            stack.pop()
            emit_plain()
            i = j
            continue
        if stack and stack[-1] == "def" and DEF_END.match(logical):
            stack.pop()
            emit_plain()
            i = j
            continue
        if not stack or stack[-1] != "func" or not stripped or stripped.startswith('"'):
            emit_plain()
            i = j
            continue
        if TEXTBLOCK.match(logical):
            emit_plain()
            while j < n and src_lines[j].strip() != ".":
                out.append(src_lines[j])
                j += 1
            if j < n:
                out.append(src_lines[j])
                j += 1
            i = j
            continue

        ind = re.match(r"\s*", logical).group(0)
        stmt = stripped.lstrip(": \t")
        done = False
        mm = re.match(r"norm(?:a|al)?!?\s+\S", stmt)
        if mm:
            out.append(f"{ind}call T_pre({lnum}, 'normal', {q(stmt)})")
            out.append(logical)
            out.append(f"{ind}call T_post()")
            done = True
        if not done:
            mm = re.match(r"(exe|exec|execu|execut|execute)\s+(.*)$", stmt)
            if mm:
                r = scan_expr(mm.group(2))
                if r:
                    args, rest = r
                    expr = args[0] if len(args) == 1 else " .. ' ' .. ".join("(" + a + ")" for a in args)
                    out.append(f"{ind}let g:T_x = {expr}")
                    out.append(f"{ind}call T_pre({lnum}, 'exe', g:T_x)")
                    out.append(f"{ind}exe g:T_x {rest}".rstrip())
                    out.append(f"{ind}call T_post()")
                    done = True
        if not done:
            mm = re.match(r"(?:call|eval)\s+feedkeys\((.*)\)\s*$", stmt)
            if mm:
                a = split_args(mm.group(1))
                if a and len(a) == 2 and re.fullmatch(r"""(['"])[a-zA-Z]*x[a-zA-Z]*\1""", a[1]) \
                        and "i" not in a[1] and "!" not in a[1]:
                    out.append(f"{ind}let g:T_x = {a[0]}")
                    out.append(f"{ind}call T_pre({lnum}, 'feedkeys', g:T_x)")
                    out.append(f"{ind}call feedkeys(g:T_x, {a[1]})")
                    out.append(f"{ind}call T_post()")
                    done = True
        if not done:
            mm = re.match(r"call\s+assert_(beeps|fails|nobeep)\((.*)\)\s*$", stmt)
            if mm:
                a = split_args(mm.group(2))
                if a and a[0]:
                    out.append(f"{ind}call T_pre({lnum}, '{mm.group(1)}', {a[0]})")
                    out.append(logical)
                    out.append(f"{ind}call T_post()")
                    done = True
        if not done and ex_candidate(stmt):
            out.append(f"{ind}call T_pre({lnum}, 'ex', {q(stmt)})")
            out.append(logical)
            out.append(f"{ind}call T_post()")
            done = True
        if not done:
            emit_plain()
        i = j
    return out


def main():
    src, dst, tracer = sys.argv[1:4]
    with open(src, encoding="utf-8", errors="surrogateescape", newline="") as f:
        lines = f.read().split("\n")
    head = next((l.strip() for l in lines if l.strip() and not l.strip().startswith('"')), "")
    if re.match(r"vim9script\b", head):
        body = lines  # not instrumented
    else:
        body = [f"source {tracer}"] + rewrite(lines, tracer)
    with open(dst, "w", encoding="utf-8", errors="surrogateescape", newline="") as f:
        f.write("\n".join(body))


if __name__ == "__main__":
    main()
