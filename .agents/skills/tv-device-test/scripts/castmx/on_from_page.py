import mx; from mx import *
mx.OTHER = (10380, 9999)
import sys; mx.OTHER = (10380, int(sys.argv[1]))
n = 14
T = [("没在播", tv_idle), ("同一集在播@300", tv_same(True)), ("同一集停着@300", tv_same(False)), ("同一集在后台@300", tv_bg()), ("同部第2集在播", tv_ep(True)), ("同部第2集停着", tv_ep(False)),
     ("别的番在播", lambda: tv_other(True)()), ("别的番在后台", lambda: (tv_other(True)(), leave(TV))), ("Izuko 退到后台(没播)", tv_away()), ("Izuko 退到后台(第2集)", tv_away(EP2))]
for nm, tv in T:
    case(f"开-页播 | 手机页播第4集@600 | 电视 {nm}", both(ph_page(True), tv), watch=n if "退到" not in nm else 22); tv_back()
for nm, tv in [T[1], T[2], T[3], T[6], T[9]]:
    case(f"开-页停 | 手机页停第4集@600 | 电视 {nm}", both(ph_page(False), tv), watch=n if "退到" not in nm else 22); tv_back()
print("DONE")
