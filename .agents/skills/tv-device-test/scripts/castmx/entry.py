"""进应用时电视会不会自己播: 各种进法, 全程不点播放"""
import sys, subprocess; from mx2 import *
MAIN = P + "/me.him188.ani.android.activity.MainActivity"
def home(): psh("input keyevent 3"); time.sleep(1.5)
def launch(): psh(f"am start -n {MAIN} -a android.intent.action.MAIN -c android.intent.category.LAUNCHER")
def kill():
    psh(f"run-as {P} sh -c \"kill -9 $(pidof {P})\"" if False else f"p=$(pidof {P}); run-as {P} kill -9 $p"); time.sleep(1.5); left = psh(f"pidof {P}").strip(); print("    进程:", "还在 " + left if left else "已被回收", flush=True)
def fwd(): subprocess.run(["adb", "-s", PHS, "forward", "tcp:41994", "tcp:41893"], capture_output=True)
def link(on): subprocess.run(["adb", "-s", PHS, "reverse"] + (["tcp:41993", "tcp:41993"] if on else ["--remove", "tcp:41993"]), capture_output=True)
def watch_tv(sec, label):
    """只看电视 (手机此时可能还没起来), 播起来就记下"""
    t0, last, hit = time.time(), None, None
    while time.time() - t0 < sec:
        x = TV.snap(); b = brief(x)
        if b != last: print(f"    {time.time() - t0:5.1f}s TV {b} @{x.get('pos', 0) / 1000:.0f}s", flush=True); last = b
        if x.get("on") and (x.get("playing") or x.get("pwr")) and hit is None: hit = time.time() - t0
        time.sleep(0.3)
    try: p = brief(PH.snap())
    except Exception as e: p = "?"
    print(f"    手机: {p}\n    判定: {label}", "不符合 -- 电视自己播了" if hit is not None else "符合 (电视没动)", flush=True)
def tv_quiet():
    close_player(TV); until(TV, lambda x: not x["on"], 8, "电视没在播")
CASES = {
 "A 播放页被回收后再进 | 电视没在播": "A", "A2 播放页被回收后再进 | 电视停在别的一集": "A2", "A3 小窗被回收后再进": "A3",
 "B 点播放时电视连不上, 退到后台, 电视连上后再进": "B", "C 电视退出了播放页(后台), 手机界面重建": "C", "D 冷启动在首页": "D",
 "E 冷启动在首页 | 电视有后台会话": "E", "F 冷启动在首页 | 电视停在播放页": "F", "G 小窗留着退到后台, 电视上关掉播放器, 再进应用": "G", "H 播放页留着退到后台, 电视上关掉播放器, 再进应用": "H",
 "I 恢复出来的播放页上点「在电视上播放此集」": "I", "J 连不上时点播放, 10 秒内电视连上(该播)": "J"}
def run(k):
    tv_back(); reset(); link(True)
    if k in ("A", "A2", "A3"):
        cast_page(True)()
        if k == "A3": leave(PH)
        home(); tv_quiet()
        if k == "A2": play_at(TV, EP2, 200000, False)
        kill(); launch(); fwd(); watch_tv(22, k)
    elif k == "B":
        set_cast(True); close_panel(); link(False); time.sleep(4)
        PH.post("api/player/play", subject=SUBJ, episode=EP); time.sleep(5); home(); time.sleep(GAP); link(True); launch(); watch_tv(22, k)
    elif k == "C":
        cast_page(True)(); leave(TV); time.sleep(1); psh("cmd uimode night yes; sleep 1; cmd uimode night no"); watch_tv(10, k + " 深浅色切换")
        psh("settings put system accelerometer_rotation 0; settings put system user_rotation 1"); time.sleep(4); psh("settings put system user_rotation 0"); watch_tv(10, k + " 转屏")
    elif k == "D":
        cast_page(True)(); leave(PH); PH.post("api/player/close", subject=SUBJ, episode=EP); tv_quiet(); home(); psh(f"am force-stop {P}"); launch(); fwd(); watch_tv(20, k)
    elif k in ("E", "F"):
        cast_page(True)(); leave(PH); PH.post("api/player/close", subject=SUBJ, episode=EP); tv_quiet()
        play_at(TV, EP, 300000, False)
        if k == "E": leave(TV)
        home(); psh(f"am force-stop {P}"); launch(); fwd(); watch_tv(16, k)
    elif k in ("G", "H"):
        cast_page(True)()
        if k == "G": leave(PH)
        home(); tv_quiet(); time.sleep(8); launch(); watch_tv(14, k)
    elif k == "I":
        cast_page(True)(); home(); tv_quiet(); kill(); launch(); fwd(); watch_tv(10, k + " 点之前")
        at = element(lambda e: "Play this episode on TV" in (e.get("text") or "") + (e.get("desc") or "") or "Play on the TV" in (e.get("text") or ""))
        print("    按钮:", at); psh(f"input tap {at[0]} {at[1]}"); watch_tv(12, k + " 点之后(该播)")
    elif k == "J":
        set_cast(True); close_panel(); link(False); time.sleep(4)
        PH.post("api/player/play", subject=SUBJ, episode=EP); time.sleep(8); link(True); watch_tv(16, k)
GAP = int(sys.argv[1])
only = sys.argv[2:]
for n, k in CASES.items():
    if only and k not in only: continue
    print(f"\n### {n}", flush=True)
    try: run(k)
    except Exception as e: print("    !! 没跑成:", repr(e), flush=True)
link(True)
