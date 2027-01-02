package filmandtv.app;

import static org.junit.Assert.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/** The app must give the answers that the Kodi add-on gives. */
public class SameAsKodiTest {
    private final JSONObject golden;

    public SameAsKodiTest() throws Exception { golden = new JSONObject(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(getClass().getResource("/golden.json").toURI())), StandardCharsets.UTF_8)); }

    private static List<String> keys(JSONObject from) { List<String> all = new ArrayList<>(); for (Iterator<String> i = from.keys(); i.hasNext(); ) all.add(i.next()); return all; }

    private static void same(JSONObject want, JSONObject got) throws Exception {
        for (String key : keys(want)) {
            Object a = want.get(key), b = got.get(key);
            if (a instanceof Number) assertEquals(key, ((Number) a).doubleValue(), ((Number) b).doubleValue(), 1e-9);
            else assertEquals(key + " in " + got, a.toString(), b.toString());
        }
    }

    @Test public void picksTheSameTitle() throws Exception {
        JSONArray all = golden.getJSONArray("picks");
        for (int n = 0; n < all.length(); n++) {
            JSONObject one = all.getJSONObject(n), found = Tmdb.pick(one.getJSONArray("results"), one.getString("kind"), one.getString("title"), one.getInt("year"));
            assertEquals(one.toString(), one.getLong("want"), found == null ? 0 : found.getLong("id"));
        }
    }

    @Test public void readsTheSameDetails() throws Exception {
        JSONArray all = golden.getJSONArray("details");
        for (int n = 0; n < all.length(); n++) {
            JSONObject one = all.getJSONObject(n), got = Tmdb.details(one.getString("kind"), one.getJSONObject("raw"), "GB");
            same(one.getJSONObject("want"), got);
            JSONArray seasons = new JSONArray();
            for (int i = 0; i < got.getJSONArray("seasons").length(); i++) { JSONObject x = got.getJSONArray("seasons").getJSONObject(i); seasons.put(new JSONArray(Arrays.asList(x.get("number"), x.get("name"), x.get("date"), x.get("count")))); }
            assertEquals(one.getJSONArray("seasons").toString(), seasons.toString());
        }
    }

    @Test public void readsTheSameEpisodes() throws Exception {
        JSONArray all = golden.getJSONArray("seasons");
        for (int n = 0; n < all.length(); n++) {
            JSONArray want = all.getJSONObject(n).getJSONArray("want"), got = Tmdb.episodes(all.getJSONObject(n).getJSONObject("raw"));
            assertEquals(want.length(), got.length());
            for (int e = 0; e < want.length(); e++) same(want.getJSONObject(e), got.getJSONObject(e));
        }
    }

    @Test public void placesTheSameRecordings() throws Exception {
        JSONArray all = golden.getJSONArray("places");
        for (int n = 0; n < all.length(); n++) {
            JSONObject one = all.getJSONObject(n), want = one.getJSONObject("want");
            List<JSONObject> files = new ArrayList<>();
            for (int i = 0; i < one.getJSONArray("files").length(); i++) files.add(one.getJSONArray("files").getJSONObject(i));
            files.sort(Comparator.comparing(f -> f.optString("recorded")));
            TreeMap<Integer, JSONArray> parts = new TreeMap<>();
            for (String k : keys(one.getJSONObject("parts"))) parts.put(Integer.parseInt(k), one.getJSONObject("parts").getJSONArray(k));
            TreeMap<String, String> a = new TreeMap<>(), b = new TreeMap<>();
            for (String k : keys(want)) a.put(k, want.getJSONArray(k).getInt(0) + "x" + want.getJSONArray(k).getInt(1));
            for (Map.Entry<JSONObject, int[]> e : Scanner.placeOne(files, one.getJSONArray("seasons"), parts).entrySet()) b.put(e.getKey().getString("name"), e.getValue()[0] + "x" + e.getValue()[1]);
            assertEquals(one.toString(), a, b);
        }
    }

    @Test public void readsTheSameExtras() throws Exception {
        JSONArray all = golden.getJSONArray("abouts");
        for (int n = 0; n < all.length(); n++) {
            JSONObject want = all.getJSONObject(n).getJSONObject("want"), got = Extras.about(all.getJSONObject(n).getString("kind"), all.getJSONObject(n).getJSONObject("raw"));
            for (String list : new String[] {"cast", "reviews"}) {
                assertEquals(want.getJSONArray(list).length(), got.getJSONArray(list).length());
                for (int i = 0; i < want.getJSONArray(list).length(); i++) same(want.getJSONArray(list).getJSONObject(i), got.getJSONArray(list).getJSONObject(i));
            }
            assertEquals(want.getJSONArray("facts").toString(), got.getJSONArray("facts").toString());
            assertEquals(want.isNull("collection"), !got.has("series"));
        }
    }

    @Test public void readsTheSameComments() throws Exception {
        JSONArray all = golden.getJSONArray("comments");
        for (int n = 0; n < all.length(); n++) {
            JSONArray want = all.getJSONObject(n).getJSONArray("want"), got = Extras.comments(all.getJSONObject(n).getJSONArray("raw"));
            for (int i = 0; i < want.length(); i++) same(want.getJSONObject(i), got.getJSONObject(i));
        }
    }

    @Test public void givesEachSeasonItsOwnBackground() throws Exception {
        JSONArray fans = new JSONArray("[{\"url\":\"http://assets.fanart.tv/2low\",\"season\":\"2\",\"likes\":\"1\"},{\"url\":\"http://assets.fanart.tv/2\",\"season\":\"2\",\"likes\":\"9\"},{\"url\":\"http://assets.fanart.tv/any\",\"season\":\"all\",\"likes\":\"3\"},{\"url\":\"http://assets.fanart.tv/9\",\"season\":\"9\",\"likes\":\"3\"}]");
        Map<Integer, String> stills = new HashMap<>(); stills.put(5, "still5");
        Map<Integer, String> got = Extras.backgrounds(Arrays.asList(1, 2, 3, 4, 5, 6), "main", fans, Arrays.asList("spare"), stills);
        assertEquals("main", got.get(1)); assertEquals("https://assets.fanart.tv/2", got.get(2)); assertEquals("spare", got.get(3)); assertEquals("https://assets.fanart.tv/any", got.get(4)); assertEquals("still5", got.get(5)); assertEquals("main", got.get(6));
        assertEquals("main", Extras.backgrounds(Arrays.asList(1, 2), "main", null, new ArrayList<>(), new HashMap<>()).get(2));
    }

    @Test public void skipsTheSame() throws Exception {
        JSONArray all = golden.getJSONArray("ends");
        for (int n = 0; n < all.length(); n++) {
            JSONObject one = all.getJSONObject(n), want = one.getJSONObject("want");
            double total = one.getDouble("total");
            List<Skips.Mark> marks = new ArrayList<>();
            for (int i = 0; i < one.getJSONArray("marks").length(); i++) marks.add(new Skips.Mark(one.getJSONArray("marks").getJSONArray(i).getDouble(0), one.getJSONArray("marks").getJSONArray(i).getString(1)));
            List<JSONObject> replies = new ArrayList<>();
            for (int i = 0; i < one.getJSONArray("replies").length(); i++) replies.add(one.getJSONArray("replies").getJSONObject(i));
            if (one.getBoolean("film")) {
                JSONObject end = Skips.filmEnd(replies, marks, total);
                assertEquals(one.toString(), want.getString("text"), Skips.note(end));
                if (!want.getString("text").isEmpty()) assertEquals(one.toString(), want.getDouble("at"), Skips.noteAt(end, total), 1e-6);
                continue;
            }
            JSONObject web = new JSONObject();
            for (JSONObject reply : replies) Skips.add(web, reply, total);
            places(one, want.getJSONObject("web"), web);
            places(one, want.getJSONObject("chapters"), Skips.fromChapters(marks, total));
        }
    }

    private static void places(JSONObject one, JSONObject want, JSONObject got) throws Exception {
        for (String kind : Skips.KINDS) {
            assertEquals(one.toString(), want.has(kind), got.has(kind));
            for (int i = 0; want.has(kind) && i < 2; i++) assertEquals(one.toString(), want.getJSONArray(kind).getDouble(i), got.getJSONArray(kind).getDouble(i), 0.11);
        }
    }

    @Test public void readsTheSameChapters() throws Exception {
        List<Skips.Mark> got = Mkv.chapters(new java.io.File(getClass().getResource("/chapters.mkv").toURI()));
        JSONArray want = golden.getJSONArray("chapters");
        assertEquals(want.length(), got.size());
        for (int n = 0; n < got.size(); n++) { assertEquals(want.getJSONArray(n).getDouble(0), got.get(n).start, 1e-6); assertEquals(want.getJSONArray(n).getString(1), got.get(n).name); }
    }

    private static List<String> strings(JSONArray from) { List<String> all = new ArrayList<>(); for (int n = 0; n < from.length(); n++) all.add(from.optString(n)); return all; }

    @Test public void findsTheSameSubtitles() throws Exception {
        JSONArray all = golden.getJSONArray("beside");
        for (int n = 0; n < all.length(); n++) assertEquals(all.getJSONObject(n).toString(), strings(all.getJSONObject(n).getJSONArray("want")), Removal.subtitlesOf(all.getJSONObject(n).getString("name"), strings(all.getJSONObject(n).getJSONArray("files"))));
    }

    @Test public void deletesOnlyWhatItShould() throws Exception {
        java.nio.file.Path top = java.nio.file.Files.createTempDirectory("lib"), root = java.nio.file.Files.createDirectories(top.resolve("TV"));
        java.nio.file.Files.createDirectories(root.resolve("Show/Season 1"));
        for (String name : new String[] {"Show/Season 1/a.mkv", "Show/Season 1/a.en.srt", "Show/b.mkv", "Show/b.txt"}) java.nio.file.Files.write(root.resolve(name), new byte[9]);
        java.nio.file.Files.write(top.resolve("outside.mkv"), new byte[9]);
        for (String bad : new String[] {top + "/outside.mkv", root + "/../outside.mkv", root + "X/a.mkv"}) assertEquals(false, Removal.files(bad, root + "/").isEmpty());
        assertEquals(false, Removal.files(root + "/Show/b.mkv", "").isEmpty());
        assertEquals(false, Removal.files(top + "/Gone/b.mkv", top + "/Gone/").isEmpty());
        assertEquals(true, java.nio.file.Files.exists(top.resolve("outside.mkv")));
        assertEquals("", Removal.files(root + "/Show/Season 1/a.mkv", root + "/"));
        assertEquals(false, java.nio.file.Files.exists(root.resolve("Show/Season 1")));
        assertEquals("", Removal.files(root + "/Show/b.mkv", root + "/"));
        assertEquals(true, java.nio.file.Files.exists(root.resolve("Show/b.txt")));
        assertEquals(true, java.nio.file.Files.exists(root));
    }

    private static String badges(String mime, int channels, boolean alone, Badges.Seen seen) { return String.join(" | ", Badges.sound(mime, channels, alone, seen)); }

    @Test public void namesPictureAndSound() {
        byte[] d = new byte[400];
        byte[] thd = {(byte) 0xF8, 0x72, 0x6F, (byte) 0xBA, 0, 0, 0, 0, (byte) 0xB7, 0x52, 0, 0, 0, 0, 0, 0, 0x41, (byte) 0x80}, plus = {(byte) 0xB5, 0, 0x3C, 0, 1, 4};
        System.arraycopy(thd, 0, d, 10, thd.length);
        System.arraycopy(plus, 0, d, 60, plus.length);
        for (int n = 0; n < 3; n++) { System.arraycopy(new byte[] {0x41, (byte) 0xA2, (byte) 0x95, 0x47}, 0, d, 100 + n * 10, 4); System.arraycopy(new byte[] {2, 0, 8, 0x50}, 0, d, 200 + n * 10, 4); }
        Badges.Seen all = new Badges.Seen(), none = new Badges.Seen(), master = new Badges.Seen();
        Badges.count(d, d.length, d.length, all);
        master.master = 9;
        assertEquals("1 1 3 3", all.atmos + " " + all.dynamic + " " + all.master + " " + all.object);
        d[26] = 0x30;  // three parts: TrueHD without Atmos
        Badges.count(d, 60, d.length, none);
        assertEquals(0, none.atmos);
        assertEquals("Dolby Atmos | TrueHD 7.1", badges("audio/true-hd", 8, true, all));
        assertEquals("TrueHD 7.1", badges("audio/true-hd", 8, false, all));
        assertEquals("TrueHD 5.1", badges("audio/true-hd", 6, true, none));
        assertEquals("Dolby Atmos | DD+ 5.1", badges("audio/eac3-joc", 6, true, null));
        assertEquals("DD+ 5.1", badges("audio/eac3", 6, true, null));
        assertEquals("DD 2.0", badges("audio/ac3", 2, true, none));
        assertEquals("DTS 5.1", badges("audio/vnd.dts", 6, true, none));
        assertEquals("DTS-HD MA 5.1", badges("audio/vnd.dts.hd", 6, true, master));
        assertEquals("DTS-HD 5.1", badges("audio/vnd.dts.hd", 6, false, master));
        assertEquals("DTS:X 7.1", badges("audio/vnd.dts.hd", 8, true, all));
        assertEquals("AAC 2.0", badges("audio/mp4a-latm", 2, true, null));
        assertEquals("[2160p, Dolby Vision, HDR10+]", Badges.picture(3840, 1600, true, "pq", all).toString());
        assertEquals("[2160p, Dolby Vision]", Badges.picture(3840, 2160, true, "", none).toString());
        assertEquals("[2160p, HDR10+]", Badges.picture(3840, 2160, false, "pq", all).toString());
        assertEquals("[1080p, HDR10]", Badges.picture(1920, 804, false, "pq", null).toString());
        assertEquals("[1080p]", Badges.picture(1440, 1080, false, "", all).toString());
        assertEquals("[720p]", Badges.picture(1280, 534, false, "", null).toString());
        assertEquals("[2160p, HLG]", Badges.picture(3840, 2160, false, "hlg", null).toString());
        assertEquals("[576p]", Badges.picture(720, 576, false, "", null).toString());
    }

    @Test public void ranksSubtitlesTheSame() throws Exception {
        JSONArray all = golden.getJSONArray("subs");
        for (int n = 0; n < all.length(); n++) {
            JSONObject one = all.getJSONObject(n), rec = one.getJSONObject("rec");
            List<OpenSub.Found> got = OpenSub.ranked(one.getJSONObject("raw"), one.getString("name"));
            JSONArray want = one.getJSONArray("want");
            assertEquals(one.toString(), want.length(), got.size());
            for (int i = 0; i < got.size(); i++) {
                OpenSub.Found g = got.get(i);
                JSONObject w = want.getJSONObject(i);
                assertEquals(one.toString(), w.getLong("file") + w.getString("release") + w.getBoolean("exact") + w.getBoolean("same") + w.getBoolean("cut") + w.getBoolean("group") + w.getBoolean("size") + w.getBoolean("deaf") + w.getLong("downloads"),
                        g.file + g.release + g.exact + g.same + g.cut + g.group + g.size + g.deaf + g.downloads);
            }
            Item item = new Item();
            item.id = rec.getString("id");
            if (rec.getString("kind").equals("tv")) { item.show = item.id; item.season = rec.getInt("season"); item.episodes.add(3L); }
            TreeMap<String, String> query = OpenSub.query(item, one.getBoolean("forced"), "c0de");
            StringBuilder made = new StringBuilder(), wanted = new StringBuilder();
            if (query != null) for (Map.Entry<String, String> e : query.entrySet()) made.append(e).append(' ');
            if (!one.isNull("query")) for (int i = 0; i < one.getJSONArray("query").length(); i++) wanted.append(one.getJSONArray("query").getJSONArray(i).get(0)).append('=').append(one.getJSONArray("query").getJSONArray(i).get(1)).append(' ');
            assertEquals(wanted.toString(), made.toString());
        }
        assertEquals(golden.getString("code"), OpenSub.code(new java.io.File(getClass().getResource("/hash.bin").toURI())));
    }

    @Test public void readsSubtitleFiles() {
        List<Srt.Line> got = Srt.read(Srt.text(("\uFEFF1\r\n00:00:01,500 --> 00:00:03,000\r\n<i>Hello</i> <font color=\"red\">there</font>\r\n\r\n2\r\n00:00:02.5 --> 00:00:04,000 X1:5\r\n{\\an8}Two\r\nlines\r\n\r\n3\r\n01:00:00,000 --> 01:00:01,000\r\n1984\r\n\r\n4\r\n00:09,000 --> 00:08,000\r\nbackwards").getBytes(StandardCharsets.UTF_8)));
        assertEquals(3, got.size());
        assertEquals("<i>Hello</i> there", got.get(0).text);
        assertEquals("Two\nlines", got.get(1).text);
        assertEquals(true, got.get(1).top);
        assertEquals("1984", got.get(2).text);
        assertEquals(3600000, got.get(2).from);
        assertEquals(2, Srt.at(got, 2700).size());
        assertEquals(1, Srt.at(got, 3500).size());
        assertEquals(0, Srt.at(got, 4000).size());
        assertEquals("caf\u00E9", Srt.text(new byte[] {'c', 'a', 'f', (byte) 0xE9}));
    }

    @Test public void saysWhatAFileIs() throws Exception {
        List<Mkv.Sub> tracks = Mkv.all(new java.io.File(getClass().getResource("/film.mkv").toURI()));
        assertEquals(4, tracks.size());
        assertEquals("2160p  HDR10  DD+ 5.1", Tech.words(tracks, null, false));  // the better one is French
        for (Mkv.Sub track : tracks) track.language = "eng";
        assertEquals("2160p  HDR10  TrueHD 5.1", Tech.words(tracks, new Badges.Seen(), false));
        Badges.Seen seen = Badges.look(new java.io.File(getClass().getResource("/film.mkv").toURI()));
        assertEquals("0 0 0", seen.atmos + " " + seen.joint + " " + seen.vision);
        seen.atmos = 1;
        seen.vision = 3;
        assertEquals("2160p  Dolby Vision  Dolby Atmos", Tech.words(tracks, seen, false));
        tracks.get(0).width = 1920;
        tracks.get(0).height = 1080;
        assertEquals("HD  Dolby Atmos", Tech.words(tracks, seen, true));
    }

    private static History.Row row(int season, long episode, boolean watched) { History.Row row = new History.Row(); row.season = season; row.episode = episode; row.watched = watched; return row; }

    @Test public void knowsWhenASeasonIsNew() throws Exception {
        JSONObject show = new JSONObject("{\"title\":\"X\",\"seasons\":[[0,\"2020-01-01\",3],[1,\"2026-01-01\",2],[2,\"2027-01-05\",6],[3,\"\",0]]}");
        List<History.Row> done = Arrays.asList(row(1, 1, true), row(1, 2, true)), part = Arrays.asList(row(1, 1, true), row(1, 2, false)), all = Arrays.asList(row(1, 2, true), row(2, 6, true), row(9999, 2601012100L, true));
        NewSeasons.New next = NewSeasons.next("7", show, done, 1);
        assertEquals("X 2 2027-01-05", next.title + " " + next.season + " " + next.date);
        assertEquals(false, next.isOut(java.time.LocalDate.parse("2027-01-05")));
        assertEquals(true, next.isOut(java.time.LocalDate.parse("2027-01-06")));
        assertEquals("Season 2, coming on 5 Jan 2027", next.when(java.time.LocalDate.parse("2027-01-01")));
        assertEquals("Season 2, out since 5 Jan 2027", next.when(java.time.LocalDate.parse("2027-02-01")));
        assertEquals(null, NewSeasons.next("7", show, part, 1));  // not finished
        assertEquals(null, NewSeasons.next("7", show, done, 2));  // it is on the drive already
        assertEquals("Season 3, no date yet", NewSeasons.next("7", show, all, 0).when(java.time.LocalDate.parse("2027-02-01")));
        assertEquals(null, NewSeasons.next("7", show, new ArrayList<>(), 0));
        java.time.LocalDate now = java.time.LocalDate.parse("2027-01-02"), later = java.time.LocalDate.parse("2027-01-07");
        JSONObject ended = new JSONObject("{\"title\":\"Y\",\"status\":\"Ended\",\"seasons\":[[1,\"2020-01-01\",2]]}"), going = new JSONObject("{\"title\":\"Z\",\"seasons\":[[1,\"2020-01-01\",2]]}");
        assertEquals("1 0 3 4 2 5 4", NewSeasons.group("7", show, done, now) + " " + NewSeasons.group("7", show, done, later) + " " + NewSeasons.group("7", show, part, now) + " " + NewSeasons.group("8", ended, done, now)
                + " " + NewSeasons.group("9", going, done, now) + " " + NewSeasons.group("9", null, done, now) + " " + NewSeasons.group("9", new JSONObject("{\"status\":\"Ended\"}"), done, now));
    }
}
