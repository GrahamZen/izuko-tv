#!/usr/bin/env python3
"""Subscription regression on a TV or emulator through the app's web console. The checklist that uses it: ../subscription-regression.md

    uv run --no-project python -I prep.py <command> [args]      (run it with -h for every command)

ANDROID_SERIAL / PKG pick the device and package like bt.py. The console address is read from CONSOLE_STATE_DIR (default
<temp>/izuko-console), written by `console.sh url <package>` or `bt.py url`; run one of them after every install or restart.
Everything goes through the debug area of a debug build:
    api/debug/prep...                   the subscription coordinator (RemoteDebugSubscriptionSchedule.kt): status, versions, downloads, preferences
    api/debug/prep/series|newworks  new-work notices and series works (RemoteDebugSubscribeSeries.kt)
    api/debug/subscribe...              the read/write layer and the flows on the TV (RemoteDebugSubscribeFlow.kt)
    api/debug/subscribe/stage           fake states laid over what the UI reads (RemoteDebugSubscribeStage.kt)
    api/debug/downloads                 the download supervisor's copies: owner, presence, problem (RemoteDebugDownloads.kt)
Subscriptions, their records (subscription-design.md §7.1: R1–R9, each episode's R6 record), versions and settings are one per
device; watched progress, new-episode notices and collection notices (`asks`) are per user.

The calls the checklist uses:
    status [subject]                 coordinator state, each work's version (mode, auto / pinned / miss), download switch (R5),
                                     episode records (R6: WANT / REPLACE / SKIP / DELIVERED) and each episode's stage (J7)
    version <subject>                one work: version, download switch, records, 「已查到版本」 (R7), new-episode and collection notice
    clean <subject,...>              start from a clean slate (all subscriptions, what the coordinator and the query center keep, these works' caches)
    subscribe <subject> [--download] subscribe as from the home screen (no dialog, O1); --download turns the download on at once (O3)
    switch <subject> on|off          turn the work's download on (O3: aired unwatched episodes are wanted) or off (O4)
    pin <subject> --pick n|--auto    set the version (O7): the n-th row of `versions`, or back to automatic
    defaults [...]                   default settings of the two classes (O13): --airing / --finished off|auto
    request <subject> <ep,...>       want episodes (O5); one episode with --pick n: replace its resource with the n-th listed version (O10)
    delete <subject> <ep,...>        delete the subscription's copies of episodes as the subscription detail does (O12)
    unsubscribe <subject>            unsubscribe (O2; downloads stay)
    downloads [subject]              the download supervisor's copies (owner, presence, progress, problem)
    remembered <subject> [--clear | alliance=… …]  what the work remembers from playback over the defaults (only the next playback picks
                                     with it; subscriptions never do), forget it, or set it like a manual pick
    config [k=v ...]                 settings: enabled, downloadWatched, maxActiveDownloads,
                                     kindOrder (BT,WEB,DRIVE; empty = any), excludeTitle / requireTitle (a|b) of the playback set;
                                     download.kindOrder / download.excludeTitle / download.requireTitle of the download set,
                                     download.reset=1 back to following playback
    fake ...                         lay fake states over the UI (a problem episode, no match, a pause, the selection queue)
    late <subject> <episode>         the engine counts that episode late on the version in use now (the next round handles it as J5:
                                     downloading works look for that episode alone in every source, the version stays);
                                     refused for an episode not aired, neither downloaded nor tracked, or with its download made
    versions, wait, log, run, cost, watched, unlook, newworks, series, post   see -h
"""
import argparse
import json
import os
import sys
import tempfile
import time
import urllib.parse
import urllib.request
from datetime import datetime

STATE = os.environ.get("CONSOLE_STATE_DIR") or os.path.join(tempfile.gettempdir(), "izuko-console")


def die(message):
    print(message, file=sys.stderr)
    sys.exit(1)


def base():
    path = os.path.join(STATE, "url")
    if not os.path.exists(path):
        die(f"no console address in {path}: run console.sh url <package> first")
    return open(path, encoding="utf-8").read().strip()


def call(method, path, timeout=60, **fields):
    data = urllib.parse.urlencode(fields).encode()
    url = base() + path
    if method == "GET" and fields:
        url += "?" + data.decode()
    req = urllib.request.Request(url, data=data if method == "POST" else None)
    last = None
    # The console answers one connection at a time; GETs are retried, a POST is sent once (it may have run)
    for _ in range(3 if method == "GET" else 1):
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                body = r.read().decode("utf-8")
            if body:
                return json.loads(body)
        except (OSError, ValueError) as e:
            last = e
        time.sleep(1)
    die(f"no reply from the console for {path}: {last}")


def get(path, **f):
    return call("GET", path, **f)


def post(path, **f):
    return call("POST", path, **f)


def t(ms):
    return datetime.fromtimestamp(ms / 1000).strftime("%m-%d %H:%M:%S") if ms else "-"


def show(reply):
    if not reply.get("ok", True):
        die(json.dumps(reply, ensure_ascii=False)[:600])
    print(json.dumps({k: v for k, v in reply.items() if k not in ("subjects", "decisions")}, ensure_ascii=False)[:1200])


def picked(v):
    """A picked version: kind, name and how late it usually is"""
    if not v:
        return "-"
    lag = v.get("lagMillis") or 0
    lag_text = f" lag {lag / 3_600_000:+.1f}h" if lag else ""
    return f"{v.get('kind')} {v.get('label', '')[:40]}{lag_text}{' unfiltered' if v.get('unfiltered') else ''}"


def record_of(s, episode_id):
    """The episode's R6 record state (WANT / REPLACE / SKIP / DELIVERED) in api/debug/prep, or '-' when it has none (J2 decides)"""
    return ((s or {}).get("records") or {}).get(str(episode_id), {}).get("state") or "-"


def problem_text(p):
    """R6.7 / J7.2: late (J4) or failed (J6), why, how the search for another release goes (R6.8)"""
    parts = [p.get("kind", "?")]
    if p.get("why"):
        parts.append("why=" + p["why"])
    if p.get("stalledAfterHours"):
        parts.append(f"after {p['stalledAfterHours']}h")
    parts.append("search " + p.get("search", "?"))
    for k in ("userPicked", "keptCopy"):
        if p.get(k):
            parts.append(k)
    if p.get("lateSource"):
        parts.append("source " + p["lateSource"].lower())
    if p.get("elsewhere"):
        parts.append(f"other version has it: {p['elsewhere'][:30]}")
    return f"problem {' '.join(parts)} since {t(p.get('since'))}"


def episode_line(e, s=None):
    flags = [f"rec {record_of(s, e['episode'])}"]
    if e.get("wanted"):
        flags.append("wanted")
    for k in ("tracked", "userPicked", "unplugged"):
        if e.get(k):
            flags.append(k)
    if e.get("deviceHold"):
        flags.append("held by " + e["deviceHold"])
    if e.get("problem"):
        flags.append(problem_text(e["problem"]))
    if e.get("dead"):
        flags.append(f"dead {len(e['dead'])}")
    hold = e.get("hold")
    if hold:
        flags.append(f"look held {hold.get('kind')} {t(hold['until']) if hold.get('until') else hold.get('reason', '')}")
    d = e.get("download") or {}
    dl = ""
    if d:
        state = "done" if d.get("finished") else f"{d.get('progress', 0) * 100:.0f}%"
        extra = [k for k in ("awaitingInfo", "pausedForSpace") if d.get(k)]
        route = ""
        if s is not None and d.get("lineage"):
            names = {(s.get("auto") or {}).get("key"): "auto", (s.get("pinned") or {}).get("key"): "pinned"}
            route = "on " + names.get(d["lineage"], "other")
        dl = f"sub copy {'BT ' if d.get('bt') else ''}{state} {route} {d.get('media', '')[:24]} {' '.join(extra)}".rstrip()
    others = [c for c in e.get("copies") or [] if c.get("owner") != "THIS_SUBSCRIPTION"]
    if others:
        dl += " " + " ".join(f"{c['owner'].lower()} copy {'done' if c.get('finished') else 'part'}" for c in others)
    times = f"due {t(e.get('due'))}" + (f" exp {t(e['expected'])}" if e.get("expected") else "") + (f" avail {t(e['availableAt'])}" if e.get("availableAt") else "")
    return f"    {e['sort']:>4} {e['episode']} {e['stage']:<10} {times} {' '.join(flags)} {dl}".rstrip()


def version_line(s):
    """The work's version: mode, auto / pinned, miss, the download switch (R5)"""
    parts = [s.get("mode", "?"), f"auto {picked(s.get('auto'))}"]
    if s.get("pinned"):
        parts.append(f"pinned {picked(s['pinned'])}")
    miss = s.get("miss")
    if miss:
        waiting = " (waiting after the premiere, not told)" if miss.get("waiting") else ""
        reason = miss.get("reason") or "NO_MATCH"
        if reason == "NO_MATCH":
            parts.append(f"miss {t(miss.get('at'))} found {', '.join(miss.get('found') or []) or 'nothing'}{waiting}")
        else:
            # 没有能查的集: NO_EPISODES (Bangumi 上没有分集) / UNDATED (分集没写播出日期) / UNREAD (读不到)
            parts.append(f"miss {t(miss.get('at'))} no episodes to look for: {reason}{waiting}")
    plan = s.get("download") or {}
    parts.append(f"download {'on since ' + t(plan.get('onAt')) if plan.get('on') else 'off'}"
                 + (" (aired episodes not read yet, R5a)" if plan.get("airedUnread") else ""))
    records = {}
    for r in (s.get("records") or {}).values():
        if r.get("state"):
            records[r["state"]] = records.get(r["state"], 0) + 1
    parts.append("records " + (", ".join(f"{k} {v}" for k, v in sorted(records.items())) or "none"))
    if s.get("nextLook"):
        parts.append(f"next look {t(s['nextLook'])}")
    return " | ".join(parts)


def cmd_status(a):
    d = get("api/debug/prep")
    flags = get("api/debug/subscribe")
    print("settings", {k: flags.get(k) for k in ("enabled", "downloadWatched", "maxActiveDownloads", "defaults")}, "flow ready", flags.get("flowReady"))
    extra = []
    if d.get("busy"):
        extra.append(f"busy: {d['busy']}")
    if d.get("deviceHold"):
        extra.append(f"hold: {d['deviceHold']} since {t(d.get('deviceHoldSince'))}")
    if d.get("unreachableSince"):
        extra.append(f"no source answered since {t(d['unreachableSince'])}")
    print(f"next wake {t(d.get('nextWake'))}  rounds run {d.get('roundsRun', 0)}, last {t(d.get('lastRoundAt'))}  background {d.get('background')}  {'  '.join(extra)}")
    sel = d.get("selection") or {}
    if sel.get("current") or sel.get("queued"):
        current = ", ".join(f"{c.get('subject')} {c.get('title', '')[:12]}" for c in sel.get("current") or []) or "-"
        nxt = f", next at {t(sel['nextStartAt'])}" if sel.get("nextStartAt") else ""
        paused = " (paused)" if sel.get("paused") else ""
        print(f"selecting {current}, queued {[q.get('subject') for q in sel.get('queued') or []]}{nxt}{paused}  batches {sel.get('batches')}")
    for s in d.get("subjects") or []:
        if a.subject and s["subject"] != a.subject:
            continue
        print(f"  {s['subject']} | {version_line(s)}")
        for e in s.get("episodes") or []:
            print(episode_line(e, s))


def subject_of(subject_id):
    d = get("api/debug/prep")
    return next((s for s in d.get("subjects") or [] if s["subject"] == subject_id), None)


def cmd_version(a):
    s = subject_of(a.subject)
    flow = get("api/debug/subscribe")
    entry = (flow.get("subjects") or {}).get(str(a.subject))
    # this user's collection notice (both sides; `leaving` on the work is the unsubscribe side)
    ask = next((x for x in flow.get("asks") or [] if x.get("subjectId") == a.subject), None)
    if not s and not entry and not ask:
        die(f"{a.subject} is not subscribed and not in this user's collection notice")
    if s:
        print(f"{a.subject}  {version_line(s)}")
        for name in ("auto", "pinned"):
            if s.get(name):
                print(f"  {name:<7} {s[name].get('key', '')[:120]}")
        for eid, r in sorted((s.get("records") or {}).items(), key=lambda kv: int(kv[0])):
            dead = f", dead {len(r['dead'])}" if r.get("dead") else ""
            print(f"  record {eid}: {r.get('state') or '-'}{dead}")
    if entry:
        cls = "finished" if entry.get("finished") else "airing"
        print(f"  {cls} class (R2), download {'on' if entry.get('autoDownload') else 'off'} (R5), subscribed {t(entry.get('subscribedAtMillis'))} (R1)")
        # R7: in 「已查到版本」 and not seen yet since that time
        print(f"  「已查到版本」: {'not seen, version since ' + t(entry['newsAt']) if entry.get('newsAt') else 'seen or not listed'}")
        if entry.get("newEpisodeMark"):
            mark = entry["newEpisodeMark"]
            print(f"  new-episode notice (this user): episodes {mark.get('episodes')} at {t(mark.get('at'))}")
    if ask:
        print(f"  collection notice (this user): {ask.get('action')}, marked {ask.get('type')} at {t(ask.get('atMillis'))} {ask.get('name', '')}")


def cmd_clean(a):
    # Right after a start the caches are still being restored: the app answers ok=false (notDeleted) until they can all be deleted
    for retry in range(CLEAN_RETRIES + 1):
        reply = post("api/debug/prep/clean", subjects=a.subjects)
        if reply.get("ok", True) or retry == CLEAN_RETRIES:
            break
        print(f"not clean yet ({reply.get('notDeleted')} caches left), trying again in {CLEAN_RETRY_GAP} s", file=sys.stderr)
        time.sleep(CLEAN_RETRY_GAP)
    show(reply)


CLEAN_RETRIES = 3
CLEAN_RETRY_GAP = 5


def cmd_subscribe(a):
    fields = {"subject": str(a.subject)}
    if a.download:
        fields["download"] = "1"
    show(post("api/debug/prep/subscribe", **fields))


def cmd_switch(a):
    show(post("api/debug/prep/switch", subject=str(a.subject), on="1" if a.on == "on" else "0"))


def cmd_pin(a):
    fields = {"subject": str(a.subject)}
    if a.auto:
        fields["auto"] = "1"
    elif a.pick is not None:
        fields["pick"] = str(a.pick)
    else:
        die("give --pick <row of `versions`> or --auto")
    show(post("api/debug/prep/version", **fields))


def cmd_defaults(a):
    fields = {}
    for name, value in (("unfinished.mode", a.airing), ("finished.mode", a.finished)):
        if value is not None:
            fields[name] = value
    if fields:
        show(post("api/debug/subscribe/set", **fields))
    print("defaults", json.dumps(get("api/debug/subscribe").get("defaults"), ensure_ascii=False))


def cmd_request(a):
    fields = {"subject": str(a.subject), "episodes": a.episodes}
    if a.pick is not None:
        fields["pick"] = str(a.pick)
    show(post("api/debug/prep/request", **fields))


def cmd_delete(a):
    show(post("api/debug/prep/delete", subject=str(a.subject), episodes=a.episodes))


def cmd_downloads(a):
    d = get("api/debug/downloads", **({} if a.all else {"owner": "subscription"}))
    if not d.get("ok"):
        die(d.get("message") or "no download list")
    print(f"device hold {d.get('deviceHold') or '-'}  counts {d.get('counts')}")
    for c in d.get("downloads") or []:
        if a.subject and c.get("subjectId") != a.subject:
            continue
        owner = c.get("owner") or {}
        who = f"sub@{t(owner.get('subscribedAt'))}" if owner.get("kind") == "subscription" else owner.get("kind", "?")
        state = "done" if c.get("finished") else f"{(c.get('progress') or 0) * 100:.0f}%"
        problem = c.get("problem")
        problem_text = f" problem {problem['kind']} since {t(problem.get('since'))} ({problem.get('minutes')}m)" if problem else ""
        extra = " ".join(k for k in ("awaitingTorrentInfo", "pausedForSpace") if c.get(k))
        print(f"  {c.get('subjectId')} ep {c.get('episodeId')} {c.get('presence'):<10} {state:>5} {who} created {t(c.get('createdAt'))}"
              f"{problem_text} {extra} {c.get('mediaId', '')[:30]} [{c.get('cacheId', '')[:40]}]".rstrip())


def cmd_remembered(a):
    if a.clear:
        reply = post("api/debug/subject-preference", subject=str(a.subject), clear="1")
    elif a.fields:
        reply = post("api/debug/subject-preference", subject=str(a.subject), **dict(f.split("=", 1) for f in a.fields))
    else:
        reply = get("api/debug/subject-preference", subject=str(a.subject))
    show(reply)


def cmd_unsubscribe(a):
    show(post("api/debug/prep/unsubscribe", subject=str(a.subject)))


def cmd_config(a):
    fields = dict(kv.split("=", 1) for kv in a.fields)
    flags = {k: fields.pop(k) for k in ("enabled", "downloadWatched", "maxActiveDownloads") if k in fields}
    if flags:
        show(post("api/debug/subscribe/set", **flags))
    prefs = {k: fields.pop(k) for k in ("kindOrder", "excludeTitle", "requireTitle") if k in fields}
    if prefs:
        show(post("api/debug/prep/pref", **prefs))
    download = {k[len("download."):]: fields.pop(k) for k in list(fields) if k.startswith("download.")}
    if download.pop("reset", None):
        show(post("api/debug/prep/pref", reset="1"))
    if download:
        show(post("api/debug/prep/pref", set="download", **download))
    if fields:
        die(f"unknown settings {list(fields)}: enabled, downloadWatched, maxActiveDownloads, kindOrder, excludeTitle, requireTitle, download.*")
    flow = get("api/debug/subscribe")
    print("settings", {k: flow.get(k) for k in ("enabled", "downloadWatched", "maxActiveDownloads")})
    # the two version preference sets (playback = the playback preference, download = the subscription's own one;
    # a subscription that downloads picks with the download set, one that does not with playback)
    sets = post("api/debug/prep/pref").get("preferences") or {}
    for name in ("playback", "download"):
        v = sets.get(name) or {}
        print(name, "kindOrder", ",".join(v.get("kindOrder") or []) or "any", "| exclude", v.get("excludeTitle") or [],
              "| require", v.get("requireTitle") or [], "| own values" if v.get("custom") else "")


def cmd_fake(a):
    fields = {}
    if a.clear:
        fields["clear"] = "1"
    if a.pause is not None:
        fields["pause"] = a.pause
    if a.subject is not None:
        fields["subject"] = str(a.subject)
    for name in ("episode", "sort", "stage", "why", "hold", "wanted"):
        value = getattr(a, name)
        if value is not None:
            fields[name] = str(value)
    if a.blocked:
        fields["blocked"] = "1"
    if a.miss is not None:
        fields["miss"] = a.miss
    if a.found is not None:
        fields["found"] = a.found
    for name in ("selectionChecking", "selectionQueued"):
        value = getattr(a, name)
        if value is not None:
            fields[name] = value
    reply = post("api/debug/subscribe/stage", **fields) if fields else get("api/debug/subscribe/stage")
    if not reply.get("ok", True):
        die(json.dumps(reply, ensure_ascii=False)[:600])
    print(json.dumps({k: v for k, v in reply.items() if k != "subjects"}, ensure_ascii=False)[:1500])


def cmd_run(a):
    show(post("api/debug/prep/run", **({"subject": str(a.subject)} if a.subject else {})))


def cmd_log(a):
    for d in (get("api/debug/prep").get("decisions") or [])[: a.n]:
        if a.subject and d.get("subject") != a.subject:
            continue
        print(t(d.get("at")), d.get("subject"), d.get("action"), (d.get("reason") or "")[:120])


def cmd_versions(a):
    fields = {"subject": str(a.subject)}
    if a.episode:
        fields["episode"] = str(a.episode)
    if a.force:
        fields["force"] = "1"
    show(post("api/debug/prep/versions", **fields))
    query = {k: v for k, v in fields.items() if k != "force"}
    first = {}
    start = time.time()
    d = {}
    while True:
        time.sleep(1)
        d = get("api/debug/prep/versions", **query)
        if not d.get("ok"):
            print(f"\r  {time.time() - start:5.1f}s  {d.get('message', 'not listed yet')}", end="")
            if time.time() - start > a.timeout:
                print()
                die("the listing never showed up")
            continue
        elapsed = time.time() - start
        for v in d.get("versions") or []:
            if v.get("standing") == "PREFERRED" and v["category"] not in first:
                first[v["category"]] = elapsed
        sources = d.get("sources") or []
        checked = sum(1 for s in sources if s.get("state") != "searching")
        print(f"\r  {elapsed:5.1f}s  ep {d.get('episode', '?')} checked {checked}/{len(sources)}  versions {len(d.get('versions') or [])}", end="")
        if not d.get("listing") or elapsed > a.timeout:
            break
    print()
    listed = f"listed {t(d['listedAt'])}" if d.get("listedAt") else "not listed through yet"
    notes = [k for k in ("expired", "notAired") if d.get(k)]
    print("first preferred version by kind:", {k: f"{s:.1f}s" for k, s in first.items()} or "none", "|", listed, " ".join(notes))
    for s in d.get("sources") or []:
        if s.get("state") in ("failed", "cooling"):
            detail = s.get("reason") or f"until {t(s.get('until'))}"
            print(f"  source {s.get('source')} ({s.get('category', '?')}) {s['state']}: {detail[:100]}")
    for i, v in enumerate(d.get("versions") or []):
        mark = {"PREFERRED": "*", "NOT_PREFERRED": " ", "EXCLUDED": "x"}.get(v.get("standing"), "?")
        size = f" {v['episodeSize'] / 1024 / 1024:.0f}MB/ep" if v.get("episodeSize") else ""
        delay = f" {v['delayHours']:+.0f}h" if v.get("delayHours") is not None else ""
        extra = [x for x in ("batch", "faster") if v.get(x)]
        excluded = f" ({v['excludedBy']})" if v.get("excludedBy") else ""
        rank = f" rank {v['rank']}" if v.get("rank") else ""
        print(f"  {i:>2}{mark} {v['category']:<5} {v.get('resolution') or '?':>5} latest {v.get('latest')}{size}{delay}{rank} {' '.join(extra)}{excluded} | {v['label'][:60]}")


def cmd_wait(a):
    """Poll until episode [episode] of [subject] is in one of [stages]; print every change."""
    wanted = set(a.stages.split(","))
    deadline = time.time() + a.timeout
    last = None
    while time.time() < deadline:
        s = subject_of(a.subject)
        e = next((e for e in (s or {}).get("episodes") or [] if e["episode"] == a.episode), None)
        line = episode_line(e, s) if e else "    (episode not among the subscribed episodes)"
        if line != last:
            print(datetime.now().strftime("%H:%M:%S"), line.strip())
            last = line
        if e and e["stage"] in wanted:
            return
        time.sleep(a.every)
    die(f"timed out waiting for {wanted}")


def cmd_cost(a):
    print(json.dumps(get("api/debug/prep/cost"), ensure_ascii=False, indent=1))


def cmd_watched(a):
    show(post("api/debug/prep/watched", subject=str(a.subject), episode=str(a.episode), watched="0" if a.unwatch else "1"))


def cmd_unlook(a):
    show(post("api/debug/prep/unlook", subject=str(a.subject), episode=str(a.episode)))


def cmd_late(a):
    fields = {"subject": str(a.subject), "episode": str(a.episode)}
    show(post("api/debug/prep/late", **fields))


def cmd_post(a):
    fields = dict(kv.split("=", 1) for kv in a.fields)
    print(json.dumps(post(a.path, **fields), ensure_ascii=False)[:2000])


def cmd_newworks(a):
    if a.action == "run":
        d = post("api/debug/prep/series/run")
        for f in d.get("found") or []:
            for w in f.get("works") or []:
                print(f"  series {f['series']} {f.get('name', '')[:20]}: found {w['id']} {w.get('name', '')[:30]}")
        if not d.get("found"):
            print("  nothing new")
        return
    if a.action in ("on", "off", "forget", "follow", "unfollow") and not a.ids:
        die("on / follow / unfollow take a subject id; off / forget take a series id (forget: then the work ids to forget, none = all but the series one)")
    if a.action == "on":
        d = post("api/debug/prep/newworks/on", subject=str(a.ids[0]))
    elif a.action == "off":
        d = post("api/debug/prep/newworks/off", series=str(a.ids[0]))
    elif a.action == "forget":
        fields = {"series": str(a.ids[0])}
        if len(a.ids) > 1:
            fields["works"] = ",".join(str(i) for i in a.ids[1:])
        d = post("api/debug/prep/newworks/forget", **fields)
    elif a.action in ("follow", "unfollow"):
        d = post("api/debug/prep/series/follow", subject=str(a.ids[0]), on="1" if a.action == "follow" else "0")
    else:
        d = get("api/debug/prep/newworks")
    if d.get("ok") is False:
        die(d.get("message") or "refused")
    for w in d.get("watches") or []:
        found = ", ".join(f"{f['id']} {f.get('name', '')[:16]} @{t(f.get('at'))}" for f in w.get("found") or []) or "-"
        print(f"  new works of {w['series']} {w.get('name', '')[:20]} since {t(w.get('since'))} known {w.get('known')}")
        print(f"    found {found}; in the notice {w.get('toTell')}")
    for s in d.get("subjects") or []:
        print(f"  {s['id']} downloading {s.get('autoDownload')} subscribed {t(s.get('subscribedAt'))}")


def cmd_series(a):
    # the app waits up to a minute for the relations of every main-line work
    d = call("GET", "api/debug/prep/series", timeout=90, subject=a.subject)
    print(f"subject {d.get('subject')}  complete {d.get('complete')}  ok {d.get('ok')}  new works {d.get('newWorks')}")
    for w in d.get("works") or []:
        print(f"  {w['id']:>7} {w.get('category', ''):<12} {w.get('kind', ''):<12} {w.get('airDate', '-'):<10} {w.get('episodes', ''):<4} {'season' if w.get('season') else '':<7} {w.get('name', '')[:30]}")


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("status", help="coordinator state and every subscribed work's version, plan and episodes")
    s.add_argument("subject", type=int, nargs="?")
    s.set_defaults(func=cmd_status)
    s = sub.add_parser("version", help="one work: version, download switch, episode records, 「已查到版本」, this user's collection and new-episode notices")
    s.add_argument("subject", type=int)
    s.set_defaults(func=cmd_version)
    s = sub.add_parser("clean", help="start from a clean slate: every subscription and what the coordinator keeps go, the caches of these works too")
    s.add_argument("subjects", help="subject ids, comma separated")
    s.set_defaults(func=cmd_clean)
    s = sub.add_parser("subscribe", help="subscribe as from the home screen (no dialog, O1): the download switch follows the class default")
    s.add_argument("subject", type=int)
    s.add_argument("--download", action="store_true", help="turn the download on at once")
    s.set_defaults(func=cmd_subscribe)
    s = sub.add_parser("switch", help="turn a work's download on (O3) or off (O4)")
    s.add_argument("subject", type=int)
    s.add_argument("on", choices=("on", "off"))
    s.set_defaults(func=cmd_switch)
    s = sub.add_parser("pin", help="set the version: the n-th row of `versions <subject>` (list it first) or --auto")
    s.add_argument("subject", type=int)
    s.add_argument("--pick", type=int)
    s.add_argument("--auto", action="store_true")
    s.set_defaults(func=cmd_pin)
    s = sub.add_parser("defaults", help="show or change the default settings of the two classes (O13)")
    s.add_argument("--airing", choices=("off", "auto"))
    s.add_argument("--finished", choices=("off", "auto"))
    s.set_defaults(func=cmd_defaults)
    s = sub.add_parser("request", help="want episodes (O5); one episode with --pick replaces its resource with that release (O10)")
    s.add_argument("subject", type=int)
    s.add_argument("episodes", help="episode ids, comma separated")
    s.add_argument("--pick", type=int, help="with one episode: the n-th version listed for it (versions --episode)")
    s.set_defaults(func=cmd_request)
    s = sub.add_parser("delete", help="delete the subscription's copies of episodes (O12): finished ones stay delivered, unfinished ones are skipped")
    s.add_argument("subject", type=int)
    s.add_argument("episodes", help="episode ids, comma separated")
    s.set_defaults(func=cmd_delete)
    s = sub.add_parser("downloads", help="the download supervisor's copies (subscription ones; --all for every copy)")
    s.add_argument("subject", type=int, nargs="?")
    s.add_argument("--all", action="store_true")
    s.set_defaults(func=cmd_downloads)
    s = sub.add_parser("remembered", help="what this work remembers from playback (subtitle group, resolution, language, source) over the defaults; only playback uses it")
    s.add_argument("subject", type=int)
    s.add_argument("--clear", action="store_true", help="forget it all (and the remembered web source)")
    s.add_argument("fields", nargs="*", help="set these as a manual pick while playing would: alliance=… resolution=… subtitleLanguageId=… mediaSourceId=… (empty value drops it)")
    s.set_defaults(func=cmd_remembered)
    s = sub.add_parser("unsubscribe", help="unsubscribe a work (downloads stay)")
    s.add_argument("subject", type=int)
    s.set_defaults(func=cmd_unsubscribe)
    s = sub.add_parser("config", help="show or change settings: config maxActiveDownloads=1 kindOrder=BT,WEB excludeTitle='a|b'")
    s.add_argument("fields", nargs="*")
    s.set_defaults(func=cmd_config)
    s = sub.add_parser("fake", help="lay fake states over the UI (RemoteDebugSubscribeStage.kt); without options: what is laid over now")
    s.add_argument("subject", type=int, nargs="?")
    s.add_argument("--clear", action="store_true", help="drop every fake state first")
    s.add_argument("--pause", help="storage_missing / storage_unusable / low_space / bt_service / drive_login / drive_space / unreachable / none")
    s.add_argument("--episode", type=int)
    s.add_argument("--sort", help="the episode by its number instead of --episode")
    s.add_argument("--stage", help="an episode stage (J7: PROBLEM, DOWNLOADING, HELD, DELETED, ...) or none")
    s.add_argument("--why", choices=("no_info", "stuck", "failed"), help="with --stage problem: failed for this reason (without: late)")
    s.add_argument("--hold", type=int, help="minutes the site is held (0: as the coordinator has it)")
    s.add_argument("--blocked", action="store_true", help="the hold is a blocked site rather than the hourly budget")
    s.add_argument("--wanted", choices=("0", "1", "none"))
    s.add_argument("--miss", choices=("0", "1"), help="no version matches the preferences")
    s.add_argument("--found", help="with --miss 1: what was found, comma separated")
    s.add_argument("--selectionChecking", help="subject ids being checked for versions")
    s.add_argument("--selectionQueued", help="subject ids queued for versions")
    s.set_defaults(func=cmd_fake)
    s = sub.add_parser("run", help="run a round now (with a subject: its version selection goes first)")
    s.add_argument("subject", type=int, nargs="?")
    s.set_defaults(func=cmd_run)
    s = sub.add_parser("log", help="the coordinator's recent decisions, newest first")
    s.add_argument("-n", type=int, default=40)
    s.add_argument("--subject", type=int)
    s.set_defaults(func=cmd_log)
    s = sub.add_parser("versions", help="list a work's versions (or one episode's), report how fast each kind came in")
    s.add_argument("subject", type=int)
    s.add_argument("--episode", type=int)
    s.add_argument("--force", action="store_true", help="list again even if the stored list has not expired")
    s.add_argument("--timeout", type=int, default=180)
    s.set_defaults(func=cmd_versions)
    s = sub.add_parser("wait", help="wait until an episode reaches one of the stages (comma separated)")
    s.add_argument("subject", type=int)
    s.add_argument("episode", type=int)
    s.add_argument("stages")
    s.add_argument("--timeout", type=int, default=600)
    s.add_argument("--every", type=int, default=5)
    s.set_defaults(func=cmd_wait)
    s = sub.add_parser("cost", help="requests sent to each site in the last hour, sites cooling down")
    s.set_defaults(func=cmd_cost)
    s = sub.add_parser("watched", help="mark an episode watched (--unwatch: not watched)")
    s.add_argument("subject", type=int)
    s.add_argument("episode", type=int)
    s.add_argument("--unwatch", action="store_true")
    s.set_defaults(func=cmd_watched)
    s = sub.add_parser("unlook", help="forget the last look at an episode (the next round looks again)")
    s.add_argument("subject", type=int)
    s.add_argument("episode", type=int)
    s.set_defaults(func=cmd_unlook)
    s = sub.add_parser("late", help="count an episode late on the version in use now (the next round handles it as late)")
    s.add_argument("subject", type=int)
    s.add_argument("episode", type=int)
    s.set_defaults(func=cmd_late)
    s = sub.add_parser("newworks", help="new-work notices: check the series now (run), list them and the subscriptions (list), turn on for a work's series "
                                         "(on <subject>), turn off (off <series>), forget seen works so they count as new (forget <series> [works…]), "
                                         "subscribe / unsubscribe without downloads (follow|unfollow <subject>)")
    s.add_argument("action", choices=("run", "list", "on", "off", "forget", "follow", "unfollow"))
    s.add_argument("ids", type=int, nargs="*", help="a subject (on / follow / unfollow) or a series (off / forget, then the works to forget)")
    s.set_defaults(func=cmd_newworks)
    s = sub.add_parser("series", help="a work's series works (category, main line or side) and the series' new-work notices")
    s.add_argument("subject", type=int)
    s.set_defaults(func=cmd_series)
    s = sub.add_parser("post", help="raw POST to the console: post api/debug/prep/request subject=1 episodes=2")
    s.add_argument("path")
    s.add_argument("fields", nargs="*")
    s.set_defaults(func=cmd_post)
    a = p.parse_args()
    a.func(a)


if __name__ == "__main__":
    main()
