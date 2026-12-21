#!/usr/bin/env python3
"""BT regression on a real TV through the app's web console and adb. The checklist that uses it: ../bt-regression.md

    uv run --no-project python -I bt.py <command> [args]      (run it with -h for every command)

ANDROID_SERIAL picks the device (default the Shield), PKG the package (default debug2). The console address is stored in
CONSOLE_STATE_DIR (default <temp>/izuko-console), shared with web-console-test/scripts/console.sh. Snapshots this tool writes
(candidate lists, md5 lists, playback samples, held downloads) go to the same folder.
Reads the app's own logs through run-as (files/logs/app.log, and app-torrent.log from the BT service process), so the package
must be a debuggable build.
"""
import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import urllib.parse
import urllib.request

SERIAL = os.environ.get("ANDROID_SERIAL", "10.0.0.203:5555")
PKG = os.environ.get("PKG", "io.github.grahamzen.anime.tv.debug2")
STATE = os.environ.get("CONSOLE_STATE_DIR") or os.path.join(tempfile.gettempdir(), "izuko-console")
ACTIVITY = "me.him188.ani.android.activity.MainActivity"
os.makedirs(STATE, exist_ok=True)
sys.stdout.reconfigure(encoding="utf-8")


def die(msg):
    print(f"bt.py: {msg}", file=sys.stderr)
    sys.exit(1)


def now():
    return time.strftime("%H:%M:%S")


# ---------------------------------------------------------------- adb

def adb(*args, timeout=600, binary=False):
    r = subprocess.run(["adb", "-s", SERIAL, *args], capture_output=True, timeout=timeout)
    return r.stdout if binary else r.stdout.decode("utf-8", "replace").replace("\r\n", "\n")


def sh(cmd, timeout=600):
    return adb("shell", cmd, timeout=timeout)


def front():
    """Wakes the TV and brings the app to the front: console control calls are refused while another app (the Sony's TV center
    after a force-stop, its photo screensaver) is in front"""
    sh("input keyevent KEYCODE_WAKEUP")
    sh(f"am start -n {PKG}/{ACTIVITY}")


def run_as(cmd):
    """A command in the app's own data dir (`files/…`); one string, quoted for the device shell"""
    return adb("exec-out", f"run-as {PKG} sh -c '{cmd}'")


# ---------------------------------------------------------------- the app's log

# One file per process: the main process, and the BT service process (engine, sessions, resume data)
LOGS = ("files/logs/app.log", "files/logs/app-torrent.log")


def log_count():
    """How many lines each log has now: a mark for log_since()"""
    counts = []
    for path in LOGS:
        out = run_as(f"wc -l < {path} 2>/dev/null").strip()
        counts.append(int(out) if out.isdigit() else 0)
    return tuple(counts)


def log_since(mark):
    """Lines logged after `mark` (a log_count() taken earlier) in both logs, ordered by their timestamps;
    a whole file if it rotated meanwhile"""
    lines = []
    for path, before, now in zip(LOGS, mark, log_count()):
        start = 0 if now < before else before
        lines += run_as(f"tail -n +{start + 1} {path} 2>/dev/null").splitlines()
    # lines without a timestamp (stack traces) stay after the line before them
    keyed, key = [], ""
    for line in lines:
        if re.match(r"\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}", line):
            key = line[:19]
        keyed.append((key, len(keyed), line))
    return [line for _, _, line in sorted(keyed)]


def short(line):
    return re.sub(r"\[LoggerKt\.kt:\d+\] ", "", line)[11:]


def wait_log(mark, pattern, timeout):
    """Waits for a line matching `pattern` after `mark`; returns it or None"""
    rx = re.compile(pattern)
    deadline = time.time() + timeout
    while time.time() < deadline:
        for line in log_since(mark):
            if rx.search(line):
                return line
        time.sleep(5)
    return None


# ---------------------------------------------------------------- console

def base():
    p = os.path.join(STATE, "url")
    if not os.path.exists(p):
        die("no console URL yet, run: bt.py url")
    return open(p, encoding="utf-8").read().strip()


def call(method, path, timeout=30, soft=False, **fields):
    data = urllib.parse.urlencode(fields).encode()
    url = base() + path
    if method == "GET" and fields:
        url += "?" + data.decode()
    req = urllib.request.Request(url, data=data if method == "POST" else None)
    # The console answers one connection at a time; GETs are retried, a POST is sent once (it may have run)
    last = None
    for _ in range(3 if method == "GET" else 1):
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                body = r.read().decode("utf-8")
            if body:
                return json.loads(body)
        except (OSError, ValueError) as e:
            last = e
        time.sleep(1)
    if soft:
        return None
    die(f"no reply from the console for {path}: {last}")


def get(path, **f):
    return call("GET", path, **f)


def post(path, **f):
    return call("POST", path, **f)


def find_console_url(timeout=90):
    deadline = time.time() + timeout
    while time.time() < deadline:
        pid = sh(f"pidof {PKG}").strip()
        if pid:
            line = ""
            for l in adb("logcat", "-d", "-v", "brief").splitlines():
                if re.search(rf"\(\s*{pid}\).*Remote control reachable at", l):
                    line = l
            if not line:
                # logcat rotated: the last address in app.log belongs to the running process
                for l in run_as("grep -a \"Remote control reachable at\" files/logs/app.log").splitlines():
                    line = l
            m = re.search(r"http://\S+/", line)
            if m:
                return pid, m.group(0)
        time.sleep(3)
    die(f"{PKG} has not logged its console address on {SERIAL}")


def cmd_url(_):
    pid, url = find_console_url()
    open(os.path.join(STATE, "url"), "w", encoding="utf-8").write(url)
    masked = re.sub(r"(http://[^/]+/)[^/]+/", r"\1<token>/", url)
    print(f"pid {pid}: {masked}")


# ---------------------------------------------------------------- caches

SIZE_UNITS = {"B": 1, "KB": 1 << 10, "MB": 1 << 20, "GB": 1 << 30, "TB": 1 << 40}


def parse_size(text):
    m = re.match(r"\s*([\d.]+)\s*([KMGT]?B)", text or "")
    return int(float(m.group(1)) * SIZE_UNITS[m.group(2)]) if m else None


def caches(subject=None):
    out = []
    for g in get("api/caches").get("groups") or []:
        if subject and g["id"] != subject:
            continue
        for it in g["items"]:
            out.append({**it, "subject": g["id"], "title": g.get("title", "")})
    return out


def print_caches(rows):
    for c in rows:
        flags = " ".join(f for f in ("pack" if c.get("pack") else "", "playing" if c.get("playing") else "") if f)
        print(f"  {c['subject']} {c['title'][:14]} | {c.get('label', '')[:16]} | {c.get('st')} {c.get('text')} | "
              f"{c.get('size') or ''} | {c.get('speed') or ''} {flags} | cid={c['cid']}")


def cmd_caches(a):
    print_caches(caches(a.subject))


def key_matches(c, k):
    """A key names a cache by its full cid, by its episode number (a key of digits is the number the label starts with, never part of the
    cid: 「26」 is inside the cid 「…-365152652」 of episode 25), or by words of its label"""
    if k == c["cid"]:
        return True
    label = c.get("label", "")
    if k.isdigit():
        words = label.split()
        return bool(words) and words[0] == k
    return k in label


def cids_matching(keys, subject=None):
    rows = [c for c in caches(subject) if all(key_matches(c, k) for k in keys)]
    if not rows:
        die(f"no cache matches {keys}")
    return rows


def cmd_pause(a):
    ids = [c["cid"] for c in cids_matching(a.keys, a.subject)]
    print(post("api/caches/pause", ids=",".join(ids)).get("message"))


def cmd_resume(a):
    ids = [c["cid"] for c in cids_matching(a.keys, a.subject)]
    print(post("api/caches/resume", ids=",".join(ids)).get("message"))


def cmd_delete(a):
    for c in cids_matching(a.keys, a.subject):
        print(c["cid"], post("api/caches/delete", id=c["cid"]).get("message"))


def cmd_delete_subject(a):
    print(post("api/caches/delete-subject", subject=str(a.subject)).get("message"))


def cmd_hold_others(a):
    """Pauses every running download except the ones named (other sessions' downloads compete for bandwidth and disk)"""
    running = [c["cid"] for c in caches() if c.get("st") == "run" and not any(k in c["cid"] for k in a.keep)]
    held = {"paused": running, "prep": False}
    if running:
        print("pausing", running, post("api/caches/pause", ids=",".join(running)).get("message"))
    # Subscription auto-download (debug builds with source prep): only its download switch; turning the whole feature off clears its state
    prep = call("GET", "api/debug/prep", soft=True)
    if prep and prep.get("ok") and (prep.get("config") or {}).get("autoDownload"):
        post("api/debug/prep/config", autoDownload="0")
        held["prep"] = True
        print("subscription auto-download off")
    json.dump(held, open(os.path.join(STATE, "held.json"), "w", encoding="utf-8"), ensure_ascii=False)


def cmd_release_others(_):
    p = os.path.join(STATE, "held.json")
    if not os.path.exists(p):
        die("nothing held (no held.json)")
    held = json.load(open(p, encoding="utf-8"))
    if held["paused"]:
        print("resuming", held["paused"], post("api/caches/resume", ids=",".join(held["paused"])).get("message"))
    if held.get("prep"):
        post("api/debug/prep/config", autoDownload="1")
        print("subscription auto-download on")
    os.remove(p)


# ---------------------------------------------------------------- candidates and new caches

def is_episode(label, prefix):
    """Episode labels start with the number; the player marks watched ones with a leading「✓ 」"""
    return re.sub(r"^[^\w]+", "", label).startswith(prefix)


def episode_id(subject, prefix):
    d = get("api/cache", subject=str(subject))
    for e in d.get("episodes") or []:
        if is_episode(e["label"], prefix):
            return e["id"], e
    die(f"subject {subject} has no episode starting with {prefix!r}: {[e['label'][:8] for e in d.get('episodes') or []]}")


def load_candidates(subject, ep_id):
    t0 = time.time()
    while True:
        d = get("api/cache/candidates", subject=str(subject), episode=str(ep_id))
        if not d.get("ok"):
            die(d.get("message"))
        if not d.get("loading") or time.time() - t0 > 120:
            return d
        time.sleep(4)


def cmd_candidates(a):
    ep, info = episode_id(a.subject, a.episode)
    d = load_candidates(a.subject, ep)
    print(f"episode {ep} {info['label']} ({info.get('status', 'not cached')})")
    rows = [(g["id"], it) for g in d.get("groups") or [] if a.all or g.get("kind") == "bt" for it in g["items"]]
    for i, (source, it) in enumerate(rows):
        print(f"  {i:3} {source[:22]:22} {it.get('size') or '':>9}  {it['title'][:100]}")
    json.dump([dict(it, source=s) for s, it in rows],
              open(os.path.join(STATE, f"candidates-{a.subject}-{ep}.json"), "w", encoding="utf-8"), ensure_ascii=False)
    call("POST", "api/cache/close", soft=True)


def cmd_cache(a):
    """Starts a cache from the first candidate whose title holds every keyword (same as picking it on the console's cache page)"""
    # BT downloads start only while the app is in front (or kept alive in the background)
    front()
    ep, info = episode_id(a.subject, a.episode)
    d = load_candidates(a.subject, ep)
    items = [it for g in d.get("groups") or [] if (a.source is None or g["id"] == a.source) for it in g["items"]
             if all(k in it["title"] for k in a.keys)]
    if not items:
        die(f"no candidate of {a.subject} {info['label']} holds {a.keys}")
    it = items[0]
    print(f"{now()} cache {info['label'][:12]} {it.get('size')} {it['title'][:90]}")
    print("  ->", post("api/cache/pick", subject=str(a.subject), episode=str(ep), id=it["id"]).get("message"))


def cmd_pack(a):
    """Caches an episode from a season pack the subject already has a cache of (no candidate search)"""
    front()
    ep, info = episode_id(a.subject, a.episode)
    print(f"{now()} pack {info['label'][:12]} ->", post("api/cache/pack", subject=str(a.subject), episode=str(ep)).get("message"))


def cmd_fetch_torrent(a):
    """Downloads the .torrent of a mikan candidate (its `url`, the episode page) for `verify`"""
    page_url = a.url
    ua = {"User-Agent": "Mozilla/5.0"}
    with urllib.request.urlopen(urllib.request.Request(page_url, headers=ua), timeout=30) as r:
        page = r.read().decode("utf-8", "replace")
    m = re.search(r"/Download/\d+/[0-9a-f]+\.torrent", page)
    if not m:
        die("no torrent link on that page (only mikan episode pages are supported)")
    host = re.match(r"https?://[^/]+", page_url).group(0)
    with urllib.request.urlopen(urllib.request.Request(host + m.group(0), headers=ua), timeout=60) as r:
        open(a.out, "wb").write(r.read())
    print(f"{a.out}: {os.path.getsize(a.out)} bytes")


# ---------------------------------------------------------------- playback

def player():
    return call("GET", "api/player", timeout=15, soft=True) or {}


def wait_started(t0, timeout, title_key=None):
    """Seconds from t0 until playback moves 1.5 s past where it first reported playing; None if it never does"""
    first = None
    while time.time() - t0 < timeout:
        d = player()
        p = d.get("playback") or {}
        right = title_key is None or title_key in (d.get("selectedTitle") or "")
        if p.get("playing") and right:
            if first is None:
                first = p.get("position") or 0
            elif (p.get("position") or 0) > first + 1500:
                return time.time() - t0, d
        time.sleep(0.5)
    return None, player()


def cmd_play(a):
    """Opens the subject in the player, switches to the episode and selects a BT candidate (or with --cache one of its caches)"""
    mark = log_count()
    front()
    print(f"{now()} open", post("api/search/play", id=str(a.subject)).get("message"))
    # Opening lands on the episode the history points at, asynchronously: the first answers can still be the player as it was
    # (another subject, or the episode played before). Wait until it shows this subject and the same current episode three times in a row.
    t0 = time.time()
    d = {}
    seen = []
    while time.time() - t0 < 60:
        d = player()
        cur = next((e["id"] for e in d.get("episodes") or [] if e.get("current")), None)
        if d.get("available") and d.get("episodes") and str(d.get("subjectId")) == str(a.subject):
            seen.append(cur)
            if len(seen) >= 3 and len(set(seen[-3:])) == 1:
                break
        time.sleep(2)
    ep = next((e for e in d.get("episodes") or [] if is_episode(e["label"], a.episode)), None)
    if ep is None:
        die(f"no episode starting with {a.episode!r} in the player")
    if not ep.get("current"):
        print("  episode", post("api/player/episode", id=str(ep["id"])).get("message"))
        # Selecting before the switch has landed plays (and auto-caches) the episode that was open before
        t0 = time.time()
        while time.time() - t0 < 60:
            cur = next((e for e in player().get("episodes") or [] if e.get("current")), None)
            if cur and cur["id"] == ep["id"]:
                break
            time.sleep(2)
        else:
            die(f"the player did not switch to episode {a.episode}")
    kind = "cache" if a.cache else "bt"
    if not a.cache:
        # An episode with a cache plays it without searching BT; the full search lists the other releases
        post("api/player/full-search")
    cand = None
    t0 = time.time()
    # A full search with every source enabled takes minutes on the Sony with a debug build
    while time.time() - t0 < 300 and cand is None:
        for g in player().get("groups") or []:
            if g.get("kind") == kind and (a.source is None or g.get("id") == a.source):
                cand = next((it for it in g["items"] if all(k in it["title"] for k in a.keys)), None)
                if cand:
                    break
        if cand is None:
            time.sleep(3)
    if cand is None:
        die(f"no {kind} candidate holds {a.keys}")
    print(f"{now()} select {cand.get('size')} {cand['title'][:90]}")
    t_sel = time.time()
    print("  ->", post("api/player/select", id=cand["id"]).get("message"))
    secs, d = wait_started(t_sel, a.timeout, title_key=cand["title"][:20])
    p = d.get("playback") or {}
    print(f"{now()} " + (f"playing after {secs:.1f}s" if secs is not None else f"NOT playing after {a.timeout}s")
          + f" at {p.get('position')} / {p.get('duration')} ms, source {d.get('selectedSource')}")
    report_sessions(mark)
    if a.watch:
        watch(a.watch, f"play-{a.subject}-{a.episode}")


def report_sessions(mark):
    """Torrent sessions opened since `mark` and where the playback's auto cache was recorded"""
    for line in log_since(mark):
        if re.search(r"Starting a session in|Found existing session|Creating a session using|is on location|Auto cache BitTorrent|"
                     r"start_download: including fastResumeFile|onTorrentChecked|Failed to start download", line):
            print("  log", short(line)[:220])


def watch(seconds, label):
    mark = log_count()
    samples, stalls, last = [], [], None
    end = time.time() + seconds
    while time.time() < end:
        t = time.time()
        p = (player().get("playback") or {})
        s = {"t": round(t, 1), "pos": p.get("position"), "playing": p.get("playing")}
        samples.append(s)
        if last and s["pos"] is not None and last["pos"] is not None and last["playing"] and s["playing"]:
            moved = (s["pos"] - last["pos"]) / 1000
            if moved < (s["t"] - last["t"]) * 0.5:
                stalls.append({"at": time.strftime("%H:%M:%S", time.localtime(t)), "pos": s["pos"], "moved": round(moved, 2)})
        last = s
        time.sleep(max(0.0, 2 - (time.time() - t)))
    saves = [short(l)[:8] for l in log_since(mark) if "saving resume data" in l]
    rebuffers = [short(l)[:160] for l in log_since(mark) if "[Rebuffer]" in l]
    json.dump({"samples": samples, "stalls": stalls, "saves": saves, "rebuffers": rebuffers},
              open(os.path.join(STATE, f"watch-{label}.json"), "w", encoding="utf-8"), ensure_ascii=False)
    pos = [s for s in samples if s["pos"] is not None]
    if pos:
        print(f"  watched {seconds}s: position {pos[0]['pos']} -> {pos[-1]['pos']} ms "
              f"({(pos[-1]['pos'] - pos[0]['pos']) / 1000:.0f}s played), playing at end: {pos[-1]['playing']}")
    # While it waits for data the player reports playing=false, so a rebuffer shows up in its own log, not in the samples above.
    # `estimate` below the video's bitrate in a [Rebuffer] line = the download was slower than the video
    stalled = [r for r in rebuffers if "stalled at" in r]
    print(f"  stalls (playing at < 0.5x): {len(stalls)} {stalls[:10]}; rebuffers in the player's log: {len(stalled)}")
    print(f"  resume data saved during the watch at: {saves}")
    for r in rebuffers[:10]:
        print("  ", r)


def cmd_watch(a):
    front()
    watch(a.seconds, a.label)


def cmd_seek(a):
    front()
    d = player()
    dur = (d.get("playback") or {}).get("duration")
    if not dur:
        die("nothing is playing")
    for pct in a.percents:
        target = int(dur * pct / 100)
        post("api/player/control", action="seek", ms=str(target))
        t0 = time.time()
        ok = False
        p = {}
        while time.time() - t0 < a.timeout:
            p = player().get("playback") or {}
            if p.get("playing") and target + 1500 <= (p.get("position") or 0) <= target + 30000:
                ok = True
                break
            time.sleep(0.3)
        took = time.time() - t0
        time.sleep(8)
        p2 = player().get("playback") or {}
        moved = ((p2.get("position") or 0) - (p.get("position") or 0)) / 1000
        print(f"  seek {pct}% -> " + (f"playing after {took:.1f}s" if ok else f"STUCK for {a.timeout}s")
              + f", then {moved:+.1f}s in 8s")


# ---------------------------------------------------------------- restart

def snapshot(subject):
    return {c["cid"]: c for c in caches(subject)}


def cmd_restart(a):
    """Force-stops the app the way the system kills it (optionally right after a resume-data save) and restarts it"""
    if a.wait_save:
        mark = log_count()
        line = wait_log(mark, rf"saving resume data to: .*/{re.escape(a.wait_save)}/fastresume", 300)
        print(f"{now()} " + ("resume data saved" if line else "no resume-data save within 300s, restarting anyway"))
    before = snapshot(a.subject)
    print(f"{now()} before:")
    print_caches(before.values())
    sh("input keyevent KEYCODE_WAKEUP")
    # HOME first: force-stopping the app in front resumes the activity below it (another Izuko package, the Sony's TV center)
    sh("input keyevent KEYCODE_HOME")
    time.sleep(1)
    mark = log_count()
    sh(f"am force-stop {PKG}")
    time.sleep(1)
    sh(f"am start -n {PKG}/{ACTIVITY}")
    print(f"{now()} restarted")
    cmd_url(None)
    call("POST", "api/launch-dialog/close", soft=True)
    time.sleep(a.settle)
    front()
    after = snapshot(a.subject)
    print(f"{now()} after {a.settle}s:")
    print_caches(after.values())
    for cid, c in before.items():
        b, n = parse_size(c.get("size")), parse_size((after.get(cid) or {}).get("size"))
        if cid not in after:
            print(f"  MISSING after restart: {cid}")
        elif b and n is not None and n < b * 0.97:
            print(f"  LOST PROGRESS: {cid} {c.get('size')} -> {after[cid].get('size')}")
    report_sessions(mark)


# ---------------------------------------------------------------- files on the device

def roots():
    """App storage roots: internal and every external drive"""
    out = sh(f"ls -d /storage/emulated/0/Android/data/{PKG}/files /storage/*/Android/data/{PKG}/files 2>/dev/null")
    return [l.strip() for l in out.splitlines() if l.strip()]


def torrent_dirs():
    out = sh(" ; ".join(f"du -sk {r}/*/anitorrent/pieces/* {r}/anitorrent/pieces/* 2>/dev/null" for r in roots()))
    rows = []
    for line in out.splitlines():
        parts = line.split(None, 1)
        if len(parts) == 2 and parts[0].isdigit():
            rows.append((int(parts[0]), parts[1].strip()))
    return rows


def cmd_dirs(_):
    for kb, path in torrent_dirs():
        print(f"  {kb / 1024:9.1f} MB  {path}")
    lib = sh("ls -d /storage/*/Izuko/* /storage/emulated/0/Izuko/* 2>/dev/null").strip()
    if lib:
        print("library:")
        for l in lib.splitlines():
            print("  ", l.strip())


def resolve_dir(name):
    hits = [p for _, p in torrent_dirs() if p.rstrip("/").endswith("/" + name) or p == name]
    if not hits:
        die(f"no torrent dir {name} on the device")
    return hits[0]


def cmd_md5(a):
    """md5 of every data file in a torrent dir; --save LABEL stores it, --compare LABEL checks it against a stored list"""
    d = resolve_dir(a.dir)
    out = sh(f"find '{d}' -type f ! -name 'fastresume*' ! -name '*.parts' -exec md5sum {{}} +", timeout=1800)
    now_sums = {}
    for line in out.splitlines():
        parts = line.split(None, 1)
        if len(parts) == 2:
            now_sums[parts[1][len(d):].lstrip("/")] = parts[0]
    base_name = os.path.basename(d.rstrip("/"))
    if a.save:
        json.dump(now_sums, open(os.path.join(STATE, f"md5-{base_name}-{a.save}.json"), "w", encoding="utf-8"), ensure_ascii=False)
    if a.compare:
        old = json.load(open(os.path.join(STATE, f"md5-{base_name}-{a.compare}.json"), encoding="utf-8"))
        for name, s in sorted(old.items()):
            state = "unchanged" if now_sums.get(name) == s else ("GONE" if name not in now_sums else "CHANGED")
            # A deleted episode of a pack keeps its file name with the pieces it shares with its neighbours (a few MB on disk)
            usage = ""
            if state == "CHANGED":
                usage = " (on disk " + sh(f"du -k '{d}/{name}'").split()[0] + " KB)"
            print(f"  {state:9} {name}{usage}")
    else:
        for name, s in sorted(now_sums.items()):
            print(f"  {s}  {name}")


def cmd_find(a):
    paths = [f"{r}" for r in roots()] + ["/storage/*/Izuko", "/storage/emulated/0/Izuko"]
    # Release names are full of [..], which find's -name reads as character classes
    pattern = re.sub(r"([\[\]*?])", r"\\\1", a.keyword)
    print(sh(f"find {' '.join(paths)} -type f -name '*{pattern}*' 2>/dev/null").strip())


# ---------------------------------------------------------------- piece verification

def bdecode(b, i=0):
    c = b[i:i + 1]
    if c == b"i":
        j = b.index(b"e", i)
        return int(b[i + 1:j]), j + 1
    if c == b"l":
        i += 1
        out = []
        while b[i:i + 1] != b"e":
            v, i = bdecode(b, i)
            out.append(v)
        return out, i + 1
    if c == b"d":
        i += 1
        out = {}
        while b[i:i + 1] != b"e":
            k, i = bdecode(b, i)
            v, i = bdecode(b, i)
            out[k] = v
        return out, i + 1
    j = b.index(b":", i)
    n = int(b[i:j])
    return b[j + 1:j + 1 + n], j + 1 + n


def cmd_verify(a):
    """Pulls a file from the device and checks every piece that lies wholly inside it against the .torrent (v1 torrents)"""
    info = bdecode(open(a.torrent, "rb").read())[0][b"info"]
    plen, hashes = info[b"piece length"], info[b"pieces"]
    files, off = [], 0
    for f in info.get(b"files", [{b"length": info.get(b"length"), b"path": [info[b"name"]]}]):
        files.append(("/".join(p.decode("utf-8", "replace") for p in f[b"path"]), off, f[b"length"]))
        off += f[b"length"]
    match = [f for f in files if a.keyword in f[0]]
    if not match:
        die(f"no file in the torrent holds {a.keyword!r}: {[f[0] for f in files][:10]}")
    name, start, length = match[0]
    local = os.path.join(STATE, "pull", os.path.basename(name))
    os.makedirs(os.path.dirname(local), exist_ok=True)
    print(f"{now()} pulling {a.device_file}")
    adb("pull", a.device_file, local, timeout=3600)
    size = os.path.getsize(local)
    print(f"  {name}: torrent says {length} bytes, pulled {size}")
    first = -(-start // plen)
    last = len(hashes) // 20 - 1 if start + length == off else (start + length) // plen - 1
    ok = bad = 0
    bad_list = []
    with open(local, "rb") as fh:
        for p in range(first, last + 1):
            fh.seek(p * plen - start)
            if hashlib.sha1(fh.read(plen)).digest() == hashes[p * 20:p * 20 + 20]:
                ok += 1
            else:
                bad += 1
                bad_list.append(p)
    print(f"  pieces {first}..{last}: verified {ok}, MISMATCHED {bad} {bad_list[:10]}" if bad
          else f"  pieces {first}..{last}: all {ok} verified")
    if not a.keep:
        os.remove(local)


# ---------------------------------------------------------------- evidence

def cmd_save_logs(a):
    os.makedirs(a.dir, exist_ok=True)
    for path in LOGS:
        name = os.path.basename(path)
        open(os.path.join(a.dir, name), "wb").write(adb("exec-out", f"run-as {PKG} cat {path}", binary=True))
    for f in os.listdir(STATE):
        if f.endswith(".json") and not f.startswith("player"):
            open(os.path.join(a.dir, f), "wb").write(open(os.path.join(STATE, f), "rb").read())
    print(f"saved to {a.dir}")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)

    def add(name, fn, help_text):
        p = sub.add_parser(name, help=help_text)
        p.set_defaults(fn=fn)
        return p

    add("url", cmd_url, "find the console of PKG (again after every restart)")
    p = add("caches", cmd_caches, "list caches (all, or one subject)")
    p.add_argument("subject", type=int, nargs="?")
    for name, fn in (("pause", cmd_pause), ("resume", cmd_resume), ("delete", cmd_delete)):
        p = add(name, fn, f"{name} the caches whose cid or episode label holds every keyword")
        p.add_argument("--subject", type=int)
        p.add_argument("keys", nargs="+")
    p = add("delete-subject", cmd_delete_subject, "delete every cache of a subject (「删除整部」)")
    p.add_argument("subject", type=int)
    p = add("hold-others", cmd_hold_others, "pause other sessions' running downloads and subscription auto-download")
    p.add_argument("--keep", nargs="*", default=[], help="cid fragments to leave running")
    add("release-others", cmd_release_others, "undo hold-others")
    p = add("candidates", cmd_candidates, "list the BT candidates of an episode (--all: every kind)")
    p.add_argument("subject", type=int)
    p.add_argument("episode", help="episode label prefix, e.g. 01")
    p.add_argument("--all", action="store_true")
    p = add("cache", cmd_cache, "start a cache from the first candidate holding every keyword")
    p.add_argument("subject", type=int)
    p.add_argument("episode")
    p.add_argument("keys", nargs="+")
    p.add_argument("--source", help="only this data source id (e.g. dmhy for magnet links)")
    p = add("pack", cmd_pack, "cache another episode from the season pack the subject already has a cache of")
    p.add_argument("subject", type=int)
    p.add_argument("episode")
    p = add("fetch-torrent", cmd_fetch_torrent, "download the .torrent of a mikan candidate url")
    p.add_argument("url")
    p.add_argument("out")
    p = add("play", cmd_play, "play a BT candidate (or --cache a cache) of an episode online and report the session")
    p.add_argument("subject", type=int)
    p.add_argument("episode")
    p.add_argument("keys", nargs="+")
    p.add_argument("--cache", action="store_true", help="select from the episode's caches instead of BT")
    p.add_argument("--source", help="only this data source id")
    p.add_argument("--watch", type=int, default=0, help="then watch N seconds for stalls")
    p.add_argument("--timeout", type=int, default=180)
    p = add("watch", cmd_watch, "sample the playing position every 2 s and count stalls")
    p.add_argument("seconds", type=int)
    p.add_argument("--label", default="watch")
    p = add("seek", cmd_seek, "seek to these percents of the playing episode, report how long until it plays")
    p.add_argument("percents", type=int, nargs="+")
    p.add_argument("--timeout", type=int, default=60)
    p = add("restart", cmd_restart, "force-stop and restart, compare cache progress before and after")
    p.add_argument("--subject", type=int)
    p.add_argument("--wait-save", help="torrent dir name: restart right after its next resume-data save")
    p.add_argument("--settle", type=int, default=40, help="seconds to let the restore run before reading caches")
    add("dirs", cmd_dirs, "torrent dirs (size, location) and the media library on the device")
    p = add("md5", cmd_md5, "md5 of a torrent dir's data files")
    p.add_argument("dir", help="torrent dir name (the number) or full path")
    p.add_argument("--save")
    p.add_argument("--compare")
    p = add("find", cmd_find, "find files on the device whose name holds a keyword")
    p.add_argument("keyword")
    p = add("verify", cmd_verify, "pull a file and check its pieces against a .torrent")
    p.add_argument("torrent")
    p.add_argument("keyword", help="part of the file's name inside the torrent")
    p.add_argument("device_file")
    p.add_argument("--keep", action="store_true", help="keep the pulled copy")
    p = add("save-logs", cmd_save_logs, "copy the app's logs and this tool's snapshots into a folder")
    p.add_argument("dir")
    a = ap.parse_args()
    a.fn(a)


if __name__ == "__main__":
    main()
