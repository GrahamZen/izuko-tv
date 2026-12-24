"""check_endpoints.py 与 lists_branch.py 的单测 (不联网). 运行: uv run --no-project python scripts/test_check_endpoints.py"""
import hashlib
import json
import os
import pathlib
import subprocess
import sys
import tempfile

sys.stdout.reconfigure(encoding="utf-8")
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_endpoints as ce
import lists_branch as lb

COVER = "/pic/cover/l/a.jpg"
JSON = {"content-type": "application/json"}


def check(name, cond):
    assert cond, name
    print("ok", name)


def good(url):
    if "://lain." in url:
        return ce.Reply(200, {"content-type": "image/jpeg"}, b"x")
    return ce.Reply(200, JSON, json.dumps({"id": ce.SUBJECT, "images": {"large": f"https://lain.bgm.tv{COVER}"}}).encode())


def redirect(url, old, new):
    return ce.Reply(301, {"location": url.replace(old, new), "content-type": "text/html"})


def prober(moved=None, down=(), overrides=None):
    """moved: 旧根 → 新根; down: 连不上的根; overrides: 地址里的片段 → Reply."""
    def get(url, follow=False):
        for part, reply in (overrides or {}).items():
            if part in url:
                return reply
        for old, new in (moved or {}).items():
            if f".{old}/" in url:
                return redirect(url, old, new)
        return ce.Reply(error="timed out") if any(f".{r}/" in url for r in down) else good(url)
    return lambda root: ce.probe_site(root, COVER, get, delays=())


LIST = ["old.lat", "older.vip"]

# 1. 搬家
p = ce.plan_mirrors(LIST, ["new.lat"], prober({"old.lat": "new.lat"}))
check("搬家: 新域名放最前, 旧的都留着", p.mirrors == ["new.lat", "old.lat", "older.vip"] and not p.problem and not p.candidates)
p = ce.plan_mirrors(LIST, ["old.lat"], prober())
check("正常时不改", p.mirrors == LIST and not p.problem and not p.candidates)
p = ce.plan_mirrors(LIST, ["other.net"], prober({"old.lat": "evil.net"}))
check("接口没列新域名时不换, 报坏", p.mirrors == LIST and "evil.net" in p.problem)
p = ce.plan_mirrors(LIST, None, prober({"old.lat": "new.lat"}))
check("接口取不到时不换, 也没有候选", p.mirrors == LIST and "取不到" in p.problem and not p.candidates)
p = ce.plan_mirrors(LIST, ["new.lat"], prober({"old.lat": "new.lat"}, overrides={"next.new.lat": ce.Reply(403, {"cf-mitigated": "challenge"})}))
check("新域名有子域被人机验证拦住时不换", p.mirrors == LIST and "没有全部测通" in p.problem)
p = ce.plan_mirrors(LIST, ["new.lat"], prober({"old.lat": "new.lat"}, overrides={"lain.old.lat": good("https://lain.x/")}))
check("只有一部分子域跳转时不换", p.mirrors == LIST and p.problem)
p = ce.plan_mirrors(["a.lat", "b.lat"], ["b.lat"], prober({"a.lat": "b.lat"}))
check("搬回清单里已有的域名: 提到最前, 不重复", p.mirrors == ["b.lat", "a.lat"])
p = ce.plan_mirrors(LIST, ["old.lat", "third.sarl"], prober({"older.vip": "evil.net"}))
check("别人家的镜像只当候选; 后面的旧域名跳到哪都不管", p.mirrors == LIST and p.candidates == ["third.sarl"] and not p.problem)
p = ce.plan_mirrors(LIST, [f"m{i}.net" for i in range(30)], prober())
check("候选一轮有上限", len(p.candidates) == ce.MAX_CANDIDATES)
p = ce.plan_mirrors(LIST, [], prober(down=["old.lat"]))
check("正在用的连不上时报坏", p.mirrors == LIST and p.problem)

# 2. 一个子域的判断
check("API 回网页不算通", ce.classify("api", ce.Reply(200, {"content-type": "text/html"}, b"<html>")).kind == "failed")
check("API 回别的条目不算通", ce.classify("next", ce.Reply(200, JSON, b'{"id": 1}')).kind == "failed")
check("API 回数组不算通", ce.classify("next", ce.Reply(200, JSON, b"[]")).kind == "failed")
check("图床回网页不算通", ce.classify("lain", ce.Reply(200, {"content-type": "text/html"}, b"x")).kind == "failed")
check("跳到主站不算搬家", ce.classify("api", ce.Reply(301, {"location": "https://new.lat/"})).kind == "failed")
check("跳到官方不算搬家", ce.classify("api", ce.Reply(301, {"location": "https://api.bgm.tv/x"})).kind == "failed")
seen = []


def flaky(url):
    if "://api." in url:
        seen.append(url)
        return ce.Reply(error="reset") if len(seen) < 3 else good(url)
    return good(url)


check("偶发失败重试后算通", ce.probe_site("a.lat", COVER, flaky, delays=(1, 1), sleep=lambda s: None).ok and len(seen) == 3)

# 3. 域名与接口内容
for bad in ("bgm.tv", "api.bgm.tv", "http://x.com", "x", "a b.com", "x.com/a", "[x](y).com", "@me.com", "1.2.3.4", "-a.com", "", None, 3):
    check(f"不认 {bad!r}", ce.normalize_root(bad) is None)
check("大小写与空白归一", ce.normalize_root(" AGM.lat ") == "agm.lat")


def entry(base, services=ce.SERVICES, status="active"):
    return {"base": base, "status": status, "services": [{"id": s} for s in services]}


body = json.dumps({"mirrors": [entry("a.lat"), entry("web.tv", ["main"]), entry("dead.lat", status="offline"), entry("bgm.tv"), entry("a.lat")]}).encode()
check("只要三个子域都有的、能用的、不重复", ce.parse_directory(body) == ["a.lat"])
check("空列表是有效回答", ce.parse_directory(b'{"mirrors": []}') == [])
for bad in (b"<html>", b"[]", b"{}", b'{"mirrors": {}}', b'{"mirrors": [{"base": "a.lat"}]}', b'{"mirrors": [1]}'):
    check(f"格式不对 {bad!r}", ce.parse_directory(bad) is None)
check("官方不通时没有封面路径", ce.official_cover_path(lambda url: ce.Reply(502), delays=()) is None)
check("封面路径取自官方", ce.official_cover_path(good, delays=()) == COVER)

# 4. 下载镜像
data, digest = b"hash", hashlib.sha256(b"hash").hexdigest()


def download(reply):
    return ce.check_download("https://m/x", digest, lambda url, follow: reply, delays=())[0]


check("内容一致", download(ce.Reply(200, {}, data)) == "ok")
check("内容不一致", download(ce.Reply(200, {}, b"<html>")) == "failed")
check("域名没了", download(ce.Reply(error="Name or service not known")) == "failed")
check("限流不算坏", download(ce.Reply(429)) == "limited" and download(ce.Reply(403)) == "limited")
check("前缀", ce.resolve_download("https://m", "https://github.com/a") == "https://m/https://github.com/a")
check("模板", ce.resolve_download("https://m/?u={url}", "https://github.com/a") == "https://m/?u=https://github.com/a")
release = {"assets": [{"size": 9, "digest": "sha256:aa", "browser_download_url": "big"}, {"size": 1, "digest": None, "browser_download_url": "none"},
                      {"size": 4, "digest": "sha256:bb", "browser_download_url": "small"}]}
check("挑最小的带校验值的附件", ce.smallest_asset(release) == ("small", "bb") and ce.smallest_asset({}) is None)

# 5. 改清单文件: 混用的换行与别的节原样留着
text = '{\r\n  "bangumi-mirrors": {\r\n    "_comment": "x [y]",\r\n    "mirrors": [\r\n      "old.lat",\r\n      "older.vip"\r\n    ]\r\n  },\r\n' \
       '  "github-download-mirrors": {\n    "mirrors": [\n      "https://m"\n    ]\n  }\r\n}\r\n'
out = ce.replace_entries(text, "bangumi-mirrors", "mirrors", ["new.lat", "old.lat", "older.vip"])
check("只多一行", out == text.replace('      "old.lat",', '      "new.lat",\r\n      "old.lat",'))
out = ce.replace_entries(text, "github-download-mirrors", "mirrors", ["https://n"])
check("改的是对的那一节", out == text.replace("https://m", "https://n"))
try:
    ce.replace_entries(text, "no-such", "mirrors", ["a"])
    raise AssertionError("应当拒绝")
except SystemExit:
    print("ok 没有这一节时拒绝")

# 6. issue
P, D = ce.TITLE_MIRROR_DOWN, ce.TITLE_DOWNLOAD_DOWN
existing = [
    {"number": 1, "title": P + "a.lat", "state": "OPEN"}, {"number": 2, "title": D + "https://m", "state": "OPEN"},
    {"number": 3, "title": ce.TITLE_CANDIDATE + "no.net", "state": "CLOSED"}, {"number": 4, "title": ce.TITLE_CANDIDATE + "wait.net", "state": "OPEN"},
    {"number": 5, "title": D + "https://was-bad", "state": "CLOSED"},
]
cands = {ce.TITLE_CANDIDATE + r: "b" for r in ("no.net", "wait.net", "new.net")}
acts = ce.plan_issues(existing, {P + "a.lat": "b", D + "https://was-bad": "b"}, cands, [P, D], set())
check("开着的不重复开, 关掉的候选不再提, 又坏了的重新开, 恢复的关掉",
      [a[:2] for a in acts] == [("create", D + "https://was-bad"), ("create", ce.TITLE_CANDIDATE + "new.net"), ("close", 2)])
check("没查的那类不关", ce.plan_issues(existing, {}, {}, [D], set())[0][:2] == ("close", 2) and len(ce.plan_issues(existing, {}, {}, [D], set())) == 1)
check("说不准的不关", ce.plan_issues(existing, {}, {}, [D], {D + "https://m"}) == [])
check("候选不会被自动关", all(a[1] != 4 for a in ce.plan_issues(existing, {}, {}, [P, D, ce.TITLE_DIRECTORY_DOWN], set())))
site = ce.Site("a.lat", {"api": ce.Answer("ok"), "next": ce.Answer("challenge"), "lain": ce.Answer("failed", "HTTP 502")})
check("候选正文写明每个子域", all(s in ce.candidate_body(site) for s in ("api.a.lat", "人机验证", "HTTP 502")))


# 7. lists_branch: 本地跟上远端, Windows 路径只取文件名
def run(*args, cwd):
    return subprocess.run(["git", *args], cwd=cwd, check=True, capture_output=True).stdout.decode().strip()


with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
    remote, one, two = (pathlib.Path(tmp) / n for n in ("remote", "one", "two"))
    run("init", "-q", "--bare", str(remote), cwd=tmp)
    for d in (one, two):
        run("init", "-q", str(d), cwd=tmp)
        run("config", "user.name", "t", cwd=d)
        run("config", "user.email", "t@example.com", cwd=d)
        run("remote", "add", "origin", str(remote), cwd=d)

    def commit(where, name, content):
        lb.ROOT = where
        return lb.commit_files({name: content}, "m")

    def push(where):
        run("push", "-q", "origin", "lists", cwd=where)

    first = commit(one, "a.json", b"1")
    push(one)
    second = commit(two, "b.json", b"2")
    check("本地没有时从远端接着", run("rev-parse", "lists^", cwd=two) == first)
    push(two)
    third = commit(one, "c.json", b"3")
    check("本地落后时先快进, 别人改的留着", run("rev-parse", "lists^", cwd=one) == second and run("ls-tree", "--name-only", "lists", cwd=one).split() == ["a.json", "b.json", "c.json"])
    commit(one, "d.json", b"4")
    check("本地有没推的提交时接在它后面", run("rev-parse", "lists^", cwd=one) == third)
    commit(two, "e.json", b"5")
    push(two)
    try:
        commit(one, "f.json", b"6")
        raise AssertionError("应当停下")
    except SystemExit as e:
        check("两边都有新提交时停下", "都有" in str(e))
check("反斜杠路径只取文件名", lb.file_name("C:\\Users\\me\\endpoints.json") == "endpoints.json" and lb.file_name("/tmp/x/endpoints.json") == "endpoints.json")
print("全部通过")
