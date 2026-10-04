"""关投屏与时序组: 事件表 [(秒, 'toggle' | 函数)], 面板先开好再开始计时."""
import mx; from mx import *
def run_events(events, watch):
    x, y, state = open_panel(); in_panel = panel_switch() is not None
    for _ in range(12):   # 面板内容还在长 (同步、附近的电视几行陆续出来): 等开关不动了
        if not in_panel: break
        time.sleep(0.5); s2 = panel_switch() or (x, y, state)
        if s2[:2] == (x, y): break
        print(f"    (开关挪了: {x},{y} -> {s2[0]},{s2[1]})"); x, y, state = s2
    on = state == "on"
    w = Watch.__new__(Watch); w.cast0 = on; marks = []
    for t, e in events:
        if e == "toggle": on = not on; marks.append((t, on))
    w.cast_marks = marks
    # 连着的 toggle 放进一条 adb shell 里, 间隔才准; 函数另起线程按时间跑
    Watch.__init__(w, time.time()); t0 = time.time()
    tg = [t for t, e in events if e == "toggle"]
    def taps():
        cmd, last = [], 0.0
        if in_panel and all(b - a >= 1 for a, b in zip(tg, tg[1:])) and len(tg) > 1:   # 隔得开的每下都点开关此刻的位置, 同人手
            px = (x, y)
            for t in tg:
                time.sleep(max(0, t0 + t - 0.35 - time.time())) if t else None
                if t:
                    p = panel_switch()
                    if not p: print(f"    !! {t}s 时面板不在"); continue
                    if p[:2] != px: print(f"    (开关挪了: {px} -> {p[:2]})"); px = p[:2]
                    time.sleep(max(0, t0 + t - time.time()))
                psh(f"input tap {px[0]} {px[1]}")
            return
        for t in tg:
            if t > last: cmd.append(f"sleep {t - last:.2f}")
            cmd.append(f"input tap {x} {y}"); last = t
        if cmd: psh("; ".join(cmd))
    ths = [threading.Thread(target=taps)]
    for t, e in events:
        if e != "toggle": ths.append(threading.Thread(target=lambda t=t, e=e: (time.sleep(max(0, t0 + t - time.time())), e())))
    [t.start() for t in ths]; [t.join() for t in ths]
    settle(w, watch); return w.end()
def busy(x): return "err" in x or (x.get("on") and (x["st"] in ("idle", "opening", None) or x["buf"]))
def settle(w, watch):
    """最后一下之后至少看 8 秒; 两头都装好、样子 5 秒没变就收工, 最多 watch 秒"""
    t1 = time.time()
    while time.time() - t1 < watch:
        time.sleep(0.5)
        if time.time() - t1 < 8: continue
        now = time.time() - w.t0; ok = True
        for rows in w.rows.values():
            r = [x for (t, x) in rows if t > now - 5]
            ok = ok and r and not busy(r[-1]) and len({key(x) for x in r}) == 1
        if ok: return
FAILS = []
def judge(name, w, want):
    """want = (电视在播?, 手机在播?, 起点毫秒[, 手机有会话?]): 问号处 None = 不管; 位置照在播的那一头 (都停着看手机, 投屏时看电视)"""
    tv, ph = w; bad = []
    for who, x, p in (("电视", tv, want[0]), ("手机", ph, want[1])):
        if p is not None and bool(x.get("on") and (x.get("playing") or x.get("pwr"))) != p:   # 缓冲着也算在播: 片源站慢不归开关管
             bad.append(f"{who}应{'播' if p else '停'}, 实际 {brief(x)}")
    if len(want) > 3 and bool(ph.get("on")) != want[3]: bad.append(f"手机应{'有' if want[3] else '没有'}会话, 实际 {brief(ph)}")
    if want[2] is not None:
        x = tv if (want[0] or (want[1] is None)) else ph
        if not (want[2] - 6000 <= x.get("pos", 0) <= want[2] + 45000): bad.append(f"位置应在 {want[2] // 1000}s 起, 实际 {x.get('pos', 0) // 1000}s")
    print("    判定:", "符合" if not bad else "不符合 -- " + "; ".join(bad))
    if bad: FAILS.append(name)
def ecase(name, setup, events, watch=40, want=None):
    print(f"\n### {name}", flush=True)
    try:
        tv_back(); reset(); setup()
        a, b = TV.snap(), PH.snap()
        print(f"    开始: 电视 {brief(a)} @{a.get('pos', 0) / 1000:.0f}s | 手机 {brief(b)} @{b.get('pos', 0) / 1000:.0f}s | 投屏{'开' if cast_on() else '关'}")
        r = run_events(events, watch)
        if want: judge(name, r, want)
    except Exception as e: print("    !! 没跑成:", repr(e))
    sys.stdout.flush()
def flip():
    """同人手: 换了页面板会关掉, 先看面板在不在, 不在就在播放页上点投屏键打开再拨"""
    p = panel_switch() or open_panel(); psh(f"input tap {p[0]} {p[1]}")
# ---- 投屏开着的摆法 ----
def cast_page(playing=True, pos=600000, ep=EP):
    def f():
        set_cast(True); close_panel()
        PH.post("api/player/play", subject=SUBJ, episode=ep)
        until(TV, lambda x: x["ep"] == ep and x["st"] == "ready" and not x["buf"] and not x["bg"], 35, "电视播起")
        for _ in range(4):
            TV.post("api/player/control", action="seek", ms=pos); time.sleep(0.8)
            if abs(TV.snap()["pos"] - pos) < 6000: break
        TV.post("api/player/control", action="play" if playing else "pause")
        until(PH, lambda x: x["ep"] == ep and abs(x["pos"] - pos) < 15000 and (x["playing"] if playing else not x["pwr"]), 20, "手机跟上")
    return f
def cast_mini(playing=True): return lambda: (cast_page(playing)(), leave(PH))
def cast_quiet(playing=True, bg=False):
    def f():
        play_at(TV, EP, 600000, playing)
        if bg: leave(TV)
        set_cast(True)
        until(PH, lambda x: x["on"] and x["ep"] == EP, 15, "手机跟着电视建会话"); time.sleep(1)
    return f
def tv_play(ep=EP2, subj=SUBJ): return lambda: TV.post("api/player/play", subject=subj, episode=ep)
def tv_ctl(a, **k): return lambda: TV.post("api/player/control", action=a, **k)
def ph_ep(ep): return lambda: PH.post("api/player/play", subject=SUBJ, episode=ep)
def tv_close(): 
    x = TV.snap(); TV.post("api/player/close", subject=x["subj"], episode=x["ep"])
