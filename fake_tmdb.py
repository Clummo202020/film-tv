"""A pretend TMDB for the trial."""
import json
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import parse_qs, urlparse
D = "/sdcard/Movies/"
FILMS = {501: ("Silver Lake", "2022-03-04", 0), 502: ("Silver Lake", "1985-01-01", 4), 25: ("Marsh House 2", "2015-01-01", 4)}
P = "http://10.0.2.2:8000/pic/"
GIGS = [("g1", "The Lanterns - Live at Harbour Hall 12/08/2019", "A homecoming show.\n0:00 Intro\n1:10 Salt Road\n6:30 Low Water\n1:20:00 The End"), ("g2", "Mara Quill: Full Concert (2021)", "Filmed by the crowd."), ("g3", "The Lanterns live in Leeds 2023", ""), ("g4", "Private video", "")]
SUBS = [("UC" + c * 22, n, k) for c, n, k in (("a", "Workshop Diaries", 1), ("b", "Night Trains", 2), ("c", "Quiet Kitchen", 6), ("d", "Salt & Smoke", 5))]
def tube(p, q):
    """A reply, or a number for an error."""
    import time
    ago = lambda days: time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(time.time() - days * 86400 - 60))
    what = p.rsplit("/", 1)[-1]
    if "theaudiodb" in p: return {"artists": [{"strArtist": "The Lanterns", "strArtistLogo": P + "l3.png", "strGenre": "Folk Rock", "strArtistFanart": P + "f4.jpg", "strArtistFanart2": P + "f5.jpg"}]} if "antern" in q["s"][0] else {"artists": None}
    if "deezer" in p: return {"data": []}
    if what == "playlists": return {"items": [{"snippet": {"channelId": "UC" + "z" * 22}}]}
    if what == "subscriptions": return {"items": [{"snippet": {"title": n, "resourceId": {"channelId": i}, "thumbnails": {"high": {"url": P + "p%d.jpg" % k}}}} for i, n, k in SUBS[:3]]}
    if what == "search": return {"items": [{"snippet": {"channelId": "UC" + "d" * 22, "title": "Salt & Smoke", "description": "Slow cooking by the sea, every Friday."}}, {"snippet": {"channelId": "UC" + "e" * 22, "title": "Salt Flats Racing", "description": ""}}]}
    if what == "channels" and q["part"] == ["snippet"]: return {"items": [{"id": "UC" + "z" * 22, "snippet": {"title": "Andy's TV", "description": ""}}]}
    if what == "channels": return {"items": [{"id": i, "brandingSettings": {"image": {"bannerExternalUrl": P + "f%d.jpg" % k}}} for i, n, k in SUBS[:2]]}
    if what == "playlistItems":
        l = q["playlistId"][0]
        if l.startswith("PL"): return {"items": [{"snippet": {"title": t, "description": d, "resourceId": {"videoId": i}}} for i, t, d in GIGS]}
        if l.startswith("UU") and not l.startswith("UULF"): return {"items": [{"contentDetails": {"videoId": "%s%d" % (l[2], n), "videoPublishedAt": ago(n + ord(l[2]) - 97)}} for n in range(3)]}
    if what == "videos":
        ids = q["id"][0].split(",")
        if ids[0].startswith("g"): return {"items": [{"id": i, "contentDetails": {"duration": "PT1H22M"}} for i in ids]}
        return {"items": [{"id": i, "contentDetails": {"duration": "PT18M30S"}, "snippet": {"title": ["Restoring a harbour crane", "Why the line was closed", "One pan, forty minutes", "Brisket on the beach"][ord(i[0]) - 97] + ", part %d" % (3 - int(i[1])), "description": "This week: a look at how it was done.\nhttps://example.com", "channelId": "UC" + i[0] * 22, "channelTitle": SUBS[ord(i[0]) - 97][1], "publishedAt": ago(int(i[1]) + ord(i[0]) - 97), "liveBroadcastContent": "none", "thumbnails": {"high": {"url": P + "f%d.jpg" % (3 + ord(i[0]) - 97)}}}} for i in ids]}
    return None
class H(BaseHTTPRequestHandler):
    def log_message(self, *a): open("asked.txt", "a").write(self.path.split("api_key")[0] + "\n")
    def send(self, code, data):
        self.send_response(code); self.send_header("Content-Length", str(len(data))); self.end_headers(); self.wfile.write(data)
    def do_POST(self):
        self.log_message(); body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        if self.path == "/api/v1/login": return self.send(200 if body == {"username": "andy", "password": "secret1"} else 401, b'{"token": "tk", "base_url": "api.opensubtitles.com"}')
        if self.path == "/api/v1/download" and self.headers.get("Authorization") == "Bearer tk": return self.send(200, json.dumps({"link": "http://10.0.2.2:8000/sub/%d.srt" % body["file_id"]}).encode())
        self.send(401, b"{}")
    def do_GET(self):
        u = urlparse(self.path); q = parse_qs(u.query); p = u.path; self.log_message()
        if p == "/api/v1/subtitles":
            only = q["foreign_parts_only"] == ["only"]
            return self.send(200, json.dumps({"data": [{"attributes": {"release": r, "moviehash_match": e, "download_count": n, "hearing_impaired": d, "files": [{"file_id": 1 if only else 2}]}} for r, e, n, d in (("Marsh.House.10.2023.1080p.WEB-DL-OLD", False, 9100, False), ("Marsh.House.10.2023.2160p.BluRay-GRP", True, 412, False), ("Marsh.House.10.2023.1080p.BluRay-SDH", False, 77, True))][:2 if only else 3]}).encode())
        if p.startswith("/sub/"):
            t = lambda s: "%02d:%02d:%02d,000" % (s // 3600, s // 60 % 60, s % 60)
            return self.send(200, "\r\n".join("%d\r\n%s --> %s\r\n%s\r\n" % (n + 1, t(n * 6), t(n * 6 + 5), ("[in Norwegian] The tide is turning." if "/1." in p else "<i>Nobody</i> comes up here any more.\r\nNot since the line was closed.")) for n in range(250)).encode())
        if p.startswith("/i.ytimg.com/"):
            b = open("films/f%d.jpg" % (4 if "/g1/" in p else 2 if "/g2/" in p else 6), "rb").read(); self.send_response(200); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b); return
        if ".com/" in p[:30] and tube(p, q) is not None: r = tube(p, q)
        elif p == "/search/movie": r = {"results": [{"id": i, "title": t, "release_date": d} for i, (t, d, _) in FILMS.items() if t.lower() in q["query"][0].lower()]}
        elif p.startswith("/search/") and not p.startswith("/search/tmdb/"): r = {"results": []}
        elif p.endswith("/images"): r = {"backdrops": [{"file_path": D + "f%d.jpg" % n, "width": 3840, "height": 2160, "iso_639_1": None} for n in (1, 2, 5)], "logos": [], "posters": []}
        elif p.startswith("/movie/"):
            i = int(p.split("/")[-1]); t, d, n = FILMS[i]; r = {"id": i, "title": t, "release_date": d, "overview": "Found by the app itself.", "genres": [{"name": "Drama"}], "runtime": 99, "vote_average": 6.9, "backdrop_path": D + "f%d.jpg" % n, "poster_path": D + "p%d.jpg" % n}
        elif p == "/tv/14/season/2": r = {"episodes": [{"episode_number": n, "name": t, "overview": "From the quay.", "air_date": "2026-12-0%d" % n, "runtime": 30} for n, t in ((1, "Ferry fares"), (2, "The new crane"))]}
        elif p == "/tv/13": r = {"id": 13, "name": "Fell & Moor", "images": {"backdrops": [{"file_path": D + "f3.jpg"}, {"file_path": D + "f4.jpg"}]}, "external_ids": {"tvdb_id": 77}, "status": "Ended", "number_of_seasons": 2, "first_air_date": "2022-01-01",
            "aggregate_credits": {"cast": [{"id": 900 + n, "name": x, "roles": [{"character": y}], "total_episode_count": 8 - n, "profile_path": D + "p%d.jpg" % n} for n, (x, y) in enumerate((("Ada Wren", "Mara"), ("Joss Hale", "Tom"), ("Bea Lorne", "The Harbour Master")))]}, "reviews": {"results": [{"author": "A Viewer", "created_at": "2024-05-01", "content": "Slow, and all the better for it.", "author_details": {"rating": 8}}]}}
        elif p == "/media": r = {"intro": [{"start_ms": 4000, "end_ms": 64000}], "recap": None} if q["tmdb_id"] == ["12"] else {"credits": [{"start_ms": 1210000}], "post_credits": [{"start_ms": 1400000}]}
        elif p == "/movie/24/keywords": r = {"id": 24, "keywords": [{"id": 1, "name": "aftercreditsstinger"}]}
        elif p.startswith("/person/"): r = {"name": "Ada Wren", "birthday": "1980-04-03", "place_of_birth": "Whitby, England", "biography": "Ada Wren is a made-up actor, who has been in most of the films and shows in this pretend library.", "combined_credits": {"cast": [{"id": 13, "media_type": "tv"}, {"id": 22, "media_type": "movie"}, {"id": 24, "media_type": "movie"}]}}
        elif p.startswith("/search/tmdb/"): r = [{"type": "show", "show": {"ids": {"trakt": 5}}}]
        elif p.endswith("/comments/likes"): r = [{"comment": "**Lovely** to look at. The last ten minutes had me holding my breath.", "user": {"name": "Pat"}, "likes": 12, "user_rating": 9, "created_at": "2024-06-01T10:00:00Z"}, {"comment": "He did it.", "spoiler": True, "user": {"username": "sam"}, "likes": 3, "created_at": "2024-06-02T10:00:00Z"}]
        elif p == "/v3.2/tv/77": r = {"showbackground": [{"url": "http://10.0.2.2:8000/pic/f6.jpg", "season": "2", "likes": "4"}]} if self.headers.get("client-key") == "fk" else {}
        elif p.startswith("/pic/"):
            b = open("films/" + p[5:].split("=")[0], "rb").read(); self.send_response(200); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b); return
        elif p in ("/tv/18", "/tv/19", "/tv/20", "/tv/21"):
            import datetime; day = lambda n: str(datetime.date.today() + datetime.timedelta(days=n)); i = int(p[-2:])
            r = {"id": i, "name": {18: "Tin Harbour", 19: "Grey Wharf", 20: "Low Water", 21: "Night Ferry"}[i], "status": "Ended" if i == 19 else "Returning Series", "seasons": [{"season_number": 1, "air_date": "2025-02-01", "episode_count": 6 if i == 20 else 2}] + ([{"season_number": 2, "air_date": day(-3), "episode_count": 8}] if i == 18 else [])}
        elif p in ("/tv/15", "/tv/16", "/tv/17"):
            import datetime; day = lambda n: str(datetime.date.today() + datetime.timedelta(days=n)); i = int(p[-2:])
            r = {"id": i, "name": {15: "The Long Causeway", 16: "Salt Marsh", 17: "Old Quay"}[i], "status": "Returning Series", "seasons": [{"season_number": 1, "air_date": "2025-02-01", "episode_count": 2}, {"season_number": 2, "air_date": {15: day(-2), 16: day(40), 17: "2025-11-01"}[i], "episode_count": 8}]}
        elif p == "/tv/11": r = {"id": 11, "name": "The Harbour Line", "first_air_date": "2020-01-01", "overview": "More.", "genres": [{"name": "Drama"}], "status": "Returning Series", "backdrop_path": D + "f0.jpg", "poster_path": D + "p0.jpg", "images": {"logos": [{"file_path": D + "l0.png", "iso_639_1": "en"}]}, "seasons": [{"season_number": 3, "name": "Season 3", "air_date": "2026-12-01", "episode_count": 1}]}
        elif p == "/tv/11/season/3": r = {"episodes": [{"episode_number": 1, "name": "Brand new", "overview": "The boat comes back.", "air_date": "2026-12-30", "runtime": 50, "vote_average": 8.8}]}
        else: self.send_response(404); self.end_headers(); return
        b = json.dumps(r).encode(); self.send_response(200); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
HTTPServer(("0.0.0.0", 8000), H).serve_forever()
