" driver.vim - runs one test case inside Vim.
" Inputs (environment): HARNESS_BEFORE, HARNESS_CMD, HARNESS_WORK,
"                       HARNESS_OUT, HARNESS_ERR
set encoding=utf-8
set fileformats=unix fileformat=unix nofixeol
set noswapfile nomore viminfo=

let s:marker = "‸"   " the caret character used as cursor marker

function! s:Load() abort
  let lines = readfile($HARNESS_BEFORE, 'b')
  if count(join(lines, "\n"), s:marker) != 1
    throw 'before file must contain exactly one cursor marker'
  endif
  for i in range(len(lines))
    let idx = stridx(lines[i], s:marker)
    if idx < 0 | continue | endif
    let lines[i] = strpart(lines[i], 0, idx) . strpart(lines[i], idx + len(s:marker))
    if idx > 0 && idx >= len(lines[i])
      throw 'cursor marker is past the end of the line'
    endif
    call writefile(lines, $HARNESS_WORK, 'b')
    return [i + 1, idx + 1]
  endfor
endfunction

function! s:Save() abort
  write
  let pos = getcurpos()
  let lines = readfile($HARNESS_WORK, 'b')
  if empty(lines) | let lines = [''] | endif
  let l = lines[pos[1] - 1]
  let lines[pos[1] - 1] = strpart(l, 0, pos[2] - 1) . s:marker . strpart(l, pos[2] - 1)
  call writefile(lines, $HARNESS_OUT, 'b')
endfunction

try
  let s:start = s:Load()
  execute 'edit' fnameescape($HARNESS_WORK)
  call cursor(s:start[0], s:start[1])
  execute 'source' fnameescape($HARNESS_CMD)
  call s:Save()
catch
  call writefile([v:exception, v:throwpoint], $HARNESS_ERR)
  cquit!
endtry
qall!
