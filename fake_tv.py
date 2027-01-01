"""A pretend provider: a playlist with real guide ids, and streams that never end."""
import json, os, time, subprocess, sys, gzip, io, urllib.request, re
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from PIL import Image, ImageDraw
H = "http://10.0.2.2:8000"
G = [("Sky Sports UK", [("Sky Sports Main Event", "UK.SkySportsMainEvent", "ts"), ("Sky Sports Premier League", "UK.SkySportsPremierLeague", "ts2"), ("Sky Sports Football", "UK.SkySportsFootball", "hls"), ("Sky Sports F1", "UK.SkySportsF1", "ts"), ("Sky Sports Cricket", "UK.SkySportsCricket", "ts"), ("Sky Sports Golf", "UK.SkySportsGolf", "ts"), ("Sky Sports Mix", "UK.SkySportsMix", "ts"), ("Sky Sports News", "UK.SkySportsNews", "ts"), ("Never Works", "UK.SkySportsPremierLeague", "broken")]),
     ("TNT Sports", [("TNT Sports %d" % n, "UK.TNTSports%d" % n, "broken" if n == 2 else "ts") for n in range(1, 6)] + [("TNT Sports 1 HD", "UK.TNTSports1", "cut"), ("TNT Sports 1 UHD", "UK.TNTSports1", "pause"), ("TNT Sports 1 FHD", "UK.TNTSports1", "broken"), ("TNT Sports 1 4K", "UK.TNTSports1", "ts2")]),
     ("UK Freeview", [("BBC One", "UK.BBCOne", "ts"), ("BBC Two", "UK.BBCTwo", "ts"), ("ITV1", "UK.ITV1", "ts"), ("No guide", "", "ts")])]
KIND = {}; ASKED = 0
def playlist():
    out = ["#EXTM3U"]; guides = {}
    for f in ("events_epg.xml", "football_epg.xml", "SPORT_epg.xml.gz", "USA_epg.xml.gz", "GENERAL_epg.xml.gz"):
        d = urllib.request.urlopen("https://raw.githubusercontent.com/Clummo202020/epg/main/" + f).read()
        d = gzip.decompress(d) if f.endswith("gz") else d
        guides[f] = re.findall(r'<channel id="([^"]+)">\s*<display-name[^>]*>([^<]+)', d.decode())
    groups = G + [("Events", [(b, a, "ts") for a, b in guides["events_epg.xml"]]), ("Premier League", [(b, a, "ts") for a, b in guides["football_epg.xml"]]), ("World Sport", [(b, a, "ts") for a, b in guides["SPORT_epg.xml.gz"]]), ("USA", [(b, a, "ts") for a, b in guides["USA_epg.xml.gz"]]), ("General", [(b, a, "ts") for a, b in guides["GENERAL_epg.xml.gz"]])]
    import datetime
    t = lambda h: (datetime.datetime.utcnow() + datetime.timedelta(hours=h - 5)).strftime("%Y-%m-%d %H:%M:%S")
    groups.insert(3, ("Paramount+", [(f"US (Paramount 001) | On Now v Visible ({t(-1)})", "", "ts"), (f"US (Paramount 002) | Over v Hidden ({t(-9)})", "", "ts"), ("US (Paramount 003) | (2098-12-31 08:00:11)", "", "ts"), (f"US (Paramount 004) | Later v Visible ({t(30)})", "", "ts"), ("US (Paramount 005)", "", "ts")]))
    groups.insert(4, ("Stan Sport", [("AU (STAN 40) | No event streaming", "", "ts"), ("AU (STAN 41)", "", "ts")]))
    n = 0; C = []; K = []
    for group, channels in groups:
        for name, id, kind in channels:
            n += 1; C.append(dict(num=n, name=name, stream_id=n, stream_icon=f"{H}/logo/{n}.png" if n < 14 and n != 4 else "", epg_channel_id=id or None, category_id=str([g for g, _ in groups].index(group) + 5))); KIND[n] = kind; logo = f' tvg-logo="{H}/logo/{n}.png"' if n < 14 and n != 4 else ""
            out.append(f'#EXTINF:-1 tvg-id="{id}"{logo} group-title="{group}",{name}\n{H}/{kind}/{n}' + (".m3u8" if kind == "hls" else ""))
    global API; API = ([dict(category_id=str(i + 5), category_name=g, parent_id=0) for i, (g, _) in enumerate(groups)], C)
    print(n, "channels", flush=True)
    return "\n".join(out).encode()
LIST = playlist()
class Do(BaseHTTPRequestHandler):
    def log_message(self, *a): print(self.path, self.headers.get("User-Agent", "")[:40], flush=True)
    def give(self, what, kind, code=200):
        self.send_response(code); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(what))); self.end_headers(); self.wfile.write(what)
    def do_GET(self):
        p = self.path
        if p.startswith("/player_api.php"):
            if "username=andy&password=pass1" not in p: self.give(b'{"user_info":{"auth":0}}', "application/json"); return
            global ASKED; ASKED += "streams" in p; C = API[1]
            if os.path.exists("changed"): C = [dict(c, name=c["name"].replace(" v ", " versus ").replace("Visible", "New")) for c in C]
            self.give(json.dumps(API[0] if "categories" in p else C).encode(), "application/json"); return
        if p.startswith("/live/andy/pass1/"): n = int(p.split("/")[-1][:-3]); p = "/" + {"hls": "ts"}.get(KIND[n], KIND[n]) + "/%d" % n
        if p == "/my": self.send_response(302); self.send_header("Location", "/list.m3u"); self.end_headers()
        elif p == "/list.m3u": self.give(LIST, "audio/mpegurl")
        elif p.startswith("/logo/"):
            im = Image.new("RGBA", (200, 110)); d = ImageDraw.Draw(im); n = int(p[6:-4]); d.rounded_rectangle([5, 5, 195, 105], 20, fill=(n * 37 % 200 + 40, n * 71 % 200 + 20, n * 113 % 200 + 40, 255)); b = io.BytesIO(); im.save(b, "PNG"); self.give(b.getvalue(), "image/png")
        elif p.startswith("/hls/") and p.endswith(".m3u8"): self.give(open("hls/live.m3u8", "rb").read(), "application/vnd.apple.mpegurl")
        elif p.startswith("/hls/live") or p.endswith(".ts"): self.give(open("hls/" + p.split("/")[-1], "rb").read(), "video/mp2t")
        elif p.startswith("/ts") or p.startswith("/cut") or p.startswith("/pause"):
            self.send_response(200); self.send_header("Content-Type", "video/mp2t"); self.end_headers()
            job = subprocess.Popen(["ffmpeg", "-v", "error", "-re", "-stream_loop", "-1", "-i", "two.ts" if p.startswith("/ts2") else "one.ts", "-map", "0", "-c", "copy", "-f", "mpegts", "-"], stdout=subprocess.PIPE)
            try:
                sent = 0
                while True:
                    if p.startswith("/cut") and sent > 8000000: time.sleep(40); break
                    if p.startswith("/pause") and sent // 9000000 != (sent - 18800) // 9000000 and sent > 20000: time.sleep(4)
                    b = job.stdout.read(18800)
                    if not b: break
                    self.wfile.write(b); sent += len(b)
            except OSError: pass
            finally: job.kill()
        else: self.give(b"no", "text/plain", 404)
ThreadingHTTPServer(("0.0.0.0", 8000), Do).serve_forever()
