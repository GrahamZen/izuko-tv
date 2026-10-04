#!/usr/bin/env python3
"""Audit the subscriptions already on a TV against the product design (docs/contributing/code/media/subscription-design.md): every
subscribed work that has aired has a version and follows it (each episode's record R6 and stage J7 agree with what the download side
has, new episodes notified, the episodes it wants downloaded and kept), or a notice says why not. Read-only (GET only), so it is safe on
the user's own TV and profile. The rules are in ../subscription-regression.md (section "Audit"); each finding names its rule and the
design rows it checks.

    uv run --no-project python -I sub_audit.py check                      one look now; exit code 1 when a rule is broken
    uv run --no-project python -I sub_audit.py watch --hours 10 --every 10 --out <dir>
                                                                          look every N minutes, also judge what changed between
                                                                          looks (a notice gone while the problem stays, a release
                                                                          replaced into nothing, a copy that stops moving unjudged,
                                                                          a version that changes by itself, the background loop or
                                                                          the selection queue that stops); writes <dir>/report.md

What it reads: api/debug/prep (the coordinator: versions, download switch R5, episode records R6, each episode's stage J7 with its
problem R6.7 / R6.8, the selection queue, recent decisions), api/debug/subscribe (settings, 「已查到版本」 R7 as `newsAt`),
api/debug/downloads (the download supervisor's copies: owner, presence, progress, problem), api/debug/notices, api/caches (titles).
How long something has lasted comes from the problem's `since`, the copies' `createdAt` and, in `watch`, from the earlier looks.

Console and device: same as prep.py (CONSOLE_STATE_DIR, ANDROID_SERIAL). The device clock comes from adb when ANDROID_SERIAL is set,
otherwise this computer's clock is used (an emulator's clock can be days off: set ANDROID_SERIAL).
"""
import argparse
import json
import os
import subprocess
import sys
import time
from datetime import datetime

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
sys.dont_write_bytecode = True  # no __pycache__ left next to the scripts in the repository
import prep  # noqa: E402  (console helpers: base / get)

MIN = 60_000
HOUR = 60 * MIN
DAY = 24 * HOUR

# Numbers from the design (D6: no torrent info 30 minutes, drive / web 30 minutes without progress, BT per the setting 「BT 下载停滞时限」,
# 2 hours from the factory) and the coordinator; SLACK covers one background round and the device being busy
NO_INFO_AFTER = 30 * MIN
STALL_OTHER = 30 * MIN
STALL_BT = 2 * HOUR
# Version selection runs one work at a time (no hourly or daily count); one usually takes seconds to minutes
PER_SELECTION = 20 * MIN
UNREACHABLE_FOR = 1 * HOUR
ROUND = 15 * MIN
SLACK = 25 * MIN
LOOP_LATE = 20 * MIN

ATTENTION = "subscription.attention"
PAUSED = "subscription.paused"
REVIEW = "subscription.review"
MISSING = "subscription.missing"
NEW_EPISODE = "subscription.newEpisode"

# J7 stages in which the episode is watchable or settled for the subscription
SETTLED = {"DOWNLOADED", "DELETED", "SKIPPED", "AVAILABLE"}
# J7 stages a problem notice can leave an episode in when it goes away (N3: watchable, downloading, held by the device, or settled)
AFTER_PROBLEM = SETTLED | {"DOWNLOADING", "HELD"}
# R6 records the download side must not keep a running subscription copy for (D2 / D3)
NOT_DOWNLOADING = {"SKIP", "DELIVERED"}


def device_now_ms():
    serial = os.environ.get("ANDROID_SERIAL")
    if serial:
        try:
            out = subprocess.run(["adb", "-s", serial, "shell", "date +%s"], capture_output=True, text=True, timeout=15).stdout.strip()
            return int(out) * 1000
        except (OSError, ValueError, subprocess.TimeoutExpired):
            pass
    return int(time.time() * 1000)


def ago(now, ms):
    if not ms:
        return "never"
    minutes = (now - ms) // MIN
    if minutes < 0:
        return f"in {-minutes}m"
    return f"{minutes // 60}h{minutes % 60:02d}m ago" if minutes >= 60 else f"{minutes}m ago"


def span(ms):
    minutes = ms // MIN
    return f"{minutes // 60}h{minutes % 60:02d}m" if minutes >= 60 else f"{minutes}m"


def snapshot():
    """Everything the rules read, in one go (notices are read twice when empty: the notice sources start lazily after a restart)"""
    prep_state = prep.get("api/debug/prep")
    subscribe = prep.get("api/debug/subscribe")
    notices = prep.get("api/debug/notices")
    if not notices.get("items") and prep_state.get("subjects"):
        time.sleep(5)
        notices = prep.get("api/debug/notices")
    downloads = prep.get("api/debug/downloads")
    cache_list = prep.get("api/caches")
    now = device_now_ms()
    snap = {"now": now, "prep": prep_state, "subscribe": subscribe, "notices": notices.get("items") or [],
            "downloads": downloads.get("downloads") if downloads.get("ok") else None,
            "supervisorHold": downloads.get("deviceHold"), "btWaiting": cache_list.get("btWaiting", 0),
            "cacheTitles": {g["id"]: g.get("title", "") for g in cache_list.get("groups") or []}}
    snap["titles"] = titles_of(snap)
    return snap


def titles_of(snap):
    """Work names (api/debug/prep has none): from the download list, the notices about one work, the selection queue"""
    titles = dict(snap.get("cacheTitles") or {})
    for n in snap["notices"]:
        if n.get("coverSubject") and n.get("summary") and n.get("kind") in (ATTENTION, NEW_EPISODE):
            titles.setdefault(n["coverSubject"], n["summary"])
    selection = snap["prep"].get("selection") or {}
    for it in (selection.get("current") or []) + (selection.get("queued") or []):
        if it.get("title"):
            titles.setdefault(it["subject"], it["title"])
    return titles


class Finding:
    def __init__(self, rule, level, subject, title, episode, text):
        self.rule, self.level, self.subject, self.title, self.episode, self.text = rule, level, subject, title, episode, text

    @property
    def key(self):
        return f"{self.rule}:{self.subject}:{self.episode or ''}"

    def line(self):
        where = f"{self.subject} {self.title[:16]}" + (f" ep {self.episode}" if self.episode else "")
        return f"[{self.level}] {self.rule} {where}: {self.text}"


# ---------------------------------------------------------------- reading a look

def subjects_of(snap):
    return snap["prep"].get("subjects") or []


def entry_of(snap, subject_id):
    """The work in api/debug/subscribe: autoDownload, finished, episodes (records), subscribedAtMillis, newEpisodeMark, newsAt"""
    return ((snap["subscribe"].get("subjects")) or {}).get(str(subject_id)) or {}


def episodes_of(s):
    return s.get("episodes") or []


def record(s, e):
    """The episode's R6 record (WANT / REPLACE / SKIP / DELIVERED), None when it has none"""
    return ((s.get("records") or {}).get(str(e["episode"])) or {}).get("state")


def in_use(s):
    """The version in use (R4): pinned for PINNED, auto for AUTO; None while there is none"""
    return s.get("pinned") if s.get("mode") == "PINNED" else s.get("auto")


def decided(s):
    return bool(s.get("auto") or s.get("pinned") or s.get("miss"))


def downloading(s):
    """R5: the work's download switch is on"""
    return bool((s.get("download") or {}).get("on"))


def version_keys(s):
    return (s.get("mode"), (s.get("auto") or {}).get("key"), (s.get("pinned") or {}).get("key"), (s.get("miss") or {}).get("at"))


def sub_copies(snap, subject_id=None, episode_id=None):
    """The download supervisor's subscription copies (owner subscription), of one work / episode when given; [] when not loaded"""
    out = []
    for c in snap.get("downloads") or []:
        if (c.get("owner") or {}).get("kind") != "subscription":
            continue
        if subject_id is not None and c.get("subjectId") != subject_id:
            continue
        if episode_id is not None and c.get("episodeId") != episode_id:
            continue
        out.append(c)
    return out


def live(c):
    """A copy that is there and running (not finished, not gone)"""
    return not c.get("finished") and c.get("presence") in ("PRESENT", "PENDING")


def selection_ids(snap):
    selection = snap["prep"].get("selection") or {}
    return [it["subject"] for it in (selection.get("current") or []) + (selection.get("queued") or [])]


def waiting_for_version(snap):
    """Aired works with nothing decided (no auto, no pinned, no miss): they wait for version selection (J3.2)"""
    return [s for s in subjects_of(snap) if not decided(s) and any(e["stage"] == "NO_VERSION" for e in episodes_of(s))]


def problems(s):
    """J7.2 episodes of the work: its one attention notice (N3, subscription.attention:<subject>) lists them"""
    return [e for e in episodes_of(s) if e["stage"] == "PROBLEM"]


def lasting_since(history, test):
    """The earliest look of the run of looks up to now in which test(look) holds; None when it does not hold now"""
    since = None
    for h in reversed(history):
        if not test(h):
            break
        since = h["now"]
    return since


def episode_in(snap, subject_id, episode_id):
    s = next((x for x in subjects_of(snap) if x["subject"] == subject_id), None)
    e = next((x for x in episodes_of(s) if x["episode"] == episode_id), None) if s else None
    return s, e


# ---------------------------------------------------------------- one look (S*)

def check(snap, history=None):
    """Rules on one look (S*); with the earlier looks of `watch` ([history], oldest first, the last one is [snap]) they also judge
    how long a state has lasted where the look itself does not say"""
    history = history or [snap]
    watching = len(history) > 1
    now, p, sub = snap["now"], snap["prep"], snap["subscribe"]
    out = []
    titles = snap.get("titles") or {}

    def add(rule, level, subject, episode, text):
        out.append(Finding(rule, level, subject, titles.get(subject, ""), episode, text))

    def lasting(test):
        return lasting_since(history, test) if watching else None

    enabled = sub.get("enabled", True)
    busy = p.get("busy")
    hold = p.get("deviceHold")
    unreachable = bool(p.get("unreachableSince")) and now - p["unreachableSince"] >= UNREACHABLE_FOR
    notice_keys = {n["key"] for n in snap["notices"]}
    attention_keys = {k for k in notice_keys if k.startswith(ATTENTION + ":")}
    paused_keys = {k for k in notice_keys if k.startswith(PAUSED)}
    subjects = subjects_of(snap)
    by_id = {s["subject"]: s for s in subjects}
    selection = p.get("selection") or {}
    queue = selection_ids(snap)
    queue_items = {it["subject"]: it for it in (selection.get("current") or []) + (selection.get("queued") or [])}
    selecting = any(b.get("done", 0) < b.get("total", 0) for b in (selection.get("batches") or {}).values())
    loaded = snap.get("downloads") is not None

    # S15 (P1): the background loop is alive
    next_wake = p.get("nextWake")
    if enabled and subjects and next_wake and now - next_wake > LOOP_LATE and (p.get("lastRoundAt") or 0) < next_wake:
        background = p.get("background", True)
        add("S15", "bug" if background else "warn", 0, None,
            f"round due {ago(now, next_wake)}, last round {ago(now, p.get('lastRoundAt'))}: the loop has stopped"
            + ("" if background else " (background work is not allowed: rounds run only while the app is open)"))

    # S1 (R4, J3.2, R9): an aired work has a version in use or a miss; one without is in the selection queue, which runs one work at a time
    if enabled:
        for s in waiting_for_version(snap):
            sid = s["subject"]
            if sid not in queue_items:
                add("S1", "warn" if busy else "bug", sid, None, "aired, no version and no miss, and not in the selection queue: nothing will pick one")
                continue
            place = queue.index(sid) + 1
            allowed = HOUR + (place - 1) * PER_SELECTION
            subscribed_at = entry_of(snap, sid).get("subscribedAtMillis") or now
            seen = lasting(lambda h, sid=sid: sid in {x["subject"] for x in waiting_for_version(h)})
            since = max(subscribed_at, seen or 0)
            if now - since > allowed + SLACK:
                retry = queue_items[sid].get("retryAt") or 0
                level = "bug" if watching and not (retry > now or unreachable or selection.get("paused")) else "warn"
                why = (f"; nothing answered, retry {ago(now, retry)}" if retry else "") + ("; the queue is paused" if selection.get("paused") else "")
                add("S1", level, sid, None, f"no version and no miss {span(now - since)} after {'it was first seen waiting' if seen and seen > subscribed_at else 'subscribing'}"
                    f" (place {place} of {len(queue)} in the queue, {span(allowed)} allowed){why}")

    # S2 (N3, N6): every attention notice has a J7.2 episode; the pause notice has a hold; nothing while switched off
    expected = {f"{ATTENTION}:{s['subject']}" for s in subjects if problems(s)}
    if not enabled:
        if attention_keys or paused_keys:
            add("S2", "bug", 0, None, "subscriptions are switched off but attention or pause notices are listed")
    else:
        for key in sorted(attention_keys - expected):
            parts = key.split(":")
            sid = int(parts[1]) if len(parts) > 1 and parts[1].isdigit() else 0
            add("S2", "bug", sid, None, f"notice {key} but no episode of the work is in 「出了问题」 (J7.2)")
        held = any(e["stage"] == "HELD" for s in subjects for e in episodes_of(s))
        long_hold = hold and now - (p.get("deviceHoldSince") or now) > SLACK
        if (long_hold or unreachable) and held and not paused_keys:
            what = f"downloads held ({hold}) since {ago(now, p.get('deviceHoldSince'))}" if long_hold else f"no source answered since {ago(now, p.get('unreachableSince'))}"
            add("S2", "bug", 0, None, f"{what} with episodes waiting (J7.4) but no 「自动下载已暂停」 notice (N6)")
        if paused_keys and not hold and not unreachable:
            add("S2", "warn", 0, None, f"{', '.join(sorted(paused_keys))} listed with no hold and no unreachable sources: only a storage location that cannot be used explains it")

        # S3 (N3): every work with a J7.2 episode has its notice, works that do not download included
        for key in sorted(expected - attention_keys):
            sid = int(key.split(":")[1])
            sorts = ", ".join(f"{e['sort']} {(e.get('problem') or {}).get('kind', '?')}" for e in problems(by_id[sid]))
            add("S3", "bug", sid, None, f"episodes in 「出了问题」 ({sorts}) but no notice {key} (hidden NSFW works have none)")

    # S5 (E3, R7, N1, E4, N2): works in 「已查到版本」 have a version and the notice; works without a version have 「暂无可用版本」
    if enabled:
        news = {int(k): v.get("newsAt") for k, v in ((sub.get("subjects")) or {}).items() if v.get("newsAt")}
        for sid in sorted(news):
            if sid in by_id and not in_use(by_id[sid]):
                add("S5", "bug", sid, None, "in 「已查到版本」 (not seen, R7) but no version in use (R4)")
        if news and REVIEW not in notice_keys:
            add("S5", "warn" if selecting else "bug", 0, None,
                f"{len(news)} works not seen in 「已查到版本」 but no 「N 部作品已有版本」 notice"
                + (" (a selection batch is running: the notice waits for it)" if selecting else " (hidden NSFW works have none)"))
        if not news and REVIEW in notice_keys:
            add("S5", "bug", 0, None, "「N 部作品已有版本」 is listed but no work is unseen in 「已查到版本」")
        missing = [s for s in subjects if s.get("miss") and not in_use(s)]
        if missing and MISSING not in notice_keys:
            add("S5", "warn", 0, None, f"{len(missing)} works without a version ({', '.join(str(s['subject']) for s in missing)}) but no 「暂无可用版本」 notice"
                " (fine within two days of the premiere when the miss is `waiting`, and for hidden NSFW works)")
        if MISSING in notice_keys and not missing:
            add("S5", "bug", 0, None, "「暂无可用版本」 is listed but every work has a version")

    for s in subjects:
        sid = s["subject"]
        eps = episodes_of(s)
        on = downloading(s)

        # S4 (J5.1, J5.2, J6.2–J6.5, R6.8): a problem episode of a downloading work that the app picked is searched for in every source
        # within a round; one you picked (J6.4) is not
        for e in problems(s):
            pr = e.get("problem") or {}
            search, since = pr.get("search"), pr.get("since") or now
            if pr.get("userPicked"):
                if search in ("LOOKING", "FOUND"):
                    add("S4", "bug", sid, e["sort"], f"your own pick failed (J6.4) but the app searches elsewhere ({search})")
                continue
            if on and search == "NOT_SEARCHED" and not busy and not hold and now - since > ROUND + SLACK:
                add("S4", "bug", sid, e["sort"], f"{pr.get('kind')} since {ago(now, since)} on a downloading work and not searched for elsewhere (J5.1 / J6.2)")
            if search == "FOUND" and not e.get("download") and not busy and not hold:
                found = lasting(lambda h, sid=sid, eid=e["episode"]: (((episode_in(h, sid, eid)[1] or {}).get("problem") or {}).get("search") == "FOUND"
                                                                       and not (episode_in(h, sid, eid)[1] or {}).get("download")))
                if found and now - found > ROUND + SLACK:
                    add("S4", "bug", sid, e["sort"], f"a release found elsewhere {ago(now, found)} is still not downloading (E6, J5.1)")
            if not on and search in ("LOOKING", "FOUND"):
                # J5.2 断更不另找; J6.3 / J6.5 挑不到才提醒, 提醒时不另找 (还在替你挑的不是问题)
                add("S4", "bug", sid, e["sort"], f"{pr.get('kind')} on a work that does not download, but in 「出了问题」 with a search ({search}):"
                    " J5.2 does not search, and J6.5 reminds only once nothing else can be picked")

        for e in eps:
            stage, sort, eid = e["stage"], e["sort"], e["episode"]
            rec = record(s, e)
            d = e.get("download")
            copies = sub_copies(snap, sid, eid)
            # S6 (E7, J2.3, R6.2, D5): a finished copy here (anyone's) makes a WANT / SKIP episode delivered within a round
            finished_copy = any(c.get("finished") and c.get("readable", True) for c in e.get("copies") or [])
            if finished_copy and rec in ("WANT", "SKIP"):
                since = lasting(lambda h, sid=sid, eid=eid, rec=rec: (lambda pair: pair[1] is not None and record(pair[0], pair[1]) == rec
                                                                       and any(c.get("finished") for c in pair[1].get("copies") or []))(episode_in(h, sid, eid)))
                level = "bug" if since and now - since > ROUND + SLACK else "warn"
                add("S6", level, sid, sort, f"record {rec} with a finished copy here (stage {stage}), not yet delivered (E7)"
                    + (f" for {span(now - since)}" if since else ""))
            # S11 (D2, D3, J2.1, J2.2): a skipped or delivered episode keeps no running subscription copy (the download side stops and deletes it)
            if rec in NOT_DOWNLOADING and loaded:
                running = [c for c in copies if live(c)]
                if running:
                    since = lasting(lambda h, sid=sid, eid=eid: any(live(c) for c in sub_copies(h, sid, eid)))
                    level = "bug" if since and now - since > 3 * ROUND else "warn"
                    add("S11", level, sid, sort, f"record {rec} but the subscription's unfinished copy is still there "
                        f"({running[0].get('presence')} {(running[0].get('progress') or 0) * 100:.0f}%)" + (f" for {span(now - since)}" if since else ""))
            # S16 (R6.1, J2.4, J2.5, J7.8): an episode the subscription wants is not shown as one it does not download
            if stage == "AVAILABLE" and (rec in ("WANT", "REPLACE") or e.get("wanted")):
                add("S16", "bug", sid, sort, f"record {rec or '-'}{' wanted (J2)' if e.get('wanted') else ''} but stage AVAILABLE (J7.8: not downloaded)")
            if rec in ("WANT", "REPLACE") and stage == "WAITING" and watching:
                since = lasting(lambda h, sid=sid, eid=eid: (lambda pair: pair[1] is not None and pair[1]["stage"] == "WAITING"
                                                             and record(pair[0], pair[1]) in ("WANT", "REPLACE"))(episode_in(h, sid, eid)))
                if since and now - since > 2 * HOUR and not hold:
                    add("S16", "warn", sid, sort, f"record {rec} waiting on the version for {span(now - since)}: an aired episode the version lacks is picked from every source (J2.4)")
            # S6 (D1): what the coordinator says the subscription's copy is, the supervisor lists
            if d and not d.get("finished") and loaded and not any(c.get("mediaId") == d.get("media") and c.get("presence") != "GONE" for c in copies):
                add("S6", "bug", sid, sort, f"stage {stage}: the coordinator follows copy {d.get('media', '')[:30]}, the download supervisor has none")
            # S7 (D6, E8, J6): a problem the supervisor reported on the subscription's current copy is acted on within a round
            for c in copies:
                problem = c.get("problem")
                if not problem or not live(c) or not d or d.get("media") != c.get("mediaId") or stage == "PROBLEM" or busy:
                    continue
                kind = problem.get("kind")
                threshold = {"NO_TORRENT_INFO": NO_INFO_AFTER, "FAILED": 0}.get(kind)
                reported = (problem.get("since") or now) + threshold if threshold is not None else None
                seen = lasting(lambda h, sid=sid, eid=eid, media=c.get("mediaId"): any(x.get("problem") and x.get("mediaId") == media for x in sub_copies(h, sid, eid)))
                start = max(x for x in (reported, seen) if x) if (reported or seen) else None
                if start and now - start > ROUND + SLACK:
                    add("S7", "bug", sid, sort, f"the supervisor reports {kind} since {ago(now, problem.get('since'))} on the subscription's copy, still stage {stage}:"
                        f" neither replaced (J6.1) nor reported (J6.2–J6.5)")
                else:
                    add("S7", "warn", sid, sort, f"the supervisor reports {kind} since {ago(now, problem.get('since'))}; the next round should act on it")
            # S8 (J3.1): an episode followed along its version is looked at when due
            due, look_hold = e.get("due"), e.get("hold") or {}
            if enabled and not busy and due and now - due > SLACK and look_hold.get("kind") != "busy":
                if look_hold.get("until"):
                    if now - look_hold["until"] > SLACK:
                        add("S8", "bug", sid, sort, f"look due {ago(now, due)}, held ({look_hold['kind']}) until {ago(now, look_hold['until'])}: the hold should be over")
                else:
                    add("S8", "warn" if unreachable else "bug", sid, sort, f"look due {ago(now, due)} has not happened"
                        + (" (no source has answered for an hour: looks fail)" if unreachable else ""))
            # S12 (J6, P3): judged without torrent info while the copy has bytes
            pr = e.get("problem") or {}
            if stage == "PROBLEM" and pr.get("why") == "NO_INFO" and d and (d.get("progress") or 0) > 0:
                add("S12", "bug", sid, sort, f"failed for no torrent info, but the copy has {(d.get('progress') or 0) * 100:.0f}%")
            # S13 (R6.5): a release marked dead here finished another episode of this work (a pack judged during a BT-wide stall)
            dead = set(e.get("dead") or [])
            if dead and stage != "DOWNLOADED":
                other = next((o for o in eps if o is not e and (o.get("download") or {}).get("finished") and o["download"].get("media") in dead), None)
                if other:
                    add("S13", "bug", sid, sort, f"a release marked dead here finished episode {other['sort']} of this work")

        # S14 (N4, §11.1): a caught-up work whose tracked episodes are watchable has its 「第 N 集已更新」 notice, unless watched
        if enabled:
            def watchable(e):
                # T13: a work that downloads has it once delivered here; otherwise once out on the version in use
                return e["stage"] == "DOWNLOADED" if on else bool(e.get("availableAt")) or e["stage"] == "AVAILABLE"
            ready = [e for e in eps if e.get("tracked") and watchable(e)]
            outside = [e for e in eps if not e.get("tracked") and e["stage"] == "AVAILABLE"]
            if ready and not outside and f"{NEW_EPISODE}:{sid}" not in notice_keys:
                add("S14", "warn", sid, ready[0]["sort"],
                    f"episodes {', '.join(e['sort'] for e in ready)} of the tracked batch are watchable ({ready[0]['stage']}) but there is no 「已更新」 notice"
                    " (fine when watched, aired before subscribing, or a hidden NSFW work)")

    # S6 (D4): no running subscription copy belongs to a subscription that is gone (unsubscribed, or subscribed again since)
    if loaded:
        live_subs = {s["subject"]: entry_of(snap, s["subject"]).get("subscribedAtMillis") for s in subjects}
        for c in sub_copies(snap):
            owner = c.get("owner") or {}
            if live(c) and live_subs.get(owner.get("subjectId")) != owner.get("subscribedAt"):
                since = lasting(lambda h, cid=c.get("cacheId"): any(x.get("cacheId") == cid and live(x) for x in sub_copies(h)))
                level = "bug" if since and now - since > 3 * ROUND else "warn"
                add("S6", level, owner.get("subjectId") or 0, c.get("episodeId"),
                    f"a running copy of a subscription that is gone (subscribed at {owner.get('subscribedAt')}) is not withdrawn (D4)")
    return out


# ---------------------------------------------------------------- between looks (W*)

def episodes_by_key(snap):
    return {(s["subject"], e["episode"]): (s, e) for s in subjects_of(snap) for e in episodes_of(s)}


def progress_mark(c):
    return c.get("progress"), c.get("totalBytes")


def transitions(history):
    """Rules between looks (W*); history = looks oldest first, the last one is now"""
    if len(history) < 2:
        return []
    now_snap, prev = history[-1], history[-2]
    now, p, sub = now_snap["now"], now_snap["prep"], now_snap["subscribe"]
    titles = now_snap.get("titles") or {}
    out = []

    def add(rule, level, subject, episode, text):
        out.append(Finding(rule, level, subject, titles.get(subject, ""), episode, text))

    enabled = sub.get("enabled", True)
    cur_eps, prev_eps = episodes_by_key(now_snap), episodes_by_key(prev)
    cur_subjects = {s["subject"]: s for s in subjects_of(now_snap)}
    prev_subjects = {s["subject"]: s for s in subjects_of(prev)}
    cur_keys = {n["key"] for n in now_snap["notices"]}
    blocked = p.get("busy") or p.get("deviceHold")

    # W1 (N3): an attention notice that goes away leaves its episodes watchable, downloading, held or settled, or the version changed by the user
    for n in prev["notices"]:
        k = n["key"]
        if not k.startswith(ATTENTION + ":") or k in cur_keys or not enabled:
            continue
        parts = k.split(":")
        if len(parts) < 2 or not parts[1].isdigit():
            continue
        sid = int(parts[1])
        s, before = cur_subjects.get(sid), prev_subjects.get(sid)
        if not s or not before or version_keys(s) != version_keys(before):
            continue
        left = []
        for e in episodes_of(s):
            was = (prev_eps.get((sid, e["episode"])) or (None, {}))[1]
            if was and was.get("stage") == "PROBLEM" and e["stage"] not in AFTER_PROBLEM | {"PROBLEM"}:
                left.append(e)
        if left:
            add("W1", "bug", sid, None, f"notice {k} went away, but episodes {', '.join(e['sort'] + ' ' + e['stage'] for e in left)} are neither watchable nor downloading")

    # W2 (J6.1, J6.5): a release marked dead leads within two rounds to another download or to the episode in 「出了问题」
    for key, (s, e) in cur_eps.items():
        if e["stage"] in SETTLED | {"PROBLEM", "HELD"} or e.get("download") or blocked:
            continue
        replaced_at, keys_then = None, None
        for i in range(len(history) - 1, 0, -1):
            later, earlier = episodes_by_key(history[i]).get(key), episodes_by_key(history[i - 1]).get(key)
            if later and earlier and len(later[1].get("dead") or []) > len(earlier[1].get("dead") or []):
                replaced_at, keys_then = history[i]["now"], version_keys(later[0])
                break
        if replaced_at and now - replaced_at > 2 * ROUND + SLACK and version_keys(s) == keys_then:
            add("W2", "bug", s["subject"], e["sort"], f"a release was marked dead {ago(now, replaced_at)} and since then: {e['stage']}, no download, no problem reported")

    # W3 (D6, P3): a subscription copy that does not move gets a problem from the supervisor after its limit (not while waiting for
    # torrent info or space; the supervisor leaves out the time BT was not connected, so a stall here with BT down is a warning)
    bt_down = bool(now_snap.get("btWaiting"))
    for c in sub_copies(now_snap):
        if not live(c) or c.get("presence") != "PRESENT" or c.get("problem") or c.get("pausedForSpace") or c.get("awaitingTorrentInfo") or blocked:
            continue
        mark, since = progress_mark(c), now
        for old in reversed(history[:-1]):
            same = next((x for x in sub_copies(old) if x.get("cacheId") == c.get("cacheId")), None)
            if not same or progress_mark(same) != mark:
                break
            since = old["now"]
        bt = "torrent" in (c.get("slot") or "").lower() or c.get("awaitingTorrentInfo") is not None and "magnet" in (c.get("mediaId") or "")
        limit = STALL_BT if bt else STALL_OTHER
        if now - since > limit + SLACK:
            add("W3", "warn" if bt_down else "bug", c.get("subjectId") or 0, c.get("episodeId"),
                f"no progress for {span(now - since)} and the supervisor reports no problem (limit {span(limit)}; a longer BT limit in the settings moves it)")

    # W4 (P3): BT as a whole stands still (the app's BT engine, not the releases); judging releases meanwhile is wrong
    def bt_marks(h):
        return {c["cacheId"]: progress_mark(c) for c in sub_copies(h) if live(c) and not c.get("pausedForSpace") and "magnet" in (c.get("mediaId") or "").lower()}
    window = [h for h in history if now - h["now"] <= 45 * MIN]
    if len(window) >= 3 and now - window[0]["now"] >= 30 * MIN:
        first, last = bt_marks(window[0]), bt_marks(window[-1])
        common = set(first) & set(last)
        if len(common) >= 2 and all(first[k] == last[k] for k in common):
            judged = [e["sort"] for (s, e) in cur_eps.values() if e["stage"] == "PROBLEM" and (e.get("problem") or {}).get("why") in ("NO_INFO", "STUCK")]
            add("W4", "bug" if judged else "warn", 0, None, f"no BT download moved in {span(now - window[0]['now'])} ({len(common)} running)"
                + (f"; meanwhile judged no info / stalled: {', '.join(judged)}" if judged else ""))

    # W5 (D1): an episode in 「下载中」 has its copy created within 30 minutes while there is room (同时下载 counts slots: one torrent is one)
    limit = max(1, sub.get("maxActiveDownloads") or 2)
    slots = {c.get("slot") for c in sub_copies(now_snap) if live(c)}
    for key, (s, e) in cur_eps.items():
        if e["stage"] != "DOWNLOADING" or e.get("download") or blocked or len(slots) >= limit:
            continue
        since = lasting_since(history, lambda h, key=key: (lambda pair: bool(pair) and pair[1]["stage"] == "DOWNLOADING" and not pair[1].get("download"))(episodes_by_key(h).get(key)))
        if since and now - since > 30 * MIN:
            add("W5", "bug", s["subject"], e["sort"], f"「下载中」 for {span(now - since)} without a copy while {len(slots)}/{limit} slots are used")

    # W6 (P1): rounds keep coming
    last_round = p.get("lastRoundAt") or 0
    if enabled and subjects_of(now_snap) and now - last_round > 45 * MIN and now - history[0]["now"] > 45 * MIN:
        add("W6", "bug" if p.get("background", True) else "warn", 0, None, f"no background round for {ago(now, last_round)}"
            + ("" if p.get("background", True) else " (background work is not allowed)"))

    # W7 (J3.2, R9): works waiting for a version get one (one at a time, no hourly or daily count)
    window = [h for h in history if now - h["now"] <= 70 * MIN]
    selection = p.get("selection") or {}
    if enabled and not p.get("busy") and not selection.get("paused") and len(window) >= 3 and now - window[0]["now"] >= 60 * MIN:
        waiting_all = set.intersection(*({s["subject"] for s in waiting_for_version(h)} for h in window))
        if waiting_all:
            def marks(h):
                sel = h["prep"].get("selection") or {}
                return (tuple(selection_ids(h)), tuple(sorted((k, b.get("done")) for k, b in (sel.get("batches") or {}).items())),
                        tuple(sorted((s["subject"], version_keys(s)) for s in subjects_of(h))))
            if marks(window[0]) == marks(window[-1]):
                names = ", ".join(f"{titles.get(sid, '')[:10]}({sid})" for sid in sorted(waiting_all))
                add("W7", "bug", 0, None, f"no version selected in {span(now - window[0]['now'])} while {len(waiting_all)} works wait: {names}")

    # W8 (rule 8, J1.2–J1.4): the version in use of a work already seen in 「已查到版本」 changes only when the user changes it
    for sid, s in cur_subjects.items():
        before = prev_subjects.get(sid)
        if not before or not in_use(before) or not in_use(s):
            continue
        if in_use(before).get("key") != in_use(s).get("key") and s.get("mode") == before.get("mode") == "AUTO":
            seen_before = not entry_of(prev, sid).get("newsAt")
            if seen_before and not entry_of(now_snap, sid).get("newsAt"):
                add("W8", "bug", sid, None, f"the automatic version changed by itself on a seen work: 「{in_use(before).get('label', '')[:30]}」 → 「{in_use(s).get('label', '')[:30]}」"
                    " (fine only if the user switched it back to automatic)")
    return out


# ---------------------------------------------------------------- output

def print_findings(findings, now):
    stamp = datetime.fromtimestamp(now / 1000).strftime("%m-%d %H:%M")
    bugs = [f for f in findings if f.level == "bug"]
    print(f"{stamp}  {len(bugs)} broken, {len(findings) - len(bugs)} to watch")
    for f in sorted(findings, key=lambda f: (f.level != "bug", f.rule, f.subject)):
        print("  " + f.line())


def summary_line(snap):
    p = snap["prep"]
    subjects = subjects_of(snap)
    stages, modes, records = {}, {}, {}
    for s in subjects:
        mode = s.get("mode", "?") if decided(s) else "undecided"
        modes[mode] = modes.get(mode, 0) + 1
        for e in episodes_of(s):
            stages[e["stage"]] = stages.get(e["stage"], 0) + 1
        for r in (s.get("records") or {}).values():
            if r.get("state"):
                records[r["state"]] = records.get(r["state"], 0) + 1
    on = sum(1 for s in subjects if downloading(s))
    extra = [f"hold {p['deviceHold']}"] if p.get("deviceHold") else []
    if p.get("busy"):
        extra.append(f"busy: {p['busy']}")
    queued = len(selection_ids(snap))
    if queued:
        extra.append(f"{queued} in the selection queue")
    if snap.get("downloads") is None:
        extra.append("download list not loaded")
    return (f"{len(subjects)} subscribed works ({', '.join(f'{k} {v}' for k, v in sorted(modes.items()))}; {on} downloading), "
            f"{sum(stages.values())} episodes: " + ", ".join(f"{k} {v}" for k, v in sorted(stages.items()))
            + f"; records: {', '.join(f'{k} {v}' for k, v in sorted(records.items())) or 'none'}"
            + (f"; {', '.join(extra)}" if extra else ""))


def cmd_check(a):
    snap = snapshot()
    print(summary_line(snap))
    findings = check(snap)
    print_findings(findings, snap["now"])
    sys.exit(1 if any(f.level == "bug" for f in findings) else 0)


def cmd_watch(a):
    os.makedirs(a.out, exist_ok=True)
    history, seen = [], {}
    end = time.time() + a.hours * 3600
    log = open(os.path.join(a.out, "findings.jsonl"), "a", encoding="utf-8")
    while True:
        try:
            snap = snapshot()
        except SystemExit:
            print(datetime.now().strftime("%m-%d %H:%M"), "console did not answer (app killed or asleep); trying again next time")
            snap = None
        if snap:
            history.append(snap)
            history = [h for h in history if snap["now"] - h["now"] <= 6 * HOUR]
            json.dump(snap, open(os.path.join(a.out, f"snap-{snap['now']}.json"), "w", encoding="utf-8"), ensure_ascii=False)
            findings = check(snap, history) + transitions(history)
            print(summary_line(snap))
            print_findings(findings, snap["now"])
            for f in findings:
                first = seen.setdefault(f.key, {"first": snap["now"], "finding": f})
                first["last"], first["finding"] = snap["now"], f
                log.write(json.dumps({"at": snap["now"], "key": f.key, "rule": f.rule, "level": f.level, "text": f.line()}, ensure_ascii=False) + "\n")
            log.flush()
            write_report(a.out, seen, history)
        sys.stdout.flush()
        if time.time() + a.every * 60 > end:
            break
        time.sleep(a.every * 60)


def write_report(out, seen, history):
    lines = [f"# Subscription audit {datetime.fromtimestamp(history[0]['now'] / 1000):%m-%d %H:%M} – {datetime.fromtimestamp(history[-1]['now'] / 1000):%m-%d %H:%M}",
             "", summary_line(history[-1]), ""]
    for level in ("bug", "warn"):
        rows = [v for v in seen.values() if v["finding"].level == level]
        lines.append(f"## {'Broken' if level == 'bug' else 'To watch'} ({len(rows)})")
        for v in sorted(rows, key=lambda v: (v["finding"].rule, v["first"])):
            when = f"{datetime.fromtimestamp(v['first'] / 1000):%m-%d %H:%M} – {datetime.fromtimestamp(v['last'] / 1000):%H:%M}"
            lines.append(f"- {when} {v['finding'].line()}")
        lines.append("")
    open(os.path.join(out, "report.md"), "w", encoding="utf-8").write("\n".join(lines))


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("check", help="one look now")
    s.set_defaults(func=cmd_check)
    s = sub.add_parser("watch", help="look every N minutes for some hours, judge the changes too, keep a report")
    s.add_argument("--hours", type=float, default=10)
    s.add_argument("--every", type=float, default=10, help="minutes between looks")
    s.add_argument("--out", required=True, help="folder for the looks and report.md")
    s.set_defaults(func=cmd_watch)
    a = p.parse_args()
    a.func(a)


if __name__ == "__main__":
    main()
