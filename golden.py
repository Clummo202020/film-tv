"""Makes questions for the app's tests, with the answers that the Kodi add-on gives. Run where the add-on is."""
import json, random, sys
sys.dont_write_bytecode = True; sys.path.insert(0, "/home/claude/plugin.video.filmandtv")
from resources.lib import meta, storage
random.seed(5); R = random.choice
T = ["Silver Lake", "Amélie", "The Yak", "Night & Day", "Show (UK)", "1917", "Wall-E", ""]
def date(): return R(["", None, "%d-%02d-%02d" % (random.randint(1998, 2026), random.randint(1, 12), random.randint(1, 28))])
def result(kind): return {"id": random.randint(1, 9999), ("title" if kind == "movie" else "name"): R(T), ("original_title" if kind == "movie" else "original_name"): R(T + [None]), ("release_date" if kind == "movie" else "first_air_date"): date()}
picks = []
for _ in range(3000):
    kind, year, results = R(["movie", "tv"]), R([0, 0, random.randint(1998, 2026)]), None
    results = [result(kind) for _ in range(random.randint(0, 6))]
    if year and results and random.random() < .6: results[-1][("release_date" if kind == "movie" else "first_air_date")] = "%d-05-05" % (year + R([0, 0, 1, -1, 2]))
    title = R(T[:-1]); found = meta.pick(results, kind, title, year); picks.append(dict(results=results, kind=kind, title=title, year=year, want=found["id"] if found else 0))
def pictures(): return [{"file_path": R(["/a%d.png", "/b%d.svg", "/c%d.jpg"]) % random.randint(1, 99), "iso_639_1": R(["en", None, "fr"])} for _ in range(random.randint(0, 4))]
details, seasons = [], []
for n in range(600):
    kind = R(["movie", "tv"]); raw = dict(result(kind), overview=R(["A plot.", None, ""]), tagline=R(["", "Tag"]), genres=[{"name": g} for g in random.sample(["Drama", "Crime", "War"], random.randint(0, 3))], runtime=R([0, None, 101]), episode_run_time=R([[], [44, 50]]), vote_average=R([0, 7.25, None]), vote_count=R([0, 12]), status=R(["Ended", "Returning Series", None]), imdb_id=R([None, "tt1"]), external_ids=R([{}, {"imdb_id": "tt9"}]), poster_path=R([None, "/p.jpg"]), backdrop_path=R([None, "/b.jpg"]), images={"logos": pictures(), "backdrops": pictures()})
    raw["content_ratings"] = {"results": [{"iso_3166_1": R(["GB", "US"]), "rating": R(["15", "12", ""])} for _ in range(random.randint(0, 3))]}
    raw["release_dates"] = {"results": [{"iso_3166_1": R(["GB", "US"]), "release_dates": [{"certification": R(["", "15", "PG"]), "type": random.randint(1, 5)} for _ in range(random.randint(0, 4))]} for _ in range(random.randint(0, 2))]}
    if kind == "tv": raw["seasons"] = [{"season_number": s, "name": R(["Season %d" % s, None]), "air_date": date(), "episode_count": 8} for s in range(random.randint(0, 4))]
    want = meta.details(kind, raw, "GB")
    details.append(dict(kind=kind, raw=raw, want={k: want[k] for k in ("id", "title", "year", "date", "plot", "tagline", "genres", "minutes", "rating", "votes", "certificate", "status", "imdb", "poster", "fanart", "logo", "landscape")}, seasons=[[s["number"], s["name"], s["date"], s["count"]] for s in want["seasons"]]))
    raw = {"episodes": [{"episode_number": e, "name": R(["Ep", None]), "overview": R(["", "x"]), "air_date": date(), "runtime": R([None, 40]), "vote_average": R([0, 8.1]), "vote_count": 3, "still_path": R([None, "/s.jpg"])} for e in range(1, random.randint(1, 6))]}
    seasons.append(dict(raw=raw, want=[{k: e[k] for k in ("number", "title", "plot", "date", "minutes", "rating", "votes", "thumb")} for e in meta.episodes(raw)]))
places = []
for _ in range(1500):
    day = lambda: "2026-%02d-%02d" % (R([8, 9]), random.randint(1, 20))
    ss = [dict(number=n, date=R(["", "2026-08-01", "2026-09-01", "2020-01-01"])) for n in range(random.randint(0, 4))]
    parts = {n: [dict(number=e, date=R([day(), day(), ""])) for e in range(1, random.randint(1, 5))] for n in random.sample(range(1, 4), random.randint(0, 2))}
    shown = [x["date"] for p in parts.values() for x in p if x["date"]]
    files = []
    for n in range(random.randint(1, 4)):
        d = R(shown) if shown and random.random() < .5 else day(); files.append(dict(name="f%d" % n, recorded=d.replace("-", "") + "%02d%02d" % (random.randint(0, 23), random.randint(0, 59))))
    if len({f["recorded"] for f in files}) < len(files): continue
    places.append(dict(files=files, seasons=ss, parts={str(k): v for k, v in parts.items()}, want=storage.place_recordings(files, ss, parts)))
abouts, comments = [], []
for d in details[:400]:
    raw = dict(d["raw"]); film = d["kind"] == "movie"
    raw["credits" if film else "aggregate_credits"] = {"cast": [dict({"id": n, "name": R(["Ann", None]), "profile_path": R([None, "/x.jpg"])}, **({"character": R(["Bo", "", None])} if film else {"roles": [{"character": R(["A", "", "B"])} for _ in range(random.randint(0, 5))], "total_episode_count": random.randint(0, 3)})) for n in range(random.randint(0, 5))]}
    raw["reviews"] = {"results": [{"author": R(["Cy", ""]), "created_at": R(["2024-01-02T03:04", None, "2020-05-06T"]), "content": "Hm", "author_details": R([{}, {"rating": None}, {"rating": 7.5}, {"rating": 8}])} for _ in range(random.randint(0, 3))]}
    raw.update(belongs_to_collection=R([None, {"id": 5, "name": "A Set"}]), budget=R([0, 1234567]), revenue=R([None, 99000000]), networks=[{"name": "BBC"}], production_companies=[{"name": "X"}, {"name": "Y"}], number_of_seasons=R([0, 3]), number_of_episodes=R([None, 9]), original_language=R(["en", None]), last_air_date=R([None, "2024-04-04"]), vote_average=R([0, 7.3]))
    want = meta.extras(d["kind"], raw); abouts.append(dict(kind=d["kind"], raw=raw, want=want))
W = ["**bold** and __under__", "[link](https://a.b/c) x", "# Head\n> quote", "a [spoiler]dies[/spoiler] b", "plain & simple", None, "  space "]
for _ in range(300):
    raw = [{"comment": R(W), "user": R([None, {"name": "", "username": "u"}, {"name": "N"}]), "user_stats": R([None, {"rating": 6}]), "user_rating": R([None, 9]), "created_at": R(["2024-02-03T04:05:06Z", None]), "likes": R([0, 4, None]), "spoiler": R([True, False])} for _ in range(3)]
    comments.append(dict(raw=raw, want=meta.comments(raw)))
from resources.lib import skips, matroska
import subprocess, unittest.mock as mock
ends, chaps = [], []
N = ["Recap", "Previously on Show", "Intro", "Opening Credits", "OP", "Chapter 1", "End Credits", "credits", "Main Title", "Part", " intro "]
ms = lambda top: R([None, 0, random.randint(0, top)])
def some(top): return R([None, {"start_ms": ms(top), "end_ms": ms(top)}, [{"start_ms": ms(top), "end_ms": ms(top)} for _ in range(random.randint(0, 3))]])
for _ in range(3000):
    total = R([1300, 2700, 6000]); start, marks = 0, []
    for _n in range(random.randint(0, 6)): marks.append([start, R(N)]); start += R([3, 40, 90, 400, 1500])
    top = R([400, total]) * 1000; film = R([True, False])
    replies = [{k: some(top) for k in ("intro", "recap", "credits", "outro", "post_credits")} for _n in range(2)]
    words = {"keywords": [{"name": w} for w in random.sample(["duringcreditsstinger", "aftercreditsstinger", "sea"], random.randint(0, 3))]}
    if film:
        with mock.patch.object(skips, "fetch", side_effect=[words] + replies): f = skips.film_end({"id": "1", "imdb": "tt1"}, total, "k", [tuple(m) for m in marks])
        note = skips.film_note(f, total); want = {"at": note[0] if note else 0, "text": note[1] if note else ""}
    else:
        with mock.patch.object(skips, "fetch", side_effect=replies): want = {"chapters": skips.from_chapters([tuple(m) for m in marks], total), "web": skips.from_web({"kind": "tv", "id": "1", "season": 1, "episodes": [1], "imdb": "tt1"}, total)}
    ends.append(dict(film=film, total=total, marks=marks, replies=([words] if film else []) + replies, want=want))
open("/tmp/c.txt", "w").write(";FFMETADATA1\n" + "".join("[CHAPTER]\nTIMEBASE=1/1000\nSTART=%d\nEND=%d\ntitle=%s\n" % c for c in ((0, 400, "Recap"), (400, 900, "Café intro"), (900, 2000, "Part 1"))))
subprocess.check_call("ffmpeg -v error -y -f lavfi -i sine=d=2 -i /tmp/c.txt -map_metadata 1 -c:a aac -b:a 32k app/src/test/resources/chapters.mkv".split())
class Kodi:  # a file, as Kodi's own Python opens it
    def __init__(self, path): self.f = open(path, "rb")
    def readBytes(self, n): return self.f.read(n)
    def seek(self, *a): return self.f.seek(*a)
    def size(self): at = self.f.tell(); end = self.f.seek(0, 2); self.f.seek(at); return end
chaps = [[s, n] for s, n in matroska.chapters(Kodi("app/src/test/resources/chapters.mkv"))]; assert len(chaps) == 3, chaps
beside = []
S = ["Film", "Film.2024", "film", "Film.2024.CD2", "Other", "Film.2024-extra"]
for _ in range(1500):
    files = list({R(S) + R(["", ".en", ".eng.forced", ".English", ".2", "_de", ".en.sdh", ".nonsense"]) + R([".mkv", ".srt", ".SRT", ".sub", ".idx", ".mp4", ".nfo", ".jpg"]) for _n in range(8)})
    name = R([f for f in files if f.endswith((".mkv", ".mp4"))] or ["Film.mkv"]); beside.append(dict(name=name, files=files, want=storage.subtitles_of(name, files)))
assert sum(bool(b["want"]) for b in beside) > 100
from resources.lib import opensubtitles as OS
subs = []
P = ["Film.2024", "Film 2024", "film"]; Q = ["", ".1080p", ".2160p", ".UHD", " 720p", ".4K"]; S2 = ["", ".BluRay", ".WEB-DL", ".WEBRip", ".HDTV", ".Remux", ".DVDRip", ".AMZN", " NF "]; G = ["", "-GRP", "-other", "-DL", "-Abc[x]", "-123", " - x"]; X = ["", ".EXTENDED", ".Director's.Cut", ".IMAX", ".Theatrical", ".Final Cut", ".Unrated"]
release = lambda: R(P) + R(X + [""] * 6) + R(Q) + R(S2) + R([".DTS-HD", ".x264", ""]) + R(G)
for _ in range(1500):
    name = release() + R([".mkv", ".mp4", ".ts"])
    raw = {"data": [{"attributes": {"release": R([release(), release(), None, ""]), "moviehash_match": R([True, False, False, None]), "hearing_impaired": R([True, False]), "download_count": R([0, 5, 900, None]), "files": R([[{"file_id": n + 1, "file_name": release()}]] * 6 + [[], [{"file_id": 1}, {"file_id": 2}], [{"file_id": 0}]])}} for n in range(random.randint(0, 9))]}
    want = OS.ranked(raw, name); kind = R(["movie", "tv"]); rec = {"kind": kind, "id": R(["12", "name:x"]), "season": R([1, 9999]), "episodes": [3]}
    subs.append(dict(raw=raw, name=name, want=want, rec=rec, forced=R([True, False]))); subs[-1]["query"] = OS.query(rec, subs[-1]["forced"], "c0de")
code = OS.video_hash(Kodi("app/src/test/resources/chapters.mkv")); import os
with open("app/src/test/resources/hash.bin", "wb") as f: f.write(bytes(random.Random(4).randrange(256) for _ in range(140001)))
code = OS.video_hash(Kodi("app/src/test/resources/hash.bin"))
subprocess.check_call("ffmpeg -v error -y -f lavfi -i testsrc2=s=3840x1600:r=24:d=0.1 -f lavfi -i anoisesrc=d=1:r=48000 -f lavfi -i sine=d=1:r=48000 -map 0 -map 1 -map 2 -map 2 -pix_fmt yuv420p10le -c:v libx265 -x265-params log-level=none:colorprim=bt2020:transfer=smpte2084:colormatrix=bt2020nc -crf 51 -color_trc smpte2084 -color_primaries bt2020 -colorspace bt2020nc -ac 6 -c:a:0 truehd -strict -2 -c:a:1 eac3 -c:a:2 ac3 -metadata:s:a:0 language=fre -metadata:s:a:1 language=eng -metadata:s:a:2 language=eng app/src/test/resources/film.mkv".split())
json.dump(dict(subs=subs, code=code, beside=beside, ends=ends, chapters=chaps, abouts=abouts, comments=comments, picks=picks, details=details, seasons=seasons, places=places), open("app/src/test/resources/golden.json", "w"))
print(len(picks), len(details), len(seasons), len(places), "placed", sum(bool(p["want"]) for p in places))
