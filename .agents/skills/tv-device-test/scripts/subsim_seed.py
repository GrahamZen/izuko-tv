"""BT 那一半 (subsim.py 起它), 都在工作目录里:

    subsim_seed.py make <工作目录>    照 releases.in.json 做种子: bt/<infohash>.torrent + seed/<文件> (硬链接到样片 base.mp4 / base.mkv), 结果写 releases.json
    subsim_seed.py seed <工作目录>    给 bt/ 下每个种子做种, 只听 127.0.0.1:6999 (电视经 adb reverse 连进来), 新出现的自动加上

一条里 `seed`: "none" = 没人做种 (磁力拿不到种子信息), 数字 = 限多少 KB/s; `free` 那一刻起放开.
"""
import json
import os
import sys
import time
from pathlib import Path

import libtorrent as lt

H = Path(sys.argv[2])
(H / "bt").mkdir(exist_ok=True); (H / "seed").mkdir(exist_ok=True)


def make():
    out = []
    for r in json.loads((H / "releases.in.json").read_text("utf-8")):
        f = H / "seed" / r["file"]
        if not f.exists():
            os.link(H / ("base" + f.suffix), f)
        fs = lt.file_storage()
        lt.add_files(fs, str(f))
        t = lt.create_torrent(fs, 1024 * 1024, flags=lt.create_torrent.v1_only)
        t.add_tracker("http://127.0.0.1:8899/announce")
        t.set_comment(r["title"])
        lt.set_piece_hashes(t, str(H / "seed"))
        data = lt.bencode(t.generate())
        h = str(lt.torrent_info(lt.bdecode(data)).info_hash())
        (H / "bt" / f"{h}.torrent").write_bytes(data)
        out.append({**r, "infohash": h, "size": f.stat().st_size})
    (H / "releases.tmp").write_text(json.dumps(out, ensure_ascii=False, indent=1), "utf-8")
    os.replace(H / "releases.tmp", H / "releases.json")
    print(len(out), "torrents")


def seed():
    port = sys.argv[3] if len(sys.argv) > 3 else "6999"  # the TV reaches it as 6999 through adb reverse
    s = lt.session({"listen_interfaces": f"127.0.0.1:{port}", "enable_dht": False, "enable_lsd": False, "enable_upnp": False, "enable_natpmp": False, "alert_mask": 0,
                    "allow_multiple_connections_per_ip": True})
    got, applied = {}, {}
    while True:
        for f in (H / "bt").glob("*.torrent"):
            if f.stem in got:
                continue
            p = lt.add_torrent_params()
            p.ti, p.save_path = lt.torrent_info(str(f)), str(H / "seed")
            p.flags |= lt.torrent_flags.seed_mode
            p.flags &= ~lt.torrent_flags.auto_managed
            p.flags &= ~lt.torrent_flags.paused
            got[f.stem] = s.add_torrent(p)
        for r in json.loads((H / "releases.json").read_text("utf-8")):
            t, v = got.get(r["infohash"]), "" if r.get("free") and time.strftime("%Y-%m-%d %H:%M:%S") >= r["free"] else r.get("seed", "")
            if t is None or applied.get(r["infohash"], "") == v:
                continue
            applied[r["infohash"]] = v
            if v == "none":
                t.pause()
            else:
                t.resume()
                t.set_upload_limit(int(v) * 1024 if v else -1)
        time.sleep(3)


make() if sys.argv[1] == "make" else seed()
