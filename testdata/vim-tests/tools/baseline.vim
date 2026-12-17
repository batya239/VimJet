" Dumps the option values of the oracle environment (see harness/driver.vim).
set encoding=utf-8
set fileformats=unix fileformat=unix
set noswapfile nomore viminfo= belloff=all
set lines=24 columns=80
let d = {}
for n in getcompletion('', 'option')
  if n =~# '^t_' || n ==# 'all' || n ==# 'termcap'
    continue
  endif
  try
    let d[n] = eval('&' .. n)
  catch
  endtry
endfor
call writefile([json_encode(d)], $T_BASE)
qall!
