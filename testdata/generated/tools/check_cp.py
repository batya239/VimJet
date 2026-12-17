#!/usr/bin/env python3
"""Self-check of the <CP> checkpoint feature: re-run every generated gold case
that contains checkpoints with the checkpoints removed and verify that the
final `after` and `state` are identical.

    check_cp.py [SUITE ...]        (default: all suites in testdata/generated)
"""
import glob
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import build  # noqa: E402
from randgen import run_batch  # noqa: E402


def main():
    names = sys.argv[1:]
    paths = [os.path.join(build.GEN, n + ".gold.jsonl") for n in names] or sorted(glob.glob(os.path.join(build.GEN, "*.gold.jsonl")))
    orig, probes = {}, []
    for p in paths:
        for g in build.load(p):
            if "<CP>" not in g["keys"]:
                continue
            cid = os.path.basename(p)[:-11] + ":" + g["id"]
            orig[cid] = g
            c = {k: g[k] for k in ("before", "options", "size", "registers", "marks") if k in g}
            c.update(id=cid, keys=g["keys"].replace("<CP>", ""))
            probes.append(c)
    res = run_batch(probes)
    bad = 0
    for cid, g in orig.items():
        r = res[cid]
        if r.get("after") != g["after"] or r.get("state") != g["state"]:
            bad += 1
            print("DIFFERS %s keys=%r" % (cid, g["keys"]))
    print("%d cases with checkpoints checked, %d differ" % (len(orig), bad))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
