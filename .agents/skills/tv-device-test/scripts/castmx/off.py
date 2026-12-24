import sys; from mx2 import *
def tg(*gaps):
    t, r = 0.0, [(0, 'toggle')]
    for g in gaps: t += g; r.append((t, 'toggle'))
    return r
ONLY = sys.argv[2:]
def c(n, *a, **k):
    if not ONLY or any(o in n for o in ONLY): ecase(n, *a, **k)
O = (10380, int(sys.argv[1])); T = [(0, "toggle")]
PP, PS, TO = (False, True, 600000), (False, False, 600000), (True, True, 600000)
for nm, ph in [("手机页", cast_page), ("手机小窗", cast_mini)]:
    c(f"关-{nm} | 电视在播@600", ph(True), T, want=PP)
    c(f"关-{nm} | 电视停着@600", ph(False), T, want=PS)
    c(f"关-{nm} | 电视退出了播放页(后台)", lambda: (ph(True)(), leave(TV)), T, want=(False, None, None))
    c(f"关-{nm} | 电视上播放器关掉了 2 秒", lambda: (ph(True)(), tv_close(), time.sleep(2)), T, want=(False, None, None))
    c(f"关-{nm} | 电视刚被换到同部第2集(0.2 秒)", ph(True), [(0, tv_play(EP2)), (0.2, "toggle")], want=(True, True, None))
    c(f"关-{nm} | 电视刚被换到别的番(0.2 秒)", ph(True), [(0, tv_play(O[1], O[0])), (0.2, "toggle")], want=(True, True, None))
    c(f"关-{nm} | 电视 Izuko 退到后台", lambda: (ph(True)(), adb(TVS, "shell", "input keyevent 3"), time.sleep(2)), T, want=(False, None, None))
c("关-手机页 | 手机刚点下一集(0.3 秒), 电视还没换过去", cast_page(True), [(0, ph_ep(EP2)), (0.3, flip)], want=(False, True, None))
c("关-手机没弹窗跟着 | 电视在播", cast_quiet(True), T, want=(True, None, 600000, False))
c("关-手机没弹窗跟着 | 电视停着", cast_quiet(False), T, want=(False, None, 600000, False))
c("关-手机没弹窗跟着 | 电视后台会话", cast_quiet(True, bg=True), T, want=(False, None, None, False))
print('不符合:', FAILS); print('DONE')
