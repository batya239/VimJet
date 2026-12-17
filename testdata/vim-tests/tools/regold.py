#!/usr/bin/env python3
"""Regenerate gold with the current harness for existing suites and re-verify
it against the Vim test run (vim_test_expect / vim_test_cursor / expect-fail).
Cases whose gold no longer agrees are removed from the input file.

    regold.py [test_foo ...]      (default: every suite in testdata/vim-tests)
"""
import glob
import json
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
OUTDIR = os.path.dirname(HERE)
ROOT = os.path.dirname(os.path.dirname(OUTDIR))
GEN = os.path.join(ROOT, "harness", "gen.py")
MARK = "‸"


def check(path):
    bad, n, fail = [], 0, 0
    for line in open(path, encoding="utf-8"):
        g = json.loads(line)
        n += 1
        st = g["state"]
        failing = bool(st.get("aborted") or st.get("beep") or st.get("error"))
        fail += failing
        text = [l.replace(MARK, "") for l in g["after"]]
        if text != g["vim_test_expect"] or st["cursor"] != g["vim_test_cursor"] \
                or failing != ("expect-fail" in g["tags"]):
            bad.append(g["id"])
    return n, fail, bad


def main():
    stems = [a.replace(".vim", "") for a in sys.argv[1:]] or \
        sorted(os.path.basename(p)[:-9] for p in glob.glob(os.path.join(OUTDIR, "test_*.in.jsonl")))
    mp = os.path.join(OUTDIR, "progress.json")
    for stem in stems:
        inp = os.path.join(OUTDIR, stem + ".in.jsonl")
        gold = os.path.join(OUTDIR, stem + ".gold.jsonl")
        rej = os.path.join(OUTDIR, stem + ".rejected.jsonl")
        if not os.path.exists(inp):
            continue
        removed = 0
        for _ in range(3):
            subprocess.run([sys.executable, GEN, "--force", inp], stdout=subprocess.DEVNULL)
            n, fail, bad = check(gold)
            if not bad:
                break
            cases = [json.loads(l) for l in open(inp, encoding="utf-8")]
            keep = [c for c in cases if c["id"] not in set(bad)]
            removed += len(cases) - len(keep)
            with open(inp, "w", encoding="utf-8") as f:
                for c in keep:
                    f.write(json.dumps(c, ensure_ascii=False) + "\n")
        nrej = sum(1 for _ in open(rej, encoding="utf-8")) if os.path.exists(rej) else 0
        nin = sum(1 for _ in open(inp, encoding="utf-8"))
        m = json.load(open(mp))
        e = m.setdefault(stem + ".vim", {})
        e.update(cases_extracted=nin, cases_gold=n, cases_rejected=nrej, gold_expect_fail=fail)
        if removed:
            e.setdefault("not_converted", {})["drop: gold changed with newer harness"] = removed
        json.dump(m, open(mp, "w"), indent=1, sort_keys=True)
        print(f"{stem}: in={nin} gold={n} rejected={nrej} expect-fail={fail} removed={removed}", flush=True)


if __name__ == "__main__":
    main()
