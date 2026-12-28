# 订阅的交互走查: 收藏菜单、订阅弹窗 (同系列、新作通知)、引导、「N 部作品已有版本」通知与逐部查看弹窗 (版本、下载「不下载 / 自动下载」、选集)、
# 订阅页三格与卡上那一行、订阅详情 (版本那一行、「已查到版本 · 查看」那一行、每集一行照 J7 十种阶段、下载管理)、版本列表、
# 出了问题 (一部一条, 按集写: 断更、下载失败)、取消订阅、收藏通知 (两侧)、设置「订阅」(两类作品「不下载 / 自动下载」、断更等待时间) 与导入收藏、
# 新作通知、自动下载暂停.
#
# 和别的会话共用一台设备时 (别人也在订、在下) 设 WALK_SHARED=1: 不清整机的订阅 (api/debug/subscribe/clear、api/debug/prep/clean 都会清掉别人的),
# 只取消清单自己那几部 (TEST_SUBJECTS); 不改版本偏好 (改了别人那几部「已查到版本」里的会当场重挑), 要改偏好的几步跳过; 只改流程自己要的整机设置,
# 结尾改回出厂. 两类默认 (unfinished.mode / finished.mode) 别的会话订作品时照它定下载开关: 跑前跟他们说一声.
#
#   uv run python -I <main>/.agents/skills/web-console-test/scripts/walk.py .agents/skills/web-console-test/walks/subscription.py --out <目录>
#
# 行为以产品设计 docs/contributing/code/media/subscription-design.md 为准 (流程后面的 A1~A34 是它的验收清单), 界面见
# docs/contributing/code/tv/tv-subscribe-ui.md, 真机回归清单 .agents/skills/tv-device-test/subscription-regression.md 的 U1~U16 对应各条流程的标题.
# 每条流程 (lane) 开头 reset() 自己摆状态 (调试接口 api/debug/subscribe…、api/debug/prep…、api/debug/notices…, 见
# docs/contributing/code/media/media-source-prep.md「调试」与 docs/contributing/code/notices.md), 结尾 cleanup() 清掉, 可以用 --only 单独跑.
# 截图的名字 (snap 的 id) 与走查页上的图一一对应.
# 要一台登录了测试账号的 debug 包 (电视模式); 用的番按放送季换 (在播的播完了就换一部). 包名默认 debug2, 装成别的包名时设环境变量 WALK_PKG.
#
# 下载: 平时「版本偏好只查网盘」(测试包没登录网盘, 查不到, 也就不下载). 要真查到版本的几条 (已查到版本、订阅页卡下那一行、订阅详情的版本那一行、版本列表)
# 临时改成 BT,WEB, 那几条里下载都选「不下载」或把已有的集都跳过, 流程结尾取消订阅并删掉下载. 「本机已有」用的是设备上已有的缓存 (LOCAL 那一部), 清单不删它.
# 要真等才出得来的状态 (下载失败、版本断更、查完了也没有符合偏好的版本、自动下载暂停) 用 api/debug/subscribe/stage 摆, 截图说明里写「摆出来的」.
#
# 两个用户档 (profiles 那一条) 自己建一个本地用户档「走查 B」, 跑完删掉; 换档 = 应用以那个档重启.
#
# 没覆盖: U16 (探索页「继续观看」变成下一季第一集要真的看完一季、下一季播出), 网盘登录失效 (A25),
# 新剧集通知按当前档 (要真等订阅以后又播出一集; 规则在 SubscriptionsTest 与 TvSubscribeNewEpisodesTest 里测).

import os
import re
import time

PKG = os.environ.get("WALK_PKG", "io.github.grahamzen.anime.tv.debug2")
walk("订阅交互走查", package=PKG)

AIRING = 548156  # 连载中 (每周日, 播到 2026-12-27), 同系列 1 部 (前一部 PREQUEL); 测试账号没收藏
AIRING_NAME = "青之箱 第二季"
PREQUEL = 460306  # 已完结, 续集是 AIRING; 测试账号没收藏
PREQUEL_NAME = "青之箱"
AIRING_SOLO = 630160  # 连载中, 同系列只有一部迷你动画; 测试账号看完了已播出的
AIRING_SOLO_NAME = "黑暗召唤师在地下恋爱中"
NOT_AIRED = 719314  # 未开播, 开播日期未定
NOT_AIRED_NAME = "间谍过家家 第四季"
THIRD = 498378  # 已完结, 同系列 6 部 (有未开播的)
THIRD_NAME = "间谍过家家 第三季"
FIRST = 329906  # THIRD 的同系列, 已完结
FIRST_NAME = "间谍过家家"
MOVIE = 244761  # 剧场版, 已完结, 1 集
MOVIE_NAME = "剧场版 白箱"
SINGLE = 622288  # 连载中, 一部同系列作品都没有 (只有一季)
SINGLE_NAME = "FX战士久留美"
# 已完结、本机已有几集缓存的作品 (清单不删它的缓存): 开跑时照本机的缓存在这几部里挑第一部有下好的 ([pick_local]);
# 孤独摇滚！在模拟器 tv36c 上, 青春猪头少年不会梦到兔女郎学姐在 Shield 上. 设了 WALK_LOCAL=<条目 id> 时只用它
LOCAL_CANDIDATES = [328609, 240038]
LOCAL = 0
LOCAL_NAME = ""
LOCAL_DONE = []  # 本机下好的几集的集号 (「02」), 按先后
LOCAL_RUN = []  # 本机没下完的几集的集号
TEST_SUBJECTS = [AIRING, PREQUEL, AIRING_SOLO, NOT_AIRED, THIRD, FIRST, MOVIE, SINGLE]  # 清单可能让它们有下载的; 不含 LOCAL

TABS = ["连载中", "等待开播", "已完结"]

# 读屏文本里每次跑都不一样的: 进度、大小、时刻、哪天、查到第几个源、版本名
volatile_text(r"\d+(\.\d+)? ?%", "<百分比>")
volatile_text(r"\d+(\.\d+)? ?(KB|MB|GB)(/s)?", "<大小>")
volatile_text(r"\d{1,2}:\d{2}", "<时刻>")
volatile_text(r"(今天|明天|后天|下?周[一二三四五六日])", "<哪天>")
volatile_text(r"\d+ 月 \d+ 日（周.）", "<日期>")
volatile_text(r"已搜索 \d+ / \d+ 个数据源", "已搜索 <几个> 个数据源")
volatile_text(r"(刚刚|\d+ (分钟|小时|天)前)", "<多久前>")
volatile_text(r"(自动|指定|暂用) (· )?(BT|网盘|在线) · [^·\n]+", r"\1 \2<版本>")

# 自己编的包在 GitHub 上没有更新说明: 走「本版新功能」那一支时先存一份假的 (api/debug/whatsnew)
RELEASE_NOTES = """## 本次更新

- 订阅：订阅一部作品，在「订阅」中跟踪更新，可按需自动下载
- 通知：后台发生、需要处理的事集中在头像上的「通知」中

---

- 走查用的更新说明，内容是示意
"""


# ---------------------------------------------------------------------------------------------------------------------
# 帮手: 应用与弹窗

def quiet_call(path, **params):
    """POST 一个接口, 出错当没有 (清理时用)."""
    try:
        return call(path, **params) or {}
    except WalkFail:
        return {}


def close_launch_dialog(wait=0):
    """冷启动十来秒后弹的「Web 控制台」二维码窗口 (上面有带口令的地址): 关掉. wait = 最多等它多久 (毫秒)."""
    waited = 0
    while True:
        if quiet_call("api/launch-dialog/close").get("closed"):
            return True
        if waited >= wait:
            return False
        pause(1000)
        waited += 1000


def dismiss_update_prompt(wait=25000):
    """冷启动几秒后才弹的「新版本」提示会抢焦点: 有就按文字点「关闭」 (不在它上面按确定)."""
    # 有几个用户档时冷启动先弹「谁在看？」: 按返回照当前用户进
    if screen().has("谁在看？"):
        keys("BACK")
        gone("谁在看？")
    try:
        see("新版本", timeout=wait)
    except WalkFail:
        return
    if not screen().find("关闭", exact=True):
        return
    goto("关闭", exact=True)
    ok("关闭")
    gone("自动更新")


def top_window(s=None):
    s = s or screen()
    return next((w for w in s.windows if w.get("focused")), None)


def close_dialogs():
    """弹窗、菜单一层层关掉, 回到主界面的窗口上 (主界面上不按返回: 会退出应用)."""
    close_launch_dialog()
    for _ in range(10):
        top = top_window()
        if top is None:
            adb("shell", "am", "start", "-n", PKG + "/me.him188.ani.android.activity.MainActivity")
            pause(3000)
            continue
        if top["kind"] == "activity":
            return
        keys("BACK")
        pause(300)
    raise WalkFail("关不掉弹窗")


def home():
    """回到探索页 (主页, 头像在侧边栏上)."""
    close_dialogs()
    if screen().has("自动更新"):  # 重启过应用的话「新版本」提示这时可能正盖在主界面上
        dismiss_update_prompt(wait=0)
    for _ in range(5):
        call("api/debug/nav", page="Exploration")
        try:
            see("立即观看", timeout=4000)
            pause(500)  # 换页的过渡走完再接着做 (过渡中再换页的那一次会丢)
            return
        except WalkFail:
            keys("BACK")  # 上面还压着详情页、订阅详情
            close_dialogs()
    raise WalkFail("回不到探索页")


def app_pid():
    try:
        return (adb("shell", "pidof", PKG) or "").strip()
    except Exception:
        return ""


def restart_and_wait():
    """让应用自己重启, 等到新进程的控制台答话 (旧进程还没退时发的请求会被掐断, 所以先等进程号换掉)."""
    old = app_pid()
    call("api/debug/subscribe/restart")
    for _ in range(60):
        pause(1000)
        now = app_pid()
        if now and now != old:
            break
    else:
        raise WalkFail("应用一分钟没重启起来")
    for _ in range(60):
        pause(1000)
        try:
            get("api/account")
            return
        except WalkFail:
            pass
    raise WalkFail("重启后控制台一分钟没起来")


def restart_app():
    """重启应用: 列版本查过各站几次有一份记在进程里 (api/debug/prep/clean 清不掉), 一个进程里列过几回版本以后再列要等;
    要列版本的流程开头先重启一次. 共用设备上不重启 (别的会话正用着控制台)."""
    if SHARED:
        return
    close_dialogs()
    restart_and_wait()
    see("立即观看", timeout=60000)
    close_launch_dialog(wait=20000)  # 冷启动十来秒后弹的二维码窗口
    dismiss_update_prompt(wait=3000)
    close_dialogs()


# 出厂设置: 两类作品都不下载, 联动清单都不勾
BASE_SETTINGS = {
    # 订阅方式照「跟踪版本」(走查的是订阅弹窗、选版本、下载这一套; 新装默认「播出提醒」)
    "onboarded": 1, "introduced": 1, "advanced": 1, "confirm": 1, "subscribeOn": "", "unsubscribeOn": "",
    "unfinished.mode": "off", "finished.mode": "off",
    "downloadWatched": 0, "maxActiveDownloads": 1,
}

SHARED = bool(os.environ.get("WALK_SHARED"))
"""设了 WALK_SHARED (别的会话同时在这台设备上测订阅): 只取消清单自己那几部, 不清整机的订阅与调度记的, 不改版本偏好 (见文件头)."""


def settle_notices():
    """消息类通知都撤回, 再把跟着状态的 (这时应该一条都没有) 标成看过, 免得回首页时自动弹出通知弹窗."""
    quiet_call("api/debug/notices/clear")
    quiet_call("api/debug/subscribe/events/clear")


KEEP_STATE = bool(os.environ.get("WALK_KEEP_STATE"))
# 设备没登录网盘: 网盘源答「等登录」(J3.3 算没答上来), 要「查完了也没有」的流程跳过
NO_DRIVE = bool(os.environ.get("WALK_NO_DRIVE"))
"""设了 WALK_KEEP_STATE (在别人正用着的设备上只量不改): 不清订阅与设置、不重启应用, 只回首页、关弹窗."""


def clear_all_subscriptions():
    """清掉订阅: 专门测试的设备上整机清 (模拟器); 共用设备 (WALK_SHARED) 上只取消清单自己那几部. 保留状态模式下不清, 这一条流程跳过."""
    if KEEP_STATE:
        raise WalkSkip("保留状态模式下不清空这个用户档的订阅")
    if SHARED:
        mine = set(TEST_SUBJECTS) | ({LOCAL} if LOCAL else set())
        for subject in sorted(set(subscribed()) & mine):
            quiet_call("api/debug/prep/unsubscribe", subject=subject)
        return
    call("api/debug/subscribe/clear")


def only_drive():
    """选源偏好的类别只要网盘 (开播选源那一份, 播放也照它): 测试包没登录网盘, 订上了也找不到资源, 不真的下载.
    共用设备上不改 (别人「已查到版本」里的会当场照新偏好重挑)."""
    if SHARED:
        return
    call("api/debug/prep/pref", kindOrder="DRIVE")


def find_versions():
    """要真查到版本的几步: 类别要 BT 与在线 (下载都选「不下载」或把已有的集都跳过). 共用设备上照设备现在的偏好, 不改."""
    if SHARED:
        return
    call("api/debug/prep/pref", kindOrder="BT,WEB")


def clean_slate(retries=3, gap=5000):
    """api/debug/prep/clean: 刚启动时各存储还在恢复, 测试那几部的缓存删不干净就回 ok=false (notDeleted); 隔 [gap] 毫秒再来,
    至多再来 [retries] 次, 还不干净照它的 message 失败."""
    subjects = ",".join(str(subject) for subject in TEST_SUBJECTS)
    for retry in range(retries + 1):
        try:
            return call("api/debug/prep/clean", subjects=subjects)
        except WalkFail as e:
            if retry == retries:
                raise WalkFail(f"测试那几部清不干净 (再试了 {retries} 次): {e}")
            note(f"还没清干净, {gap // 1000} 秒后再来: {e}")
            pause(gap)


def clear_state(**settings):
    """订阅、调度记的、假状态、通知都清掉, 订阅的设置回到出厂值 (再照 settings 改). 本机缓存只删测试那几部 (与同系列) 的. 只在专门测试的设备上."""
    call("api/debug/subscribe/stage", clear=1)
    clear_all_subscriptions()
    for watch in get("api/debug/prep/newworks").get("watches", []):
        quiet_call("api/debug/prep/newworks/off", series=watch["series"])
    # 订阅全清、调度记的 (查过的版本清单、各集看过的结果) 全清, 测试那几部的缓存删掉: 连着跑几遍会把站点每小时的查询次数用完
    # (共用设备上不清: prep/clean 会清掉别人的订阅)
    if not SHARED:
        clean_slate()
    only_drive()
    # 共用设备上只设这一条流程要的, 不把整机设置都改回出厂 (别人可能正用着某一项)
    base = {} if SHARED else dict(BASE_SETTINGS)
    base.update(settings)
    if base:
        call("api/debug/subscribe/set", **base)
    if not SHARED:
        settle_notices()


def reset(**settings):
    """每条流程开头: 回探索页, 状态清干净; 站点额度也清掉 (每条都重订同几部, 不清的话十来条就把每站每小时 30 次用完, 之后的选版本都答不了)."""
    home()
    if not KEEP_STATE:
        clear_state(**settings)
        call("api/debug/queries/budget/reset")


def cleanup():
    """每条流程结尾: 把这一条摆的状态清掉 (两类默认改回出厂的不下载), 回探索页."""
    close_dialogs()
    if not KEEP_STATE:
        clear_state(**{"unfinished.mode": "off", "finished.mode": "off"})
        if not SHARED:
            call("api/debug/prep/pref", kindOrder="BT,DRIVE")
            call("api/debug/subscribe/set", maxActiveDownloads=2)
    home()


# ---------------------------------------------------------------------------------------------------------------------
# 帮手: 订阅的数据

def state():
    return get("api/debug/subscribe")


def subscribed():
    return {int(k): v for k, v in state()["subjects"].items()}


def defaults_of(finished):
    return state()["defaults"]["finished" if finished else "unfinished"]


def follow(*subjects):
    """不经界面订阅这几部, 不下载 (进「已查到版本」, 同订阅弹窗上按「订阅」, 不弹提示)."""
    for subject in subjects:
        call("api/debug/prep/series/follow", subject=subject, on=1)
        if subject not in subscribed():
            raise WalkFail(f"没订上 {subject}")


def subscribe_by_default(*subjects):
    """不经界面照这一类的默认设置订上这几部 (同系统主屏上的添加: 不弹窗、不提示, 进「已查到版本」)."""
    for subject in subjects:
        call("api/debug/subscribe/open", what="default", subject=subject)
    for _ in range(20):
        if all(s in subscribed() for s in subjects):
            return
        pause(500)
    raise WalkFail(f"没照默认设置订上 {subjects}: {sorted(subscribed())}")


def subscribe_downloading(subject, subscribed_already=False):
    """不经界面订上这一部 (版本照订上时的自动) 并打开下载, 已有的集全部跳过. 要处理的事、正在更换资源、暂停只算开着下载的作品、计划里的集;
    下载会下没看过的每一集, 已有的集都跳过调度才不会真的下 —— 网盘的公开分享不登录也下得了 (Shield 上 639938 就是), 「只查网盘」挡不住真下.
    先不下载订上 (调度才排得出分集), 再照分集把全部记成跳过、才打开下载. 摆状态时给已播的那一集 wanted=1, 界面上算它在计划里 (见 stage_planned)."""
    if not subscribed_already:
        call("api/debug/prep/subscribe", subject=subject)
    if subject not in subscribed():
        raise WalkFail(f"没订上 {subject}")
    skipped = ",".join(str(e["id"]) for e in engine_episodes(subject))
    call("api/debug/prep/delete", subject=subject, episodes=skipped)
    call("api/debug/prep/switch", subject=subject, on=1)


def stage_planned(subject, episode, **params):
    """给这一集摆假状态 (api/debug/subscribe/stage), 界面上算它在下载计划里 (wanted=1): 引擎的计划与下载不动."""
    return stage(subject=subject, episode=episode["id"], wanted=1, **params)


def review_of(subject):
    """这一部在「已查到版本」里 (还没看过) 时它有了版本的时刻 (api/debug/subscribe 的 newsAt); 不在为 None."""
    return subscribed().get(subject, {}).get("newsAt")


def version_of(subject):
    """调度状态里这一部在用的版本: (mode, 自动挑的或指定的那个的名字); 还没定下为 (mode, None)."""
    now = prep_subject(subject)
    picked = now.get("pinned") or now.get("auto")
    return now.get("mode"), (picked.get("label") if isinstance(picked, dict) else picked)


def asks():
    """当前用户档的收藏通知 (两侧): 作品 → action (SUBSCRIBE / UNSUBSCRIBE)."""
    return {int(a["subjectId"]): a["action"] for a in state().get("asks") or []}


def wait_asked(expected, timeout=10000):
    """等到收藏通知里这几部是 [expected] (作品 → action) 那样."""
    end = time.time() + timeout / 1000
    while True:
        now = asks()
        if all(now.get(subject) == action for subject, action in expected.items()):
            return
        if time.time() > end:
            raise WalkFail(f"收藏通知该是 {expected}: 现在是 {now}")
        pause(500)


def prep_subject(subject):
    """调度状态 (api/debug/prep) 里这一部: mode、自动挑的 (auto: key / label)、指定的 (pinned)、下载计划 (download)、
    各集 (episode / sort / stage / lineage: 这一集用的那一路的键, 指定的断更兜底时是自动挑的那一路); 不在为空."""
    return next((x for x in get("api/debug/prep").get("subjects", []) if x.get("subject") == subject), {})


def listed_versions(subject, timeout=120):
    """列这一部的版本 (存着的清单没过期就用它), 等到列出来; 照列表的先后 (pin 的 pick 就是这里的下标)."""
    call("api/debug/prep/versions", subject=subject)
    end = time.time() + timeout
    while time.time() < end:
        listed = get(f"api/debug/prep/versions?subject={subject}")
        if listed.get("ok") and listed.get("versions") and not listed.get("listing"):
            return listed["versions"]
        pause(2000)
    raise WalkFail(f"{timeout} 秒都列不出 {subject} 的版本")


def wait_decided(*subjects, timeout=300, run_every=30):
    """等这几部的版本定下: 进了「已查到版本」(newsAt). 先叫引擎当场处理一遍, 之后每 3 秒读一次,
    还没定下的每 [run_every] 秒再叫一次 (叫得太密反倒拖慢列版本: 慢的站一次要列好几十秒)."""
    for subject in subjects:
        quiet_call("api/debug/prep/run", subject=subject)
    end = time.time() + timeout
    next_run = time.time() + run_every
    while True:
        pending = [s for s in subjects if not review_of(s)]
        if not pending:
            return
        if time.time() > end:
            raise WalkFail(f"{timeout} 秒版本都没定下: {pending} {[review_of(s) for s in pending]}")
        pause(3000)
        if time.time() >= next_run:
            for subject in pending:
                quiet_call("api/debug/prep/run", subject=subject)
            next_run = time.time() + run_every


def wait_told(subject, timeout=300, run_every=30):
    """等这一部查完: 版本定下了 (进了「已查到版本」, 或调度状态里有在用的版本), 或查完了也没有满足偏好的 (调度状态里有 miss).
    每 [run_every] 秒叫引擎当场处理一遍."""
    end = time.time() + timeout
    next_run = 0
    while True:
        if review_of(subject) or version_of(subject)[1] or prep_subject(subject).get("miss"):
            return
        if time.time() > end:
            raise WalkFail(f"{timeout} 秒 {subject} 还没查完: {review_of(subject)} miss={prep_subject(subject).get('miss')}")
        if time.time() >= next_run:
            quiet_call("api/debug/prep/run", subject=subject)
            next_run = time.time() + run_every
        pause(2000)


def wait_version_in_use(subject, timeout=180, run_every=30):
    """等这一部定下在用的版本 (调度状态里有自动挑的 auto 或指定的 pinned), 返回调度状态里这一部; 每 [run_every] 秒叫引擎当场处理一遍."""
    end = time.time() + timeout
    next_run = 0
    while True:
        now = prep_subject(subject)
        if now.get("auto") or now.get("pinned"):
            return now
        if time.time() > end:
            raise WalkFail(f"{timeout} 秒没定下 {subject} 在用的版本: mode={now.get('mode')} miss={now.get('miss')}")
        if time.time() >= next_run:
            quiet_call("api/debug/prep/run", subject=subject)
            next_run = time.time() + run_every
        pause(3000)


def engine_episodes(subject, timeout=120):
    """调度状态里这一部的各集 (摆假状态要先有; api/debug/subscribe/stage 不凭空造分集)."""
    call("api/debug/prep/run", subject=subject)
    for _ in range(timeout):
        known = get("api/debug/subscribe/stage")["subjects"].get(str(subject), [])
        if known:
            return known
        pause(1000)
    raise WalkFail(f"调度 {timeout} 秒都没把 {subject} 的分集排出来")


def latest_aired(episodes):
    """引擎状态里已经播出的最新一集 (还没播出的是 NOT_AIRED; 都没播出时就是最新的一集)."""
    aired = [e for e in episodes if e["stage"] != "NOT_AIRED"]
    return max(aired or episodes, key=lambda e: float(e["sort"]))


def sort_text(episode):
    """一集在界面上的集号 (「第 08 集」里的 08)."""
    return "%02d" % int(float(episode["sort"]))


def cache_sort(label):
    """缓存列表里一集的标签 (「02  班级代表决定战！」) 打头的集号, 写成界面上的样子 (「02」); 认不出为 None."""
    m = re.match(r"\s*(\d+(?:\.\d+)?)", label or "")
    if not m:
        return None
    n = float(m.group(1))
    return "%02d" % int(n) if n == int(n) else m.group(1)


def _local_reading(wanted):
    """本机的缓存里 [wanted] 里第一部有下好的集的那一部: (条目 id, 名字, 下好的几集, 没下完的几集); 一部都没有为 None."""
    groups = {g["id"]: g for g in get("api/caches")["groups"]}
    for subject in wanted:
        group = groups.get(subject) or {}
        items = group.get("items", [])
        done = sorted(d for d in (cache_sort(i.get("label")) for i in items if i.get("st") == "done") if d)
        if done:
            running = sorted(r for r in (cache_sort(i.get("label")) for i in items if i.get("st") != "done") if r)
            return subject, group.get("name") or group.get("title") or "", done, running
    return None


def pick_local(wait=90, every=5):
    """在 [LOCAL_CANDIDATES] (或 WALK_LOCAL) 里挑本机有下好的集的第一部, 记下名字与本机下好、没下完的几集.
    装完包、开应用后 BT 缓存要恢复一阵, 恢复好之前读不成下好的: 每 [every] 秒看一次, 连着两次读到的一样才用 (恢复到一半时集数还在变),
    至多等 [wait] 秒; 到时候有读到的就用最后一次的, 一部都没有才报."""
    global LOCAL, LOCAL_NAME, LOCAL_DONE, LOCAL_RUN
    wanted = [int(os.environ["WALK_LOCAL"])] if os.environ.get("WALK_LOCAL") else LOCAL_CANDIDATES
    end = time.time() + wait
    last = None
    while True:
        now = _local_reading(wanted)
        if now is not None and now == last or time.time() > end:
            break
        last = now
        pause(every * 1000)
    if now is None:
        raise WalkFail(f"等了 {wait} 秒, 本机没有 {wanted} 里哪一部下好的缓存: 设 WALK_LOCAL=<一部已完结、本机有下好的集的条目 id>")
    LOCAL, LOCAL_NAME, LOCAL_DONE, LOCAL_RUN = now
    print(f"== 本机已有缓存的那一部: {LOCAL} {LOCAL_NAME} 下好 {LOCAL_DONE} 没下完 {LOCAL_RUN}")


def stage(**params):
    """摆假状态 (api/debug/subscribe/stage)."""
    return call("api/debug/subscribe/stage", **params)


# ---------------------------------------------------------------------------------------------------------------------
# 帮手: 读屏

def quiet_toasts(timeout=20000):
    """等屏上的提示都走完 (提示排队显示, 一条约 3.5 秒): 要截下一条提示前先等前面的走完."""
    waited = 0
    while screen().toasts:
        if waited >= timeout:
            raise WalkFail(f"{timeout} 毫秒提示还没走完: {screen().toasts}")
        pause(500)
        waited += 500
    pause(600)


def toast_starting(prefix, timeout=8000):
    """等一条以 prefix 开头的提示, 返回它的整段字."""
    end = time.time() + timeout / 1000
    while True:
        found = next((t for t in screen().toasts if t.startswith(prefix)), None)
        if found:
            return found
        if time.time() > end:
            raise WalkFail(f"没等到「{prefix}…」的提示: {screen().toasts}")
        pause(300)


def texts_all():
    """整屏 (各个窗口) 的字."""
    return [(e.get("text") or "") for e in screen().elements()]


def top_texts():
    return [(e.get("text") or "") for e in screen().top()]


def top_has(*texts):
    """最上面那个窗口里有这几段字 (has 连后面的页面一起看)."""
    blob = "\n".join(top_texts())
    missing = [t for t in texts if t not in blob]
    if missing:
        raise WalkFail(f"弹窗里没有: {missing}; 弹窗里是: {top_texts()[:16]}")


def top_hasnt(*texts):
    """最上面那个窗口里没有这几段字."""
    blob = "\n".join(top_texts())
    hit = [t for t in texts if t in blob]
    if hit:
        raise WalkFail(f"弹窗里不该有: {hit}")


def top_exact(text):
    return [e for e in screen().top() if (e.get("text") or "") == text]


def top_text(part):
    """最上面那个窗口里含这段字的第一项的整段字; 没有为空."""
    return next(((e.get("text") or "") for e in screen().top() if part in (e.get("text") or "")), "")


def all_texts():
    return [(e.get("text") or "") for e in screen().elements()]


def chips_in_row(label):
    """选项框里一行 (左边写 label) 的几颗, 从左到右."""
    s = screen()
    head = next((e for e in s.top() if (e.get("text") or "") == label), None)
    if head is None:
        return []
    y = (head["bounds"][1] + head["bounds"][3]) / 2
    return [e.get("text") for e in sorted(s.top(), key=lambda e: e["bounds"][0])
            if e.get("interactive") and e["bounds"][1] <= y <= e["bounds"][3]]


def focus_is(label, timeout=3000):
    """焦点上的字正好是 label (focus() 按包含比: 「取消」会认成「取消订阅」)."""
    end = time.time() + timeout / 1000
    while True:
        now = screen().focus_label
        if now == label:
            return
        if time.time() > end:
            raise WalkFail(f"焦点该正好在「{label}」上, 在「{now}」上")
        pause(200)


def wait_dialog(timeout=5000):
    """等到最上面拿着按键的是一个弹窗."""
    waited = 0
    while True:
        top = top_window()
        if top is not None and top["kind"] != "activity":
            return
        if waited >= timeout:
            raise WalkFail("弹窗没出来")
        pause(200)
        waited += 200


def gone_dialog(timeout=8000):
    """弹窗都关了: 拿着按键的是页面本身."""
    waited = 0
    while True:
        top = top_window()
        if top is not None and top["kind"] == "activity":
            return
        if waited >= timeout:
            raise WalkFail("弹窗没关: %s" % top_texts()[:8])
        pause(200)
        waited += 200


def close_top():
    """按返回关掉最上面这一层弹窗, 等它关了."""
    before = top_window()
    keys("BACK")
    for _ in range(20):
        now = top_window()
        if now is None or before is None or now.get("elements") != before.get("elements"):
            return
        pause(200)
    raise WalkFail("按返回后弹窗没关")


def dialog_sentence(buttons=("确定", "完成", "订阅", "保存")):
    """弹窗底下主按钮左边那一句 (按主按钮会做什么 / 说明)."""
    top = screen().top()
    # 主按钮在最下面
    hits = [e for e in top if e.get("interactive") and (e.get("text") or "") in buttons]
    button = max(hits, key=lambda e: e["bounds"][1]) if hits else None
    if button is None:
        raise WalkFail("弹窗里没有主按钮: %s" % top_texts()[:12])
    y = (button["bounds"][1] + button["bounds"][3]) / 2
    return next(((e.get("text") or "") for e in top if not e.get("interactive") and e.get("text")
                 and e["bounds"][1] <= y <= e["bounds"][3] and e["bounds"][2] <= button["bounds"][0]), "")


def picked_counts():
    """勾选弹窗里「已选 N / M 集 (项、部)」那一句的两个数."""
    for e in screen().top():
        m = re.match(r"已选 (\d+) / (\d+) ", e.get("text") or "")
        if m:
            return int(m.group(1)), int(m.group(2))
    raise WalkFail("弹窗里没有「已选 N / M」那一句")


def grid_cells():
    """勾选弹窗里的分集格子 (只看最上面的窗口; 带上「 · 」免得碰上别处的「第 N 集」)."""
    return [e["text"].split(" · ")[0] + " · " for e in screen().top() if e.get("interactive") and (e.get("text") or "").startswith("第 ")]


def _grid_walk(prefix, along, back, side, most):
    """沿 along 一格格走到焦点上的字以 prefix 开头的那一项 (懒加载的网格、列表里屏幕外的项走到了才有); 两列的网格里在另一列时换一列接着走."""
    turned = False
    for _ in range(most):
        label = screen().focus_label
        if label.startswith(prefix):
            return
        keys(along)
        after = screen().focus_label
        if not after.startswith(prefix) and not after.startswith("第 ") and label.startswith("第 ") and not turned:
            keys(back)
            keys(side)
            turned = True
    raise WalkFail(f"往{'下' if along == 'DOWN' else '上'} {most} 格没走到「{prefix}」")


def down_until(prefix, most=30):
    _grid_walk(prefix, "DOWN", "UP", "RIGHT", most)


# 右上角的通知横幅: 一颗按钮, 读出来是「第一条的标题 · 按确定键查看」(几条时「… · 还有 N 条 · 按确定键查看」);
# 第一条只有一个操作时短按就做它: 「… · 按确定键选择版本，长按查看详情」(几条时同样在前面加「还有 N 条 · 」)
BUBBLE = re.compile(r".+ · (还有 \d+ 条 · )?按确定键(查看|[^，]+，长按查看详情)")


def dismiss_bubble():
    """有新通知时页面右上角弹的通知横幅在场时焦点锁在它身上: 见到就按返回撤掉, 等它退掉 (10 秒不动它自己也会淡出)."""
    def showing():
        # 只认拿着按键的那个窗口里的横幅 (调试接口开的弹窗压在上面时, 横幅在底下、够不着也不挡); 有的话返回它上面的字
        return next((e.get("text") for e in screen().top() if BUBBLE.fullmatch(e.get("text") or "")), None)
    banner = showing()
    if banner is None:
        return False
    keys("BACK")
    for _ in range(20):
        if showing() is None:
            break
        pause(300)
    else:
        raise WalkFail("通知横幅按了返回还在")
    note("右上角弹了通知横幅（「" + banner + "」），按返回撤掉")
    return True


def wait_bubble(timeout=10000):
    """刚发了通知 (比如一部查完了也没有版本): 等右上角的横幅弹出来就撤掉, 免得它在后面挪焦点的途中才弹出来抢焦点;
    [timeout] 毫秒都没弹 (弹过已经淡出) 就往下走."""
    end = time.time() + timeout / 1000
    while time.time() < end:
        if dismiss_bubble():
            return True
        pause(300)
    note("等了 %d 秒，右上角没弹通知横幅" % (timeout // 1000))
    return False


_walk_goto = goto


def goto(text, *args, **kwargs):
    # 通知横幅随时会在首页弹出来抢焦点: 每次挪焦点前先看一眼 (要去的就是「关闭」时是调用的人自己在关它, 不抢)
    if text != "关闭":
        dismiss_bubble()
    try:
        return _walk_goto(text, *args, **kwargs)
    except WalkFail:
        # 刚发的通知让横幅在挪焦点的途中才弹出来: 关掉再挪一次
        if text == "关闭" or not dismiss_bubble():
            raise
        return _walk_goto(text, *args, **kwargs)


_walk_ok = ok


def ok(expect, *args, **kwargs):
    # 按确定前横幅抢了焦点: 关掉、焦点挪回要按的那一个
    if dismiss_bubble():
        _walk_goto(expect)
    return _walk_ok(expect, *args, **kwargs)


# ---------------------------------------------------------------------------------------------------------------------
# 帮手: 页面

def see_subscribe_dialog(timeout=15000):
    """订阅弹窗 (订阅、订阅设置、新作通知的编辑) 出来了: 最上面那一层有「新作通知」那一行."""
    waited = 0
    while not top_exact("新作通知"):
        if waited >= timeout:
            raise WalkFail("订阅弹窗没出来: 最上面那一层没有「新作通知」那一行")
        pause(200)
        waited += 200


def gone_subscribe_dialog(timeout=8000):
    waited = 0
    while top_exact("新作通知"):
        if waited >= timeout:
            raise WalkFail("订阅弹窗没关")
        pause(200)
        waited += 200


def open_subscribe(subject, title_part=None):
    """同在这部作品的菜单里点「订阅」 (api/debug/subscribe/open what=subscribe), 等弹窗读完同系列."""
    call("api/debug/subscribe/open", what="subscribe", subject=subject)
    see_subscribe_dialog(15000)
    for _ in range(40):
        if not screen().has("正在读取"):
            break
        pause(500)
    if title_part:
        see("订阅「" + title_part, timeout=8000)
    focus_is("订阅", timeout=5000)
    pause(600)


def focus_series_chip(full_name, most=12):
    """订阅弹窗「同系列作品」那一行里走到全名是 full_name 的那一颗 (胶囊上写短名; 聚焦时下面一行写「全名 · 类型 · …」)."""
    row = chips_in_row("同系列作品")
    if not row:
        raise WalkFail("弹窗里没有「同系列作品」那一行")
    goto(row[0], exact=True)
    for _ in range(most):
        if top_text(full_name + " · "):
            return screen().focus_label
        before = screen().focus_label
        keys("RIGHT")
        if screen().focus_label == before:
            break
    raise WalkFail(f"「同系列作品」里没有「{full_name}」那一颗")


def to_main_button(label, most=8):
    """弹窗底部的主按钮: 同一个字在选项行里也有一颗时, 一路按下走到最下面那一颗 label 上."""
    for _ in range(most):
        hits = [e for e in screen().top() if (e.get("text") or "") == label and e.get("interactive")]
        target = max(hits, key=lambda e: e["bounds"][1]) if hits else None
        now = screen().focus
        if now is not None and target is not None and (now.get("text") or "") == label and now["bounds"] == target["bounds"]:
            return
        keys("DOWN")
    raise WalkFail(f"走不到弹窗底部的「{label}」: 焦点在「{screen().focus_label}」")


def open_subscribed_card_menu(name):
    """订阅页上这部作品的卡上长按, 出收藏菜单 (探索页「继续观看」里订上的作品会换成单集卡, 不从那里找)."""
    home()
    open_subscriptions()
    for tab in TABS:
        if not tab_counts().get(tab):
            continue
        enter_tab_cards(tab)
        if screen().find(name + " · "):
            goto(name + " · ")
            ok(name, hold=900)
            see("想看", timeout=5000)
            return
    raise WalkFail(f"订阅页上找不到「{name}」的卡")


def scroll_to(text, most=20):
    """列表 (设置页中间那一列) 往下走到屏上有 text (屏外的行走到了才排出来), 再把焦点送过去."""
    for _ in range(most):
        if screen().find(text):
            goto(text)
            return
        keys("DOWN")
    raise WalkFail(f"往下 {most} 行没走到「{text}」")


def open_tab(name):
    """订阅页切到这个标签. 标签要用左右键走过去才切换 (直接把焦点送上去不切)."""
    def on_tab(label):
        return any(label.startswith(t + " · ") for t in TABS)
    for _ in range(4):
        dismiss_bubble()
        if on_tab(screen().focus_label):
            break
        keys("UP")
    else:
        raise WalkFail("没走到标签行")
    s = screen()
    tabs = [e["text"] for e in sorted(s.elements(), key=lambda e: e["bounds"][0]) if e.get("interactive") and on_tab(e.get("text", ""))]
    at = next(i for i, t in enumerate(tabs) if t == s.focus_label)
    to = next((i for i, t in enumerate(tabs) if t.startswith(name + " · ")), None)
    if to is None:
        raise WalkFail(f"标签行里没有「{name}」: {tabs}")
    if to != at:
        keys(("RIGHT" if to > at else "LEFT") + "*" + str(abs(to - at)))
    selected(name + " · ")
    pause(600)  # 下面那一格等方向键松开才换


def enter_tab_cards(name):
    open_tab(name)
    keys("DOWN")
    if any(screen().focus_label.startswith(t + " · ") for t in TABS):
        raise WalkFail(f"「{name}」下面没有卡")


def tab_counts():
    """订阅页标签上写的部数."""
    out = {}
    for e in screen().elements():
        m = re.match(r"(连载中|等待开播|已完结) · (\d+)$", e.get("text") or "")
        if m:
            out[m.group(1)] = int(m.group(2))
    return out


def card_line(name, timeout=20000, want=None):
    """订阅页上这部作品的卡读出来的字 (「名字 · 卡下那一行」); 给了 want 时等到那一行含它."""
    end = time.time() + timeout / 1000
    while True:
        label = next((t for t in all_texts() if t.startswith(name + " · ")), "")
        if label and (want is None or want in label):
            return label
        if time.time() > end:
            raise WalkFail(f"「{name}」的卡下该写「{want}」: {label}")
        pause(500)


def open_subscriptions():
    call("api/debug/nav", page="Subscriptions")
    see("连载中 · ", timeout=10000)
    gone("立即观看")
    pause(1500)


def open_settings(tab, text):
    """开设置的这一类, 等到屏上有 text. 紧跟着上一次换页再开时偶尔开不出来: 没开出来就再开一次."""
    for attempt in range(3):
        call("api/debug/settings/open", tab=tab)
        try:
            gone("立即观看", timeout=3000)
            see(text, timeout=3000)
            return
        except WalkFail:
            if attempt == 2:
                raise


def open_card_menu():
    """探索页「继续观看」第一张海报上长按, 出收藏菜单; 返回那部作品的名字."""
    home()
    goto("立即观看")
    for _ in range(4):
        keys("DOWN")
        label = screen().focus_label
        if " · " in label and "立即观看" not in label:
            break
    card = screen().focus_label.split(" · ")[0]
    ok(card, hold=900)
    see("想看")
    return card


def wait_details_page(timeout=15000):
    """等详情页出来: 焦点落在播放那颗 (「开始观看」「继续观看…」) 上."""
    end = time.time() + timeout / 1000
    while not re.search(r"观看|\d+ 月 \d+ 日更新|更新$", screen().focus_label):
        if time.time() > end:
            raise WalkFail("详情页没出来: 焦点在「%s」上" % screen().focus_label)
        pause(300)
    pause(800)


def open_detail_capsule():
    """从详情页收藏钮按进「订阅详情」: 它在圆钮那一排收藏、选集之后 (圆钮读不到字, 照位置走: 往右两颗), 按了进这部作品的订阅详情 (有「取消订阅」)."""
    star = screen().focus
    keys("RIGHT*2")
    now = screen().focus
    if now is None or (now.get("text") or "") or now["bounds"][1] != star["bounds"][1]:
        raise WalkFail("收藏钮往右两颗不在圆钮那一排: 焦点在「%s」" % screen().focus_label)
    adb("shell", "input", "keyevent", "DPAD_CENTER")
    see("取消订阅", timeout=10000)


def back_to_detail_capsule():
    """从订阅详情按返回回到条目详情页: 焦点回到「订阅详情」那颗圆钮 (TvSubscribeDetailReturn; 读不到字)."""
    keys("BACK")
    gone("取消订阅", timeout=8000)
    pause(800)
    now = screen().focus
    if now is None or (now.get("text") or "").strip():
        raise WalkFail("回到详情页焦点该在「订阅详情」那颗圆钮上: 在「%s」" % screen().focus_label)


def open_details_menu(subject):
    """进这部作品的详情页, 在收藏钮上按确定出收藏菜单.
    收藏钮是播放那颗上面一排最左那颗星, 没有字: 先核对焦点的位置, 再让 adb 按确定 (按确定核对焦点上的字 (expect) 用不上)."""
    home()
    call("api/search/open", id=subject)
    wait_details_page()
    play = screen().focus
    for _ in range(5):  # 页面刚进来那一下按上可能还没人接
        keys("UP")
        row = screen().focus
        if row is not None and row["bounds"][1] < play["bounds"][1]:
            break
        pause(600)
    else:
        raise WalkFail("详情页播放那颗上按上没走到收藏钮那一排: 焦点在「%s」" % screen().focus_label)
    for _ in range(4):
        now = screen().focus
        if now is None or now["bounds"][0] <= play["bounds"][0]:
            break
        keys("LEFT")
    star = screen().focus
    if star is None or (star.get("text") or "") or abs(star["bounds"][1] - row["bounds"][1]) > 8:
        raise WalkFail("没走到收藏钮: 焦点在「%s」 %s" % (screen().focus_label, star and star["bounds"]))
    adb("shell", "input", "keyevent", "DPAD_CENTER")
    see("想看", timeout=5000)
    wait_dialog()


def open_detail(subject, name):
    """订阅详情 (同收藏菜单的「订阅详情」), 等每集一行读出来."""
    call("api/debug/subscribe/open", what="detail", subject=subject)
    see("取消订阅", timeout=15000)
    gone("立即观看")
    see(name, timeout=10000)
    for _ in range(30):
        if detail_rows():
            break
        pause(500)
    pause(1500)


def detail_rows():
    """订阅详情里每集一行的字 (「第 N 集 · …」)."""
    return [e.get("text") or "" for e in screen().elements() if (e.get("text") or "").startswith("第 ") and " 集 · " in (e.get("text") or "")]


def wait_text(part, timeout=20000):
    """等屏上 (连后面的页面) 有一项含 part, 返回它的整段字."""
    end = time.time() + timeout / 1000
    while True:
        found = next((t for t in all_texts() if part in t), "")
        if found:
            return found
        if time.time() > end:
            raise WalkFail(f"屏上一直没有「{part}」")
        pause(500)


def open_download_dialog(name):
    """订阅详情上按「下载管理」, 等下载弹窗出来 (一打开焦点在第一集; 一集都没播出时在「全选」)."""
    goto("下载管理", exact=True)
    ok("下载管理")
    see("「" + name + "」的下载", timeout=10000)
    wait_dialog()
    for _ in range(15):
        label = screen().focus_label
        if label.startswith("第 ") or label == "全选":
            return
        pause(200)
    raise WalkFail("下载弹窗一打开焦点该在第一集上: " + screen().focus_label)


def cell_text(prefix):
    """最上面那个窗口里字以 prefix 开头的第一项的整段字 (勾选弹窗里一集那一格); 没有为空."""
    return next(((e.get("text") or "") for e in screen().top() if (e.get("text") or "").startswith(prefix)), "")


# ---------------------------------------------------------------------------------------------------------------------
# 帮手: 通知

# 通知中心开着: 顶上一排标签里的「我的反馈」 (原生界面, 只有通知中心有它)
NOTICE_LIST = "我的反馈"


def notice_items():
    items = get("api/debug/notices")["items"]
    for item in items:
        item.setdefault("text", item.get("title"))
    return items


def wait_notice(part, of=None, timeout=30000):
    """等到通知列表里有标题含 [part]、(给了 [of] 时) 标题下面那一行含 [of] 的一条, 返回它的标题."""
    waited = 0
    while True:
        for item in notice_items():
            if part in (item.get("text") or "") and (of is None or of in (item.get("summary") or "")):
                return item["text"]
        if waited >= timeout:
            raise WalkFail(f"通知里一直没有「{part}」({of}): {[(i.get('text'), i.get('summary')) for i in notice_items()]}")
        pause(1000)
        waited += 1000


def wait_no_notice(part, timeout=15000):
    """等到通知列表里不再有标题含 part 的那一条."""
    waited = 0
    while any(part in (i.get("text") or "") for i in notice_items()):
        if waited >= timeout:
            raise WalkFail(f"「{part}」该不列了: {[i.get('text') for i in notice_items()]}")
        pause(500)
        waited += 500


def open_notices():
    """打开通知弹窗 (同头像上方的「通知」), 等它出来."""
    call("api/debug/notices/open")
    see(NOTICE_LIST, timeout=8000)
    wait_dialog()
    pause(800)


NOTICE_TABS = ("通知", "我的反馈", "刷新")


def notice_focus(part, wait=3000):
    """通知弹窗里焦点走到含这段字的那一条. 一打开焦点可能落在别的那条上 (没读过的「新版本」), 要的那条滚出了屏 (列表只排出屏上的几行):
    屏上没有时沿列表往上、再往下一条条找."""
    if part in screen().focus_label:
        return
    end = time.time() + wait / 1000
    while not screen().find(part) and time.time() < end:  # 刚发的还没进列表
        pause(500)
    for direction in ("UP", "DOWN"):
        for _ in range(20):
            if screen().find(part):
                goto(part)
                focus(part)
                return
            before = screen().focus_label
            keys(direction)
            after = screen().focus_label
            if after == before or after in NOTICE_TABS:
                break
    focus(part)


def back_to_notices():
    """去处是弹窗的: 关掉回到通知列表."""
    see(NOTICE_LIST, timeout=8000)
    wait_dialog()


def close_notices():
    for _ in range(4):
        if not screen().has(NOTICE_LIST):
            return
        keys("BACK")
        pause(500)
    gone(NOTICE_LIST)


# 「已查到版本」(连载中、已完结合成一条) 的标题
REVIEW = re.compile(r"\d+ 部作品已有版本")


def review_notice(count=None, timeout=60000):
    """等「N 部作品已有版本」那一条 (给了 count 时等到 N 是它), 返回标题. 一次订上几部时这一批都查完才列."""
    end = time.time() + timeout / 1000
    pattern = REVIEW
    while True:
        for item in notice_items():
            title = item.get("text") or ""
            if pattern.fullmatch(title) and (count is None or title.startswith(f"{count} 部")):
                return title
        if time.time() > end:
            raise WalkFail(f"通知里一直没有「{count} 部作品已有版本」: {[i.get('text') for i in notice_items()]}")
        pause(1000)


@setup
def _():
    # 模拟器声明有触摸屏, 包默认是平板模式 (通知右栏画按钮、设置页是触屏版): 走查的是电视界面, 不是电视模式就不跑.
    # 切法: force-stop 后把 <map><boolean name="tv_mode" value="true" /></map> 写进 shared_prefs/tv_interface_mode.xml, 或设置「界面」>「界面模式」
    # 没写过这个设置时照设备定: 没有触摸屏的 (Shield、索尼) 就是电视模式
    try:
        mode = adb("shell", "run-as", PKG, "cat", "shared_prefs/tv_interface_mode.xml") or ""
    except Exception:
        mode = ""
    if 'name="tv_mode"' in mode:
        tv = 'name="tv_mode" value="true"' in mode
    else:
        # pm has-feature 答「没有」时退出码是 1, 用 list features (总是 0) 找那一行
        try:
            features = (adb("shell", "pm", "list", "features") or "").splitlines()
            touch = "feature:android.hardware.touchscreen" in (line.strip() for line in features)
        except Exception:
            touch = True
        tv = not touch
    if not tv:
        raise WalkFail(PKG + " 不是电视模式 (shared_prefs/tv_interface_mode.xml 里没有 tv_mode=true, 设备又有触摸屏): 先切成电视模式再走查")
    close_launch_dialog()
    dismiss_update_prompt(wait=1500)
    pick_local()
    # 这个进程里没列过版本, 各站的额度都空着
    if not KEEP_STATE:
        restart_app()


@teardown
def _():
    cleanup()


def no_prefs_chip():
    """引导里没有「版本偏好 ›」那一颗 (左边的说明里提到「版本偏好」不算)."""
    chips = [e.get("text") for e in screen().top() if e.get("interactive") and (e.get("text") or "").startswith("版本偏好")]
    if chips:
        raise WalkFail(f"版本偏好不在引导里问, 不该有这一颗: {chips}")


# ---------------------------------------------------------------------------------------------------------------------
@lane("guide", "U2 · 引导（§15）：跟踪版本七步，顶上一排进度；第 1 步三张卡（播出提醒 / 只在线播放 / 需要自动下载），选了当场改订阅方式、存两类作品的下载方式；只在线播放的第 4 步问「不下载作品的新集通知」、第 5 步多一段；第 7 步列出订阅设置；「跳过」只记看过；「完成」记下走过")
def _():
    reset(onboarded=0, introduced=0)
    open_subscriptions()
    # 这台电视第一次打开订阅页: 引导自己出现一次; 跟踪版本、出厂两类都不下载 ⇒ 选着「只在线播放」, 焦点在它上
    see("你想怎样使用订阅？", timeout=8000)
    focus("只在线播放", timeout=5000)
    has("播出提醒", "需要自动下载", "跳过", "下一步", "选择「只在线播放」或「需要自动下载」时，订阅方式改为「跟踪版本」。", "新订阅作品的默认下载方式为「不下载」。")
    print("== 引导第 1 步:", [t for t in top_texts() if t][:40])
    snap("w_guide", "这台电视第一次打开订阅页：引导自己出现，第 1 步三张卡「播出提醒 / 只在线播放 / 需要自动下载」，跟踪版本、两类都不下载时选着只在线播放（§15）")
    tap("跳过", exact=True)
    gone("你想怎样使用订阅？", timeout=8000)
    now = state()
    if not now.get("introduced") or now.get("onboarded") or now["defaults"]["unfinished"] != "off" or now["defaults"]["finished"] != "off":
        raise WalkFail(f"按「跳过」: 记下看过、没走完、设置不变: introduced={now.get('introduced')} onboarded={now.get('onboarded')} {now['defaults']}")
    note("按「跳过」：设置不变，记下看过第 1 页；之后订阅页空着时由「开始使用」再打开")
    quiet_toasts()
    keys("DOWN")
    focus("开始使用")
    ok("开始使用")
    see("你想怎样使用订阅？", timeout=8000)

    # 选「需要自动下载」: 当场存未完结作品自动下载 (已完结的不替你开), 卡里两类各一行.
    # 这张卡里还有能单独选的按钮, 控制台读屏只给它自己的字 (空的) ⇒ 从「只在线播放」往右一格再确定
    focus("只在线播放")
    keys("RIGHT,OK", expect="只在线播放")
    end = time.time() + 8
    while state()["defaults"] != {"unfinished": "auto", "finished": "off"}:
        if time.time() > end:
            raise WalkFail(f"选「需要自动下载」当场存未完结作品自动下载、已完结的不动: {state()['defaults']}")
        pause(300)
    has("新订阅作品的默认下载方式", "未完结作品", "已完结作品")
    selected("自动下载")
    snap("w_guide_download", "选「需要自动下载」：当场存未完结作品自动下载，已完结的不动；卡里两类各一行「不下载 / 自动下载」（§15）")
    # 改回「只在线播放」, 走完七步
    goto("只在线播放")
    ok("只在线播放")
    end = time.time() + 8
    while state()["defaults"] != {"unfinished": "off", "finished": "off"}:
        if time.time() > end:
            raise WalkFail(f"选「只在线播放」当场存两类不下载: {state()['defaults']}")
        pause(300)
    see("仍可为单部作品自动下载。")
    goto("下一步")
    for label in ("添加订阅", "查看版本"):
        ok("下一步")
        see(label, timeout=5000)
        focus("下一步", timeout=3000)
        snap("w_guide_" + {"添加订阅": "add", "查看版本": "versions"}[label], f"第 {2 if label == '添加订阅' else 3} 步「{label}」")
    ok("下一步")
    see("新集通知", timeout=5000)
    # 第 4 步 (只在线播放): 「不下载作品的新集通知」两档, 出厂找到资源后
    has("不下载作品的新集通知", "找到资源后", "播出后",
        "选择「播出后」时不在后台查找资源，适合性能较弱的设备；剧集播出后就会通知，此时可能还没有可播放的资源。")
    snap("w_guide_updates", "第 4 步「新集通知」（只在线播放）：「不下载作品的新集通知」两档，下面一句提醒播出后通知时可能还没有能播的资源（11.1a）")
    goto("播出后")
    ok("播出后")
    end = time.time() + 8
    while get("api/subscribe-settings").get("noDownloadNotice") != "AIRED":
        if time.time() > end:
            raise WalkFail("第 4 步选「播出后」当场存")
        pause(300)
    note("第 4 步选「播出后」：当场存")
    goto("下一步")
    ok("下一步")
    see("常见问题", timeout=5000)
    has("新集通知选了「播出后」时", "不在后台查找资源，也不会显示更新延迟提醒。")
    snap("w_guide_issues", "第 5 步「常见问题」（只在线播放）：多一段「新集通知选了「播出后」时」（11.1a）")
    ok("下一步")
    see("取消订阅", timeout=5000)
    ok("下一步")
    see("确认订阅设置", timeout=5000)
    has("未完结作品", "已完结作品", "不下载作品的新集通知", "播出后", "断更等待时间", "提示订阅的收藏状态", "提示取消订阅的收藏状态")
    print("== 引导第 7 步:", [t for t in top_texts() if t][:40])
    snap("w_guide_done_step", "第 7 步「确认订阅设置」（只在线播放）：两类作品、不下载作品的新集通知、断更等待时间、两种收藏状态各一行，选一行可改")
    goto("完成")
    ok("完成")
    gone("确认订阅设置", timeout=8000)
    now = state()
    if not now["onboarded"] or now["defaults"]["unfinished"] != "off" or now["defaults"]["finished"] != "off":
        raise WalkFail(f"按「完成」: 记下走过、两类照选的路线不下载: onboarded={now['onboarded']} defaults={now['defaults']}")
    call("api/subscribe-settings/no-download-notice", notice="FOUND")
    pause(1500)
    snap("w_guide_finished", "按「完成」：记下走过引导，回到订阅页")
    see("暂无订阅。长按作品海报并选择「订阅」，即可关注更新。", timeout=8000)
    hasnt("开始使用")
    snap("w_empty_done", "走过引导、一部都没订：空页只有一句，没有「开始使用」")
    cleanup()


# ---------------------------------------------------------------------------------------------------------------------
@lane("menu", "U1 · 收藏菜单里的「订阅」（订阅着时打勾，点了取消订阅）；「订阅详情」是详情页圆钮那一排的一颗（订阅着时出）")
def _():
    reset()
    find_versions()
    card = open_card_menu()
    focus("订阅")
    checked("订阅", False)
    hasnt("订阅详情")
    snap("w_menu_sub", "没订阅的作品：收藏菜单最前面一项「订阅」，不打勾")

    ok("订阅")
    see_subscribe_dialog(15000)
    focus_is("订阅", timeout=8000)
    see("订阅「" + card)
    ok("订阅")
    toast = toast_starting("已订阅「" + card + "」。")
    note("按「订阅」的提示：「" + toast + "」")
    snap("w_menu_toast", "菜单里点「订阅」开订阅弹窗，按「订阅」：提示「已订阅「名字」。找到版本后发送通知。」", delay=600, compare="toasts")
    quiet_toasts()
    # 这一部查完会发通知 (「已查到版本」), 右上角弹横幅、焦点锁在它身上.
    # 查得快, 不等的话横幅会在订阅页上走到卡、长按的途中弹出来: 先等它查完、横幅弹出来撤掉
    subject = next(iter(subscribed()))
    wait_told(subject)
    wait_bubble()

    open_subscribed_card_menu(card)
    focus("订阅")
    checked("订阅", True)
    hasnt("订阅详情")
    snap("w_menu_subscribed", "订阅着的作品：海报上长按的收藏菜单里「订阅」打勾，没有「订阅详情」（订阅详情只从详情页进）")
    keys("BACK")
    gone("想看")

    open_details_menu(subject)
    focus("订阅")
    checked("订阅", True)
    top_hasnt("订阅详情")
    keys("BACK")
    gone_dialog()
    # 订阅着时详情页圆钮那一排多一颗「订阅详情」(收藏、选集之后)
    snap("w_menu_details", "详情页收藏钮的菜单：「订阅」打勾；圆钮那一排多一颗「订阅详情」（收藏、选集之后）")
    open_detail_capsule()
    focus("播放")
    pause(1500)
    snap("w_detail_page", "「订阅详情」进这部作品的订阅详情（单独一页），焦点在「播放」", compare="all")
    back_to_detail_capsule()

    open_subscribed_card_menu(card)
    focus("订阅")
    checked("订阅", True)
    ok("订阅")
    see("取消订阅「" + card + "」？", timeout=8000)
    focus_is("取消订阅")
    has("取消后，所选作品将从订阅页移除，也不会再自动下载。")
    snap("w_menu_unsub", "点打着勾的「订阅」= 取消订阅：先确认（照「操作前确认」），焦点在「取消订阅」（U12）")
    tap("取消订阅", exact=True)
    see("已取消订阅", timeout=8000)
    if subscribed():
        raise WalkFail(f"该都取消了: {subscribed()}")
    cleanup()


# ---------------------------------------------------------------------------------------------------------------------
@lane("dialog", "U3 · 订阅弹窗：同系列作品一部一颗、新作通知（默认勾上）、底下那句跟着勾；长按看简介（A1、A4）")
def _():
    reset()
    open_subscribe(AIRING, AIRING_NAME)
    # 出厂设置: 同系列作品、新作通知 (勾着的「有新作时通知我」) 两行; 底下一句写开启新作通知 (A1)
    top_has("同系列作品", "新作通知")
    if top_exact("下载"):
        raise WalkFail("订阅弹窗里不该有「下载」一行")
    checked("有新作时通知我")
    keys("UP")
    focus_is("有新作时通知我")
    keys("DOWN")
    focus_is("订阅")
    top_has("勾选要订阅的作品。去掉勾选可取消订阅。长按查看简介。")
    sentence = dialog_sentence()
    if "开启此系列的新作通知。" not in sentence:
        raise WalkFail("没开过新作通知的系列, 订阅时底下该写开启新作通知: " + sentence)
    print("== 订阅弹窗:", [t for t in top_texts() if t][:30])
    snap("w_dialog", "连载中作品的订阅弹窗（出厂设置）：标题「订阅「名字」」、下面写播到哪；只有「同系列作品」（一部一颗短名）、「新作通知」（勾着的「有新作时通知我」，下面一行写只通知、不自动订阅）两行；底下一句写开启此系列的新作通知；焦点在「订阅」（A1）")

    # 同系列那一颗: 聚焦时下面一行写全名与介绍
    chip = focus_series_chip(PREQUEL_NAME)
    line = top_text(PREQUEL_NAME + " · ")
    note("聚焦「" + chip + "」：下面一行「" + line + "」")
    snap("w_dialog_series_focus", "焦点在同系列的一颗上：胶囊写短名，下面一行写全名 · 类型 · 年份 · 集数 · 播到哪")
    # 长按: 那一部的简介, 焦点在「选择」; 按了回到弹窗, 那一颗选中着 (A4)
    ok(chip, hold=900)
    see("查看详情", timeout=10000)
    focus_is("选择", timeout=5000)
    top_has(PREQUEL_NAME)
    dots = dots_at()
    where = f"面板右边竖着一排翻页圆点（{dots[0]} / {dots[1]}）" if dots else "同系列那一排只有这一部，没有翻页圆点"
    snap("w_dialog_intro", f"长按同系列的一颗：开那一部的简介，{where}，按钮「查看详情」「选择」，焦点在「选择」（A4、U3）")
    ok("选择")
    focus_is("取消选择", timeout=5000)
    note("简介里按「选择」：简介不关，按钮换成「取消选择」")
    # 上下键换部 (圆点跟着走, 焦点留在原来那一颗); 左右只在底下那一排里走, 到头不动、不换部
    if dots and dots[0] < dots[1]:
        keys("DOWN")
        wait_dots(dots[0] + 1, dots[1])
        snap("w_dialog_intro_step", "简介里按下：换成同系列的后一部，右边竖排圆点的长条跟着往下走，焦点留在原来那一颗（U3）")
        keys("UP")
        wait_dots(*dots)
        top_has(PREQUEL_NAME)
        focus_is("取消选择")
        keys("RIGHT")
        pause(500)
        focus_is("取消选择")
        keys("LEFT")
        focus_is("查看详情")
        keys("LEFT")
        pause(500)
        focus_is("查看详情")
        wait_dots(*dots)
        note("按上换回前一部；左右只在「查看详情」「取消选择」之间走，到头不动、不换部（圆点只指示，不能选中）")
    # 首尾循环: 在第一部按上到最后一部, 再按下回到第一部 (按住接着换、到头停住由设备测试管)
    if dots and dots[0] == 1 and dots[1] > 1:
        keys("UP")
        wait_dots(dots[1], dots[1])
        snap("w_dialog_intro_wrap", "简介在第一部按上：换到最后一部（首尾循环），圆点的长条到最下面（U3）")
        keys("DOWN")
        wait_dots(*dots)
        top_has(PREQUEL_NAME)
        note("最后一部按下回到第一部")
    keys("BACK")
    see_subscribe_dialog(8000)
    focus(chip)
    selected(chip)
    sentence = dialog_sentence()
    if "同时订阅同系列 1 部作品。" not in sentence:
        raise WalkFail("勾上一部同系列的, 底下该写同时订阅 1 部: " + sentence)
    snap("w_dialog_picked", "简介里按「选择」：回到弹窗，那一颗选中着；底下一句「同时订阅同系列 1 部作品。」")
    ok(chip)
    selected(chip, False)

    # 去掉「有新作时通知我」: 底下那句不再写新作通知, 弹窗不变形
    goto("有新作时通知我", exact=True)
    ok("有新作时通知我")
    checked("有新作时通知我", False)
    sentence = dialog_sentence()
    if "新作通知" in sentence:
        raise WalkFail("去掉勾以后底下不该再写新作通知: " + sentence)
    snap("w_dialog_new_works_off", "去掉「有新作时通知我」：底下一句不再写开启新作通知，弹窗不变形")
    keys("BACK")
    gone_subscribe_dialog()
    if subscribed():
        raise WalkFail(f"按返回什么都不改: {subscribed()}")
    note("按返回：什么都没订")
    cleanup()


# ---------------------------------------------------------------------------------------------------------------------
@lane("series", "U3 / U4 · 同系列一起订、订阅设置里去掉勾就取消（不确认、保留下载）；订阅设置没改时「保存」只关掉（A2、A3）")
def _():
    reset()
    open_subscribe(THIRD, THIRD_NAME)
    chip = focus_series_chip(FIRST_NAME)
    ok(chip)
    selected(chip)
    to_main_button("订阅")
    ok("订阅")
    toast = toast_starting("已订阅「" + THIRD_NAME + "」等 2 部")
    note("第三季的弹窗里勾上第一季按「订阅」：「" + toast + "」")
    snap("w_series_toast", "第三季的弹窗里勾上第一季，按「订阅」：两部都订上，提示「已订阅「第三季」等 2 部作品。…」（A2）", delay=600, compare="toasts")
    if not {THIRD, FIRST} <= set(subscribed()):
        raise WalkFail(f"两部都该订上: {sorted(subscribed())}")
    quiet_toasts()

    # 第一季的订阅设置: 同一个弹窗, 标题「订阅设置」, 第三季那一颗选中着; 没改时「保存」只关掉 (U4)
    call("api/debug/subscribe/open", what="settings", subject=FIRST)
    see("订阅设置", timeout=10000)
    see_subscribe_dialog()
    focus_is("保存", timeout=5000)
    top_has("在「订阅版本」中更改版本，在「下载管理」中选集或设置自动下载。")
    third = focus_series_chip(THIRD_NAME)
    selected(third)
    snap("w_series_settings", "第一季的「订阅设置」：同一个弹窗，标题「订阅设置」、下面「名字 · 播到哪」；第三季那一颗选中着；底下写版本与下载在哪里改，主按钮「保存」（A2、U4）")
    goto("保存", exact=True)
    ok("保存")
    gone_subscribe_dialog()
    note("没改时按「保存」：只关掉")

    # 去掉第三季的勾按「保存」: 第三季取消订阅, 不弹确认, 下载留着 (A3)
    call("api/debug/subscribe/open", what="settings", subject=FIRST)
    see_subscribe_dialog(10000)
    third = focus_series_chip(THIRD_NAME)
    ok(third)
    selected(third, False)
    sentence = dialog_sentence()
    if "将取消订阅同系列 1 部作品" not in sentence:
        raise WalkFail("去掉一部订阅着的同系列 (操作前确认开着), 底下该写将取消订阅同系列 1 部: " + sentence)
    goto("保存", exact=True)
    ok("保存")
    see("取消订阅「" + THIRD_NAME + "」？", timeout=8000)
    focus_is("取消订阅")
    ok("取消订阅")
    toast = toast_starting("已取消订阅", timeout=10000)
    gone_subscribe_dialog()
    if THIRD in subscribed() or FIRST not in subscribed():
        raise WalkFail(f"第三季该取消、第一季还订着: {sorted(subscribed())}")
    snap("w_series_removed", "去掉第三季的勾按「保存」：先确认取消订阅第三季，按「取消订阅」后提示「" + toast + "」（A3）", delay=600, compare="toasts")
    cleanup()


# ---------------------------------------------------------------------------------------------------------------------
@lane("review", "U5 / U6 · 「N 部作品已有版本」（A1、A3）：出厂设置订三部，右栏一部一行「自动 · 类别 · 版本 · 不下载」，「逐部查看」「全部看过」；逐部查看（换作品、翻页圆点、「N 部作品 ›」开列表、切「自动下载」当场照下载那套重排版本、多一行「已全选（N 集）›」开选集、保存只存这一部）")
def _():
    reset()
    restart_app()
    find_versions()
    works = (AIRING, AIRING_SOLO, SINGLE)
    names = {AIRING: AIRING_NAME, AIRING_SOLO: AIRING_SOLO_NAME, SINGLE: SINGLE_NAME}
    subscribe_by_default(*works)
    wait_decided(*works)
    title = review_notice(count=3)
    if any(s.get("autoDownload") for k, s in subscribed().items() if k in works):
        raise WalkFail("出厂设置两类都不下载: 照默认订上的不该开始下载 (A1)")
    home()
    open_notices()
    notice_focus(title)
    see("逐部查看", timeout=8000)
    has(AIRING_NAME, AIRING_SOLO_NAME, SINGLE_NAME, "自动 · ", " · 不下载", "全部标为已读")
    hasnt("修改默认设置", "全部确认", "逐部确认", "确认后下载")
    print("== 已查到版本的右栏:", [t for t in top_texts() if t][:30])
    snap("w_review_notice", "出厂设置订三部（都不下载）：「3 部作品已有版本」，右栏一部一行写名字与「自动 · 类别 · 版本 · 不下载」；操作「逐部查看」「全部看过」（A1、N1）")

    # 逐部查看: 停在第一部; 「版本」一行「指定版本 ›」, 下面写用的那一路; 「下载」一行「不下载 / 自动下载」, 选不下载时下面没有别的行
    ok(title)
    focus("逐部查看")
    ok("逐部查看")
    wait_review_dialog()
    focus_is("保存", timeout=8000)
    wait_dots(1, 3)
    top_has("版本", "下载", "不下载", "自动下载", "取消订阅", "3 部作品")
    top_hasnt("不下载已播剧集", "已全选", "默认自动下载")
    selected("不下载")
    route = wait_route("自动 · ")
    print("== 逐部查看:", [t for t in top_texts() if t][:30])
    snap("w_review_dialog", "「逐部查看」：停在第一部，标题是作品名、下面写播到哪，右边「3 部作品 ›」；版本一行「指定版本 ›」，下面「" + route + "」；"
         "下载一行「不下载 / 自动下载」选着不下载，下面一句写它的后果，再下面没有别的行；底部「取消订阅」「保存」，正中三个圆点；焦点在「保存」（N1 逐部查看）")
    first = review_now()
    # 「保存」在底下那一排最右: 按右就是到了头, 换到下一部, 焦点留在「保存」
    keys("RIGHT")
    wait_dots(2, 3)
    focus_is("保存")
    second = review_now()
    third = next(s for s in works if s not in (first, second))
    keys("LEFT")
    focus_is("取消订阅")
    wait_dots(2, 3)
    keys("LEFT")
    wait_dots(1, 3)
    focus_is("取消订阅")
    keys("RIGHT")
    focus_is("保存")
    note("右到头换下一部、左到头换回；三部的先后：" + "、".join(names[s] for s in (first, second, third)))

    # A3: 下载切到「自动下载」: 版本当场照下载那套重排 (不重新查); 下面多一行「已全选（N 集）›」, 同「下载」一行的胶囊对齐
    goto("不下载", exact=True)
    keys("RIGHT")
    focus_is("自动下载")
    ok("自动下载")
    selected("自动下载")
    pause(1500)
    route_auto = wait_route("自动 · ", timeout=20000)
    pick = top_text("已全选（") or top_text("可选 ")
    if pick:
        cell = next(e for e in screen().top() if (e.get("text") or "") == pick)
        chip = next(e for e in screen().top() if (e.get("text") or "") == "不下载")
        if abs(cell["bounds"][0] - chip["bounds"][0]) > 4:
            raise WalkFail(f"「{pick}」该同「不下载」那一颗左边对齐: {cell['bounds']} vs {chip['bounds']}")
    snap("w_review_auto", "下载切到「自动下载」：版本一行当场照下载那套重排成「" + route_auto + "」；下面一行「" + (pick or "（没有能勾的已播集）") + "」，同「不下载」那一颗对齐（A3、J1.2）")
    if pick:
        keys("DOWN")
        focus(pick.split("（")[0])
        ok(pick.split("（")[0])
        see("选择剧集", timeout=8000)
        wait_dialog()
        has("将下载勾选的")
        print("== 选集:", [t for t in top_texts() if t][:30])
        snap("w_review_pick", "「" + pick + "」：选集弹窗，没看过的勾着；本机已有的勾着、写「已下载」、压淡；跳过的写「不下载」，交付过而本机没有的写「已删除」，看过的写「看过」；底下「将下载勾选的 N 集，跳过 M 集。」（A3、A9）")
        keys("BACK")
        gone("选择剧集", timeout=8000)
        focus(pick.split("（")[0])
    # 改回不下载: 那一行收起, 弹窗不变高
    goto("自动下载", exact=True)
    keys("LEFT")
    focus_is("不下载")
    ok("不下载")
    pause(800)
    top_hasnt("已全选（", "可选 ")
    note("改回「不下载」：下面那一行收起，弹窗不变高")
    keys("DOWN")
    focus_is("保存")
    ok("保存")
    wait_dots(2, 3)
    focus_is("保存", timeout=5000)
    for _ in range(10):
        if not review_of(first):
            break
        pause(500)
    else:
        raise WalkFail(f"「保存」该存下第一部、它离开「已查到版本」: {first}")
    if not review_of(second) or not review_of(third):
        raise WalkFail("「保存」只存看着的这一部")
    note("按「保存」：只存这一部（算看过），转到下一部没保存的，焦点留在「保存」")

    # 「3 部作品 ›」: 这几部的列表, 存过的写「已保存」; 按一部跳过去, 焦点回到「3 部作品 ›」
    goto(wait_route("自动 · "))
    keys("UP")
    focus_is("3 部作品")
    ok("3 部作品")
    see("选择作品", timeout=8000)
    wait_dialog()
    top_has(AIRING_NAME, AIRING_SOLO_NAME, SINGLE_NAME, "已保存 1 / 3 部", "按确定键切换作品，长按查看简介。")
    snap("w_review_list", "「3 部作品 ›」：「选择作品」列表（三列），右上「已保存 1 / 3 部」，底下一行写焦点那一部订成了什么样")
    goto(names[third])
    ok(names[third])
    gone("选择作品")
    wait_dots(3, 3)
    focus_is("3 部作品")
    note("列表里按第三部：换到第三部，焦点回到「3 部作品 ›」")
    keys("BACK")
    toast = toast_starting("已保存 1 部作品的设置", timeout=10000)
    back_to_notices()
    note("按返回关掉逐部查看：没保存的不变，提示「" + toast + "」")

    # A40: 「全部看过」: 剩下两部都算看过、去掉; 下不下照各自的开关, 不弹提示
    title = review_notice(count=2)
    notice_focus(title)
    ok(title)
    focus("逐部查看")
    keys("RIGHT")
    focus_is("全部标为已读")
    ok("全部标为已读")
    wait_no_notice("部作品已有版本", timeout=15000)
    for subject in works:
        entry = subscribed()[subject]
        if review_of(subject) or entry.get("autoDownload"):
            raise WalkFail(f"三部都离开「已查到版本」、都不下载: {subject} {entry}")
    snap("w_review_seen_all", "剩下两部按「全部看过」：都算看过、那一条消失，不弹提示；下载开关照各自的（都不下载）（A40）")
    close_notices()
    cleanup()


@lane("missing", "U5 · 「N 部作品尚未选定版本」：只看网盘时订两部（查完了也没有满足偏好的版本）；「选择版本…」一部一页的版本列表，列表下面正中翻页圆点，左右到头换部，「2 部作品 ›」开这几部的列表；选一个版本就是指定，那一部离开、转到下一部")
def _():
    # 偏好只看网盘, 网盘登录着、查得到而没有满足偏好的: 查完了也没有. 没登录网盘时网盘源答「等登录」, 照 J3.3 算没答上来、
    # 过 30 分钟再选, 等不到「查完了也没有」: 设了 WALK_NO_DRIVE 时跳过这一条
    if NO_DRIVE:
        raise WalkSkip("这台设备没登录网盘 (WALK_NO_DRIVE): 网盘源答不上来, 照 J3.3 等着再选, 出不了「暂无符合偏好的版本」")
    reset()
    works = (AIRING, AIRING_SOLO)
    subscribe_by_default(*works)
    wait_missing(*works)
    names = {AIRING: AIRING_NAME, AIRING_SOLO: AIRING_SOLO_NAME}
    title = "2 部作品尚未选定版本"
    home()
    open_notices()
    notice_focus(title)
    has(AIRING_NAME, AIRING_SOLO_NAME, "选择版本…", "更改版本偏好")
    hasnt("为第一部选择", "另有 ")
    snap("w_missing_notice", "只看网盘时订两部（查完了也没有）：「2 部作品尚未选定版本」，右栏一部一行写找到了什么；没有「为第一部选择…」「另有 N 部…」两句（U5）")

    # 「选择版本…」: 从右栏第一部开始, 列表下面两个圆点
    ok(title)
    focus("选择版本…")
    ok("选择版本…")
    wait_versions()
    wait_dialog()
    wait_dots(1, 2)
    first = next(s for s in works if names[s] in "\n".join(top_texts()))
    second = next(s for s in works if s != first)
    top_has("2 部作品")
    snap("w_missing_versions", "「选择版本…」：右栏第一部「" + names[first] + "」的版本列表，标题行右边「更改版本偏好 ›」「2 部作品 ›」，列表下面正中一排翻页圆点（两个，第一个是长条）（U5）")
    # 往上走到标题行 (签上面的「自动」那一行、签, 再上落「更改版本偏好」), 按右到「2 部作品 ›」; 它在最右, 再按右换部、焦点留在它上
    for _ in range(6):
        if screen().focus_label == "更改版本偏好":
            break
        keys("UP")
    focus_is("更改版本偏好")
    keys("RIGHT")
    focus_is("2 部作品")
    wait_dots(1, 2)
    keys("RIGHT")
    wait_dots(2, 2)
    focus_is("2 部作品")
    top_has(names[second])
    snap("w_missing_step", "「2 部作品 ›」在标题行最右，按右：换到第二部「" + names[second] + "」的版本列表，焦点留在它上，圆点的长条到第二个（U5）")
    keys("LEFT")
    focus_is("更改版本偏好")
    keys("RIGHT")
    focus_is("2 部作品")
    wait_dots(2, 2)
    # 「2 部作品 ›」上按确定: 这几部的列表; 按第一部换过去, 回到版本列表、焦点在「2 部作品 ›」上
    ok("2 部作品")
    see("选择作品", timeout=8000)
    wait_dialog()
    top_has(names[first], names[second], "按确定键切换作品。")
    focus(names[second])
    snap("w_missing_list", "「2 部作品 ›」上按确定：开这两部的列表（三列，定高，现在这一部铺浅主色），底下一行写焦点那一部找到了什么（U5）")
    goto(names[first])
    ok(names[first])
    gone("选择作品")
    wait_versions()
    wait_dots(1, 2)
    focus_is("2 部作品")
    note("列表里按第一部：回到版本列表，换到第一部，焦点在「2 部作品 ›」上")
    # 左右到头换部: 回到第二部 (焦点留在「2 部作品 ›」)
    keys("RIGHT")
    wait_dots(2, 2)
    focus_is("2 部作品")

    # 给第二部选一个版本: 指定它, 它离开这一条, 转到剩下的第一部 (只剩一部, 没有圆点与「N 部作品 ›」)
    goto("按偏好自动选择")
    picked = to_first_version()
    ok(picked.split(" · ")[0])
    end = time.time() + 15
    while dots_at() is not None or names[first] not in "\n".join(top_texts()):
        if time.time() > end:
            raise WalkFail("选了第二部的版本: 该转到剩下的第一部、圆点收起 (只剩一部): " + str(top_texts()[:10]))
        pause(300)
    for _ in range(20):
        if prep_subject(second).get("pinned"):
            break
        pause(500)
    else:
        raise WalkFail(f"选了一个版本就是指定它: {prep_subject(second)}")
    if top_exact("1 部作品"):
        raise WalkFail("只剩一部时没有「N 部作品 ›」")
    snap("w_missing_picked", "给第二部选了「" + picked + "」：指定它，它离开这一条；列表转到剩下的第一部，只剩一部时没有圆点与「N 部作品 ›」（U5）")
    keys("BACK")
    back_to_notices()
    see("1 部作品尚未选定版本", timeout=15000)
    note("按返回回到通知：那一条写「1 部作品尚未选定版本」")
    close_notices()
    cleanup()


def wait_missing(*subjects, timeout=600, run_every=30):
    """等这几部查完了也没有满足偏好的版本 (调度状态里有 miss); 每 [run_every] 秒叫引擎当场处理一遍.
    几部是排队一部一部选的, 真实网络上一部要 1~5 分钟, 所以至多等 10 分钟."""
    for subject in subjects:
        quiet_call("api/debug/prep/run", subject=subject)
    end = time.time() + timeout
    next_run = time.time() + run_every
    while True:
        pending = [s for s in subjects if not prep_subject(s).get("miss")]
        if not pending:
            return
        if time.time() > end:
            raise WalkFail(f"{timeout} 秒还没查完: {pending} {[prep_subject(s) for s in pending]}")
        pause(3000)
        if time.time() >= next_run:
            for subject in pending:
                quiet_call("api/debug/prep/run", subject=subject)
            next_run = time.time() + run_every


def review_now():
    """确认弹窗标题区写的是三部里的哪一部 (标题是整个作品名)."""
    texts = top_texts()
    for subject, name in ((AIRING, AIRING_NAME), (AIRING_SOLO, AIRING_SOLO_NAME), (SINGLE, SINGLE_NAME)):
        if name in texts:
            return subject
    raise WalkFail("确认弹窗的标题认不出是哪一部: " + str(texts[:6]))


def wait_review_dialog(timeout=10000):
    """等确认弹窗出来 (标题是作品名, 「版本」一行, 底部「保存」与正中一排翻页圆点 (只有一部时没有))."""
    end = time.time() + timeout / 1000
    while "保存" not in top_texts() or "版本" not in top_texts():
        if time.time() > end:
            raise WalkFail("确认弹窗没出来: " + str(top_texts()[:8]))
        pause(300)
    wait_dialog()


def dots_at():
    """最上面那个窗口里翻页圆点写的 (当前第几个, 共几个); 没有圆点为 None (读屏给的是它的描述「2 / 3」)."""
    for e in screen().top():
        if e.get("role") in ("TvNativePagerDotsView",) or (e.get("desc") and re.fullmatch(r"\d+ / \d+", e.get("desc") or "") and not e.get("text")):
            m = re.fullmatch(r"(\d+) / (\d+)", e.get("desc") or "")
            if m:
                return int(m[1]), int(m[2])
    return None


def wait_dots(current, count, timeout=8000):
    """等翻页圆点停在第 current 个 (共 count 个)."""
    end = time.time() + timeout / 1000
    while dots_at() != (current, count):
        if time.time() > end:
            raise WalkFail(f"圆点该在 {current} / {count}, 是 {dots_at()}: {top_texts()[:8]}")
        pause(300)



# 版本列表里不是版本的几行: 签上面的「自动」、折起来的「显示 / 收起…」
VERSION_LIST_NOT_VERSIONS = ("按偏好自动选择", "显示", "收起")


def is_version_element(e):
    """版本列表里的一个版本: 一行 (TvNativeChoiceRowView, 不是签上面的「自动」、折起来的那几行) 或在线那一类的一颗线路胶囊
    (TvNativeChipView, 不是标题行的「更改版本偏好」). 签 (TvNativeGlassTabView) 不是."""
    text = e.get("text") or ""
    role = e.get("role")
    if role == "TvNativeChoiceRowView":
        return not text.startswith(VERSION_LIST_NOT_VERSIONS)
    if role == "TvNativeChipView":
        return not text.startswith("更改版本偏好")
    return False


def wait_versions(timeout=90000):
    """等版本列表 (最上面那个窗口) 列出至少一个版本 (见 is_version_element)."""
    end = time.time() + timeout / 1000
    while not any(is_version_element(e) for e in screen().top()):
        if time.time() > end:
            raise WalkFail(f"{timeout} 毫秒版本列表一个版本都没列出来: {top_texts()[:16]}")
        pause(1000)


def to_first_version(most=8):
    """版本列表里从「自动」那一行往下走到第一个版本 (照列表的结构: 跳过签, 落第一行版本或在线那一类的第一颗线路胶囊), 返回它的字."""
    for _ in range(most):
        focused = screen().focus
        if focused and is_version_element(focused):
            return screen().focus_label
        keys("DOWN")
    raise WalkFail("往下走不到第一个版本: 焦点在 " + screen().focus_label)


def top_gone(text, timeout=8000):
    """等最上面那个窗口里不再有 text (盖上来的窗口出来了; 下面那个窗口还在, gone 看整屏)."""
    end = time.time() + timeout / 1000
    while any(text in t for t in top_texts()):
        if time.time() > end:
            raise WalkFail(f"最上面的窗口还是有「{text}」: {top_texts()[:12]}")
        pause(300)


def wait_route(prefix, timeout=8000):
    """等确认弹窗版本一行下面那句以 prefix 开头 (只看最上面那个窗口: 后面通知的右栏也有「自动 · 」), 返回它."""
    end = time.time() + timeout / 1000
    while True:
        found = next((t for t in top_texts() if t.startswith(prefix)), "")
        if found:
            return found
        if time.time() > end:
            raise WalkFail(f"版本一行下面不是「{prefix}…」: {top_texts()[:16]}")
        pause(300)


# ---------------------------------------------------------------------------------------------------------------------
@lane("page", "U8 · 订阅页三格与卡上那一行：等待更新、下载失败 / 版本异常（提醒色）、等待查找版本、暂无符合偏好的版本；暂停那一行")
def _():
    reset()
    restart_app()
    # 查版本的队摆成空的 (真排着队时没有版本的卡写排第几, 盖过别的那几句; 排队那一张下面单独摆)
    stage(selectionQueued="")
    # 先把偏好放开到 BT、在线再订, 一直留到结尾 (cleanup 改回只查网盘): 几部都查得到版本, 卡下照各自的状态写, 也不弹「暂无符合偏好的版本」.
    # 中途改偏好的话, 这一类的作品当场照新偏好重挑, 只查网盘时一部都挑不到; 「暂无符合」那一张卡下面单独摆
    # 「正在更换资源」只写在有在用的版本的作品上: AIRING 定下自动的版本, 已播的集都跳过 (不真下)
    find_versions()
    follow(AIRING_SOLO, NOT_AIRED, LOCAL, THIRD)
    subscribe_downloading(AIRING)
    wait_version_in_use(AIRING)
    open_subscriptions()
    for _ in range(20):
        counts = tab_counts()
        if counts == {"连载中": 2, "等待开播": 1, "已完结": 2}:
            break
        pause(1000)
    else:
        raise WalkFail(f"三格该是 连载中 2 / 等待开播 1 / 已完结 2: {counts}")
    focus("连载中 · 2")
    selected("连载中 · 2")
    snap("w_page_tabs", "订阅页：三格 连载中 / 等待开播 / 已完结，每格写几部；新进本页落在「连载中」", compare="all")

    enter_tab_cards("连载中")
    labels = [t for t in all_texts() if t.startswith(AIRING_NAME + " · ") or t.startswith(AIRING_SOLO_NAME + " · ")]
    print("== 连载中:", labels)
    snap("w_page_airing", "连载中：卡下「更新到第 N 集 · 下一集…」或「第 N 集等待更新」，封面角上是没看的集数", compare="all")

    enter_tab_cards("等待开播")
    label = screen().focus_label
    if label != NOT_AIRED_NAME + " · 开播日期未定":
        raise WalkFail("等待开播的卡下该写开播日期（未定的写「开播日期未定」）: " + label)
    snap("w_page_upcoming", "等待开播：卡下写开播日期（未定的写「开播日期未定」）（A7）", compare="all")

    enter_tab_cards("已完结")
    card_line(LOCAL_NAME, want="已下载 %d 集" % len(LOCAL_DONE))
    snap("w_page_finished", "已完结：卡下「共 N 集 · 已下载 M 集」（本机别处缓存的也算）", compare="all")

    # 卡下那一行 (摆出来的, 最新一集界面上算在计划里): 下载失败、更新延迟 (卡下写「版本异常」) 用提醒色; 正在更换资源不用; 查完了也没有符合偏好的版本
    latest = latest_aired(engine_episodes(AIRING))
    sort = sort_text(latest)
    enter_tab_cards("连载中")
    stage_planned(AIRING, latest, stage="PROBLEM", why="stuck")
    card_line(AIRING_NAME, want="下载失败")
    wait_notice("下载失败 · 第 " + sort + " 集", of=AIRING_NAME)
    snap("w_page_failed", "一集下载失败（摆出来的）：卡下「下载失败」（提醒色）；通知里一条「下载失败 · 第 N 集」（U8、U11）", compare="all")
    stage_planned(AIRING, latest, stage="PROBLEM")
    card_line(AIRING_NAME, want="版本异常")
    wait_notice("当前版本尚未更新第 " + sort + " 集", of=AIRING_NAME)
    snap("w_page_late", "一集更新延迟（摆出来的）：卡下「版本异常」（提醒色）；通知那一条换成「当前版本尚未更新第 N 集」（A22）", compare="all")
    stage(subject=AIRING, episode=latest["id"], stage="none")
    stage(subject=AIRING_SOLO, miss=1, found="720P")
    card_line(AIRING_SOLO_NAME, want="暂无符合偏好的版本")
    snap("w_page_no_version", "查完了也没有符合版本偏好的版本（摆出来的）：卡下「暂无符合偏好的版本」（A8）", compare="all")
    # 没有版本而在查版本的队里 (摆出来的): 盖过「暂无符合偏好的版本」, 写排第几 (正在查的那一部算在前面: 一部在查、两部排着, 排着的第一部是第 2/3)
    stage(selectionChecking=AIRING, selectionQueued=f"{AIRING_SOLO},{PREQUEL}")
    card_line(AIRING_SOLO_NAME, want="等待查找版本 · 排第 2 位，共 3 部")
    snap("w_page_queued", "没有版本、在查版本的队里（摆出来的，一部在查、两部排着）：卡下「等待查找版本 · 排第 2 位，共 3 部」（正在查的算在前面），盖过「暂无符合偏好的版本」", compare="all")
    stage(selectionQueued="")
    stage(subject=AIRING_SOLO, miss=0)

    # 自动下载暂停 (摆出来的): 标签行下面一行写原因
    stage_planned(AIRING, latest, stage="HELD")
    stage(pause="low_space")
    see("存储空间不足，自动下载已暂停", timeout=15000)
    wait_notice("存储空间不足，自动下载已暂停")
    snap("w_page_paused", "有集等着下时空间不够（摆出来的）：标签行下面一行「存储空间不足，自动下载已暂停」，通知里同一条", compare="all")
    # 焦点在那一行上时它没了: 焦点留在订阅页 (标签行或卡上), 不跑到别的页
    stage(clear=1)
    gone("存储空间不足，自动下载已暂停", timeout=8000)
    pause(1000)
    if not tab_counts():
        raise WalkFail("焦点所在的「自动下载已暂停」那一行没了以后离开了订阅页: 焦点在「%s」" % screen().focus_label)

    # 卡上长按: 收藏菜单, 「订阅」打勾; 卡上按确定: 订阅详情
    enter_tab_cards("已完结")
    goto(LOCAL_NAME + " · ")
    ok(LOCAL_NAME, hold=900)
    see("想看", timeout=5000)
    checked("订阅", True)
    hasnt("订阅详情")
    keys("BACK")
    gone("想看")
    ok(LOCAL_NAME)
    see("取消订阅", timeout=8000)
    focus("播放")
    pause(1500)
    snap("w_page_hero", "卡上按确定：进这部作品的订阅详情", compare="all")
    keys("BACK")
    see("已完结 · 2", timeout=8000)
    cleanup()


# ---------------------------------------------------------------------------------------------------------------------
@lane("detail", "U9 · 订阅详情：版本那一行照哪一种写、一排按钮、「已查到版本 · 查看」那一行开逐部查看、每集一行、下载管理、一集的详情")
def _():
    # 出厂设置 (两类都不下载); 照默认订上的已完结那一部留在「已查到版本」里 (没看过)
    reset()
    restart_app()
    # 版本偏好留着 BT 与在线, 一直到下载管理那一段: 偏好改了应用会重判版本, 只看网盘时自动定下的 BT 版本不满足偏好,
    # 版本那一行就成了「暂无符合偏好的版本」, 等不到「自动 · 」
    find_versions()
    follow(AIRING_SOLO)
    subscribe_by_default(PREQUEL)
    wait_decided(AIRING_SOLO, PREQUEL)
    # 查版本的队摆成空的 (真排着队时没有版本的那一行写排第几, 盖过「暂无符合偏好的版本」; 排队那一张下面单独摆)
    stage(selectionQueued="")

    # 不下载的: 版本那一行「自动 · 类别 · 版本」
    open_detail(AIRING_SOLO, AIRING_SOLO_NAME)
    focus("播放第 ")
    has("下载管理", "作品详情", "订阅设置", "取消订阅", "订阅版本")
    version = wait_text("自动 · ", timeout=10000)
    note("版本那一行：「" + version + "」")
    rows = detail_rows()
    print("== 每集:", rows[:4])
    snap("w_detail_auto", "不下载的连载中作品：一排 播放第 N 集 · 订阅版本 · 下载管理 · 作品详情 · 订阅设置 · 取消订阅；版本那一行「自动 · 类别 · 版本」；每集一行写「不下载 / 已播出」，下一集写几时播出（U9）", compare="all")
    keys("RIGHT*7")
    focus("取消订阅")
    keys("LEFT*7")
    focus("播放第 ")
    keys("DOWN")
    first_row = screen().focus_label
    if first_row.startswith("已查到版本"):
        keys("DOWN")
        first_row = screen().focus_label
    if not first_row.startswith("第 "):
        raise WalkFail("按钮上按下该进列表: " + first_row)
    keys("UP")
    if screen().focus_label.startswith("已查到版本"):
        keys("UP")
    focus("播放第 ")
    note("按钮两头按了不动；按下进列表第一行（" + first_row + "），再按上回到「播放」")

    # A8 只提供分辨率，没有不符合偏好的版本数量。详情只显示一次查找结果。
    stage(subject=AIRING_SOLO, miss=1, found="720P")
    line = wait_text("暂未找到版本", timeout=10000)
    if "暂无符合偏好的版本 · " in line:
        raise WalkFail(f"版本行重复说明查找结果：{line}")
    snap("w_detail_no_version", "查完了也没有符合偏好的版本（摆出来的）：版本那一行「" + line + "」（A8）", compare="all")
    # 在查版本的队里 (摆出来的): 版本那一行写排第几, 正在查的写「正在查找版本」
    stage(selectionQueued=f"{PREQUEL},{AIRING_SOLO}")
    wait_text("等待查找版本 · 排第 2 位，共 2 部", timeout=10000)
    snap("w_detail_queued", "没有版本、在查版本的队里（摆出来的）：版本那一行「等待查找版本 · 排第 2 位，共 2 部」", compare="all")
    stage(selectionChecking=AIRING_SOLO)
    wait_text("正在查找版本", timeout=10000)
    stage(selectionQueued="")
    stage(subject=AIRING_SOLO, miss=0)

    # 还在「已查到版本」里的一部: 最上面一行「已查到版本 · 查看」, 按确定开逐部查看停在它 (§12)
    keys("BACK")
    open_detail(PREQUEL, PREQUEL_NAME)
    row = wait_text("已查到版本 · 查看", timeout=10000)
    wait_text("自动 · ")
    snap("w_detail_review_row", "照默认订上、还在「已查到版本」里没看过的一部：最上面一行「已查到版本 · 查看」；版本那一行「自动 · 类别 · 版本」（§12）", compare="all")
    goto(row)
    ok(row)
    wait_review_dialog()
    wait_dialog()
    top_has(PREQUEL_NAME)
    selected("不下载")
    snap("w_detail_review_dialog", "「已查到版本 · 查看」按确定：开逐部查看，停在这一部（§12）")
    keys("BACK")
    gone_dialog()
    if not review_of(PREQUEL):
        raise WalkFail("逐部查看按返回不存: 这一部还在「已查到版本」里")

    # 下载管理 (只查网盘: 测试包没登网盘, 找不到资源, 不真的下)
    only_drive()
    keys("BACK")
    open_detail(AIRING_SOLO, AIRING_SOLO_NAME)
    open_download_dialog(AIRING_SOLO_NAME)
    top_has("自动下载", "选择已看剧集", "全选")
    checked("自动下载", False)
    snap("w_detail_download", "按「下载管理」：下载弹窗，上面「自动下载」（没开），筛选「全部 / 未下载 / 下载中 / 已下载」后面写集数，列全部已播出的剧集；底下「删除 0 集」「下载 0 集」按不了")
    close_top()
    gone_dialog()

    # 本机有下载的作品 (那几份不是订阅下的): 长按一集开这一集的详情; 按钮靠右 播放 · 更换资源… · 删除下载
    # (删除下载删本机这一集的各份, 谁下的都算, O12 / A205), 焦点在「播放」
    follow(LOCAL)
    open_detail(LOCAL, LOCAL_NAME)
    goto("播放第 ")
    keys("DOWN")
    done_row = "第 " + LOCAL_DONE[0] + " 集 · "
    down_until(done_row)
    row = screen().focus_label
    if "已下载" not in row:
        raise WalkFail("本机下好的那一集该写「已下载」: " + row)
    ok(done_row, hold=900)
    wait_dialog()
    focus_is("播放")
    top_has("播放", "更换资源…")
    top_has("删除下载")
    snap("w_detail_episode", "长按本机下好的一集（不是订阅下的）：这一集的详情；按钮靠右 播放 · 更换资源… · 删除下载（O12 谁下的都删），焦点在「播放」")
    close_top()
    gone_dialog()
    cleanup()


# ---------------------------------------------------------------------------------------------------------------------
@lane("versions", "U10 · 版本列表：「按偏好自动选择」在最前，再是各版本；选一个就是指定它，选「自动」改回自动；当场生效、弹提示，版本那一行跟着换")
def _():
    reset()
    restart_app()
    find_versions()
    follow(AIRING_SOLO)
    wait_decided(AIRING_SOLO)
    open_detail(AIRING_SOLO, AIRING_SOLO_NAME)
    wait_text("自动 · ", timeout=10000)
    goto("订阅版本", exact=True)
    ok("订阅版本")
    see("更改版本", timeout=10000)
    wait_dialog()
    wait_versions()
    top_has("按偏好自动选择")
    top_hasnt("跟随观看")
    print("== 版本列表:", [t for t in top_texts() if t][:30])
    snap("w_versions", "订阅详情「订阅版本」：版本列表，签上面「按偏好自动选择」（现在的，铺浅底），签只有有版本的类别（没有「全部」），落在此刻用的那个版本所在的类别；列出来的版本满足偏好的在前，此刻用的标「当前版本」，别的折起（U10）")

    # 长按一个版本: 它的详情叠在版本列表上 (同宽同位置, 实底, 版本列表被压暗); 返回回到版本列表
    goto("按偏好自动选择")
    first = to_first_version()
    ok(first.split(" · ")[0], hold=900)
    top_gone("按偏好自动选择")
    see("选择", timeout=8000)
    snap("w_versions_details", "长按一个版本：它的详情叠在版本列表上，与版本列表同宽同位置（像同一张卡翻到下一页），实底，窗外照常压暗（弹窗叠弹窗）")
    keys("BACK")
    see("按偏好自动选择", timeout=8000)
    wait_dialog()
    note("详情按返回：回到版本列表")

    # 选一个版本: 指定它 (照列表的结构找: 跳过「自动」与签, 落第一行版本或第一颗线路胶囊)
    goto("按偏好自动选择")
    picked = to_first_version()
    ok(picked.split(" · ")[0])
    toast = toast_starting("版本已")
    gone_dialog()
    wait_text("指定 · ", timeout=10000)
    if prep_subject(AIRING_SOLO).get("mode") != "PINNED":
        raise WalkFail(f"选了一个版本该是指定: {prep_subject(AIRING_SOLO).get('mode')}")
    snap("w_versions_pinned", "选一个版本：当场生效，提示「" + toast + "」，版本那一行换成「指定 · 类别 · 版本」（U10）", delay=600, compare="toasts")
    quiet_toasts()

    # 选「按偏好自动选择」: 改回自动
    goto("订阅版本", exact=True)
    ok("订阅版本")
    wait_versions()
    goto("按偏好自动选择")
    ok("按偏好自动选择")
    toast = toast_starting("版本已改回自动")
    gone_dialog()
    wait_text("自动 · ", timeout=10000)
    if prep_subject(AIRING_SOLO).get("mode") != "AUTO":
        raise WalkFail(f"选「自动」该改回自动: {prep_subject(AIRING_SOLO).get('mode')}")
    snap("w_versions_auto", "版本列表里选「按偏好自动选择」：当场生效，提示「" + toast + "」，版本那一行换回「自动 · …」（U10）", delay=600, compare="toasts")
    only_drive()
    cleanup()


# ---------------------------------------------------------------------------------------------------------------------
@lane("attention", "U11 · 出了问题（一部一条，按集写）：「下载失败 · 第 N 集」「当前版本尚未更新第 N 集」；右栏每集写怎么了、应用做了什么；「更换第 N 集的资源」开这一集的资源列表，「更改版本」开有这一集的版本列表（A22、A24）")
def _():
    reset()
    subscribe_downloading(AIRING)
    latest = latest_aired(engine_episodes(AIRING))
    sort = sort_text(latest)
    # 下载失败 (摆出来的, 拿不到种子信息; 没另找过): 右栏「第 N 集」下写怎么下不成的、当前版本没有其他可用资源; 操作两颗
    stage_planned(AIRING, latest, stage="PROBLEM", why="no_info")
    failed = wait_notice("下载失败 · 第 " + sort + " 集", of=AIRING_NAME)
    home()
    open_notices()
    notice_focus(failed)
    see("更换第 " + sort + " 集的资源", timeout=8000)
    has("更改版本")
    see("30 分钟内未能获取种子信息", timeout=5000)
    print("== 下载失败的右栏:", [t for t in top_texts() if t])
    snap("w_attention_failed", "「下载失败 · 第 N 集」（摆出来的）：右栏「第 N 集」下写拿不到种子信息、当前版本没有其他可用资源；操作「更换第 N 集的资源」「更改版本」（U11）")
    ok(failed)
    focus("更换第 ")
    ok("更换第 ")
    wait_dialog()
    pause(1200)
    print("== 更换资源开的弹窗:", [t for t in top_texts() if t][:12])
    top_hasnt(NOTICE_LIST)
    snap("w_attention_failed_dialog", "按「更换第 N 集的资源」：开这一集的资源列表（同订阅详情里的），盖在通知中心上面")
    keys("BACK")
    back_to_notices()
    stage(subject=AIRING, episode=latest["id"], stage="none")
    wait_no_notice("下载失败 · 第 ")
    note("把假状态撤掉：那一条自己没了")
    close_notices()

    # 更新延迟时，「选择资源」打开单集列表，「更改版本」打开整部订阅的版本列表。
    stage_planned(AIRING, latest, stage="PROBLEM")
    late = wait_notice("当前版本尚未更新第 " + sort + " 集", of=AIRING_NAME)
    open_notices()
    notice_focus(late)
    see("更新延迟", timeout=8000)
    has("选择第 " + sort + " 集的资源")
    has("更改版本")
    print("== 更新延迟的右栏:", [t for t in top_texts() if t])
    snap("w_attention_late", "「当前版本尚未更新第 N 集」（摆出来的）：右栏「第 N 集」下写「更新延迟」；操作「选择第 N 集的资源」「更改版本」（A22、U11）")
    ok(late)
    focus("选择第 ")
    goto("更改版本", exact=True)
    ok("更改版本")
    wait_dialog()
    top_has("更改订阅版本", "更改适用于整部作品。")
    top_hasnt(NOTICE_LIST)
    snap("w_attention_late_versions", "从单集通知更改订阅版本，标题和提示说明更改适用于整部作品")
    keys("BACK")
    back_to_notices()
    stage(subject=AIRING, episode=latest["id"], stage="none")
    wait_no_notice("当前版本尚未更新第 ")
    note("把假状态撤掉：那一条自己没了")
    close_notices()
    cleanup()


# ---------------------------------------------------------------------------------------------------------------------
# J7 十种阶段在订阅详情每集一行上的写法 (A39): 阶段 (api/debug/subscribe/stage 的 stage 与 why) → 行上要有的字
STAGE_ROWS = [
    ({"stage": "PROBLEM"}, "更新延迟"),
    ({"stage": "PROBLEM", "why": "stuck"}, "没有下载进度"),
    ({"stage": "DOWNLOADING"}, "下载中"),
    ({"stage": "HELD"}, "等待下载"),
    ({"stage": "DOWNLOADED"}, "已下载"),
    ({"stage": "DELETED"}, "已删除"),
    ({"stage": "SKIPPED"}, "不下载"),
    ({"stage": "AVAILABLE"}, "可播放"),
    ({"stage": "WAITING"}, "等待更新"),
]


@lane("stages", "U9 · 订阅详情每集一行照 J7 写阶段（A39）：等待播出 / 出了问题 · 原因 / 下载中 / 等待下载 / 已下载 / 已删除 / 不下载 / 可播放 / 等待更新 / 等待版本（摆出来的）")
def _():
    reset()
    find_versions()
    follow(AIRING)
    wait_told(AIRING)
    episodes = engine_episodes(AIRING)
    aired = sorted((e for e in episodes if e["stage"] != "NOT_AIRED"), key=lambda e: float(e["sort"]))
    upcoming = [e for e in episodes if e["stage"] == "NOT_AIRED"]
    if len(aired) < len(STAGE_ROWS) + 1:
        raise WalkSkip(f"{AIRING_NAME} 已播出的集不够摆 {len(STAGE_ROWS) + 1} 种: {len(aired)} 集; 换一部播得多的连载")
    stage(selectionQueued="")
    for (params, _), episode in zip(STAGE_ROWS, aired):
        stage_planned(AIRING, episode, **params)
    # 等待版本: 这一部还没有版本时每集写它 (摆在剩下的那一集上)
    stage_planned(AIRING, aired[len(STAGE_ROWS)], stage="NO_VERSION")
    open_detail(AIRING, AIRING_NAME)
    goto("播放第 ")
    keys("DOWN")
    seen = {}
    for _ in range(len(episodes) + 4):
        for row in detail_rows():
            seen[row.split(" · ")[0]] = row
        before = screen().focus_label
        keys("DOWN")
        if screen().focus_label == before:
            break
    print("== 每集一行:", list(seen.values()))
    wrong = []
    for (params, want), episode in zip(STAGE_ROWS, aired):
        row = seen.get("第 " + sort_text(episode) + " 集", "")
        if want not in row:
            wrong.append(f"第 {sort_text(episode)} 集 ({params}) 该写「{want}」: {row}")
    row = seen.get("第 " + sort_text(aired[len(STAGE_ROWS)]) + " 集", "")
    if "等待版本" not in row:
        wrong.append("等待版本: " + row)
    if upcoming and "等待播出" not in seen.get("第 " + sort_text(upcoming[0]) + " 集", ""):
        wrong.append("未播出: " + seen.get("第 " + sort_text(upcoming[0]) + " 集", ""))
    if wrong:
        raise WalkFail("每集一行的阶段不对: " + "; ".join(wrong))
    snap("w_stages", "订阅详情每集一行（摆出来的）：等待播出、出了问题 · 更新延迟 / 下载停滞（提醒色）、下载中、等待下载、已下载、已删除、不下载、可播放、等待更新、等待版本（A39、J7）", compare="all")
    stage(clear=1)
    cleanup()


# ---------------------------------------------------------------------------------------------------------------------
@lane("unsubscribe", "U12 · 取消订阅的确认：焦点在「取消订阅」，同系列 / 新作通知与删除下载两个勾选一打开都不勾；确认关着时直接取消（A32）")
def _():
    reset()
    follow(LOCAL)
    # 这个系列开着新作通知: 「同系列」那个勾选写关闭新作通知
    call("api/debug/prep/newworks/on", subject=LOCAL)
    call("api/debug/subscribe/open", what="unsubscribe", subject=LOCAL)
    see("取消订阅「" + LOCAL_NAME + "」？", timeout=8000)
    focus_is("取消订阅")
    top_has("取消后，所选作品将从订阅页移除，也不会再自动下载。")
    done = len(LOCAL_DONE)
    delete_label = next((t for t in top_texts() if t.startswith("同时删除已下载的 %d 集（" % done)), None)
    if delete_label is None:
        raise WalkFail("本机有下好的集: 该有「同时删除已下载的 %d 集（…）」: %s" % (done, top_texts()[:20]))
    series_label = "同时关闭此系列的新作通知"
    top_has(series_label, "已下载的内容保留，可在「下载」中删除。")
    checked(series_label, False)
    checked(delete_label, False)
    buttons = [t for t in top_texts() if t in ("取消订阅", "取消订阅并删除", "取消")]
    if buttons != ["取消", "取消订阅"]:
        raise WalkFail(f"底下一排从左到右该是 取消 / 取消订阅: {buttons}")
    snap("w_unsub_local", "本机有下载、系列开着新作通知：标题靠左；两个勾选（关闭新作通知、删除已下载的 N 集（大小））一打开都不勾，下面一句写下好的保留；底下一排靠右「取消」「取消订阅」，焦点在「取消订阅」（A32、U12）")
    keys("UP")
    focus_is(delete_label)
    ok(delete_label)
    checked(delete_label)
    focus_is(delete_label)
    top_has("将删除这些剧集在本机的所有已下载版本。删除后无法恢复。")
    snap("w_unsub_delete", "勾选删除时「取消订阅」显示错误色，提示会删除本机所有已下载版本，焦点保留在勾选项")
    ok(delete_label)
    checked(delete_label, False)
    # 最后一个勾选按下回到要做的那件事 (最右那颗), 不落「取消」
    keys("DOWN")
    focus_is("取消订阅")
    keys("UP*2")
    focus_is(series_label)
    ok(series_label)
    checked(series_label)
    goto("取消订阅", exact=True)
    ok("取消订阅")
    see("已关闭新作通知", timeout=8000)
    if LOCAL in subscribed():
        raise WalkFail("该取消订阅了")
    if get("api/debug/prep/newworks").get("watches"):
        raise WalkFail("勾了同系列那个勾选: 新作通知该关掉")
    pause(2000)
    after = next((g for g in get("api/caches")["groups"] if g["id"] == LOCAL), None)
    if after is None or not any(i["st"] == "done" for i in after["items"]):
        raise WalkFail(f"没勾删除: 下好的那一集该留在本机: {after}")
    note("勾上「同时关闭此系列的新作通知」按「取消订阅」：取消订阅、关掉新作通知，下好的留在本机")
    quiet_toasts()

    # 操作前确认 · 取消订阅关着: 直接取消、保留下载
    follow(AIRING_SOLO)
    call("api/debug/subscribe/set", **{"confirm.unsubscribe": 0})
    call("api/debug/subscribe/open", what="unsubscribe", subject=AIRING_SOLO)
    see("已取消订阅", timeout=8000)
    hasnt("取消订阅「")
    snap("w_unsub_direct", "设置里关了「操作前确认 · 取消订阅」：不弹确认，直接取消，提示一句（U12）", delay=600, compare="toasts")
    if AIRING_SOLO in subscribed():
        raise WalkFail("该直接取消订阅了")
    cleanup()


# ---------------------------------------------------------------------------------------------------------------------
@lane("leave", "U13 · 收藏通知取消那一侧：两部订着的改成「提示取消订阅」的状态，不取消、并进「2 部作品已标为抛弃」；「取消订阅…」全勾着，「取消这 N 部作品的订阅」保留下载（A19、A39）")
def _():
    reset(unsubscribeOn="DROPPED")
    follow(AIRING_SOLO, LOCAL)
    # 看到的收藏状态跨轮留着 (上一轮可能已经记成了抛弃): 先同步成清单外的「想看」, 下面那一下才算变了
    for subject in (AIRING_SOLO, LOCAL):
        call("api/debug/subscribe/synced", subject=subject, type="WISH")
    pause(1000)
    for subject in (AIRING_SOLO, LOCAL):
        call("api/debug/subscribe/synced", subject=subject, type="DROPPED")
    wait_asked({AIRING_SOLO: "UNSUBSCRIBE", LOCAL: "UNSUBSCRIBE"})
    title = wait_notice("2 部作品已标为抛弃")
    if not {AIRING_SOLO, LOCAL} <= set(subscribed()):
        raise WalkFail("改成清单里的状态只发通知, 不取消订阅, 等用户在通知里选")
    home()
    open_notices()
    notice_focus(title)
    see("标为抛弃", timeout=8000)
    has(AIRING_SOLO_NAME, LOCAL_NAME, "标为抛弃", "取消订阅…", "取消这 2 部作品的订阅", "忽略")
    snap("w_leave_notice", "两部订着的改成抛弃：「2 部作品已标为抛弃」，右栏一部一行写改成了什么；操作「取消订阅…」「取消这 N 部作品的订阅」「忽略」（A19、U13）")
    ok(title)
    focus("取消订阅…")
    ok("取消订阅…")
    see("选择要取消订阅的作品", timeout=8000)
    wait_dialog()
    done, total = picked_counts()
    if (done, total) != (2, 2):
        raise WalkFail(f"一打开两部都勾着: 已选 {done} / {total}")
    top_has("取消订阅 2 部", "已下载的剧集会保留")
    snap("w_leave_pick", "「取消订阅…」：勾选弹窗，一打开两部都勾着，主按钮「取消订阅 2 部」，底下说保留下载（A19）")
    keys("BACK")
    back_to_notices()
    if not {AIRING_SOLO, LOCAL} <= set(subscribed()):
        raise WalkFail("勾选弹窗上按返回什么都不动")
    notice_focus(title)
    ok(title)
    focus("取消订阅…")
    keys("RIGHT")
    focus_is("取消这 2 部作品的订阅")
    ok("取消这 2 部作品的订阅")
    toast = toast_starting("已取消订阅 2 部作品", timeout=10000)
    wait_no_notice("已标为抛弃")
    if AIRING_SOLO in subscribed() or LOCAL in subscribed():
        raise WalkFail(f"两部都该取消: {sorted(subscribed())}")
    if asks():
        raise WalkFail(f"取消了的从收藏通知里拿掉: {asks()}")
    after = next((g for g in get("api/caches")["groups"] if g["id"] == LOCAL), None)
    if after is None or not any(i["st"] == "done" for i in after["items"]):
        raise WalkFail(f"下好的那一集该留在本机: {after}")
    snap("w_leave_done", "「取消这 N 部作品的订阅」：两部都取消，提示「" + toast + "」，下好的留着，那一条通知消失（A19）", delay=600, compare="toasts")
    close_notices()
    cleanup()


# ---------------------------------------------------------------------------------------------------------------------
@lane("links", "U15 · 收藏联动只发通知：这台电视上、别的设备上把收藏改成「提示订阅」的状态都不订，并进「2 部作品已标为在看」；「订阅…」开导入收藏、这几部勾好，按了才订；「忽略」都不处理（A18、A20、A74）")
def _():
    reset(subscribeOn="DOING")
    find_versions()
    # 这台电视上改 (手机控制台改收藏同这台电视上改, 写进测试账号的收藏, 最后改回原来的); 别的设备上改的用同步进来的
    before = get("api/subject/collection", id=AIRING_SOLO).get("collection")
    try:
        collection_links()
    finally:
        if before and before not in ("NOT_COLLECTED", "DOING"):
            quiet_call("api/subject/collection", id=AIRING_SOLO, type=before)
    cleanup()


def collection_links():
    # 看到的收藏状态跨轮留着: 先改成清单外的状态, 下面那一下才算变了; 第一次同步只记下 (A20)
    call("api/subject/collection", id=AIRING_SOLO, type="ON_HOLD")
    for subject in (FIRST, SINGLE):
        call("api/debug/subscribe/synced", subject=subject, type="WISH")
    pause(1000)
    if set(asks()) & {AIRING_SOLO, FIRST, SINGLE}:
        raise WalkFail(f"改成清单外的状态不进收藏通知: {asks()}")
    call("api/subject/collection", id=AIRING_SOLO, type="DOING")
    call("api/debug/subscribe/synced", subject=FIRST, type="DOING")
    wait_asked({AIRING_SOLO: "SUBSCRIBE", FIRST: "SUBSCRIBE"})
    if AIRING_SOLO in subscribed() or FIRST in subscribed():
        raise WalkFail(f"收藏改成在看只发通知, 不订: {sorted(subscribed())}")
    title = wait_notice("2 部作品已标为在看")
    home()
    open_notices()
    notice_focus(title)
    see("标为在看", timeout=8000)
    has(AIRING_SOLO_NAME, FIRST_NAME, "订阅…", "忽略")
    hasnt("取消订阅…")
    snap("w_links_notice", "这台电视上与别的设备上各把一部改成在看（勾了「提示订阅的收藏状态 · 在看」）：都不订，并进「" + title + "」，右栏一部一行；操作「订阅…」「忽略」（A18、U15）")
    # 「订阅…」: 导入收藏, 这两部预先勾好; 按返回什么都不动
    ok(title)
    focus("订阅…")
    ok("订阅…")
    gone("正在获取 Bangumi 收藏", timeout=60000)
    label = wait_text("订阅 2 部", timeout=15000)
    wait_dialog()
    snap("w_links_import", "「订阅…」：开导入收藏，通知里的两部预先勾好，主按钮「" + label + "」（A18、A53）")
    keys("BACK")
    back_to_notices()
    if AIRING_SOLO in subscribed() or FIRST in subscribed() or set(asks()) != {AIRING_SOLO, FIRST}:
        raise WalkFail(f"导入收藏上按返回什么都不动: 订阅 {sorted(subscribed())}, 收藏通知 {asks()}")
    notice_focus(title)
    ok(title)
    focus("订阅…")
    ok("订阅…")
    gone("正在获取 Bangumi 收藏", timeout=60000)
    wait_text("订阅 2 部", timeout=15000)
    wait_dialog()
    goto("订阅 2 部")
    ok("订阅 2 部")
    toast = toast_starting("已订阅 2 部作品", timeout=10000)
    wait_no_notice("已标为在看")
    if not {AIRING_SOLO, FIRST} <= set(subscribed()):
        raise WalkFail(f"按「订阅 2 部」两部都订上: {sorted(subscribed())}")
    # 照常订上: 后台查版本 (查到了进「已查到版本」, 只查网盘时查完了也没有)
    for subject in (AIRING_SOLO, FIRST):
        wait_told(subject)
    if asks():
        raise WalkFail(f"订上的从收藏通知里拿掉: {asks()}")
    snap("w_links_subscribed", "按「订阅 2 部」：两部照常订上，提示「" + toast + "」，收藏通知消失（A18）", delay=600, compare="toasts")
    close_notices()
    quiet_toasts()
    # 「忽略」: 列着的都不处理, 通知消失 (A74)
    call("api/debug/subscribe/synced", subject=SINGLE, type="DOING")
    wait_asked({SINGLE: "SUBSCRIBE"})
    title = wait_notice("1 部作品已标为在看")
    home()
    open_notices()
    notice_focus(title)
    ok(title)
    focus("订阅…")
    goto("忽略", exact=True)
    ok("忽略")
    wait_no_notice("已标为在看")
    if SINGLE in subscribed() or SINGLE in asks():
        raise WalkFail(f"「忽略」不订、从收藏通知里拿掉: 订阅 {sorted(subscribed())}, 收藏通知 {asks()}")
    note("「忽略」：那一条通知消失，那一部不订（A74）")
    close_notices()


# ---------------------------------------------------------------------------------------------------------------------
@lane("settings", "U14 · 设置「订阅」（§15）：两类作品「不下载 / 自动下载」（出厂不下载，小字写后果）、提示订阅 / 提示取消订阅的收藏状态、主屏操作、操作前确认、版本偏好（播放 / 下载两栏）、断更等待时间（BT / 网盘 / 在线各一行）、BT 下载停滞时限、导入收藏（底下一句写几部自动下载）")
def _():
    reset()
    home()
    open_settings("SUBSCRIPTION", "未完结作品")
    has("启用订阅", "未完结作品 · 不下载", "已完结作品 · 不下载", "新集通知时间 · 下载完成后", "不下载作品的新集通知 · 找到资源后")
    hasnt("只看更新", "下载前确认", "指定版本更新延迟时")
    print("== 设置「订阅」:", [t for t in all_texts() if t][:40])
    snap("w_settings", "设置「订阅」：启用订阅 · 未完结作品 / 已完结作品（出厂不下载）· 提示订阅 / 提示取消订阅的收藏状态 · 主屏操作 · 操作前确认 · 版本偏好 · "
         "断更等待时间 · BT 下载停滞时限 · 导入收藏（§15）", compare="all")
    # 两类作品: 两档, 各写后果
    goto("未完结作品 · 不下载")
    ok("未完结作品")
    see("‹ 未完结作品", timeout=5000)
    focus("不下载 · ✓")
    see("只接收更新通知。可随时选择版本并开启自动下载。")
    keys("DOWN")
    focus("自动下载")
    see("按偏好选定版本后自动开始下载。")
    hasnt("下载前确认")
    snap("w_settings_mode", "「未完结作品」：两档「不下载 / 自动下载」，焦点那一档右边写它的后果（§15）")
    keys("BACK")
    see("未完结作品 · 不下载", timeout=5000)
    # 控制台改的, 设置页跟着
    call("api/debug/subscribe/set", **{"unfinished.mode": "auto"})
    see("未完结作品 · 自动下载", timeout=8000)
    call("api/debug/subscribe/set", **{"unfinished.mode": "off"})
    see("未完结作品 · 不下载", timeout=8000)
    note("控制台改连载中那一类：设置页那一行当场跟着写")

    # 不下载作品的新集通知: 两档, 焦点那一档右边写它的后果 (11.1a)
    goto("不下载作品的新集通知 · 找到资源后")
    ok("不下载作品的新集通知")
    see("‹ 不下载作品的新集通知", timeout=5000)
    focus("找到资源后 · ✓")
    see("在后台查找所选版本，找到新集后通知，收到时即可播放。")
    keys("DOWN")
    focus("播出后")
    see("不在后台查找资源，适合性能较弱的设备。剧集播出后就通知，此时可能还没有可播放的资源。")
    snap("w_settings_aired", "「不下载作品的新集通知」：找到资源后 / 播出后，焦点那一档右边写它的后果（11.1a）")
    keys("BACK")
    see("不下载作品的新集通知 · 找到资源后", timeout=5000)

    # 断更等待时间: 计时起点一行两档, BT / 网盘 / 在线各一行六档
    scroll_to("断更等待时间")
    ok("断更等待时间")
    see("‹ 断更等待时间", timeout=5000)
    has("计时起点 · 平时的更新时间", "BT · 1 天", "网盘 · 1 天", "在线 · 6 小时",
        "超过所选等待时间仍未更新时，你会收到通知。若已开启自动下载，应用还会为本集查找其他版本。")
    snap("w_settings_late_wait", "「断更等待时间」：计时起点（出厂平时的更新时间）与 BT / 网盘 / 在线各一行（出厂 1 天 / 1 天 / 6 小时），右边写什么算断更（§15、S2）")
    ok("计时起点 · 平时的更新时间")
    see("‹ 计时起点", timeout=5000)
    has("平时的更新时间", "播出时间")
    focus("平时的更新时间 · ✓")
    see("根据当前版本最近 4 集的更新延迟估算，适合平时更新较晚的字幕组。暂无记录时，从播出时间开始计时。")
    snap("w_settings_late_wait_from", "「计时起点」两档：平时的更新时间（选着）/ 播出时间，焦点那一档右边写从哪算、适合什么（T10）")
    keys("BACK")
    see("‹ 断更等待时间", timeout=5000)
    ok("BT · 1 天")
    see("‹ BT", timeout=5000)
    has("6 小时", "12 小时", "2 天", "3 天", "7 天")
    focus("1 天 · ✓")
    snap("w_settings_late_wait_hours", "BT 那一行的几档：6 小时 / 12 小时 / 1 天（选着）/ 2 天 / 3 天 / 7 天（T10）")
    keys("BACK")
    see("‹ 断更等待时间", timeout=5000)
    keys("BACK")
    see("断更等待时间 · ", timeout=5000)

    # 导入收藏: 底下一句照勾的与各类设置写几部自动下载 (都不下载时「均不下载」)
    scroll_to("导入收藏")
    ok("导入收藏")
    see("全选本分类", timeout=8000)
    gone("正在获取 Bangumi 收藏", timeout=60000)
    gone("全部 · 0", timeout=60000)
    goto("全选本分类", exact=True)
    keys("DOWN")
    first = screen().focus_label
    keys("OK,RIGHT,OK", expect=first)
    sentence = wait_text("将订阅 2 部作品", timeout=10000)
    if "均不下载" not in sentence:
        raise WalkFail("两类都不下载时导入那句该写「均不下载」: " + sentence)
    note("导入收藏勾两部（两类都不下载）：底下一句「" + sentence + "」")
    snap("w_settings_import", "设置里的导入收藏勾两部：两类都不下载时底下写「将订阅 2 部作品，均不下载。」（§15）")
    keys("BACK")
    gone("全选本分类")
    if set(subscribed()) & set(TEST_SUBJECTS):
        raise WalkFail("按返回不订")
    cleanup()


# ---------------------------------------------------------------------------------------------------------------------
@lane("newworks", "新作通知：开着的系列主线上出了新作只通知、不订阅，「订阅「B」」开它的订阅弹窗；等待开播里有它的卡，详情里能关；取消订阅不关（A16、A17）")
def _():
    reset()
    series_title = "「" + PREQUEL_NAME + "」系列"
    call("api/debug/prep/newworks/on", subject=PREQUEL)
    series = get("api/debug/prep/newworks")["watches"][0]["series"]
    # 开的那一刻主线上已有的都算见过: 忘掉 AIRING, 下一次对系列它算新作
    call("api/debug/prep/newworks/forget", series=series, works=AIRING)
    result = call("api/debug/prep/series/run")
    found = [w["id"] for f in result.get("found", []) for w in f.get("works", [])]
    if AIRING not in found:
        raise WalkFail(f"新作 {AIRING} 该被发现: {result.get('found')}")
    if AIRING in subscribed():
        raise WalkFail("新作通知只通知, 不该订上 (A16)")
    title = wait_notice("系列有新作", of=AIRING_NAME)
    if series_title not in title:
        raise WalkFail(f"通知标题该写系列名「{series_title}」: {title}")
    home()
    open_notices()
    notice_focus(title)
    snap("w_new_works_notice", "开着新作通知的系列主线上出了新作：不订阅，通知「「系列」系列有新作」，下面一行是新作的名字；右栏写播到哪、不会自动订阅（A16）")
    ok(title)
    action = "订阅「" + AIRING_NAME + "」"
    focus_is(action, timeout=5000)
    ok(action)
    see_subscribe_dialog(15000)
    see("订阅「" + AIRING_NAME, timeout=8000)
    checked("有新作时通知我")
    snap("w_new_works_subscribe", "按「订阅「新作」」：开它的订阅弹窗，新作通知照开着的勾着（A16）")
    keys("BACK")
    gone_subscribe_dialog()
    see(NOTICE_LIST, timeout=10000)
    close_notices()
    if AIRING in subscribed():
        raise WalkFail("订阅弹窗里按返回不订")

    # 等待开播里有它的卡: 写发现了几部; 进去是它的详情
    open_subscriptions()
    open_tab("等待开播")
    card = series_title + "新作通知"
    line = card_line(card, want="已发现 1 部新作")
    note("等待开播里的卡：" + line)
    enter_tab_cards("等待开播")
    goto(card)
    ok(card)
    see("关闭新作通知", timeout=10000)
    see(AIRING_NAME, timeout=10000)
    has("管理系列订阅", "未订阅")
    snap("w_new_works_detail", "新作通知的卡（等待开播最后）按确定：右边写通知范围、哪天开的、已发现几部；按钮「编辑」「关闭新作通知」；下面列已发现的新作，写播到哪、未订阅")

    # 取消订阅这个系列里的作品不关新作通知 (A17)
    follow(PREQUEL)
    call("api/debug/prep/unsubscribe", subject=PREQUEL)
    if not get("api/debug/prep/newworks").get("watches"):
        raise WalkFail("取消订阅不该关掉新作通知 (A17)")
    note("取消订阅系列里的作品：新作通知还开着")

    # 关闭新作通知: 不确认, 离开详情, 通知消失
    goto("关闭新作通知")
    ok("关闭新作通知")
    toast_starting("已关闭", timeout=8000)
    gone("关闭新作通知", timeout=10000)
    wait_no_notice("系列有新作")
    if get("api/debug/prep/newworks").get("watches"):
        raise WalkFail("按了关闭新作通知还开着")
    note("按「关闭新作通知」：不确认，回到卡片墙，卡与通知都没了")
    cleanup()


# ---------------------------------------------------------------------------------------------------------------------
# 帮手: 用户档

PROFILE_A = 1  # 1 号用户档 (登录着测试账号)
PROFILE_B_NAME = "走查 B"  # 清单自己建的本地用户档: 每轮删了重建 (档里记着的「已查到版本」看过没有、看到的收藏、待离开跟着档一起删)


def current_profile():
    return get("api/profiles").get("currentId")


def switch_profile(target):
    """换到用户档 [target] (同选人页里选他): 应用以他的身份重启. 等新进程的控制台以他答话、主界面出来;
    换档进来的过场盖着时按键都被吞掉 (至多 12 秒), 等启动二维码的那 12 秒顺带等它走完."""
    if current_profile() == target:
        return
    close_dialogs()
    old = app_pid()
    call("api/profiles/switch", id=target)
    for _ in range(90):
        pause(1000)
        now = app_pid()
        if now and now != old:
            break
    else:
        raise WalkFail(f"换到用户档 {target} 以后一分半应用没重启起来")
    for _ in range(90):
        pause(1000)
        try:
            if current_profile() == target:
                break
        except WalkFail:
            pass
    else:
        raise WalkFail(f"一分半控制台都没以用户档 {target} 答话")
    see("立即观看", timeout=60000)
    close_launch_dialog(wait=12000)
    dismiss_update_prompt(wait=3000)
    close_dialogs()


def delete_profile_b():
    """删掉「走查 B」(要在别的档上; 连他的数据文件一起删)."""
    for user in get("api/profiles").get("users", []):
        if user.get("raw") == PROFILE_B_NAME:
            call("api/profiles/delete", id=user["id"])


def fresh_profile_b():
    """回到 1 号档, 删掉上一轮留下的「走查 B」, 再建一个本地用户档 (不切过去); 返回它的编号."""
    if not get("api/profiles").get("supported"):
        raise WalkSkip("这台设备不支持多用户")
    switch_profile(PROFILE_A)
    delete_profile_b()
    return int(call("api/profiles/add", name=PROFILE_B_NAME, kind="local")["id"])


def open_details_once(*subjects):
    """这几部的详情页各开一次: 刚建的本地档库里没有它们的条目, 通知、卡上的名字读本地条目, 没有的先不列."""
    for subject in subjects:
        home()
        call("api/search/open", id=subject)
        wait_details_page()
    home()


def subscription_notices():
    """通知里订阅的那几类, 键 → 标题 (新剧集通知照当前档的进度发、收藏通知只给改了收藏的那个档, 不算)."""
    return {i["key"]: i.get("title") for i in notice_items()
            if (i.get("key") or "").startswith("subscription.")
            and not i["key"].startswith(("subscription.newEpisode", "subscription.collection"))}


def watched_rows(subject, name):
    """订阅详情里这一部每集一行的字里写着「已看过」的几行 (看过的标记照当前档)."""
    open_detail(subject, name)
    rows = detail_rows()
    print("== 订阅详情每集一行:", rows[:12])
    return [r for r in rows if "已看过" in r]


# ---------------------------------------------------------------------------------------------------------------------
@lane("profiles", "U17 · 两个用户档：订阅从订上起整台一份，「已查到版本」谁都看得到、谁看过都算；收藏通知只给改了收藏的那个档；看过的标记照当前档；取消订阅的确认写所有用户（A33、A41、A42、U12）")
def _():
    if KEEP_STATE:
        raise WalkSkip("保留状态模式下不建用户档、不换档")
    b = fresh_profile_b()
    try:
        two_profiles(b)
    finally:
        # 出错也回 1 号档、删掉 B: 后面的流程都照 1 号档走
        try:
            switch_profile(PROFILE_A)
            delete_profile_b()
        except WalkFail as e:
            note(f"收尾时没回到 1 号档、删掉「{PROFILE_B_NAME}」: {e}")
    cleanup()


def two_profiles(b):
    # 1 号档 (A) 照默认设置订两部 (出厂两类都不下载): 都进「已查到版本」(整台一份), 合成一条「2 部作品已有版本」
    reset()
    restart_app()
    find_versions()
    subscribe_by_default(AIRING_SOLO, PREQUEL)
    wait_decided(AIRING_SOLO, PREQUEL)
    review_notice(count=2)
    shared_a = subscription_notices()
    note("1 号档照默认设置订两部（都不下载）：「2 部作品已有版本」一条")

    # 换到 B: 订阅整台一份, 还没看过的那两部 B 也看得到、也是订阅着的; 订阅的通知两个档一样 (规则 13、A42)
    switch_profile(b)
    subs = subscribed()
    if not (subs.get(AIRING_SOLO) or {}).get("newsAt") or not (subs.get(PREQUEL) or {}).get("newsAt"):
        raise WalkFail(f"1 号档订的两部 B 也看得到、也在「已查到版本」里: {subs.get(AIRING_SOLO)} {subs.get(PREQUEL)}")
    open_details_once(PREQUEL, SINGLE, AIRING_SOLO)
    open_details_menu(AIRING_SOLO)
    focus("订阅")
    checked("订阅", True)
    snap("w_prof_b_menu", "换到本地用户档「" + PROFILE_B_NAME + "」：1 号档点了、还在「已查到版本」里的那一部，B 的收藏菜单里「订阅」打着勾，详情页有「订阅详情」（规则 13、A42）")
    keys("BACK")
    gone_dialog()  # 详情页上也有「想看」两个字: 等菜单那一层关掉
    open_detail_capsule()
    back_to_detail_capsule()
    airing_b = review_notice(count=2)
    shared_b = subscription_notices()
    if shared_b != shared_a:
        raise WalkFail(f"订阅的通知两个档该一样: 1 号档 {shared_a}  B {shared_b}")

    # B 在逐部查看里把连载中那一部存下 (不下载): 看过一次对所有档都算 (A42)
    home()
    open_notices()
    notice_focus(airing_b)
    ok(airing_b)
    focus("逐部查看")
    ok("逐部查看")
    wait_review_dialog()
    wait_dialog()
    focus_is("保存", timeout=8000)
    wait_route("自动 · ")
    for _ in range(3):
        if review_now() == AIRING_SOLO:
            break
        keys("RIGHT")
        pause(600)
    selected("不下载")
    focus_is("保存")
    ok("保存")
    for _ in range(20):
        if not review_of(AIRING_SOLO):
            break
        pause(500)
    keys("BACK")
    toast = toast_starting("已保存 ", timeout=10000)
    back_to_notices()
    snap("w_prof_b_confirmed", "B 在「逐部查看」里把 1 号档点的那一部存下（不下载），按返回关掉，提示「" + toast + "」（A42）", delay=600, compare="toasts")
    see("1 部作品已有版本", timeout=15000)
    close_notices()
    entry = subscribed().get(AIRING_SOLO) or {}
    if not entry or entry.get("newsAt") or entry.get("autoDownload"):
        raise WalkFail(f"B 存下的那一部: 订着、不在「已查到版本」里、不下载: {entry}")
    b_watched = watched_rows(AIRING_SOLO, AIRING_SOLO_NAME)
    if b_watched:
        raise WalkFail("B 没看过这一部: B 的订阅详情不该写「已看过」: " + str(b_watched))
    snap("w_prof_b_progress", "B（新建的本地档、一集都没看）的订阅详情：没有写「已看过」的行；看过的标记照当前档（A33）")
    home()

    # 收藏联动两张清单 (整机一份): 在看 → 提示订阅, 抛弃 → 提示取消订阅
    call("api/debug/subscribe/set", subscribeOn="DOING", unsubscribeOn="DROPPED")
    # B 在别的设备上改的收藏 (同步进来时 B 在用这台电视): 只记进 B 的收藏通知, 不订不取消 (A41)
    for subject in (SINGLE, AIRING_SOLO):
        call("api/debug/subscribe/synced", subject=subject, type="WISH")  # 第一次同步只记下
    pause(1000)
    call("api/debug/subscribe/synced", subject=SINGLE, type="DOING")
    call("api/debug/subscribe/synced", subject=AIRING_SOLO, type="DROPPED")
    wait_asked({SINGLE: "SUBSCRIBE", AIRING_SOLO: "UNSUBSCRIBE"})
    if SINGLE in subscribed() or AIRING_SOLO not in subscribed():
        raise WalkFail(f"收藏改了只发通知, 不订不取消: {sorted(subscribed())}")
    collection_b = wait_notice("2 部作品的收藏状态已更改")
    home()
    open_notices()
    notice_focus(collection_b)
    has(SINGLE_NAME, AIRING_SOLO_NAME, "订阅…", "取消订阅…", "忽略")
    snap("w_prof_b_synced", "B 在别的设备上把一部改成在看、把订着的一部改成抛弃（同步进来时 B 在用这台电视）：都不订不取消，B 的通知里「" + collection_b + "」两侧各一部（A41）")
    close_notices()

    # 回到 A: B 看过的照样订着、A 这里也算看过; B 的收藏通知 A 没有; 看过的集照 A 的进度 (A41、A33)
    switch_profile(PROFILE_A)
    entry = subscribed().get(AIRING_SOLO) or {}
    if not entry or entry.get("newsAt"):
        raise WalkFail(f"B 看过的那一部 A 这里也不在「已查到版本」里: {entry}")
    if asks():
        raise WalkFail(f"B 的收藏通知 1 号档没有: {asks()}")
    titles = [i.get("text") or "" for i in notice_items()]
    if any("已标为" in t or "收藏状态已更改" in t for t in titles) or "2 部作品已有版本" in titles:
        raise WalkFail("B 的收藏通知 1 号档没有; B 看过的那一部 1 号档的「已查到版本」里也没有了: " + str(titles))
    a_watched = watched_rows(AIRING_SOLO, AIRING_SOLO_NAME)
    if not a_watched:
        raise WalkFail("测试账号看完了这一部已播出的集: 1 号档的订阅详情该有写「已看过」的行")
    snap("w_prof_a_progress", "回到 1 号档：B 看过的那一部照样订着、不在「已查到版本」里；1 号档（测试账号看过已播出的）的订阅详情每集一行写「已看过」（" + str(len(a_watched)) + " 行），B 的收藏通知不在这里（A41、A33）")
    home()

    # 有几个用户档时取消订阅的确认多一句: 订阅整机一份, 取消了所有档都不再订阅 (U12); 按返回不取消
    call("api/debug/subscribe/open", what="unsubscribe", subject=AIRING_SOLO)
    see("取消订阅「", timeout=8000)
    wait_dialog()
    top_has("取消订阅会影响此设备上的所有用户。")
    focus_is("取消订阅")
    snap("w_prof_unsub_all", "两个用户档时取消订阅的确认：多一句「取消订阅会影响此设备上的所有用户。」（订阅整机一份），焦点在「取消订阅」（U12）")
    keys("BACK")
    gone_dialog()
    if AIRING_SOLO not in subscribed():
        raise WalkFail("取消订阅的确认上按返回不该取消")
