"""假服务器 (subsim.py 起它): 应用 (debug 包的「请求转给假服务器」开关) 把每个请求转到这里, 原来的域名在 X-Izuko-Origin 里.
平时照原样替它去取; 只改 world.json 写的那几处: 作品的开播日期与分集、播出时刻表、系列关系表、资源站上什么时候出什么、站点什么时候不通.
账号是造的 (fake_dev), 真账号的令牌一概不转出去, 写收藏 / 写看过只改工作目录里的 user.json.

    subsim_server.py <工作目录> [端口]

world.json 每个请求都重读, 改完当场生效. 时刻写本地时间 "2026-12-16 18:30:00".
"""
import asyncio, datetime as dt, email.utils, html, json, re, sys, time, urllib.parse, hashlib, base64
from pathlib import Path
from aiohttp import web, ClientSession, ClientTimeout, TCPConnector

HERE = Path(sys.argv[1])
WORLD, USER, LOG = HERE / "world.json", HERE / "user.json", HERE / "requests.jsonl"
PORT = int(sys.argv[2]) if len(sys.argv) > 2 else 8899
TV_PORT = 8899  # the port the TV reaches this server on (adb reverse), whatever PORT is here: for every address in an answer
JST = dt.timezone(dt.timedelta(hours=9)); CST = dt.timezone(dt.timedelta(hours=8))
HOP = {"connection", "keep-alive", "transfer-encoding", "te", "trailer", "upgrade", "proxy-authorization", "proxy-authenticate",
       "host", "content-length", "accept-encoding", "x-izuko-origin", "content-encoding"}
KNOWN = re.compile(r"bgm\.tv|bangumi|mikan|garden|dmhy|nyaa|jsdelivr|github|gh-proxy|ghfast|creamycake|lain|tmdb|themoviedb|dandanplay|workers\.dev|bgmstat|ry\.mk|izuko")
BGM = re.compile(r"(^|\.)(bgm\.tv|bangumi\.tv|chii\.in)$")
ME_ID, ME_NAME = 990000001, "fake_dev"
delayed = set()
peers = {}  # infohash hex -> {(ip, port): 最近一次报到}


def world():
    w = json.loads(WORLD.read_text("utf-8"))
    w["_t0"] = dt.datetime.strptime(w["t0"], "%Y-%m-%d %H:%M:%S").astimezone()
    return w


def at(w, text):
    if text is None: return None
    m = re.fullmatch(r"([+-])(\d+)([mhd])", text)
    if m:
        n = int(m[2]) * {"m": 60, "h": 3600, "d": 86400}[m[3]]
        return w["_t0"] + dt.timedelta(seconds=n if m[1] == "+" else -n)
    return dt.datetime.fromisoformat(text).astimezone()


def now(): return dt.datetime.now().astimezone()


def user():
    return json.loads(USER.read_text("utf-8")) if USER.exists() else {"collections": {}, "watched": {}}


def save_user(u): USER.write_text(json.dumps(u, ensure_ascii=False, indent=1), "utf-8")


def log(**kw):
    kw["at"] = now().strftime("%m-%d %H:%M:%S.%f")[:-3]
    with LOG.open("a", encoding="utf-8") as f: f.write(json.dumps(kw, ensure_ascii=False) + "\n")


# ---------------------------------------------------------------- 造的作品
def stage(w, s):
    """这部作品此刻的样子: stages 里时刻已到的依次盖上去 (改期、补分集)"""
    cur = {k: v for k, v in s.items() if k != "stages"}
    for st in s.get("stages", []):
        if now() >= at(w, st["at"]): cur.update({k: v for k, v in st.items() if k != "at"})
    return cur


def ep_times(w, cur):
    """第 n 集的播出时刻 (没写时刻表的为 None)"""
    if not cur.get("begin"): return None
    b = at(w, cur["begin"]); step = dt.timedelta(minutes=cur.get("every_minutes", 7 * 24 * 60))
    k, d = cur.get('shift_from', 10**6), dt.timedelta(days=cur.get('shift_days', 0))
    return lambda i: b + step * i + (d if i + 1 >= k else dt.timedelta())


def bgm_day(t):
    """Bangumi 写的播出日期: 日本时间凌晨 5 点前的算前一天 (深夜档照节目表)"""
    j = t.astimezone(JST); return (j - dt.timedelta(hours=5)).date()


def jst_day(t): return t.astimezone(JST).date()


def subject_date(w, cur):
    if "date" in cur: return cur["date"]           # 可以写死, "" = 未定
    t = ep_times(w, cur); return jst_day(t(0)).isoformat() if t else None


def patch_episodes(w, cur, data):
    t = ep_times(w, cur); n = cur.get("episodes_listed")
    if n is not None: data = data[:n]
    for i, e in enumerate(data):
        ep = e.get("episode", e)
        if cur.get("episodes_dated", True) and t: ep["airdate"] = jst_day(t(i)).isoformat()
        elif not cur.get("episodes_dated", True): ep["airdate"] = ""
    return data


def release_items(w):
    """资源站上此刻该有的造的条目 (新的在前)"""
    out = []
    for r in json.loads((HERE / "releases.json").read_text("utf-8")):
        t = at(w, r["at"])
        if now() >= t and (not r.get('until') or now() < at(w, r['until'])): out.append((t, r))
    return sorted(out, key=lambda x: x[0], reverse=True)


def recent(items):
    """What a site-wide list shows: the last day (the app asks a list that covers days only every two hours)"""
    return [x for x in items if (now() - x[0]).total_seconds() < 86400]


def sha_hex(r): return r["infohash"]
def magnet(r): return "magnet:?xt=urn:btih:" + base64.b32encode(bytes.fromhex(sha_hex(r))).decode() + "&dn=&tr=" + urllib.parse.quote(f"http://127.0.0.1:{TV_PORT}/announce", safe="")


def rss_item(site, t, r):
    title = html.escape(r["title"], quote=False); size = r["size"]; mb = f"{size / 1048576:.1f}MB"; h = sha_hex(r)
    if site == "mikan":
        when = t.astimezone(CST).strftime("%Y-%m-%dT%H:%M:%S")
        return (f'<item><guid isPermaLink="false">{title}</guid><link>https://mikanani.me/Home/Episode/{h}</link><title>{title}</title>'
                f'<description>{title}[{mb}]</description><torrent xmlns="https://mikanani.me/0.1/"><link>https://mikanani.me/Home/Episode/{h}</link>'
                f'<contentLength>{size}</contentLength><pubDate>{when}</pubDate></torrent><enclosure type="application/x-bittorrent" length="{size}" '
                f'url="http://127.0.0.1:{TV_PORT}/bt/{h}.torrent" /></item>')
    if site == "garden":
        return (f'<item><title>{title}</title><link>https://animes.garden/detail/mikan/{h}</link><guid isPermaLink="true">https://animes.garden/detail/mikan/{h}</guid>'
                f'<pubDate>{email.utils.format_datetime(t.astimezone(dt.timezone.utc), usegmt=True)}</pubDate><enclosure url="{html.escape(magnet(r))}" length="{size}" type="application/x-bittorrent"/></item>')
    return (f'<item><title><![CDATA[{r["title"]}]]></title><link>http://share.dmhy.org/topics/view/{int(h[:7], 16)}_x.html</link>'
            f'<pubDate>{email.utils.format_datetime(t.astimezone(CST))}</pubDate><description><![CDATA[]]></description><enclosure url="{html.escape(magnet(r))}" '
            f'length="1" type="application/x-bittorrent" ></enclosure><author><![CDATA[x]]></author><guid isPermaLink="true" >http://share.dmhy.org/topics/view/{int(h[:7], 16)}_x.html</guid>'
            f'<category domain="http://share.dmhy.org/topics/list/sort_id/2" ><![CDATA[動畫]]></category></item>')


def add_items(body, site, items):
    xml = "".join(rss_item(site, t, r) for t, r in items)
    i = body.find("<item>")
    if i < 0: i = body.find("</channel>")
    return body if i < 0 or not xml else body[:i] + xml + body[i:]


def matches(r, words):
    """站上的搜索: 每个词都在标题里 (不分大小写)"""
    return all(x.lower() in r["title"].lower() for x in words if x)


# ---------------------------------------------------------------- 按域名与路径接管
def faults(w, host, path):  # path 带着查询串, 能只让某一部的搜索不通
    for f in w.get("faults", []):
        if re.search(f["host"], host) and re.search(f.get("path", ""), path) and now() >= at(w, f["from"]) and (f.get("until") is None or now() < at(w, f["until"])): return f


def by_id(w, i): return w["subjects"].get(str(i))


async def respond(request, w, origin, host, path, q, body):
    """造的完整答复; 不归这里管的返回 None"""
    m = request.method
    if BGM.search(host):
        if path in ("/v0/me", "/p1/me"):
            av = {k: "https://lain.bgm.tv/pic/user/l/icon.jpg" for k in ("large", "medium", "small")}
            if path == "/v0/me": return {"avatar": av, "sign": "", "url": "https://bgm.tv/user/" + ME_NAME, "username": ME_NAME, "nickname": "假用户", "id": ME_ID, "user_group": 10, "reg_time": "2026-12-16T00:00:00+08:00"}
            return {"id": ME_ID, "username": ME_NAME, "nickname": "假用户", "avatar": av, "sign": "", "group": 10, "joinedAt": 1797400000, "site": "", "location": "", "bio": "", "permissions": {}, "unreadNotice": 0}
        u = user()
        if path == "/p1/collections/subjects" and m == "GET":
            typ = q.get("type"); ids = [i for i, c in sorted(u["collections"].items(), key=lambda x: -x[1]["updatedAt"]) if not typ or str(c["type"]) == typ]
            o, l = int(q.get("offset", 0)), int(q.get("limit", 20)); data = []
            for i in ids[o:o + l]:
                s = json.loads((await fetch("GET", "https://next.bgm.tv", f"/p1/subjects/{i}", {}, {}, None))[2]); patch_subject(w, s); s["interest"] = interest(u, i); data.append(s)
            return {"data": data, "total": len(ids)}
        g = re.fullmatch(r"/v0/users/-/collections/(\d+)/episodes", path)
        if g and m == "GET":
            i = g[1]; raw = json.loads((await fetch("GET", "https://api.bgm.tv", "/v0/episodes", {"subject_id": i, "limit": q.get("limit", "100"), "offset": q.get("offset", "0")}, {}, None))[2])
            eps = raw.get("data", []);  s = by_id(w, i)
            if s: eps = patch_episodes(w, stage(w, s), eps)
            seen = set(u["watched"].get(i, []))
            return {"data": [{"episode": e, "type": 2 if e["id"] in seen else 0, "updated_at": 0} for e in eps], "total": len(eps) if s else raw.get("total", len(eps)), "limit": 100, "offset": int(q.get("offset", 0))}
        if m not in ("GET", "HEAD"):
            if "/search/" in path: return None
            b = json.loads(body or b"{}") if body else {}
            g = re.fullmatch(r"/(?:p1/collections/subjects|v0/users/-/collections)/(\d+)", path)
            if g:
                c = u["collections"].setdefault(g[1], {"type": 3}); c.update({k: v for k, v in b.items() if k in ("type", "rate")}); c["updatedAt"] = int(time.time()); save_user(u); return {}
            g = re.fullmatch(r"/v0/users/-/collections/(\d+)/episodes", path)
            if g:
                have = set(u["watched"].get(g[1], [])); ids = set(b.get("episode_id", []))
                u["watched"][g[1]] = sorted(have | ids if b.get("type") == 2 else have - ids); save_user(u); return 204
            log(origin=origin, path=path, note="没接住的写请求, 没转出去", body=b); return 204
        if re.search(r"/users/|/collections", path): log(origin=origin, path=path, note="没接住的个人数据请求, 没转出去"); return 404
        if re.fullmatch(r"/oauth/.*", path): log(origin=origin, path=path, note="登录请求没转出去"); return 403
    if w.get("bt_local") and (res := local_site(w, host, path, q)) is not None: return res
    if re.search(r"mikan(ime\.tv|ani\.me)$", host):
        g = re.fullmatch(r"/home/bangumi/(\d+)", path, re.I)
        for i, s in w["subjects"].items():
            cur = stage(w, s)
            if g and str(cur.get("mikan")) == g[1]:
                return web.Response(text=f'<html><body><p class="bangumi-info">Bangumi番组计划链接：<a class="w-other-c" href="https://bgm.tv/subject/{i}">https://bgm.tv/subject/{i}</a></p></body></html>', content_type="text/html")
            if path.lower() == "/rss/bangumi" and q.get("bangumiId") == str(cur.get("mikan")):
                items = [x for x in release_items(w) if x[1]["subject"] == i and "mikan" in x[1]["sites"]]
                return web.Response(text=add_items(f'<?xml version="1.0" encoding="utf-8"?><rss version="2.0"><channel><title>Mikan Project - {cur["name"]}</title></channel></rss>', "mikan", items), content_type="text/xml")
    return None


def local_site(w, host, path, q):
    """资源站的搜索、最新列表全由这里答: 只有造的条目"""
    low = path.lower(); items = release_items(w); rss = lambda site, xs: web.Response(text=add_items('<?xml version="1.0" encoding="utf-8"?><rss version="2.0"><channel><title>fake</title></channel></rss>', site, [x for x in xs if site in x[1]["sites"]]), content_type="text/xml")
    html_page = lambda b="": web.Response(text=f"<html><body>{b}</body></html>", content_type="text/html")
    if re.search(r"mikan(ime\.tv|ani\.me)$", host):
        if low == "/rss/classic": return rss("mikan", recent(items))
        if low == "/rss/search": return rss("mikan", [x for x in items if matches(x[1], q.get("searchstr", "").split())])
        if low == "/home/search":
            k = q.get("searchstr", "").strip(); add = "".join(f'<li><a href="/Home/Bangumi/{c["mikan"]}" target="_blank"><div class="an-info"><div class="an-info-group"><div class="an-text" title="{c["name"]}">{c["name"]}</div></div></div></a></li>' for c in (stage(w, s) for s in w["subjects"].values()) if c.get("mikan") and k and any(k in n for n in (c["name"], c["name_ja"])))
            return html_page(f'<ul class="list-inline an-ul">{add}</ul>')
        return None if low.startswith(("/home/bangumi/", "/rss/bangumi")) else html_page()
    if "garden" in host and path == "/feed.xml":
        words = [q["search"]] if q.get("search") else [x for f in json.loads(q.get("filter") or "[]") for x in f.get("search", []) if x]
        return rss("garden", [x for x in items if not words or any(matches(x[1], k.split()) for k in words)])
    if "dmhy.org" in host: return rss("dmhy", [x for x in items if matches(x[1], q.get("keyword", "").split())]) if path.endswith(".xml") else html_page()
    return None


def interest(u, i):
    c = u["collections"][str(i)]
    return {"id": int(i), "rate": c.get("rate", 0), "type": c["type"], "comment": "", "tags": [], "epStatus": len(u["watched"].get(str(i), [])), "volStatus": 0, "private": False, "updatedAt": c["updatedAt"]}


def patch_subject(w, d):
    """p1 与 v0 的条目: 开播日期"""
    s = by_id(w, d.get("id"))
    if not s: return False
    date = subject_date(w, stage(w, s))
    if date is None: return False
    if "airtime" in d:
        y, mo, da = (int(x) for x in date.split("-")) if date else (0, 0, 0)
        d["airtime"] = {"date": date or "0000-00-00", "month": mo, "weekday": dt.date(y, mo, da).isoweekday() if date else 0, "year": y}
        for box in d.get("infobox", []):
            if box["key"] in ("放送开始", "开始") and date: box["values"] = [{"v": f"{y}年{mo}月{da}日"}]
    if "date" in d: d["date"] = date or None
    return True


def transform(w, host, path, q, text):
    """改真站答回来的; 没改返回 None"""
    if BGM.search(host):
        if re.fullmatch(r"/(p1|v0)/subjects/\d+", path):
            d = json.loads(text); u = user(); hit = patch_subject(w, d)
            if path.startswith("/p1") and str(d.get("id")) in u["collections"]: d["interest"] = interest(u, d["id"]); hit = True
            return json.dumps(d, ensure_ascii=False) if hit else None
        if path == "/v0/episodes" and by_id(w, q.get("subject_id")):
            d = json.loads(text); d["data"] = patch_episodes(w, stage(w, by_id(w, q["subject_id"])), d["data"]); d["total"] = len(d["data"]); return json.dumps(d, ensure_ascii=False)
        g = re.fullmatch(r"/p1/subjects/(\d+)/episodes", path)
        if g and by_id(w, g[1]): log(path=path, note="p1 分集接口还没改, 照原样给了")
        return None
    if path.endswith("/bgm-anime.tsv") or path.endswith("/bgm-series-graph.tsv"):
        lines = text.split("\n"); ids = {i: stage(w, s) for i, s in w["subjects"].items()}; hit = False
        for k, l in enumerate(lines):
            c = l.split("\t")
            if c[0] in ids and len(c) > 4 and ids[c[0]].get("in_table", True):
                date = ids[c[0]].get('table_date', subject_date(w, ids[c[0]]))
                if date is not None: c[3] = date; lines[k] = "\t".join(c); hit = True
        return "\n".join(lines) if hit else None
    g = re.search(r"/data/items/(\d{4})/(\d{2})\.json$", path)
    if g:
        d = [x for x in json.loads(text) if not any(s.get("site") == "bangumi" and s.get("id") in w["subjects"] for s in x["sites"])]
        for i, s in w["subjects"].items():
            cur = stage(w, s); t = ep_times(w, cur)
            if not t or not cur.get("in_schedule", True): continue
            b = t(0).astimezone(dt.timezone.utc)
            if f"{b:%Y-%m}" != f"{g[1]}-{g[2]}": continue
            utc = lambda t: t.strftime("%Y-%m-%dT%H:%M:%S.000Z")
            iso = utc(b); sites = [{"site": site, "id": "", "begin": utc(b + dt.timedelta(minutes=m))} for site, m in cur.get("site_begins", {}).items()]
            d.append({"title": cur["name_ja"], "titleTranslate": {"zh-Hans": [cur["name"]]}, "type": "tv", "lang": "ja", "officialSite": "", "begin": iso, "broadcast": f"R/{iso}/P7D", "end": "", "comment": "", "sites": [{"site": "bangumi", "id": i}] + sites})
        return json.dumps(d, ensure_ascii=False)
    if re.search(r"mikan(ime\.tv|ani\.me)$", host):
        low = path.lower(); items = [x for x in release_items(w) if "mikan" in x[1]["sites"]]
        if low == "/rss/classic": return add_items(text, "mikan", recent(items))
        if low == "/rss/search": return add_items(text, "mikan", [x for x in items if matches(x[1], q.get("searchstr", "").split())])
        if low == "/home/search":
            add = ""
            for i, s in w["subjects"].items():
                cur = stage(w, s)
                if cur.get("mikan") and q.get("searchstr", "").strip() and any(q["searchstr"].strip() in n for n in (cur["name"], cur["name_ja"])):
                    add += f'<li><a href="/Home/Bangumi/{cur["mikan"]}" target="_blank"><div class="an-info"><div class="an-info-group"><div class="an-text" title="{cur["name"]}">{cur["name"]}</div></div></div></a></li>'
            if not add: return None
            k = text.find('<ul class="list-inline an-ul"')
            return text.replace("</body>", f'<ul class="list-inline an-ul">{add}</ul></body>', 1) if k < 0 else text[:text.find(">", k) + 1] + add + text[text.find(">", k) + 1:]
        return None
    if "animes.garden" in host or "garden.breadio" in host:
        if path == "/feed.xml": return add_items(text, "garden", [x for x in (release_items(w) if q.get("search") else recent(release_items(w))) if "garden" in x[1]["sites"] and matches(x[1], q.get("search", "").split())])
    if "dmhy.org" in host and path == "/topics/rss/rss.xml":
        return add_items(text, "dmhy", [x for x in (release_items(w) if q.get("keyword") else recent(release_items(w))) if "dmhy" in x[1]["sites"] and matches(x[1], q.get("keyword", "").split())])
    return None


session = None
async def fetch(method, origin, path, query, headers, body):
    url = origin + path + (("?" + (query if isinstance(query, str) else urllib.parse.urlencode(query))) if query else "")
    from yarl import URL
    async with session.request(method, URL(url, encoded=True), headers=headers, data=body, allow_redirects=False) as r:
        return r.status, r.headers.copy(), await r.read()


async def handle(request):
    origin = request.headers.get("X-Izuko-Origin"); path = request.rel_url.raw_path; raw_q = request.rel_url.raw_query_string
    if path == "/announce": return announce(request)
    if path.startswith("/bt/"):
        slow = next((r.get("torrent_delay", 0) for r in json.loads((HERE / "releases.json").read_text("utf-8")) if r["infohash"] == path[4:-8]), 0)
        log(note="torrent file", path=path, delay=slow)
        if slow and path not in delayed: delayed.add(path); await asyncio.sleep(slow)
    if path.startswith("/bt/"): return web.FileResponse(HERE / "bt" / path[4:]) if (HERE / "bt" / path[4:]).exists() else web.Response(status=404)
    if path == "/__peers": return web.json_response({h: [[ip, p, int(time.time() - t)] for (ip, p), t in v.items()] for h, v in peers.items()})
    if not origin: return web.Response(text="fake server: no X-Izuko-Origin", status=400)
    w = world(); host = urllib.parse.urlsplit(origin).hostname; q = dict(urllib.parse.parse_qsl(raw_q, keep_blank_values=True)); started = time.time()
    body = await request.read()
    rec = dict(**({"h": {k: v[:120] for k, v in request.headers.items() if k.lower() not in ("authorization", "cookie")}} if "feed.xml" in path else {}), m=request.method, origin=origin, path=urllib.parse.unquote(path), q=urllib.parse.unquote(raw_q)[:200])
    f = faults(w, host, rec["path"] + "?" + rec["q"])
    if f:
        log(**rec, status=f["mode"], fault=True)
        if f["mode"] == "delay": await asyncio.sleep(f.get("seconds", 20)); f = None
    if f:
        if f["mode"] == "timeout": await asyncio.sleep(f.get("seconds", 60)); return web.Response(status=504)
        if f["mode"] == "reset": request.transport.abort(); return web.Response()
        if f["mode"] == "garbage": return web.Response(text="<html><body>Just a moment...</body></html>", content_type="text/html")
        return web.Response(status=int(f["mode"]), text="blocked", headers=f.get("headers"))
    made = await respond(request, w, origin, host, path, q, body)
    if made is not None:
        res = web.Response(status=made) if isinstance(made, int) else web.json_response(made) if isinstance(made, dict) else made
        log(**rec, status=res.status, made=True); return res
    if w.get("quiet") and not KNOWN.search(host):
        log(**rec, status=200, quiet=True); return web.Response(text="<html><body></body></html>", content_type="text/html")
    if w.get("garden_latest_local") and "garden" in host and path == "/feed.xml" and not q.get("search") and not any(x for f in json.loads(q.get("filter") or "[]") for x in f.get("search", [])):  # 最新列表: 真站会拒应用的这个请求, 由这里代答
        log(**rec, status=200, made=True); return web.Response(text=add_items('<?xml version="1.0" encoding="UTF-8"?><rss version="2.0"><channel><title>最新动画资源</title></channel></rss>', "garden", [x for x in release_items(w) if "garden" in x[1]["sites"]]), content_type="text/xml")
    if w.get("quiet") and "nyaa" in host:
        log(**rec, status=200, quiet=True); return web.Response(text='<?xml version="1.0" encoding="utf-8"?><rss version="2.0"><channel><title>n</title></channel></rss>', content_type="text/xml")
    headers = {k: v for k, v in request.headers.items() if k.lower() not in HOP}
    if BGM.search(host): headers.pop("Authorization", None); headers.pop("Cookie", None)
    try:
        status, rh, data = await fetch(request.method, origin, path, raw_q, headers, body or None)
    except Exception as e:
        log(**rec, status="upstream " + type(e).__name__); request.transport.abort(); return web.Response(status=502)
    touched = False
    if status == 200 and request.method == "GET" and len(data) < 12_000_000:
        try:
            t = transform(w, host, path, q, data.decode("utf-8"))
            if t is not None: data = t.encode("utf-8"); touched = True
        except UnicodeDecodeError: pass
        except Exception as e: log(**rec, note=f"改写出错 {e!r}")
    log(**rec, status=status, ms=int((time.time() - started) * 1000), **({"touched": True} if touched else {}))
    out = web.Response(status=status, body=data)
    for k, v in rh.items():
        if k.lower() not in HOP: out.headers.add(k, v) if k.lower() == "set-cookie" else out.headers.__setitem__(k, v)
    return out


def bencode(o):
    if isinstance(o, int): return b"i%de" % o
    if isinstance(o, bytes): return b"%d:" % len(o) + o
    if isinstance(o, str): return bencode(o.encode())
    if isinstance(o, dict): return b"d" + b"".join(bencode(k) + bencode(o[k]) for k in sorted(o)) + b"e"


def announce(request):
    """BT 的 tracker: 给的是 127.0.0.1:6999, 电视经 adb reverse 连到电脑上的 seed.py"""
    q = dict(p.split("=", 1) for p in request.rel_url.raw_query_string.split("&") if "=" in p)
    h = urllib.parse.unquote_to_bytes(q["info_hash"]).hex(); tv = request.remote
    if q.get("event") == "stopped": peers.get(h, {}).pop((tv, int(q["port"])), None)
    else: peers.setdefault(h, {})[(tv, int(q["port"]))] = time.time()
    log(note="tracker", infohash=h, port=q["port"], event=q.get("event"), left=q.get("left"))
    return web.Response(body=bencode({"interval": 60, "complete": 1, "incomplete": 1, "peers": bytes([127, 0, 0, 1]) + (6999).to_bytes(2, "big")}))


async def start(app):
    global session
    session = ClientSession(timeout=ClientTimeout(total=60), connector=TCPConnector(limit=60))


app = web.Application(client_max_size=64 * 1024 * 1024); app.on_startup.append(start); app.router.add_route("*", "/{p:.*}", handle)
if __name__ == "__main__": web.run_app(app, host="127.0.0.1", port=PORT, print=lambda *_: print("fake server on", PORT, flush=True))
