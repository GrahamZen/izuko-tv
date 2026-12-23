"""定时检查清单分支 (`lists`) 上的 Bangumi 镜像与 GitHub 下载镜像, 由 .github/workflows/check-endpoints.yml 每 6 小时跑一次.

- 正在用的 Bangumi 镜像 (清单第一条) 搬家: 三个子域 (api / next / lain) 都跳转到同一个新域名, 镜像导航的接口也列着它,
  而且新域名的三个子域都测通, 就把它放到清单最前并推上去, 旧域名留在后面 (认本地存着的封面地址用);
- 其余只开 issue, 由维护者决定: 接口里出现清单上没有的镜像、正在用的镜像坏了、GitHub 下载镜像坏了、接口取不到.
  别人家的镜像不自动加: 应用里「登录与收藏同步也经过镜像」一个开关管清单里的全部镜像, 加进去就会收到用户的登录令牌.

issue 都带标签 LABEL. 候选镜像每个域名只提一次, 关掉就是不要; 报坏的那几类恢复后自动关.
GitHub 的机器在海外, 这里测通只说明镜像活着, 大陆连不连得上要另测.

用法 (仓库根目录):
    uv run --no-project python scripts/check_endpoints.py            # 只检查, 打印会做什么
    uv run --no-project python scripts/check_endpoints.py --apply    # 改清单并推、开关 issue (工作流用)
"""
import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from typing import Callable, NamedTuple, Optional

from lists_branch import BRANCH, ENDPOINTS, ROOT, commit_files, endpoint_files, fetch_remote, git

REPO = os.environ.get("GITHUB_REPOSITORY", "GrahamZen/izuko-tv")
LABEL = "地址巡检"

# 社区维护的 Bangumi 镜像导航, 给程序用的公开接口 (免 Key); 只列现在能用的
DIRECTORY = "https://bangumi.wiki/api/v1/mirrors"
# 应用用到的三个子域, 缺一个都不算能用
SERVICES = ("api", "next", "lain")
OFFICIAL_ROOTS = ("bgm.tv", "bangumi.tv", "chii.in")
SUBJECT = 400602

# 每次失败后隔多少秒再试; 都失败才算坏
RETRY_DELAYS = (15, 30)
TIMEOUT = 20
MAX_BODY = 4 << 20
# 一轮最多提几个候选: 接口的内容不由我们决定
MAX_CANDIDATES = 5

TITLE_CANDIDATE = "镜像候选: "
TITLE_MIRROR_DOWN = "镜像不通: "
TITLE_DOWNLOAD_DOWN = "GitHub 下载镜像不通: "
TITLE_DIRECTORY_DOWN = "镜像导航的接口取不到"


# ---- 请求 ----

class Reply(NamedTuple):
    status: int = 0
    headers: dict = {}
    body: bytes = b""
    error: str = ""


class _KeepRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def fetch(url: str, follow: bool = False) -> Reply:
    opener = urllib.request.build_opener(*([] if follow else [_KeepRedirect]))
    request = urllib.request.Request(url, headers={"User-Agent": "endpoint-check/1.0"})
    try:
        with opener.open(request, timeout=TIMEOUT) as r:
            return Reply(r.status, {k.lower(): v for k, v in r.headers.items()}, r.read(MAX_BODY))
    except urllib.error.HTTPError as e:
        return Reply(e.code, {k.lower(): v for k, v in e.headers.items()})
    except Exception as e:  # 连不上、超时、证书不对、读到一半断开
        return Reply(error=str(getattr(e, "reason", None) or e) or type(e).__name__)


# ---- Bangumi 镜像 ----

class Answer(NamedTuple):
    """一个子域的检查结果. kind: ok / moved (跳到 moved_to 这个根域名的同名子域) / challenge (人机验证) / failed."""
    kind: str
    detail: str = ""
    moved_to: Optional[str] = None


class Site(NamedTuple):
    root: str
    answers: dict

    @property
    def ok(self) -> bool:
        return all(a.kind == "ok" for a in self.answers.values())

    @property
    def moved_to(self) -> Optional[str]:
        targets = {a.moved_to for a in self.answers.values()}
        return targets.pop() if len(targets) == 1 else None

    def table(self) -> str:
        rows = "\n".join(f"| `{s}.{self.root}` | {describe(a)} |" for s, a in self.answers.items())
        return f"| 子域 | 结果 |\n|---|---|\n{rows}"


def describe(a: Answer) -> str:
    if a.kind == "ok":
        return "正常"
    if a.kind == "moved":
        return f"跳转到 `{a.moved_to}`"
    if a.kind == "challenge":
        return "被 Cloudflare 人机验证拦住"
    return f"不通: {a.detail}"


def normalize_root(value: object) -> Optional[str]:
    """裸的根域名; 认不出、或是官方域名时为 None. 接口与跳转地址都是别人给的, 写进清单与 issue 前都先过这里."""
    if not isinstance(value, str):
        return None
    root = value.strip().lower()
    label = r"[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"
    if len(root) > 253 or not re.fullmatch(rf"{label}(?:\.{label})+", root) or root.rsplit(".", 1)[1].isdigit():
        return None
    return None if any(root == o or root.endswith("." + o) for o in OFFICIAL_ROOTS) else root


def classify(service: str, reply: Reply) -> Answer:
    if reply.error:
        return Answer("failed", reply.error)
    if reply.status in (301, 302, 303, 307, 308):
        host = urllib.parse.urlsplit(reply.headers.get("location", "")).hostname or ""
        root = normalize_root(host[len(service) + 1:]) if host.startswith(service + ".") else None
        return Answer("moved", moved_to=root) if root else Answer("failed", f"HTTP {reply.status}, 跳转到别处")
    if reply.headers.get("cf-mitigated") == "challenge":
        return Answer("challenge")
    if reply.status != 200:
        return Answer("failed", f"HTTP {reply.status}")
    content_type = reply.headers.get("content-type", "")
    if service == "lain":
        return Answer("ok") if content_type.startswith("image/") and reply.body else Answer("failed", "回的不是图片")
    try:
        good = json.loads(reply.body)["id"] == SUBJECT
    except (ValueError, KeyError, TypeError):
        return Answer("failed", "回的不是条目数据")
    return Answer("ok") if good else Answer("failed", "回的不是要的条目")


def subject_urls(root: str, cover_path: str) -> dict:
    return {
        "api": f"https://api.{root}/v0/subjects/{SUBJECT}",
        "next": f"https://next.{root}/p1/subjects/{SUBJECT}",
        "lain": f"https://lain.{root}{cover_path}",
    }


def probe_site(root: str, cover_path: str, get: Callable = fetch, delays=RETRY_DELAYS, sleep=time.sleep) -> Site:
    def one(item):
        service, url = item
        answer = classify(service, get(url))
        for delay in delays:
            if answer.kind != "failed":
                break
            sleep(delay)
            answer = classify(service, get(url))
        return service, answer

    with ThreadPoolExecutor(len(SERVICES)) as pool:
        return Site(root, dict(pool.map(one, subject_urls(root, cover_path).items())))


def official_cover_path(get: Callable = fetch, delays=RETRY_DELAYS, sleep=time.sleep) -> Optional[str]:
    """官方回的封面路径, 拿它测各镜像的图床. None = 官方自己不通, 这一轮判断不了镜像."""
    for delay in (0, *delays):
        sleep(delay)
        reply = get(f"https://api.bgm.tv/v0/subjects/{SUBJECT}")
        if classify("api", reply).kind == "ok":
            path = urllib.parse.urlsplit((json.loads(reply.body).get("images") or {}).get("large") or "").path
            return path or None
    return None


def parse_directory(body: bytes) -> Optional[list]:
    """接口里能用的镜像 (根域名, 按它的顺序); 只要三个子域都有的. 格式认不出时为 None."""
    try:
        mirrors = json.loads(body)["mirrors"]
        if not isinstance(mirrors, list):
            return None
        roots = []
        for m in mirrors:
            services = {s["id"] for s in m["services"]}
            root = normalize_root(m["base"])
            if m["status"] == "active" and root and services.issuperset(SERVICES) and root not in roots:
                roots.append(root)
        return roots
    except (ValueError, KeyError, TypeError):
        return None


def read_directory(get: Callable = fetch, delays=RETRY_DELAYS, sleep=time.sleep) -> Optional[list]:
    for delay in (0, *delays):
        sleep(delay)
        reply = get(DIRECTORY)
        listed = parse_directory(reply.body) if reply.status == 200 else None
        if listed is not None:
            return listed
    return None


class MirrorPlan(NamedTuple):
    mirrors: list  # 清单应有的样子; 和现在一样就是不改
    problem: Optional[str]  # 正在用的那个坏了、又不能自动换时的说明
    sites: dict  # 这一轮测过的: 根域名 → Site
    candidates: list  # 清单上没有的


def plan_mirrors(mirrors: list, listed: Optional[list], probe: Callable[[str], Site]) -> MirrorPlan:
    """[listed] 为 None = 接口取不到: 不换, 也没有候选."""
    head = mirrors[0]
    sites = {head: probe(head)}
    result, problem = mirrors, None
    if not sites[head].ok:
        target = sites[head].moved_to
        if target is None:
            problem = "三个子域没有都正常, 也没有一起跳转到新域名."
        elif target not in (listed or []):
            problem = f"跳转到了 `{target}`, 但镜像导航的接口" + ("取不到, 没法核对." if listed is None else "没有列它.")
        else:
            sites[target] = probe(target)
            if sites[target].ok:
                result = [target] + [m for m in mirrors if m != target]
            else:
                problem = f"跳转到了 `{target}`, 但新域名没有全部测通."
    candidates = [r for r in listed or [] if r not in result][:MAX_CANDIDATES]
    for root in candidates:
        if root not in sites:
            sites[root] = probe(root)
    return MirrorPlan(result, problem, sites, candidates)


# ---- GitHub 下载镜像 ----

def resolve_download(entry: str, url: str) -> str:
    """规则同应用的 GitHubDownloadMirrors.resolve: 含 {url} 的是模板, 否则原地址接在后面."""
    return entry.replace("{url}", url) if "{url}" in entry else f"{entry}/{url}"


def smallest_asset(release: dict) -> Optional[tuple]:
    """(地址, sha256): 最新正式版里最小的、带校验值的附件."""
    assets = [a for a in release.get("assets", []) if (a.get("digest") or "").startswith("sha256:")]
    best = min(assets, key=lambda a: a["size"], default=None)
    return (best["browser_download_url"], best["digest"].split(":", 1)[1]) if best else None


def check_download(url: str, sha256: str, get: Callable = fetch, delays=RETRY_DELAYS, sleep=time.sleep) -> tuple:
    """(结果, 说明): ok / limited (403、429: 可能只是拦 GitHub 的机器, 说明不了坏没坏) / failed."""
    outcome = ("failed", "")
    for delay in (0, *delays):
        sleep(delay)
        reply = get(url, True)
        if reply.error:
            outcome = ("failed", reply.error)
        elif reply.status in (403, 429):
            outcome = ("limited", f"HTTP {reply.status}")
        elif reply.status != 200:
            outcome = ("failed", f"HTTP {reply.status}")
        elif hashlib.sha256(reply.body).hexdigest() != sha256:
            outcome = ("failed", "下到的内容和原站不一样")
        else:
            return "ok", ""
    return outcome


# ---- 清单文件 ----

def replace_entries(text: str, section: str, field: str, entries: list) -> str:
    """换掉 endpoints.json 里一节的列表, 其余 (注释、换行、别的节) 一个字节不动."""
    m = re.search(rf'"{re.escape(section)}"\s*:\s*\{{.*?"{re.escape(field)}"\s*:\s*\[([^\]]*)\]', text, re.S)
    if not m:
        raise SystemExit(f"{ENDPOINTS} 里找不到 {section}.{field}")
    old = m.group(1)
    newline = "\r\n" if "\r\n" in old else "\n"
    indent = re.search(r'([ \t]*)"', old).group(1)
    tail = old[old.rindex('"') + 1:]
    new = newline + ("," + newline).join(f"{indent}{json.dumps(e, ensure_ascii=False)}" for e in entries) + tail
    result = text[:m.start(1)] + new + text[m.end(1):]
    expected = json.loads(text)
    expected[section][field] = entries
    if json.loads(result) != expected:
        raise SystemExit(f"改 {section}.{field} 时动到了别的内容, 没有写")
    return result


# ---- issue ----

def plan_issues(existing: list, problems: dict, candidates: dict, checked: list, unknown: set) -> list:
    """要做的事: ("create", 标题, 正文) / ("close", 编号, 留言).

    [existing]: 带 LABEL 的全部 issue (number / title / state). [problems] / [candidates]: 标题 → 正文.
    [checked]: 这一轮真查过的几类报坏标题的前缀; [unknown]: 这一轮说不准好坏的标题. 没查或说不准的不关.
    """
    opened = {i["title"] for i in existing if i["state"] == "OPEN"}
    seen = {i["title"] for i in existing}
    actions = [("create", t, b) for t, b in problems.items() if t not in opened]
    actions += [("create", t, b) for t, b in candidates.items() if t not in seen]
    for i in existing:
        title = i["title"]
        if i["state"] == "OPEN" and title.startswith(tuple(checked)) and title not in problems and title not in unknown:
            actions.append(("close", i["number"], "这一轮检查已经正常, 或者它已经不在清单里 (或不是正在用的那个) 了, 自动关闭."))
    return actions


HOW_TO_EDIT = f"""改清单 (改完用户一天左右拿到, 不用发版):
```
uv run --no-project python scripts/lists_branch.py get {ENDPOINTS}
uv run --no-project python scripts/lists_branch.py put {ENDPOINTS}
git push origin {BRANCH}
```"""


def candidate_body(site: Site) -> str:
    return f"""镜像导航 (https://bangumi.wiki) 列着一个清单里没有的镜像: https://{site.root}

{site.table()}

这是从 GitHub 的海外机器测的, 大陆通不通要另测. 三个子域都正常才能加; 加进清单后, 开了「登录与收藏同步也经过镜像」的用户的登录令牌会发给它的维护者.

{HOW_TO_EDIT}

不要它就关掉这个 issue, 之后不会再提."""


def gh(*args: str) -> str:
    r = subprocess.run(["gh", *args], capture_output=True)
    if r.returncode != 0:
        raise SystemExit(f"gh {args[0]} {args[1]} 失败: {r.stderr.decode(errors='replace').strip()}")
    return r.stdout.decode().strip()


def existing_issues() -> list:
    return json.loads(gh("issue", "list", "-R", REPO, "--label", LABEL, "--state", "all", "--limit", "500", "--json", "number,title,state"))


def create_issue(title: str, body: str) -> str:
    return gh("issue", "create", "-R", REPO, "--label", LABEL, "--title", title, "--body", body)


# ---- 一轮 ----

def publish(text: str, message: str) -> None:
    data = text.encode()
    files = {ENDPOINTS: data, **endpoint_files(data)}
    commit = commit_files(files, message)
    if git("rev-parse", f"{commit}^") != git("rev-parse", f"refs/remotes/origin/{BRANCH}"):
        raise SystemExit(f"本地 {BRANCH} 上还有没推的提交, 先处理它们")
    git("push", "origin", f"refs/heads/{BRANCH}:refs/heads/{BRANCH}")
    # 主动刷新只有 cdn 节点认, 刷不成也只是晚几个小时生效
    for name in files:
        fetch(f"https://purge.jsdelivr.net/gh/{REPO}@{BRANCH}/{name}", True)


def main() -> None:
    sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--apply", action="store_true", help="改清单并推、开关 issue; 不给就只打印")
    apply = ap.parse_args().apply

    if not fetch_remote():
        raise SystemExit(f"取不到远端的 {BRANCH} 分支")
    raw = subprocess.run(["git", "show", f"refs/remotes/origin/{BRANCH}:{ENDPOINTS}"], cwd=ROOT, capture_output=True, check=True).stdout.decode()
    endpoints = json.loads(raw)
    mirrors = endpoints["bangumi-mirrors"]["mirrors"]
    downloads = endpoints["github-download-mirrors"]["mirrors"]
    problems, candidates, checked, unknown, lines = {}, {}, [], set(), []

    with ThreadPoolExecutor(2) as pool:
        cover, listed = (f.result() for f in (pool.submit(official_cover_path), pool.submit(read_directory)))

    checked.append(TITLE_DIRECTORY_DOWN)
    if listed is None:
        problems[TITLE_DIRECTORY_DOWN] = f"{DIRECTORY} 取不到, 或者格式变了. 这期间镜像搬家不会自动跟, 也发现不了新镜像."
    lines.append("镜像导航列着: " + (", ".join(listed) if listed is not None else "取不到"))

    updated = mirrors
    if cover is None:
        lines.append("Bangumi 官方不通, 这一轮不判断镜像")
    else:
        plan = plan_mirrors(mirrors, listed, lambda root: probe_site(root, cover))
        updated = plan.mirrors
        for site in plan.sites.values():
            lines.append(f"{site.root}: " + ", ".join(f"{s} {describe(a)}" for s, a in site.answers.items()))
        checked.append(TITLE_MIRROR_DOWN)
        if plan.problem:
            head = plan.sites[mirrors[0]]
            problems[TITLE_MIRROR_DOWN + head.root] = f"正在用的镜像 {plan.problem}\n\n{head.table()}\n\n{HOW_TO_EDIT}"
        candidates = {TITLE_CANDIDATE + r: candidate_body(plan.sites[r]) for r in plan.candidates}

    asset = smallest_asset(json.loads(gh("api", f"repos/{REPO}/releases/latest")))
    if asset is None or check_download(*asset)[0] != "ok":
        lines.append("GitHub 原地址下不到校验用的附件, 这一轮不判断下载镜像")
    else:
        checked.append(TITLE_DOWNLOAD_DOWN)
        with ThreadPoolExecutor(max(1, len(downloads))) as pool:
            results = list(pool.map(lambda e: check_download(resolve_download(e, asset[0]), asset[1]), downloads))
        for entry, (outcome, detail) in zip(downloads, results):
            lines.append(f"{entry}: " + {"ok": "正常", "limited": f"说不准 ({detail})", "failed": f"不通: {detail}"}[outcome])
            title = TITLE_DOWNLOAD_DOWN + entry
            if outcome == "limited":
                unknown.add(title)
            elif outcome == "failed":
                problems[title] = f"经 {entry} 下最新正式版的附件失败: {detail}\n\n{HOW_TO_EDIT}"

    moved = f"{mirrors[0]} → {updated[0]}" if updated != mirrors else None
    new_text = replace_entries(raw, "bangumi-mirrors", "mirrors", updated) if moved else None
    if moved:
        lines.append(f"改清单: 镜像搬家 {moved}")
    if apply and moved:
        publish(new_text, f"lists: Bangumi 镜像搬家 {moved} (定时检查自动改)")

    can_list = apply or subprocess.run(["gh", "auth", "status"], capture_output=True).returncode == 0
    actions = plan_issues(existing_issues() if can_list else [], problems, candidates, checked, unknown)
    if apply and (actions or moved):
        gh("label", "create", LABEL, "-R", REPO, "--force", "--color", "FBCA04", "--description", "定时检查清单地址时自动开的")
    for kind, what, text in actions:
        lines.append(f"开 issue: {what}" if kind == "create" else f"关 issue: #{what}")
        if apply and kind == "create":
            create_issue(what, text)
        elif apply:
            gh("issue", "close", str(what), "-R", REPO, "--comment", text)
    if apply and moved:
        # 只为了通知一声, 开完就关
        url = create_issue(f"镜像搬家: {moved} (清单已改)", f"`{mirrors[0]}` 的三个子域都跳转到了 `{updated[0]}`, 镜像导航也列着它, 三个子域都测通, 清单已经改好推上去.\n\n代码里内置的 `BangumiMirrorList.BUNDLED` 随下个版本改.")
        gh("issue", "close", url, "-R", REPO)

    report = "\n".join(f"- {line}" for line in lines) + ("" if apply else "\n\n(只检查, 什么都没改)")
    print(report)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as f:
            f.write(report + "\n")


if __name__ == "__main__":
    main()
