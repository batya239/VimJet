#!/bin/bash
# Trace (optional, "trace" as first argument) and convert every Vim test file,
# priority files first.  Usage: run_all.sh [trace] [convert]
cd "$(dirname "$0")"
ALL=$(cd ../../../vim-src/src/testdir && ls test_*.vim | sed 's/\.vim$//')
PRI="test_normal test_textobjects test_visual test_registers test_put test_undo test_search test_charsearch test_marks test_jumplist test_edit test_join test_increment test_virtualedit test_textformat test_change test_substitute test_global test_blockedit test_gn test_goto test_cursor_func test_move test_shift test_tab test_retab test_comments test_ex_mode test_sort test_matchparen test_utf8"
REST=$(echo "$ALL" | grep -v -x -F "$(echo $PRI | tr ' ' '\n')")
for step in "$@"; do
  if [ "$step" = trace ]; then
    python3 run_trace.py -j 8 --timeout 300 $(for f in $ALL; do echo $f.vim; done)
  elif [ "$step" = convert ]; then
    for f in $PRI $REST; do
      [ -f ../../../vim-src/src/testdir/$f.vim ] && python3 convert.py $f
    done
  fi
done
