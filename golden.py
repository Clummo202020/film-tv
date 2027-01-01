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
json.dump(dict(abouts=abouts, comments=comments, picks=picks, details=details, seasons=seasons, places=places), open("app/src/test/resources/golden.json", "w"))
print(len(picks), len(details), len(seasons), len(places), "placed", sum(bool(p["want"]) for p in places))
