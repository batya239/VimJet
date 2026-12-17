#!/usr/bin/env python3
"""Review helper: peek.py SUITE [-n N] [-e] [-g SUBSTR] [-s SEED]
Prints a compact view of gold cases: a random sample (-n), the cases with a
Vim error (-e), or the cases whose id/keys contain SUBSTR (-g)."""
import argparse, json, os, random

ap = argparse.ArgumentParser()
ap.add_argument("suite"); ap.add_argument("-n", type=int, default=0); ap.add_argument("-e", action="store_true")
ap.add_argument("-g"); ap.add_argument("-s", type=int, default=0); ap.add_argument("-r", action="store_true", help="show registers")
a = ap.parse_args()
path = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), a.suite + ".gold.jsonl")
gold = [json.loads(l) for l in open(path, encoding="utf-8")]
sel = []
if a.e:
    sel += [g for g in gold if g["state"]["error"]]
if a.g:
    sel += [g for g in gold if a.g in g["id"] or a.g in g["keys"]]
if a.n:
    random.seed(a.s)
    sel += random.sample(gold, min(a.n, len(gold)))
for g in sel:
    st = g["state"]
    flags = " ".join(x for x in ("BEEP" if st.get("beep") else "", "ABORT" if st.get("aborted") else "", st["error"]) if x)
    extra = ""
    if a.r:
        extra = " regs=" + json.dumps({k: v["text"] for k, v in st["registers"].items()}, ensure_ascii=False)
    print("%s | %r %s%s\n    %r\n => %r %s %s%s" % (g["id"], g["keys"], " ".join(g.get("options", [])),
          " size=%s" % g["size"] if "size" in g else "", g["before"], g["after"], st["mode"], flags, extra))
