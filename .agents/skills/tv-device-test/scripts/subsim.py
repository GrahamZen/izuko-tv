#!/usr/bin/env python3
"""Simulated airing on a real TV: weeks of subscription updates in about an hour. The checklist that uses it: ../subscription-regression.md

    uv run --no-project python -I subsim.py run --out <dir> [--apk <debug apk>] [--groups air,sites,user,kill,bt,wan,wifi,boot,notice,aired,airedswitch] [--only new,wan:]
    uv run --no-project python -I subsim.py list [--groups ...]          the shows and what each must end up as, without a device
    uv run --no-project python -I subsim.py restore --out <dir>          undo the changes on the device after an interrupted run

The app's requests go to a fake server on this computer (debug switch `dev.fakeServer`, subsim_server.py), which passes everything on
except what a scenario makes up: premiere dates, episode lists, air times, what the torrent sites list and when, which site is down.
The account is made up too, so nothing is written to Bangumi. Torrents are real ones, seeded from this computer over `adb reverse`.

Run it on a package of its own (default debug3): it drops every subscription of that package. It starts a user profile `subsim`, force-stops
the app, turns Wi-Fi off for a few minutes (group wifi) and restarts the TV (group boot), and needs the screen for a minute at the
start and the end to switch profiles. Ask the user first; with the release app and other debug packages running in the background the
system keeps killing the one under test.

Every show has an expected end state, checked until its deadline; the result table and the app's log go to <dir>. Exit code 1 when one
does not hold.
"""
import argparse
import datetime as dt
import json
import os
import re
import sqlite3
import subprocess
import sys
import threading
import time
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ACTIVITY, SERVICE = "me.him188.ani.android.activity.MainActivity", "me.him188.ani.android.tv.RemoteKeepAliveService"
PREFS = "shared_prefs/tv_remote_search_input.xml"
COORDINATOR = "files/subscription_coordinator.json"
GROUPS = ["air", "sites", "user", "kill", "bt", "wan", "wifi", "boot", "notice", "aired", "airedswitch"]
# The TV always uses 8899 (fake server) and 6999 (seeds); on this computer they can be moved (SUBSIM_PORT, SUBSIM_SEED_PORT) to run two TVs at once
PORTS = {"8899": os.environ.get("SUBSIM_PORT", "8899"), "6999": os.environ.get("SUBSIM_SEED_PORT", "6999")}
# One run each: the app asks a site at most 30 times an hour, and more shows than this airing within the hour use that up
PARTS = [["air", "sites"], ["user"], ["kill"], ["bt"], ["wan", "wifi", "boot"], ["notice"], ["aired"], ["airedswitch"]]
sys.stdout.reconfigure(encoding="utf-8", line_buffering=True)
os.environ["MSYS_NO_PATHCONV"] = "1"


def say(*a):
    print(time.strftime("%H:%M:%S"), *a)


# ---------------------------------------------------------------- scenarios

class Plan:
    """The shows of one run. Minutes count from the start of the run; an episode is looked for at its air time plus the show's own offset."""

    def __init__(self, t0, salt, groups, only=()):
        self.t0, self.salt, self.shows, self.events, self.releases = t0, salt, [], [], []
        self.pool = json.load(open(os.path.join(HERE, "subsim_pool.json"), encoding="utf-8"))
        self.world = {"t0": self.at(0), "quiet": True, "bt_local": True, "subjects": {}, "faults": []}
        self.user = {"collections": {}, "watched": {}}
        self.end = 0
        cursor = 12
        for group in groups:
            cursor = getattr(self, "group_" + group)(cursor)
        if only:
            self.shows = [s for s in self.shows if any(s["key"].startswith(x) for x in only)]  # an event does what it does to the shows left
        self.end = max([s["by"] for s in self.shows] + [cursor])

    def at(self, minute):
        return (self.t0 + dt.timedelta(seconds=round(minute * 60))).strftime("%Y-%m-%d %H:%M:%S")

    def offset(self, subject):
        v = (subject * 31 + self.salt) & 0xFFFFFFFF
        return abs(v - 2 ** 32 if v >= 2 ** 31 else v) % 30

    def show(self, key, rows, what, by, expect, ep=5, look=None, air=None, sites=None, ani=False, released=None, download=True, lag=None, **subject):
        """Episode [ep] airs at [air], or so that the TV looks for it at [look]; by [by] it must match [expect] (see check)"""
        fits = [p for p in self.pool if look is None or self.offset(p["id"]) <= max(look - 1, 0)] or self.pool
        p = fits[0] if look is None else max(fits, key=lambda x: self.offset(x["id"]) <= 20)
        self.pool.remove(p)
        air = air if air is not None else look - self.offset(p["id"])
        n = str(p["id"])
        self.world["subjects"][n] = {"name": p["cn"], "name_ja": p["ja"], "mikan": 99700 + len(self.shows), "begin": self.at(air - (ep - 1) * 10080), **subject}
        s = dict(p, key=key, rows=rows, what=what, ep=ep, ep_id=p["eps"][ep - 1], air=air, look=air + self.offset(p["id"]), by=by, expect=expect, finish=subject.get("episodes_listed") == ep - 1,
                 download=download, lag=lag)
        self.shows.append(s)
        self.user["collections"][n] = {"type": 3 if ep > 1 else 1, "updatedAt": int(time.time())}
        if ep > 1:
            self.user["watched"][n] = p["eps"][:ep - 1]
            last = released or ep - 1  # the newest episode anybody has released before the run
            self.release(s, last, air - 10080 * (ep - last) + 10, sites=sites)
            if ani:
                self.release(s, ep - 1, air - 10080 + 8, group="ANi")
        return s

    def release(self, s, ep, at, group="LoliHouse", v="", sites=None, **kw):
        safe = re.sub(r"[^\w]", "", s["ja"])
        if group == "ANi":
            title, file = f"[ANi] {s['cn']} - {ep:02d} [1080P][Baha][WEB-DL][AAC AVC][CHT][MP4]", f"[ANi] {safe} - {ep:02d} [1080P][Baha][WEB-DL][AAC AVC][CHT].mp4"
        elif group == "LowRes":  # outside every version preference
            title, file = f"[LowRes] {s['cn']} - {ep:02d} [480P][简体][MP4]", f"[LowRes] {safe} - {ep:02d} [480P].mp4"
        else:
            title, file = f"[LoliHouse] {s['cn']} / {s['ja']} - {ep:02d}{v} [WebRip 1080p HEVC-10bit AAC][简繁内封字幕]", f"[LoliHouse] {safe} - {ep:02d}{v} [WebRip 1080p HEVC-10bit AAC ASSx2].mkv"
        self.releases.append({"subject": str(s["id"]), "title": title, "file": file, "at": self.at(at), "sites": sites or ["mikan", "garden", "dmhy"], **kw})

    def fault(self, host, start, until, mode, path="", **kw):
        self.world["faults"].append({"host": host, "path": path, "from": self.at(start), "until": self.at(until), "mode": mode, **kw})

    def event(self, minute, name, **kw):
        self.events.append(dict(minute=minute, name=name, **kw))

    # ---------------------------------------------------------------- what airs

    def group_air(self, k):
        done = dict(stage="DOWNLOADED", notice=True)
        s = self.show("new-episode", "E1 E2 J3.1 A211 N4", "the next episode airs", k + 6, done, look=k); self.release(s, 5, k - 0.7)
        s = self.show("early", "J3.1 A76", "released before the scheduled air time", k + 8, done, look=k + 2); self.release(s, 5, s["air"] - 10)
        s = self.show("premiere", "J3.2 E3 A46 A96", "a show premieres with the release already there", k + 5, done, ep=1, air=k - 2); self.release(s, 1, k - 12)
        s = self.show("premiere-feed", "J3.2 A215", "released 10 minutes after the premiere: the site-wide list tells", k + 45, dict(done, within=45), ep=1, air=k - 4); self.release(s, 1, k + 6)
        self.show("slow-groups", "J1 A217", "every group is three episodes behind: a version is picked all the same", k + 3, dict(stage="WAITING", version=True), look=k, released=2)
        s = self.show("no-episodes", "E14 B16", "Bangumi lists the episodes after the premiere", k + 70, done, ep=1, air=k - 3, episodes_listed=0, stages=[{"at": self.at(k + 3), "episodes_listed": 12}]); self.release(s, 1, k)
        self.show("postponed", "T2 E1", "Bangumi moves the episode a week later before it airs", k + 72, dict(stage="NOT_AIRED"), air=k + 5, stages=[{"at": self.at(k), "shift_from": 5, "shift_days": 7}])
        s = self.show("added", "T2 A216", "one more episode listed after the last one aired, read a day ago", k + 12, dict(stage="DOWNLOADED"), look=k, episodes_listed=4, stages=[{"at": self.at(9999), "episodes_listed": 5}]); self.release(s, 5, k)  # listed by age_finished
        s = self.show("replaced-v2", "E17 J6", "the release is withdrawn for a v2 while it downloads", k + 14, dict(stage="DOWNLOADED"), look=k + 1)
        self.release(s, 5, k + 0.3, seed="12", free=self.at(k + 8), until=self.at(k + 3)); self.release(s, 5, k + 3, v="v2")
        s = self.show("bgm-down", "E12 E13", "airs while Bangumi answers 502", k + 12, done, look=k + 9); self.release(s, 5, k + 8.3); self.fault("bgm.tv", k + 5, k + 11, "502")
        return k + 14

    # ---------------------------------------------------------------- what the sites do

    def group_sites(self, k):
        done = dict(stage="DOWNLOADED", notice=True)
        self.fault("mikan", k, k + 14, "403")
        s = self.show("blocked-known", "J3.1 A212", "the usual site answers 403, the version is known on another one", k + 10, done, look=k + 4, sites=["mikan", "garden"]); self.release(s, 5, k + 1, sites=["garden"])
        s = self.show("blocked-unknown", "J3.1 A212", "the usual site answers 403 and no other site is known for the version", k + 10, done, look=k + 5, sites=["mikan"]); self.release(s, 5, k + 1, sites=["garden"])
        self.fault("nyaa", 0, k + 60, "403")
        s = self.show("one-down", "J3.3 A210", "a source stays down at the premiere, released between two checks", k + 50, done, ep=1, air=k - 35); self.release(s, 1, k - 20)
        return k + 14

    # ---------------------------------------------------------------- what the user does

    def group_user(self, k):
        slow = lambda s: self.release(s, 5, k - 4.7, seed="12", free=self.at(k + 8))
        s = self.show("switch-off", "O4 D2 A4", "automatic download is turned off while it downloads", k + 10, dict(stage="AVAILABLE", copies=0), look=k - 4); slow(s)
        s = self.show("pin", "O7 J1.4", "the version is changed while it downloads", k + 14, dict(stage="DOWNLOADED", mode="PINNED"), look=k - 4, ani=True); slow(s); self.release(s, 5, k - 5, group="ANi")
        s = self.show("delete", "O12 D3 J7.6 A10", "a finished episode is deleted", k + 12, dict(stage="DELETED", record="DELIVERED", copies=0), look=k - 4); self.release(s, 5, k - 4.7)
        s = self.show("cancel", "O6 D2 J7.7 A13", "an episode is deleted while it downloads", k + 12, dict(stage="SKIPPED", record="SKIP", copies=0), look=k - 4); slow(s)
        s = self.show("again", "O5 R6.2 A15", "a skipped episode is wanted again", k + 16, dict(stage="DOWNLOADED"), look=k - 4); slow(s)
        s = self.show("unsubscribe", "O2 D4 A42", "the show is unsubscribed while it downloads", k + 12, dict(subscribed=False, copies=0), look=k - 4); slow(s)
        # J4 only judges an episode that airs after the version is in use (picked or pinned before minute 1): both air after that
        s = self.show("late-outside", "J5.1 A220", "a version goes late and only a 480P release has the episode: not taken, told", k + 12, dict(stage="PROBLEM", search="OUTSIDE_PREFERENCE", copies=0, attention=True), air=k - 9); self.release(s, 5, k - 5, group="LowRes")
        s = self.show("late", "J4.1 J5.1 E6 A21", "the version goes late, another one has the episode", k + 14, dict(stage="DOWNLOADED", mode="PINNED"), air=k - 9, ani=True); self.release(s, 5, k - 2, group="ANi")
        s = self.show("late-nodl", "J5.2 N3 J1.6 A27", "a work that does not download goes late, another group already has the episode: not looked for, told", k + 24,
                      dict(stage="PROBLEM", problem="LATE", search="NOT_SEARCHED", elsewhere=True, mode="PINNED", copies=0, attention=True), air=k - 9, ani=True, download=False)
        self.release(s, 5, k - 9, group="ANi")  # in the list the version's site answers once it looks (at most 30 minutes after the air time)
        s = self.show("replace", "O10 R6.1a R6.4 D1 J7.3 A18", "a finished episode is downloaded again from another version: delivered once the new one is done, the old copy stays", k + 16,
                      dict(stage="DOWNLOADED", record="DELIVERED", copies=2, replaced=True), look=k - 4, ani=True); self.release(s, 5, k - 4.7); self.release(s, 5, k - 4, group="ANi")
        self.event(0, "pin-late")
        self.event(k, "user")
        self.event(k, "replace")
        return k + 16

    # ---------------------------------------------------------------- notices

    def group_notice(self, k):
        """The run sets the new episode notice timing to when the download starts (A222) and sets it back at the end"""
        s = self.show("notice-start", "E7 A222", "the timing is when the download starts: told while it downloads", k + 10, dict(stage="DOWNLOADING", notice="正在下载"), look=k)
        self.release(s, 5, k - 0.7, seed="12", free=self.at(k + 40))
        # The finished notice (N8) is not here: it counts the last episode as aired at its air time, and the fake world only has air dates
        # (a dated episode counts once its day in Japan is over), so the finale never airs within a run; its rules are in the host tests
        return k + 10

    def group_aired(self, k):
        """Notify after airing (11.1a) for works that do not download: the run sets the notice to after airing and sets it back at the end"""
        told = dict(notice="已播出", version=False)
        self.show("aired-time", "11.1a A230 A231", "the premiere airs, nothing released anywhere: told at the air time, no version", k + 8,
                  dict(told, stage="AVAILABLE"), ep=1, air=k + 2, download=False)
        s = self.show("aired-feed", "11.1a A232", "Bangumi has the premiere a week later, a site-wide list has it now: told from the list", k + 45,
                      told, ep=1, air=k + 10080, download=False)
        self.release(s, 1, k + 1)
        self.show("aired-before", "11.1a A231", "the premiere aired an hour before subscribing, nothing released: told it aired", k + 6,
                  dict(told, stage="AVAILABLE"), ep=1, air=k - 60, download=False)
        s = self.show("aired-asked", "11.1a A234", "aired and released, then asked for: a version is picked and the episode downloaded", k + 14,
                      dict(stage="DOWNLOADED", version=True), ep=1, air=k - 30, download=False)
        self.release(s, 1, k - 20)
        self.event(k, "ask")
        # the lists had the last two episodes 20 minutes after they aired (written into the app before the run, see learned_lag): this one is told then, not at its air time
        self.show("aired-lag", "11.1a A267", "the last two episodes came 20 minutes late, this one is on no list: told 20 minutes after it airs", k + 32,
                  dict(told, stage="AVAILABLE", not_before=k + 24), air=k + 4, released=3, lag=20, download=False)
        s = self.show("aired-lag-seen", "11.1a A268", "the last two episodes came 3 hours late, this one is on the lists 5 minutes after it airs: told from the list", k + 45,
                      dict(told, stage="AVAILABLE"), air=k + 4, released=3, lag=180, download=False)
        self.release(s, 5, k + 9)
        self.show("aired-site", "11.1a A275", "nothing known of earlier episodes, a site its releases follow starts 20 minutes after TV: told then", k + 30,
                  dict(told, stage="AVAILABLE", not_before=k + 22), ep=1, air=k + 2, download=False, site_begins={"gamer": 20})
        s = self.show("aired-learn", "11.1a A269", "told at the air time, on the lists 10 minutes later: how late it came is kept", k + 45,
                      dict(told, stage="AVAILABLE", seen=10), ep=1, air=k + 2, download=False)
        self.release(s, 1, k + 12)
        return k + 8

    def group_airedswitch(self, k):
        """A work that does not download, with no version that meets the preferences, is listed without a version; switching the notice to after airing
        takes it off that list (11.1a A236). The run starts with the notice after a release is found and switches at [k]"""
        s = self.show("aired-n2", "11.1a A236", "no version meets the preferences, listed without a version until the switch", k + 6,
                      dict(version=False, missing_before=True, missing=False), ep=1, air=k - 60, download=False)
        self.release(s, 1, k - 50, group="LowRes")
        self.event(k, "aired-on")
        return k + 6

    # ---------------------------------------------------------------- interruptions

    def stages(self, g, k, span, keys, rows):
        """Shows that are each at another step when the interruption comes at [k] and lasts [span] minutes"""
        done, by = dict(stage="DOWNLOADED", notice=True), k + span + 12
        for key in keys:
            if key == "waiting":
                s = self.show(f"{g}:waiting", rows, "aired, not released yet", k + span + 75, done, look=k - 5); self.release(s, 5, k + span + 2); s["by"] = k + span + 75
            if key == "due":
                s = self.show(f"{g}:due", rows, "the look time falls into it", by, done, look=k + 2); self.release(s, 5, k + 0.5)
            if key == "selecting":
                s = self.show(f"{g}:selecting", rows, "premieres just before it: selecting a version", by, done, ep=1, air=k - 0.1); self.release(s, 1, k - 10)
                self.fault("garden|mikan|dmhy", k - 0.5, k + 0.4, "delay", path=re.escape(s["cn"][:5]), seconds=20)
            if key == "creating":
                s = self.show(f"{g}:creating", rows, "creating the download", by, done, look=k - 0.4, sites=["mikan"]); self.release(s, 5, k - 1.1, sites=["mikan"], torrent_delay=50)
            if key == "info":
                s = self.show(f"{g}:info", rows, "waiting for the torrent info", by, done, look=k - 2, sites=["garden"]); self.release(s, 5, k - 2.7, sites=["garden"], seed="none", free=self.at(k + span + 2))
            if key == "running":
                s = self.show(f"{g}:running", rows, "downloading", by, done, look=k - 4); self.release(s, 5, k - 4.7, seed="12", free=self.at(k + span + 1))
            if key == "seeding":
                s = self.show(f"{g}:seeding", rows + " A209", "finished, still seeding", by, done, look=k - 4); self.release(s, 5, k - 4.7)

    def group_kill(self, k):
        self.stages("kill", k, 1, ["waiting", "selecting", "creating", "info", "running", "seeding"], "E13 P1")
        self.event(k, "kill")
        return k + 9

    def group_bt(self, k):
        self.stages("bt", k, 1, ["creating", "info", "running"], "P2")
        self.event(k, "kill-bt")
        return k + 9

    def group_wan(self, k):
        """The router answers, the internet does not: the system still reports a network"""
        self.stages("wan", k, 13, ["due", "selecting", "creating", "running"], "A214 D6 J3.3")
        for s in self.shows[-4:-2]:  # nothing tells the app that it is back: the next look time, the next try of the selection
            s["by"] = k + 13 + 75
        self.event(k, "wan", minutes=13)
        return k + 22

    def group_wifi(self, k):
        self.stages("wifi", k, 6, ["due", "creating", "running"], "E11")
        self.event(k, "wifi", minutes=6)
        return k + 18

    def group_boot(self, k):
        """Nobody opens the app after the restart"""
        self.stages("boot", k, 3, ["due", "selecting", "creating", "running", "seeding"], "P1 A213")
        # adb gives its tunnels back several minutes after the restart: what the app asks before that fails and is asked again at the next look
        for s in self.shows:
            if s["key"].startswith("boot:") and s["key"] != "boot:seeding":
                s["by"] = k + 3 + 75
        self.event(k, "reboot")
        return k + 14


# ---------------------------------------------------------------- the device

class Device:
    def __init__(self, serial, pkg, out):
        self.d, self.p, self.out, self.url, self.port, self.starts_service = serial, pkg, out, None, None, True

    def adb(self, *a, timeout=120, stdin=None, binary=False):
        try:
            r = subprocess.run(["adb", "-s", self.d, *a], capture_output=True, timeout=timeout, input=stdin)
        except subprocess.TimeoutExpired:
            return b"" if binary else ""
        return r.stdout if binary else r.stdout.decode("utf-8", "replace").replace("\r", "")

    def sh(self, cmd, **kw):
        return self.adb("shell", cmd, **kw)

    def run_as(self, cmd, **kw):
        return self.adb("exec-out", f"run-as {self.p} sh -c '{cmd}'", **kw)

    def read(self, path, binary=False):
        return self.adb("exec-out", f"run-as {self.p} cat {path}", binary=binary, timeout=180)

    def write(self, path, data):
        self.adb("exec-in", f"run-as {self.p} sh -c 'cat > {path}'", stdin=data, timeout=180)

    def online(self):
        return subprocess.run(["adb", "-s", self.d, "get-state"], capture_output=True).returncode == 0

    def pid(self, suffix=""):
        return self.sh(f"pidof {self.p}{suffix}").strip()

    def launch(self):
        """In the background, as the wake alarm does it: the screen stays as it is. Where run-as may not start services (Sony, Android 12: exit code 255)
        the app is opened and left with HOME, which keeps the service running (keep_alive_on_exit)"""
        out = self.sh(f"cmd deviceidle tempwhitelist -d 300000 {self.p}; am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE -n {self.p}/androidx.profileinstaller.ProfileInstallReceiver; "
                      f"run-as {self.p} am start-foreground-service --user 0 -n {self.p}/{SERVICE}; echo started=$?")
        self.starts_service = "started=0" in out
        if self.starts_service:
            return self.find_console()
        # a photo screen saver may cover the app right after the TV wakes, and what is covered before its service runs gets no more CPU: opened again
        for _ in range(4):
            self.sh(f"input keyevent KEYCODE_WAKEUP; sleep 2; am start -n {self.p}/{ACTIVITY}")
            if self.find_console(40):
                break
        else:
            say("the console did not come up")
        time.sleep(60)  # a slow TV is still drawing the first page: leaving it now ends in an ANR
        self.sh("input keyevent KEYCODE_HOME")

    def find_console(self, wait=60):
        for _ in range(wait // 2):
            time.sleep(2)
            pid = self.pid()
            lines = [l for l in self.read("files/logs/app.log").splitlines() if "Remote control reachable at" in l] if pid else []
            url = re.search(r"http://\S+/", lines[-1]) if lines else None
            if url:
                self.url = url[0]
                # an emulator's own address is not reachable from this computer: forward its console port
                emu = re.match(r"http://10\.0\.2\.\d+:(\d+)/(.*)", self.url)
                if emu:
                    local = self.adb("forward", "tcp:0", f"tcp:{emu[1]}").strip()
                    self.url = f"http://127.0.0.1:{local}/{emu[2]}"
                if self.call("GET", "api/debug/prep", quiet=True).get("ok"):
                    return True
        return False

    def call(self, method, path, quiet=False, **fields):
        data = urllib.parse.urlencode(fields).encode()
        try:
            req = urllib.request.Request(self.url + path + ("?" + data.decode() if method == "GET" and fields else ""), data=data if method == "POST" else None, method=method)
            return json.loads(urllib.request.urlopen(req, timeout=60).read().decode("utf-8"))
        except Exception as e:
            if not quiet:
                say(f"console: {path} {type(e).__name__}")
            return {}


class Run:
    def __init__(self, args):
        self.out = os.path.abspath(args.out)
        os.makedirs(self.out, exist_ok=True)
        self.args, self.dev, self.procs, self.results, self.stop = args, Device(args.serial, args.package, self.out), [], {}, False
        self.down_until, self.replaced_from = 0, {}  # replaced_from: subject → the copies before the replace event
        self.told_at = {}  # subject → the minute its notice was first there (shows that must not be told too early)
        self.missing_before = {}  # subject → listed in the notice of works without a version when the aired-on event came

    def file(self, name):
        return os.path.join(self.out, name)

    def save(self, name, data):
        with open(self.file(name + ".tmp"), "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False, indent=1)
        os.replace(self.file(name + ".tmp"), self.file(name))

    # ---------------------------------------------------------------- this computer

    def background(self, name, *cmd):
        log = open(self.file(name + ".log"), "a", encoding="utf-8")
        self.procs.append(subprocess.Popen(cmd, stdout=log, stderr=log))

    def make_video(self):
        for ext, args in (("mp4", ["-f", "lavfi", "-i", "testsrc=s=320x180:r=12:d=1440", "-f", "lavfi", "-i", "sine=f=330:r=48000:d=1440", "-c:v", "libx264", "-preset", "veryfast", "-crf", "34",
                                   "-pix_fmt", "yuv420p", "-g", "48", "-c:a", "aac", "-b:a", "48k", "-movflags", "+faststart"]), ("mkv", ["-i", self.file("base.mp4"), "-c", "copy"])):
            if not os.path.exists(self.file("base." + ext)):
                subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", *args, self.file("base." + ext)], check=True)

    def uv(self, packages, script, *a, python=None):
        return ["uv", "run", "--no-project", *(["--python", python] if python else []), *sum((["--with", x] for x in packages), []), "python", "-I", "-W", "ignore", "-X", "utf8", os.path.join(HERE, script), *a]

    def keep_tunnels(self):
        """adb drops its tunnels whenever the TV sleeps or restarts; while the internet is meant to be down there are none"""
        while not self.stop:
            if not self.dev.online():
                subprocess.run(["adb", "connect", self.dev.d], capture_output=True)
            else:
                have = self.dev.adb("reverse", "--list")
                for port, local in PORTS.items():
                    up, want = f"tcp:{port} tcp:{local}" in have, time.time() >= self.down_until
                    if want != up:
                        self.dev.adb("reverse", *([f"tcp:{port}", f"tcp:{local}"] if want else ["--remove", f"tcp:{port}"]))
            time.sleep(3)

    # ---------------------------------------------------------------- the device, before and after

    def setup(self):
        d = self.dev
        if self.args.apk:
            say("install", d.adb("install", "-r", self.args.apk, timeout=300).strip().splitlines()[-1:])
        d.sh(f"am force-stop {d.p}")
        prefs = d.read(PREFS)
        if "</map>" not in prefs:
            sys.exit("the package has no console settings yet: open it once, then run again")
        if not os.path.exists(self.file("prefs-before.xml")):
            open(self.file("prefs-before.xml"), "w", encoding="utf-8", newline="").write(prefs)
        for key, value in (("keep_alive_on_exit", "true"), ("bring_to_front", "false")):
            prefs = re.sub(rf'\s*<boolean name="{key}"[^>]*/>', "", prefs).replace("</map>", f'    <boolean name="{key}" value="{value}" />\n</map>')
        d.write(PREFS, prefs.encode())
        d.launch()
        if self.args.own_data:
            self.profile = next(u["id"] for u in d.call("GET", "api/profiles").get("users", []) if u["primary"])
            d.call("POST", "api/debug/notices/clear")  # the runs before this one were in the same profile
        else:
            user = next((u for u in d.call("GET", "api/profiles").get("users", []) if u["name"] == "subsim"), None) or d.call("POST", "api/profiles/add", name="subsim", kind="bangumi")
            self.profile = user["id"]
            self.switch_profile(self.profile)
        d.call("POST", "api/settings/debug/set", key="dev.fakeServer", value="http://127.0.0.1:8899")
        say("login", d.call("POST", "api/account/token", token="subsim", days=30).get("message"))
        d.call("POST", "api/debug/prep/clean", subjects=",".join(str(p["id"]) for p in json.load(open(os.path.join(HERE, "subsim_pool.json"), encoding="utf-8"))))
        d.sh(f"am force-stop {d.p}")
        d.run_as("rm -rf files/datastore/animeScheduleCache files/datastore/mikanIndexes files/site_cooling.json files/site_budget.json files/bgm-series-graph.tsv cache/query-results; > files/logs/app.log")
        # the pool's shows air at other times in every run: what an earlier run read of them goes (a wished show's episodes are read only when none are here)
        marks = ",".join(str(p["id"]) for p in json.load(open(os.path.join(HERE, "subsim_pool.json"), encoding="utf-8")))
        self.edit_room(*(f"delete from {table} where subjectId in ({marks})" for table in ("episode_collection", "subject_collection")))

    def switch_profile(self, profile):
        d = self.dev
        d.sh("input keyevent KEYCODE_WAKEUP")
        time.sleep(2)
        d.sh(f"am start -n {d.p}/{ACTIVITY}")
        time.sleep(12)
        d.find_console()
        say("profile", profile, d.call("POST", "api/profiles/switch", id=profile).get("ok"))
        time.sleep(14)
        d.sh("input keyevent KEYCODE_HOME" + ("; sleep 2; input keyevent KEYCODE_SLEEP" if d.starts_service else ""))
        d.sh(f"am force-stop {d.p}")
        d.launch()

    def restore(self):
        d = self.dev
        if not d.find_console(6):
            d.launch()
        d.call("POST", "api/debug/prep/clean", subjects=",".join(str(p["id"]) for p in json.load(open(os.path.join(HERE, "subsim_pool.json"), encoding="utf-8"))))
        d.call("POST", "api/settings/debug/set", key="dev.fakeServer", value="")
        d.call("POST", "api/subscribe-settings/no-download-notice", notice="FOUND")
        users = d.call("GET", "api/profiles").get("users", [])
        mine = next((u for u in users if u["name"] == "subsim"), None) if not self.args.own_data else None
        if mine:
            if mine["current"]:
                self.switch_profile(next(u["id"] for u in users if u["primary"]))
            say("profile removed", d.call("POST", "api/profiles/delete", id=mine["id"]).get("ok"))
        d.sh(f"am force-stop {d.p}")
        if os.path.exists(self.file("prefs-before.xml")):
            d.write(PREFS, open(self.file("prefs-before.xml"), "rb").read())
        for port in PORTS:
            d.adb("reverse", "--remove", f"tcp:{port}")

    # ---------------------------------------------------------------- the run

    def start(self):
        d, groups = self.dev, self.args.groups.split(",")
        self.make_video()
        self.save("world.json", {"t0": time.strftime("%Y-%m-%d %H:%M:%S"), "subjects": {}, "faults": []}); self.save("releases.json", []); self.save("user.json", {"collections": {}, "watched": {}})
        self.background("server", *self.uv(["aiohttp"], "subsim_server.py", self.out, PORTS["8899"]))
        threading.Thread(target=self.keep_tunnels, daemon=True).start()
        time.sleep(8)
        self.setup()
        d.launch()
        # a fresh install is on airing alerts (basic subscriptions): marking the guide done puts it on tracking a release
        d.call("POST", "api/debug/subscribe/set", onboarded=1, introduced=1)
        if "notice" in groups:
            d.call("POST", "api/subscribe-settings/new-episode-notice", timing="DOWNLOAD_STARTED")
        if "aired" in groups or "airedswitch" in groups:  # airedswitch switches it at its event
            d.call("POST", "api/subscribe-settings/no-download-notice", notice="AIRED" if "aired" in groups else "FOUND")
        # works that do not download pick (and see other versions, J5.2) by the playback preference, which a new profile has without BT; the fake releases are BT
        d.call("POST", "api/debug/prep/pref", kindOrder="BT,WEB,DRIVE")
        salt = None
        for _ in range(30):  # an emulator takes longer to write it
            time.sleep(3)
            try:
                salt = json.loads(d.read(COORDINATOR) or "{}").get("salt")
            except ValueError:
                salt = None
            if salt:
                break
        if not salt:
            sys.exit("the coordinator has not written its file yet")
        t0 = (dt.datetime.now() + dt.timedelta(minutes=3)).replace(second=0, microsecond=0)
        self.plan = Plan(t0, salt, groups, self.args.only.split(",") if self.args.only else ())
        self.save("world.json", self.plan.world); self.save("user.json", self.plan.user); self.save("releases.in.json", self.plan.releases); self.save("plan.json", self.plan.shows)
        subprocess.run(self.uv(["libtorrent"], "subsim_seed.py", "make", self.out, python="3.13"), check=True)
        self.background("seed", *self.uv(["libtorrent"], "subsim_seed.py", "seed", self.out, PORTS["6999"], python="3.13"))
        for kind in ("DOING", "WISH"):
            d.call("POST", "api/debug/collections/refresh", type=kind)
        for s in self.plan.shows:
            if not d.call("POST", "api/debug/prep/subscribe", subject=s["id"], download=1 if s.get("download", True) else 0).get("ok"):
                say("not subscribed:", s["key"])
            elif not s.get("download", True) and not d.call("POST", "api/debug/prep/switch", subject=s["id"], on=0).get("ok"):  # subscribing follows the default download mode
                say("download not switched off:", s["key"])
        say(len(self.plan.shows), "shows, start", t0.strftime("%H:%M"), "end", (t0 + dt.timedelta(minutes=self.plan.end)).strftime("%H:%M"))
        for _ in range(20):
            time.sleep(8)
            states = self.states()
            if all(states.get(s["id"], {}).get("version") for s in self.plan.shows if s["ep"] > 1):
                break
        self.age_finished()
        self.learned_lag()
        d.launch()
        for e in self.plan.events:
            threading.Thread(target=self.event, args=(e,), daemon=True).start()
        self.watch()
        if "notice" in groups:
            d.call("POST", "api/subscribe-settings/new-episode-notice", timing="DOWNLOADED")
        if "aired" in groups or "airedswitch" in groups:
            d.call("POST", "api/subscribe-settings/no-download-notice", notice="FOUND")

    def learned_lag(self):
        """With the app stopped: the shows with a [lag] had their last two episodes on the lists that many minutes after they aired"""
        d, shows = self.dev, [s for s in self.plan.shows if s.get("lag") is not None]
        if not shows:
            return
        state = json.loads(d.read(COORDINATOR))
        for s in shows:
            seen = lambda weeks: int((self.plan.t0 + dt.timedelta(minutes=s["air"] - 10080 * weeks + s["lag"])).timestamp() * 1000)
            state["subjects"][str(s["id"])]["feedSeen"] = {str(s["eps"][s["ep"] - 1 - weeks]): seen(weeks) for weeks in (1, 2)}
        d.write(COORDINATOR, json.dumps(state, ensure_ascii=False).encode())

    def age_finished(self):
        """With the app stopped: the sites' hourly budget starts over (subscribing many shows at once used it up), and the finished shows count as read a day ago"""
        d = self.dev
        d.sh(f"am force-stop {d.p}")
        d.run_as("rm -f files/site_budget.json files/site_cooling.json")
        ids = [s["id"] for s in self.plan.shows if s["finish"]]
        if not ids:
            return
        for i in ids:
            self.plan.world["subjects"][str(i)]["stages"][0]["at"] = time.strftime("%Y-%m-%d %H:%M:%S")
        self.save("world.json", self.plan.world)
        marks = ",".join(map(str, ids))
        self.edit_room(*(f"update {table} set lastFetched = lastFetched - 90000000 where subjectId in ({marks})" for table in ("subject_collection", "episode_collection")))

    def edit_room(self, *statements):
        """With the app stopped: runs [statements] on the database of the subsim profile (none yet: nothing to do)"""
        d, name = self.dev, "ani_room_database_main.db" if self.args.own_data else f"ani_room_database_user{self.profile}.db"  # every profile has its own
        for suffix in ("", "-wal", "-shm"):
            open(self.file("room.db" + suffix), "wb").write(d.read(f"databases/{name}{suffix}", binary=True))
        if not os.path.getsize(self.file("room.db")):
            return
        c = sqlite3.connect(self.file("room.db"))
        c.execute("pragma wal_checkpoint(truncate)")
        for statement in statements:
            c.execute(statement)
        c.commit(); c.execute("pragma journal_mode=delete"); c.close()
        d.write(f"databases/{name}", open(self.file("room.db"), "rb").read())
        d.run_as(f"rm -f databases/{name}-wal databases/{name}-shm")

    def wait(self, minute, extra=0.0):
        time.sleep(max(0.0, (self.plan.t0 - dt.datetime.now()).total_seconds() + minute * 60 + extra))

    def event(self, e):
        d, name, by_key = self.dev, e["name"], {s["key"]: s for s in self.plan.shows}
        self.wait(e["minute"], 4 if name != "wan" else 0)
        say("==", name)
        if name == "kill":
            d.sh(f"am force-stop {d.p}"); time.sleep(3); d.launch()
        elif name == "kill-bt":
            d.sh(f"am crash {d.pid(':torrent_service')}")
        elif name == "wan":
            self.down_until = time.time() + e["minutes"] * 60
        elif name == "wifi":
            seconds = e["minutes"] * 60
            d.sh(f"nohup setsid sh -c 'svc wifi disable; sleep {seconds}; svc wifi enable; sleep 240; ping -c 1 -W 5 $(ip route | head -1 | cut -d/ -f1 | sed s/0$/1/) || reboot' > /dev/null 2>&1 &")
        elif name == "reboot":
            self.keep_log("before-reboot")
            d.adb("reboot")
        elif name == "pin-late":
            for key in ("late", "late-nodl"):
                if key in by_key:
                    self.pin(by_key[key]["id"], "LoliHouse")
        elif name == "replace":
            if "replace" in by_key:
                self.replace(by_key["replace"])
        elif name == "user":
            post = lambda path, key, **kw: key in by_key and say(path, key, d.call("POST", "api/debug/prep/" + path, subject=by_key[key]["id"], **kw).get("ok"))
            post("switch", "switch-off", on=0)
            if "pin" in by_key:
                self.pin(by_key["pin"]["id"], "ANi")
            for key in ("delete", "cancel", "again"):
                post("delete", key, episodes=by_key.get(key, {}).get("ep_id"))
            post("unsubscribe", "unsubscribe")
            for key in ("late", "late-outside", "late-nodl"):
                post("late", key, episode=by_key.get(key, {}).get("ep_id"))
            time.sleep(60)
            post("request", "again", episodes=by_key.get("again", {}).get("ep_id"))
        elif name == "aired-on":
            if "aired-n2" in by_key:
                s = by_key["aired-n2"]
                self.missing_before[s["id"]] = self.listed_missing(s)
                say("aired-n2 listed without a version before the switch:", self.missing_before[s["id"]])
            say("notify after airing", d.call("POST", "api/subscribe-settings/no-download-notice", notice="AIRED").get("ok"))
        elif name == "ask":
            if "aired-asked" in by_key:
                s = by_key["aired-asked"]
                say("request", "aired-asked", d.call("POST", "api/debug/prep/request", subject=s["id"], episodes=s["ep_id"]).get("ok"))

    def replace(self, s):
        """A18 (R6.1a: the copies here stay): once the episode is downloaded, download it again from a BT version of another group (picked in that episode's version list)"""
        d = self.dev
        for _ in range(60):
            now = self.states().get(s["id"], {})
            e = now.get("episodes", {}).get(s["ep_id"], {})
            if e.get("stage") == "DOWNLOADED":
                break
            time.sleep(10)
        else:
            return say("replace: the episode never downloaded")
        group = (now.get("version") or "").split(" ")[0]
        d.call("POST", "api/debug/prep/versions", subject=s["id"], episode=s["ep_id"])
        for _ in range(40):
            time.sleep(1)
            v = d.call("GET", "api/debug/prep/versions", quiet=True, subject=s["id"], episode=s["ep_id"])
            rows = v.get("versions") or []
            i = next((i for i, x in enumerate(rows) if x["category"] == "BT" and not x.get("excludedBy") and x["label"].split(" ")[0] != group), None)
            if i is not None and not v.get("listing"):
                self.replaced_from[s["id"]] = {c.get("media") for c in e.get("copies", [])}
                return say("replace", group, "->", rows[i]["label"], d.call("POST", "api/debug/prep/request", subject=s["id"], episodes=s["ep_id"], pick=i).get("ok"))
        say("replace: no version of another group")

    def pin(self, subject, group):
        d = self.dev
        for n in range(120):
            if n % 10 == 0:  # asked before the episodes are read, the list ends empty: ask again (a listing under way goes on)
                d.call("POST", "api/debug/prep/versions", subject=subject)
            time.sleep(1)
            v = d.call("GET", "api/debug/prep/versions", quiet=True, subject=subject)
            i = next((i for i, x in enumerate(v.get("versions") or []) if x["category"] == "BT" and x["label"].startswith(group)), None)
            if i is not None and not v.get("listing"):
                return say("pin", group, d.call("POST", "api/debug/prep/version", subject=subject, pick=i).get("ok"))
        say("pin: no version of", group)

    def states(self):
        """Every work the coordinator knows: its version, the download switch, its episodes with stage and record"""
        out = {}
        for s in self.dev.call("GET", "api/debug/prep", quiet=True).get("subjects", []):
            out[s["subject"]] = {"mode": s.get("mode"), "version": (s.get("pinned") or s.get("auto") or {}).get("label"), "download": (s.get("download") or {}).get("on"), "episodes": {e["episode"]: e for e in s.get("episodes", [])},
                                 "records": s.get("records", {})}
        return out

    def keep_log(self, name):
        open(self.file(f"app-{name}.log"), "wb").write(self.dev.read("files/logs/app.log", binary=True))

    def listed_missing(self, s, notices=None):
        """[s] is named in the notice of works without a version"""
        notices = notices if notices is not None else self.dev.call("GET", "api/debug/notices", quiet=True).get("items", [])
        return any(i["key"] == "subscription.missing" and (s["cn"] in json.dumps(i, ensure_ascii=False) or s["ja"] in json.dumps(i, ensure_ascii=False)) for i in notices)

    def check(self, s, states, notices, minute):
        """What is missing for [s] to be as expected; empty when it holds"""
        want, now, miss = s["expect"], states.get(s["id"]), []
        if want.get("subscribed") is False:
            return [] if now is None else ["still subscribed"]
        if now is None:
            return ["not subscribed"]
        e = now["episodes"].get(s["ep_id"], {})
        if not s["download"] and now["download"]:
            miss.append("downloads")
        if "stage" in want and e.get("stage") != want["stage"]:
            miss.append(f"{e.get('stage')} instead of {want['stage']}")
        if "mode" in want and now["mode"] != want["mode"]:
            miss.append(f"version {now['mode']}")
        if "problem" in want and (e.get("problem") or {}).get("kind") != want["problem"]:
            miss.append(f"problem {(e.get('problem') or {}).get('kind')}")
        if want.get("elsewhere") and not (e.get("problem") or {}).get("elsewhere"):
            miss.append("no other version named")
        if "search" in want and (e.get("problem") or {}).get("search") != want["search"]:
            miss.append(f"search {(e.get('problem') or {}).get('search')}")
        if want.get("version") and not now["version"]:
            miss.append("no version")
        if want.get("version") is False and now["version"]:
            miss.append("a version was picked")
        if "record" in want and now["records"].get(str(s["ep_id"]), {}).get("state") != want["record"]:
            miss.append(f"record {now['records'].get(str(s['ep_id']))}")
        if "copies" in want and len(e.get("copies", [])) != want["copies"]:
            miss.append(f"{len(e.get('copies', []))} copies")
        if want.get("replaced"):
            old = self.replaced_from.get(s["id"])
            if old is None:
                miss.append("not replaced")
            elif not any(c.get("media") not in old and c.get("finished") for c in e.get("copies", [])):
                miss.append("no finished new copy")
        if want.get("attention") and not any(i["key"] == f"subscription.attention:{s['id']}" for i in notices):
            miss.append("no attention notice")
        if want.get("missing_before") and not self.missing_before.get(s["id"]):
            miss.append("not listed without a version before the switch")
        if want.get("missing") is False and self.listed_missing(s, notices):
            miss.append("still listed without a version")
        if want.get("notice"):
            mine = [i for i in notices if i["key"] == f"subscription.newEpisode:{s['id']}"]
            if not mine:
                miss.append("no notice")
            elif want.get("not_before") and s["id"] not in self.told_at:
                self.told_at[s["id"]] = minute
            if mine and self.told_at.get(s["id"], 1e9) < want.get("not_before", 0) - 0.5:
                miss.append(f"told at {self.told_at[s['id']]:.0f} min, before {want['not_before']}")
            if mine and isinstance(want["notice"], str) and not any(want["notice"] in json.dumps(i, ensure_ascii=False) for i in mine):
                miss.append(f"the notice does not say {want['notice']}: {mine[0].get('title')} / {mine[0].get('body')}")
        if "seen" in want:
            at = json.loads(self.dev.read(COORDINATOR) or "{}").get("subjects", {}).get(str(s["id"]), {}).get("feedSeen", {}).get(str(s["ep_id"]))
            late = None if at is None else (at / 1000 - self.plan.t0.timestamp()) / 60 - s["air"]
            if late is None or abs(late - want["seen"]) > 1:
                miss.append(f"on the lists {late} minutes late instead of {want['seen']}")
        return miss

    def watch(self):
        """Until every show holds or is past its deadline; a show whose end state is to stay as it is counts only at the deadline"""
        open_, last = {s["key"]: s for s in self.plan.shows}, {}
        while open_:
            time.sleep(15)
            minute = (dt.datetime.now() - self.plan.t0).total_seconds() / 60
            states = self.states() if self.dev.online() else {}
            if not states:
                self.dev.url and self.dev.online() and self.dev.find_console(2)
                if minute < max(s["by"] for s in open_.values()) + 10:
                    continue
            notices = self.dev.call("GET", "api/debug/notices", quiet=True).get("items", [])
            for key, s in list(open_.items()):
                miss = self.check(s, states, notices, minute)
                settles = s["expect"].get("stage") in ("NOT_AIRED", "DELETED", "SKIPPED", "AVAILABLE")
                if not miss and not settles or minute >= s["by"]:
                    self.results[key] = (not miss, f"{minute:.0f} min" + ("" if not miss else ": " + ", ".join(miss)))
                    say("ok  " if not miss else "FAIL", key, s["id"], self.results[key][1])
                    del open_[key]
            if len(open_) != last.get("n"):
                last["n"] = len(open_)
                self.keep_log("last")
        self.report()

    def report(self):
        self.keep_log("end")
        crashes = [l for l in self.dev.read("files/logs/app.log").splitlines() if "FATAL" in l and "shell-induced" not in l]
        with open(self.file("report.md"), "w", encoding="utf-8") as f:
            f.write(f"# subsim {time.strftime('%Y-%m-%d %H:%M')} {self.dev.p} on {self.dev.d}, groups {self.args.groups}\n\n| Show | Design rows | What | Result |\n|---|---|---|---|\n")
            for s in self.plan.shows:
                ok, text = self.results.get(s["key"], (False, "not reached"))
                f.write(f"| {s['key']} ({s['id']}) | {s['rows']} | {s['what']} | {'ok' if ok else '**FAIL**'} {text} |\n")
            f.write("".join(f"\n- crash: {l[:200]}" for l in crashes))
        failed = [k for k, (ok, _) in self.results.items() if not ok]
        say(f"{len(self.results) - len(failed)} ok, {len(failed)} failed {failed}, {len(crashes)} crashes, {self.file('report.md')}")
        self.code = 1 if failed or crashes else 0


def main():
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument("command", choices=["run", "list", "restore"])
    a.add_argument("--out", default=".")
    a.add_argument("--apk")
    a.add_argument("--package", default=os.environ.get("PKG", "io.github.grahamzen.anime.tv.debug3"))
    a.add_argument("--serial", default=os.environ.get("ANDROID_SERIAL", "10.0.0.203:5555"))
    a.add_argument("--groups", default=",".join(GROUPS))
    a.add_argument("--only", help="only the shows whose key starts with one of these (wan:creating,premiere)")
    a.add_argument("--own-data", action="store_true", help="the package's data was put aside, so it starts as a fresh install: runs in the only profile, which "
                   "needs no screen (switching profiles does)")
    a.add_argument("--keep", action="store_true", help="leave the subscriptions and the profile on the device at the end")
    args = a.parse_args()
    if args.command == "list":
        for part in parts_of(args):
            plan = Plan(dt.datetime.now().replace(second=0, microsecond=0), 123456, part, args.only.split(",") if args.only else ())
            for s in plan.shows:
                print(f"{s['key']:<16} {s['rows']:<22} airs {s['air']:>5.0f} look {s['look']:>5.0f} by {s['by']:>5.0f}  {s['what']}  {s['expect']}")
            print(f"{','.join(part)}: {len(plan.shows)} shows, {round(plan.end)} minutes, {len(plan.pool)} left in the pool\n")
        return
    if args.command == "run":
        sys.exit(run_parts(args))
    run = Run(args)
    if args.command == "restore":
        threading.Thread(target=run.keep_tunnels, daemon=True).start()
        time.sleep(5)
        run.restore()
        run.stop = True


def parts_of(args):
    """The asked groups as they are run: one [PARTS] entry after another (a few shows picked with --only: all in one run)"""
    asked = args.groups.split(",")
    return [asked] if args.only else [p for p in ([g for g in part if g in asked] for part in PARTS) if p]


def run_parts(args):
    """Runs each of [parts_of], in its own folder when there are several. 0 when everything holds"""
    parts, out, code = parts_of(args), args.out, 0
    for part in parts:
        args.groups, args.out = ",".join(part), out if len(parts) == 1 else os.path.join(out, "-".join(part))
        run = Run(args)
        run.code = 1
        try:
            run.start()
            if not args.keep:
                run.restore()
        finally:
            run.stop = True
            for p in run.procs:
                subprocess.run(["taskkill", "/T", "/F", "/PID", str(p.pid)], capture_output=True) if os.name == "nt" else p.terminate()
        args.apk, code = None, max(code, run.code)
    return code


if __name__ == "__main__":
    main()
