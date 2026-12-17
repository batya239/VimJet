"""Replace mode (R, gR) and the r command."""
from lib import place, slug

AREA = "insert"
TAGS = ["replace"]
NOTES = "R with <BS> restoring text, counts, past end of line, <CR>, tabs, multi-byte; gR virtual replace; r with counts, r<CR>, r<Tab>, r on multi-byte, r in Visual; dot repeat"

B = ["abc def ghi", "\tx\ty", "", "日本語 é"]
POS = [(0, 0), (0, 5), (0, 10), (1, 0), (1, 1), (2, 0), (3, 1), (3, 4)]
KEYS = ["Rxy<Esc>", "RXYZW<Esc>", "Rxy<BS><Esc>", "Rxy<BS><BS><BS><Esc>", "Rx<CR>y<Esc>", "R<CR><Esc>", "R<BS><Esc>", "2Rxy<Esc>",
        "3Rx<Esc>", "R<Tab><Esc>", "Rx<Left>y<Esc>", "Rxy<Esc>.", "Rxy<Esc>u", "Rxy<Esc>j.", "R<Del><Esc>", "Rx<C-w><Esc>",
        "Rxyz<C-u><Esc>", "Rxy", "R日<Esc>", "Rx<Insert>y<Esc>", "Rx<C-o>ly<Esc>", "R<Right>x<Esc>", "Rx<CR>y<BS><BS><BS><Esc>",
        "gRxy<Esc>", "gR<Tab><Esc>", "gRxyzw<BS><BS><Esc>", "gRx<CR>y<Esc>", "2gRxy<Esc>", "gRxy<Esc>.", "gRxy",
        "rx", "3rx", "20rx", "r<CR>", "2r<CR>", "r<Tab>", "r<Space>", "r日", "2r日", "rx.", "rxl.", "3rxw.", "rxu", "r<Esc>",
        "3r<Esc>x", "rx2.", "vlrx", "Vrx", "<C-v>jrx", "vjr<CR>", "veru", "r<C-e>", "r<C-y>", "r<C-k>e:", "gr x<Esc>".replace(" ", ""),
        "3grx", "gr<Tab>", "r~", "r<lt>"]


def build(s):
    for l, c in POS:
        b = place(B, l, c)
        for keys in KEYS:
            s.m("%s-%d.%d" % (slug(keys), l + 1, c + 1), b, keys)
    s.thin(0.5)
    for opts in (["expandtab"], ["tabstop=4"], ["autoindent"], ["softtabstop=4", "expandtab"]):
        for keys in ("r<Tab>", "3r<Tab>", "R<Tab><Tab><Esc>", "gR<Tab><Esc>", "R<Tab><BS><Esc>", "r<CR>", "wr<CR>", "gRab<CR>c<Esc>"):
            s.m("opt-%s-%s" % (slug(",".join(opts)), slug(keys)), ["  ‸abc def ghi", "\tx"], keys, ["option"], options=opts)
    s.c("R-bs-stops-at-start", ["ab‸cdef"], "Rxy<BS><BS><BS><BS><Esc>", [])
    s.c("R-bs-restores-original", ["‸abcdef"], "Rxyz<BS><BS><Esc>", [])
    s.c("R-past-eol-appends", ["a‸b"], "Rxyz<Esc>", [])
    s.c("R-count-past-eol", ["a‸b"], "3Rxy<Esc>", [])
    s.c("R-count-inside-line", ["‸abcdefghij"], "3Rxy<Esc>", [])
    s.c("R-cr-does-not-replace", ["a‸bcd"], "R<CR>x<Esc>", [])
    s.c("R-tab-replaces-one-char", ["a‸bcd"], "R<Tab><Esc>", [])
    s.c("gR-tab-keeps-layout", ["a‸\tb"], "gRxy<Esc>", ["gR"])
    s.c("gR-over-tab-wide", ["‸\tb"], "gRxyzwvuts<Esc>", ["gR"])
    s.c("gR-bs-restores", ["‸\tb"], "gRxy<BS><BS><Esc>", ["gR"])
    s.c("R-wide-char-over-narrow", ["‸abcd"], "R日本<Esc>", ["multibyte"])
    s.c("R-narrow-over-wide", ["‸日本語"], "Rab<Esc>", ["multibyte"])
    s.c("gR-narrow-over-wide", ["‸日本語"], "gRa<Esc>", ["multibyte", "gR"])
    s.c("R-registers-dot", ["‸abcdef"], "Rxy<Esc>", ["register-dot"])
    s.c("R-then-undo-all", ["‸abcdef"], "Rxy<Esc>u", ["undo"])
    s.c("R-mode-recorded", ["‸abcdef"], "Rx", [])
    s.c("gR-mode-recorded", ["‸abcdef"], "gRx", [])
    s.c("R-ctrl-o-mode", ["‸abcdef"], "Rx<C-o>", [])
    s.c("r-count-too-big-fails", ["ab‸cd"], "3rx", ["expect-fail"])
    s.c("r-count-exact", ["ab‸cd"], "2rx", [])
    s.c("r-cr-count-replaces-n-with-one-break", ["a‸bcde"], "3r<CR>", [])
    s.c("r-cr-autoindent", ["  a‸bcde"], "r<CR>", ["autoindent"], options=["autoindent"])
    s.c("r-cursor-on-last-replaced", ["‸abcde"], "3rx", [])
    s.c("r-empty-line-fails", ["‸"], "rx", ["expect-fail"])
    s.c("r-digraph", ["‸abc"], "r<C-k>a:", ["digraph"])
    s.c("r-visual-block-short-line", ["‸abcd", "a", "abcd"], "l<C-v>jjlrx", ["visual"])
    s.c("r-visual-multibyte", ["‸日本語"], "vlré", ["visual", "multibyte"])
    s.c("r-visual-linewise-keeps-empty", ["‸ab", "", "cd"], "Vjjrx", ["visual"])
