#!/usr/bin/env python3
"""Build generated suites: tools/suites/<name>.py -> ../<name>.in.jsonl -> gold.

    build.py NAME [NAME ...]     build the named suites
    build.py --all               build every suite module
    build.py --list              list suite modules

Each suite module defines `AREA` and `build(s)` which fills a lib.Suite.  After
running harness/gen.py this script checks Vim's verdict for every case:

  * matrix cases (added with Suite.m/matrix) that failed get the tag
    `expect-fail`; they are boundary probes whose failure is the expected result;
  * strict cases (Suite.c) that failed are reported as BAD and must be fixed;
  * cases added with Suite.fail that did not fail are reported as BAD too.

Finally the manifest ../progress.json is updated.
"""
import importlib
import json
import os
import subprocess
import zlib
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
GEN = os.path.dirname(HERE)
ROOT = os.path.dirname(os.path.dirname(GEN))
sys.path.insert(0, HERE)
import lib  # noqa: E402


# Second, independent thinning of the matrix (boundary-probe) cases, so that the
# whole collection stays at a size that is pleasant to run and review.  Raise a
# value (up to 1.0) and rebuild to get the denser matrix of that suite.
FINAL_KEEP = {
    "change_misc": 0.5, "increment": 0.52, "ex_commands": 0.68, "ex_substitute": 0.85, "format": 0.47, "insert": 0.42,
    "replace": 0.9, "marks_jumps": 0.9, "motion_find": 0.58, "motion_line": 0.52, "motion_object": 0.52, "motion_word": 0.55,
    "op_motion": 0.52, "op_special": 0.6, "options_matrix": 0.52, "registers": 0.62, "repeat_macro": 0.58, "scroll": 0.55,
    "search": 0.58, "textobj": 0.5, "undo": 0.58, "visual": 0.52,
}


def load(path):
    if not os.path.exists(path):
        return []
    with open(path, encoding="utf-8") as f:
        return [json.loads(x) for x in f if x.strip()]


def dump(path, items):
    with open(path, "w", encoding="utf-8") as f:
        for it in items:
            f.write(json.dumps(it, ensure_ascii=False) + "\n")


def failed(g):
    st = g["state"]
    return bool(st.get("aborted")) or bool(st.get("error")) or bool(st.get("beep"))


def update_manifest(entry):
    path = os.path.join(GEN, "progress.json")
    data = {"suites": []}
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            data = json.load(f)
    data["suites"] = [s for s in data["suites"] if s["suite"] != entry["suite"]] + [entry]
    data["suites"].sort(key=lambda s: (s["area"], s["suite"]))
    tot = {}
    for s in data["suites"]:
        t = tot.setdefault(s["area"], {"suites": 0, "cases": 0, "gold": 0})
        t["suites"] += 1
        t["cases"] += s["cases"]
        t["gold"] += s["gold"]
    data["totals_by_area"] = tot
    data["total_gold"] = sum(s["gold"] for s in data["suites"])
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=1)
        f.write("\n")
    os.replace(tmp, path)


def finish(name, area, cases, auto_ids, notes, verbose=True, drop_aborted=False, manifest=True):
    """Write input, run Vim, post-process tags, update the manifest."""
    in_path = os.path.join(GEN, name + ".in.jsonl")
    gold_path = os.path.join(GEN, name + ".gold.jsonl")
    rej_path = os.path.join(GEN, name + ".rejected.jsonl")
    dump(in_path, cases)
    subprocess.run([sys.executable, os.path.join(ROOT, "harness", "gen.py"), in_path, "--force"],
                   stdout=subprocess.DEVNULL)
    gold = load(gold_path)
    if drop_aborted:
        gone = {g["id"] for g in gold if g["state"].get("aborted") and g["id"] in auto_ids}
        if gone:
            cases = [c for c in cases if c["id"] not in gone]
            gold = [g for g in gold if g["id"] not in gone]
            dump(in_path, cases)
            dump(gold_path, gold)
    # A NUL in the buffer is reported by Vim as a line break inside a line, which the
    # format does not allow; such cases (e.g. :s with \\n in the replacement) are dropped.
    nul = {g["id"] for g in gold if any("\n" in l or "\0" in l for l in g["after"])}
    if nul:
        cases = [c for c in cases if c["id"] not in nul]
        gold = [g for g in gold if g["id"] not in nul]
        dump(in_path, cases)
        dump(gold_path, gold)
    bad = []
    flagged = set()
    for g in gold:
        f = failed(g)
        tagged = "expect-fail" in g.get("tags", [])
        if f and not tagged:
            if g["id"] in auto_ids:
                g.setdefault("tags", []).append("expect-fail")
                flagged.add(g["id"])
            else:
                bad.append(("FAILED", g))
        elif tagged and not f:
            bad.append(("NOFAIL", g))
    if flagged:
        for c in cases:
            if c["id"] in flagged:
                c.setdefault("tags", []).append("expect-fail")
        dump(in_path, cases)
    if flagged or any("_auto" in g for g in gold):
        dump(gold_path, gold)
    rejected = load(rej_path)
    entry = {
        "suite": name, "area": area, "cases": len(cases), "gold": len(gold),
        "rejected": len(rejected),
        "aborted": sum(1 for g in gold if g["state"].get("aborted")),
        "errors": sum(1 for g in gold if g["state"].get("error")),
        "beeps": sum(1 for g in gold if g["state"].get("beep")),
        "expect_fail": sum(1 for g in gold if "expect-fail" in g.get("tags", [])),
        "unexpected": len(bad),
        "notes": notes,
    }
    if manifest:
        update_manifest(entry)
    print("%-28s %5d cases %5d gold %3d rejected %4d aborted %4d errors %4d beeps %4d expect-fail %3d BAD"
          % (name, entry["cases"], entry["gold"], entry["rejected"], entry["aborted"],
             entry["errors"], entry["beeps"], entry["expect_fail"], len(bad)))
    if os.environ.get("SHOWFAIL") and flagged:
        import collections
        cnt = collections.Counter(g["keys"] for g in gold if g["id"] in flagged)
        print("  auto expect-fail keys:", " ".join("%s(%d)" % kv for kv in cnt.most_common(int(os.environ["SHOWFAIL"]))))
    if verbose:
        for kind, g in bad:
            print("  BAD %s %s keys=%r before=%r after=%r err=%r aborted=%r beep=%r" % (
                kind, g["id"], g["keys"], g["before"], g["after"], g["state"].get("error"),
                g["state"].get("aborted", False), g["state"].get("beep", False)))
        for r in rejected:
            print("  REJECTED %s: %s" % (r["id"], r["reason"][:200]))
    return entry


def build(name):
    mod = importlib.import_module("suites." + name)
    s = lib.Suite(mod.AREA, getattr(mod, "TAGS", ()))
    mod.build(s)
    keep = FINAL_KEEP.get(name)
    if keep:
        # second, independent thinning pass that keeps the whole collection at a manageable size
        s.cases = [c for c in s.cases if not c.get("_auto")
                   or zlib.crc32(("keep:" + c["id"]).encode()) % 1000 < keep * 1000]
    auto_ids = set()
    for c in s.cases:
        if c.pop("_auto", False):
            auto_ids.add(c["id"])
    return finish(name.replace("_", "-"), mod.AREA, s.cases, auto_ids, getattr(mod, "NOTES", ""),
                  drop_aborted=getattr(mod, "DROP_ABORTED", False))


def main():
    args = sys.argv[1:]
    names = sorted(f[:-3] for f in os.listdir(os.path.join(HERE, "suites"))
                   if f.endswith(".py") and not f.startswith("_"))
    if not args or args[0] == "--list":
        print("\n".join(names))
        return
    if args[0] != "--all":
        names = [a.replace("-", "_") for a in args]
    for n in names:
        build(n)


if __name__ == "__main__":
    sys.modules.setdefault("build", sys.modules["__main__"])
    main()
