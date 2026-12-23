"""本项目仓库的清单分支 (`lists`): 应用从这里取清单类文件 (地址清单、BT 屏蔽规则、加密配置),
与代码的 main 分开 —— 改清单只推这个分支, 不用连带推 main 上还没发布的提交. 见 docs/contributing/code/remote-files.md.

地址清单 (镜像、加密直连地址与 DoH、TMDB 图片入口、GitHub 下载镜像、一起看的代理、工单服务地址) 合在 endpoints.json 里, 一份清单一节
(`{"<清单名>": {"<字段>": [...]}}`), 应用只取这一份. put 它的时候顺带按节生成单个文件 <清单名>.json 一起提交:
按单个文件读的旧版本与安装助手 (读 github-download-mirrors.json) 用它们, 不要单独改.

用法 (仓库根目录):
    uv run --no-project python scripts/lists_branch.py show                       # 分支上有哪些文件
    uv run --no-project python scripts/lists_branch.py get 文件 [--out 路径]       # 把分支上的文件取出来改 (默认写到当前目录同名文件)
    uv run --no-project python scripts/lists_branch.py put 文件... [--from-ref HEAD] [--message …]
        # 把工作区里的这些文件 (给 --from-ref 时取那个提交里的) 写进本地 lists 分支提交一次, 不碰工作区; 之后 `git push origin lists`
main 上同名的那几份单个文件给读 main 的旧版本 (1.0.9-alpha04 及以前) 与 10-31 发布的那版安装助手用, 改清单时也要跟着改、推 main.
"""
import argparse
import json
import pathlib
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
BRANCH = "lists"
ENDPOINTS = "endpoints.json"


def git(*args, input: bytes = None) -> str:
    r = subprocess.run(["git", *args], cwd=ROOT, input=input, capture_output=True)
    if r.returncode != 0:
        raise SystemExit(f"git {' '.join(args)} 失败: {r.stderr.decode(errors='replace').strip()}")
    return r.stdout.decode().strip()


def ref_exists(ref: str) -> bool:
    return subprocess.run(["git", "rev-parse", "--verify", "-q", ref], cwd=ROOT, capture_output=True).returncode == 0


def fetch_remote() -> bool:
    """更新 origin/lists; 连不上或远端没有这个分支时为 False."""
    refspec = f"+refs/heads/{BRANCH}:refs/remotes/origin/{BRANCH}"
    return subprocess.run(["git", "fetch", "-q", "origin", refspec], cwd=ROOT, capture_output=True).returncode == 0


def sync() -> None:
    """让本地 lists 跟上远端: 定时检查 (check_endpoints.py) 会直接往远端提交, 接着旧的改会把它的改动盖掉.
    本地没有或落后就快进到远端; 本地有没推的提交就用本地的; 两边都有新提交时停下."""
    if not fetch_remote():
        print(f"取不到远端的 {BRANCH}, 用本地的", file=sys.stderr)
        return
    remote = git("rev-parse", f"refs/remotes/origin/{BRANCH}")
    local = git("rev-parse", f"refs/heads/{BRANCH}") if ref_exists(f"refs/heads/{BRANCH}") else None

    def contains(newer: str, older: str) -> bool:
        return subprocess.run(["git", "merge-base", "--is-ancestor", older, newer], cwd=ROOT, capture_output=True).returncode == 0

    if local is None or contains(remote, local):
        git("update-ref", f"refs/heads/{BRANCH}", remote, *([local] if local else []))
    elif not contains(local, remote):
        raise SystemExit(f"本地 {BRANCH} 和远端都有对方没有的提交, 先把本地那几个挪到 origin/{BRANCH} 上再改")


def file_name(path: str) -> str:
    """路径里的文件名, 正反斜杠都认."""
    return pathlib.PureWindowsPath(path).name


def commit_files(files: dict, message: str) -> str:
    """把 {文件名: 内容 (bytes)} 写进本地 lists 分支 (先跟上远端; 都没有就建一条孤立分支) 提交一次, 别的文件原样留着, 不碰工作区. 没变化就不提交."""
    sync()
    parent = git("rev-parse", f"refs/heads/{BRANCH}") if ref_exists(f"refs/heads/{BRANCH}") else None
    entries = {}
    for line in (git("ls-tree", parent).splitlines() if parent else []):
        meta, name = line.split("\t", 1)
        entries[name] = meta
    for name, data in files.items():
        if "/" in name:
            raise SystemExit(f"清单分支只放根目录的文件: {name}")
        blob = git("hash-object", "-w", "--stdin", input=data)
        entries[name] = f"100644 blob {blob}"
    tree = git("mktree", input=("".join(f"{meta}\t{name}\n" for name, meta in sorted(entries.items()))).encode())
    if parent and git("rev-parse", f"{parent}^{{tree}}") == tree:
        return parent
    commit = git("commit-tree", tree, *(["-p", parent] if parent else []), input=message.encode())
    git("update-ref", f"refs/heads/{BRANCH}", commit, *([parent] if parent else []))
    return commit


def endpoint_files(data: bytes) -> dict:
    """校验 endpoints.json, 按节生成单个文件 {<清单名>.json: 内容}. 每一节要有且只有一个字段放非空的字符串列表 (以 _ 开头的是注释)."""
    try:
        root = json.loads(data)
    except ValueError as e:
        raise SystemExit(f"{ENDPOINTS} 不是合法的 json: {e}")
    if not isinstance(root, dict):
        raise SystemExit(f"{ENDPOINTS} 要是一个对象")
    files = {}
    for name, section in root.items():
        if name.startswith("_"):
            continue
        fields = [k for k in section if not k.startswith("_")] if isinstance(section, dict) else []
        entries = section[fields[0]] if len(fields) == 1 else None
        if not (isinstance(entries, list) and entries and all(isinstance(e, str) for e in entries)):
            raise SystemExit(f"{ENDPOINTS} 的 {name}: 要是一个对象, 有且只有一个字段放非空的字符串列表")
        files[f"{name}.json"] = (json.dumps(section, ensure_ascii=False, indent=2) + "\n").encode()
    if not files:
        raise SystemExit(f"{ENDPOINTS} 里一份清单都没有")
    return files


def main() -> None:
    sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("show")
    g = sub.add_parser("get")
    g.add_argument("file")
    g.add_argument("--out", help="写到哪里 (默认当前目录同名文件)")
    p = sub.add_parser("put")
    p.add_argument("files", nargs="+")
    p.add_argument("--from-ref", help="从这个提交里取文件 (默认取工作区里的)")
    p.add_argument("--message", default="lists: 更新清单")
    a = ap.parse_args()
    if a.cmd == "show":
        print(git("ls-tree", f"refs/heads/{BRANCH}") if ref_exists(f"refs/heads/{BRANCH}") else "还没有本地 lists 分支")
        return
    if a.cmd == "get":
        sync()
        out = pathlib.Path(a.out or file_name(a.file))
        out.write_bytes(subprocess.run(["git", "show", f"refs/heads/{BRANCH}:{a.file}"], cwd=ROOT, capture_output=True, check=True).stdout)
        print(f"写到了 {out}; 改完 put 它")
        return
    sync()
    files = {}
    for f in a.files:
        name = file_name(f)
        if a.from_ref:
            files[name] = subprocess.run(["git", "show", f"{a.from_ref}:{f}"], cwd=ROOT, capture_output=True, check=True).stdout
        else:
            files[name] = (ROOT / f).read_bytes()
    on_branch = subprocess.run(["git", "show", f"refs/heads/{BRANCH}:{ENDPOINTS}"], cwd=ROOT, capture_output=True)
    derived = endpoint_files(files[ENDPOINTS]) if ENDPOINTS in files else endpoint_files(on_branch.stdout) if on_branch.returncode == 0 else {}
    clash = sorted(set(derived) & set(files))
    if clash:
        raise SystemExit(f"{', '.join(clash)} 由 {ENDPOINTS} 生成, 改 {ENDPOINTS} 里的那一节, 不要单独 put")
    if ENDPOINTS in files:
        files.update(derived)
    commit = commit_files(files, a.message)
    print(f"本地 lists 分支: {commit[:10]} ({', '.join(files)}); 推上去才生效: git push origin lists")


if __name__ == "__main__":
    main()
