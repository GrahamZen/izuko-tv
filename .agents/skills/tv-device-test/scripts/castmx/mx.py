"""投屏切换矩阵驱动: 摆好手机与电视的状态 -> 拨「播放到电视」-> 两头采样, 只打印变化."""
import json, os, subprocess, sys, threading, time, urllib.parse, urllib.request
S = os.environ["CASTMX_STATE"]   # 放两边控制台地址的目录: rtv/url (电视) 与 rph/url (手机), 见 SKILL.md
P = "io.github.grahamzen.anime.tv.debug2"
TVS, PHS = os.environ.get("CASTMX_TV", "10.0.0.203:5555"), os.environ.get("CASTMX_PHONE", "emulator-5562")
SUBJ, EP, EP2, EP3 = 78406, 319308, 319306, 319307
_opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))

class Con:
    def __init__(s, name, f): s.name, s.base = name, open(f).read().strip()
    def get(s, path, timeout=8):
        with _opener.open(s.base + path, timeout=timeout) as r: return json.loads(r.read())
    def post(s, path, timeout=12, **f):
        q = urllib.request.Request(s.base + path, data=urllib.parse.urlencode(f).encode(), method="POST")
        try:
            with _opener.open(q, timeout=timeout) as r: return json.loads(r.read())
        except urllib.error.HTTPError as e: return {"ok": False, "http": e.code, "message": e.read().decode("utf-8", "replace")[:120]}
    def snap(s):
        try: d = s.get("api/player")
        except Exception as e: return {"err": type(e).__name__}
        p = d.get("playback") or {}
        return dict(on=bool(d.get("available")), bg=bool(d.get("background")), subj=p.get("subjectId") or d.get("subjectId"), ep=p.get("episodeId"),
                    st=p.get("status"), pwr=p.get("playWhenReady"), playing=p.get("playing"), buf=p.get("buffering"), pos=p.get("position") or 0,
                    sess=(d.get("session") or {}).get("text"))
TV, PH = Con("TV", S + "/rtv/url"), Con("PH", S + "/rph/url")
NAMES = {319308: "4", 319306: "2", 319307: "3", 319309: "5", 318132: "1", 319310: "6"}

def adb(serial, *a, **k): return subprocess.run(["adb", "-s", serial, *a], capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=k.get("timeout", 20)).stdout
def psh(cmd): return adb(PHS, "shell", cmd)
def cast_on(): return '"enabled":false' not in psh(f"run-as {P} cat files/tv-remote.json")

def brief(x):
    if "err" in x: return x["err"]
    if not x["on"]: return "无"
    ep = NAMES.get(x["ep"], x["ep"]) if x["subj"] == SUBJ else f"别的番{x['subj']}/{x['ep']}"
    play = "播" if x["playing"] else ("要播" if x["pwr"] else "停")
    return f"{ep}集{'后台' if x['bg'] else ''} {x['st']}{'缓冲' if x['buf'] else ''} {play}"
def key(x): return brief(x)

def until(con, cond, timeout, what):
    end = time.time() + timeout
    while time.time() < end:
        x = con.snap()
        if "err" not in x and cond(x): return x
        time.sleep(0.25)
    raise RuntimeError(f"{con.name} 等不到: {what}; 现在 {brief(con.snap())}")

def ui():
    d = PH.get("api/debug/ui"); return d["windows"]
def panel_switch():
    for w in ui():
        if w["kind"] == "activity": continue
        for e in w.get("elements", []):
            if "checked" in e and e["bounds"][0] > 700:
                b = e["bounds"]; return ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2, e["checked"])
    return None
def element(match):
    for w in ui():
        for e in w.get("elements", []):
            if match(e): b = e["bounds"]; return ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)
def on_page(): return element(lambda e: "Send a danmaku" in e.get("text", "")) is not None
def open_panel():
    if not panel_switch() and not on_page(): return 829, 2088, "on" if cast_on() else "off"  # 常驻条上的投屏键: 点了直接切换
    for _ in range(5):
        s = panel_switch()
        if s: time.sleep(0.5); return panel_switch() or s
        if any(w["kind"] == "popup" for w in ui()): psh("input keyevent 4"); time.sleep(0.6)
        if on_page():
            cast = lambda: element(lambda e: e.get("desc") == "Play on TV")
            at = cast()
            if not at: psh("input tap 300 560"); time.sleep(0.6); at = cast()
            if at: psh(f"input tap {at[0]} {at[1]}")
        else: psh("input tap 829 2088")
        time.sleep(1.3)
    raise RuntimeError("打不开电视面板")
def close_panel():
    if panel_switch(): psh("input keyevent 4"); time.sleep(0.7)
def set_cast(on):
    if cast_on() == on: return
    x, y, _ = open_panel(); psh(f"input tap {x} {y}"); time.sleep(0.8)
    if cast_on() != on: raise RuntimeError("开关没拨动")

def close_player(con):
    """关掉播放器, 连着 3 秒都没有会话才算关干净 (刚关投屏时手机会晚一点才把小窗接回来)"""
    clear = None; end = time.time() + 30
    while time.time() < end:
        x = con.snap()
        if x.get("on"): clear = None; con.post("api/player/close", subject=x["subj"], episode=x["ep"] or 0); time.sleep(0.8); continue
        clear = clear or time.time()
        if time.time() - clear > 3: return
        time.sleep(0.4)
def play_at(con, ep, pos, playing, subj=SUBJ):
    con.post("api/player/play", subject=subj, episode=ep)
    until(con, lambda x: x["subj"] == subj and x["ep"] == ep and x["st"] == "ready" and not x["bg"] and x["pos"] > 0, 60, f"播起 {ep}")
    time.sleep(1.5)   # 续播 (RememberPlayProgressExtension) 装好约 1 秒后跳到记下的位置, 早于它的 seek 会被拉回去
    for _ in range(4):
        con.post("api/player/control", action="seek", ms=pos); time.sleep(0.8)
        x = con.snap()
        if abs(x["pos"] - pos) < 6000: break
    con.post("api/player/control", action="play" if playing else "pause")
    until(con, lambda x: abs(x["pos"] - pos) < 15000 and (x["pwr"] if playing else not x["pwr"]), 25, f"到 {pos}")

def leave(con):
    """退出播放页, 会话留在后台"""
    if con is TV: adb(TVS, "shell", "input keyevent 4")
    else: close_panel(); psh("input keyevent 4")
    time.sleep(1.5)

class Watch:
    def __init__(s, t0): s.t0, s.rows, s.stop = t0, {"TV": [], "PH": []}, False; s.th = [threading.Thread(target=s.run, args=(c,), daemon=True) for c in (TV, PH)]; [t.start() for t in s.th]
    def run(s, con):
        while not s.stop:
            x = con.snap(); s.rows[con.name].append((time.time() - s.t0, x)); time.sleep(0.25)
    def end(s):
        s.stop = True; [t.join(5) for t in s.th]
        ev = []
        for n, rows in s.rows.items():
            last = None
            for t, x in rows:
                jump = last and "err" not in x and "err" not in last[1] and x["on"] and last[1]["on"] and abs(x["pos"] - last[1]["pos"]) > 4000
                if last is None or key(x) != key(last[1]) or jump: ev.append((t, n, x))
                last = (t, x)
        ev.sort(key=lambda e: e[0])
        for t, n, x in ev: print(f"    {t:5.1f}s {n} {brief(x)} @{x.get('pos', 0) / 1000:.0f}s {x.get('sess') or ''}")
        # 两边一起出声多久
        both, a, b = 0.0, s.rows["TV"], s.rows["PH"]
        def at(rows, t):
            c = [x for (tt, x) in rows if tt <= t]; return c[-1] if c else {}
        t = 0.0; end = min(a[-1][0], b[-1][0])
        while t < end:
            if at(a, t).get("playing") and at(b, t).get("playing") and not s.casting(t): both += 0.25
            t += 0.25
        tv, ph = a[-1][1], b[-1][1]
        print(f"    结束: 电视 {brief(tv)} @{tv.get('pos', 0) / 1000:.0f}s | 手机 {brief(ph)} @{ph.get('pos', 0) / 1000:.0f}s | 投屏{'开' if cast_on() else '关'} | 投屏关着而两边都在播 {both:.1f}s")
        return tv, ph
    cast_marks = ()
    def casting(s, t):
        v = s.cast0
        for tt, on in s.cast_marks:
            if t >= tt: v = on
        return v

def toggles(gaps, watch=20):
    """拨 len(gaps)+1 次, 之间隔 gaps 秒; 返回结束时两头的样子"""
    x, y, state = open_panel(); on = state == "on"
    w = Watch.__new__(Watch); w.cast0 = on
    marks, t = [], 0.0
    for g in [0] + list(gaps): t += g; on = not on; marks.append((t, on))
    w.cast_marks = marks
    cmd = f"input tap {x} {y}" + "".join(f"; sleep {g}; input tap {x} {y}" for g in gaps)
    Watch.__init__(w, time.time())
    psh(cmd); time.sleep(watch)
    return w.end()

def reset():
    close_panel(); set_cast(False); close_panel()
    if on_page(): psh("input keyevent 4"); time.sleep(1)
    close_player(PH); close_player(TV)

def case(name, setup, gaps=(), watch=20, before=None):
    print(f"\n### {name}", flush=True)
    try:
        reset(); setup()
        print(f"    开始: 电视 {brief(TV.snap())} @{TV.snap().get('pos', 0) / 1000:.0f}s | 手机 {brief(PH.snap())} @{PH.snap().get('pos', 0) / 1000:.0f}s | 投屏{'开' if cast_on() else '关'}")
        if before: before()
        toggles(gaps, watch)
    except Exception as e: print("    !! 没跑成:", e)
    sys.stdout.flush()

# ---- 电视的几种样子 (投屏关着时摆好) ----
OTHER = None  # (subject, episode), 由各组脚本填
def tv_idle(): pass
def tv_same(playing, pos=300000): return lambda: play_at(TV, EP, pos, playing)
def tv_ep(playing, ep=EP2, pos=200000): return lambda: play_at(TV, ep, pos, playing)
def tv_other(playing, pos=200000): return lambda: play_at(TV, OTHER[1], pos, playing, subj=OTHER[0])
def tv_bg(ep=EP, pos=300000):
    def f(): play_at(TV, ep, pos, True); leave(TV)
    return f
def tv_away(ep=None):
    def f():
        if ep: play_at(TV, ep, 300000, True)
        adb(TVS, "shell", "input keyevent 3"); time.sleep(2)
    return f
def tv_back():
    if TV.get("api/notice").get("away"): adb(TVS, "shell", "am", "start", "-n", subprocess.run(["adb", "-s", TVS, "shell", "cmd", "package", "resolve-activity", "--brief", "-c", "android.intent.category.LEANBACK_LAUNCHER", P], capture_output=True, text=True).stdout.split()[-1]); time.sleep(3)
# ---- 手机的几种样子 ----
def ph_none(): pass
def ph_page(playing, ep=EP, pos=600000): return lambda: play_at(PH, ep, pos, playing)
def ph_mini(playing, ep=EP, pos=600000):
    def f(): play_at(PH, ep, pos, playing); leave(PH)
    return f
def both(ph, tv):
    def f(): tv(); ph()
    return f
