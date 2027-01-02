"""A made-up library for the trial: drawn artwork, short films, and the copy that Kodi would make."""
import json, os, subprocess
from PIL import Image, ImageDraw, ImageFilter, ImageFont
D = "/sdcard/Movies/"; os.makedirs("films", exist_ok=True)
F = "app/src/main/res/font/inter_bold.ttf"
def art(n, name, a, b, logo=True):
    im = Image.new("RGB", (1280, 720)); d = ImageDraw.Draw(im)
    for y in range(720): d.line((0, y, 1280, y), tuple(int(a[k] + (b[k] - a[k]) * y / 720) for k in range(3)))
    d.ellipse((780, 90, 1080, 390), fill=(250, 235, 205))
    for x in range(-80, 1280, 90): d.polygon([(x, 720), (x + 90, 430 + (x * 37 + n * 50) % 190), (x + 180, 720)], fill=tuple(c // 2 for c in a))
    im.filter(ImageFilter.GaussianBlur(2)).save("films/f%d.jpg" % n)
    p = im.crop((540, 0, 1020, 720)).resize((342, 513)); ImageDraw.Draw(p).text((16, 440), name, font=ImageFont.truetype(F, 30), fill="white"); p.save("films/p%d.jpg" % n)
    if logo:
        f = ImageFont.truetype(F, 90); w = int(f.getlength(name)); l = Image.new("RGBA", (w + 10, 120)); ImageDraw.Draw(l).text((5, 5), name, font=f, fill="white"); l.save("films/l%d.png" % n)
    return {"fanart": D + "f%d.jpg" % n, "poster": D + "p%d.jpg" % n, "logo": D + "l%d.png" % n if logo else ""}
subprocess.check_call("ffmpeg -v error -y -f lavfi -i testsrc2=s=1280x720:r=24000/1001 -f lavfi -i sine=f=440:r=48000 -t 1500 -c:v libx264 -preset ultrafast -crf 40 -pix_fmt yuv420p -c:a ac3 films/film.mkv".split())
SEA = "A storm closes the harbour, and the last crew home finds that somebody has been keeping their log for them. Mara goes looking for answers on the mainland, while Tom is left to explain the missing boat to people who already seem to know what happened to it."
shows = [("11", "The Harbour Line", (20, 60, 100), (225, 140, 80), True), ("12", "Night Circuit", (30, 10, 60), (210, 60, 140), True), ("13", "Fell & Moor", (30, 60, 30), (190, 200, 140), False)]
films = [("21", "Copper Street", 2021, (80, 40, 20), (240, 190, 110)), ("22", "Quiet Orbit", 2024, (5, 10, 30), (90, 160, 220)), ("23", "The Last Ferry", 2019, (20, 30, 60), (150, 190, 210)), ("24", "Marsh House 10", 2023, (40, 50, 40), (170, 150, 120)), ("25", "Marsh House 2", 2015, (40, 40, 60), (120, 150, 170))]
films += [(str(40 + n), "Tide Number %d" % (n + 1), 2000 + n, (20 + 17 * n % 90, 60 - 5 * n, 30 + 23 * n % 80), (230 - 12 * n, 120 + 11 * n, 90 + 31 * n % 150)) for n in range(11)]
os.makedirs("new", exist_ok=True); subprocess.check_call("ffmpeg -v error -y -ss 0 -t 20 -i films/film.mkv -c copy new/short.mkv".split())
LIB = "/sdcard/Library/"
files, details, seasons = [], {}, {}
def entry(kind, name, root, title, ident, **more): files.append(dict(kind=kind, path=D + "%s-%d.mkv" % (ident, len(files)), name=name, root=root, title=title, id=ident, **more))
for n, (i, t, a, b, logo) in enumerate(shows):
    details["tv:" + i] = dict(kind="tv", id=int(i), title=t, year=2020 + n, seasons=[dict(number=s, name="Season %d" % s, date="2024-01-01", poster=D + "p%d.jpg" % (s + 2)) for s in (1, 2)], genres=["Drama", "Mystery"], rating=8.1 - n / 5, plot=SEA, **art(n, t, a, b, logo))
    for s in (1, 2):
        seasons["%s:%d" % (i, s)] = [dict(number=e, title=("The one where it starts", "Low water", "Nobody asked", "What Tom saw")[e - 1], plot=SEA, date="2024-03-1%d" % e, minutes=45 + e, rating=7.5 + e / 10) for e in range(1, 5)]
        for e in range(1, 5): entry("tv", "x", "/again/tv/" if i == "13" else "/old/tv/", t, i, season=s, episodes=[e])
for n, (i, t, y, a, b) in enumerate(films):
    details["movie:" + i] = dict(kind="movie", id=int(i), title=t, year=y, genres=["Thriller", "Drama"], rating=7.2, minutes=118, certificate="15", plot=SEA, **art(n + 3, t, a, b, n != 1))
    entry("movie", "x", "/again/films/" if n > 2 else LIB + "New Movies/", t, i, year=y)
    if n <= 2: files[-1].update(path=LIB + "New Movies/%s.%d.mkv" % (t.replace(" ", "."), y), name="x")
entry("movie", "x", "/old/tv/", "Stray Film", "name:strayfilm:0", year=0)
details["tv:14"] = dict(kind="tv", id=14, title="Harbour News", year=2026, seasons=[dict(number=1, name="Season 1", date="2025-01-01", poster="", count=9), dict(number=2, name="Season 2", date="2026-11-01", poster="", count=2)], genres=["News"], rating=6.5, plot="The headlines from the quay.", **art(5, "Harbour News", (60, 20, 20), (220, 150, 120), True))
entry("tv", "Harbour News_20261201_2100.mkv", LIB + "New TV/", "Harbour News", "14", season=9999, episodes=[2612012100], recorded="202612012100")
files[-1]["path"] = LIB + "New TV/Harbour News/Harbour News_20261201_2100.mkv"
row = lambda key, show, s, e, w, p, u: dict(key=key, show=show, season=s, episode=e, watched=w, position=p, total=1500 if p else 0, updated=u)
json.dump(dict(made=1, tmdb_key="k", tmdb_base="http://10.0.2.2:8000", trakt_base="http://10.0.2.2:8000", fanart_base="http://10.0.2.2:8000", skip_base="http://10.0.2.2:8000", os_base="http://10.0.2.2:8000", os_key="ok", os_user="andy", tube_base="http://10.0.2.2:8000", youtube_key="y", concerts_list="PLDEMO12345", concerts_order="artist", channels_owner="", trakt_key="t", fanart_key="fk", files=files, details=details, seasons=seasons, hide_watched=True, next_new_shows=True, next_hidden={},
    sections=[["/old/tv/", "TV Shows", False], [LIB + "New TV/", "TV Shows", False], [LIB + "New Movies/", "Movies", False], ["/again/tv/", "Watch Again - TV", True], ["/again/films/", "Watch Again - Movies", True]],
    history=[row("tv:11:1:%d" % e, "11", 1, e, 1, 0, 1000 + e) for e in (1, 2, 3)] + [row("tv:12:1:1", "12", 1, 1, 0, 690, 2000), row("movie:23", "", 0, 0, 1, 0, 5)] + [row("tv:%d:1:%d" % (i, e), str(i), 1, e, 1, 0, 900 + e) for i in (15, 16, 17) for e in (1, 2)]), open("filmandtv-copy.json", "w"))

# what another add-on in Kodi kept, in a backup of its folders
import sqlite3
db = sqlite3.connect("new/watched.db"); db.execute("pragma journal_mode=wal")
db.execute("CREATE TABLE watched (db_type text not null, media_id text not null, season integer, episode integer, last_played text, title text, unique (db_type, media_id, season, episode))")
for i, t in [(18, "Tin Harbour"), (19, "Grey Wharf"), (20, "Low Water"), (21, "Night Ferry")] + [(5000 + n, "Old Show %d" % n) for n in range(300)]:
    for e in (1, 2): db.execute("insert into watched values ('episode', ?, 1, ?, '2026-12-15 17:10:05', ?)", (str(i), e, t))
db.execute("insert into watched values ('movie', '77', '', '', '2026-12-15 17:10:05', 'The Long Patrol')"); db.commit(); db.close()
