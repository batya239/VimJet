" tracer.vim - sourced by instrumented copies of Vim's test files.
" Records, for every instrumented step (:normal, :exe, feedkeys(..,'x'),
" editing Ex command), the editor state before and after the step.
"   $T_OUT   file that receives one JSON object per step
"   $T_BASE  JSON file with baseline option values (oracle environment)
if exists('g:T_loaded')
  finish
endif
let g:T_loaded = 1
let s:out = $T_OUT
let s:base = json_decode(join(readfile($T_BASE), "\n"))
let s:optnames = keys(s:base)
let s:cur = {}
let s:seq = 0
let s:counts = {}
let s:maxper = 300
let s:buf = []

func s:Opts() abort
  let d = {}
  for n in s:optnames
    try
      let v = eval('&' .. n)
    catch
      continue
    endtry
    let b = s:base[n]
    if type(v) != type(b) || v !=# b
      let d[n] = v
    endif
  endfor
  return d
endfunc

func s:Snap(full) abort
  let p = getcurpos()
  let st = {'cur': [p[1], p[2], p[3], getcursorcharpos()[2]], 'want': p[4] > 100000 ? -1 : p[4],
        \ 'mode': mode(1), 'wins': winnr('$'), 'tabs': tabpagenr('$'),
        \ 'size': [winheight(0), winwidth(0)], 'buf': bufnr(), 'tick': b:changedtick,
        \ 'top': line('w0'), 'nerr': len(v:errors)}
  let n = line('$')
  if n > 200 || line2byte(n + 1) > 30000 || (line2byte(n + 1) < 0 && n > 1)
    let st.big = n
  else
    let st.lines = getline(1, '$')
    let fl = 0
    for i in range(1, n)
      if foldlevel(i) > 0
        let fl = 1
        break
      endif
    endfor
    let st.folds = fl
  endif
  let st.opts = s:Opts()
  if a:full
    let regs = {}
    let tot = 0
    for r in split('"0123456789abcdefghijklmnopqrstuvwxyz-/', '\zs')
      let info = getreginfo(r)
      if !empty(info) && !empty(get(info, 'regcontents', [])) && info.regcontents != ['']
        let regs[r] = {'text': info.regcontents, 'type': info.regtype[0] ==# "\<C-V>" ? 'b' .. info.regtype[1:] : info.regtype}
        let tot += len(join(info.regcontents, "\n"))
      endif
    endfor
    if tot <= 4000
      let st.regs = regs
    else
      let st.regsbig = 1
    endif
    let marks = {}
    for mk in split("abcdefghijklmnopqrstuvwxyz'<>[]", '\zs')
      let mp = getcharpos("'" .. mk)
      if mp[1] > 0 && (mp[0] == 0 || mp[0] == bufnr())
        let marks[mk] = [mp[1], mp[2]]
      endif
    endfor
    let st.marks = marks
  endif
  return st
endfunc

" --- key notation -----------------------------------------------------
let s:special = {}
func s:InitSpecial() abort
  let names = ['Up', 'Down', 'Left', 'Right', 'Home', 'End', 'PageUp', 'PageDown',
        \ 'Insert', 'Del', 'BS', 'Tab', 'CR', 'Esc', 'Space', 'kHome', 'kEnd',
        \ 'F1', 'F2', 'F3', 'F4', 'F5', 'F6', 'F7', 'F8', 'F9', 'F10', 'F11', 'F12']
  for m in ['', 'S-', 'C-', 'C-S-']
    for n in names
      let k = eval('"\<' .. m .. n .. '>"')
      if k[0] ==# "\x80" && !has_key(s:special, k)
        let s:special[k] = '<' .. m .. n .. '>'
      endif
    endfor
  endfor
endfunc
call s:InitSpecial()

func s:Ctrl(b) abort
  if a:b == 9 | return '<Tab>' | endif
  if a:b == 10 | return '<NL>' | endif
  if a:b == 13 | return '<CR>' | endif
  if a:b == 27 | return '<Esc>' | endif
  if a:b >= 1 && a:b <= 26 | return '<C-' .. nr2char(a:b + 96) .. '>' | endif
  if a:b == 28 | return '<C-\>' | endif
  if a:b == 29 | return '<C-]>' | endif
  if a:b == 30 | return '<C-^>' | endif
  if a:b == 31 | return '<C-_>' | endif
  return ''
endfunc

" Same expansion as harness/driver.vim s:Keys()
func s:Expand(notation) abort
  return substitute(a:notation, '<[^<> ]\+>', '\=eval("\"\\" . submatch(0) . "\"")', 'g')
endfunc

" Returns notation or v:null.  "ex": text goes on a command line, so control
" characters are quoted with CTRL-V.
func s:Notation(s, ex) abort
  let out = ''
  let i = 0
  let n = len(a:s)
  while i < n
    let rest = strpart(a:s, i)
    let b = char2nr(rest[0])
    if rest[0] ==# "\x80"
      if a:ex | return v:null | endif
      let found = 0
      for l in [9, 6, 3]
        let k = strpart(rest, 0, l)
        if has_key(s:special, k)
          let out ..= s:special[k]
          let i += l
          let found = 1
          break
        endif
      endfor
      if !found | return v:null | endif
      continue
    endif
    if b < 32
      let c = s:Ctrl(b)
      if c ==# '' || (a:ex && (b == 10 || b == 13)) | return v:null | endif
      let out ..= (a:ex ? '<C-v>' : '') .. c
      let i += 1
    elseif rest[0] ==# '<'
      let out ..= '<lt>'
      let i += 1
    elseif b == 127
      return v:null
    else
      let ch = strcharpart(rest, 0, 1)
      if ch ==# '' | return v:null | endif
      let out ..= ch
      let i += len(ch)
    endif
  endwhile
  return out
endfunc

" --- Ex command classification -----------------------------------------
let s:addr = '\%(\d\+\|[.$%]\|''[a-zA-Z<>\[\]''"^.(){}]\|/\%(\\.\|[^/\\]\)*/\|?\%(\\.\|[^?\\]\)*?\|\\[/?&]\)\=\%(\s*[+-]\d*\)*'
let s:range = '^\s*' .. s:addr .. '\%(\s*[,;]\s*' .. s:addr .. '\)*\s*'
let s:mods = '^\%(sil\%[ent]\s\+\|keepj\%[umps]\s\+\|keepp\%[atterns]\s\+\|kee\%[pmarks]\s\+\|lockm\%[arks]\s\+\)'
let s:cmds = ['d\%[elete]', 'm\%[ove]', 't', 'co\%[py]', 'j\%[oin]', 's\%[ubstitute]', 'g\%[lobal]',
      \ 'v\%[global]', 'sor\%[t]', 'y\%[ank]', 'pu\%[t]', 'ip\%[ut]', 'ret\%[ab]', 'le\%[ft]', 'ri\%[ght]',
      \ 'ce\%[nter]', 'k', 'ma\%[rk]', 'u\%[ndo]', 'red\%[o]', 'noh\%[lsearch]', 'delm\%[arks]',
      \ 'norm\%[al]', 'sm\%[agic]', 'sno\%[magic]', 'uniq']
let s:cmdpat = '^\%(' .. join(s:cmds, '\|') .. '\)$'

" Returns '' (not usable), 'ex', 'set' or 'normal'
func s:ClassifyEx(cmd) abort
  let c = substitute(a:cmd, '^[: \t]*', '', '')
  let nomods = 1
  while c =~# s:mods
    let c = substitute(c, s:mods, '', '')
    let nomods = 0
  endwhile
  if c =~# '^se\%[t]\s' || c =~# '^setl\%[ocal]\s' || c =~# '^setg\%[lobal]\s'
    return nomods && c !~# '[|<]' ? 'set' : ''
  endif
  let r = matchstr(c, s:range)
  let rest = strpart(c, len(r))
  if rest ==# ''
    return r =~# '\S' ? 'ex' : ''
  endif
  if r ==# '' && nomods && rest =~# '^norm\%[al]!\=\s'
    return 'normal'
  endif
  if rest =~# '^[<>&~*@]'
    let name = rest[0]
    let ok = 1
  else
    let name = matchstr(rest, '^\a\+')
    let ok = name =~# s:cmdpat
    if !ok && rest =~# '^s[^a-zA-Z0-9 |"]'
      let ok = 1
    elseif !ok && rest =~# '^s[cegiInp#lr&]\+\s*\d*$'
      let ok = 1
    endif
  endif
  if !ok | return '' | endif
  if c =~# '\\=' || c =~# '\<\%(call\|let\|exe\%[cute]\|echo\a*\|eval\|unlet\|func\%[tion]\|source\|so\|lua\|py\a*\|perl\|ruby\)\>'
        \ || c =~# '<SID>\|<SNR>\|<Cmd>' || rest =~# '^pu\%[t]!\=\s*=' || rest =~# '^ip\%[ut]!\=\s*='
    return ''
  endif
  return 'ex'
endfunc

func s:Frame() abort
  " call stack without the tracer frame and without the last line number
  let st = substitute(expand('<stack>'), '\.\.\%(<SNR>\d\+_\)\=\%(T_pre\|T_post\|Frame\).*$', '', '')
  return [substitute(st, '\[\d\+\]$', '', ''), len(split(st, '\.\.'))]
endfunc

func T_pre(lnum, kind, cmd) abort
  let [fr, depth] = s:Frame()
  if !empty(s:cur)
    if depth > s:cur.depth && stridx(fr, s:cur.frame) == 0
      let s:cur.nested = 1
      return
    endif
    let s:cur = {}
  endif
  let key = a:lnum
  let s:counts[key] = get(s:counts, key, 0) + 1
  if s:counts[key] > s:maxper
    return
  endif
  if type(a:cmd) != v:t_string
    return
  endif
  let kind = a:kind
  let cmd = a:cmd
  let xfail = 0
  if kind ==# 'beeps' || kind ==# 'fails' || kind ==# 'nobeep'
    let xfail = kind !=# 'nobeep'
    if cmd =~# '^\s*:*exe\%[cute]\s'
      try
        let cmd = eval(substitute(cmd, '^\s*:*exe\%[cute]\s\+', '', ''))
      catch
        return
      endtry
      if type(cmd) != v:t_string | return | endif
    endif
    let kind = 'ex'
  endif
  let typ = ''
  let keys = v:null
  if kind ==# 'normal' || kind ==# 'exe' || kind ==# 'ex'
    let cls = s:ClassifyEx(cmd)
    if cls ==# 'normal'
      let k = substitute(cmd, '^[: \t]*\%(sil\%[ent]\s\+\)*norm\%[al]!\=\s\+', '', '')
      let keys = s:Notation(k, 0)
      let typ = 'keys'
    elseif cls ==# 'ex' || cls ==# 'set'
      let c = substitute(cmd, '^[: \t]*', '', '')
      let keys = s:Notation(c, 1)
      if keys isnot v:null
        let keys = ':' .. keys .. '<CR>'
      endif
      let typ = cls
    else
      return
    endif
  elseif kind ==# 'feedkeys'
    let keys = s:Notation(cmd, 0)
    let typ = 'keys'
  else
    return
  endif
  if keys isnot v:null
    " round trip check against the harness' own expansion
    let raw = typ ==# 'keys' ? (kind ==# 'feedkeys' ? cmd : k) : ':' .. c .. "\r"
    try
      let back = s:Expand(keys)
    catch
      let back = ''
    endtry
    if typ ==# 'keys' && back !=# raw
      let keys = v:null
    endif
  endif
  let s:seq += 1
  let s:cur = {'seq': s:seq, 'func': get(g:, 'testfunc', ''), 'run': get(g:, 'run_nr', 1),
        \ 'lnum': a:lnum, 'kind': a:kind, 'typ': typ, 'xfail': xfail, 'keys': keys,
        \ 'frame': fr, 'depth': depth, 'pre': s:Snap(1)}
endfunc

func T_post() abort
  if empty(s:cur)
    return
  endif
  let [fr, depth] = s:Frame()
  if depth != s:cur.depth || fr !=# s:cur.frame
    return
  endif
  let s:cur.post = s:Snap(0)
  unlet s:cur.frame
  try
    call writefile([json_encode(s:cur)], s:out, 'a')
  catch
  endtry
  let s:cur = {}
endfunc
