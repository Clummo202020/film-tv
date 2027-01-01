"""A pretend TMDB for the trial."""
import json
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import parse_qs, urlparse
D = "/sdcard/Movies/"
FILMS = {501: ("Silver Lake", "2022-03-04", 0), 502: ("Silver Lake", "1985-01-01", 4)}
class H(BaseHTTPRequestHandler):
    def log_message(self, *a): open("asked.txt", "a").write(self.path.split("api_key")[0] + "\n")
    def do_GET(self):
        u = urlparse(self.path); q = parse_qs(u.query); p = u.path; self.log_message()
        if p == "/search/movie": r = {"results": [{"id": i, "title": t, "release_date": d} for i, (t, d, _) in FILMS.items() if t.lower() in q["query"][0].lower()]}
        elif p.startswith("/search/"): r = {"results": []}
        elif p.startswith("/movie/"):
            i = int(p.split("/")[-1]); t, d, n = FILMS[i]; r = {"id": i, "title": t, "release_date": d, "overview": "Found by the app itself.", "genres": [{"name": "Drama"}], "runtime": 99, "vote_average": 6.9, "backdrop_path": D + "f%d.jpg" % n, "poster_path": D + "p%d.jpg" % n}
        elif p == "/tv/11": r = {"id": 11, "name": "The Harbour Line", "first_air_date": "2020-01-01", "overview": "More.", "genres": [{"name": "Drama"}], "status": "Returning Series", "backdrop_path": D + "f0.jpg", "poster_path": D + "p0.jpg", "images": {"logos": [{"file_path": D + "l0.png", "iso_639_1": "en"}]}, "seasons": [{"season_number": 3, "name": "Season 3", "air_date": "2026-12-01", "episode_count": 1}]}
        elif p == "/tv/11/season/3": r = {"episodes": [{"episode_number": 1, "name": "Brand new", "overview": "The boat comes back.", "air_date": "2026-12-30", "runtime": 50, "vote_average": 8.8}]}
        else: self.send_response(404); self.end_headers(); return
        b = json.dumps(r).encode(); self.send_response(200); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
HTTPServer(("0.0.0.0", 8000), H).serve_forever()
