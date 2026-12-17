#!/usr/bin/env python3
"""Turn step traces (run_trace.py) into verified input cases.

    convert.py test_normal [test_visual ...]

For every traced step it searches for the shortest key sequence (the step
alone, or the step preceded by the steps before it in the same test function)
that, replayed from the format's baseline through the oracle (real Vim via
harness/gen.py), reproduces the buffer text, cursor and mode that the step had
inside Vim's own test run.  Only such verified cases are written to
testdata/vim-tests/<suite>.in.jsonl; then gen.py is run to produce the gold.
"""
import json
import os
import re
import subprocess
import sys
import tempfile
from collections import Counter
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
OUTDIR = os.path.dirname(HERE)
ROOT = os.path.dirname(os.path.dirname(OUTDIR))
sys.path.insert(0, os.path.join(ROOT, "harness"))
import gen  # noqa: E402


class _FastSubprocess:
    """gen.run_case with a short timeout: while searching, a hanging candidate must fail fast."""

    def __getattr__(self, name):
        return getattr(subprocess, name)

    def run(self, *a, **kw):
        kw["timeout"] = 6
        return subprocess.run(*a, **kw)


gen.subprocess = _FastSubprocess()

TRACE = os.path.join(HERE, "work", "trace")
VIM = gen.default_vim()
MARK = "‸"
PROBE = "<C-\\><C-n>:let @z = printf('PROBE %d %d %d', winnr('$'), tabpagenr('$'), bufnr('$'))<CR>"

IGNORE_OPTS = set("""ttytype completeopt thesaurus complete dictionary viminfofile viminfo packpath runtimepath maxmemtot maxmem shell updatecount showmode
swapfile fileformats modified laststatus showtabline cmdheight ruler showcmd statusline tabline buflisted
bufhidden helpfile history undofile undodir backup backupcopy backupdir backupext backupskip writebackup
directory updatetime timeout timeoutlen ttimeout ttimeoutlen belloff visualbell errorbells more lines columns
title titlestring titleold icon iconstring readonly fileencoding fileencodings bomb endofline fixendofline
endoffile eventignore shortmess report verbose verbosefile lazyredraw redrawtime hlsearch cursorline
cursorcolumn cursorlineopt colorcolumn syntax filetype synmaxcol background highlight term ttyfast guicursor
shellslash shellcmdflag shellpipe shellquote shellredir shelltemp shellxquote shellxescape makeprg grepprg
grepformat errorformat path tags cdpath wildignore suffixes messagesopt pastetoggle printoptions langmenu
helplang keywordprg cedit debug modelines modeline secure exrc autowrite autowriteall hidden confirm
switchbuf winheight winminheight winwidth winminwidth equalalways splitbelow splitright textmode fileformat
window helpheight previewheight cmdwinheight wildmenu wildmode wildoptions wildchar wildcharm suffixesadd
define include tagstack tagbsearch taglength tagrelative tagcase autoread autochdir browsedir bioskey
conskey esckeys guioptions guifont guipty mousehide mousemodel mousetime mouse ttymouse scrolljump
terminalscroll termguicolors t_Co shelltype loadplugins maxfuncdepth maxmempattern maxmapdepth
regexpengine winfixheight winfixwidth winfixbuf fsync swapsync shada viewdir viewoptions sessionoptions
insertmode_ignored cscopequickfix cscopetag pumheight pumwidth pumborder previewpopup completepopup
ambiwidth_ignored imdisable osctimeoutlen termwinsize termwinkey termwinscroll autoshelldir
smoothscroll_ignored cmdwinheight_ignored fillchars_ignored""".split())

# options that put a step out of scope
REJECT_OPTS = set("""compatible cpoptions rightleft rightleftcmd revins arabic arabicshape hkmap hkmapp
foldexpr foldtext foldcolumn
diff spell spelllang spellfile scrollbind cursorbind conceallevel concealcursor encoding operatorfunc
formatexpr indentexpr includeexpr formatprg equalprg keymap langmap insertmode key cryptmethod
completefunc omnifunc thesaurusfunc tagfunc findfunc quickfixtextfunc imactivatefunc imstatusfunc
charconvert patchexpr diffexpr balloonexpr printexpr termencoding lispwords_ignored binary
clipboard paste allowrevins altkeymap fkmap lisp_ignored previewwindow guitablabel""".split())

def _abbr(spec):
    """'wri[te]' -> regex matching wri, writ, write"""
    m = re.match(r"([^\[]+)(?:\[(.*)\])?$", spec)
    head, tail = m.group(1), m.group(2) or ""
    rx = ""
    for ch in reversed(tail):
        rx = "(?:" + re.escape(ch) + rx + ")?"
    return re.escape(head) + rx


BAD_CMDS = """cal[l] let ec[ho] echon echom[sg] echoe[rr] echoh[l] echoc[onsole] exe[cute] ev[al] if for wh[ile]
try fu[nction] def au[tocmd] aug[roup] do[autocmd] map nm[ap] vm[ap] xm[ap] om[ap] im[ap] cm[ap] smap lm[ap]
tma[p] no[remap] nn[oremap] vn[oremap] xn[oremap] ono[remap] ino[remap] cno[remap] snor[emap] unm[ap]
nun[map] vu[nmap] iu[nmap] mapc[lear] ab[breviate] ia[bbrev] ca[bbrev] inorea[bbrev] una[bbreviate]
new vne[w] sp[lit] vs[plit] tabnew tabe[dit] tabn[ext] tabc[lose] tabo[nly] tab e[dit] ene[w] w[rite] wq
wa[ll] x[it] xa[ll] r[ead] so[urce] ru[ntime] lua py[thon] py3 python3 pyx pe[rl] rub[y] winc[md]
bw[ipeout] bd[elete] bn[ext] bp[revious] b[uffer] buffers ls files windo bufdo tabdo clo[se] on[ly] q[uit]
qa[ll] cq[uit] cd lcd tcd chd[ir] h[elp] ter[minal] mak[e] gr[ep] vim[grep] cex[pr] cope[n] lop[en]
difft[his] diffo[ff] diffu[pdate] diffg[et] diffpu[t] fo[ld] foldo[pen] foldc[lose] foldd[oopen]
sy[ntax] hi[ghlight] mat[ch] sig[n] me[nu] com[mand] delc[ommand] delf[unction] unl[et] redi[r] sh[ell]
st[op] sus[pend] mes[sages] f[ile] sav[eas] up[date] ar[gs] ped[it] pta[g] ta[g] cs[cope] popu[p] prof[ile]
deb[ug] breaka[dd] lan[guage] ve[rsion] fini[sh] cons[t] var pa[ckadd] scr[iptnames] filet[ype] loadk[eymap]
mkv[iew] mks[ession] mk[exrc] rec[over] pre[serve] wn[ext] wv[iminfo] rv[iminfo] ol[dfiles] bro[wse]
his[tory] i[nsert] a[ppend] c[hange] ex vi[sual] vie[w] go[to] sl[eep] dig[raphs] ha[rdcopy] opt[ions]
star[tinsert] stopi[nsert] th[row] retu[rn] cat[ch] wund[o] rund[o] undol[ist] changes ju[mps] marks
reg[isters] di[splay] ps[earch] il[ist] dl[ist] ij[ump] dj[ump] is[earch] ds[earch] checkp[ath] cw[indow]
ld[o] cdo cfdo sn[ext] n[ext] N[ext] prev[ious] fir[st] la[st] rew[ind] sv[iew] sf[ind] fin[d] dr[op] sb[uffer]
sba[ll] ba[ll] unh[ide] hid[e] res[ize] vert[ical] lefta[bove] abo[veleft] rightb[elow] bel[owright]
to[pleft] bo[tright] noa[utocmd] sandbox verb[ose] conf[irm] unsil[ent] keepa[lt] noswap[file] legacy
vim9[cmd] filter debugg[reedy] intro uns[ilent] pw[d] nme[nu] am[enu] tm[enu] emenu packl[oadall]
helpt[ags] helpg[rep] ptj[ump] tj[ump] ts[elect] tags pc[lose] ppop wincmd all redr[aw] redraws[tatus]
ev[al] ec ene dep[rofile] luado pydo perldo rubydo tcl mz[scheme] defc[ompile] disa[ssemble] cb[uffer]
cgetb[uffer] cadde[xpr] lex[pr] caddb[uffer] l[ist] nu[mber] p[rint] P[rint] z ha # = bm[odified]
syn synti[me] ownsyntax nb[key] pro[mptfind] promptr[epl] sim[alt] gu[i] gv[im] cabc[lear] comc[lear]
exu[sage] vie viu[sage] delm_ignored wi[nsize] winp[os] ha""".split()
BAD_EX = "|".join(sorted({_abbr(c) for c in BAD_CMDS if not c.endswith("_ignored")}, key=len, reverse=True))
_ADDR = r"(?:\d+|[.$%]|'[a-zA-Z<>\[\]'\"^.(){}]|/(?:\\.|[^/\\])*/|\?(?:\\.|[^?\\])*\?|\\[/?&])?(?:\s*[+-]\d*)*"
_RANGE = _ADDR + r"(?:\s*[,;]\s*" + _ADDR + r")*\s*"
BAD_KEYS = re.compile(
    r"<C-r>=|<C-\\>e|<C-z>|"
    r":[ :]*(?:sil(?:e|en|ent)?!?\s+)*" + _RANGE + r"(?:(?:" + BAD_EX + r")(?![a-zA-Z])|!)|"
    r":[^<]*[\s|/](?:call|let|exe|execute|echo|echom|echomsg|source|redir)!?\s|"
    r":(?:g|v|global|vglobal)!?(.)(?:(?!\1).)*\1\s*(?:" + BAD_EX + r")(?![a-zA-Z])|"
    r"\\=|<Cmd>|<Plug>|<SID>|<ScriptCmd>|"
    r"q[:/?]|Z[ZQ]|g[fFx]|<F\d+>|<S-F\d+>|<C-F\d+>|"
    r"\d{6,}|"
    r'"[+*~]|<C-r>(?:<C-[rop]>)?[+*~]|clipm|clipb|:[^<]*\s[+*](?:<CR>|\s)')   # clipboard registers                                # huge counts: stress tests, minutes of CPU


def fmt_opt(name, val, base):
    b = base.get(name)
    if isinstance(b, str):
        v = str(val)
        v = re.sub(r'([\\ |"\t])', r"\\\1", v)
        return f"{name}={v}"
    # number or boolean: booleans are 0/1 in the dump; tell them apart by name
    if name in BOOL_OPTS:
        return name if val else "no" + name
    return f"{name}={val}"


BOOL_OPTS = set()


def load_bool_opts():
    out = subprocess.run([VIM, "-u", "NONE", "-i", "NONE", "-N", "-n", "--not-a-term", "-es",
                          "-c", "set all", "-c", "qall!"], capture_output=True, text=True,
                         env=dict(os.environ, VIMRUNTIME=os.path.join(ROOT, "vim-src", "runtime")))
    path = os.path.join(os.environ.get("VT_WORK", "/tmp/vt-work"), "boolopts.txt")
    if not os.path.exists(path):
        script = os.path.join(os.path.dirname(path), "boolopts.vim")
        with open(script, "w") as f:
            f.write("let l = []\nfor n in getcompletion('', 'option')\n"
                    "  if n !~# '^t_' && n !=# 'all' && n !=# 'termcap'\n"
                    "    try\n      if getoptinfo is 0 | endif\n    catch\n    endtry\n"
                    "    try\n      exe 'let x = type(&' .. n .. ')'\n"
                    "      if x == v:t_number && execute('set ' .. n .. '?') =~# '^\\n\\s*\\(no\\)\\=' .. n .. '\\s*$'\n"
                    "        call add(l, n)\n      endif\n    catch\n    endtry\n  endif\nendfor\n"
                    f"call writefile(l, '{path}')\nqall!\n")
        subprocess.run([VIM, "-u", "NONE", "-i", "NONE", "-N", "-n", "--not-a-term", "-S", script],
                       stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                       env=dict(os.environ, VIMRUNTIME=os.path.join(ROOT, "vim-src", "runtime")), timeout=30)
    with open(path) as f:
        BOOL_OPTS.update(l.strip() for l in f if l.strip())


def clean_opts(opts, size, keys=""):
    """-> (dict of relevant options, reject_reason or None)"""
    out = {}
    for k, v in opts.items():
        if k in IGNORE_OPTS:
            continue
        if k == "buftype":
            if v in ("nofile", "nowrite", "acwrite", ""):
                continue
            return None, "buftype=" + str(v)
        if k in ("foldenable", "foldmethod", "foldlevel", "foldnestmax", "foldminlines", "foldmarker",
                 "foldopen", "foldclose", "foldlevelstart", "foldignore"):
            continue  # steps with actual folds are rejected through the "folds" flag
        if k == "listchars" and not opts.get("list"):
            continue
        if k == "scroll":
            continue
        if k == "cpoptions" and set(v) == set("aABceFsz"):
            continue
        if k in REJECT_OPTS:
            return None, "option " + k
        out[k] = v
    return out, None


def opt_list(opts, raw_opts, keys, base):
    lst = [fmt_opt(k, v, base) for k, v in sorted(opts.items())]
    if "scroll" in raw_opts and re.search(r"<C-[du]>", keys):
        lst.append(f"scroll={raw_opts['scroll']}")
    return lst


def start_ok(pre):
    if pre.get("mode") != "n":
        return "mode " + str(pre.get("mode"))
    if "lines" not in pre:
        return "buffer too big"
    if pre.get("folds"):
        return "folds"
    lines = pre["lines"]
    if any(not isinstance(l, str) for l in lines):
        return "bad line"
    if any(MARK in l or "\n" in l or "\ufffd" in l or "\x00" in l for l in lines):
        return "special chars in buffer"
    if sum(len(l) for l in lines) > 20000:
        return "buffer too big"
    l, col, off, _ = pre["cur"]
    line = lines[l - 1]
    blen = len(line.encode("utf-8"))
    if off != 0:
        return "cursor coladd"
    if col > max(blen, 1):
        return "cursor past end"
    return None


def before_of(pre):
    lines = list(pre["lines"])
    l, col, _, ccol = pre["cur"]
    line = lines[l - 1]
    b = line.encode("utf-8")
    lines[l - 1] = b[:col - 1].decode("utf-8", "replace") + MARK + b[col - 1:].decode("utf-8", "replace")
    return lines


class Suite:
    def __init__(self, stem):
        self.stem = stem
        self.base = json.load(open(os.path.join(os.environ.get("VT_WORK", "/tmp/vt-work"), "baseline.json")))
        self.recs = []
        path = os.path.join(TRACE, stem + ".jsonl")
        with open(path, "rb") as f:
            for raw in f:
                try:
                    self.recs.append(json.loads(raw.decode("utf-8")))
                except (ValueError, UnicodeDecodeError):
                    pass
        self.failed = set()
        self.msg = ""
        mp = os.path.join(TRACE, stem + ".messages")
        if os.path.exists(mp):
            self.msg = open(mp, encoding="utf-8", errors="replace").read()
            self.failed = set(re.findall(r"(?:Found errors in|Caught exception in) (Test_\w+)", self.msg))
        self.tmp = tempfile.mkdtemp(prefix="vtconv")
        self.stats = Counter()
        self.drops = []
        self.timeouts = []
        self.n = 0

    def oracle(self, before, keys, options, size, regs=None, marks=None):
        self.n += 1
        case = {"id": f"t{self.n}", "before": before, "keys": keys, "options": options, "size": size}
        if regs:
            case["registers"] = regs
        if marks:
            case["marks"] = marks
        _, res = gen.run_case(case, VIM, self.tmp)
        if "harness_error" not in res and ("state" not in res or "after" not in res):
            res = {"harness_error": "no state recorded"}
        if res.get("harness_error") == "vim timed out":
            self.timeouts.append(keys)
        return res

    @staticmethod
    def probe_val(res):
        return res["state"].get("registers", {}).get("z", {}).get("text", [""])[0]

    def chains(self):
        chains, cur = [], []
        prev = None
        for r in self.recs:
            fn = r["func"].rstrip("()")
            r["fn"] = fn
            ok = True
            if fn in self.failed or not fn:
                ok = False
            r["copts"], r["optreject"] = clean_opts(r["pre"]["opts"], r["pre"]["size"])
            r["popts"], pr = clean_opts(r["post"]["opts"], r["post"]["size"])
            usable = ok and r["keys"] is not None and r["optreject"] is None and pr is None \
                and not r.get("nested") and "lines" in r["post"] and "lines" in r["pre"] \
                and r["pre"]["wins"] == r["post"]["wins"] and r["pre"]["tabs"] == r["post"]["tabs"] \
                and not r["pre"].get("folds") and not r["post"].get("folds") \
                and r["pre"]["buf"] == r["post"]["buf"] \
                and not BAD_KEYS.search(r["keys"]) \
                and not ("keywordprg" in r["pre"]["opts"] and "K" in r["keys"])
            if not usable:
                if ok:
                    why = ("unconvertible keys" if r["keys"] is None else
                           r["optreject"] or pr or
                           ("out-of-scope keys" if r["keys"] is not None and BAD_KEYS.search(r["keys"]) else
                            "windows/folds/big buffer"))
                    self.stats["skip: " + why.split("=")[0]] += 1
                else:
                    self.stats["skip: test function failed here"] += 1
                if cur:
                    chains.append(cur)
                cur, prev = [], None
                continue
            linked = False
            if prev is not None and prev["fn"] == fn and prev["run"] == r["run"]:
                a, b = prev["post"], r["pre"]
                linked = (a["buf"] == b["buf"] and a["tick"] == b["tick"]
                          and a["mode"] == b["mode"] and prev["popts"] == r["copts"]
                          and a["size"] == b["size"] and a.get("opts", {}).get("scroll") == b.get("opts", {}).get("scroll"))
                r["premove"] = ""
                if linked and a["cur"] != b["cur"]:
                    # the test moved the cursor with cursor()/setpos()/search(); emulate with keys
                    if a["mode"] == "n" and b["cur"][2] == 0 and start_ok(b) is None:
                        n = b["cur"][3] - 1
                        r["premove"] = f"{b['cur'][0]}G0" + (f"{n}l" if n > 0 else "")
                    else:
                        linked = False
            if not linked:
                if cur:
                    chains.append(cur)
                cur = []
            cur.append(r)
            prev = r
        if cur:
            chains.append(cur)
        return chains

    def presets(self, pre, keys):
        """Candidate (registers, marks) presets, smallest first; [] when nothing to preset."""
        regs = dict(pre.get("regs") or {})
        if '"' in regs and "0" in regs and regs['"'] != regs["0"]:
            del regs["0"]  # presetting '"' also writes register 0
        for k in list(regs):
            if any((not isinstance(t, str)) or "�" in t or "\n" in t or "\x00" in t for t in regs[k]["text"]):
                del regs[k]
        nlines = len(pre["lines"])
        marks = {}
        for k, v in (pre.get("marks") or {}).items():
            if 1 <= v[0] <= nlines and 1 <= v[1] <= max(1, len(pre["lines"][v[0] - 1])):
                marks[k] = v
        if not regs and not marks:
            return []
        ref = set(re.findall(r'(?:"|<C-r>(?:<C-[rop]>)?|@)([a-z0-9/"-])', keys))
        ref |= {c.lower() for c in re.findall(r'(?:"|@)([A-Z])', keys)}
        ref |= set(re.findall(r":[^<]*?\s([a-z0-9-])(?=\s|<CR>)", keys))
        ref |= {'"', "/"}
        sub_r = {k: v for k, v in regs.items() if k in ref}
        mref = set(re.findall(r"['`]([a-z'<>\[\]])", keys))
        if "gv" in keys or "*" in keys:
            mref |= {"<", ">"}
        sub_m = {k: v for k, v in marks.items() if k in mref}
        cands = []
        for c in ((sub_r, {}), (sub_r, sub_m), (regs, marks)):
            if (c[0] or c[1]) and c not in cands:
                cands.append(c)
        return cands

    def do_chain(self, chain):
        out = []
        esc = [None] * len(chain)

        def K(j, first=False):
            return ("" if first else chain[j].get("premove", "")) + chain[j]["keys"] + ("<Esc>" if esc[j] else "")

        for i, r in enumerate(chain):
            if r["typ"] == "set":
                esc[i] = False
                continue
            post = r["post"]
            want_cur = [post["cur"][0], post["cur"][3]]
            want_mode = post["mode"]
            tm = {"\x16": "b", "\x13": "B"}.get(want_mode[:1], want_mode[:1])
            starts = [s for s in range(i, max(-1, i - 7), -1)]
            if 0 not in starts:
                starts.append(0)
            accepted = None
            last = None
            why = "no start state"

            def attempt(s, regs, marks):
                """-> (reason or None, keys, opts, state)"""
                nonlocal last
                pre = chain[s]["pre"]
                before = before_of(pre)
                size = pre["size"]

                def run():
                    keys = "".join(K(j, j == s) for j in range(s, i + 1))
                    opts = opt_list(chain[s]["copts"], pre["opts"], keys, self.base)
                    return keys, opts, self.oracle(before, keys, opts, size, regs, marks)

                keys, opts, res = run()
                if "harness_error" in res:
                    return "oracle: " + res["harness_error"][:40], keys, opts, None
                st = res["state"]
                if esc[i] is None and not st.get("aborted"):
                    m = st["mode"]
                    if m == "n" or m[0] in "vVbsSB":
                        esc[i] = False
                    else:
                        esc[i] = True
                        keys, opts, res = run()
                        if "harness_error" in res:
                            return "oracle: " + res["harness_error"][:40], keys, opts, None
                        st = res["state"]
                text = [l.replace(MARK, "") for l in res["after"]]
                last = {"keys": keys, "opts": opts, "after": res["after"], "mode": st["mode"],
                        "aborted": st.get("aborted"), "error": st.get("error")}
                if text != post["lines"]:
                    return "text differs from test", keys, opts, st
                if st["cursor"] != want_cur:
                    return "cursor differs from test", keys, opts, st
                if st["mode"][:1] != tm:
                    return "mode differs from test", keys, opts, st
                if st.get("aborted") and not r["xfail"]:
                    return "last command fails although the test does not expect it", keys, opts, st
                if r["xfail"] and not (st.get("aborted") or st.get("beep") or st.get("error")):
                    return "test expects a failure, oracle shows none", keys, opts, st
                if not st.get("aborted"):
                    # probe: still one window, one tab, same buffers?
                    pres = self.oracle(before, keys + PROBE, opts, size, regs, marks)
                    if "harness_error" in pres or self.probe_val(pres) != self.probe_base:
                        return "leaves single window/buffer", keys, opts, st
                reg = st.get("registers", {}).get(":", {}).get("text", [""])[0]
                if re.match(r"[^a-zA-Z]*!", reg) or re.match(r"[^a-zA-Z]*(r|w|e|so)\b", reg):
                    return "shell/file command", keys, opts, st
                return None, keys, opts, st

            for s in starts:
                pre = chain[s]["pre"]
                bad = start_ok(pre)
                if bad:
                    if why == "no start state":
                        why = "start: " + bad
                    continue
                w, keys, opts, st = attempt(s, None, None)
                regs = marks = None
                if s == i and w is not None and w.split()[0] in ("text", "cursor", "mode", "last", "test"):
                    allkeys = "".join(K(j, j == s) for j in range(s, i + 1))
                    for cr, cm in self.presets(pre, allkeys):
                        w2, keys2, opts2, st2 = attempt(s, cr, cm)
                        if w2 is None:
                            w, keys, opts, st, regs, marks = None, keys2, opts2, st2, cr, cm
                            break
                if w is None:
                    accepted = (s, keys, opts, before_of(pre), pre["size"], st, regs, marks)
                    break
                why = w
            if esc[i] is None:
                esc[i] = False
            if accepted is None:
                self.stats["drop: " + why] += 1
                self.drops.append({"why": why, "fn": r["fn"], "lnum": r["lnum"], "keys": r["keys"],
                                   "pre": r["pre"].get("lines"), "precur": r["pre"]["cur"],
                                   "want": post.get("lines"), "wantcur": want_cur, "got": last})
                continue
            s, keys, opts, before, size, st, regs, marks = accepted
            case = {"before": before, "keys": keys}
            if opts:
                case["options"] = opts
            case["size"] = size
            if regs:
                case["registers"] = regs
            if marks:
                case["marks"] = marks
            case["source"] = f"{self.stem}.vim:{r['fn']}"
            area = self.stem[5:]
            tags = [area, "ex-command" if r["typ"] == "ex" else "normal-keys"]
            if s < i:
                tags.append("multi-step")
                if any(chain[j].get("premove") for j in range(s + 1, i + 1)):
                    tags.append("synthetic-cursor-move")
            failing = st.get("aborted") or st.get("beep") or st.get("error")
            if failing:
                tags.append("expect-fail")
                if not r["xfail"]:
                    tags.append("incidental-beep-or-error")
            if st["mode"] != "n":
                tags.append("ends-in-visual")
            if opts:
                tags.append("options")
            if regs:
                tags.append("preset-registers")
            if marks:
                tags.append("preset-marks")
            if any(ord(c) > 127 for c in keys + "".join(before).replace(MARK, "")):
                tags.append("multibyte")
            case["tags"] = tags
            case["vim_test_expect"] = post["lines"]
            case["vim_test_cursor"] = want_cur
            case["vim_test_lines"] = [chain[j]["lnum"] for j in range(s, i + 1)]
            case["_fn"], case["_lnum"] = r["fn"], r["lnum"]
            out.append(case)
        return out

    def run(self):
        chains = self.chains()
        res = self.oracle([MARK], PROBE, [], [23, 80])
        self.probe_base = self.probe_val(res)
        assert self.probe_base.startswith("PROBE 1 1"), res
        with ThreadPoolExecutor(48) as pool:
            results = list(pool.map(self.do_chain, chains))
        cases, seen, ids = [], set(), Counter()
        for lst in results:
            for c in lst:
                key = json.dumps([c["before"], c["keys"], c.get("options"), c["size"], c.get("registers"),
                                  c.get("marks")], ensure_ascii=False, sort_keys=True)
                if key in seen:
                    self.stats["drop: duplicate"] += 1
                    continue
                seen.add(key)
                base_id = re.sub(r"[^a-z0-9]+", "-", c.pop("_fn")[5:].lower()).strip("-") + f"-l{c.pop('_lnum')}"
                ids[base_id] += 1
                cid = base_id if ids[base_id] == 1 else f"{base_id}-{ids[base_id]}"
                cases.append(dict({"id": cid}, **c))
        return cases


def verify_gold(path):
    """Re-check the official gold file against what Vim's test run produced."""
    bad, aborted, n = [], 0, 0
    if not os.path.exists(path):
        return 0, 0, []
    for line in open(path, encoding="utf-8"):
        g = json.loads(line)
        n += 1
        text = [l.replace(MARK, "") for l in g["after"]]
        if text != g["vim_test_expect"] or g["state"]["cursor"] != g["vim_test_cursor"]:
            bad.append(g["id"])
        st = g["state"]
        failing = bool(st.get("aborted") or st.get("beep") or st.get("error"))
        if failing:
            aborted += 1
        if failing != ("expect-fail" in g["tags"]):
            bad.append(g["id"])
    return n, aborted, bad


def count_funcs(stem):
    src = os.path.join(ROOT, "vim-src", "src", "testdir", stem + ".vim")
    txt = open(src, encoding="utf-8", errors="replace").read()
    return len(re.findall(r"^\s*(?:func|function|def|fu|fun)!?\s+Test_\w+", txt, re.M))


def main():
    load_bool_opts()
    manifest_path = os.path.join(OUTDIR, "progress.json")
    for stem in sys.argv[1:]:
        stem = stem.replace(".vim", "")
        suite = Suite(stem)
        cases = suite.run()
        os.makedirs(os.path.join(HERE, "work", "drops"), exist_ok=True)
        with open(os.path.join(HERE, "work", "drops", stem + ".jsonl"), "w", encoding="utf-8") as f:
            for d in suite.drops:
                f.write(json.dumps(d, ensure_ascii=False) + "\n")
        if suite.timeouts:
            print("    oracle timeouts:", len(suite.timeouts), sorted(set(suite.timeouts))[:8])
        in_path = os.path.join(OUTDIR, stem + ".in.jsonl")
        for ext in (".in.jsonl", ".gold.jsonl", ".rejected.jsonl"):
            p = os.path.join(OUTDIR, stem + ext)
            if os.path.exists(p):
                os.remove(p)
        gold_n = rej_n = aborted = 0
        bad = []
        if cases:
            with open(in_path, "w", encoding="utf-8") as f:
                for c in cases:
                    f.write(json.dumps(c, ensure_ascii=False) + "\n")
            subprocess.run([sys.executable, os.path.join(ROOT, "harness", "gen.py"), in_path],
                           stdout=subprocess.DEVNULL)
            gold_path = os.path.join(OUTDIR, stem + ".gold.jsonl")
            gold_n, aborted, bad = verify_gold(gold_path)
            if bad:
                # never keep a case whose gold contradicts the Vim test
                keep = [c for c in cases if c["id"] not in set(bad)]
                with open(in_path, "w", encoding="utf-8") as f:
                    for c in keep:
                        f.write(json.dumps(c, ensure_ascii=False) + "\n")
                os.remove(gold_path)
                subprocess.run([sys.executable, os.path.join(ROOT, "harness", "gen.py"), in_path],
                               stdout=subprocess.DEVNULL)
                suite.stats["drop: unstable gold"] += len(bad)
                cases = keep
                gold_n, aborted, bad2 = verify_gold(gold_path)
            rp = os.path.join(OUTDIR, stem + ".rejected.jsonl")
            if os.path.exists(rp):
                rej_n = sum(1 for _ in open(rp, encoding="utf-8"))
        nfunc = count_funcs(stem)
        executed = len(re.findall(r"^\S*Executed Test_", suite.msg, re.M))
        skipped = len(re.findall(r"^SKIPPED Test_", suite.msg, re.M))
        funcs_with_cases = len({c["source"] for c in cases})
        entry = {
            "status": "done" if cases else "skipped",
            "test_functions": nfunc,
            "functions_executed": executed,
            "functions_skipped_by_vim": skipped,
            "functions_failed_in_trace_run": sorted(suite.failed),
            "functions_with_cases": funcs_with_cases,
            "steps_traced": len(suite.recs),
            "cases_extracted": len(cases),
            "cases_gold": gold_n,
            "cases_rejected": rej_n,
            "gold_expect_fail": aborted,
            "not_converted": dict(sorted(suite.stats.items(), key=lambda kv: -kv[1])),
        }
        if not cases:
            entry["reason"] = ("no convertible single-buffer :normal/feedkeys/Ex editing steps"
                               if suite.recs else "no instrumentable steps (out of scope or not run)")
        manifest = {}
        if os.path.exists(manifest_path):
            manifest = json.load(open(manifest_path))
        manifest[stem + ".vim"] = entry
        with open(manifest_path, "w") as f:
            json.dump(manifest, f, indent=1, sort_keys=True)
        print(f"{stem}: steps={len(suite.recs)} cases={len(cases)} gold={gold_n} rejected={rej_n} "
              f"aborted={aborted} funcs={funcs_with_cases}/{nfunc}", flush=True)
        for k, v in sorted(suite.stats.items(), key=lambda kv: -kv[1])[:12]:
            print(f"    {v:5d} {k}")


if __name__ == "__main__":
    main()
