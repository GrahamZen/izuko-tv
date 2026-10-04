import sys; from mx2 import *
def tg(*gaps):
    t, r = 0.0, [(0, 'toggle')]
    for g in gaps: t += g; r.append((t, 'toggle'))
    return r
ONLY = sys.argv[2:]
def c(n, *a, **k):
    if not ONLY or any(o in n for o in ONLY): ecase(n, *a, **k)
O = (10380, int(sys.argv[1])); T = [(0, "toggle")]
def back(): psh("input keyevent 4; sleep 0.5; input keyevent 4")   # 关面板再退出播放页
c("手机刚点开还在找源(1 秒)就开 | 电视没在播", ph_none, [(0, ph_ep(EP)), (0.6, flip)], want=(True, None, None))
c("手机刚点开还在找源(1 秒)就开 | 电视同一集在播@300", tv_same(True), [(0, ph_ep(EP)), (0.6, flip)], want=(True, None, None))
c("手机刚换第2集(0.3 秒)就开 | 电视没在播", ph_page(True), [(0, ph_ep(EP2)), (0.3, flip)], want=(True, None, None))
c("手机刚换第2集(0.3 秒)就开 | 电视第4集在播@300", both(ph_page(True), tv_same(True)), [(0, ph_ep(EP2)), (0.3, flip)], want=(True, None, None))
c("开了 1 秒后手机换第2集 | 电视没在播", ph_page(True), [(0, "toggle"), (1, ph_ep(EP2))], want=(True, None, None))
c("开了 1 秒后电视被换到第3集 | 电视没在播", ph_page(True), [(0, "toggle"), (1, tv_play(EP3))], want=(True, None, None))
c("开了 1 秒后手机退出播放页 | 电视没在播", ph_page(True), [(0, "toggle"), (1, back)], want=(True, None, 600000))
c("开了 1 秒后手机暂停 | 电视没在播", ph_page(True), [(0, "toggle"), (1, lambda: PH.post("api/player/control", action="pause"))], want=(False, False, 600000))
def pause_while_tv_loads():
    end = time.time() + 25
    while time.time() < end:
        x = TV.snap()
        if x.get("on") and x["ep"] == EP: PH.post("api/player/control", action="pause"); return
        time.sleep(0.2)
c("开了以后电视正在找源时手机暂停 | 电视没在播", ph_page(True), [(0, "toggle"), (1, pause_while_tv_loads)], want=(False, False, 600000))
c("关了 1 秒后手机退出播放页 | 电视在播", cast_page(True), [(0, "toggle"), (1, back)], want=(False, None, 600000))
c("关了 1 秒后手机换第2集 | 电视在播", cast_page(True), [(0, "toggle"), (1, ph_ep(EP2))], want=(False, True, None))
c("开着时电视自己换第2集, 5 秒后关 | 电视在播", cast_page(True), [(0, tv_play(EP2)), (6, "toggle")], want=(False, True, None))
c("手机跳到 900 后 0.3 秒关 | 电视在播", cast_page(True), [(0, lambda: PH.post("api/player/control", action="seek", ms=900000)), (0.3, "toggle")], want=(False, True, 900000))
c("手机按暂停后 0.2 秒关 | 电视在播", cast_page(True), [(0, lambda: PH.post("api/player/control", action="pause")), (0.2, "toggle")], want=(False, False, 600000))
print('不符合:', FAILS); print('DONE')
