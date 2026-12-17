#!/usr/bin/env python3
"""Turn input cases into gold cases by running them through real Vim.

    gen.py IN.in.jsonl [IN2.in.jsonl ...] [--vim PATH] [-j N] [--force]

For every `X.in.jsonl` it writes `X.gold.jsonl` next to it (one JSON object per
line: the input case plus `after`, `state` and `vim`).  Cases whose id is
already in the gold file are skipped unless --force is given, so the tool is
resumable.  Cases Vim could not run go to `X.rejected.jsonl` with the reason.
See testdata/FORMAT.md.
"""
import argparse
import json
import os
import subprocess
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
DRIVER = os.path.join(HERE, "driver.vim")
BUILT_VIM = os.path.join(ROOT, "vim-src", "src", "vim")
MARKER = "‸"


def default_vim():
    return BUILT_VIM if os.access(BUILT_VIM, os.X_OK) else "vim"


def validate(case):
    for field in ("id", "before", "keys"):
        if field not in case:
            return f"missing field '{field}'"
    if not isinstance(case["before"], list) or not case["before"]:
        return "'before' must be a non-empty list of lines"
    if any("\n" in line for line in case["before"]):
        return "'before' lines must not contain newlines"
    if sum(line.count(MARKER) for line in case["before"]) != 1:
        return "'before' must contain exactly one cursor marker"
    if not isinstance(case["keys"], str) or not case["keys"]:
        return "'keys' must be a non-empty string"
    return None


def run_case(case, vim, tmpdir):
    problem = validate(case)
    if problem:
        return case, {"harness_error": problem}
    fd, in_path = tempfile.mkstemp(suffix=".json", dir=tmpdir)
    out_path = in_path + ".out"
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        json.dump(case, f, ensure_ascii=False)
    env = dict(os.environ, H_IN=in_path, H_OUT=out_path)
    if vim == BUILT_VIM:
        env["VIMRUNTIME"] = os.path.join(ROOT, "vim-src", "runtime")
    try:
        proc = subprocess.run(
            [vim, "-u", "NONE", "-i", "NONE", "-N", "-n", "--not-a-term", "-S", DRIVER],
            env=env, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL, timeout=20, cwd=tmpdir,
        )
        with open(out_path, encoding="utf-8") as f:
            res = json.load(f)
        # Vim rings the bell (BEL in its terminal output) when a command
        # fails; it does so at most once per half second, hence a boolean.
        if "state" not in res and "harness_error" not in res:
            return case, {"harness_error": "vim recorded no state (do the keys end inside a command?)"}
        if "state" in res and b"\x07" in proc.stdout:
            res["state"]["beep"] = True
        return case, res
    except subprocess.TimeoutExpired:
        return case, {"harness_error": "vim timed out"}
    except (OSError, ValueError) as e:
        return case, {"harness_error": f"no result from vim: {e}"}
    finally:
        for p in (in_path, out_path):
            if os.path.exists(p):
                os.remove(p)


def load_jsonl(path):
    items = []
    if not os.path.exists(path):
        return items
    with open(path, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.strip()
            if not line:
                continue
            try:
                items.append(json.loads(line))
            except ValueError as e:
                sys.exit(f"{path}:{n}: invalid JSON: {e}")
    return items


def process(in_path, vim, jobs, force):
    if not in_path.endswith(".in.jsonl"):
        sys.exit(f"{in_path}: input files must be named *.in.jsonl")
    base = in_path[: -len(".in.jsonl")]
    gold_path, rej_path = base + ".gold.jsonl", base + ".rejected.jsonl"
    cases = load_jsonl(in_path)
    ids = [c.get("id") for c in cases]
    dupes = {i for i in ids if ids.count(i) > 1}
    if dupes:
        sys.exit(f"{in_path}: duplicate ids: {sorted(map(str, dupes))[:5]}")

    done = {} if force else {g["id"]: g for g in load_jsonl(gold_path)}
    todo = [c for c in cases if c.get("id") not in done]
    rejected = []
    with tempfile.TemporaryDirectory() as tmpdir, ThreadPoolExecutor(jobs) as pool:
        for case, res in pool.map(lambda c: run_case(c, vim, tmpdir), todo):
            if "harness_error" in res:
                rejected.append(dict(case, reason=res["harness_error"]))
            else:
                done[case["id"]] = dict(case, **res)

    # Rewrite in input order so the gold file is stable and diffable.
    with open(gold_path, "w", encoding="utf-8") as f:
        for c in cases:
            if c.get("id") in done:
                f.write(json.dumps(done[c["id"]], ensure_ascii=False) + "\n")
    if rejected:
        with open(rej_path, "w", encoding="utf-8") as f:
            for r in rejected:
                f.write(json.dumps(r, ensure_ascii=False) + "\n")
    elif os.path.exists(rej_path):
        os.remove(rej_path)
    gold = sum(1 for c in cases if c.get("id") in done)
    print(f"{os.path.relpath(in_path)}: {len(cases)} cases, {gold} gold "
          f"({len(todo)} run now), {len(rejected)} rejected")
    return len(rejected)


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("inputs", nargs="+")
    ap.add_argument("--vim", default=default_vim())
    ap.add_argument("-j", type=int, default=os.cpu_count() or 4)
    ap.add_argument("--force", action="store_true", help="re-run cases already in the gold file")
    args = ap.parse_args()
    rejected = sum(process(p, args.vim, args.j, args.force) for p in args.inputs)
    sys.exit(1 if rejected else 0)


if __name__ == "__main__":
    main()
