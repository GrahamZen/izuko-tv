import sys; from mx2 import *
def tg(*gaps):
    t, r = 0.0, [(0, 'toggle')]
    for g in gaps: t += g; r.append((t, 'toggle'))
    return r
ONLY = sys.argv[2:]
def c(n, *a, **k):
    if not ONLY or any(o in n for o in ONLY): ecase(n, *a, **k)
TVP, PHP = (True, None, 600000), (False, True, 600000)
for nm, ph in [("手机页", cast_page), ("手机小窗", cast_mini)]:
    for gaps in [(0.3,), (1,), (3,), (0.3, 0.3), (1, 1)]:
        c(f"连拨 {gaps} | {nm}, 投屏开着 | 电视在播", ph(True), tg(*gaps), want=TVP if len(gaps) % 2 else PHP)
print('不符合:', FAILS); print('DONE')
