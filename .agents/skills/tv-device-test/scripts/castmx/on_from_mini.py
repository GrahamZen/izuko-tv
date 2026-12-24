import sys, mx; from mx2 import *
mx.OTHER = (10380, int(sys.argv[1])); ONLY = sys.argv[2:]; T = [(0, "toggle")]
def ot(): tv_other(True)()
idle=("没在播", tv_idle); sp=("同一集在播@300", tv_same(True)); ss=("同一集停着@300", tv_same(False)); bg=("同一集在后台@300", tv_bg()); e2=("同部第2集在播", tv_ep(True))
o=("别的番在播", ot); obg=("别的番在后台", lambda: (ot(), leave(TV))); aw=("Izuko 退到后台(没播)", tv_away()); aw2=("Izuko 退到后台(第2集)", tv_away(EP2))
def run(tag, ph, tvs, want):
    for nm, tv in tvs:
        n = f"开-{tag} | 电视 {nm}"
        if not ONLY or any(k in n for k in ONLY): ecase(n, both(ph, tv), T, 28 if "退到" in nm else 20, want=want(nm) if callable(want) else want)
run("小窗播 | 手机小窗播第4集@600", ph_mini(True), [idle, sp, ss, bg, e2, o, aw], (True, None, 600000))
# 停着的: 电视上什么也没有才把这一集交过去 (照样停着); 有的话电视不动, 手机改成跟着它
STAY = {idle[0]: (False, None, 600000), sp[0]: (True, None, 300000), ss[0]: (False, None, 300000), bg[0]: (False, None, None), e2[0]: (True, None, None), o[0]: (True, None, None)}
run("小窗停 | 手机小窗停第4集@600", ph_mini(False), [idle, sp, ss, bg, e2, o], STAY.get)
# 手机没有会话: 电视照旧, 手机跟着写
run("没会话 | 手机没在播", ph_none, [idle, sp, ss, bg, o, obg, aw2], lambda nm: ("在播" in nm and "没" not in nm, None, None))
print("不符合:", FAILS); print("DONE")
