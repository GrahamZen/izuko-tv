# BT regression on the TVs

Unit tests run the BT cache code against a fake downloader (`TestAnitorrentTorrentDownloader`). They do not cover libtorrent itself,
the file systems the TVs really have, the BT service process, Android's rules for background services, or how a finished download
is moved into the media library. So after a change in any of these areas, run this checklist on the devices before the branch goes
into main:

- `torrent/anitorrent` (Kotlin or the native library and its patch)
- `TorrentMediaCacheEngine` / `TorrentMediaCacheStorage`
- `TorrentMediaResolver`
- `TorrentServiceConnectionManager`
- cache locations and library publishing, where they touch BT

Everything goes through `scripts/bt.py` (web console + adb, no remote keys). Run `uv run --no-project python -I scripts/bt.py -h`
for its commands. The device rules in `SKILL.md` apply: register on the board, one build for everyone, never uninstall.

## Devices and passes

| Pass | Why |
|---|---|
| Shield, cache location = internal storage | Android 11, arm64. Internal storage is sdcardfs, where libtorrent rewrites holes as zeros. |
| Shield, cache location = the external drive | exFAT behind FUSE. Opening a file is expensive here (the full check), and playback downloads go to this drive too. |
| Sony, internal storage | Android 12, 32-bit `armeabi-v7a` native code. `Android/data` is mounted directly on the lower file system, so holes are real. Android 12 also restricts starting services from the background. |

The cache location can only be changed on the TV (设置 → 存储 → 缓存放在哪 → 只放新的). That takes remote keys, so ask the user
to switch it, or get their approval to press the keys.

## Before you start

```bash
B="uv run --no-project python -I .agents/skills/tv-device-test/scripts/bt.py"   # ANDROID_SERIAL / PKG pick device and package
C=.agents/skills/web-console-test/scripts/console.sh    # raw console calls; shares the console address with bt.py
$B url                      # again after every install or restart (restart does it itself)
$B hold-others              # pause other sessions' running downloads and their subscription auto-download; release-others at the end
$B caches; $B dirs          # what is on the device, and where
```

Pick the test data with `$B candidates <subject> <episode>`. It saves the list, including each candidate's page `url`, to the
state folder.

- **A single-episode torrent from mikan** (0.5–2 GB) of a current season, so it has seeders. It must be a torrent the device has
  never cached: `$B dirs` / `$B caches <subject>`. Another release group's version of an already cached episode is fine.
- **A season pack**: one torrent with many episodes.
- **A magnet link**: candidates from the `dmhy` source are magnet links. mikan candidates are `.torrent` files.

Starting BT playback always creates a cache of that episode (`CacheOnBtPlayExtension`; there is no switch for it). Later rounds
then read what the earlier round downloaded. To measure online playback from scratch again, `$B delete-subject <subject>` first.

## Cases

| # | What | How | Passes when |
|---|---|---|---|
| B1 | Stream an uncached torrent | `$B play S 01 <title words> --watch 240` | Plays. The `Starting a session in` dir is on the chosen location, and `is on location` names the same one. No stalls except while the download is slower than the video. At least one `saving resume data` during the watch, with no stall at that moment. |
| B2 | Seek while streaming | `$B seek 50 90 20` | Every seek reports `playing after`; none is `STUCK`. Record the seconds, which depend on the peers. |
| B3 | Kill mid-download | `$B restart --subject S --wait-save <dir>` | No `LOST PROGRESS` or `MISSING`. The log shows `including fastResumeFile` for the dir, then `onTorrentChecked` within seconds (no full check). `$B dirs` shows the torrent only on the chosen location. |
| B4 | Continue an unfinished cache after the restart | `$B play S 01 <title words> --cache --watch 90` | Starts within about 10 s, no stalls. |
| B5 | A paused cache stays paused | `$B pause --subject S 01`, wait 30 s, then `$B restart --subject S`, wait 60 s, then `$B resume --subject S 01` | The size stays the same while paused, across the restart too. It grows again after resuming. |
| B6 | Season pack queue | `$B cache S 03 <pack words>`, then `$B pack S 01` and `$B pack S 02`; later `$B pause --subject S 01`; then `$B restart` | A pack downloads in episode order, not in the order you add them: the log shows `Download order: … 01 … first, N waiting`. Only 01 downloads; the others stay at 0 B/s and, after a few refreshes of `$B caches`, show 排队中 (the label needs several samples with no bytes). After 01 is paused, 02 takes over. The order is the same after the restart. `pack` can answer 操作超时 and still have added the episode, so check `$B caches`. |
| B7 | Delete one episode of a pack | `$B md5 <dir> --save before` while downloads run. Delete a half-downloaded episode and a finished one (`$B delete --subject S 05`). Then `$B md5 <dir> --compare before` and `$B dirs`. | Every other episode is `unchanged` and the dir shrinks. Do one more deletion right after a `saving resume data` line for that dir, because the periodic save and the file discard share libtorrent's resume-data lock. |
| B8 | Delete the whole subject while it plays in the background | Play an episode of the pack, `$C post api/debug/nav page=Exploration` (the session stays in the background), `$B delete-subject S`, then `$B restart` | No crash (same pid until the restart). The caches are gone. After the restart the torrent dir is gone from `$B dirs`. |
| B9 | Integrity after kills, and the finished file | During one single-episode download, run B3 several times. Let it finish. With the library on, the file moves to `<drive>/Izuko/<title [bgm-id]>/` a minute or two later: wait, then find it with `$B find <words>`. Then `$B fetch-torrent <url> t.torrent`, `$B verify t.torrent <file name words> <device path>`, and play it with `$B play … --cache` + `$B seek 50 95 10 75 30`. | `all N verified`. Every seek plays again within 2–3 s. |
| B10 | The startup restore does not block | With unfinished caches on the device: `$B restart --settle 0`, then at once `$B cache …` for a new episode and `$B delete …` for another one | Both take effect while the restore is still running (`Cache restored` lines come later). After the restore the deleted one is not back, and the new one is listed once. |
| B11 | Magnet link | `$B play S 01 <title words> --source dmhy --watch 60` | The log shows a session created from a magnet URI, and it plays. |
| B13 | Picking the file in a BD pack | `$B cache S <ep> <pack words>` on a BD collection with menus, PVs and creditless OP/ED next to the episodes (e.g. 「[DBD-Raws] 约会大作战 第一季 导演剪辑版 01-12TV全集+OAD」: `menu/[…][menu][D1][01]` parses as episode 01 and comes before the episodes in the torrent) for two episodes | `Selected file to download` names the episode itself (hundreds of MB), never `menu/`, `PV`, `NCOP` / `NCED` (`TorrentVideoOrder`: extras last, the larger first among files of the same episode) |
| B14 | BT downloads yield to playback | While other BT caches download (a subscription's too), play a BT episode that stalls or runs low on buffer (on the Shield most BT playback stalls at the start) | app.log: `BT downloads yield to playback (subject … episode …, buffered ahead …ms, stalled=…): paused N […]; not paused: playing […], not downloading or awaiting torrent info […]`, then `BT downloads resume after yielding to playback for Ns (…)` once the buffer is back at 30 s, playback is paused, or the player is left. The paused caches still read 下载中 (not 已暂停); the subscription log (`api/debug/prep`) has `download-yielding` / `download-yield-over` for its downloads and none of them turns STUCK for the time it yielded. The episode being played is never paused |
| B12 | BT service started from the background (Android 12+) | The subscription auto-download tests | With 「退出后保留」 on, the service connects while the app is in the background and the episode starts downloading. With it off, the subscription does not ask for the service while the app is in the background (`SourcePrepService` asks for the background service only when 「退出后保留」 is on): nothing starts, nothing fails, and the download starts as soon as the app is in front again. Android 14+ also freezes a cached process about 10 s after it leaves the screen. |

Full-check speed matters when you touch `libtorrent.patch` or disk reads. A torrent killed before it ever saved resume data
gets checked in full at the next start. For how to reproduce that and the numbers before and after, see the 11-01 notes in the
anitorrent memory (`project-anitorrent-native-rebuild.md`).

## Reference results (Shield, debug2, external drive, 11-01)

| Case | Result |
|---|---|
| B1 | About 50 s from selection to the first frame. Once the session opened, it found the file in 3 s, then waited about 25 s for the first and last pieces from peers. 4 min with 0 stalls. |
| B3 | 147.0 MB before the kill, 148.0 MB after. |
| B4 | Starts in 5 s; 90 s with 0 stalls. |
| B9 | All 1948 pieces verified after several kills; seeks in the local file take 2–3 s. |
| Full check | About 40 MB/s with the patched native library, 2 MB/s without it. |

Sony (debug2 `armeabi-v7a` without AOT, internal storage, 11-01; full record in
`D:/Documents/izuko-test-logs/20261101-sony-bt-regression/README.md`):

| Case | Result |
|---|---|
| Searching | Finding the BT candidates with every source enabled takes over 2 minutes. |
| B1 | Plays 70 s after selection. |
| B3 | The restore loads the saved resume data and finishes its check within the same second. |
| B4 | Starts in 16 s. |
| B7 | Holes are really punched: a deleted episode keeps 3–4 MB on disk. |
| B9 | Seeks in the local file take 3–7 s. |
| B10 | Cannot be exercised here: with resume data the restore takes about a second. |

## Afterwards

- `$B release-others`, then delete the test caches (`$B delete-subject …`).
- Delete your row on the board.
- Run `$B save-logs D:/Documents/izuko-test-logs/<date>-<device>-bt-regression` and write the results, with that folder, into the
  memory note of the change.
