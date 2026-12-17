#!/usr/bin/env python3
"""Run instrumented copies of Vim's test files and collect step traces.

    run_trace.py [-j N] [--timeout S] test_normal.vim [test_visual.vim ...]

For each test file writes  work/trace/<name>.jsonl  (step records) and
work/trace/<name>.messages (runtest.vim's report).  The Vim source tree is not
modified: tests run in APFS-cloned copies of src/testdir under work/.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor
import threading
import queue

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
VIMSRC = os.path.join(ROOT, "vim-src")
VIM = os.path.join(VIMSRC, "src", "vim")
WORK = os.environ.get("VT_WORK", "/tmp/vt-work")
TRACE = os.path.join(HERE, "work", "trace")
BASE = os.path.join(WORK, "baseline.json")


def ensure_baseline():
    os.makedirs(WORK, exist_ok=True)
    if not os.path.exists(BASE):
        env = dict(os.environ, T_BASE=BASE, VIMRUNTIME=os.path.join(VIMSRC, "runtime"))
        subprocess.run([VIM, "-u", "NONE", "-i", "NONE", "-N", "-n", "--not-a-term", "-S",
                        os.path.join(HERE, "baseline.vim")], env=env, stdin=subprocess.DEVNULL,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=30, cwd=WORK)


def worker_dir(k):
    d = os.path.join(WORK, f"w{k}")
    td = os.path.join(d, "src", "testdir")
    if not os.path.isdir(td):
        os.makedirs(os.path.join(d, "src"), exist_ok=True)
        subprocess.run(["cp", "-Rc", os.path.join(VIMSRC, "src", "testdir"), td], check=True)
        for name in os.listdir(os.path.join(VIMSRC, "src")):
            if name == "testdir":
                continue
            os.symlink(os.path.join(VIMSRC, "src", name), os.path.join(d, "src", name))
        os.symlink(os.path.join(VIMSRC, "runtime"), os.path.join(d, "runtime"))
    return td


def run_one(name, k, timeout):
    td = worker_dir(k)
    src = os.path.join(VIMSRC, "src", "testdir", name)
    dst = os.path.join(td, name)
    subprocess.run([sys.executable, os.path.join(HERE, "rewrite.py"), src, dst,
                    os.path.join(HERE, "tracer.vim")], check=True)
    out = os.path.join(TRACE, name[:-4] + ".jsonl")
    msg = os.path.join(TRACE, name[:-4] + ".messages")
    skip = []
    status = "ok"
    for attempt in range(8):
        for p in (out, msg, os.path.join(td, "messages"), os.path.join(td, "test.log")):
            if os.path.exists(p):
                os.remove(p)
        env = dict(os.environ, T_OUT=out, T_BASE=BASE, VIMRUNTIME=os.path.join(VIMSRC, "runtime"),
                   TEST_NO_RETRY="1")
        if skip:
            env["TEST_SKIP_PAT"] = "\\<\\(" + "\\|".join(skip) + "\\)()"
        status = "ok"
        runout = os.path.join(td, "run.out")
        try:
            with open(runout, "wb") as o:
                subprocess.run([os.path.join(td, "..", "vim"), "-f", "-u", "util/unix.vim", "-U", "NONE",
                                "--noplugin", "--not-a-term", "-S", "runtest.vim", name],
                               env=env, stdin=subprocess.DEVNULL, stdout=o, stderr=o, timeout=timeout, cwd=td)
        except subprocess.TimeoutExpired:
            status = "timeout"
        mtxt = ""
        if os.path.exists(os.path.join(td, "messages")):
            mtxt = open(os.path.join(td, "messages"), encoding="utf-8", errors="replace").read()
        culprit = None
        m = re.search(r"Test caused Vim to exit: (Test_\w+)", mtxt)
        if m:
            culprit = m.group(1)
        elif status == "timeout" or not re.search(r"Executed +\d+ tests?|NO tests|Skipped", mtxt):
            ro = open(runout, encoding="utf-8", errors="replace").read()
            ex = re.findall(r"Executing (Test_\w+)", ro)
            if ex:
                culprit = ex[-1]
        if culprit is None or culprit in skip:
            break
        skip.append(culprit)
        status = "retry"
    if skip:
        status += " (skipped: " + ",".join(skip) + ")"
    if os.path.exists(os.path.join(td, "messages")):
        shutil.copy(os.path.join(td, "messages"), msg)
        if skip:
            with open(msg, "a") as f:
                f.write("\nTRACE_SKIPPED " + " ".join(skip) + "\n")
    nrec = 0
    if os.path.exists(out):
        with open(out, "rb") as f:
            nrec = sum(1 for _ in f)
    else:
        open(out, "w").close()
    # restore the pristine test file so later tests sourcing it are unaffected
    shutil.copy(src, dst)
    return name, status, nrec


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("names", nargs="+")
    ap.add_argument("-j", type=int, default=8)
    ap.add_argument("--timeout", type=int, default=400)
    a = ap.parse_args()
    os.makedirs(TRACE, exist_ok=True)
    ensure_baseline()
    free = queue.Queue()
    for k in range(a.j):
        free.put(k)

    def job(name):
        k = free.get()
        try:
            return run_one(name, k, a.timeout)
        finally:
            free.put(k)

    with ThreadPoolExecutor(a.j) as pool:
        for name, status, nrec in pool.map(job, a.names):
            print(f"{name}: {status}, {nrec} records", flush=True)


if __name__ == "__main__":
    main()
