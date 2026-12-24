# Subscription regression on the TVs

Unit tests run the subscription rules (`domain/subscription/rules`) on fixed inputs, the coordinator against the real query
center, selection service and download supervisor with fake sources and records, the records layer (`SubscriptionRecordStore`,
`SubscriptionCommands`) and the subscribe page's pure functions. They do not cover the real sources and sites, the real download
list and caches, the subscribe page's model (`TvSubscribeModel`), the background loop on a device, or the app's real collection
data. So after a change in `domain/subscription`, `domain/media/query`, `domain/media/selection`, `domain/media/download/supervisor`,
`ui/downloads` or the subscription notices, run this checklist on the Shield before the branch goes into main.

The rules being checked are the product design (`docs/contributing/code/media/subscription-design.md`): records §7.1 (R1–R9, each
episode's record R6: 要 WANT / 要（换） REPLACE / 跳过 SKIP / 交付 DELIVERED), decisions J1–J7, events E1–E15, operations O1–O14 and the
acceptance list §18; how the coordinator works is in `docs/contributing/code/media/media-source-prep.md`. Subscriptions, their records
and settings are one per device; watched progress, new-episode notices, collection notices (`asks`) and what each user has read are per user.

Three rules the rows check everywhere: **the app never changes a work's version by itself once it is seen** (a late or failing episode of a
downloading work gets a release found for that episode only, rule 8); **a delivered or skipped episode is not downloaded again**, wherever it
was deleted (rule 9, D7 / D8); **what the user presses is only recorded** and the download side stops, deletes and creates it, retrying by
itself (rule 14).

The checklist steps through what the user does. It cannot show what happens later to the works already subscribed (rounds hours
apart, a version that goes late, a BT engine that stops, a notice that goes away). **The audit does**: it runs on the subscriptions
already there (see [Audit](#audit-existing-subscriptions)).

What to run, in this order (the device rules in `SKILL.md` apply: register on the board, one build for everyone, never uninstall):

| Layer | What it answers | Effort | When |
|---|---|---|---|
| [Simulated airing](#simulated-airing) | Following new episodes and premieres from air to notice, whatever interrupts it: killed app, no network, TV restart, sites down, Bangumi changing its dates | one command, about 2 hours, no real releases needed | after every change to the engine, the query center or the download supervisor |
| [Core](#core-console) | Operations and records the simulation does not set up | by hand through the console | the rows whose design rows changed |
| [Real sources](#real-sources-overnight) | Cloud drives, online lines, real release titles | overnight | before the branch goes into main; after a change to matching or to a source |
| [Audit](#audit-existing-subscriptions) | Whether the subscriptions already there do what the user set | one command, read-only | before and after each of the above; overnight on a TV in use |
| [UI](#ui-remote-keys-ask-the-user-first) | Dialogs, focus, texts | the walk, then by hand | after a change to the subscription pages |

## Before you start

```bash
P="uv run --no-project python -I .agents/skills/tv-device-test/scripts/prep.py"
C=.agents/skills/web-console-test/scripts/console.sh
export CONSOLE_STATE_DIR=<your scratchpad>/console-debug2
$C url io.github.grahamzen.anime.tv.debug2     # again after every install or restart
$P status; $P log -n 30
$P clean <s1>,<s2>,<s3>                        # on an emulator or a test TV only: drops every subscription, the coordinator's memory and the stored query results
                                               # (right after a start it retries every 5 s while caches are still being restored)
```

- **Start every round from a clean slate** on a test TV: every subscription, the coordinator's memory, fake stages, notices and events
  cleared (`$P clean <the shows>` plus `api/debug/subscribe/stage clear=1`, `api/debug/notices/clear`, `api/debug/subscribe/events/clear`,
  new-work series off); caches deleted only for the shows under test and their series. Settings changed for a row are written down and
  restored after it.
- Console calls whose values are Chinese (a cache id, a name) go through `$P post …`, not `console.sh` (Git Bash garbles them).
- Watched marks and collection changes written through the console go to the profile in use: stop such writes before switching profiles.
- **Test on shows you subscribe for the test**, never on the user's own subscriptions: several steps delete caches. Pick shows
  airing this season with BT and online releases, collected on the test account (free to change), with at least three aired
  episodes; note their episode ids (`$P status <subject>`).
- Downloads cost bandwidth and disk: keep 同时下载 small (`$P config maxActiveDownloads=2`; BT counts torrents, at most 6, and is not
  limited by it) and want two episodes at most per step: mark the other aired episodes watched before subscribing or switching on.
- While the player page is in front the query center holds the background version selection (`$P status` says `busy: …`); looks
  along a version and new downloads go on, and running downloads give way to playback in the cache layer. Pause the player
  (`$C control pause`) and press BACK **once** (twice leaves the app), or press HOME.
- The coordinator runs a round as soon as the app starts (and whenever records, watched episodes, downloads or queries change);
  `$P run` runs one now. Stored query results answer without a request while they are fresh (`api/debug/queries`).
- Version selection runs one work at a time, the next starting when one is done (no hourly or daily count: the query center's per-site
  budgets and cooling are the only limits); works subscribed on this TV or imported go before background rechecks (R9). When a step
  subscribes several works, wait for each to be selected (`$P status <s>`, `selecting … queued …`).
- Run the audit (`sub_audit.py check`) before you start and after you finish: a rule broken afterwards and not before is what your
  steps or your build did.

## Simulated airing

`scripts/subsim.py` takes about 55 made-up works through weeks of updates on a real TV. A fake server on this computer answers the app's
requests (debug switch `dev.fakeServer`): it passes everything on to Bangumi and the sites and changes only what a scenario makes up, so
selection, look times, downloads, BT and notices are the real ones. Each work has an expected end state with a deadline.

```bash
Sim="uv run --no-project python -I .agents/skills/tv-device-test/scripts/subsim.py"
$Sim list                                   # the works, when they air, what each must end up as
$Sim run --out D:/Documents/izuko-test-logs/<date>-<device>-subsim --apk <a debug3 build>       # everything: eight runs one after another, about 8 hours plus setting up each
$Sim run --out … --groups kill                                                                  # some groups; `list` says how many minutes a run takes
$Sim restore --out …                        # when a run was interrupted: subscriptions, profile, switch, console settings back
```

- **On its own package** (debug3): it drops every subscription there. Ask the user first: it switches a user profile on the screen at the
  start and the end, turns Wi-Fi off for 6 minutes (`wifi`) and restarts the TV (`boot`).
- **On a package that holds subscriptions to keep** (debug2): put its data aside first (move the app's data directories with `run-as`, move them back
  afterwards; that needs the user's OK) and run with `--own-data`. The app then starts as a fresh install and everything runs in its only
  profile, so no profile is switched and the screen is not needed. Without `--own-data` the run goes into a profile `subsim` of its own.
- **Where `run-as` may not start services** (Sony, Android 12) the script opens the app and leaves it with HOME instead of starting it in the background:
  the TV is awake for that, and the home screen stays.
- **Stop the release app and the other debug packages first** and start them again afterwards: with several of them resident the system
  keeps killing the one under test.
- **The groups go in eight runs** (`air,sites`, `user`, `kill`, `bt`, `wan,wifi,boot`, `notice`, `aired`, `airedswitch`), each with its own folder: the app asks a site at most 30 times an
  hour, and more works than one part has would use that up, which no real week does. A few works picked with `--only` go in one run, whatever
  their groups.
- A work that fails: `app-*.log`, `requests.jsonl` (what the app asked for, what it got) and `plan.json` in the output folder.
- Known limits: BT speed and seed counts are not real; the BT service, the player and the web kernel are not redirected; rules counted in days
  (late after 24 hours, the daily read of finished works) are checked by unit tests, except the first such read.

| Group | What | Design rows |
|---|---|---|
| `air` | the next episode; released before the air time; a premiere with the release there, or 10 minutes later (told by the site-wide list); Bangumi lists the episodes after the premiere, moves an episode by a week, adds an episode after the last one; a release replaced by its v2; Bangumi answering 502; every group a few episodes behind (a version is picked all the same) | E1–E3 E12–E14 E17 J1 J3.1 J3.2 B16 A46 A76 A96 A211 A215–A217 |
| `sites` | the usual site answers 403 with and without another known site for the version; a source down at the premiere | J3.3 J4.1 A210 A212 |
| `user` | turn downloading off, change the version, delete a finished and a running episode, want a skipped one again, download a finished one again from another version, unsubscribe, a version that goes late (another group has the episode; only a release outside the preference has it; a work that does not download) | O2 O4 O5 O6 O7 O10 O12 J1.6 J5.1 J5.2 J7.3 J7.6 J7.7 N3 A4 A10 A13 A15 A18 A21 A27 A42 A220 |
| `kill` `bt` `boot` | the app, only the BT service, the TV restarted while works are each at another step (waiting, selecting, creating the download, torrent info, downloading, seeding); after `boot` nobody opens the app | E13 P1 P2 A45 A209 A213 |
| `wan` `wifi` | the internet does not answer while the system reports a network; no network at all | D6 E11 A214 |
| `notice` | new-episode notices when the download starts | E7 A222 |
| `aired` | works that do not download, told when the episode airs (播出后): a premiere on no list, Bangumi a week behind a site-wide list, aired before subscribing, a version asked for afterwards; how much later than the air time it is told: the last two episodes came 20 minutes or 3 hours late (written into the app before the run), a site its releases follow starts 20 minutes after TV, the lag of this episode is kept | 11.1a A230–A232 A234 A267–A269 A275 |
| `airedswitch` | switching from 找到资源后 to 播出后 with a work without a version | 11.1a A236 |

## Core (console)

What `subsim.py` does not set up. It goes through the web console only (`scripts/prep.py`, the coordinator's debug area `api/debug/prep…`, the
read/write layer's `api/debug/subscribe…`, the cache console `api/cache…`; `prep.py -h` lists the calls).

Rows are the acceptance list of the product design (`subscription-design.md` §18, A1–A55; B1–B26 are the kept behaviour, mostly
on the TV, see [UI](#ui-remote-keys-ask-the-user-first)). Only the rows the console can set up are here; each names what to look at.
What the console calls are: `$P status <s>` (each episode's record R6 = `rec`, stage J7, problem R6.7 / R6.8, the subscription's copy),
`$P version <s>` (R1–R7), `$P downloads <s>` (the download supervisor's copies), `$P log --subject <s>` (decisions with their design row),
`GET api/debug/notices` (keys `subscription.review` = N1, `.missing` = N2, `.attention:<s>` = N3, `.newEpisode:<s>` = N4, `.paused:<why>` = N6,
`.collection` = N7) and `app.log`. Default settings are `unfinished.mode` / `finished.mode` = `off` / `auto` (`$P defaults --airing auto`).

To keep downloads small: before subscribing or switching a download on, mark the aired episodes you do not want watched
(`$P watched <s> <e>`, write them in the restore list) so only one or two are wanted; `$P delete` only skips episodes whose copy exists,
so delete right after the copies are created, not in the same second as switching on (a fix is pending: queued episodes should be
skipped too). One BT site cooling down for hours is normal; `$P versions <s>` lists the sources that failed or cool.

| # | Covers | How | Expected |
|---|---|---|---|
| A1 | O1 J1.1 E3 N1 R1–R5 R7 | Defaults off. `$P subscribe <s>` (an airing work with BT and online) | `$P version`: download off, AUTO, the first preferred version of the **playback** set (`$P config` shows both sets); 「已查到版本」 not seen (`newsAt`); notice `subscription.review` 「N 部作品已有版本」 (quick 逐部查看) lists it; it stays until seen |
| A2 | J1.1 J2.4 J2.5 E2 D1 R8 | Mark all but the last two aired episodes watched; `$P defaults --airing auto`, `$P subscribe <s>`, `$P defaults --airing off` at once (O13: the others keep theirs) | download on since that moment; the version from the **download** set (BT first); the two unwatched aired episodes `rec WANT` and `DOWNLOADING` (`$P downloads`); later episodes `NOT_AIRED wanted`; the watched ones no record (J2.6). An aired episode the version lacks is picked from all sources (`search J2.4` then `download … picked from all sources`) |
| A3 | J1.2 O3 O11 | Defaults off, subscribe (unwatched episodes but one marked watched), then `$P switch <s> on` while it is still unseen | `select relist … stored results first` and `pick … relist: <BT version>, was <online>` with no new listing; the unwatched aired episode WANT and downloading; `「已查到版本」: seen` (O11). The tick dialog itself is on the TV |
| A8 | O3 R6 J2.6 | The episodes left out when switching on (watched then, unwatched later) | no record, never downloaded; stage `AVAILABLE` or `WAITING` |
| A9 | J2.3 E7 R6.3 D5 | An aired episode with a finished copy of the user's own (a cache made outside the subscription) when the download is switched on | no subscription copy; `delivered E7 …` in the log, `rec DELIVERED`, stage `DOWNLOADED` |
| A12 | D7 | Delete subscription copies from the cache console: one (`$P post api/caches/delete id=<cacheId>`), several (`… ids=<a>,<b>`), a whole work (`api/caches/delete-subject subject=<s>`); each with a finished and an unfinished copy (pause one with `api/caches/pause` to keep it unfinished) | no prompt; `app.log` 「Delete cache requested from remote control, handed to the subscription: …」; finished ones `rec DELIVERED` / `DELETED`, unfinished ones `rec SKIP` / `SKIPPED` and gone; the download switch unchanged; nothing downloaded again |
| A14 | O5 R6.1 J2.4 E7 | `$P request <s> <e>` on a work that does not download (the version has it) | `rec WANT`, `found … download (J2.4)` on the version; then `rec DELIVERED`, stage `DOWNLOADED` |
| A17 | D8 | 「标记看过后删除缓存」 on (TV settings, ask the TV session); a work with a finished and an unfinished subscription copy; mark the work 看过 (`$P post api/subject/collection id=<s> type=DONE`, put it back afterwards) | `app.log` 「Marked done: handed … to the subscription」; finished `rec DELIVERED` / `DELETED`, unfinished `rec SKIP` / `SKIPPED`; nothing downloaded again |
| A18 | O10 R6.1a R6.4 D1 J7.3 | On a finished episode `$P versions <s> --episode <e>`, then `$P request <s> <e> --pick <n>` | `rec REPLACE`, stage `DOWNLOADING` with the old copy still there; once the new one is finished `rec DELIVERED` and the old copy stays (R6.1a: deleting it is the user's, in the cache page or 「删除下载」) |
| A19 | J2.4 E6 J3.2 | Pin a version that lacks an aired episode (`$P pin <s> --pick <n>`, a row whose `latest` is lower), `$P request <s> <that episode>` on a work that does not download | `search J2.4 … not on it: looking on all sources`, `searched E6`, `download … picked from all sources`; when the pick cannot be created three times it is marked dead and another is picked (J6.5) |
| A25 / A26 | J4.5 J4.6 | A work like `late` in the `user` group (pinned to a slow version, `$P late <s> <e>` right after an episode airs): the version releases the episode before / after the other one is downloading | before: downloads from the version, the episode leaves the notice; after: keeps the other one |
| A27 | J5.2 N3 J1.6 | The same on a work that does not download, caught up (the episode tracked) | `PROBLEM` LATE with search `NOT_SEARCHED`; `other version has it` once the stored list shows it; the version unchanged; notice text on the TV |
| A31–A37 | J6 | Happen on their own with real releases: the audit's S7 / S12 / W2 / W3 rules watch them | an app pick that fails is replaced silently (`replace`, R6.5 `dead`), a hand pick is kept and reported (`failed`, problem `userPicked`) |
| A39 | J7.1–J7.10 | `$P status` over the works above | every stage name seen at least once; right after a restart no `DELETED` before the download list is read |
| A43 | O13 | Change a default while works are subscribed | existing works keep their switch |
| A49 | J4 J2.4 | An auto version that lacks the first aired episodes | those are picked from all sources (as A2), not late |
| A50 | R6.2 E7 | A skipped episode gets a finished copy of the user's own | `delivered E7`, `rec DELIVERED` |
| A51 | S4 O3 | `$P config downloadWatched=1`, `$P switch <s> on` | watched aired episodes `rec WANT` too; switch off at once if they should not download; set it back |

Clean up: unsubscribe the test works (`$P unsubscribe <s>`), delete their copies (`api/caches/delete-subject`), restore settings
(`downloadWatched`, defaults, preferences, 「标记看过后删除缓存」), mark episodes back (`$P watched <s> <e> --unwatch`), put changed
collections back. On a TV someone uses, never `$P clean` or `POST api/debug/subscribe/clear`: both drop every subscription of the device.

## Real sources (overnight)

What made-up releases cannot show: other kinds of sources and how real groups title their releases. One night on one device, the
audit watching (`sub_audit.py watch --hours 12 --every 10 --out …`); in the morning `$P status <s>`, `$P version <s>`, `api/caches`
(the file is there and complete) and `api/debug/notices` per show.

Pick shows with an episode airing in the next hours (`$C get 'api/schedule?day=<1..7>'`: `line` starts with the air time; a 「第 10 话 (58)」
line means groups may number the season either way), subscribe, mark every aired episode watched, set the row's condition, then
`$P switch <s> on`. Write down the settings you change and put them back.

| # | What | Set up | Expected after the episode airs |
|---|---|---|---|
| N1 | Subtitle-group order | BT first; 设置「字幕组」 with several groups | The automatic version is the first-listed group that has the show (`rank`); the new episode is that group's release |
| N2 | Cloud drive | `$P config download.kindOrder=DRIVE,BT,WEB` before subscribing | The version comes from a cloud-drive folder and the new episode downloads from it; playing the show still follows the playback set |
| N3 | Online | `$P config download.kindOrder=WEB` before subscribing | The new episode downloads from an online line once the site has it (HLS merged into one file). A source that needs the web kernel is looked up in the background too; its download is created one at a time and not while the player is on screen |
| N7 | Season-relative numbering | A later season whose groups number episodes within the season | Matched whichever number a release uses (`10` or `58`), downloaded once, never 「当前版本尚未更新第 N 集」 because of a release numbered the other way |
| N8 | A version that goes late by itself | A show whose automatic group often releases a day or more after TV while another group is fast | No early switch; 24 hours after the air time (断更等待时间, BT) looked for in every source and downloaded from another group, this episode only; the version stays; notice 「当前版本尚未更新第 N 集」 with 「已为第 N 集更换版本…」 |

## Audit (existing subscriptions)

What the user needs from subscriptions: every subscribed work that has aired has a version and follows it (each episode's record
R6 and stage J7 agree with what the download side has, new episodes notified, wanted episodes downloaded and kept), or a notice says
why not. The two failures the user has hit and the checklist did not: **something went wrong and nothing says so**, and **nothing is
said, but the work is not doing what the user set**. `scripts/sub_audit.py` checks both on the subscriptions already on the TV (the
user's real ones included): it only reads (`api/debug/prep`, `api/debug/subscribe`, `api/debug/downloads`, `api/debug/notices`,
`api/caches` for titles), so it changes nothing. How long a state has lasted comes from the problem's `since`, the copies'
`createdAt` and, in `watch`, from the earlier looks.

```bash
A="uv run --no-project python -I .agents/skills/tv-device-test/scripts/sub_audit.py"
export ANDROID_SERIAL=<the TV>          # also gives the device clock (an emulator's can be days off)
$A check                                 # one look; exit code 1 when a rule is broken
$A watch --hours 10 --every 10 --out D:/Documents/izuko-test-logs/<date>-<device>-subscribe-audit
```

When: before and after each regression run; after installing a build with subscription changes on a TV in use; **overnight on a TV
in use** (`watch`, the app in the background as the user left it; read `report.md` in the morning first); whenever the user says a
subscribed work did something odd (`check`, then the log).

Rules (S = one look, W = between looks in `watch`). Each finding says which rule, which work and episode, and what it saw; the
design rows each rule checks are in brackets.

| Rule | What must hold | Catches |
|---|---|---|
| S1 (R4 J3.2 R9) | A subscribed work that has aired has a version or a `miss`; one without is in the selection queue, which runs one work at a time (a work waiting over an hour at its place is a finding; a single look only warns) | a work never gets a version, so it never notifies |
| S2 (N3 N6) | Every `subscription.attention:<s>` has an episode in 「出了问题」 (`PROBLEM`); a pause notice `subscription.paused:<why>` has a `deviceHold` (or no source answering for an hour) with episodes held (`HELD`), and such a hold over 25 minutes has the notice; none while subscriptions are off | stale notices, missing pause notices |
| S3 (N3) | Every work with a `PROBLEM` episode has its notice, works that do not download included (hidden NSFW works have none) | a problem nobody is told about |
| S4 (J5 J6 R6.8) | A `PROBLEM` episode of a downloading work the app picked is searched for in every source within a round (search not `NOT_SEARCHED`); a `FOUND` one has its copy within a round; a hand pick (J6.4) and a late episode of a work that does not download (J5.2) are not searched | a late episode nobody looks for; a found release never downloaded; searching where the design says not to |
| S5 (E3 R7 N1 E4 N2) | Works unseen in 「已查到版本」 (`newsAt`) have a version and the `subscription.review` notice (a warning while a selection batch runs); no review notice without such works; works without a version have `subscription.missing` (a warning: within two days of the premiere it only lists) and no missing notice without them | versions picked without telling; stale notices |
| S6 (E7 J2.3 D1 D4 D5) | A `WANT` / `SKIP` episode with a finished copy here becomes `DELIVERED` within a round; the copy the coordinator follows is in the supervisor's list; no running copy belongs to a subscription that is gone (unsubscribed, or subscribed again since) | delivered episodes downloaded again; a copy the coordinator waits on that does not exist; orphans |
| S7 (D6 E8 J6) | A problem the supervisor reports on the subscription's current copy (`NO_TORRENT_INFO`, `STALLED`, `FAILED`) is acted on within a round: replaced (J6.1) or the episode in `PROBLEM` | 「拿不到种子信息」 never acted on |
| S8 (J3.1) | An episode with a `due` look is looked at: 25 minutes past with no hold, or with a hold whose `until` has passed, is a finding (not while `busy`; a warning while no source answers) | episodes never looked for |
| S11 (D2 D3 J2.1 J2.2) | A `SKIP` or `DELIVERED` episode keeps no running subscription copy (a warning on one look; over 45 minutes in `watch` a bug) | deleted or cancelled episodes come back; a delete that never goes through |
| S12 (J6 P3) | A `PROBLEM` failed for no torrent info has no progress on its copy | releases judged dead while the caches were still restoring |
| S13 (R6.5) | A release marked dead on an episode not downloaded did not finish another episode of the same work | a pack judged dead during a BT-wide stall |
| S14 (N4 §11.1) | A caught-up work whose tracked episodes are watchable (delivered when it downloads, else on the version) has 「第 N 集已更新」 (a warning: watched state and the 「新剧集」 cut-off are not in the look) | new episodes never notified |
| S15 (P1) | The background loop is alive: the round due (`nextWake`) is not 20 minutes past with no round since | rounds stop |
| S16 (R6.1 J2.4 J2.5 J7.8) | A `WANT` / `REPLACE` or wanted episode is never `AVAILABLE` (that stage means not downloaded); a `WANT` one waiting on the version for hours is a warning (an aired episode the version lacks is picked from every source) | wanted episodes that never download |
| W1 (N3) | An attention notice that goes away leaves its episodes downloading, downloaded, held or settled, or the version changed | a notice gone while nothing happens |
| W2 (J6.1 J6.5) | A release marked dead leads within two rounds to another download or to the episode in `PROBLEM` | releases replaced into nothing |
| W3 (D6 P3) | A running subscription copy whose progress does not move gets a supervisor problem after its limit (30 minutes drive / online, the BT setting for BT; a warning while BT is not connected) | downloads frozen forever |
| W4 (P3) | BT as a whole moves: no running BT copy moving for 30 minutes is the app's BT engine, not the releases; judging releases meanwhile is a bug | releases marked dead while BT stood still |
| W5 (D1) | An episode in 「下载中」 without a copy gets one within 30 minutes while slots are free (同时下载 for drive / online; BT counts torrents, at most 6) | requests never created |
| W6 (P1) | Rounds keep coming (none for 45 minutes while works are subscribed) | the background loop died |
| W7 (J3.2 R9) | Works waiting for a version get one: in an hour the queue, the batches' progress or some version changes (unless paused) | the selection queue stalls |
| W8 (rule 8, J1.2–J1.4) | The automatic version of a work already seen changes only when the user changes it | the app changing the version by itself |

Reading the findings:

- **A broken rule is a bug until shown otherwise.** Find the cause in `app.log` (`run-as <package> cat files/logs/app.log`) and fix
  the app. When the rule itself is wrong, fix `sub_audit.py` and say so.
- Do not put a finding down to the network or the device without evidence: W4 says whether BT as a whole stood still, `deviceHold`
  and `busy` say whether the device held the coordinator back, and the rules already skip those times.
- After a fix, run the audit again on the same TV: the finding must be gone without touching the work by hand.
- The console is slow while a round runs right after the BT service connects (it restores every BT cache); `check` can time out.
  Look again a few minutes later; `watch` writes 「console did not answer」 for that look and goes on.

## UI (remote keys, ask the user first)

`walks/subscription.py` in the web-console-test skill drives most of these through `api/debug/ui`; run it on the TV with
`ANDROID_SERIAL` pointing at it, then check by hand what the walk cannot judge (focus feel with the real remote, how long things take).

| # | What |
|---|---|
| U1 | Long-press menu, first item 「订阅」, checked while subscribed (OK on the checked one unsubscribes, confirm per 操作前确认); 「订阅详情」 under it only while subscribed, on the details page's collect button. On 探索, 追番, 搜索, 新番时间表 and the subscribe page wall; the collect button on the details page and in the player |
| U2 | Guide: opens by itself the first time the profile opens the subscribe page, once after 本版新功能 (only on Track a release / 跟踪版本; two route cards, no turn-off card). One page, nothing cut off or scrolling in 简体 / 繁體 / English: the subscribe page sketch at the top left, the settings and buttons at the top right, the three points side by side below; 连载中的作品 / 已完结的作品 each 只看更新 / 下载 (no confirm choice here: 下载 keeps an automatic class automatic, otherwise it is 下载前确认); no 「版本偏好 ›」 (version preferences are not asked here; the third point on the left says subscriptions that download prefer BT and cloud drive by default); 「导入收藏 ›」; focus lands on 「使用以上设置」 once the dialog window has focus (never no focus, never a settings row first); 「使用以上设置」 saves, 「跳过」 / BACK changes nothing |
| U3 | Subscribe dialog: a spinner only when reading is slow; headline as the design says; 同系列作品 one chip per work (short names, the focused one's full name and facts on the line below, 「勾选要订阅的作品。去掉勾选可取消订阅。长按查看简介。」 when focus is elsewhere; subscribed ones start ticked), 新作通知 one check 「有新作时通知我」 with its caption, ticked when the series has it on and, from the menu's 「订阅」, also when it has not (订阅设置 / 编辑 show it as it is); the sentence under it follows the ticks (the dialog never changes size); focus starts on 订阅. Long press on a chip: the work's intro with 「查看详情」 and 「选择 / 取消选择」, the focus landing on 「选择」 directly (never on 「查看详情」 first), pager dots standing on the right of the panel (one per work of the row, the current one a vertical pill; they only show the position and never take focus); UP/DOWN switch to the previous / next work and wrap from the last to the first (holding keeps switching and stops at the end; a new press then wraps), LEFT/RIGHT only walk the buttons and stop at the ends, a tap on a dot jumps there on touch. The subscribe dialog and what replaces it (the intro, the reading spinner, another work's subscribe dialog, the unsubscribe confirm) switch windows without animation and without a gap (the dim stays, no blink); the first open and the last close animate |
| U4 | Same dialog as 订阅设置 in the subscription detail (保存 only closes when nothing changed) and as 「编辑」 of a new-works card (等待开播: 「「X」系列新作通知」, 「等待新作公布」 / 「已发现 N 部新作」; its detail lists the found works, 「编辑」 and 「关闭新作通知」) |
| U5 | 「已查到版本」: one notice per class, lines as the design writes them (自动 / 指定 / 已开始下载 / 确认后下载 / 已开始下载 N 集); actions 逐部确认 (banner short press), 全部确认 (only with works that have a version; it leaves the others), 修改默认设置; in a class that confirms downloads the works still looking for a version or waiting for releases are listed last with 「开播后查找版本」 (told misses are only in 「暂无…」), and a notice with only those is titled 「N 部…待确认下载」 and does not banner; every entry stays until confirmed (review dialog save, 全部确认, or changing its version or download in subscription details). Works without a matching version are in 「N 部作品暂无可用版本」 instead, which stays after being read and drops a work once it has a version; its 「选择版本…」 is the version list one work per page with pager dots below the list in the middle (not focusable; LEFT/RIGHT at the end switch works, landing on the first row or staying on 「N 部作品 ›」 when switched from it; 「N 部作品 ›」 after 「更改版本偏好 ›」 in the title row opens the list of the works and picking one lands back on it (the list and 更改版本偏好 are windows of their own: switching to them and back has no animation and no gap); a tap on a dot jumps there on touch), choosing a version pins it, drops the work and its dot and moves to the next one, the last one closes the list; the body has no 「「选择版本…」为第一部选择…」 / 「另有 N 部…」 sentences. A batch of new subscriptions banners once when its class finishes being looked up |
| U6 | Review dialog: one work per page of that class, the work's name as the title (not focusable) with the airing line under it; 「N 部作品 ›」 at the right of the title row (none for a single work); pager dots in the middle of the bottom row (one per work, the current one a pill, saved ones in the theme colour; more than 20 show the 20 around the current one, tapering towards the hidden side; more than 10 add 「current / total」 on their right; they never take focus); LEFT/RIGHT walk a row first and switch to the neighbouring work only when the focus can no longer move (wrapping from the last work to the first; holding that starts at the edge keeps switching and stops at the last work, holding that starts inside a row stops at the row's end), landing on the same control of the new work; UP from the first row reaches 「N 部作品 ›」 (LEFT/RIGHT switch works with the focus staying on it, OK opens the list of the works); on touch a tap on a dot jumps there and a tap on the current one does nothing, no ‹ › arrows; no sentence at the bottom; the dialog keeps the height of the work with the most rows (no jump when switching, no empty block below the rows of the tallest one); the 版本 row names the version in use (「自动 · …」「指定 · …」) with 「指定版本 ›」 (the version list), and 「改回自动」 when pinned; 下载 is 不下载 / 下载 as the default of the class (a work without a version: 不下载 / 找到版本后下载 / 找到版本后询问, the last selected, no class check; saving that one writes nothing), with 「已播出的 N 集：全部 ›」 under it while downloading (the pick dialog lists every aired episode: those to download ticked as saved, unticked ones are skipped and the row says 「跳过 N 集」; those already on the TV are ticked, dimmed and say 「已下载」 (「下载中」), watched ones not downloaded are unticked, dimmed and say 「看过」, and neither takes focus or a press; it opens on the first one that can be picked, 全选 and 已选 N / M count only those); 「未完结作品默认自动下载」(已完结的写「已完结作品默认自动下载」) left of 保存 in the bottom row while the class downloads (ticked for an automatic class; changing it rewrites the class default on save); changing 下载 leaves a pinned version alone; an automatic one whose 下载 now uses the other preference set shows on the 版本 row the version that set would pick from the stored list (no lookup), which the coordinator picks once saved; 保存 moves to the next unsaved one (wrapping), a saved one stays reachable, marked 「已保存」 and shown as saved, saving it again changes it; the dialog closes once all are saved, with 「已保存 N 部作品的设置」; BACK keeps nothing unsaved. The review dialog and what it opens (the list of the works, 指定版本 ›, 已播出的 N 集 ›, an intro from the list) are windows of their own, each its size (the work pages take the height of the tallest work, the version list, pick dialog and list of the works take the full height, 85% of the screen, the intro keeps its fixed height); going to one and BACK to the work switch windows without animation and without a gap (the dim stays, no blink), landing back on the control that opened it; a version's details and the version preferences stack on the version list / work page with the same frame, the panel dimmed below. Opened from the notice centre, it replaces the notice centre the same way and BACK brings the notice centre back on that entry and action. The list of the works (OK on 「N 部作品 ›」): a fixed height (the panel's; few works leave the spare height between the cells and the line at the bottom, which keeps to the bottom edge; many scroll inside by whole rows, never a half row), three columns of one-line cells, opening on the current work without scrolling earlier ones away when they fit; the current one tinted, saved ones tagged 「已保存」, 「已保存 N / M 部」 top right, the focused work's line at the bottom); OK jumps to one (focus back on 「N 部作品 ›」), long press opens its intro (「查看详情」 only, dots over the works of the list), BACK returns to the list. In the pick dialog a long press on an episode opens its intro, BACK returns with the ticks kept |
| U7 | 修改默认设置 from the notice: that class's 下载 row 只看更新 / 下载 (a line under 下载 says whether it confirms first or downloads directly); saving rewrites the notice's lines (and starts downloads that no longer need confirming) |
| U8 | Subscribe page: tabs 连载中 / 等待开播 / 已完结 with counts; the line under each card (更新到第 N 集 · 下一集… where N is the latest watchable episode, 第 N 集等待更新 for aired unwatched episodes still missing on the route — waiting, finding, no version or late — and 第 1 集等待更新 when nothing is watchable yet, 第 N 集下载中 72%, 共 N 集 · 已下载 M 集, 版本异常 / 下载失败 in the attention colour for a stuck episode, 正在更换资源 without it, 正在查找版本 / 等待查找版本 · 排第 3 位，共 9 部 for a work without a version in the selection queue, 暂无符合偏好的版本); the pause line under the tabs; the action panel's task slot shows 「正在为订阅查找版本」 while versions are being looked for (「「X」 · 已查 5/12 个数据源 · 另有 8 部排队」, 播放时暂停查找, 联网后继续, 下一部 14:20 开始, 数据源暂时无法查询，15:40 后继续), long press opens the subscribe page, no ✕ |
| U9 | Subscription detail: the version line per kind (自动 · X, 指定 · X, 正在查找版本 / 等待查找版本 · 排第 3 位，共 9 部, 暂未找到版本 or the specific mismatch reason without a repeated summary); buttons 播放 / 订阅版本 / 下载管理 / 作品详情 / 订阅设置 / 取消订阅; a pending work's top row 「确认后下载 · 待确认」 opens the review dialog on it; episode states from the design's list; OK plays or opens the intro, long press opens the episode actions; in 下载管理, deleting or redownloading downloaded episodes asks first with the confirm on top of the dialog (its own size; the dialog stays drawn and dimmed, the ticks visible), 取消 returns with the ticks kept |
| U10 | Version list: 「自动（照版本偏好）」 above the kind tabs (no row for picking episodes: choosing a version moves the unfinished episodes over and keeps the downloaded ones, tagged 「其他版本」); the title line says when the stored listing was checked (「3 小时前查的」, 「· 正在更新…」 while an expired one is relisted); tabs only for kinds that have versions (BT / 网盘 / 在线, no 全部; kinds outside the preferences after them, their versions listed unfolded and tagged 「未选择此资源类型」), opening on the kind of the version in use; the versions of that kind (choosing one pins it) (满足 first, the rest folded, excluded ones in the last row); changing the preferences does not relist; 在线 is one source a row with a chip per line (a line behind the source adds 「第 N 集」); choosing takes effect at once with a toast; a long press on a version opens its details stacked on the list with the same width and position (solid, the list dimmed below), BACK returns to the list |
| U11 | Attention notices: one per work, 「当前版本尚未更新第 N 集」 or 「下载失败 · 第 N 集」 (the title follows the earliest stuck episode), one paragraph per episode (at most two, then 「另有 N 集…」) saying what happened, what the app did for it (更换版本 / 其他版本已有 / 可播放其他版本 / 其他版本也还没有) and what can be done; actions 「选择第 N 集的资源」 when there is no release to replace or 「更换第 N 集的资源」 when there is one, 「更改版本」 (the picker lists versions with episode N and says 「更改订阅版本」 and 「更改适用于整部作品。」), 「播放第 N 集」 for updates-only; plus the device pause notice. The card says 版本异常 / 下载失败 and the subscription detail's top row opens the notice |
| U12 | Unsubscribe confirm, laid out like the 删除下载 confirm (title on the left, one row of buttons on the right: 取消, then 取消订阅): focus on 取消订阅; 「取消订阅会影响此设备上的所有用户。」 when the device has several users; up to two checks, both unticked at first: 「同时取消订阅本系列的另外 N 部作品，并关闭新作通知」 (only when other works of the series are subscribed or the series has new works on; it names just the one there is) and 「同时删除已下载的 N 集（size）」 (only when the works being unsubscribed have downloaded episodes, the series ones too once that is ticked); OK flips a check in place; the line under them says downloads are kept, or cannot be restored once 删除 is ticked; the right button reads 取消订阅, or 取消订阅并删除 (error colour) with 删除 ticked, and the row does not shift; down from the last check goes to that button. Off in 操作前确认: unsubscribes that one at once, downloads kept |
| U13 | Collection notice (one per profile, `subscription.collection`): 「N 部作品已标为在看」 / 「N 部作品已标为抛弃」 / 「N 部作品的收藏状态已更改」, the names under it; the right pane has a paragraph per side (按设置应订阅 / 按设置应取消订阅) with a row per show (at most 8 over both sides, then 「另有 N 部…」); actions 「订阅…」 (导入收藏 with those shows ticked, 「订阅 N 部」), 「取消订阅…」 (pick dialog all ticked, 「取消订阅 N 部」), 「取消这 N 部作品的订阅」, 「忽略」 last; the banner's short press is 「选择」 (opens the first side's dialog); unticked shows count as not handled and leave the notice; BACK changes nothing; downloads kept |
| U14 | 设置「订阅」: 订阅 · 未完结作品 / 已完结作品 (只看更新 / 自动下载 / 下载前确认, as stored) · 提示订阅 / 提示取消订阅的收藏状态 (exclusive lists, none ticked at first) · 主屏操作 · 操作前确认 · 版本偏好 · 导入收藏 (the line under the list says how many will start downloading). The web console 设置 → 订阅 is the same set. 版本偏好 has two tabs, 连载中 / 已完结 (opened from settings it starts on 连载中; from a work, on that work's set): 连载中 is the media preference playback uses too, 已完结 is the subscription's own (not used for playback), following the 已完结的作品 default until changed (「跟随默认 · BT、网盘优先」 when it downloads, 「跟随默认 · 同连载中」 when it only tracks updates), then 「恢复默认」; each tab: 类别 (ordered, none = any), 最低分辨率 (nothing selected when 设置「观看偏好」 ordered the resolutions some other way), 标题包含 / 排除 as stored, 「更多选源偏好 ›」 (连载中 only; opens 设置「观看偏好」), then the 下载 group (shared by both). The subscription detail's 版本偏好 line and the version list follow the work's set |
| U15 | Collection links on this TV: changing a show's collection (menu, details page, player, home screen with 「主屏操作」 = 改收藏) to a listed state subscribes or unsubscribes nothing, only adds it to the collection notice (U13). 设置「主屏操作」 = 订阅: adding on the home screen subscribes, removing a card unsubscribes, downloads kept |
| U16 | 探索页「继续观看」 with 设置「继续观看」 = 订阅的下一集: a subscribed show watched to the end turns into the next season's first episode once that season has aired; the home-screen Watch Next row follows |
| U17 | Two profiles (the walk's `profiles` lane builds a local profile 「走查 B」 and deletes it after): a work A subscribed in a confirming class is the device's at once (B sees it subscribed, in 「已查到版本」, B's collect menu shows 「订阅」 checked) and B can confirm it; once either confirms it is confirmed for everyone; subscription notices the same on both; collection changes synced in while B uses the TV go to B's collection notice only, A sees none of them; 已看过 in the subscription detail follows the current profile; the unsubscribe confirm says 「取消订阅会影响此设备上的所有用户。」. New-episode notices per profile need a real new episode (not in the walk) |
