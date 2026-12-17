" driver.vim (format v2, harness revision 3) - runs ONE test case inside real
" Vim and records the resulting state.  Started by harness/gen.py; see
" testdata/FORMAT.md.
"   $H_IN   path of a JSON file holding one input case
"   $H_OUT  path where the result JSON is written
set encoding=utf-8
" No terminal key codes: otherwise typed text such as "<Esc>]]", "<Esc>[(" or
" "<Esc>OA" is taken for a terminal response or a function key.
set term=dumb ttymouse= mouse= t_kD= t_kb=
execute "set <FocusGained>= <FocusLost>= <DecMouse>= <NetMouse>="
set fileformats=unix fileformat=unix
" The bell is left on: gen.py detects a beep by the BEL character in Vim's
" terminal output (state.beep).
set noswapfile nomore viminfo= belloff= novisualbell noerrorbells
set lines=24 columns=80

let s:marker = "‸"
let s:result = {}
let s:checkpoints = []

func s:CharPos(expr) abort
  let p = getcharpos(a:expr)
  return [p[1], p[2]]
endfunc

" [lnum, byte index] -> [lnum, 1-based character column]; the line may have
" disappeared since the position was remembered.
func s:ListPos(lnum, col) abort
  if a:lnum < 1 || a:lnum > line('$')
    return [a:lnum, a:col + 1]
  endif
  return [a:lnum, charidx(strpart(getline(a:lnum), 0, a:col) . 'x', a:col) + 1]
endfunc

func s:Snapshot() abort
  let m = mode(1)
  let pos = getcurpos()
  let lines = getline(1, '$')
  let lnum = pos[1]
  let lines[lnum - 1] = strpart(lines[lnum - 1], 0, pos[2] - 1) . s:marker
        \ . strpart(lines[lnum - 1], pos[2] - 1)
  let st = {'mode': m, 'curswant': pos[4] > 100000 ? -1 : pos[4]}

  let regs = {}
  for r in split('"0123456789abcdefghijklmnopqrstuvwxyz-/.:', '\zs')
    let info = getreginfo(r)
    if !empty(info) && !empty(get(info, 'regcontents', []))
          \ && info.regcontents != ['']
      let regs[r] = {'text': info.regcontents, 'type': info.regtype[0] ==# "\<C-V>"
            \ ? 'b' . info.regtype[1:] : info.regtype}
    endif
  endfor
  let st.registers = regs

  let marks = {}
  for mk in split("abcdefghijklmnopqrstuvwxyz[]<>^.'", '\zs')
    let p = s:CharPos("'" . mk)
    if p[0] > 0
      let marks[mk] = p
    endif
  endfor
  let st.marks = marks

  if m[0] ==# 'v' || m[0] ==# 'V' || m[0] ==# "\<C-V>"
        \ || m[0] ==# 's' || m[0] ==# 'S' || m[0] ==# "\<C-S>"
    let st.visual = {'start': s:CharPos('v'), 'end': s:CharPos('.')}
  endif
  if m[0] ==# "\<C-V>" | let st.mode = 'b' . m[1:] | endif
  if m[0] ==# "\<C-S>" | let st.mode = 'B' . m[1:] | endif
  if m[0] ==# 'c' | let st.cmdline = getcmdtype() . getcmdline() | endif

  let st.cursor = [lnum, getcursorcharpos()[2]]
  let st.topline = line('w0')
  let view = winsaveview()
  let st.view = {'leftcol': view.leftcol, 'skipcol': view.skipcol,
        \ 'winline': winline(), 'wincol': wincol(), 'botline': line('w$')}
  let ut = undotree()
  let st.undo = {'seq_cur': ut.seq_cur, 'seq_last': ut.seq_last}
  let [jl, ji] = getjumplist()
  let st.jumps = {'list': map(copy(jl), {_, j -> s:ListPos(j.lnum, j.col)}), 'idx': ji}
  let [cl, ci] = getchangelist()
  let st.changes = {'list': map(copy(cl), {_, j -> s:ListPos(j.lnum, j.col)}), 'idx': ci}
  if getreg('/') !=# ''
    let st.searchforward = v:searchforward
  endif
  let cs = getcharsearch()
  if cs.char !=# ''
    let st.charsearch = {'char': cs.char, 'forward': cs.forward, 'until': cs.until}
  endif
  let st.error = v:errmsg
  return {'after': lines, 'state': st}
endfunc

" Called through the <F36> mapping appended to the case's keys, so it
" sees the mode the keys really ended in (before feedkeys() cleans up).
func HarnessSnap() abort
  call extend(s:result, s:Snapshot())
endfunc

" Called through <F35>, which replaces every <CP> in the case's keys.
func HarnessCheckpoint() abort
  call add(s:checkpoints, s:Snapshot())
endfunc

noremap  <F36> <Cmd>call HarnessSnap()<CR>
noremap! <F36> <Cmd>call HarnessSnap()<CR>
noremap  <F35> <Cmd>call HarnessCheckpoint()<CR>
noremap! <F35> <Cmd>call HarnessCheckpoint()<CR>

func s:Keys(notation) abort
  let s = substitute(a:notation, '\C<CP>', '<F35>', 'g')
  return substitute(s, '<[^<> ]\+>', '\=eval("\"\\" . submatch(0) . "\"")', 'g')
endfunc

func s:Run() abort
  let c = json_decode(join(readfile($H_IN), "\n"))
  let lines = copy(c.before)
  if empty(lines) | throw 'before must have at least one line' | endif
  if count(join(lines, "\n"), s:marker) != 1
    throw 'before must contain exactly one cursor marker'
  endif
  for i in range(len(lines))
    let idx = stridx(lines[i], s:marker)
    if idx < 0 | continue | endif
    let lines[i] = strpart(lines[i], 0, idx) . strpart(lines[i], idx + len(s:marker))
    if idx > 0 && idx >= len(lines[i])
      throw 'cursor marker is past the end of the line'
    endif
    let start = [i + 1, idx + 1]
  endfor

  " Fill the buffer by reading a scratch file: unlike setline() this leaves
  " no undo entry, no change list entry and no '. mark.  The file name is
  " dropped again and the marks the read did set are deleted.
  let scratch = $H_IN . '.buf'
  call writefile(lines, scratch)
  execute 'silent edit' fnameescape(scratch)
  call delete(scratch)
  silent 0file
  if getline(1, '$') != lines
    throw 'buffer does not match "before" after loading'
  endif
  delmarks [ ] ^ . "
  clearjumps

  for o in get(c, 'options', [])
    execute 'set' o
  endfor
  if has_key(c, 'size')
    execute 'set lines=' . (c.size[0] + 1) . ' columns=' . c.size[1]
    if winheight(0) != c.size[0] || winwidth(0) != c.size[1]
      throw 'could not set window size to ' . string(c.size)
    endif
  endif

  for [name, reg] in items(get(c, 'registers', {}))
    if name !~# '^["0-9a-z/-]$'
      throw 'cannot preset register ' . string(name)
    endif
    let type = get(reg, 'type', 'v')
    call setreg(name, reg.text, type[0] ==# 'b' ? "\<C-V>" . type[1:] : type)
  endfor
  for [name, mpos] in items(get(c, 'marks', {}))
    if name !~# "^[a-z'<>\\[\\]]$"
      throw 'cannot preset mark ' . string(name)
    endif
    if setcharpos("'" . name, [0, mpos[0], mpos[1], 0]) != 0
      throw 'could not preset mark ' . string(name)
    endif
  endfor

  set nomodified
  call cursor(start[0], start[1])

  let v:errmsg = ''
  return s:Keys(c.keys) . "\<F36>"
endfunc

let s:keys = ''
try
  let s:keys = s:Run()
catch
  let s:result = {'harness_error': v:exception . ' @ ' . v:throwpoint}
endtry

if s:keys !=# ''
  " Not inside :try, so that an error raised by the keys is an ordinary Vim
  " error (recorded in v:errmsg) and not an exception.
  call feedkeys(s:keys, 'tx')
  if !has_key(s:result, 'state')
    " A failed command (or an error) flushed the rest of the typeahead,
    " including the snapshot key.  Record the state Vim settled in.
    call HarnessSnap()
    let s:result.state.aborted = v:true
  endif
  if !empty(s:checkpoints)
    let s:result.checkpoints = s:checkpoints
  endif
endif
let s:result.vim = v:versionlong
let s:result.harness = 3
call writefile([json_encode(s:result)], $H_OUT)
qall!
