#!/usr/bin/env bash
# Usage: ./run.sh [case-name ...]     run all cases, or only the named ones
#        UPDATE=1 ./run.sh [case ...] write actual results into after.txt
set -u
here=$(cd "$(dirname "$0")" && pwd)
cases_dir=$here/cases
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

if [ $# -gt 0 ]; then names=("$@"); else names=($(ls "$cases_dir")); fi

pass=0 fail=0
for name in "${names[@]}"; do
  dir=$cases_dir/$name
  out=$tmp/$name.out err=$tmp/$name.err
  HARNESS_BEFORE=$dir/before.txt HARNESS_CMD=$dir/cmd.vim \
  HARNESS_WORK=$tmp/$name.work HARNESS_OUT=$out HARNESS_ERR=$err \
    vim -u NONE -i NONE -n -N -es -S "$here/driver.vim" </dev/null >/dev/null 2>&1
  status=$?

  if [ $status -ne 0 ] || [ ! -f "$out" ]; then
    echo "ERROR $name (vim exit $status)"
    [ -f "$err" ] && sed 's/^/    /' "$err"
    fail=$((fail + 1))
  elif [ "${UPDATE:-}" = 1 ]; then
    cp "$out" "$dir/after.txt"; echo "WROTE $name"
  elif diff -u "$dir/after.txt" "$out" >"$tmp/$name.diff" 2>&1; then
    echo "PASS  $name"; pass=$((pass + 1))
  else
    echo "FAIL  $name"; sed 's/^/    /' "$tmp/$name.diff"
    fail=$((fail + 1))
  fi
done
echo "$pass passed, $fail failed"
[ $fail -eq 0 ]
