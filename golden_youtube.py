"""Questions for the app's YouTube tests, with the Kodi add-on's answers: pretend versions of YouTube, each reply noted down."""
import io, json, random, sys, types
from urllib.error import HTTPError
from urllib.parse import parse_qsl, urlparse, unquote
sys.dont_write_bytecode = True; sys.path.insert(0, "/home/claude/plugin.video.filmandtv")
from resources.lib import concerts as C, channels as T
random.seed(9); R = random.choice; NOW = 1767000000
C.time = types.SimpleNamespace(time=lambda: NOW, sleep=lambda n: None); C.best_first = lambda p: p
ACTS = ["The Nova", "Milbern", "Björk Lund", "Gale & Co", "Aster Band", "IRIS"]
def title(): return R(["%s - Live at %s %s", "%s: %s (%s)", "%s live in %s %s", "%s %s %s", "%s | FULL CONCERT | %s [%s]"]) % (R(ACTS + ["nova", "Someone Else"]), R(["Leeds", "the O2", "GLASTONBURY", "Köln 4K"]), R(["2014", "12/08/2019", "", "31.13.2001", "1999 HD"]))
LINES = ["A great night.", "0:00 Intro", "1:02 First Song", "12:45 - Second & Third", "1:15:20 The End", "1. Opening Number", "2) Encore", "https://x.y/z", "#live", "Set list", "Subscribe!", "", "  Recorded by fans  ", "59:10 Élan", "www.shop.com", "x" * 300]
def text(): return R([None, "", "\n".join(R(LINES) for _ in range(random.randint(1, 9))), "\r\n".join(R(LINES) for _ in range(5))])
def length(): return R(["PT1H2M3S", "PT45S", "PT3M", "PT3M1S", "P1DT2H", "P0D", None, "PT20M"])
def day(back): import time; return time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(NOW - random.randint(0, back) * 3600))
def norm(url):
    u = urlparse(url); return u.netloc + u.path + "?" + "&".join(sorted("%s=%s" % p for p in parse_qsl(u.query) if p[0] != "key"))
class World:
    def __init__(self): self.log, self.videos, self.lists = {}, {}, {}
    def fetch(self, url):
        name = norm(url)
        if name not in self.log: self.log[name] = self.make(url, dict(parse_qsl(urlparse(url).query)))
        got = self.log[name]
        if "error" in got: raise HTTPError(url, got["error"], "", {}, io.BytesIO(got["body"].encode()))
        return b"x" * got["size"] if "size" in got else json.dumps(got["json"]).encode()
    def no(self, code, why=""): return {"error": code, "body": json.dumps({"error": {"errors": [{"reason": why}]}})}
    def make(self, url, q):
        u = urlparse(url); what = u.path.rsplit("/", 1)[-1]
        if u.netloc == "i.ytimg.com" or u.netloc == "ban": return R([{"size": 9000}, {"size": 900}, self.no(404)])
        if u.netloc == "www.theaudiodb.com":
            act = next((a for a in ACTS if C.simple(a) == C.simple(q["s"])), None)
            return R([{"json": {"artists": None}}, self.no(404)]) if not act else {"json": {"artists": [{"strArtist": "Not it"}, {"strArtist": act, "strArtistLogo": R([None, "L"]), "strGenre": R(["Rock", None]), "strArtistThumb": "t", "strArtistFanart": R(["f1", None]), "strArtistFanart2": R(["f2", ""]), "strArtistFanart3": "f3"}]}}
        if what == "subscriptions": return {"json": {"items": [{"snippet": {"title": c[1], "resourceId": {"channelId": c[0]}, "thumbnails": R([{}, {"high": {"url": "h"}, "default": {"url": "d"}}])}} for c in self.subs]}}
        if what == "channels": return {"json": {"items": [{"id": "UC" + "o" * 22}]}} if "forHandle" in q else {"json": {"items": [{"id": i, "brandingSettings": R([{}, {"image": {"bannerExternalUrl": "https://ban/%s=s0" % i}}])} for i in q["id"].split(",")]}}
        if what == "playlists": return {"json": {"items": [{"snippet": {"channelId": "UC" + "p" * 22}}]}}
        if what == "playlistItems":
            p = q["playlistId"]
            if p == "CONCERTS":
                n = int(q.get("pageToken", 0)); ids = self.gigs[n:n + 50]
                return {"json": dict({"items": [{"snippet": {"title": self.video(i)["title"], "description": self.video(i)["text"], "resourceId": {"videoId": i}}} for i in ids]}, **({"nextPageToken": str(n + 50)} if n + 50 < len(self.gigs) else {}))}
            if p.startswith("UULF") and p[4:6] in self.odd: return self.no(404, "playlistNotFound")
            if random.random() < .08: return self.no(R([500, 403]), "playlistItemsNotAccessible")
            self.lists.setdefault(p, []); start = len(self.videos); ids = ["v%d" % (start + n) for n in range(random.randint(0, 6))]
            for i in ids: self.video(i, "UC" + p.replace("UULF", "").replace("UU", "", 1) if p.startswith("UULF") else "UC" + p[2:])
            return {"json": {"items": [{"contentDetails": {"videoId": i, "videoPublishedAt": self.video(i)["when"]}} for i in sorted(ids, key=lambda i: self.video(i)["when"], reverse=True)]}}
        if what == "videos": return {"json": {"items": [{"id": i, "contentDetails": {"duration": self.video(i)["length"]}, "snippet": {"title": self.video(i)["title"], "channelId": self.video(i)["channel"], "channelTitle": "Ch", "publishedAt": self.video(i)["when"], "description": self.video(i)["text"] or "", "liveBroadcastContent": self.video(i)["live"], "thumbnails": {"medium": {"url": "m"}}}} for i in q["id"].split(",") if not self.video(i)["gone"]]}}
        raise AssertionError(url)
    def video(self, i, channel="UCx"): return self.videos.setdefault(i, dict(title=R([title(), title(), title(), "Private video"]), text=text(), length=length(), when=day(1500), channel=channel, live=R(["none"] * 9 + ["live"]), gone=random.random() < .1))
worlds = []
for n in range(60):
    w = World(); C.fetch = w.fetch; w.gigs = ["g%d" % i for i in range(R([3, 12, 70]))]; w.odd = R([(), ("aa", "bb")])
    w.subs = [("UC" + chr(97 + i) * 22, R(["Zed", "alpha", "Beta"]) + str(i)) for i in range(8)]
    chosen = {"g1": "IRIS"} if n % 2 else {}
    first = C.update("CONCERTS", {}, chosen, "k"); again = C.update("CONCERTS", json.loads(json.dumps(first)), chosen, "k")
    hidden = [w.subs[0][0]] if n % 3 else []; typed = R(["", "@me", "UC" + "q" * 22])
    c1 = T.update(typed, "CONCERTS", "k", {}, {}, hidden, NOW); seen = {v["id"]: 1 for v in c1["videos"][:2]}
    c1 = json.loads(json.dumps(c1)); two = json.loads(json.dumps(c1))
    for s in list(two["starts"])[:4]: two["starts"][s] = day(1500)
    c2 = T.update(typed, "CONCERTS", "k", json.loads(json.dumps(two)), seen, hidden, NOW); only = [w.subs[3][0]]
    try: late = T.latest({"id": w.subs[2][0]}, "k")
    except HTTPError: late = None
    worlds.append(dict(log=w.log, chosen=chosen, first=first, again=again, typed=typed, hidden=hidden, c1=c1, two=two, seen=list(seen), c2=c2, only=only, shown=[v["id"] for v in T.to_watch(c2, {}, [], only)], late=late, channel=w.subs[2][0]))
print(len(worlds), "worlds;", sum(len(w["first"]["videos"]) for w in worlds), "concerts;", sum(bool(v["artist"]) for w in worlds for v in w["first"]["videos"]), "with artists;", sum(len(w["c2"]["videos"]) for w in worlds), "videos")
json.dump(worlds, open("app/src/test/resources/youtube.json", "w"))
