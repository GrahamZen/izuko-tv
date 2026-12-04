#!/usr/bin/env python3
"""
门铃: 把近 WINDOW_DAYS 天有维护者动作 (回复、关单) 的故障工单写进公开仓库 release `notices` 的说明文字, 放在 HTML 注释里 (release 页面上看不到).
有开着的单的电视问这个 release 的信息时 (加密通知本来就问), 看到自己那行比上次查到的新, 就去工单服务取回复 (app 的 FeedbackBells).

    <!-- izuko-bells
    2b8c72eca8081ef0 2026-12-04T10:21:33Z
    -->

一行一张单: 摘要与时刻.
- 摘要 = SHA-256("izuko-bell:" + 凭证) 前 16 位十六进制; 凭证 = HMAC-SHA256(TICKET_SECRET, "ticket:<n>") 前 32 位 (同 Worker 的 tokenFor).
  只有拿着凭证的电视算得出; 这个 release 是公开的, 不写单号、设备号、回复内容.
- 时刻 = 维护者最后一条回复或关单里晚的那个 (GitHub 的时间). 带 <!-- izuko:user-reply --> 的评论是电视发的补充, 不算.
每次都按工单仓库现在的样子整份重写 (说明里门铃以外的部分不动), 和原来一样就不改.

环境变量: TICKET_SECRET; GH_TOKEN (读工单仓库); TV_TOKEN (写公开仓库的 release); TICKETS_REPO、TV_REPO (owner/name); TV_TAG (默认 notices).
--dry-run: 只打印新的说明, 不改.
"""
import hashlib
import hmac
import json
import os
import re
import subprocess
import sys
from datetime import datetime, timedelta, timezone

LABEL = "故障反馈"
USER_REPLY = "<!-- izuko:user-reply -->"
MAINTAINERS = {"OWNER", "MEMBER", "COLLABORATOR"}
WINDOW_DAYS = 30
BLOCK_START = "<!-- izuko-bells"
BLOCK_RE = re.compile(r"(?:\r?\n)*<!-- izuko-bells\r?\n.*?-->[ \t]*(?:\r?\n)?", re.S)


def token(secret: str, issue: int) -> str:
    return hmac.new(secret.encode(), f"ticket:{issue}".encode(), hashlib.sha256).hexdigest()[:32]


def digest(tok: str) -> str:
    return hashlib.sha256(f"izuko-bell:{tok}".encode()).hexdigest()[:16]


def iso(t: datetime) -> str:
    return t.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def last_action(issue: dict, comments: list) -> str | None:
    """维护者最后一次回复或关单的时刻; 都没有为 None. GitHub 的时刻都是 UTC 的同一种写法, 按字符串比就是按时间比."""
    times = [c["created_at"] for c in comments
             if c.get("author_association") in MAINTAINERS and USER_REPLY not in (c.get("body") or "")]
    if issue.get("closed_at"):
        times.append(issue["closed_at"])
    return max(times, default=None)


def bells(secret: str, actions: list, now: datetime) -> list:
    """[(单号, 维护者最后动作的时刻)] → 门铃的行 [(摘要, 时刻)], 只留 WINDOW_DAYS 天内的, 新的在前."""
    cutoff = iso(now - timedelta(days=WINDOW_DAYS))
    rows = [(digest(token(secret, n)), at) for n, at in actions if at and at >= cutoff]
    return sorted(rows, key=lambda r: (r[1], r[0]), reverse=True)


def with_bells(body: str, rows: list) -> str:
    """说明 [body] 换上门铃 [rows] (原来的门铃去掉; 没有门铃时不留空段)."""
    rest = BLOCK_RE.sub("", body or "").rstrip("\r\n")
    if not rows:
        return rest
    block = BLOCK_START + "\n" + "".join(f"{d} {at}\n" for d, at in rows) + "-->"
    return f"{rest}\n\n{block}" if rest else block


def normalized(body: str) -> str:
    return (body or "").replace("\r\n", "\n").rstrip()


def gh(*args: str, token_env: str | None = None, stdin: str | None = None) -> str:
    env = dict(os.environ)
    if token_env:
        env["GH_TOKEN"] = token_env
    return subprocess.run(["gh", *args], check=True, capture_output=True, text=True, encoding="utf-8", env=env, input=stdin).stdout


def json_lines(out: str) -> list:
    return [json.loads(line) for line in out.splitlines() if line.strip()]


def main(argv: list) -> None:
    dry_run = "--dry-run" in argv
    secret = os.environ["TICKET_SECRET"]
    tickets_repo = os.environ["TICKETS_REPO"]
    tv_repo = os.environ["TV_REPO"]
    tag = os.environ.get("TV_TAG") or "notices"
    tv_token = os.environ.get("TV_TOKEN") or None
    now = datetime.now(timezone.utc)

    issues = json_lines(gh(
        "api", "-X", "GET", f"repos/{tickets_repo}/issues", "-f", f"labels={LABEL}", "-f", "state=all",
        "-f", f"since={iso(now - timedelta(days=WINDOW_DAYS))}", "-f", "per_page=100", "--paginate",
        "--jq", ".[] | select(.pull_request == null) | {number, closed_at} | @json",
    ))
    actions = []
    for issue in issues:
        comments = json_lines(gh(
            "api", "-X", "GET", f"repos/{tickets_repo}/issues/{issue['number']}/comments", "-f", "per_page=100", "--paginate",
            "--jq", ".[] | {created_at, author_association, body} | @json",
        ))
        actions.append((issue["number"], last_action(issue, comments)))
    rows = bells(secret, actions, now)
    print(f"近 {WINDOW_DAYS} 天更新过的单 {len(issues)} 张, 有维护者动作的 {len(rows)} 张")

    try:
        release = json.loads(gh("api", f"repos/{tv_repo}/releases/tags/{tag}", "--jq", "{id, body} | @json", token_env=tv_token))
    except subprocess.CalledProcessError as e:
        print(f"取不到 {tv_repo} 的 release {tag} (还没建?): {e.stderr.strip()}")
        return
    old = release.get("body") or ""
    new = with_bells(old, rows)
    if normalized(new) == normalized(old):
        print("门铃没变, 不改")
        return
    if dry_run:
        print("--dry-run, 新的说明:\n" + new)
        return
    gh("api", "-X", "PATCH", f"repos/{tv_repo}/releases/{release['id']}", "--input", "-",
       token_env=tv_token, stdin=json.dumps({"body": new}))
    check = json.loads(gh("api", f"repos/{tv_repo}/releases/tags/{tag}", "--jq", "{body} | @json", token_env=tv_token)).get("body") or ""
    if normalized(check) != normalized(new):
        sys.exit("写回去的说明和要写的不一样, 去 GitHub 上看一眼")
    print("门铃已更新")


if __name__ == "__main__":
    main(sys.argv[1:])
