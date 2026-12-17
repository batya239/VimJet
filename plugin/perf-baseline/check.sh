#!/bin/bash
# Conformance regression check: normal run and a run through the long-line code paths must both match the saved
# baseline exactly (pass set and the details of every failing case).
cd "$(dirname "$0")/.." || exit 1
./gradlew :engine:conformance -q 2>&1 | grep TOTAL
./gradlew :engine:conformance -q -PlongLine=8 -Pout=$PWD/build/conformance-long 2>&1 | grep TOTAL
ok=1
for d in build/conformance build/conformance-long; do
  if ! diff <(sort perf-baseline/passed-ids-before.txt) <(sort $d/passed-ids.txt) > /tmp/vk-passdiff.txt; then echo "PASS SET DIFFERS in $d"; head -10 /tmp/vk-passdiff.txt; ok=0; fi
  cmp -s perf-baseline/failures-ref.jsonl $d/failures.jsonl || { echo "FAILURE DETAILS DIFFER in $d"; ok=0; }
done
[ $ok = 1 ] && echo "CONFORMANCE IDENTICAL (normal + long-line paths)"
